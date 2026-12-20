package dev.stringdeck.ui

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

/**
 * The PC's screen, live, filling the phone. Keys on the left and tools on the right sit in the space a 16:9 PC
 * screen leaves on a 20:9 phone, so they never cover the picture.
 *
 * Touch mode: tap = click there, hold = right-click, drag = drag with the left button, pinch = zoom,
 * two-finger drag = scroll (or pan, when zoomed in).
 * Trackpad mode: slide = move the pointer, tap = click, two-finger tap = right-click, hold then slide = drag,
 * two-finger drag = scroll.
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
            Box(Modifier.fillMaxSize().pointerInput(mode, bw, bh, vw, vh) {
                val slop = viewConfiguration.touchSlop
                fun norm(p: Offset): Pair<Float, Float> {
                    val cur = view ?: fit
                    return ((p.x - cur.left) / cur.width).coerceIn(0f, 1f) to ((p.y - cur.top) / cur.height).coerceIn(0f, 1f)
                }
                awaitEachGesture {
                    val first = awaitFirstDown(requireUnconsumed = false)
                    val t0 = first.uptimeMillis
                    var last = first.position
                    var moved = false
                    var multi = false
                    var held = false
                    var dragging = false
                    var pinching = false
                    var scrolled = false
                    var prevC: Offset? = null
                    var prevSpan = 0f
                    var startSpan = 0f
                    var scrollAcc = 0f
                    while (true) {
                        val wait = if (!moved && !multi && !held) 450 - (android.os.SystemClock.uptimeMillis() - t0) else Long.MAX_VALUE
                        val ev = if (wait != Long.MAX_VALUE) withTimeoutOrNull(wait.coerceAtLeast(1)) { awaitPointerEvent(PointerEventPass.Main) }
                                 else awaitPointerEvent(PointerEventPass.Main)
                        if (ev == null) { // held still: right-click (touch) or grab for a drag (trackpad)
                            held = true
                            if (mode == Pointer.Touch) {
                                val (x, y) = norm(first.position); link.click("right", x, y)
                            } else { link.button("left", true); dragging = true }
                            continue
                        }
                        val down = ev.changes.filter { it.pressed }
                        ev.changes.forEach { it.consume() }
                        if (down.isEmpty()) {
                            if (!moved && !multi && !held) {
                                if (mode == Pointer.Touch) { val (x, y) = norm(first.position); link.click("left", x, y) }
                                else link.click("left")
                            } else if (multi && !pinching && !scrolled && mode == Pointer.Trackpad &&
                                android.os.SystemClock.uptimeMillis() - t0 < 350) link.click("right")
                            if (dragging) link.button("left", false)
                            break
                        }
                        if (down.size >= 2) {
                            if (dragging) { link.button("left", false); dragging = false }
                            multi = true
                            val c = Offset(down.map { it.position.x }.average().toFloat(), down.map { it.position.y }.average().toFloat())
                            val span = hypot(down[0].position.x - down[1].position.x, down[0].position.y - down[1].position.y)
                            val pc = prevC
                            if (pc == null) { startSpan = span } else {
                                if (mode == Pointer.Touch && !scrolled && abs(span - startSpan) > slop * 2) pinching = true
                                val d = c - pc
                                when {
                                    pinching -> zoom(if (prevSpan > 0) span / prevSpan else 1f, c, d)
                                    view != null && mode == Pointer.Touch -> zoom(1f, c, d)
                                    else -> {
                                        scrollAcc += d.y
                                        val step = 44f
                                        val notches = (scrollAcc / step).toInt()
                                        if (notches != 0) { scrolled = true; scrollAcc -= notches * step; link.scroll(0, -notches) }
                                    }
                                }
                            }
                            prevC = c
                            prevSpan = span
                            continue
                        }
                        if (multi) continue // one finger left after a two-finger gesture: ignore it
                        val p = down[0].position
                        if (!moved && (p - first.position).getDistance() > slop) {
                            moved = true
                            if (mode == Pointer.Touch && !held) {
                                val (x, y) = norm(first.position)
                                link.move(x, y); link.button("left", true); dragging = true
                            }
                        }
                        if (moved || held) {
                            if (mode == Pointer.Touch) { val (x, y) = norm(p); link.move(x, y) }
                            else {
                                val cur = view ?: fit
                                val gain = vw / cur.width * 1.5f
                                link.rel((p.x - last.x) * gain, (p.y - last.y) * gain)
                            }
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
            Tool(Icons.Outlined.Keyboard, "Type") { edit[0]?.let { toggleKeyboard(ctx, it) } }
            Tool(Icons.Outlined.ViewSidebar, "Keys", on = keysOn) { keysOn = !keysOn }
            val mons = info?.monitors.orEmpty()
            if (mons.size > 1) {
                val i = mons.indexOfFirst { it.index == info?.monitor }.coerceAtLeast(0)
                Tool(Icons.Outlined.Monitor, "Screen ${i + 1}") { view = null; link.start(mons[(i + 1) % mons.size].index) }
            }
            if (view != null) Tool(Icons.Outlined.FitScreen, "Fit") { view = null }
            Tool(Icons.Outlined.LightMode, "Light", on = lightOn) { lightOn = !lightOn }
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
