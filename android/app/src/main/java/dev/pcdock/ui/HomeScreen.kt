package dev.pcdock.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.outlined.DesktopAccessDisabled
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.pcdock.data.Stats
import dev.pcdock.data.Welcome
import dev.pcdock.data.ghz
import dev.pcdock.data.gb
import dev.pcdock.data.rate
import dev.pcdock.data.uptime
import dev.pcdock.ui.theme.C
import dev.pcdock.ui.theme.T
import dev.pcdock.ui.theme.tempState
import kotlin.math.roundToInt

@Composable
fun HomeScreen(
    pc: Welcome,
    s: Stats?,
    stale: Boolean,
    tempHistory: List<Float>,
    loadHistory: List<Float>,
    send: (String, Map<String, Any>) -> Unit,
) {
    val hi = if (stale) C.textLow else C.textHi
    Column(Modifier.fillMaxSize().padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 16.dp)) {
        Row(Modifier.weight(1f).fillMaxWidth()) {
            CpuHero(pc, s, stale, tempHistory, loadHistory, Modifier.weight(0.44f).fillMaxHeight())
            Box(Modifier.padding(horizontal = 24.dp).width(1.dp).fillMaxHeight().background(C.line))
            Readouts(s, hi, Modifier.weight(0.56f).fillMaxHeight())
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionTile(Icons.Outlined.Lock, "Lock", { send("lock", emptyMap()) }, Modifier.weight(1f))
            val muted = s?.muted == true
            ActionTile(
                if (muted) Icons.Outlined.VolumeOff else Icons.Outlined.VolumeUp,
                if (muted) "Unmute" else "Mute",
                { send("toggle_mute", emptyMap()) }, Modifier.weight(1f), selected = muted,
            )
            ActionTile(Icons.Outlined.PlayArrow, "Play / pause", { send("play_pause", emptyMap()) }, Modifier.weight(1f))
            ActionTile(Icons.Outlined.DesktopAccessDisabled, "Screen off", { send("screen_off", emptyMap()) }, Modifier.weight(1f))
        }
    }
}

@Composable
private fun CpuHero(pc: Welcome, s: Stats?, stale: Boolean, temps: List<Float>, loads: List<Float>, modifier: Modifier) {
    val temp = s?.cpuTemp
    val (stateColor, stateWord) = tempState(temp)
    val numColor = if (stale) C.textLow else stateColor
    Column(modifier) {
        Text("CPU", style = T.section, color = C.textMid)
        Text(pc.cpu.replace("(R)", "").replace("(TM)", ""), style = T.label, color = C.textLow, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(8.dp))
        if (temp != null) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("${temp.roundToInt()}", style = T.numXL, color = numColor)
                Text("°C", style = T.num, color = C.textLow, modifier = Modifier.padding(bottom = 8.dp, start = 4.dp))
                Spacer(Modifier.width(16.dp))
                Text(stateWord, style = T.title, color = numColor, modifier = Modifier.padding(bottom = 8.dp))
            }
        } else {
            // No temperature source on the PC: show load as the hero instead, and say how to get temperatures.
            Row(verticalAlignment = Alignment.Bottom) {
                Text("${(s?.cpuLoad ?: 0.0).roundToInt()}", style = T.numXL, color = if (stale) C.textLow else C.textHi)
                Text("%", style = T.num, color = C.textLow, modifier = Modifier.padding(bottom = 8.dp, start = 4.dp))
                Spacer(Modifier.width(16.dp))
                Text("Load", style = T.title, color = C.textMid, modifier = Modifier.padding(bottom = 8.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
        if (temp != null) {
            Sparkline(temps, Modifier.fillMaxWidth().weight(1f), dotColor = numColor)
        } else {
            Sparkline(loads, Modifier.fillMaxWidth().weight(1f), fixedRange = 0f..100f)
        }
        Text(if (temp != null) "Temperature, last 90 s" else "Load, last 90 s", style = T.label, color = C.textLow,
            modifier = Modifier.padding(top = 4.dp))
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.Bottom) {
            if (temp != null) {
                Metric("Load", "${(s?.cpuLoad ?: 0.0).roundToInt()}", "%", stale)
                Metric("Clock", ghz(s?.cpuClock), "GHz", stale)
            }
            Metric("Up", uptime(s?.uptime ?: 0), "", stale)
            if (temp == null) {
                Text("For CPU temperature, run LibreHardwareMonitor on the PC.", style = T.label, color = C.textMid,
                    modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Metric(label: String, value: String, unit: String, stale: Boolean) {
    Column {
        Text(label, style = T.label, color = C.textLow)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, style = T.num, color = if (stale) C.textLow else C.textHi)
            if (unit.isNotEmpty()) Text(" $unit", style = T.label, color = C.textLow, modifier = Modifier.padding(bottom = 3.dp))
        }
    }
}

@Composable
private fun Readouts(s: Stats?, hi: Color, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.SpaceBetween) {
        val gpu = s?.gpu
        if (gpu != null) {
            val (c, word) = tempState(gpu.temp)
            Readout(
                "GPU",
                value = gpu.temp?.let { "${it.roundToInt()}°" } ?: "—",
                valueColor = if (hi == C.textLow) hi else c,
                detail = listOfNotNull(word.takeIf { it.isNotEmpty() && it != "Normal" }, gpu.load?.let { "${it.roundToInt()}% load" })
                    .joinToString(" · "),
                fraction = ((gpu.load ?: 0.0) / 100).toFloat(),
                barColor = if (c == C.textHi) C.textMid else c,
            )
        }
        if (s != null) {
            Readout("Memory", "${gb(s.memUsed)}", "of ${gb(s.memTotal)} GB", (s.memUsed / s.memTotal).toFloat(), hi)
            Readout("Disk ${s.diskName}", "${gb(s.diskUsed)}", "of ${gb(s.diskTotal)} GB", (s.diskUsed / s.diskTotal).toFloat(), hi)
            val (dn, du) = rate(s.netDown)
            val (up, uu) = rate(s.netUp)
            Readout("Network", "↓ $dn", "$du   ↑ $up $uu", null, hi)
            if (s.battery != null) {
                Readout(
                    "Battery", "${s.battery}%",
                    if (s.plugged == true) "Plugged in" else "On battery",
                    s.battery / 100f, hi,
                    barColor = if (s.plugged != true && s.battery <= 20) C.warm else C.textMid,
                )
            }
        } else {
            Text("Waiting for the first reading…", style = T.text, color = C.textMid)
        }
    }
}

@Composable
private fun Readout(
    label: String,
    value: String,
    detail: String,
    fraction: Float?,
    valueColor: Color,
    barColor: Color = C.textMid,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(label, style = T.text, color = C.textMid, modifier = Modifier.width(96.dp), maxLines = 1)
            Text(value, style = T.num, color = valueColor)
            Spacer(Modifier.width(8.dp))
            Text(detail, style = T.text, color = C.textLow, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(bottom = 1.dp))
        }
        if (fraction != null) {
            Spacer(Modifier.height(6.dp))
            Meter(fraction, color = barColor)
        }
    }
}
