package dev.stringdeck.ui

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
    var progress by mutableFloatStateOf(0f)
}

/** Home and, a swipe up below it, the ambient page. Swiping is off while Home's tiles are being arranged. */
@Composable
fun HomePager(editing: Boolean, home: @Composable () -> Unit, ambient: @Composable (goHome: () -> Unit) -> Unit) {
    var saved by rememberSaveable { mutableStateOf(0) }
    val pager = rememberPagerState(initialPage = saved) { 2 }
    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage + pager.currentPageOffsetFraction }.collect {
            HomePage.progress = it.coerceIn(0f, 1f); saved = pager.currentPage
        }
    }
    DisposableEffect(Unit) { onDispose { HomePage.progress = 0f } }
    var goHome by remember { mutableStateOf(false) }
    LaunchedEffect(goHome) { if (goHome) { pager.animateScrollToPage(0); goHome = false } }
    Box(Modifier.fillMaxSize()) {
        VerticalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !editing, beyondViewportPageCount = 1) { page ->
            if (page == 0) home() else ambient { goHome = true }
        }
        // Two small dots on the edge say there's a second page.
        if (!editing) Column(
            Modifier.align(Alignment.CenterEnd).padding(end = 2.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            repeat(2) { i ->
                val on = (pager.currentPage + pager.currentPageOffsetFraction).roundToInt() == i
                Box(Modifier.size(width = 3.dp, height = if (on) 14.dp else 6.dp).clip(CircleShape)
                    .background(if (on) C.textHi.copy(alpha = 0.8f) else C.textLow.copy(alpha = 0.6f)))
            }
        }
    }
}

/** The wallpaper behind the whole app while the ambient page shows: a photo, the PC's wallpaper, or slow strings. */
@Composable
fun AmbientBackdrop(a: Ambient, modifier: Modifier) {
    Box(modifier) {
        val pic: ImageBitmap? = a.picture
        when {
            pic != null -> Image(
                pic, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().then(
                    if (a.blur > 0.5f && Build.VERSION.SDK_INT >= 31) Modifier.blur(a.blur.dp) else Modifier),
            )
            a.source == "strings" -> StringWallpaper(a.stringSeed, a.stringPalette, a.stringBackground, Modifier.fillMaxSize())
        }
        if (a.dim > 0f && (pic != null || a.source == "strings")) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = a.dim)))
    }
}

