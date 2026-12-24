package dev.stringdeck.data

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Build
import android.os.SystemClock
import android.view.Surface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * The PC's screen as live video, on a second connection to the agent (role "screen").
 * Frames arrive as [kind][flags][PC time µs ×8][H.264 access unit] and go straight to a hardware decoder that
 * draws on a Surface. Touches go back as small JSON messages the agent turns into mouse and keyboard input.
 */
class ScreenLink(private val host: String, private val port: Int, private val code: String) {
    data class Mon(val index: Int, val name: String, val w: Int, val h: Int)
    data class Info(val monitors: List<Mon>, val monitor: Int, val width: Int, val height: Int, val encoder: String?)
    data class Perf(
        val fps: Int = 0, val mbps: Float = 0f, val latencyMs: Int? = null, val rttMs: Int? = null,
        val decoder: String = "", val lowLatency: Boolean = false,
    )

    val info = MutableStateFlow<Info?>(null)
    val error = MutableStateFlow<String?>(null)
    val live = MutableStateFlow(false)
    val perf = MutableStateFlow(Perf())
    /** True once the first picture is on screen (the PC only sends frames when something changes). */
    val pictured = MutableStateFlow(false)

    /** PC clock minus this phone's elapsedRealtime, in µs, from the fastest sync round trip seen lately. */
    @Volatile var offsetUs: Long? = null
        private set
    private var bestRtt = Long.MAX_VALUE
    private var syncs = 0

