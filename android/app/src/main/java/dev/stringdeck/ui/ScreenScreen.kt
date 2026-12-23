package dev.stringdeck.ui

import androidx.compose.material.icons.outlined.Swipe
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.ln
import android.content.Context
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.FitScreen
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Monitor
import androidx.compose.material.icons.outlined.Mouse
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.ViewSidebar
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.stringdeck.data.Decoder
import dev.stringdeck.data.ScreenLink
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.T
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

private enum class Pointer { Touch, Trackpad }

/** What fingers do on the PC's screen. Kept on this phone. */
private class Gestures(context: Context) {
    private val prefs = context.getSharedPreferences("screen", Context.MODE_PRIVATE)
    var oneScroll by mutableStateOf(prefs.getBoolean("oneScroll", true)); private set
    var pinchApp by mutableStateOf(prefs.getBoolean("pinchApp", true)); private set
    var speed by mutableStateOf(prefs.getString("speed", "normal") ?: "normal"); private set
    /** The reminder under the picture shows the first few times the screen is opened. */
    val hint: Boolean = prefs.getInt("hints", 0) < 4
    init { if (hint) prefs.edit().putInt("hints", prefs.getInt("hints", 0) + 1).apply() }
    fun changeOne(scroll: Boolean) { oneScroll = scroll; prefs.edit().putBoolean("oneScroll", scroll).apply() }
    fun changePinch(app: Boolean) { pinchApp = app; prefs.edit().putBoolean("pinchApp", app).apply() }
    fun changeSpeed(v: String) { speed = v; prefs.edit().putString("speed", v).apply() }
}

/**
 * The PC's screen, live, filling the phone. Keys on the left and tools on the right sit in the space a 16:9 PC
 * screen leaves on a 20:9 phone, so they never cover the picture.
 *
 * Touch mode: tap = click there, one finger = scroll (or drag, if chosen), hold = right-click, hold then move = drag.
 * Trackpad mode: slide = move the pointer, tap = click, hold then slide = drag.
 * Both: two fingers = scroll (or move the picture, when it is zoomed), two-finger tap = right-click, pinch = zoom inside
 * the PC's app, three-finger pinch = zoom the picture (the two can be swapped in Gestures).
 */
