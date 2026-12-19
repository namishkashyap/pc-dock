package dev.pcdock.data

import android.app.Application
import android.content.Context
import android.net.wifi.WifiManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.pcdock.ui.theme.Dock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

sealed interface Conn {
    data object Idle : Conn
    data class Connecting(val host: String) : Conn
    data class Live(val pc: Welcome) : Conn
    data class Reconnecting(val pc: Welcome, val host: String) : Conn
    data class Failed(val reason: String, val wrongCode: Boolean = false) : Conn
}

data class Notice(val id: Long, val text: String, val ok: Boolean, val undoAction: String? = null, val undoLabel: String? = null)
data class Found(val name: String, val host: String, val port: Int)
data class DockerState(val loading: Boolean = false, val items: List<Container> = emptyList(), val error: String? = null, val loaded: Boolean = false)

private const val HISTORY = 90
private const val DISCOVERY_PORT = 8766

class DockViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("dock", Context.MODE_PRIVATE)
    private val http = OkHttpClient.Builder()
        .pingInterval(10, TimeUnit.SECONDS)
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)
        .build()

    @Volatile private var ws: WebSocket? = null
    @Volatile private var wantConnected = false
    @Volatile private var lastWelcome: Welcome? = null
    private var attempt = 0
    private var retryJob: Job? = null
    private val nextId = AtomicInteger(1)
    private val pending = ConcurrentHashMap<Int, String>()

    val conn = MutableStateFlow<Conn>(Conn.Idle)
    val stats = MutableStateFlow<Stats?>(null)
    /** Last 90 samples of each metric a hero can show: cpu_temp, cpu_load, gpu_temp, gpu_load, memory. */
    val history = MutableStateFlow<Map<String, List<Float>>>(emptyMap())
    val procs = MutableStateFlow<List<Proc>>(emptyList())
    val docker = MutableStateFlow(DockerState())
    val notice = MutableStateFlow<Notice?>(null)
    val found = MutableStateFlow<List<Found>>(emptyList())
    val searching = MutableStateFlow(false)
    val busy = MutableStateFlow<Set<String>>(emptySet())

    val savedHost: String get() = prefs.getString("host", "") ?: ""
    val savedPort: Int get() = prefs.getInt("port", 8765)
    val savedCode: String get() = prefs.getString("code", "") ?: ""

    init {
        // Use the last look the PC sent, so the dock looks right even before it reconnects.
        prefs.getString("dock", null)?.let { saved -> runCatching { Dock.config = parseDock(JSONObject(saved)) } }
        if (savedHost.isNotBlank() && savedCode.isNotBlank()) {
            wantConnected = true
            open()
        } else {
            discover()
        }
    }

    // ---------- connection ----------

    fun connect(host: String, port: Int, code: String) {
        prefs.edit().putString("host", host.trim()).putInt("port", port).putString("code", code.trim()).apply()
        wantConnected = true
        attempt = 0
        lastWelcome = null
        open()
    }

    fun disconnect(forget: Boolean) {
        wantConnected = false
        retryJob?.cancel()
        ws?.close(1000, null)
        ws = null
        lastWelcome = null
        stats.value = null
        history.value = emptyMap()
        if (forget) prefs.edit().remove("code").apply()
        conn.value = Conn.Idle
        discover()
    }

    private fun open() {
        retryJob?.cancel()
        ws?.cancel()
        val host = savedHost
        val code = savedCode
        val pc = lastWelcome
        conn.value = if (pc != null) Conn.Reconnecting(pc, host) else Conn.Connecting(host)
        val request = Request.Builder().url("ws://$host:$savedPort").build()
        ws = http.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(JSONObject().put("type", "hello").put("code", code).put("app", "pcdock-android/0.2").toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (webSocket === ws) handle(text)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (webSocket === ws) dropped()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (webSocket === ws) dropped()
            }
        })
    }

    private fun dropped() {
        if (!wantConnected) return
        val pc = lastWelcome
        if (pc == null) {
            // Never got in: tell the person instead of retrying forever.
            wantConnected = false
            conn.value = Conn.Failed("Couldn't reach $savedHost. Check that the agent is running on the PC and the phone is on the same Wi-Fi.")
            return
        }
        attempt++
        conn.value = Conn.Reconnecting(pc, savedHost)
        retryJob = viewModelScope.launch {
            delay((1000L shl attempt.coerceAtMost(4)).coerceAtMost(10_000L))
            if (wantConnected) open()
        }
    }

    private fun handle(text: String) {
        val j = runCatching { JSONObject(text) }.getOrNull() ?: return
        when (j.optString("type")) {
            "welcome" -> {
                val pc = parseWelcome(j)
                lastWelcome = pc
                attempt = 0
                conn.value = Conn.Live(pc)
            }
            "denied" -> {
                wantConnected = false
                ws?.close(1000, null)
                conn.value = Conn.Failed("That pairing code didn't match. Check the code in the agent window on your PC.", wrongCode = true)
            }
            "stats" -> {
                val s = parseStats(j)
                stats.value = s
                val sample = buildMap {
                    s.cpuTemp?.let { put("cpu_temp", it.toFloat()) }
                    put("cpu_load", s.cpuLoad.toFloat())
                    s.gpu?.temp?.let { put("gpu_temp", it.toFloat()) }
                    s.gpu?.load?.let { put("gpu_load", it.toFloat()) }
                    put("memory", (100 * s.memUsed / s.memTotal).toFloat())
                }
                history.update { old ->
                    val out = old.toMutableMap()
                    sample.forEach { (k, v) -> out[k] = ((old[k] ?: emptyList()) + v).takeLast(HISTORY) }
                    out
                }
            }
            "dock" -> {
                val cfg = j.optJSONObject("config") ?: return
                val parsed = runCatching { parseDock(cfg) }.getOrNull() ?: return
                prefs.edit().putString("dock", cfg.toString()).apply()
                viewModelScope.launch(Dispatchers.Main) { Dock.config = parsed }
            }
            "apps" -> {
                val a = j.optJSONArray("items") ?: return
                val pc = lastWelcome ?: return
                val updated = pc.copy(apps = List(a.length()) { a.getString(it) })
                lastWelcome = updated
                if (conn.value is Conn.Live) conn.value = Conn.Live(updated)
            }
            "procs" -> {
                val a = j.optJSONArray("items") ?: return
                procs.value = List(a.length()) {
                    val p = a.getJSONObject(it)
                    Proc(p.optInt("pid"), p.optString("name"), p.optDouble("cpu", 0.0), p.optDouble("mem", 0.0))
                }
            }
            "docker" -> {
                val a = j.optJSONArray("items") ?: return
                docker.value = DockerState(loaded = true, items = List(a.length()) {
                    val c = a.getJSONObject(it)
                    Container(c.optString("id"), c.optString("name"), c.optString("image"), c.optString("state"), c.optString("status"))
                })
            }
            "result" -> onResult(j)
        }
    }

    private fun onResult(j: JSONObject) {
        val action = pending.remove(j.optInt("id")) ?: j.optString("action")
        busy.update { it - action }
        val ok = j.optBoolean("ok")
        val message = if (j.isNull("message")) null else j.optString("message")
        when {
            action == "docker_list" && !ok -> docker.value = DockerState(loaded = true, error = message)
            action == "docker_list" -> Unit
            action.startsWith("docker_") -> {
                say(message ?: "Done", ok)
                send("docker_list")
            }
            !ok -> say(message ?: "That didn't work", false)
            action == "shutdown" || action == "restart" ->
                say(message ?: "", true, undoAction = "cancel_shutdown", undoLabel = "Cancel")
            action == "volume" || action == "brightness" -> Unit // the slider already shows it
            message != null -> say(message, true)
        }
    }

    fun send(action: String, args: Map<String, Any> = emptyMap()) {
        val socket = ws
        if (socket == null || conn.value !is Conn.Live) {
            say("Not connected to your PC", false)
            return
        }
        val id = nextId.getAndIncrement()
        pending[id] = action
        busy.update { it + action }
        if (action == "docker_list") docker.update { it.copy(loading = true) }
        val a = JSONObject()
        args.forEach { (k, v) -> a.put(k, v) }
        socket.send(JSONObject().put("type", "cmd").put("id", id).put("action", action).put("args", a).toString())
    }

    private fun say(text: String, ok: Boolean, undoAction: String? = null, undoLabel: String? = null) {
        notice.value = Notice(System.nanoTime(), text, ok, undoAction, undoLabel)
    }

    fun dismissNotice(id: Long) {
        notice.update { if (it?.id == id) null else it }
    }

    // ---------- discovery ----------

    fun discover() {
        if (searching.value) return
        viewModelScope.launch(Dispatchers.IO) {
            searching.value = true
            val results = LinkedHashMap<String, Found>()
            try {
                DatagramSocket().use { s ->
                    s.broadcast = true
                    s.soTimeout = 400
                    val msg = "PCDOCK_DISCOVER".toByteArray()
                    val targets = listOfNotNull(InetAddress.getByName("255.255.255.255"), subnetBroadcast())
                    val until = System.currentTimeMillis() + 2500
                    var sent = 0
                    val buf = ByteArray(2048)
                    while (System.currentTimeMillis() < until) {
                        if (sent < 3) {
                            targets.forEach { runCatching { s.send(DatagramPacket(msg, msg.size, it, DISCOVERY_PORT)) } }
                            sent++
                        }
                        try {
                            val p = DatagramPacket(buf, buf.size)
                            s.receive(p)
                            val r = JSONObject(String(p.data, 0, p.length))
                            if (r.optString("service") == "pcdock") {
                                val host = p.address.hostAddress ?: continue
                                results[host] = Found(r.optString("name", host), host, r.optInt("port", 8765))
                                found.value = results.values.toList()
                            }
                        } catch (_: SocketTimeoutException) {
                        } catch (_: Exception) {
                        }
                    }
                }
            } catch (_: Exception) {
            }
            found.value = results.values.toList()
            searching.value = false
        }
    }

    @Suppress("DEPRECATION")
    private fun subnetBroadcast(): InetAddress? = runCatching {
        val wifi = getApplication<Application>().applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val dhcp = wifi.dhcpInfo ?: return null
        if (dhcp.ipAddress == 0) return null
        val mask = if (dhcp.netmask != 0) dhcp.netmask else 0x00FFFFFF
        val b = (dhcp.ipAddress and mask) or mask.inv()
        InetAddress.getByAddress(ByteArray(4) { i -> (b shr (i * 8) and 0xFF).toByte() })
    }.getOrNull()

    override fun onCleared() {
        wantConnected = false
        ws?.close(1000, null)
    }
}
