package dev.stringdeck.ui

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.material.icons.outlined.LightMode
import dev.stringdeck.ui.theme.DefaultTiles
import dev.stringdeck.ui.theme.ClassicTiles
import android.text.format.DateFormat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeDown
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Screenshot
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DesktopAccessDisabled
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.stringdeck.data.LauncherItem
import dev.stringdeck.data.Stats
import dev.stringdeck.data.Welcome
import dev.stringdeck.data.gb
import dev.stringdeck.data.ghz
import dev.stringdeck.data.rate
import dev.stringdeck.data.uptime
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.Dock
import dev.stringdeck.ui.theme.S
import dev.stringdeck.ui.theme.T
import dev.stringdeck.ui.theme.Tile
import dev.stringdeck.ui.theme.TileIds
import dev.stringdeck.ui.theme.temp
import dev.stringdeck.ui.theme.tempState
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

typealias Send = (String, Map<String, Any>) -> Unit

val TileNames = mapOf(
    "hero" to "Big reading", "cpu" to "CPU", "gpu" to "GPU", "memory" to "Memory", "disk" to "Disk",
    "network" to "Network", "battery" to "Battery", "volume" to "Volume", "uptime" to "Up time", "pc" to "This PC",
    "clock" to "Clock", "apps" to "App keys", "actions" to "Quick actions", "media" to "Now playing", "assistant" to "Assistant",
    "stats" to "PC readings", "sound" to "Volume and brightness", "meeting" to "Meeting",
)
private val TileHints = mapOf(
    "hero" to "The reading you chose on the PC, with its graph", "cpu" to "Load and temperature", "gpu" to "Temperature and load",
    "memory" to "In use, with a bar", "disk" to "Space used on the system drive", "network" to "Download and upload speed",
    "battery" to "Charge and power", "volume" to "Tap to mute", "uptime" to "Time since the last restart",
    "pc" to "Name and connection", "clock" to "Time and date", "apps" to "Your first app keys", "actions" to "Lock, mute, play…",
    "media" to "What your PC is playing, with controls", "assistant" to "Talk to your PC: open apps, mute, ask how hot it is",
    "stats" to "CPU, GPU, memory, disk, network and battery in one slim strip",
    "sound" to "Sliders for the PC's sound and screen", "meeting" to "The call's mic, camera, hand and leave",
)

/** Home's edit mode, shared with the top bar (which turns into the edit bar while you arrange tiles). */
object HomeEdit {
    var editing by mutableStateOf(false)
    var adding by mutableStateOf(false)
}

/**
 * Home: a bento grid of tiles. Hold any tile to rearrange: drag to move, drag the corner to resize,
 * × to take a tile off, "Add tile" to put one back. The new layout goes to the PC and the Windows app.
 */
@Composable
fun HomeScreen(
    pc: Welcome,
    s: Stats?,
    stale: Boolean,
    history: Map<String, List<Float>>,
    send: Send,
    open: (String) -> Unit,
    apps: List<LauncherItem> = emptyList(),
    icons: Map<String, ImageBitmap> = emptyMap(),
    latency: Int? = null,
    media: dev.stringdeck.data.MediaState = dev.stringdeck.data.MediaState(false),
    mediaArt: ImageBitmap? = null,
    ask: (String?) -> Unit = {},
    openMeeting: () -> Unit = {},
) {
    val layout = Dock.config.layout
    val editing = HomeEdit.editing
    val inTabs = layout.navStyle == "tabs"
    val save: (List<Tile>) -> Unit = { tiles ->
        Dock.config = Dock.config.copy(layout = Dock.config.layout.copy(tiles = tiles))
        send("set_tiles", mapOf("tiles" to JSONArray(tiles.map { JSONObject().put("id", it.id).put("w", it.w).put("h", it.h) })))
    }
    Box(Modifier.fillMaxSize().padding(horizontal = S.pad, vertical = 16.dp)) {
        DragGrid(
            items = layout.tiles,
            keyOf = { it.id },
            sizeOf = { it.w to it.h },
            cols = layout.gridCols,
            rows = layout.gridRows,
            editing = editing,
            onStartEditing = { HomeEdit.editing = true },
            onCommit = save,
            modifier = Modifier.fillMaxSize().padding(bottom = if (editing && !inTabs) 72.dp else 0.dp),
            resize = { t, w, h -> t.copy(w = w, h = h) },
            minWidth = { minWidth(it.id) },
        ) { t, w, h, lifted ->
            Box(Modifier.fillMaxSize()) {
                TileBody(t, w, h, pc, s, stale, history, send, open, apps, icons, latency, editing, media, mediaArt, ask, openMeeting)
                if (editing) EditMarks(lifted) { save(layout.tiles.filter { it.id != t.id }) }
            }
        }
        if (editing && !inTabs) EditBar(Modifier.align(Alignment.BottomCenter))
        if (HomeEdit.adding) AddTileSheet(layout.tiles, layout.gridCols, layout.gridRows, { tiles, cols, rows ->
            Dock.config = Dock.config.copy(layout = Dock.config.layout.copy(tiles = tiles, gridCols = cols, gridRows = rows))
            send("set_tiles", mapOf("tiles" to JSONArray(tiles.map { JSONObject().put("id", it.id).put("w", it.w).put("h", it.h) }),
                "cols" to cols, "rows" to rows))
        }, { id -> save(layout.tiles + Tile(id, defaultWidth(id), 1)) }) {
            HomeEdit.adding = false
        }
    }
}