@Composable
fun ScreenScreen(host: String, port: Int, code: String, light: Brightness, onExit: () -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    val link = remember(host, port, code, attempt) { ScreenLink(host, port, code) }
    val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    DisposableEffect(Unit) { // keep the phone's Wi-Fi out of power save while the screen is shown: no stalls
        val wifi = appContext.getSystemService(android.content.Context.WIFI_SERVICE) as android.net.wifi.WifiManager
        val lock = wifi.createWifiLock(
            if (android.os.Build.VERSION.SDK_INT >= 29) android.net.wifi.WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            else @Suppress("DEPRECATION") android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF,
            "stringdeck:screen",
        ).apply { setReferenceCounted(false); acquire() }
        onDispose { lock.release() }
    }
    DisposableEffect(link) {
        link.open()
        onDispose { link.decoder?.release(); link.decoder = null; link.close() }
    }
    val info by link.info.collectAsStateWithLifecycle()
    val error by link.error.collectAsStateWithLifecycle()
    val perf by link.perf.collectAsStateWithLifecycle()
    val pictured by link.pictured.collectAsStateWithLifecycle()
    var mode by rememberSaveable { mutableStateOf(Pointer.Touch) }
    var keysOn by rememberSaveable { mutableStateOf(true) }
    var statsOn by rememberSaveable { mutableStateOf(false) }
    var lightOn by rememberSaveable { mutableStateOf(false) }
    var gesturesOn by rememberSaveable { mutableStateOf(false) }
    val gestures = remember { Gestures(appContext) }
    var hint by remember { mutableStateOf(gestures.hint) }
    LaunchedEffect(pictured) { if (pictured) { delay(6000); hint = false } }
    val scope = rememberCoroutineScope()
    val fling = remember { arrayOfNulls<Job>(1) }
    val touchView = LocalView.current
    var view by remember { mutableStateOf<Rect?>(null) }   // the picture's place when zoomed in; null = fit
    val ctx = LocalContext.current
    val edit = remember { arrayOfNulls<EditText>(1) }

    Row(Modifier.fillMaxSize().background(Color.Black)) {
        if (keysOn) KeyColumn(link, Modifier.width(92.dp).fillMaxHeight())

        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
            val bw = constraints.maxWidth.toFloat()
            val bh = constraints.maxHeight.toFloat()
            val vw = (info?.width ?: 1920).toFloat()
            val vh = (info?.height ?: 1080).toFloat()
            val s = min(bw / vw, bh / vh)
            val fit = Rect(Offset((bw - vw * s) / 2, (bh - vh * s) / 2), Size(vw * s, vh * s))
            val r = view ?: fit

            key(link) { AndroidView( // a fresh surface (and decoder) for every connection
                factory = { c ->
                    SurfaceView(c).apply {
                        holder.addCallback(object : SurfaceHolder.Callback {
                            override fun surfaceCreated(h: SurfaceHolder) {
                                runCatching { link.decoder = Decoder(h.surface, 1920, 1080, link); link.start(link.monitor) }
                                    .onFailure { link.error.value = "This phone couldn't start a video decoder" }
                            }
                            override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) {}
                            override fun surfaceDestroyed(h: SurfaceHolder) { link.decoder?.release(); link.decoder = null }
                        })
                    }
                },
                modifier = Modifier.layout { m, c ->
                    val p = m.measure(Constraints.fixed(r.width.roundToInt().coerceAtLeast(1), r.height.roundToInt().coerceAtLeast(1)))
                    layout(c.maxWidth, c.maxHeight) { p.place(r.left.roundToInt(), r.top.roundToInt()) }
                },
            ) }

            fun zoom(scale: Float, center: Offset, pan: Offset) {
                val cur = view ?: fit
                val w = (cur.width * scale).coerceIn(fit.width, fit.width * 4)
                val k = w / cur.width
                val h = cur.height * k
                var left = center.x - (center.x - cur.left) * k + pan.x
                var top = center.y - (center.y - cur.top) * k + pan.y
                left = if (w <= bw) (bw - w) / 2 else left.coerceIn(bw - w, 0f)
                top = if (h <= bh) (bh - h) / 2 else top.coerceIn(bh - h, 0f)
                view = if (w <= fit.width * 1.01f) null else Rect(Offset(left, top), Size(w, h))
            }

            // Every touch on the picture becomes mouse input on the PC.
            Box(Modifier.fillMaxSize().pointerInput(link, mode, bw, bh, vw, vh, gestures.oneScroll, gestures.pinchApp, gestures.speed) {
                val slop = viewConfiguration.touchSlop
                fun norm(p: Offset): Pair<Float, Float> {
                    val cur = view ?: fit
                    return ((p.x - cur.left) / cur.width).coerceIn(0f, 1f) to ((p.y - cur.top) / cur.height).coerceIn(0f, 1f)
                }
                val notch = when (gestures.speed) { "slow" -> 130f; "fast" -> 45f; else -> 80f }  // finger px (picture at 1:1) per wheel notch
                fun scrollBy(d: Offset) {
                    val per = notch * (view ?: fit).width / vw
                    link.scroll(-d.x / per, -d.y / per)
                }
                awaitEachGesture {
                    val first = awaitFirstDown(requireUnconsumed = false)
                    val t0 = first.uptimeMillis
                    val stopped = fling[0]?.isActive == true   // this touch only stops a page that was still gliding
                    fling[0]?.cancel()
                    val track = VelocityTracker()
                    var last = first.position
                    var moved = false
                    var held = false
                    var dragging = false
                    var scrolling = false
                    var lock = 0                // 1 = only up and down, 2 = only sideways, 0 = free
                    var fingers = 1
                    var count = 1
                    var kind = 0                // with two or more fingers: 0 = not clear yet, 1 = pinch, 2 = slide
                    var zoomed = false
                    var startC = Offset.Zero
                    var startSpan = 0f
                    var prevC = Offset.Zero
                    var prevSpan = 0f
                    while (true) {
                        val wait = if (!moved && fingers == 1 && !held && !stopped) viewConfiguration.longPressTimeoutMillis - (android.os.SystemClock.uptimeMillis() - t0) else Long.MAX_VALUE
                        val ev = if (wait != Long.MAX_VALUE) withTimeoutOrNull(wait.coerceAtLeast(1)) { awaitPointerEvent(PointerEventPass.Main) }
                                 else awaitPointerEvent(PointerEventPass.Main)
                        if (ev == null) { // held still: now it can right-click (let go) or drag (move)
                            held = true
                            touchView.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                            if (mode == Pointer.Trackpad) { link.button("left", true); dragging = true }
                            continue
                        }
                        val down = ev.changes.filter { it.pressed }
                        ev.changes.forEach { it.consume() }
                        if (down.isEmpty()) {
                            val quick = android.os.SystemClock.uptimeMillis() - t0 < 350
                            when {
                                fingers == 1 && !moved && held && mode == Pointer.Touch -> { val (x, y) = norm(first.position); link.click("right", x, y) }
                                fingers == 1 && !moved && !held && !stopped ->
                                    if (mode == Pointer.Touch) { val (x, y) = norm(first.position); link.click("left", x, y) } else link.click("left")
                                fingers == 2 && kind == 0 && quick ->
                                    if (mode == Pointer.Touch) { val (x, y) = norm(startC); link.click("right", x, y) } else link.click("right")
                            }
                            if (dragging) link.button("left", false)
                            if (zoomed) link.zoomEnd()
                            if (scrolling) { // glide on, slowing down, like any phone list
                                val v = track.calculateVelocity()
                                var vx = if (lock == 1) 0f else v.x
                                var vy = if (lock == 2) 0f else v.y
                                if (hypot(vx, vy) > 400f) fling[0] = scope.launch {
                                    var at = withFrameNanos { it }
                                    while (hypot(vx, vy) > 60f) {
                                        val t = withFrameNanos { it }
                                        val dt = ((t - at) / 1e9f).coerceAtMost(0.05f)
                                        at = t
                                        scrollBy(Offset(vx * dt, vy * dt))
                                        val k = kotlin.math.exp(-3.2f * dt)
                                        vx *= k; vy *= k
                                    }
                                }
                            }
                            break
                        }
                        if (down.size >= 2) {
                            if (dragging) { link.button("left", false); dragging = false }
                            val c = Offset(down.map { it.position.x }.average().toFloat(), down.map { it.position.y }.average().toFloat())
                            val span = 2 * down.map { (it.position - c).getDistance() }.average().toFloat()
                            if (down.size != count) { // a finger joined or left: measure from here
                                count = down.size
                                fingers = maxOf(fingers, count)
                                scrolling = false
                                startC = c; startSpan = span; prevC = c; prevSpan = span
                                if (zoomed) { link.zoomEnd(); zoomed = false }
                                kind = 0
                                continue
                            }
                            // Two fingers zoom the app (or the picture, if so chosen); three always do the other one.
                            val inApp = gestures.pinchApp == (fingers < 3)
                            if (kind == 0) {
                                if (abs(span - startSpan) > slop * 1.5f) {
                                    kind = 1
                                    if (inApp) {
                                        val (x, y) = norm(startC)
                                        if (mode == Pointer.Touch) link.zoom(0f, x, y)
                                        zoomed = true
                                    }
                                } else if ((c - startC).getDistance() > slop) {
                                    kind = 2
                                    if (view == null && mode == Pointer.Touch) { val (x, y) = norm(startC); link.move(x, y) }
                                }
                            }
                            val d = c - prevC
                            when {
                                kind == 1 && inApp -> if (prevSpan > 0f && span > 0f) link.zoom(ln(span / prevSpan) / 0.16f)
                                kind == 1 -> zoom(if (prevSpan > 0f) span / prevSpan else 1f, c, d)
                                kind == 2 && view != null -> zoom(1f, c, d)
                                kind == 2 -> scrollBy(d)
                            }
                            prevC = c
                            prevSpan = span
                            continue
                        }
                        if (fingers > 1) { count = 1; continue } // one finger left after a two-finger gesture: ignore it
                        val p = down[0].position
                        track.addPosition(down[0].uptimeMillis, p)
                        if (!moved && (p - first.position).getDistance() > slop) {
                            moved = true
                            if (mode == Pointer.Touch) {
                                val (x, y) = norm(first.position)
                                link.move(x, y)
                                if (held || !gestures.oneScroll) { link.button("left", true); dragging = true }
                                else {
                                    scrolling = true
                                    val d = p - first.position
                                    lock = if (abs(d.y) > abs(d.x) * 1.7f) 1 else if (abs(d.x) > abs(d.y) * 1.7f) 2 else 0
                                }
                            }
                        }
                        if (scrolling) {
                            val d = p - last
                            scrollBy(when (lock) { 1 -> Offset(0f, d.y); 2 -> Offset(d.x, 0f); else -> d })
                        } else if (mode == Pointer.Touch) {
                            if (dragging) { val (x, y) = norm(p); link.move(x, y) }
                        } else if (moved || held) {
                            val gain = vw / (view ?: fit).width * 1.5f
                            link.rel((p.x - last.x) * gain, (p.y - last.y) * gain)
                        }
                        last = p
                    }
                }
            })

            when {
                error != null -> Message(error!!, "Try again") { link.error.value = null; view = null; attempt++ }
                !pictured -> Message("Connecting to the PC screen…", null) {}
            }
            if (statsOn) Stats(link, perf, info, Modifier.align(Alignment.TopStart).padding(8.dp))
            if (lightOn) BrightnessPanel(light, Modifier.align(Alignment.TopEnd).padding(8.dp))
            if (gesturesOn) GesturePanel(gestures, mode == Pointer.Touch, Modifier.align(Alignment.TopEnd).padding(8.dp)) { gesturesOn = false }
            if (hint && pictured && !gesturesOn && error == null) Text(
                if (gestures.pinchApp) "One finger scrolls  ·  Pinch zooms the app  ·  Hold, then move to drag" else "Pinch zooms the picture  ·  Three-finger pinch zooms the app",
                style = T.text, color = Color.White,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp).clip(RoundedCornerShape(20.dp))
                    .background(Color.Black.copy(alpha = 0.75f)).padding(horizontal = 16.dp, vertical = 10.dp))
        }

        // Tools, in the strip on the right.
        Column(
            Modifier.width(76.dp).fillMaxHeight().background(C.surface).verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Tool(Icons.AutoMirrored.Outlined.ArrowBack, "Dock", onClick = onExit)
            Tool(if (mode == Pointer.Touch) Icons.Outlined.TouchApp else Icons.Outlined.Mouse,
                if (mode == Pointer.Touch) "Touch" else "Trackpad", on = true) {
                mode = if (mode == Pointer.Touch) Pointer.Trackpad else Pointer.Touch
            }
            Tool(Icons.Outlined.Swipe, "Gestures", on = gesturesOn) { gesturesOn = !gesturesOn; lightOn = false }
            Tool(Icons.Outlined.Keyboard, "Type") { edit[0]?.let { toggleKeyboard(ctx, it) } }
            Tool(Icons.Outlined.ViewSidebar, "Keys", on = keysOn) { keysOn = !keysOn }
            val mons = info?.monitors.orEmpty()
            if (mons.size > 1) {
                val i = mons.indexOfFirst { it.index == info?.monitor }.coerceAtLeast(0)
                Tool(Icons.Outlined.Monitor, "Screen ${i + 1}") { view = null; link.start(mons[(i + 1) % mons.size].index) }
            }
            if (view != null) Tool(Icons.Outlined.FitScreen, "Fit") { view = null }
            Tool(Icons.Outlined.LightMode, "Light", on = lightOn) { lightOn = !lightOn; gesturesOn = false }
            Tool(Icons.Outlined.Speed, "Stats", on = statsOn) { statsOn = !statsOn }
        }
    }

    // Invisible text box that brings up the phone keyboard; what you type goes straight to the PC.
    AndroidView(
        factory = { c -> typingBox(c, link).also { edit[0] = it } },
        modifier = Modifier.size(1.dp).alpha(0f),
    )
}

