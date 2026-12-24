package dev.stringdeck.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.material.icons.outlined.OpenWith
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import dev.stringdeck.data.Place
import kotlin.math.abs
import android.os.Build
import dev.stringdeck.ui.theme.tempState
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.outlined.Add
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.delay
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.stringdeck.data.Ambient
import dev.stringdeck.data.MediaState
import dev.stringdeck.data.Stats
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.T
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/** How far Home has been swiped towards the page under it: 0 = Home, 1 = the ambient page. Drives the wallpaper behind. */
private const val GIB = 1024.0 * 1024 * 1024

object HomePage {
    /** The page last shown (-1 = Stream, 0 = Home, 1 = ambient), so waking from the power saver returns to it. */
    var last = 0
    /** The Stream slide is at least partly on screen. */
    var onStream by mutableStateOf(false)
    var progress by mutableFloatStateOf(0f)
    /** The ambient page's buttons are showing (in wallpaper-only mode they hide until the screen is touched). */
    var chrome by mutableStateOf(true)
    /** Swiping between the pages is off, e.g. while the strings are being dragged into place. */
    var locked by mutableStateOf(false)
}

/** Home with the ambient page a swipe below it (or beside it) and, when [stream] is given, the Stream page on its other side. Swiping is off while Home's tiles are being arranged. */
@Composable
fun HomePager(editing: Boolean, horizontal: Boolean, stream: (@Composable () -> Unit)?, home: @Composable () -> Unit,
              ambient: @Composable (goHome: () -> Unit) -> Unit) = key(stream != null) {
    val h = if (stream != null) 1 else 0 // where Home is
    val pager = rememberPagerState(initialPage = (HomePage.last + h).coerceAtLeast(0)) { 2 + h }
    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage + pager.currentPageOffsetFraction }.collect {
            HomePage.progress = (it - h).coerceIn(0f, 1f); HomePage.last = pager.currentPage - h; HomePage.onStream = it < h - 0.02f
        }
    }
    DisposableEffect(Unit) { onDispose { HomePage.progress = 0f; HomePage.onStream = false; HomePage.chrome = true; HomePage.locked = false } }
    var goHome by remember { mutableStateOf(false) }
    LaunchedEffect(goHome) { if (goHome) { pager.animateScrollToPage(h); goHome = false } }
    val scroll = !editing && !HomePage.locked
    val page: @Composable (Int) -> Unit = { p -> if (p == h) home() else if (p < h) stream?.invoke() else ambient { goHome = true } }
    Box(Modifier.fillMaxSize()) {
        if (horizontal) HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = scroll, beyondViewportPageCount = 1) { page(it) }
        else VerticalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = scroll, beyondViewportPageCount = 1) { page(it) }
        // Small marks on the edge say there are more pages; on a bare wallpaper they go with its buttons.
        val at = (pager.currentPage + pager.currentPageOffsetFraction).roundToInt()
        if (!editing && (at <= h || HomePage.chrome)) {
            val mark: @Composable (Int) -> Unit = { i ->
                val on = at == i
                val long = if (on) 14.dp else 6.dp
                Box(Modifier.size(width = if (horizontal) long else 3.dp, height = if (horizontal) 3.dp else long).clip(CircleShape)
                    .background(if (on) C.textHi.copy(alpha = 0.8f) else C.textLow.copy(alpha = 0.6f)))
            }
            if (horizontal) Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(2 + h) { mark(it) }
            } else Column(Modifier.align(Alignment.CenterEnd).padding(end = 2.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(2 + h) { mark(it) }
            }
        }
    }
}

/** The wallpaper behind the whole app while the ambient page shows: a photo, the PC's wallpaper, slow strings or one colour. */
@Composable
fun AmbientBackdrop(a: Ambient, modifier: Modifier) {
    Box(modifier) {
        val pic: ImageBitmap? = a.picture
        val blur = if (a.blur > 0.5f && Build.VERSION.SDK_INT >= 31) Modifier.blur(a.blur.dp) else Modifier
        when {
            pic != null -> Image(pic, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().then(blur))
            a.source == "strings" -> StringWallpaper(a, Modifier.fillMaxSize().then(blur))
            a.source == "plain" -> Box(Modifier.fillMaxSize().background(StringBackgrounds.getOrNull(a.stringBackground)?.second ?: C.bg))
        }
        if (a.dim > 0f && (pic != null || a.source == "strings" || a.source == "plain")) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = a.dim)))
        // A soft shadow rising from the bottom left of the whole screen, under the clock and the gauges,
        // so they read over any wallpaper. It fades out before every edge, so it never shows as a box.
        if (a.showClock || a.showDate || a.showStats) Box(
            Modifier.fillMaxSize().drawBehind {
                // It follows the clock (or the readings) when they were moved.
                val at = listOf("clock", "stats").map { a.place(it) }.firstOrNull { it.placed }
                val corner = androidx.compose.ui.geometry.Offset(size.width * (at?.x ?: 0.2f), size.height * (at?.let { 0.15f + it.y * 0.85f } ?: 1f))
                drawRect(Brush.radialGradient(
                    0f to Color.Black.copy(alpha = 0.6f), 0.5f to Color.Black.copy(alpha = 0.3f), 1f to Color.Transparent,
                    center = corner, radius = size.width * 0.6f))
            },
        )
    }
}