private fun minWidth(id: String) = when (id) {
    "stats" -> 3
    "apps", "media", "assistant", "sound", "meeting" -> 2
    else -> 1
}

private fun defaultWidth(id: String) = when (id) {
    "stats" -> 4
    "apps", "assistant" -> 3
    "hero", "clock", "media", "actions", "sound", "meeting" -> 2
    else -> 1
}

/** While editing: an accent outline, a remove button and a resize grip in the corner. */
@Composable
private fun BoxScope.EditMarks(lifted: Boolean, remove: () -> Unit) {
    val s = shape
    Box(Modifier.matchParentSize().border(if (lifted) 2.dp else 1.5.dp, C.accent.copy(alpha = if (lifted) 1f else 0.7f), s))
    Box(
        Modifier.align(Alignment.TopEnd).padding(6.dp).size(32.dp).clip(CircleShape).background(C.surface)
            .border(1.dp, C.line, CircleShape).clickable(role = Role.Button, onClick = remove),
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Outlined.Close, "Remove tile", tint = C.textHi, modifier = Modifier.size(18.dp)) }
    Box(
        Modifier.align(Alignment.BottomEnd).padding(6.dp).size(26.dp).clip(RoundedCornerShape(8.dp)).background(C.accent),
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Outlined.OpenInFull, null, tint = C.onAccent, modifier = Modifier.size(15.dp)) }
}