private const val SENTINEL = "  "

private fun typingBox(c: Context, link: ScreenLink): EditText = EditText(c).apply {
    // No suggestions or composing: every key reaches the PC as you press it. No full-screen keyboard in landscape.
    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
    imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_ACTION_SEND
    setText(SENTINEL)
    setSelection(SENTINEL.length)
    var resetting = false
    addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
        override fun afterTextChanged(s: Editable?) {
            if (resetting) return
            val t = s?.toString() ?: ""
            when {
                t.length < SENTINEL.length -> repeat(SENTINEL.length - t.length) { link.key("backspace") }
                t.startsWith(SENTINEL) -> t.substring(SENTINEL.length).takeIf { it.isNotEmpty() }?.let(link::text)
                else -> link.text(t.trim())
            }
            resetting = true
            setText(SENTINEL)
            setSelection(SENTINEL.length)
            resetting = false
        }
    })
    setOnEditorActionListener { _, _, _ -> link.key("enter"); true }
    setOnKeyListener { _, code, e ->
        if (e.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
        when (code) {
            KeyEvent.KEYCODE_ENTER -> { link.key("enter"); true }
            KeyEvent.KEYCODE_DEL -> { link.key("backspace"); true }
            else -> false
        }
    }
}

private fun toggleKeyboard(c: Context, e: EditText) {
    val imm = c.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
    if (e.hasFocus() && imm.isAcceptingText) {
        imm.hideSoftInputFromWindow(e.windowToken, 0)
        e.clearFocus()
    } else {
        e.requestFocus()
        imm.showSoftInput(e, InputMethodManager.SHOW_IMPLICIT)
    }
}