/**
 * The page itself: a big clock, the date, what's playing and one line about the PC, with a Customise button.
 * Any of them can be turned off; with all off the page is just the wallpaper, and its buttons show on a tap.
 */
@Composable
fun AmbientPage(
    a: Ambient, s: Stats?, media: MediaState, art: ImageBitmap?, pcName: String,
    send: Send, pickPhoto: (android.net.Uri) -> Unit, requestWallpaper: () -> Unit, goHome: () -> Unit,
) {
    var customising by rememberSaveable { mutableStateOf(false) }
    var arranging by remember { mutableStateOf(false) }
    val rects = remember { mutableStateMapOf<String, Rect>() }   // where each thing on the page is now, in px
    val now = rememberNow()
    val shadow = Shadow(Color.Black.copy(alpha = 0.7f), offset = androidx.compose.ui.geometry.Offset(0f, 4f), blurRadius = 28f)
    val strings = a.source == "strings"
    LaunchedEffect(a.source) { if (a.source == "pc" && a.pcWallpaper == null) requestWallpaper() }
    // Touches show the buttons for a few seconds when nothing else is on the page.
    var pokes by remember { mutableIntStateOf(0) }
    var chrome by remember { mutableStateOf(true) }
    LaunchedEffect(pokes, a.wallOnly, customising) {
        chrome = true
        if (a.wallOnly && !customising) { delay(4000); chrome = false }
    }
    // Arriving on the page shows its buttons (and the bar) for a moment too.
    val arrived = HomePage.progress > 0.99f
    LaunchedEffect(arrived) { if (arrived) pokes++ }
    LaunchedEffect(chrome) { HomePage.chrome = chrome }
    LaunchedEffect(customising, strings, arranging) { HomePage.locked = arranging || customising && strings }
    Box(
        Modifier.fillMaxSize().pointerInput(strings) {
            // See every touch first (without taking it): it shows the buttons and plucks the strings.
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    if (e.changes.any { it.pressed && !it.previousPressed }) { pokes++; if (strings) StringTouch.pluck() }
                }
            }
        },
    ) {
        val music = a.showMedia && media.active && media.title.isNotBlank()
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val pageW = maxWidth.value
            val time = clockText(now)
            // As big as fits: beside the music card while both are in their own places, or alone once it was moved.
            fun clockSize(beside: Boolean) = minOf(176f, (pageW - 48f - 96f - (if (beside) 392f else 0f)) / (time.length * 0.6f)).coerceAtLeast(48f)
            val beside = music && !a.place("media").placed
            val items = buildList<Pair<String, @Composable () -> Unit>> {
                if (a.showStats && s != null) add("stats" to { Instruments(s, if (beside && !a.place("stats").placed) 3 else 4, shadow, Modifier) })
                if (a.showClock) add("clock" to {
                    val size = clockSize(beside && !a.place("clock").placed)
                    val weight = if (a.clock == "bold") FontWeight.Bold else FontWeight.Light
                    Row(verticalAlignment = Alignment.Bottom) {
                        Digits(time, T.display(size, a.digits, weight).copy(shadow = shadow), Color.White, ghost = 0.07f)
                        // Seconds, small and in the accent: the page is alive without moving anything big.
                        Digits("%02d".format(now.second), T.display(size * 0.3f, a.digits, weight).copy(shadow = shadow), C.accent, ghost = 0.12f,
                            modifier = Modifier.padding(start = 16.dp, bottom = (size * 0.06f).dp))
                    }
                })
                // The date, small and spaced out, over the clock.
                if (a.showDate) add("date" to {
                    Text(DateTimeFormatter.ofPattern("EEEE  ·  d MMMM").format(now).uppercase(),
                        style = T.label.copy(fontSize = 15.sp, lineHeight = 20.sp, letterSpacing = 2.5.sp, fontWeight = FontWeight.SemiBold, shadow = shadow),
                        color = Color.White.copy(alpha = 0.8f), maxLines = 1, softWrap = false)
                })
                if (music) add("media" to { MediaPill(media, art, send, Modifier) })
            }
            PlacedItems(a, items, rects)
            if (arranging) ArrangeOverlay(a, rects, items.map { it.first },
                freeze = {
                    // The first move pins everything where it is, so nothing else shifts to fill the gap.
                    val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
                    val clockGrows = if (beside && !a.place("clock").placed) clockSize(true) / clockSize(false) else 1f
                    items.forEach { (id, _) ->
                        val p = a.place(id); val r = rects[id]
                        if (!p.placed && r != null) a.setPlace(id, Place(r.center.x / w, r.center.y / h, p.scale * if (id == "clock") clockGrows else 1f))
                    }
                }) { arranging = false; a.savePlaces() }
        }
        // Customising: a tap anywhere off the card closes it; dragging moves the strings.
        if (customising) Box(
            Modifier.fillMaxSize()
                .pointerInput(Unit) { detectTapGestures { customising = false } }
                .pointerInput(strings) {
                    if (strings) detectDragGestures(onDragEnd = { a.saveStringPlace() }, onDragCancel = { a.saveStringPlace() }) { ch, d ->
                        ch.consume(); a.moveStrings(d.x / size.width, d.y / size.height)
                    }
                },
        )
        AnimatedVisibility((chrome || customising) && !arranging, Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 24.dp), enter = fadeIn(), exit = fadeOut()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassButton(if (a.swipe == "horizontal") Icons.AutoMirrored.Outlined.KeyboardArrowLeft else Icons.Outlined.KeyboardArrowUp, "Home", onClick = goHome)
                GlassButton(Icons.Outlined.Palette, "Customise") { customising = !customising }
            }
        }
        AnimatedVisibility(customising, Modifier.align(Alignment.TopEnd).padding(top = 64.dp, end = 24.dp, bottom = 16.dp), enter = fadeIn(), exit = fadeOut()) {
            CustomiseCard(a, rects, pickPhoto, requestWallpaper, arrange = { customising = false; arranging = true }) { customising = false }
        }
    }
}

