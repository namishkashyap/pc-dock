package dev.stringdeck.data

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.net.wifi.WifiManager
import android.provider.OpenableColumns
import android.util.Base64
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.stringdeck.ui.theme.Dock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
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
/** A PC that answered on this network. [canAsk]: its agent takes pairing requests, so no code needs typing. */
data class Found(val name: String, val host: String, val port: Int, val canAsk: Boolean = false)

/** A pairing request on its way: [match] once the PC is asking (the same digits show on both screens), [error] if it failed. */
data class PairAsk(val pc: Found, val match: String? = null, val error: String? = null)
data class Transfer(val name: String, val sent: Long, val total: Long, val index: Int, val count: Int)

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
    val notice = MutableStateFlow<Notice?>(null)
    val found = MutableStateFlow<List<Found>>(emptyList())
    val searching = MutableStateFlow(false)
    val pairing = MutableStateFlow<PairAsk?>(null)
    private var pairSocket: WebSocket? = null
    val busy = MutableStateFlow<Set<String>>(emptySet())
    val launcher = MutableStateFlow<List<LauncherItem>>(emptyList())
    val icons = MutableStateFlow<Map<String, ImageBitmap>>(emptyMap())
    val installed = MutableStateFlow<List<InstalledApp>?>(null)
    val keyPages = MutableStateFlow<List<KeyPage>?>(null)
    val layouts = MutableStateFlow<List<KeyLayout>?>(null)
    @Volatile private var recorded: List<String>? = null
    val clips = MutableStateFlow<List<Clip>>(emptyList())
    val transfer = MutableStateFlow<Transfer?>(null)
    val latency = MutableStateFlow<Int?>(null)
    val savedPcs = MutableStateFlow<List<SavedPc>>(emptyList())
    /** What the PC is playing, and its album art (the latest picture only). */
    val media = MutableStateFlow(MediaState(false))
    val mediaArt = MutableStateFlow<Pair<String, android.graphics.Bitmap>?>(null)
    private val pcMedia by lazy { PcMediaSession(getApplication()) { a, args -> send(a, args) } }

    /** The assistant: its overlay state, the mic level (drives the orb) and whether answers are spoken. */
    val assistant = MutableStateFlow(AssistantUi())
    val voiceLevel = MutableStateFlow(0f)
    val speakReplies = MutableStateFlow(true)
    private var asstTimeout: Job? = null
    /** The page under Home: its wallpaper and look, kept on the phone. */
    val ambient = Ambient(app).also { a -> viewModelScope.launch(Dispatchers.IO) { a.load() } }
    val updater = Updater(app, viewModelScope)
    val focus = Focus(app).also { f -> viewModelScope.launch(Dispatchers.IO) { f.load() } }

    /** Focus's log as a CSV in the PC's Downloads. */
    fun sendFocusLog() {
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            val file = java.io.File(app.cacheDir, "string-deck-hours-${java.time.LocalDate.now()}.csv")
            runCatching { file.writeText(focus.csv()) }.onFailure { say("Couldn't write the log", false); return@launch }
            sendFiles(listOf(Uri.fromFile(file)))
        }
    }

    /** Ask the PC for its desktop wallpaper (for the page under Home). */
    fun requestWallpaper() {
        if (conn.value is Conn.Live) send("get_wallpaper") else ambient.pcNote = "Connect to the PC to use its wallpaper."
    }

    /** A photo picked on the phone becomes the page's wallpaper. */
    fun pickPhoto(uri: android.net.Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            if (!runCatching { ambient.setPhoto(getApplication(), uri) }.getOrDefault(false)) tell("Couldn't open that photo")
        }
    }

    private val voice by lazy {
        Voice(getApplication(),
            onPartial = { t -> assistant.update { it.copy(heard = t) } },
            onLevel = { voiceLevel.value = it },
            onFinal = { t -> ask(t) },
            onError = { e -> assistant.update { if (it.phase == AsstPhase.Listening) it.copy(phase = AsstPhase.Error, error = e) else it } },
            onSpeaking = { on -> assistant.update { it.copy(speaking = on) } })
    }

    private val waiters = ConcurrentHashMap<Int, CompletableDeferred<JSONObject>>()
    private val iconRequests = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var fileReady: CompletableDeferred<JSONObject>? = null
    private val iconDir by lazy { File(app.filesDir, "icons").apply { mkdirs() } }
    private val quiet = setOf("assistant", "media_toggle", "media_play", "media_pause", "media_next", "media_prev", "media_seek",
        "media_skip", "media_select", "get_icon", "get_installed", "ping", "file_chunk", "file_begin", "file_end", "get_clips", "move_app", "set_tiles", "stream_watch")

    /** The stream as OBS reports it, and a small picture of each scene. Both arrive only while [watchStream] is on. */
    val stream = MutableStateFlow(StreamState())
    val shots = MutableStateFlow<Map<String, ImageBitmap>>(emptyMap())
    private var watching = false
    /** The app shows only the Stream page, for people who use the phone as a stream deck. */
    val streamOnly = MutableStateFlow(prefs.getBoolean("stream_only", false))
    /** The Stream page is also a slide beside Home. */
    val streamSlide = MutableStateFlow(prefs.getBoolean("stream_slide", true))

    fun changeStreamOnly(on: Boolean) { streamOnly.value = on; prefs.edit().putBoolean("stream_only", on).apply() }
    fun changeStreamSlide(on: Boolean) { streamSlide.value = on; prefs.edit().putBoolean("stream_slide", on).apply() }

    fun watchStream(on: Boolean) {
        if (on == watching) return
        watching = on
        if (conn.value is Conn.Live) send("stream_watch", mapOf("on" to on))
    }

    val savedHost: String get() = prefs.getString("host", "") ?: ""
    val savedPort: Int get() = prefs.getInt("port", 8765)
    val savedCode: String get() = prefs.getString("code", "") ?: ""

    init {
        savedPcs.value = loadPcs()
        speakReplies.value = prefs.getBoolean("asst_speak", true)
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
        clearMedia()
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
                webSocket.send(JSONObject().put("type", "hello").put("code", code).put("app", "stringdeck-android/${dev.stringdeck.BuildConfig.VERSION_NAME}")
                    .put("tiles", JSONArray(dev.stringdeck.ui.theme.TileIds)).toString()) // so the PC sends a Home this app can draw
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

    private fun clearMedia() {
        stream.value = StreamState()
        shots.value = emptyMap()
        media.value = MediaState(false)
        viewModelScope.launch(Dispatchers.Main) { pcMedia.update(null, null) }
    }

    private fun dropped() {
        clearMedia()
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
                rememberPc(SavedPc(pc.name, savedHost, savedPort, savedCode, pc.mac))
                if (watching) send("stream_watch", mapOf("on" to true))
            }
            "denied" -> {
                wantConnected = false
                ws?.close(1000, null)
                conn.value = if (savedCode.length == 32) Conn.Failed("This PC no longer knows this phone. Pair it again.")
                else Conn.Failed("That pairing code didn't match. Check the code in the agent window on your PC.", wrongCode = true)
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
            "launcher" -> {
                val a = j.optJSONArray("items") ?: return
                val items = List(a.length()) { parseLauncherItem(a.getJSONObject(it)) }
                keyPages.value = parseKeyPages(j.optJSONArray("pages"))
                launcher.value = items
                items.mapNotNull { it.icon }.forEach(::requestIcon)
            }
            "layouts" -> layouts.value = parseLayouts(j.optJSONArray("items"))
            "recorded" -> recorded = j.optJSONArray("keys")?.let { a -> List(a.length()) { a.optString(it) } }
            "icon" -> {
                val key = j.optString("key")
                val b64 = if (j.isNull("png")) null else j.optString("png")
                if (b64 == null) return
                val bytes = Base64.decode(b64, Base64.DEFAULT)
                runCatching { File(iconDir, iconFile(key)).writeBytes(bytes) }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { bmp -> icons.update { it + (key to bmp.asImageBitmap()) } }
            }
            "installed" -> {
                val a = j.optJSONArray("items") ?: return
                installed.value = List(a.length()) { val o = a.getJSONObject(it); InstalledApp(o.optString("name"), o.optString("id")) }
            }
            "clip" -> {
                val c = parseClip(j)
                clips.update { old -> (old.filter { it.text != c.text } + c).takeLast(20) }
                if (c.fromPc && Dock.config.behavior.clipAutoCopy) viewModelScope.launch(Dispatchers.Main) { copyToPhone(c.text, quietly = true) }
            }
            "clip_history" -> {
                val a = j.optJSONArray("items") ?: return
                clips.value = List(a.length()) { parseClip(a.getJSONObject(it)) }
            }
            "stream" -> {
                val s = runCatching { parseStream(j) }.getOrNull() ?: return
                stream.value = s
                shots.update { old -> if (old.keys.all { it in s.scenes }) old else old.filterKeys { it in s.scenes } }
            }
            "stream_shot" -> {
                val bytes = runCatching { Base64.decode(j.optString("jpg"), Base64.DEFAULT) }.getOrNull() ?: return
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return
                shots.update { it + (j.optString("scene") to bmp.asImageBitmap()) }
            }
            "media" -> {
                val m = parseMedia(j)
                media.value = m
                viewModelScope.launch(Dispatchers.Main) { pcMedia.update(m, mediaArt.value?.takeIf { it.first == m.art }?.second) }
            }
            "media_art" -> {
                val bytes = runCatching { Base64.decode(j.optString("data"), Base64.DEFAULT) }.getOrNull() ?: return
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return
                mediaArt.value = j.optString("key") to bmp
                val m = media.value
                if (m.art == j.optString("key")) viewModelScope.launch(Dispatchers.Main) { pcMedia.update(m, bmp) }
            }
            "wallpaper" -> {
                val bytes = if (j.isNull("data")) null else runCatching { Base64.decode(j.optString("data"), Base64.DEFAULT) }.getOrNull()
                viewModelScope.launch(Dispatchers.Main) { ambient.setPc(bytes) }
            }
            "file_ready" -> fileReady?.complete(j)
            "assistant" -> {
                asstTimeout?.cancel()
                val ui = parseAssistant(j, assistant.value)
                assistant.value = ui
                if (speakReplies.value && ui.open) viewModelScope.launch(Dispatchers.Main) { voice.speak(ui.say) }
            }
            "result" -> onResult(j)
        }
    }

    private fun parseClip(o: JSONObject) = Clip(o.optString("text"), o.optLong("at"), o.optString("from") != "phone")

    // ---------- launcher ----------

    private fun iconFile(key: String) = java.security.MessageDigest.getInstance("SHA-1")
        .digest(key.toByteArray()).joinToString("") { "%02x".format(it) } + ".png"

    /** Show an app's icon: from the phone's cache if it has it, otherwise ask the PC once. */
    fun requestIcon(key: String) {
        if (icons.value.containsKey(key) || !iconRequests.add(key)) return
        viewModelScope.launch(Dispatchers.IO) {
            val f = File(iconDir, iconFile(key))
            val bmp = if (f.exists()) BitmapFactory.decodeFile(f.path) else null
            if (bmp != null) icons.update { it + (key to bmp.asImageBitmap()) }
            else if (conn.value is Conn.Live) send("get_icon", mapOf("key" to key))
            else iconRequests.remove(key)
        }
    }

    /** A change that a form waits for: [done] gets null when it worked, or what went wrong. */
    fun ask(action: String, args: Map<String, Any>, done: (String?) -> Unit) {
        viewModelScope.launch {
            val r = request(action, args)
            when {
                r == null -> done("The PC didn't answer. Try again.")
                !r.optBoolean("ok") -> done(r.optString("message").ifBlank { "That didn't work" })
                else -> { done(null); if (!r.isNull("message")) say(r.optString("message"), true) }
            }
        }
    }

    /** Waits for one shortcut on the PC's keyboard, ten seconds at most; null when nothing was pressed. */
    fun recordKeys(done: (List<String>?) -> Unit) {
        viewModelScope.launch {
            recorded = null
            val r = request("record_keys", timeoutMs = 14_000)
            if (r != null && !r.optBoolean("ok")) say(r.optString("message"), false)
            done(recorded)
        }
    }

    fun loadInstalled(refresh: Boolean = false) {
        if (refresh) installed.value = null
        send("get_installed", if (refresh) mapOf("refresh" to true) else emptyMap())
    }

    // ---------- clipboard ----------

    fun copyToPhone(text: String, quietly: Boolean = false) {
        val cm = getApplication<Application>().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("From PC", text))
        if (!quietly) say("Copied on this phone", true)
    }

    // ---------- requests with an answer ----------

    private suspend fun request(action: String, args: Map<String, Any> = emptyMap(), timeoutMs: Long = 20_000): JSONObject? {
        val socket = ws ?: return null
        if (conn.value !is Conn.Live) return null
        val id = nextId.getAndIncrement()
        val d = CompletableDeferred<JSONObject>()
        waiters[id] = d
        pending[id] = action
        val a = JSONObject()
        args.forEach { (k, v) -> a.put(k, v) }
        socket.send(JSONObject().put("type", "cmd").put("id", id).put("action", action).put("args", a).toString())
        return withTimeoutOrNull(timeoutMs) { d.await() }.also { waiters.remove(id) }
    }

    fun ping() {
        viewModelScope.launch {
            val t = System.nanoTime()
            val r = request("ping", timeoutMs = 5000)
            latency.value = if (r != null) ((System.nanoTime() - t) / 1_000_000).toInt().coerceAtLeast(1) else null
        }
    }

    // ---------- sending files and text from the share sheet ----------

    fun shareText(text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        val url = Regex("""^https?://\S+$""").matches(t)
        whenLive { if (url) send("open_url", mapOf("url" to t)) else send("set_clipboard", mapOf("text" to t)) }
    }

    fun sendFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        whenLive { viewModelScope.launch(Dispatchers.IO) { uploadAll(uris) } }
    }

    /** Run now if connected, or as soon as the connection comes up (within a minute). */
    private fun whenLive(block: () -> Unit) {
        if (conn.value is Conn.Live) return block()
        say("Waiting for your PC…", true)
        viewModelScope.launch {
            val ok = withTimeoutOrNull(60_000) { conn.first { it is Conn.Live } } != null
            if (ok) block() else say("Couldn't reach your PC, nothing was sent", false)
        }
    }

    private suspend fun uploadAll(uris: List<Uri>) {
        val cr = getApplication<Application>().contentResolver
        var last: String? = null
        uris.forEachIndexed { i, uri ->
            var name = if (uri.scheme == "file") uri.lastPathSegment ?: "file" else "file"
            var size = -1L
            runCatching {
                cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        name = c.getString(0) ?: name
                        if (!c.isNull(1)) size = c.getLong(1)
                    }
                }
            }
            if (size <= 0) size = runCatching { cr.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L }.getOrDefault(-1L)
            if (size <= 0) { say("Couldn't read $name", false); return@forEachIndexed }
            transfer.value = Transfer(name, 0, size, i, uris.size)
            val ready = CompletableDeferred<JSONObject>()
            fileReady = ready
            val begin = request("file_begin", mapOf("name" to name, "size" to size))
            if (begin == null || !begin.optBoolean("ok")) {
                transfer.value = null
                say(begin?.optString("message") ?: "Your PC didn't answer", false)
                return
            }
            val tid = withTimeoutOrNull(5000) { ready.await() }?.optString("id") ?: run { transfer.value = null; return }
            var sent = 0L
            val ok = runCatching {
                cr.openInputStream(uri)!!.use { input ->
                    val buf = ByteArray(192 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        val r = request("file_chunk", mapOf("id" to tid, "data" to Base64.encodeToString(buf, 0, n, Base64.NO_WRAP)))
                        if (r == null || !r.optBoolean("ok")) error(r?.optString("message") ?: "The connection dropped")
                        sent += n
                        transfer.value = Transfer(name, sent, size, i, uris.size)
                    }
                }
            }
            if (ok.isFailure) {
                request("file_cancel", mapOf("id" to tid))
                transfer.value = null
                say("Sending $name failed: ${ok.exceptionOrNull()?.message}", false)
                return
            }
            val end = request("file_end", mapOf("id" to tid))
            last = end?.optString("message")
            if (end?.optBoolean("ok") != true) { transfer.value = null; say(last ?: "Sending $name failed", false); return }
        }
        transfer.value = null
        val text = if (uris.size > 1) "Sent ${uris.size} files to Downloads\\String Deck" else last ?: "Sent"
        say(text, true, undoAction = "show_last_file", undoLabel = "Show on PC")
    }

    // ---------- saved PCs, switching and Wake-on-LAN ----------

    private fun loadPcs(): List<SavedPc> = runCatching {
        val a = JSONArray(prefs.getString("pcs", "[]"))
        List(a.length()) {
            val o = a.getJSONObject(it)
            SavedPc(o.optString("name"), o.optString("host"), o.optInt("port", 8765), o.optString("code"),
                o.optString("mac").takeIf { m -> m.isNotBlank() })
        }
    }.getOrDefault(emptyList())

    private fun storePcs(list: List<SavedPc>) {
        savedPcs.value = list
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("name", it.name).put("host", it.host).put("port", it.port).put("code", it.code).put("mac", it.mac ?: "")) }
        prefs.edit().putString("pcs", a.toString()).apply()
    }

    private fun rememberPc(pc: SavedPc) {
        val old = savedPcs.value.firstOrNull { it.host == pc.host }
        storePcs(listOf(pc.copy(mac = pc.mac ?: old?.mac)) + savedPcs.value.filter { it.host != pc.host })
    }

    fun forgetPc(host: String) = storePcs(savedPcs.value.filter { it.host != host })

    fun switchTo(pc: SavedPc) {
        if (pc.host == savedHost && conn.value is Conn.Live) return
        launcher.value = emptyList()
        clips.value = emptyList()
        connect(pc.host, pc.port, pc.code)
    }

    /** Wake-on-LAN: the "magic packet" (6 x FF, then the MAC 16 times) broadcast on ports 9 and 7. */
    fun wake(pc: SavedPc) {
        val mac = pc.mac?.split(":", "-")?.mapNotNull { it.toIntOrNull(16)?.toByte() }
        if (mac == null || mac.size != 6) { say("Connect to ${pc.name} once first, so the phone learns how to wake it", false); return }
        viewModelScope.launch(Dispatchers.IO) {
            val packet = ByteArray(6) { 0xFF.toByte() } + ByteArray(96) { mac[it % 6] }
            runCatching {
                DatagramSocket().use { s ->
                    s.broadcast = true
                    listOfNotNull(InetAddress.getByName("255.255.255.255"), subnetBroadcast()).forEach { addr ->
                        listOf(9, 7).forEach { port -> s.send(DatagramPacket(packet, packet.size, addr, port)) }
                    }
                }
            }.onSuccess { say("Wake signal sent to ${pc.name}", true) }.onFailure { say("Couldn't send the wake signal", false) }
        }
    }

    private fun onResult(j: JSONObject) {
        val id = j.optInt("id")
        val action = pending.remove(id) ?: j.optString("action")
        busy.update { it - action }
        waiters.remove(id)?.let { it.complete(j); return }
        if (action == "get_icon" && !j.optBoolean("ok")) return
        if (action == "assistant") {
            if (!j.optBoolean("ok")) {
                asstTimeout?.cancel()
                assistant.update { it.copy(phase = AsstPhase.Error, error = j.optString("message").ifBlank { "That didn't work" }) }
            }
            return
        }
        if (action in quiet && j.optBoolean("ok")) return
        if (action == "stream_watch") { stream.value = StreamState(obs = "old"); return } // a String Deck from before streaming
        val ok = j.optBoolean("ok")
        val message = if (j.isNull("message")) null else j.optString("message")
        when {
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
            if (action !in quiet) say("Not connected to your PC", false)
            return
        }
        val id = nextId.getAndIncrement()
        pending[id] = action
        busy.update { it + action }
        val a = JSONObject()
        args.forEach { (k, v) -> a.put(k, v) }
        socket.send(JSONObject().put("type", "cmd").put("id", id).put("action", action).put("args", a).toString())
    }

    private fun say(text: String, ok: Boolean, undoAction: String? = null, undoLabel: String? = null) {
        notice.value = Notice(System.nanoTime(), text, ok, undoAction, undoLabel)
    }

    fun tell(text: String) = say(text, false)

    fun dismissNotice(id: Long) {
        notice.update { if (it?.id == id) null else it }
    }

    // ---------- pairing by asking ----------

    /** Asks [pc] to let this phone in: the PC shows a Yes/No question; a Yes sends back this phone's own key. */
    fun askToPair(pc: Found) {
        pairSocket?.cancel()
        pairing.value = PairAsk(pc)
        val ctx = getApplication<Application>()
        val phone = runCatching { android.provider.Settings.Global.getString(ctx.contentResolver, "device_name") }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: android.os.Build.MODEL
        val request = Request.Builder().url("ws://${pc.host}:${pc.port}").build()
        var socket: WebSocket? = null
        socket = http.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(JSONObject().put("type", "pair_request").put("name", phone).put("app", "stringdeck-android/${dev.stringdeck.BuildConfig.VERSION_NAME}").toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (webSocket !== pairSocket) return
                val j = runCatching { JSONObject(text) }.getOrNull() ?: return
                when (j.optString("type")) {
                    "pair_wait" -> pairing.update { it?.copy(match = j.optString("match")) }
                    "paired" -> {
                        pairSocket = null
                        webSocket.close(1000, null)
                        pairing.value = null
                        viewModelScope.launch(Dispatchers.Main) {
                            launcher.value = emptyList()
                            clips.value = emptyList()
                            connect(pc.host, pc.port, j.optString("key"))
                        }
                    }
                    "denied" -> failPair(webSocket, j.optString("reason").ifBlank { "The PC said no." })
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) =
                failPair(webSocket, "Couldn't reach ${pc.name}. Check that String Deck is running on it.")

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) =
                failPair(webSocket, "${pc.name} closed the connection. Try again.")
        })
        pairSocket = socket
    }

    private fun failPair(webSocket: WebSocket, reason: String) {
        if (webSocket !== pairSocket) return
        pairSocket = null
        webSocket.cancel()
        pairing.update { it?.copy(error = reason) }
    }

    fun cancelPair() {
        pairSocket?.cancel()
        pairSocket = null
        pairing.value = null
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
                    val msg = "STRINGDECK_DISCOVER".toByteArray()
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
                            if (r.optString("service") == "stringdeck") {
                                val host = p.address.hostAddress ?: continue
                                results[host] = Found(r.optString("name", host), host, r.optInt("port", 8765), r.optBoolean("pair"))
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

    // ---------- assistant ----------

    /** Open the assistant; listen straight away when asked to (the orb), or wait for a tap on the mic. */
    fun openAssistant(listen: Boolean) {
        assistant.update { if (it.phase == AsstPhase.Thinking) it.copy(open = true) else AssistantUi(open = true) }
        if (listen) listen()
    }

    fun closeAssistant() {
        asstTimeout?.cancel()
        voice.cancel()
        voice.stopSpeaking()
        assistant.value = AssistantUi()
    }

    fun listen() {
        if (!voice.canListen) {
            assistant.update { it.copy(open = true, phase = AsstPhase.Error, error = "This phone has no speech recognition; type instead.") }
            return
        }
        assistant.update { it.copy(open = true, phase = AsstPhase.Listening, heard = "", say = "", steps = emptyList(), undo = emptyList(), error = null) }
        voice.listen()
    }

    fun stopListening() = voice.stop()

    fun micDenied() = assistant.update {
        it.copy(open = true, phase = AsstPhase.Error, error = "Allow the microphone to talk to me; you can still type.")
    }

    /** Send what was said or typed to the PC's assistant. */
    fun ask(text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        voice.cancel()
        if (conn.value !is Conn.Live) {
            assistant.update { it.copy(open = true, phase = AsstPhase.Error, heard = t, error = "Not connected to your PC.") }
            return
        }
        assistant.update { it.copy(open = true, phase = AsstPhase.Thinking, heard = t, say = "", steps = emptyList(), undo = emptyList(), error = null) }
        send("assistant", mapOf("text" to t))
        asstTimeout?.cancel()
        asstTimeout = viewModelScope.launch {
            delay(15_000)
            assistant.update { if (it.phase == AsstPhase.Thinking) it.copy(phase = AsstPhase.Error, error = "The PC didn't answer.") else it }
        }
    }

    fun undoAssistant() {
        val cmds = assistant.value.undo
        cmds.forEach { send(it.action, it.args) }
        // Say what came back, not a list of what happened before.
        val what = it@{ c: AsstCmd ->
            when (c.action) {
                "volume" -> "Volume back to ${(c.args["level"] as? Number)?.toInt() ?: "where it was"}%"
                "brightness" -> "Brightness back to ${(c.args["level"] as? Number)?.toInt() ?: "where it was"}%"
                "cancel_shutdown" -> "Restart cancelled"
                "toggle_mute" -> "Mute undone"
                else -> "Undone"
            }
        }
        val steps = cmds.map { AsstStep(true, what(it)) }.distinct()
        assistant.update { it.copy(undo = emptyList(), steps = steps, say = steps.firstOrNull()?.text?.plus(".") ?: "Undone.") }
    }

    fun setSpeakReplies(on: Boolean) {
        speakReplies.value = on
        prefs.edit().putBoolean("asst_speak", on).apply()
        if (!on) voice.stopSpeaking()
    }

    override fun onCleared() {
        runCatching { voice.release() }
        runCatching { pcMedia.release() }
        wantConnected = false
        ws?.close(1000, null)
        pairSocket?.cancel()
    }
}