/** "Drag to move", Add tile and Done: in the top bar with tabs, floating at the bottom otherwise. */
@Composable
fun EditBar(modifier: Modifier, floating: Boolean = true) {
    val pill = RoundedCornerShape(28.dp)
    Row(
        if (floating) modifier.padding(bottom = 4.dp).clip(pill).background(C.surface).border(1.dp, C.line, pill).padding(6.dp) else modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Arranging Home", style = T.title, color = C.textHi, modifier = Modifier.padding(start = 14.dp))
        Text("Drag to move · drag a corner to resize · × to remove", style = T.text, color = C.textMid,
            modifier = Modifier.padding(horizontal = 14.dp).weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
        ActionTile(Icons.Outlined.Add, "Add tile", { HomeEdit.adding = true }, Modifier.widthIn(min = 132.dp))
        PrimaryButton("Done", { HomeEdit.editing = false; HomeEdit.adding = false }, Modifier.width(104.dp))
    }
}

@Composable
private fun AddTileSheet(tiles: List<Tile>, cols: Int, rows: Int, use: (List<Tile>, Int, Int) -> Unit, add: (String) -> Unit, close: () -> Unit) {
    val missing = TileIds.filter { id -> tiles.none { it.id == id } }
    Scrim(close) {
        Card(Modifier.fillMaxWidth(0.8f).fillMaxHeight(0.86f), padding = 20.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Add a tile", style = T.title, color = C.textHi, modifier = Modifier.weight(1f))
                IconButton(Icons.Outlined.Close, "Close", close)
            }
            Text("Ready-made layouts (these replace the tiles you have now)", style = T.text, color = C.textMid)
            Row(Modifier.padding(top = 8.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("Controls first", tiles == DefaultTiles) { use(DefaultTiles, 6, 4); close() }
                Choice("Big readings", tiles == ClassicTiles) { use(ClassicTiles, 5, 3); close() }
            }
            Text("Or add one tile. It goes in the first free space. Make a tile smaller if there is no room.", style = T.text, color = C.textMid)
            Spacer(Modifier.height(12.dp))
            if (missing.isEmpty()) Text("Every tile is already on Home.", style = T.body, color = C.textMid)
            LazyVerticalGrid(GridCells.Fixed(3), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(missing) { id ->
                    val fits = pack((tiles + Tile(id, defaultWidth(id), 1)).map { it.w to it.h }, cols, rows).last() != null
                    Card(Modifier.fillMaxWidth().heightIn(min = 76.dp), onClick = { if (fits) { add(id); close() } }, padding = 14.dp) {
                        Text(TileNames[id] ?: id, style = T.section, color = if (fits) C.textHi else C.textLow)
                        Text(if (fits) TileHints[id] ?: "" else "No room: make a tile smaller first", style = T.label, color = C.textMid,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- tiles

@Composable
private fun TileBody(
    t: Tile, w: Int, h: Int, pc: Welcome, s: Stats?, stale: Boolean, history: Map<String, List<Float>>,
    send: Send, open: (String) -> Unit, apps: List<LauncherItem>, icons: Map<String, ImageBitmap>, latency: Int?, editing: Boolean,
    media: dev.stringdeck.data.MediaState, mediaArt: ImageBitmap?, ask: (String?) -> Unit,
    openMeeting: () -> Unit,
) {
    fun tap(f: (() -> Unit)?): (() -> Unit)? = if (editing) null else f
    when (t.id) {
        "hero" -> HeroTile(pc, s, stale, history, w, h, tap(if ("processes" in Dock.config.layout.pages) ({ open("processes") }) else null))
        "pc" -> PcTile(pc, stale, latency, w, tap { open("settings") })
        "clock" -> ClockTile(w, h)
        "stats" -> StatsStrip(s, stale, send, open, tap(if ("processes" in Dock.config.layout.pages) ({ open("processes") }) else null))
        "sound" -> SoundTile(s, send, h, editing)
        "meeting" -> MeetingTile(s, send, h, editing, openMeeting)
        "media" -> NowPlayingCard(media, mediaArt, send, Modifier.fillMaxSize(), cells = h, editing = editing)
        "apps" -> AppKeys(apps, icons, send, open, h, editing)
        "actions" -> ActionKeys(s, send, w, h, editing)
        "assistant" -> AssistantTile(w, h, editing, ask)
        else -> {
            if (s == null) Card(Modifier.fillMaxSize()) { Text(TileNames[t.id] ?: "", style = T.label, color = C.textMid); Text("…", style = T.numM, color = C.textLow) }
            else readout(t.id, s, stale, send, open)?.let { ReadoutTile(it, w, h, history, tap(it.onClick)) }
                ?: Card(Modifier.fillMaxSize()) { Text(TileNames[t.id] ?: "", style = T.label, color = C.textMid); Text("Not on this PC", style = T.text, color = C.textLow) }
        }
    }
}

/** Small coloured label for a state (Normal, Warm, Connected): a tinted pill, never colour alone. */
@Composable
fun Chip(text: String, color: Color) {
    Box(Modifier.clip(RoundedCornerShape(8.dp)).background(color.copy(alpha = 0.16f)).padding(horizontal = 8.dp, vertical = 2.dp)) {
        Text(text, style = T.label, color = color, maxLines = 1)
    }
}

private fun wordColor(word: String) = when (word) {
    "Hot" -> C.hot
    "Warm" -> C.warm
    else -> C.accent2
}

@Composable
private fun HeroTile(pc: Welcome, s: Stats?, stale: Boolean, history: Map<String, List<Float>>, w: Int, h: Int, onClick: (() -> Unit)?) {
    val layout = Dock.config.layout
    val hero = layout.hero.let { if (it == "cpu_temp" && s != null && s.cpuTemp == null) "cpu_load" else it }
    if (hero == "clock") { ClockTile(w, h); return }
    val v = heroValues(hero, pc, s)
    val big = w >= 2 && h >= 2
    Card(Modifier.fillMaxSize(), onClick = onClick, padding = if (big) 20.dp else 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(v.title, style = if (big) T.title else T.section, color = C.textHi, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
            if (v.word.isNotEmpty() && !stale) { Spacer(Modifier.width(10.dp)); Chip(v.word, wordColor(v.word)) }
        }
        if (big) Text(v.subtitle, style = T.label, color = C.textMid, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val valueColor = if (stale) C.textLow else v.color
        val graph = history[v.historyKey] ?: emptyList()
        if (big && layout.heroStyle == "gauge") {
            Row(Modifier.fillMaxWidth().weight(1f).padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Gauge((graph.lastOrNull() ?: 0f) / 100f, if (stale) C.textLow else v.graphColor, Modifier.fillMaxHeight().aspectRatio(1f)) { large ->
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(v.value, style = if (large) T.numL else T.num, color = valueColor)
                        Text(v.unit.trim(), style = T.label, color = C.textMid, modifier = Modifier.padding(bottom = 4.dp, start = 2.dp))
                    }
                }
                Spacer(Modifier.width(20.dp))
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { v.metrics.forEach { (l, x) -> Metric(l, x, stale) } }
            }
            return@Card
        }
        Row(Modifier.padding(top = if (big) 4.dp else 2.dp), verticalAlignment = Alignment.Bottom) {
            Text(v.value, style = if (big) T.numXL else T.numM, color = valueColor, maxLines = 1)
            Text(v.unit, style = if (big) T.num else T.label, color = C.textMid, modifier = Modifier.padding(bottom = if (big) 10.dp else 4.dp, start = 4.dp))
            if (big && v.metrics.isNotEmpty()) {
                Spacer(Modifier.width(20.dp))
                Box(Modifier.padding(bottom = 12.dp).width(1.dp).height(44.dp).background(C.line))
                Spacer(Modifier.width(20.dp))
                Column(Modifier.padding(bottom = 6.dp)) {
                    Text(v.metrics[0].second, style = T.numL, color = if (stale) C.textLow else C.textHi, maxLines = 1)
                    Text(v.metrics[0].first, style = T.label, color = C.textMid, maxLines = 1)
                }
            }
        }
        if (layout.heroGraph && (h >= 2 || w >= 2)) {
            Sparkline(graph, Modifier.fillMaxWidth().weight(1f).padding(top = 8.dp), color = if (stale) C.textLow else v.graphColor, fixedRange = v.range)
            if (big) Row(Modifier.fillMaxWidth()) {
                Text("90 s ago", style = T.label, color = C.textLow, modifier = Modifier.weight(1f))
                Text("Now", style = T.label, color = C.textLow)
            }
        } else {
            Spacer(Modifier.weight(1f))
            if (v.metrics.isNotEmpty()) Text(v.metrics.joinToString(" · ") { "${it.first} ${it.second}" }, style = T.label, color = C.textMid, maxLines = 1)
        }
        if (v.hint != null && big) Text(v.hint, style = T.label, color = C.warm, modifier = Modifier.padding(top = 6.dp))
    }
}

/** A 240° dial, with the value in the middle. */
@Composable
private fun Gauge(fraction: Float, color: Color, modifier: Modifier, center: @Composable ColumnScope.(big: Boolean) -> Unit) {
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(400), label = "gauge")
    val track = C.line
    val end = C.accent2
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val big = maxWidth >= 150.dp
        Canvas(Modifier.fillMaxSize().padding(4.dp)) {
            val w = 10.dp.toPx()
            val inset = w / 2
            val arc = Size(size.minDimension - w, size.minDimension - w)
            val tl = Offset(inset, inset)
            drawArc(track, 150f, 240f, false, tl, arc, style = Stroke(w, cap = StrokeCap.Round))
            if (f > 0.005f) {
                val brush = Brush.sweepGradient(listOf(color, end, color))
                drawArc(brush, 150f, 240f * f, false, tl, arc, alpha = 0.25f, style = Stroke(w * 2.2f, cap = StrokeCap.Round))
                drawArc(brush, 150f, 240f * f, false, tl, arc, style = Stroke(w, cap = StrokeCap.Round))
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) { center(big) }
    }
}

private class HeroValues(
    val title: String, val subtitle: String, val value: String, val unit: String,
    val word: String, val color: Color, val graphColor: Color,
    val historyKey: String, val range: ClosedFloatingPointRange<Float>?,
    val metrics: List<Pair<String, String>>, val hint: String? = null,
)

private fun pct(v: Double?) = v?.let { "${it.roundToInt()}%" } ?: "—"

@Composable
private fun heroValues(hero: String, pc: Welcome, s: Stats?): HeroValues {
    val cpuName = pc.cpu.replace("(R)", "").replace("(TM)", "")
    val gpu = s?.gpu
    return when (hero) {
        "cpu_temp" -> {
            val (c, w) = tempState(s?.cpuTemp)
            val (v, u) = temp(s?.cpuTemp ?: 0.0)
            HeroValues("CPU", cpuName, v, u, w, c, if (c == C.textHi) C.accent else c, "cpu_temp", null,
                listOf("CPU load" to pct(s?.cpuLoad), "Clock" to "${ghz(s?.cpuClock)} GHz", "Up" to uptime(s?.uptime ?: 0)))
        }
        "gpu_temp" -> {
            val (c, w) = tempState(gpu?.temp)
            val (v, u) = gpu?.temp?.let { temp(it) } ?: ("—" to "")
            HeroValues("GPU", gpu?.name ?: pc.gpu ?: "Graphics", v, u, w, c, if (c == C.textHi) C.accent else c, "gpu_temp", null,
                listOf("GPU load" to pct(gpu?.load), "Memory" to (gpu?.memUsed?.let { "${gb(it)} / ${gb(gpu.memTotal ?: 0.0)} GB" } ?: "—")))
        }
        "gpu_load" -> HeroValues("GPU load", gpu?.name ?: pc.gpu ?: "Graphics", "${(gpu?.load ?: 0.0).roundToInt()}", "%", "",
            C.textHi, C.accent, "gpu_load", 0f..100f,
            listOf("Temperature" to (gpu?.temp?.let { temp(it).let { (v, u) -> "$v$u" } } ?: "—")))
        "memory" -> {
            val used = s?.memUsed ?: 0.0
            val total = s?.memTotal ?: 1.0
            HeroValues("Memory", "${gb(total)} GB installed", gb(used), "GB", "", C.textHi, C.accent, "memory", 0f..100f,
                listOf("In use" to "${(100 * used / total).roundToInt()}%", "Free" to "${gb(total - used)} GB"))
        }
        else -> {
            val noTemp = s != null && s.cpuTemp == null
            HeroValues("CPU load", cpuName, "${(s?.cpuLoad ?: 0.0).roundToInt()}", "%", "", C.textHi, C.accent, "cpu_load", 0f..100f,
                listOfNotNull(s?.cpuTemp?.let { "Temperature" to temp(it).let { (v, u) -> "$v$u" } }, "Up" to uptime(s?.uptime ?: 0)),
                hint = if (noTemp && Dock.config.layout.hero == "cpu_temp") "For CPU temperature, run LibreHardwareMonitor on the PC." else null)
        }
    }
}

@Composable
private fun Metric(label: String, value: String, stale: Boolean) {
    Column {
        Text(label, style = T.label, color = C.textMid)
        Text(value, style = T.text.copy(fontFeatureSettings = "tnum"), color = if (stale) C.textLow else C.textHi, maxLines = 1)
    }
}

@Composable
private fun ClockTile(w: Int, h: Int) {
    val now = rememberNow()
    val h24 = DateFormat.is24HourFormat(LocalContext.current)
    Card(Modifier.fillMaxSize(), padding = 16.dp) {
        Spacer(Modifier.weight(1f))
        Text(DateTimeFormatter.ofPattern(if (h24) "HH:mm" else "h:mm").format(now), style = if (w >= 2 && h >= 2) T.numXL else T.numL, color = C.textHi)
        Text(DateTimeFormatter.ofPattern(if (w >= 2) "EEEE d MMMM" else "EEE d MMM").format(now), style = T.text, color = C.textMid, maxLines = 1)
        Spacer(Modifier.weight(1f))
    }
}

@Composable
private fun PcTile(pc: Welcome, stale: Boolean, latency: Int?, w: Int, onClick: (() -> Unit)?) {
    Card(Modifier.fillMaxSize(), onClick = onClick, padding = 14.dp) {
        Text(pc.name, style = T.section, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(6.dp))
        Chip(if (stale) "Reconnecting" else "Connected", if (stale) C.warm else C.accent2)
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Wifi, null, tint = C.textMid, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Wi-Fi", style = T.label, color = C.textMid, modifier = Modifier.weight(1f))
            if (latency != null) Text("$latency ms", style = T.label.copy(fontFeatureSettings = "tnum"), color = C.textHi)
        }
    }
}

// ---------------------------------------------------------------- readouts

private class Readout(
    val label: String, val value: String, val unit: String, val detail: String,
    val fraction: Float?, val color: Color, val barColor: Color, val onClick: (() -> Unit)?,
    val word: String = "", val historyKey: String? = null, val range: ClosedFloatingPointRange<Float>? = 0f..100f,
    val lines: List<Pair<ImageVector, String>> = emptyList(),
)

@Composable
private fun readout(id: String, s: Stats, stale: Boolean, send: Send, open: (String) -> Unit): Readout? {
    val hi = if (stale) C.textLow else C.textHi
    val procs = if ("processes" in Dock.config.layout.pages) ({ open("processes") }) else null
    return when (id) {
        "cpu" -> {
            val (c, w) = tempState(s.cpuTemp)
            Readout("CPU", "${s.cpuLoad.roundToInt()}", "%", s.cpuTemp?.let { temp(it).let { (v, u) -> "$v$u" } } ?: "${ghz(s.cpuClock)} GHz",
                (s.cpuLoad / 100).toFloat(), hi, if (w == "Warm" || w == "Hot") c else C.accent, procs,
                word = w.takeIf { it == "Warm" || it == "Hot" } ?: "", historyKey = "cpu_load")
        }
        "gpu" -> {
            val g = s.gpu ?: return null
            val (c, w) = tempState(g.temp)
            val (v, u) = g.temp?.let { temp(it) } ?: ("—" to "")
            Readout("GPU", v, u, g.load?.let { "${it.roundToInt()}% load" } ?: "", ((g.load ?: 0.0) / 100).toFloat(),
                if (stale) hi else c, if (c == C.textHi) C.accent2 else c, procs,
                word = w.takeIf { it == "Warm" || it == "Hot" } ?: "", historyKey = if (g.load != null) "gpu_load" else "gpu_temp",
                range = if (g.load != null) 0f..100f else null)
        }
        "memory" -> Readout("Memory", gb(s.memUsed), "", "of ${gb(s.memTotal)} GB", (s.memUsed / s.memTotal).toFloat(), hi, C.accent, procs,
            historyKey = "memory")
        "disk" -> Readout("Disk ${s.diskName}", gb(s.diskUsed), "", "of ${gb(s.diskTotal)} GB", (s.diskUsed / s.diskTotal).toFloat(), hi,
            if (s.diskUsed / s.diskTotal > 0.9) C.warm else C.accent, null)
        "network" -> {
            val (dn, du) = rate(s.netDown)
            val (up, uu) = rate(s.netUp)
            Readout("Network", "", "", "", null, hi, C.accent, null,
                lines = listOf(Icons.Outlined.ArrowDownward to "$dn $du", Icons.Outlined.ArrowUpward to "$up $uu"))
        }
        "battery" -> {
            val b = s.battery ?: return null
            val low = s.plugged != true && b <= 20
            Readout("Battery", "$b", "%", if (s.plugged == true) "Plugged in" else "On battery", b / 100f, hi, if (low) C.warm else C.accent2, null,
                word = if (low) "Low" else "")
        }
        "volume" -> {
            val v = s.volume ?: return null
            Readout("Volume", if (s.muted == true) "Muted" else "$v", if (s.muted == true) "" else "%",
                "Tap to ${if (s.muted == true) "unmute" else "mute"}", v / 100f, hi, if (s.muted == true) C.textLow else C.accent,
                onClick = { send("toggle_mute", emptyMap()) })
        }
        "uptime" -> Readout("Up time", uptime(s.uptime), "", "Since last restart", null, hi, C.accent, null)
        else -> null
    }
}

@Composable
private fun ReadoutTile(r: Readout, w: Int, h: Int, history: Map<String, List<Float>>, onClick: (() -> Unit)?) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // A short tile (the deck's row of readings) gets the slim chip: label, number, a thin bar.
        if (maxHeight < 100.dp) CompactReadout(r, history, onClick, wide = maxWidth >= 150.dp)
        else FullReadout(r, w, h, history, onClick)
    }
}

@Composable
private fun CompactReadout(r: Readout, history: Map<String, List<Float>>, onClick: (() -> Unit)?, wide: Boolean) {
    Card(Modifier.fillMaxSize(), onClick = onClick, padding = 10.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(r.label, style = T.label, color = C.textMid, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
            if (r.word.isNotEmpty()) { Spacer(Modifier.width(6.dp)); Chip(r.word, wordColor(r.word)) }
        }
        if (r.lines.isNotEmpty()) {
            Spacer(Modifier.weight(1f))
            r.lines.forEachIndexed { i, (icon, text) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, null, tint = if (i == 0) C.accent else C.accent2, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(text, style = T.section.copy(fontFeatureSettings = "tnum"), color = r.color, maxLines = 1)
                }
            }
            return@Card
        }
        val graph = r.historyKey?.let { history[it] }
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(r.value, style = T.num, color = r.color, maxLines = 1)
            val tail = if (r.detail.startsWith("of ")) " / " + r.detail.removePrefix("of ") else if (r.unit.isNotEmpty()) " ${r.unit}" else ""
            if (tail.isNotEmpty()) Text(tail, style = T.label, color = C.textMid, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp).weight(1f, fill = false))
            if (wide && graph != null && r.label == "CPU") {
                Spacer(Modifier.width(8.dp))
                Sparkline(graph.takeLast(30), Modifier.weight(1f).height(22.dp), color = r.barColor, capacity = 30, fixedRange = r.range)
            }
        }
        if (r.fraction != null) Meter(r.fraction, color = r.barColor)
    }
}

@Composable
private fun FullReadout(r: Readout, w: Int, h: Int, history: Map<String, List<Float>>, onClick: (() -> Unit)?) {
    val roomy = w >= 2 || h >= 2
    Card(Modifier.fillMaxSize(), onClick = onClick, padding = if (S.compact) 12.dp else 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(r.label, style = T.section, color = C.textHi, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
            if (r.word.isNotEmpty()) { Spacer(Modifier.width(8.dp)); Chip(r.word, wordColor(r.word)) }
        }
        if (r.lines.isNotEmpty()) {
            Spacer(Modifier.weight(1f))
            r.lines.forEachIndexed { i, (icon, text) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, null, tint = if (i == 0) C.accent else C.accent2, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(text, style = T.num, color = r.color, maxLines = 1)
                }
            }
            Spacer(Modifier.weight(1f))
            return@Card
        }
        Spacer(Modifier.height(2.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(r.value, style = T.numM, color = r.color, maxLines = 1)
            if (r.unit.isNotEmpty()) Text(" ${r.unit}", style = T.text, color = C.textMid, modifier = Modifier.padding(bottom = 3.dp))
        }
        Text(r.detail, style = T.label, color = C.textMid, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val graph = r.historyKey?.let { history[it] }
        if (roomy && graph != null) {
            Sparkline(graph, Modifier.fillMaxWidth().weight(1f).padding(top = 6.dp), color = r.barColor, fixedRange = r.range)
        } else {
            Spacer(Modifier.weight(1f))
            if (r.fraction != null) Meter(r.fraction, color = r.barColor)
        }
    }
}

/** Every reading in one row: name, number and a thin bar each. A tap opens what is running on the PC. */
@Composable
private fun StatsStrip(s: Stats?, stale: Boolean, send: Send, open: (String) -> Unit, onClick: (() -> Unit)?) {
    Card(Modifier.fillMaxSize(), onClick = onClick, padding = 0.dp) {
        val items = if (s == null) emptyList() else listOf("cpu", "gpu", "memory", "disk", "network", "battery").mapNotNull { readout(it, s, stale, send, open) }
        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) { Text("Reading the PC…", style = T.text, color = C.textMid) }
            return@Card
        }
        Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            items.forEach { r ->
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (r.lines.isNotEmpty()) Column {
                            r.lines.forEachIndexed { i, (icon, text) ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(icon, if (i == 0) "Download" else "Upload", tint = if (i == 0) C.accent else C.accent2, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(text, style = T.text.copy(fontFeatureSettings = "tnum"), color = r.color, maxLines = 1)
                                }
                            }
                        } else {
                            Text(r.label, style = T.label, color = if (r.word.isNotEmpty()) wordColor(r.word) else C.textMid, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            // Memory and disk as a share: it fits, and the bar under it says the same.
                            val share = if (r.label == "Memory" || r.label.startsWith("Disk")) r.fraction else null
                            Text(share?.let { "${(it * 100).roundToInt()}" } ?: r.value, modifier = Modifier.padding(start = 6.dp),
                                style = T.section.copy(fontSize = T.body.fontSize, fontFeatureSettings = "tnum"), color = r.color, maxLines = 1)
                            Text(if (share != null) "%" else if (r.label == "CPU") "% ${if (r.detail.endsWith("Hz")) "" else r.detail}".trimEnd() else r.unit,
                                style = T.label, color = C.textMid, maxLines = 1)
                        }
                    }
                    if (r.fraction != null) { Spacer(Modifier.height(4.dp)); Meter(r.fraction, color = r.barColor) }
                }
            }
        }
    }
}