/**
 * The things on the page, each at its own size. Those moved by hand sit where they were put; the rest keep their
 * places: readings, clock and date stacked up from the bottom left, music at the bottom right.
 */
@Composable
private fun PlacedItems(a: Ambient, items: List<Pair<String, @Composable () -> Unit>>, rects: MutableMap<String, Rect>) {
    val density = LocalDensity.current
    Layout(content = {
        items.forEach { (id, body) ->
            // Scaled by its own density, not stretched: text and bars stay sharp at any size.
            key(id) {
                CompositionLocalProvider(LocalDensity provides Density(density.density * a.place(id).scale, density.fontScale)) { Box { body() } }
            }
        }
    }) { measurables, cons ->
        val placed = measurables.map { it.measure(Constraints()) }
        val w = cons.maxWidth; val h = cons.maxHeight
        layout(w, h) {
            var bottom = h - 16.dp.roundToPx()
            items.forEachIndexed { i, (id, _) ->
                val p = placed[i]
                val at = a.place(id)
                val x: Int; val y: Int
                if (at.placed) {
                    x = middle(at.x * w, p.width, w); y = middle(at.y * h, p.height, h)
                } else if (id == "media") {
                    x = w - 24.dp.roundToPx() - p.width; y = h - 20.dp.roundToPx() - p.height
                } else {
                    x = 28.dp.roundToPx(); y = bottom - p.height
                    bottom = y - (if (id == "stats") 24.dp else 12.dp).roundToPx()
                }
                p.place(x, y)
                val r = Rect(x.toFloat(), y.toFloat(), (x + p.width).toFloat(), (y + p.height).toFloat())
                if (rects[id] != r) rects[id] = r
            }
            (rects.keys - items.map { it.first }.toSet()).forEach { rects.remove(it) }
        }
    }
}

/** The left (or top) edge that puts something [size] long with its middle at [mid], kept inside 0..[full]. */
private fun middle(mid: Float, size: Int, full: Int): Int =
    if (size >= full) (full - size) / 2 else (mid - size / 2f).roundToInt().coerceIn(0, full - size)

/**
 * Moving things around on the page: drag one to move it, pinch or drag its corner to scale it. It catches on the
 * middle of the page, and on the middle of the others. The bar's − and + do the same for the chosen one.
 */