    private val http = OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).readTimeout(0, TimeUnit.SECONDS)
        .pingInterval(10, TimeUnit.SECONDS).build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile private var ws: WebSocket? = null
    @Volatile var decoder: Decoder? = null
        set(value) { field = value; value?.let { perf.value = perf.value.copy(decoder = it.name, lowLatency = it.lowLatency) } }

    private val shown = AtomicLong(0)
    private val bytes = AtomicLong(0)
    private val latSum = AtomicLong(0)
    private val latN = AtomicLong(0)
    var monitor = 0
        private set
    var fps = 60
    var mbps = 12

    fun open() {
        error.value = null
        val req = Request.Builder().url("ws://$host:$port").build()
        val socket = http.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                live.value = true
                sync()
                if (decoder != null) start(monitor)
            }

            override fun onMessage(webSocket: WebSocket, text: String) = handle(JSONObject(text))

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = gone("The PC closed the screen")

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                android.util.Log.w("StringDeckScreen", "connection failed", t)
                gone("Lost the connection to the PC")
            }
        })
        // The hello must be the first message: queue it now, before anything else can call send().
        socket.send(JSONObject().put("type", "hello").put("code", code).put("app", "stringdeck-android/${dev.stringdeck.BuildConfig.VERSION_NAME}")
            .put("role", "screen").toString())
        ws = socket
        scope.launch { // once a second: frame rate, bitrate, delay; and keep the clocks in step
            var tick = 0
            while (isActive) {
                delay(1000)
                val n = latN.getAndSet(0)
                perf.value = perf.value.copy(
                    fps = shown.getAndSet(0).toInt(),
                    mbps = bytes.getAndSet(0) * 8 / 1_000_000f,
                    latencyMs = if (n > 0) (latSum.getAndSet(0) / n / 1000).toInt() else perf.value.latencyMs,
                    rttMs = if (bestRtt < Long.MAX_VALUE) (bestRtt / 1000).toInt() else null,
                )
                val pf = perf.value
                android.util.Log.i("StringDeckScreen", "fps=${pf.fps} mbps=${"%.1f".format(pf.mbps)} lat=${pf.latencyMs} rtt=${pf.rttMs} q=${decoder?.queued ?: -1}")
                if (++tick % 2 == 0 || syncs < 8) sync()
            }
        }
    }

    // ---------- video: its own TCP connection, read on its own thread ----------

    @Volatile private var video: Socket? = null
    @Volatile private var videoKey = ""

    private fun openVideo(port: Int, token: String) {
        val key = "$port/$token"
        if (key == videoKey) return // that connection's thread is already running, and reconnects by itself
        videoKey = key
        Thread({
            var tries = 0
            while (ws != null && videoKey == key && tries < 20) {
                try {
                    val sock = Socket()
                    sock.tcpNoDelay = true
                    sock.receiveBufferSize = 4 shl 20
                    sock.connect(InetSocketAddress(host, port), 4000)
                    sock.getOutputStream().apply { write(token.toByteArray()); flush() }
                    video = sock
                    tries = 0
                    val input = DataInputStream(BufferedInputStream(sock.getInputStream(), 1 shl 20))
                    while (ws != null && videoKey == key) {
                        val len = input.readInt()
                        val flags = input.readByte().toInt()
                        val at = input.readLong()
                        if (len <= 0 || len > 16 shl 20) throw java.io.IOException("bad frame length $len")
                        val au = ByteArray(len)
                        input.readFully(au)
                        bytes.addAndGet(len + 13L)
                        decoder?.feed(au, (flags and 1) == 1, at)
                    }
                } catch (e: Exception) {
                    android.util.Log.w("StringDeckScreen", "video socket: ${e.message}")
                } finally {
                    runCatching { video?.close() }
                    video = null
                }
                // Dropped (the network fell behind, or a blip): connect again; the PC sends a fresh keyframe.
                decoder?.waitForKeyframe()
                tries++
                Thread.sleep(300)
            }
        }, "screen-video").apply { priority = Thread.MAX_PRIORITY; start() }
    }

    private fun gone(msg: String) {
        if (ws == null) return
        live.value = false
        error.value = msg
    }

    fun close() {
        val w = ws
        ws = null
        w?.close(1000, null)
        videoKey = ""
        runCatching { video?.close() }
        scope.cancel()
    }

    private fun handle(m: JSONObject) {
        when (m.optString("t")) {
            "info" -> {
                val mons = m.optJSONArray("monitors") ?: JSONArray()
                info.value = Info(
                    (0 until mons.length()).map { i ->
                        val o = mons.getJSONObject(i)
                        Mon(o.optInt("index"), o.optString("name"), o.optInt("w"), o.optInt("h"))
                    },
                    m.optInt("monitor"), m.optInt("width", 1920), m.optInt("height", 1080),
                    m.optString("encoder").ifEmpty { null },
                )
                monitor = m.optInt("monitor")
                m.optJSONObject("video")?.let { v -> openVideo(v.optInt("port"), v.optString("token")) }
            }
            "error" -> error.value = m.optString("message")
            "" -> if (m.optString("type") == "denied") error.value = "The PC refused the screen: ${m.optString("reason")}"
            "sync" -> {
                val now = nowUs()
                val sent = m.optLong("c")
                val rtt = now - sent
                // The sync with the shortest round trip gives the best estimate of the PC's clock.
                // Now and then take a fresh one anyway, so clock drift can't build up.
                if (rtt >= 0 && (offsetUs == null || rtt <= bestRtt || ++syncs % 15 == 0)) {
                    bestRtt = rtt
                    offsetUs = m.optLong("s") - (sent + now) / 2
                }
                syncs++
            }
        }
    }

    private fun sync() { ws?.send(JSONObject().put("t", "sync").put("c", nowUs()).toString()) }

    fun nowUs() = SystemClock.elapsedRealtimeNanos() / 1000

    /** The PC's clock right now, as best this phone can tell (µs), or null before the first sync. */
    fun pcNowUs(): Long? = offsetUs?.let { nowUs() + it }

    fun start(index: Int, why: String? = null) {
        monitor = index
        decoder?.waitForKeyframe()
        send(JSONObject().put("t", "start").put("monitor", index).put("fps", fps).put("mbps", mbps).apply { if (why != null) put("why", why) })
    }

    /** A frame reached the screen: count it and how long it took since the PC handed it to the network. */
    internal fun onShown(atUs: Long) {
        shown.incrementAndGet()
        if (!pictured.value) pictured.value = true
        pcNowUs()?.let { now ->
            val lat = now - atUs
            if (lat in 0..2_000_000) { latSum.addAndGet(lat); latN.incrementAndGet() }
        }
    }

    // ---------- input ----------

    fun send(o: JSONObject) { ws?.send(o.toString()) }
    fun move(x: Float, y: Float) = send(JSONObject().put("t", "move").put("x", x.toDouble()).put("y", y.toDouble()))
    fun rel(dx: Float, dy: Float) = send(JSONObject().put("t", "rel").put("dx", dx.toDouble()).put("dy", dy.toDouble()))
    fun button(b: String, down: Boolean) = send(JSONObject().put("t", "button").put("b", b).put("down", down))
    fun click(b: String = "left", x: Float? = null, y: Float? = null) = send(JSONObject().put("t", "click").put("b", b)
        .apply { if (x != null && y != null) put("x", x.toDouble()).put("y", y.toDouble()) })
    fun scroll(dx: Float, dy: Float) = send(JSONObject().put("t", "scroll").put("dx", dx.toDouble()).put("dy", dy.toDouble()))
    /** Zoom inside the app under the pointer (the PC picks Ctrl, Alt or the bare wheel to suit it): notches, + = in. */
    fun zoom(d: Float, x: Float? = null, y: Float? = null) = send(JSONObject().put("t", "zoom").put("d", d.toDouble())
        .apply { if (x != null && y != null) put("x", x.toDouble()).put("y", y.toDouble()) })
    fun zoomEnd() = send(JSONObject().put("t", "zoom_end"))
    fun key(k: String) = send(JSONObject().put("t", "key").put("k", k))
    fun combo(vararg keys: String) = send(JSONObject().put("t", "combo").put("keys", JSONArray(keys.toList())))
    fun text(s: String) = send(JSONObject().put("t", "text").put("s", s))
}