/** The PC's sound and, when it can be set, its screen brightness. The icon beside the volume mutes. */
@Composable
private fun SoundTile(s: Stats?, send: Send, cells: Int, editing: Boolean) {
    val muted = s?.muted == true
    Card(Modifier.fillMaxSize(), padding = if (cells <= 1) 8.dp else 12.dp) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceEvenly) {
            if (cells >= 2) Text(if (muted) "Sound is muted" else "PC sound", style = T.section, color = C.textHi, maxLines = 1)
            LiveSlider("Volume", s?.volume, enabled = !editing && s?.volume != null, lead = {
                val view = androidx.compose.ui.platform.LocalView.current
                Box(
                    Modifier.padding(end = 8.dp).size(44.dp).clip(CircleShape).background(if (muted) C.hot.copy(alpha = 0.2f) else C.surface)
                        .border(1.dp, if (muted) C.hot else C.line, CircleShape)
                        .clickable(enabled = !editing, role = Role.Button) { tap(view); send("toggle_mute", emptyMap()) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(if (muted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp, if (muted) "Unmute the PC" else "Mute the PC",
                        tint = if (muted) C.hot else C.textHi, modifier = Modifier.size(22.dp))
                }
            }) { send("volume", mapOf("level" to it)) }
            if (cells >= 2 && s?.brightness != null) LiveSlider("Brightness", s.brightness, enabled = !editing, lead = {
                Box(Modifier.padding(end = 8.dp).size(44.dp), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.LightMode, "Screen brightness", tint = C.textMid, modifier = Modifier.size(22.dp))
                }
            }) { send("brightness", mapOf("level" to it)) }
        }
    }
}