@Composable
private fun ArrangeOverlay(a: Ambient, rects: Map<String, Rect>, ids: List<String>, freeze: () -> Unit, done: () -> Unit) {
    var chosen by remember { mutableStateOf(ids.firstOrNull { it == "clock" } ?: ids.firstOrNull()) }
    var guideX by remember { mutableStateOf<Float?>(null) }
    var guideY by remember { mutableStateOf<Float?>(null) }
    val pin by rememberUpdatedState(freeze)
    androidx.activity.compose.BackHandler { done() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        // Never bigger than the page.
        fun scaled(id: String, scale: Float): Float {
            val r = rects[id] ?: return scale
            val now = a.place(id).scale
            return scale.coerceAtMost(minOf(w * now / r.width.coerceAtLeast(1f), h * now / r.height.coerceAtLeast(1f))).coerceIn(Place.MIN, Place.MAX)
        }
        Box(Modifier.fillMaxSize().pointerInput(w, h) {
            val grip = 28.dp.toPx()
            val near = 12.dp.toPx()
            val snap = 7.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val sel = chosen?.let { rects[it] }
                val onGrip = sel != null && (down.position - sel.bottomRight).getDistance() < grip
                val hit = if (onGrip) chosen else rects.entries.filter { it.value.inflate(near).contains(down.position) }
                    .minByOrNull { it.value.width * it.value.height }?.key
                if (hit != null) chosen = hit
                val id = chosen ?: return@awaitEachGesture
                val r0 = rects[id] ?: return@awaitEachGesture
                var centre = r0.center
                val reach = (down.position - centre).getDistance().coerceAtLeast(1f)
                var scale0 = 0f
                var changed = false
                while (true) {
                    val e = awaitPointerEvent()
                    if (e.changes.none { it.pressed }) break
                    val pan = e.calculatePan()
                    val pinch = e.calculateZoom()
                    e.changes.forEach { it.consume() }
                    if (!changed) {
                        if (pan == Offset.Zero && pinch == 1f) continue
                        pin(); changed = true; scale0 = a.place(id).scale
                    }
                    val fingers = e.changes.count { it.pressed }
                    val p = a.place(id)
                    if (onGrip && fingers == 1) {
                        a.setPlace(id, p.copy(scale = scaled(id, scale0 * (e.changes[0].position - r0.center).getDistance() / reach)))
                    } else if (fingers >= 2) {
                        a.setPlace(id, p.copy(scale = scaled(id, p.scale * pinch)))
                    } else if (hit != null) {
                        centre += pan
                        val half = Offset(r0.width / 2, r0.height / 2)
                        centre = Offset(centre.x.coerceIn(minOf(half.x, w / 2), maxOf(w - half.x, w / 2)), centre.y.coerceIn(minOf(half.y, h / 2), maxOf(h - half.y, h / 2)))
                        val others = rects.filterKeys { it != id }.values
                        val gx = (listOf(w / 2) + others.map { it.center.x }).firstOrNull { abs(centre.x - it) < snap }
                        val gy = (listOf(h / 2) + others.map { it.center.y }).firstOrNull { abs(centre.y - it) < snap }
                        guideX = gx; guideY = gy
                        a.setPlace(id, p.copy(x = (gx ?: centre.x) / w, y = (gy ?: centre.y) / h))
                    }
                }
                guideX = null; guideY = null
                if (changed) a.savePlaces()
            }
        }.drawBehind {
            guideX?.let { drawLine(C.accent2, Offset(it, 0f), Offset(it, h), 1.dp.toPx()) }
            guideY?.let { drawLine(C.accent2, Offset(0f, it), Offset(w, it), 1.dp.toPx()) }
            rects.forEach { (id, r) ->
                val on = id == chosen
                val box = r.inflate(6.dp.toPx())
                drawRoundRect(if (on) C.accent else Color.White.copy(alpha = 0.45f), box.topLeft, box.size,
                    CornerRadius(10.dp.toPx()), style = Stroke((if (on) 2.dp else 1.dp).toPx()))
                if (on) {
                    drawCircle(C.accent, 11.dp.toPx(), r.bottomRight)
                    drawCircle(Color.White, 4.dp.toPx(), r.bottomRight)
                }
            }
        })
        // The bar keeps out of the way: at the top, or at the bottom when the chosen thing is up there.
        val low = (chosen?.let { rects[it]?.center?.y } ?: h) < h / 2
        val pill = RoundedCornerShape(26.dp)
        Row(
            Modifier.align(if (low) Alignment.BottomCenter else Alignment.TopCenter).padding(vertical = 8.dp).clip(pill)
                .background(C.surface).border(1.dp, C.line, pill).clickable(remember { MutableInteractionSource() }, indication = null) {}
                .padding(6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val id = chosen
            val name = when (id) { "clock" -> "Clock"; "date" -> "Date"; "stats" -> "PC stats"; "media" -> "Music"; else -> "Tap something" }
            Column(Modifier.padding(start = 14.dp, end = 8.dp)) {
                Text(name, style = T.section, color = C.textHi)
                Text("Drag to move, pinch or drag the dot to resize", style = T.label, color = C.textMid, maxLines = 1)
            }
            if (id != null) {
                val by: (Float) -> Unit = { f -> pin(); a.setPlace(id, a.place(id).let { it.copy(scale = scaled(id, it.scale * f)) }); a.savePlaces() }
                RoundKey(Icons.Outlined.Remove, "Smaller") { by(1 / 1.1f) }
                Text("${(a.place(id).scale * 100).roundToInt()}%", style = T.text.copy(fontFeatureSettings = "tnum"), color = C.textHi)
                RoundKey(Icons.Outlined.Add, "Bigger") { by(1.1f) }
            }
            Choice("Reset", false) { a.resetPlaces() }
            Choice("Done", true, onClick = done)
        }
    }
}

