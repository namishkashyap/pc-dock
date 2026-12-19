package dev.pcdock.ui

import android.text.format.DateFormat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeDown
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.DesktopAccessDisabled
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.pcdock.data.LauncherItem
import dev.pcdock.data.Stats
import dev.pcdock.data.Welcome
import dev.pcdock.data.gb
import dev.pcdock.data.ghz
import dev.pcdock.data.rate
import dev.pcdock.data.uptime
import dev.pcdock.ui.theme.C
import dev.pcdock.ui.theme.Dock
import dev.pcdock.ui.theme.S
import dev.pcdock.ui.theme.T
import dev.pcdock.ui.theme.temp
import dev.pcdock.ui.theme.tempState
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

typealias Send = (String, Map<String, Any>) -> Unit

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
) {
    val layout = Dock.config.layout
    Column(Modifier.fillMaxSize().padding(S.pad)) {
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(S.gap)) {
            Hero(pc, s, stale, history, Modifier.weight(0.46f).fillMaxHeight(), open)
            ReadoutGrid(s, stale, layout.readouts, Modifier.weight(0.54f).fillMaxHeight(), send, open)
        }
        if (layout.homeRow == "apps" && apps.isNotEmpty()) {
            Spacer(Modifier.height(S.gap))
            AppRow(apps, icons, send, open)
        } else if (layout.quickActions.isNotEmpty()) {
            Spacer(Modifier.height(S.gap))
            QuickActions(layout.quickActions, s, send)
        }
    }
}

/** The first launcher keys along the bottom, then "All apps" (concept 3's shelf, in key form). */
@Composable
private fun AppRow(apps: List<LauncherItem>, icons: Map<String, ImageBitmap>, send: Send, open: (String) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val keyW = 88.dp
        val fit = ((maxWidth + S.gap) / (keyW + S.gap)).toInt().coerceAtLeast(2)
        val showAll = apps.size > fit - 1 || "apps" in Dock.config.layout.pages
        val n = if (showAll) fit - 1 else fit
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(S.gap)) {
            apps.take(n).forEachIndexed { i, item ->
                AppKey(item, item.icon?.let { icons[it] }, { send("launch", mapOf("index" to i)) },
                    Modifier.weight(1f).height(S.tileHeight + 20.dp), iconSize = 30.dp)
            }
            repeat((n - apps.size).coerceAtLeast(0)) { Spacer(Modifier.weight(1f)) }
            if (showAll && "apps" in Dock.config.layout.pages) {
                AppKey(LauncherItem("All apps", "key", null, null), null, { open("apps") },
                    Modifier.weight(1f).height(S.tileHeight + 20.dp), iconSize = 30.dp)
            }
        }
    }
}

// ---------------------------------------------------------------- hero