private val KEYS: List<Pair<String, (ScreenLink) -> Unit>> = listOf(
    "Esc" to { l -> l.key("esc") },
    "Tab" to { l -> l.key("tab") },
    "Win" to { l -> l.key("win") },
    "Enter" to { l -> l.key("enter") },
    "⌫" to { l -> l.key("backspace") },
    "Del" to { l -> l.key("delete") },
    "Copy" to { l -> l.combo("ctrl", "c") },
    "Paste" to { l -> l.combo("ctrl", "v") },
    "Undo" to { l -> l.combo("ctrl", "z") },
    "Zoom +" to { l -> l.zoom(1f); l.zoomEnd() },
    "Zoom −" to { l -> l.zoom(-1f); l.zoomEnd() },
    "Alt+Tab" to { l -> l.combo("alt", "tab") },
    "Desktop" to { l -> l.combo("win", "d") },
    "Close" to { l -> l.combo("alt", "f4") },
    "Task Mgr" to { l -> l.combo("ctrl", "shift", "esc") },
    "↑" to { l -> l.key("up") },
    "↓" to { l -> l.key("down") },
    "←" to { l -> l.key("left") },
    "→" to { l -> l.key("right") },
)

@Composable
private fun KeyColumn(link: ScreenLink, modifier: Modifier) {
    Column(
        modifier.background(C.surface).verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        KEYS.forEach { (label, act) ->
            Box(
                Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).background(C.surfaceHi)
                    .clickable(role = Role.Button) { act(link) },
                contentAlignment = Alignment.Center,
            ) { Text(label, style = T.label, color = C.textHi, textAlign = TextAlign.Center) }
        }
    }
}