@Composable
private fun RoundKey(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).background(C.surfaceHi).border(1.dp, C.line, CircleShape)
        .clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = label, tint = C.textHi, modifier = Modifier.size(20.dp))
    }
}

/** A row of small gauges under the clock: label, reading, and an LED bar for how full it is. */
@Composable
private fun Instruments(s: Stats, count: Int, shadow: Shadow, modifier: Modifier) {
    val items = buildList {
        add(Gauge("CPU", "${s.cpuLoad.roundToInt()}", "%", (s.cpuLoad / 100).toFloat(), C.accent))
        s.gpu?.temp?.let { t ->
            val (hot, _) = tempState(t)
            add(Gauge("GPU", "${t.roundToInt()}", "°C", (t / 100).toFloat(), if (hot == C.textHi) C.accent2 else hot))
        }
        add(Gauge("Memory", "%.1f".format(s.memUsed / GIB), "of %.0f GB".format(s.memTotal / GIB),
            (s.memUsed / s.memTotal).toFloat(), C.accent))
        s.battery?.let { add(Gauge("Battery", "$it", "%", it / 100f, if (it <= 20 && s.plugged != true) C.hot else C.accent2)) }
    }.take(count)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(28.dp)) {
        items.forEach { g ->
            Column(Modifier.width(112.dp).semantics(mergeDescendants = true) {}) {
                Text(g.label.uppercase(), style = T.label.copy(letterSpacing = 1.5.sp, fontWeight = FontWeight.SemiBold, shadow = shadow),
                    color = Color.White.copy(alpha = 0.65f))
                Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.Bottom) {
                    Text(g.value, style = T.num.copy(shadow = shadow), color = Color.White, maxLines = 1)
                    Text(g.unit, style = T.label.copy(shadow = shadow), color = Color.White.copy(alpha = 0.65f), maxLines = 1,
                        modifier = Modifier.padding(start = 4.dp, bottom = 2.dp))
                }
                SegmentBar(g.level, g.color, Modifier.padding(top = 8.dp).fillMaxWidth().height(6.dp), segments = 10)
            }
        }
    }
}

private class Gauge(val label: String, val value: String, val unit: String, val level: Float, val color: Color)

@Composable
private fun GlassButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(22.dp)).background(Color.Black.copy(alpha = 0.35f))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(22.dp))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, style = T.text, color = Color.White)
    }
}