// ---------------------------------------------------------------- key rows

/** Your first app keys as their own tiles, then "All apps". Taps launch on the PC (not while editing). */
@Composable
private fun AppKeys(apps: List<LauncherItem>, icons: Map<String, ImageBitmap>, send: Send, open: (String) -> Unit, rows: Int, editing: Boolean) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val perRow = ((maxWidth + S.gap) / (96.dp + S.gap)).toInt().coerceAtLeast(2)
        val slots = perRow * rows
        val showAll = "apps" in Dock.config.layout.pages
        // The icon gives way to the name on a short row, so big text is never cut off.
        val rowH = (maxHeight - S.gap * (rows - 1)) / rows
        val nameH = with(androidx.compose.ui.platform.LocalDensity.current) { T.label.lineHeight.toDp() }
        val iconSize = (rowH - 16.dp - 6.dp - nameH).coerceIn(20.dp, 34.dp)
        val n = (if (showAll) slots - 1 else slots).coerceAtMost(apps.size)
        val keys = apps.take(n).mapIndexed { i, a -> a to { if (!editing) send("launch", mapOf("index" to i)) } } +
            (if (showAll) listOf(LauncherItem("All apps", "key", null, null) to { if (!editing) open("apps") }) else emptyList())
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(S.gap)) {
            keys.chunked(perRow).forEach { row ->
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(S.gap)) {
                    row.forEach { (item, go) ->
                        AppKey(item, item.icon?.let { icons[it] }, go, Modifier.weight(1f).fillMaxHeight(), iconSize = iconSize)
                    }
                    repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

data class QuickAction(val icon: ImageVector, val label: String, val action: String, val toggled: Boolean = false)

fun quickAction(id: String, s: Stats?): QuickAction? = when (id) {
    "lock" -> QuickAction(Icons.Outlined.Lock, "Lock", "lock")
    "toggle_mute" -> if (s?.muted == true) QuickAction(Icons.AutoMirrored.Outlined.VolumeOff, "Unmute", "toggle_mute", toggled = true)
    else QuickAction(Icons.AutoMirrored.Outlined.VolumeUp, "Mute", "toggle_mute")
    "play_pause" -> QuickAction(Icons.Outlined.PlayArrow, "Play / pause", "play_pause")
    "prev" -> QuickAction(Icons.Outlined.SkipPrevious, "Previous", "prev")
    "next" -> QuickAction(Icons.Outlined.SkipNext, "Next", "next")
    "vol_down" -> QuickAction(Icons.AutoMirrored.Outlined.VolumeDown, "Volume down", "vol_down")
    "vol_up" -> QuickAction(Icons.AutoMirrored.Outlined.VolumeUp, "Volume up", "vol_up")
    "screen_off" -> QuickAction(Icons.Outlined.DesktopAccessDisabled, "Screen off", "screen_off")
    "sleep" -> QuickAction(Icons.Outlined.Bedtime, "Sleep", "sleep")
    "screenshot" -> QuickAction(Icons.Outlined.Screenshot, "Screenshot", "key_screenshot")
    else -> null
}

@Composable
private fun ActionKeys(s: Stats?, send: Send, cols: Int, rows: Int, editing: Boolean) {
    val actions = Dock.config.layout.quickActions.mapNotNull { quickAction(it, s) }
    if (actions.isEmpty()) { Card(Modifier.fillMaxSize()) { Text("Choose quick actions in the Windows app.", style = T.text, color = C.textMid) }; return }
    // One column wide: a list of keys, icon beside the label (the deck's "Quick" tile).
    val list = cols == 1
    val perRow = if (list) 1 else ((actions.size + rows - 1) / rows).coerceAtLeast(1)
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(if (list) 8.dp else S.gap)) {
        actions.chunked(perRow).forEach { row ->
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(S.gap)) {
                row.forEach { a ->
                    // Four beside each other are narrow: the short name fits, and a screen reader still says the whole one.
                    val short = if (!list && perRow >= 2 * cols) when (a.action) { "play_pause" -> "Play"; "screen_off" -> "Off"; else -> a.label } else a.label
                    ActionTile(a.icon, short, { if (!editing) send(a.action, emptyMap()) }, Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = a.label },
                        toggled = a.toggled, stacked = !list)
                }
                repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