@Composable
private fun Tool(icon: ImageVector, label: String, on: Boolean = false, onClick: () -> Unit) {
    Column(
        Modifier.width(64.dp).clip(RoundedCornerShape(12.dp)).background(if (on) C.accent.copy(alpha = 0.18f) else Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = if (on) C.accent else C.textHi, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(2.dp))
        Text(label, style = T.label, color = C.textMid, maxLines = 1)
    }
}

@Composable
private fun Message(text: String, action: String?, onAction: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.clip(RoundedCornerShape(16.dp)).background(C.surface).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(text, style = T.body, color = C.textHi, textAlign = TextAlign.Center)
            if (action != null) {
                Spacer(Modifier.height(16.dp))
                PrimaryButton(action, onAction)
            }
        }
    }
}

private val CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss.SSS").withZone(ZoneId.systemDefault())

/** Frame rate, bitrate and delay; plus the PC's clock as this phone reckons it, to measure glass-to-glass delay. */
@Composable
private fun Stats(link: ScreenLink, perf: ScreenLink.Perf, info: ScreenLink.Info?, modifier: Modifier) {
    var clock by remember { mutableStateOf("") }
    LaunchedEffect(link) {
        while (true) withFrameMillis { link.pcNowUs()?.let { clock = CLOCK.format(Instant.ofEpochMilli(it / 1000)) } }
    }
    val mono = T.label.copy(fontFamily = FontFamily.Monospace, fontSize = 13.sp)
    Column(Modifier.then(modifier).clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.72f)).padding(10.dp)) {
        Text("${perf.fps} fps · ${"%.1f".format(perf.mbps)} Mbps · ${info?.encoder ?: "?"}", style = mono, color = Color.White)
        Text("PC → screen ${perf.latencyMs?.let { "$it ms" } ?: "…"} · ping ${perf.rttMs?.let { "$it ms" } ?: "…"}", style = mono, color = Color.White)
        Text("${perf.decoder}${if (perf.lowLatency) " · low latency" else ""}", style = mono, color = Color(0xFFB0B0B0))
        Text("PC clock $clock", style = mono, color = Color(0xFF7CF29A))
    }
}