@Composable
private fun MediaPill(m: MediaState, art: ImageBitmap?, send: Send, modifier: Modifier) {
    val shape = RoundedCornerShape(20.dp)
    Row(
        modifier.width(360.dp).clip(shape).background(Color.Black.copy(alpha = 0.4f)).border(1.dp, Color.White.copy(alpha = 0.12f), shape)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
            if (art != null) Image(art, contentDescription = "Album art", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Icon(Icons.Outlined.MusicNote, contentDescription = null, tint = Color.White.copy(alpha = 0.7f))
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(m.title, style = T.section, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOf(m.artist, m.app).filter { it.isNotBlank() }.joinToString(" · "), style = T.label,
                color = Color.White.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(
            Modifier.size(48.dp).clip(CircleShape).background(C.accent)
                .clickable(enabled = m.canPlayPause, role = Role.Button) { send("media_toggle", emptyMap()) },
            contentAlignment = Alignment.Center,
        ) {
            Icon(if (m.playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                contentDescription = if (m.playing) "Pause" else "Play", tint = Color.White)
        }
    }
}

/** Wallpaper, veil, blur, clock style and what shows on the page. Kept on this phone. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomiseCard(a: Ambient, rects: Map<String, Rect>, pickPhoto: (android.net.Uri) -> Unit, requestWallpaper: () -> Unit, arrange: () -> Unit, close: () -> Unit) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(pickPhoto) }
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.width(440.dp).clip(shape).background(C.surface).border(1.dp, C.line, shape)
            .clickable(remember { MutableInteractionSource() }, indication = null) {}
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Customise this page", style = T.section, color = C.textHi, modifier = Modifier.weight(1f))
            Box(Modifier.size(40.dp).clip(CircleShape).clickable(role = Role.Button, onClick = close), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Close, contentDescription = "Close", tint = C.textMid)
            }
        }
        Text("Wallpaper", style = T.label, color = C.textMid)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice("Glow", a.source == "aurora") { a.choose("aurora") }
            Choice("Strings", a.source == "strings") { a.choose("strings") }
            Choice("Plain", a.source == "plain") { a.choose("plain") }
            Choice("Photo", a.source == "photo") {
                if (a.photo == null || a.source == "photo") picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                else a.choose("photo")
            }
            Choice("PC", a.source == "pc") { a.choose("pc"); requestWallpaper() }
        }
        when {
            a.source == "photo" -> Text("Tap Photo again to pick another.", style = T.label, color = C.textLow)
            a.source == "pc" && a.pcNote != null -> Text(a.pcNote!!, style = T.label, color = C.warm)
            a.source == "pc" -> Text("Your PC's desktop picture. Tap PC again to refresh it.", style = T.label, color = C.textLow)
            a.source == "strings" -> StringOptions(a)
            a.source == "plain" -> BackgroundSwatches(a)
        }
        val pictured = a.source != "aurora"
        LabelledSlider("Dim", a.dim / 0.8f * 100f, pictured) { a.changeDim(it / 100f * 0.8f) }
        if (Build.VERSION.SDK_INT >= 31) LabelledSlider("Blur", a.blur / 24f * 100f, a.picture != null || a.source == "strings") { a.changeBlur(it / 100f * 24f) }

        Text("Show", style = T.label, color = C.textMid, modifier = Modifier.padding(top = 4.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice("Clock", a.showClock) { a.toggleClock() }
            Choice("Date", a.showDate) { a.toggleDate() }
            Choice("Music", a.showMedia) { a.toggleMedia() }
            Choice("PC stats", a.showStats) { a.toggleStats() }
            Choice("Wallpaper only", a.wallOnly) { a.wallpaperOnly(!a.wallOnly) }
        }
        if (a.wallOnly) Text("Only the wallpaper shows. Tap the screen to bring the buttons back.", style = T.label, color = C.textLow)
        if (!a.wallOnly) {
            Text("Size and place", style = T.label, color = C.textMid, modifier = Modifier.padding(top = 4.dp))
            listOf(Triple("clock", "Clock", a.showClock), Triple("date", "Date", a.showDate), Triple("stats", "PC stats", a.showStats),
                Triple("media", "Music", a.showMedia)).filter { it.third }.forEach { (id, name, _) ->
                val p = a.place(id)
                LabelledSlider(name, (p.scale - Place.MIN) / (Place.MAX - Place.MIN) * 100f, true, "${(p.scale * 100).roundToInt()}%") {
                    a.setPlace(id, p.copy(scale = Place.MIN + it / 100f * (Place.MAX - Place.MIN))); a.savePlaces()
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("Move on the screen", false, Icons.Outlined.OpenWith, onClick = arrange)
                if (a.anyPlaced) Choice("Reset", false) { a.resetPlaces() }
            }
        }
        if (a.showClock) {
            Text("Clock font", style = T.label, color = C.textMid, modifier = Modifier.padding(top = 4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DigitStyles.forEach { (key, name) -> FontChoice(name, key, a.digits == key) { a.changeDigits(key) } }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Clock", style = T.label, color = C.textMid, modifier = Modifier.width(64.dp))
                Choice("Thin", a.clock == "thin") { a.changeClock("thin") }
                Choice("Bold", a.clock == "bold") { a.changeClock("bold") }
            }
        }
        Text("Get here from Home", style = T.label, color = C.textMid, modifier = Modifier.padding(top = 4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice("Swipe up", a.swipe != "horizontal") { a.changeSwipe("vertical") }
            Choice("Swipe sideways", a.swipe == "horizontal") { a.changeSwipe("horizontal") }
        }
    }
}

/** Strings: the pattern, how many, their glow and motion, the colours (or a gradient you make) and the background. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StringOptions(a: Ambient) {
    val seeded = remember(a.stringSeed) { if (a.stringSeed == 0) 0 else java.util.Random(a.stringSeed.toLong()).nextInt(3) }
    val style = if (a.stringStyle in 0..2) a.stringStyle else seeded
    Text("Pattern", style = T.label, color = C.textMid, modifier = Modifier.padding(top = 4.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Choice("One orb", style == 0) { a.chooseStringStyle(0) }
        Choice("Two orbs", style == 1) { a.chooseStringStyle(1) }
        Choice("Waves", style == 2) { a.chooseStringStyle(2) }
        Choice("Shuffle", false, Icons.Outlined.Shuffle) { a.shuffleStrings(StringPalettes.size + a.gradients.size) }
    }
    val auto = when (style) { 1 -> 6; 2 -> 7; else -> 6 }
    val count = if (a.stringCount > 0) a.stringCount else auto
    LabelledSlider("Strings", (count - 2) / 14f * 100f, true, "$count") { a.changeStringCount(2 + (it / 100f * 14f).roundToInt()) }
    LabelledSlider("Glow", a.stringGlow / 2f * 100f, true, "${(a.stringGlow * 50).roundToInt()}%") { a.changeStringGlow(it / 100f * 2f) }
    LabelledSlider("Motion", (a.stringSpeed - 0.2f) / 2.8f * 100f, true, "%.1f×".format(a.stringSpeed)) { a.changeStringSpeed(0.2f + it / 100f * 2.8f) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(if (a.stringX != 0f || a.stringY != 0f) "Moved. Drag on the screen to move them again."
            else "Drag on the screen to move the strings.", style = T.label, color = C.textLow, modifier = Modifier.weight(1f))
        if (a.stringX != 0f || a.stringY != 0f) Choice("Centre", false) { a.centreStrings() }
    }

    // Colours: the built-in pairs, then the gradients made here, then + to make one.
    var editing by remember { mutableStateOf<Int?>(null) }     // -1 = a new gradient, else the gradient being changed
    Text("String colours", style = T.label, color = C.textMid, modifier = Modifier.padding(top = 4.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        StringPalettes.forEachIndexed { i, p ->
            Swatch(p.name, a.stringPalette == i, Brush.linearGradient(listOf(p.first, p.second))) { a.chooseStringPalette(i); editing = null }
        }
        a.gradients.forEachIndexed { i, g ->
            Swatch("Your gradient ${i + 1}", a.stringPalette == 100 + i, Brush.linearGradient(g.map { Color(it) })) {
                a.chooseStringPalette(100 + i); editing = null
            }
        }
        AddSwatch { editing = -1 }
    }
    val mine = (a.stringPalette - 100).takeIf { it in a.gradients.indices }
    if (mine != null && editing == null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Choice("Edit gradient", false) { editing = mine }
        Choice("Delete", false) { a.deleteGradient(mine) }
    }
    editing?.let { e ->
        val start = if (e >= 0) a.gradients.getOrNull(e) else null
        GradientEditor(start ?: stringColors(a).map { it.toArgb() }, onSave = { a.saveGradient(e.takeIf { it >= 0 }, it); editing = null },
            onCancel = { editing = null })
    }
    BackgroundSwatches(a)
}

@Composable
private fun BackgroundSwatches(a: Ambient) {
    Text("Background", style = T.label, color = C.textMid, modifier = Modifier.padding(top = 4.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        StringBackgrounds.forEachIndexed { i, (name, color) ->
            // The deck's own background: its dark base with a touch of the accent, so it isn't mistaken for Black.
            val fill = if (color != null) SolidColor(color) else Brush.linearGradient(listOf(C.accent.copy(alpha = 0.55f).compositeOver(C.bg), C.bg))
            Swatch(name, a.stringBackground == i, fill) { a.chooseStringBackground(i) }
        }
    }
}

/** Make a gradient of 2 to 5 colours: tap a colour to change it with the hue strip and the two sliders. */
@Composable
private fun GradientEditor(start: List<Int>, onSave: (List<Int>) -> Unit, onCancel: () -> Unit) {
    val stops = remember(start) {
        start.map { c -> FloatArray(3).also { android.graphics.Color.colorToHSV(c, it) } }.toMutableStateList()
    }
    var at by remember(start) { mutableIntStateOf(0) }
    val colors = stops.map { Color.hsv(it[0].coerceIn(0f, 359.9f), it[1].coerceIn(0f, 1f), it[2].coerceIn(0f, 1f)) }
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(C.surfaceHi).border(1.dp, C.line, shape).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(20.dp).clip(RoundedCornerShape(10.dp)).background(Brush.horizontalGradient(colors)))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            colors.forEachIndexed { i, c -> Swatch("Colour ${i + 1}", i == at, SolidColor(c)) { at = i } }
            if (stops.size < 5) AddSwatch {
                stops.add(stops[at].copyOf().also { it[0] = (it[0] + 40f) % 360f }); at = stops.size - 1
            }
            Spacer(Modifier.weight(1f))
            if (stops.size > 2) Choice("Remove", false) { stops.removeAt(at); at = at.coerceAtMost(stops.size - 1) }
        }
        val cur = stops[at.coerceIn(0, stops.size - 1)]
        HueStrip(cur[0]) { h -> stops[at] = cur.copyOf().also { it[0] = h } }
        LabelledSlider("Colour", cur[1] * 100f, true) { v -> stops[at] = stops[at].copyOf().also { it[1] = v / 100f } }
        LabelledSlider("Light", (cur[2] - 0.2f) / 0.8f * 100f, true) { v -> stops[at] = stops[at].copyOf().also { it[2] = 0.2f + v / 100f * 0.8f } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice("Save gradient", true) { onSave(colors.map { it.toArgb() }) }
            Choice("Cancel", false, onClick = onCancel)
        }
    }
}