/** The page itself: a big clock, the date, what's playing and one line about the PC, with a Customise button. */
@Composable
fun AmbientPage(
    a: Ambient, s: Stats?, media: MediaState, art: ImageBitmap?, pcName: String,
    send: Send, pickPhoto: (android.net.Uri) -> Unit, requestWallpaper: () -> Unit, goHome: () -> Unit,
) {
    var customising by rememberSaveable { mutableStateOf(false) }
    val now = rememberNow()
    val shadow = Shadow(Color.Black.copy(alpha = 0.55f), blurRadius = 18f)
    LaunchedEffect(a.source) { if (a.source == "pc" && a.pcWallpaper == null) requestWallpaper() }
    Box(Modifier.fillMaxSize().padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 16.dp)) {
        val music = a.showMedia && media.active && media.title.isNotBlank()
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(end = if (music) 392.dp else 0.dp)) {
            // The date, small and spaced out, over the clock.
            Text(DateTimeFormatter.ofPattern("EEEE  ·  d MMMM").format(now).uppercase(),
                style = T.label.copy(fontSize = 15.sp, lineHeight = 20.sp, letterSpacing = 2.5.sp, fontWeight = FontWeight.SemiBold, shadow = shadow),
                color = Color.White.copy(alpha = 0.8f), modifier = Modifier.padding(start = 4.dp, bottom = 12.dp))
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                // As big as fits beside the music card: the pixel and LCD digits are wider than the clean ones.
                val time = clockText(now)
                val size = minOf(176f, (maxWidth.value - 96f) / (time.length * 0.6f))
                Row(verticalAlignment = Alignment.Bottom) {
                    val weight = if (a.clock == "bold") FontWeight.Bold else FontWeight.Light
                    Digits(time, T.display(size, a.digits, weight).copy(shadow = shadow), Color.White, ghost = 0.07f)
                    // Seconds, small and in the accent: the page is alive without moving anything big.
                    Digits("%02d".format(now.second), T.display(size * 0.3f, a.digits, weight).copy(shadow = shadow), C.accent, ghost = 0.12f,
                        modifier = Modifier.padding(start = 16.dp, bottom = (size * 0.06f).dp))
                }
            }
            if (a.showStats && s != null) Instruments(s, if (music) 3 else 4, shadow, Modifier.padding(start = 4.dp, top = 24.dp))
        }
        if (music) {
            MediaPill(media, art, send, Modifier.align(Alignment.BottomEnd).padding(bottom = 4.dp))
        }
        Row(Modifier.align(Alignment.TopEnd), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassButton(Icons.Outlined.KeyboardArrowUp, "Home", onClick = goHome)
            GlassButton(Icons.Outlined.Palette, "Customise") { customising = !customising }
        }
        AnimatedVisibility(customising, Modifier.align(Alignment.TopEnd).padding(top = 56.dp), enter = fadeIn(), exit = fadeOut()) {
            CustomiseCard(a, pickPhoto, requestWallpaper) { customising = false }
        }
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
@Composable
private fun CustomiseCard(a: Ambient, pickPhoto: (android.net.Uri) -> Unit, requestWallpaper: () -> Unit, close: () -> Unit) {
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
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice("Glow", a.source == "aurora") { a.choose("aurora") }
            Choice("Strings", a.source == "strings") { a.choose("strings") }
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
        }
        val pictured = a.source != "aurora"
        LabelledSlider("Dim", a.dim / 0.8f * 100f, pictured) { a.changeDim(it / 100f * 0.8f) }
        if (Build.VERSION.SDK_INT >= 31) LabelledSlider("Blur", a.blur / 24f * 100f, a.picture != null) { a.changeBlur(it / 100f * 24f) }
        Text("Clock font", style = T.label, color = C.textMid, modifier = Modifier.padding(top = 4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DigitStyles.forEach { (key, name) -> FontChoice(name, key, a.digits == key) { a.changeDigits(key) } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Clock", style = T.label, color = C.textMid)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Choice("Thin", a.clock == "thin") { a.changeClock("thin") }
                    Choice("Bold", a.clock == "bold") { a.changeClock("bold") }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Show", style = T.label, color = C.textMid)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Choice("Music", a.showMedia) { a.toggleMedia() }
                    Choice("PC stats", a.showStats) { a.toggleStats() }
                }
            }
        }
    }
}

/** Strings: shuffle for a new random pattern, then pick the string colours and the background. */
@Composable
private fun StringOptions(a: Ambient) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Each shuffle weaves a new pattern.", style = T.label, color = C.textLow, modifier = Modifier.weight(1f))
        Choice("Shuffle", false, Icons.Outlined.Shuffle) { a.shuffleStrings(StringPalettes.size) }
    }
    Text("String colours", style = T.label, color = C.textMid, modifier = Modifier.padding(top = 4.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        StringPalettes.forEachIndexed { i, p ->
            Swatch(p.name, a.stringPalette == i, Brush.linearGradient(listOf(p.first, p.second))) { a.chooseStringPalette(i) }
        }
    }
    Text("Background", style = T.label, color = C.textMid, modifier = Modifier.padding(top = 4.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        StringBackgrounds.forEachIndexed { i, (name, color) ->
            // The deck's own background: its dark base with a touch of the accent, so it isn't mistaken for Black.
            val fill = if (color != null) SolidColor(color) else Brush.linearGradient(listOf(C.accent.copy(alpha = 0.55f).compositeOver(C.bg), C.bg))
            Swatch(name, a.stringBackground == i, fill) { a.chooseStringBackground(i) }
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
private fun Choice(text: String, on: Boolean, icon: ImageVector? = null, onClick: () -> Unit) {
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
private fun LabelledSlider(label: String, value: Float, enabled: Boolean, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = T.text, color = if (enabled) C.textMid else C.textLow, modifier = Modifier.width(56.dp))
        DockSlider(value, onChange, onDone = {}, modifier = Modifier.weight(1f).fillMaxWidth(), enabled = enabled)
    }
}