/** What one finger and a pinch do, how fast it scrolls, and a short list of the rest. */
@Composable
private fun GesturePanel(g: Gestures, touch: Boolean, modifier: Modifier, close: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier.width(400.dp).clip(shape).background(C.surface).border(1.dp, C.line, shape)
            .clickable(remember { MutableInteractionSource() }, indication = null) {} // keep touches off the PC
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Gestures", style = T.section, color = C.textHi, modifier = Modifier.weight(1f))
            Text("Done", style = T.section, color = C.accent, modifier = Modifier.clip(RoundedCornerShape(8.dp))
                .clickable(role = Role.Button, onClick = close).padding(horizontal = 10.dp, vertical = 10.dp))
        }
        if (touch) {
            Text("One finger", style = T.label, color = C.textMid)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("Scrolls", g.oneScroll) { g.changeOne(true) }
                Choice("Drags and selects", !g.oneScroll) { g.changeOne(false) }
            }
        }
        Text("Pinch zooms", style = T.label, color = C.textMid)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice("Inside the app", g.pinchApp) { g.changePinch(true) }
            Choice("The whole picture", !g.pinchApp) { g.changePinch(false) }
        }
        Text(if (g.pinchApp) "Pinch with three fingers to zoom the whole picture." else "Pinch with three fingers to zoom inside the app.",
            style = T.label, color = C.textLow)
        Text("Scroll speed", style = T.label, color = C.textMid)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("slow" to "Slow", "normal" to "Normal", "fast" to "Fast").forEach { (k, n) -> Choice(n, g.speed == k) { g.changeSpeed(k) } }
        }
        Text(if (touch) "Tap: click.  Hold: right-click.  Hold, then move: drag.  Two fingers: scroll any way."
             else "Slide: move the pointer.  Two-finger tap: right-click.  Hold, then slide: drag.  Two fingers: scroll.",
            style = T.label, color = C.textLow)
    }
}

/** Brightness for the Screen view: the phone's own (null = the system's) and the PC's (null = it has no control). */
class Brightness(
    val phone: Float?, val system: () -> Float, val setPhone: (Float?) -> Unit,
    val pc: Int?, val setPc: (Int) -> Unit,
)

/** A small card over the picture: phone and PC brightness, so neither needs the system shade or the PC's own keys. */
@Composable
private fun BrightnessPanel(b: Brightness, modifier: Modifier) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier.width(360.dp).clip(shape).background(C.surface).border(1.dp, C.line, shape)
            .clickable(remember { MutableInteractionSource() }, indication = null) {} // keep touches off the PC
            .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Brightness", style = T.section, color = C.textHi, modifier = Modifier.weight(1f))
            if (b.phone != null) Text("Phone: use system", style = T.label, color = C.accent,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { b.setPhone(null) }
                    .padding(horizontal = 8.dp, vertical = 10.dp))
        }
        LiveSlider("Phone", ((b.phone ?: b.system()) * 100).roundToInt(), enabled = true) { b.setPhone(it.coerceAtLeast(1) / 100f) }
        if (b.pc != null) LiveSlider("PC", b.pc, enabled = true, onSend = b.setPc)
        else Text("This PC doesn't offer a brightness control for its screen.", style = T.label, color = C.textLow)
    }
}