/** A rainbow to tap or drag along to pick a hue. */
@Composable
private fun HueStrip(hue: Float, onHue: (Float) -> Unit) {
    val set by rememberUpdatedState(onHue)
    val rainbow = remember { List(7) { Color.hsv((it * 60f).coerceAtMost(359.9f), 1f, 1f) } }
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(36.dp).clip(RoundedCornerShape(18.dp)).background(Brush.horizontalGradient(rainbow))
            .pointerInput(Unit) { detectTapGestures { set((it.x / size.width).coerceIn(0f, 1f) * 359.9f) } }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { ch, _ -> ch.consume(); set((ch.position.x / size.width).coerceIn(0f, 1f) * 359.9f) }
            }
            .semantics { contentDescription = "Hue" },
    ) {
        Box(Modifier.offset(x = (maxWidth - 28.dp) * (hue / 360f) + 4.dp, y = 4.dp).size(28.dp).border(3.dp, Color.White, CircleShape)
            .padding(3.dp).clip(CircleShape).background(Color.hsv(hue.coerceIn(0f, 359.9f), 1f, 1f)))
    }
}

/** The + at the end of a row of swatches. */
@Composable
private fun AddSwatch(onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = "New gradient", onClick = onClick)
            .semantics { contentDescription = "New gradient" },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(36.dp).border(1.dp, C.line, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Add, contentDescription = null, tint = C.textMid, modifier = Modifier.size(20.dp))
        }
    }
}