@Composable
private fun Hero(pc: Welcome, s: Stats?, stale: Boolean, history: Map<String, List<Float>>, modifier: Modifier, open: (String) -> Unit) {
    val layout = Dock.config.layout
    val hero = layout.hero.let { if (it == "cpu_temp" && s != null && s.cpuTemp == null) "cpu_load" else it }
    val hi = if (stale) C.textLow else C.textHi
    Card(modifier, onClick = if ("processes" in layout.pages && hero != "clock") ({ open("processes") }) else null, padding = 20.dp) {
        when (hero) {
            "clock" -> ClockHero(hi)
            else -> {
                val h = heroValues(hero, pc, s)
                Text(h.title, style = T.section, color = C.textHi)
                Text(h.subtitle, style = T.label, color = C.textMid, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(8.dp))
                if (layout.heroStyle == "gauge") {
                    Row(Modifier.fillMaxWidth().weight(if (layout.heroGraph) 2.2f else 1f), verticalAlignment = Alignment.CenterVertically) {
                        Gauge((history[h.historyKey]?.lastOrNull() ?: 0f) / 100f, if (stale) C.textLow else h.graphColor,
                            Modifier.fillMaxHeight().aspectRatio(1f)) { big ->
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(h.value, style = if (big) T.numL else T.num, color = if (stale) C.textLow else h.color)
                                Text(h.unit.trim(), style = T.label, color = C.textMid, modifier = Modifier.padding(bottom = if (big) 6.dp else 3.dp, start = 2.dp))
                            }
                            if (h.word.isNotEmpty() && big) Text(h.word, style = T.label, color = if (stale) C.textLow else h.wordColor)
                        }
                        Spacer(Modifier.width(20.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { h.metrics.forEach { (label, value) -> Metric(label, value, stale) } }
                    }
                    if (layout.heroGraph) Sparkline(history[h.historyKey] ?: emptyList(), Modifier.fillMaxWidth().weight(1f).padding(top = 8.dp),
                        color = h.graphColor, fixedRange = h.range)
                    if (h.hint != null) Text(h.hint, style = T.label, color = C.textMid, modifier = Modifier.padding(top = 8.dp))
                    return@Card
                }
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(h.value, style = T.numXL, color = if (stale) C.textLow else h.color)
                    Text(h.unit, style = T.num, color = C.textMid, modifier = Modifier.padding(bottom = 10.dp, start = 4.dp))
                    if (h.word.isNotEmpty()) {
                        Spacer(Modifier.width(16.dp))
                        Text(h.word, style = T.title, color = if (stale) C.textLow else h.wordColor, modifier = Modifier.padding(bottom = 10.dp))
                    }
                }
                if (layout.heroGraph) {
                    Sparkline(history[h.historyKey] ?: emptyList(), Modifier.fillMaxWidth().weight(1f).padding(vertical = 8.dp),
                        color = h.graphColor, fixedRange = h.range)
                } else {
                    Spacer(Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    h.metrics.forEach { (label, value) -> Metric(label, value, stale) }
                }
                if (h.hint != null) Text(h.hint, style = T.label, color = C.textMid, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}

/** A 240° dial (concept 4, "Instrument cluster"), with the value in the middle. */
@Composable
private fun Gauge(fraction: Float, color: Color, modifier: Modifier, center: @Composable ColumnScope.(big: Boolean) -> Unit) {
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(400), label = "gauge")
    val track = C.line
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val big = maxWidth >= 150.dp
        Canvas(Modifier.fillMaxSize().padding(4.dp)) {
            val w = 10.dp.toPx()
            val inset = w / 2
            val arc = Size(size.minDimension - w, size.minDimension - w)
            val tl = Offset(inset, inset)
            drawArc(track, 150f, 240f, false, tl, arc, style = Stroke(w, cap = StrokeCap.Round))
            if (f > 0.005f) drawArc(color, 150f, 240f * f, false, tl, arc, style = Stroke(w, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) { center(big) }
    }
}

private class HeroValues(
    val title: String, val subtitle: String, val value: String, val unit: String,
    val word: String, val color: Color, val wordColor: Color, val graphColor: Color,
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
            val t = s?.cpuTemp ?: 0.0
            val (c, w) = tempState(s?.cpuTemp)
            val (v, u) = temp(t)
            HeroValues("CPU temperature", cpuName, v, u, w, c, c, if (c == C.textHi) C.accent else c, "cpu_temp", null,
                listOf("Load" to pct(s?.cpuLoad), "Clock" to "${ghz(s?.cpuClock)} GHz", "Up" to uptime(s?.uptime ?: 0)))
        }
        "gpu_temp" -> {
            val (c, w) = tempState(gpu?.temp)
            val (v, u) = gpu?.temp?.let { temp(it) } ?: ("—" to "")
            HeroValues("GPU temperature", gpu?.name ?: pc.gpu ?: "Graphics", v, u, w, c, c, if (c == C.textHi) C.accent else c,
                "gpu_temp", null,
                listOf("Load" to pct(gpu?.load), "Memory" to (gpu?.memUsed?.let { "${gb(it)} / ${gb(gpu.memTotal ?: 0.0)} GB" } ?: "—")))
        }
        "gpu_load" -> HeroValues("GPU load", gpu?.name ?: pc.gpu ?: "Graphics", "${(gpu?.load ?: 0.0).roundToInt()}", "%", "",
            C.textHi, C.textHi, C.accent, "gpu_load", 0f..100f,
            listOf("Temperature" to (gpu?.temp?.let { temp(it).let { (v, u) -> "$v$u" } } ?: "—")))
        "memory" -> {
            val used = s?.memUsed ?: 0.0
            val total = s?.memTotal ?: 1.0
            HeroValues("Memory", "${gb(total)} GB installed", gb(used), "GB", "", C.textHi, C.textHi, C.accent, "memory", 0f..100f,
                listOf("In use" to "${(100 * used / total).roundToInt()}%", "Free" to "${gb(total - used)} GB"))
        }
        else -> { // cpu_load (also the fallback when there's no temperature source)
            val noTemp = s != null && s.cpuTemp == null
            HeroValues("CPU load", cpuName, "${(s?.cpuLoad ?: 0.0).roundToInt()}", "%", "", C.textHi, C.textHi, C.accent,
                "cpu_load", 0f..100f,
                listOfNotNull(s?.cpuTemp?.let { "Temperature" to temp(it).let { (v, u) -> "$v$u" } }, "Up" to uptime(s?.uptime ?: 0)),
                hint = if (noTemp && Dock.config.layout.hero == "cpu_temp") "For CPU temperature, run LibreHardwareMonitor on the PC." else null)
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.ClockHero(color: Color) {
    val context = LocalContext.current
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { now = LocalDateTime.now(); delay(1000) } }
    Spacer(Modifier.weight(1f))
    Text(DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm").format(now), style = T.numXL.copy(
        fontSize = T.numXL.fontSize * 1.5f, lineHeight = T.numXL.lineHeight * 1.5f), color = color)
    Text(DateTimeFormatter.ofPattern("EEEE d MMMM").format(now), style = T.title, color = C.textMid)
    Spacer(Modifier.weight(1f))
}

@Composable
private fun Metric(label: String, value: String, stale: Boolean) {
    Column {
        Text(label, style = T.label, color = C.textMid)
        Text(value, style = T.text.copy(fontFeatureSettings = "tnum"), color = if (stale) C.textLow else C.textHi, maxLines = 1)
    }
}

// ---------------------------------------------------------------- readouts

@Composable
private fun ReadoutGrid(s: Stats?, stale: Boolean, ids: List<String>, modifier: Modifier, send: Send, open: (String) -> Unit) {
    if (s == null) {
        Card(modifier) { Text("Waiting for the first reading…", style = T.text, color = C.textMid) }
        return
    }
    val items = ids.mapNotNull { readout(it, s, stale, send, open) }
    if (items.isEmpty()) return
    val cols = if (items.size <= 3) 1 else 2
    val rows = items.chunked(cols)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(S.gap)) {
        rows.forEach { row ->
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(S.gap)) {
                row.forEach { r -> ReadoutCard(r, Modifier.weight(1f).fillMaxHeight()) }
                if (row.size < cols) Spacer(Modifier.weight(1f))
            }
        }
    }
}

private class Readout(
    val label: String, val value: String, val unit: String, val detail: String,
    val fraction: Float?, val color: Color, val barColor: Color, val onClick: (() -> Unit)?,
)

@Composable
private fun readout(id: String, s: Stats, stale: Boolean, send: Send, open: (String) -> Unit): Readout? {
    val hi = if (stale) C.textLow else C.textHi
    val procs = if ("processes" in Dock.config.layout.pages) ({ open("processes") }) else null
    return when (id) {
        "cpu" -> {
            val (c, w) = tempState(s.cpuTemp)
            Readout("CPU", "${s.cpuLoad.roundToInt()}", "%", listOfNotNull(s.cpuTemp?.let { temp(it).let { (v, u) -> "$v$u" } },
                w.takeIf { it == "Warm" || it == "Hot" }).joinToString(" · ").ifEmpty { "${ghz(s.cpuClock)} GHz" },
                (s.cpuLoad / 100).toFloat(), hi, if (w == "Warm" || w == "Hot") c else C.accent, procs)
        }
        "gpu" -> {
            val g = s.gpu ?: return null
            val (c, w) = tempState(g.temp)
            val (v, u) = g.temp?.let { temp(it) } ?: ("—" to "")
            Readout("GPU", v, u, listOfNotNull(w.takeIf { it == "Warm" || it == "Hot" }, g.load?.let { "${it.roundToInt()}% load" })
                .joinToString(" · "), ((g.load ?: 0.0) / 100).toFloat(), if (stale) hi else c,
                if (c == C.textHi) C.accent else c, procs)
        }
        "memory" -> Readout("Memory", gb(s.memUsed), "GB", "of ${gb(s.memTotal)} GB", (s.memUsed / s.memTotal).toFloat(), hi, C.accent, procs)
        "disk" -> Readout("Disk ${s.diskName}", gb(s.diskUsed), "GB", "of ${gb(s.diskTotal)} GB", (s.diskUsed / s.diskTotal).toFloat(), hi,
            if (s.diskUsed / s.diskTotal > 0.9) C.warm else C.accent, null)
        "network" -> {
            val (dn, du) = rate(s.netDown)
            val (up, uu) = rate(s.netUp)
            Readout("Network", "↓ $dn", du, "↑ $up $uu", null, hi, C.accent, null)
        }
        "battery" -> {
            val b = s.battery ?: return null
            val low = s.plugged != true && b <= 20
            Readout("Battery", "$b", "%", if (s.plugged == true) "Plugged in" else "On battery", b / 100f, hi, if (low) C.warm else C.accent, null)
        }
        "volume" -> {
            val v = s.volume ?: return null
            Readout("Volume", if (s.muted == true) "Muted" else "$v", if (s.muted == true) "" else "%", "Tap to ${if (s.muted == true) "unmute" else "mute"}",
                v / 100f, hi, if (s.muted == true) C.textLow else C.accent) { send("toggle_mute", emptyMap()) }
        }
        "uptime" -> Readout("Up time", uptime(s.uptime), "", "Since last restart", null, hi, C.accent, null)
        else -> null
    }
}

@Composable
private fun ReadoutCard(r: Readout, modifier: Modifier) {
    Card(modifier, onClick = r.onClick, padding = if (S.compact) 12.dp else 16.dp) {
        Text(r.label, style = T.label, color = C.textMid, maxLines = 1)
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(r.value, style = T.num, color = r.color, maxLines = 1)
            if (r.unit.isNotEmpty()) Text(" ${r.unit}", style = T.label, color = C.textMid, modifier = Modifier.padding(bottom = 3.dp))
            Spacer(Modifier.width(8.dp))
            Text(r.detail, style = T.label, color = C.textMid, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(bottom = 3.dp))
        }
        if (r.fraction != null) {
            Spacer(Modifier.height(8.dp))
            Meter(r.fraction, color = r.barColor)
        }
    }
}

// ---------------------------------------------------------------- quick actions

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
    else -> null
}

@Composable
private fun QuickActions(ids: List<String>, s: Stats?, send: Send) {
    val actions = ids.mapNotNull { quickAction(it, s) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(S.gap)) {
        actions.forEach { a ->
            ActionTile(a.icon, a.label, { send(a.action, emptyMap()) }, Modifier.weight(1f), toggled = a.toggled, stacked = actions.size > 4)
        }
    }
}