/** Hardware H.264 decoder drawing straight onto a Surface, with Android's low-latency mode when the chip has it. */
class Decoder(surface: Surface, width: Int, height: Int, private val link: ScreenLink) {
    private val codec: MediaCodec = MediaCodec.createDecoderByType(MIME)
    val name: String = codec.name
    val lowLatency: Boolean = Build.VERSION.SDK_INT >= 30 && runCatching {
        codec.codecInfo.getCapabilitiesForType(MIME).isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_LowLatency)
    }.getOrDefault(false)
    private val input = LinkedBlockingQueue<Pair<ByteArray, Long>>()
    @Volatile private var running = true
    @Volatile private var needKey = true
    private val inThread: Thread
    private val outThread: Thread

    init {
        val fmt = MediaFormat.createVideoFormat(MIME, width, height)
        if (lowLatency) fmt.setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
        fmt.setInteger(MediaFormat.KEY_PRIORITY, 0)
        fmt.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 4 * 1024 * 1024)
        codec.configure(fmt, surface, null, 0)
        codec.start()
        inThread = Thread({ feedLoop() }, "screen-in").apply { priority = Thread.MAX_PRIORITY; start() }
        outThread = Thread({ drainLoop() }, "screen-out").apply { priority = Thread.MAX_PRIORITY; start() }
    }

    val queued get() = input.size

    fun waitForKeyframe() { needKey = true; input.clear() }

    fun feed(au: ByteArray, key: Boolean, atUs: Long) {
        if (needKey && !key) return
        needKey = false
        // A burst after a network stall is caught up by decoding without showing (see drainLoop). Only when frames
        // keep piling up for about two seconds is the decoder really too slow: drop them and start from a keyframe.
        if (input.size > 120) { input.clear(); if (!key) { needKey = true; link.start(link.monitor, "decoder behind"); return } }
        input.offer(au to atUs)
    }

    private fun feedLoop() {
        while (running) {
            val (au, at) = input.poll(50, TimeUnit.MILLISECONDS) ?: continue
            var idx = -1
            while (running && idx < 0) idx = runCatching { codec.dequeueInputBuffer(10_000) }.getOrDefault(-1)
            if (!running) break
            runCatching {
                val buf = codec.getInputBuffer(idx)!!
                buf.clear()
                buf.put(au)
                codec.queueInputBuffer(idx, 0, au.size, at, 0)
            }
        }
    }

    private fun drainLoop() {
        val info = MediaCodec.BufferInfo()
        while (running) {
            val idx = runCatching { codec.dequeueOutputBuffer(info, 10_000) }.getOrDefault(-1)
            if (idx >= 0) {
                // Newer frames already waiting: decode this one but don't show it, so a burst is caught up at once.
                val show = input.isEmpty()
                runCatching { codec.releaseOutputBuffer(idx, show) }
                if (show) link.onShown(info.presentationTimeUs)
            }
        }
    }

    fun release() {
        running = false
        inThread.join(300)
        outThread.join(300)
        runCatching { codec.stop() }
        runCatching { codec.release() }
    }

    companion object { const val MIME = "video/avc" }
}