/** A round colour to tap, 44 dp to touch, with a ring when chosen; its name is read out, not shown. */
@Composable
private fun Swatch(name: String, on: Boolean, fill: Brush, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.RadioButton, onClickLabel = name, onClick = onClick)
            .semantics { contentDescription = name; selected = on },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(36.dp).border(2.dp, if (on) C.textHi else Color.Transparent, CircleShape).padding(4.dp)
            .clip(CircleShape).background(fill).border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape))
    }
}

@Composable
internal fun Choice(text: String, on: Boolean, icon: ImageVector? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Box(
        Modifier.heightIn(min = 40.dp).clip(shape).background(if (on) C.accent.copy(alpha = 0.22f) else C.surfaceHi)
            .border(1.dp, if (on) C.accent else C.line, shape).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) { Icon(icon, contentDescription = null, tint = C.textMid, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)) }
            Text(text, style = T.text, color = if (on) C.textHi else C.textMid)
        }
    }
}

/** A font to pick, with "20:45" drawn in it so the choice shows what it looks like. */
@Composable
internal fun FontChoice(name: String, key: String, on: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier.width(112.dp).clip(shape).background(if (on) C.accent.copy(alpha = 0.22f) else C.surfaceHi)
            .border(1.dp, if (on) C.accent else C.line, shape)
            .clickable(role = Role.RadioButton, onClick = onClick).semantics { selected = on }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // A fixed-height slot: each font has its own line height, and the tiles must stay the same size.
        Box(Modifier.height(34.dp), contentAlignment = Alignment.Center) {
            Digits("20:45", T.reading(24, key), if (on) C.textHi else C.textMid, ghost = 0.15f,
                modifier = Modifier.semantics { contentDescription = name })
        }
        Spacer(Modifier.height(2.dp))
        Text(name, style = T.label, color = if (on) C.textHi else C.textMid)
    }
}

@Composable
private fun LabelledSlider(label: String, value: Float, enabled: Boolean, reading: String? = null, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = T.text, color = if (enabled) C.textMid else C.textLow, modifier = Modifier.width(64.dp))
        DockSlider(value.coerceIn(0f, 100f), onChange, onDone = {}, modifier = Modifier.weight(1f).fillMaxWidth(), enabled = enabled)
        if (reading != null) Text(reading, style = T.text.copy(fontFeatureSettings = "tnum"), color = C.textMid, maxLines = 1,
            modifier = Modifier.padding(start = 8.dp).width(44.dp))
    }
}
