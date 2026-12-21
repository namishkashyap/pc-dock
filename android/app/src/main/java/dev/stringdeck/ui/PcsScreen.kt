package dev.stringdeck.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.stringdeck.data.Found
import dev.stringdeck.data.SavedPc
import dev.stringdeck.data.Stats
import dev.stringdeck.data.Welcome
import dev.stringdeck.data.uptime
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.Dock
import dev.stringdeck.ui.theme.S
import dev.stringdeck.ui.theme.T
import kotlinx.coroutines.delay

/**
 * The PCs page (after OPPO/OnePlus PC Connect, concept 5): the PC you're on with its details,
 * every PC this phone knows or can see on the network, switching between them, and waking one that sleeps.
 */
@Composable
fun PcsScreen(
    pc: Welcome,
    s: Stats?,
    host: String,
    live: Boolean,
    latency: Int?,
    saved: List<SavedPc>,
    found: List<Found>,
    searching: Boolean,
    search: () -> Unit,
    ping: () -> Unit,
    switchTo: (SavedPc) -> Unit,
    wake: (SavedPc) -> Unit,
    pairNew: () -> Unit,
    askToPair: (Found) -> Unit,
    forget: (String) -> Unit,
) {
    LaunchedEffect(Unit) { search() }
    LaunchedEffect(live) { while (live) { ping(); delay(5000) } }
    val usb = host == "127.0.0.1" || host == "localhost"

    Row(Modifier.fillMaxSize().padding(S.pad), horizontalArrangement = Arrangement.spacedBy(S.gap)) {
        Card(Modifier.weight(0.5f).fillMaxHeight(), padding = 20.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(C.bg).border(1.dp, C.line, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Computer, null, tint = C.accent, modifier = Modifier.size(26.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(pc.name, style = T.title, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(if (live) C.accent else C.warm))
                        Spacer(Modifier.width(6.dp))
                        val how = if (usb) "over the USB cable" else "over Wi-Fi"
                        Text(if (live) "Connected $how" + (latency?.let { " · $it ms" } ?: "") else "Reconnecting…",
                            style = T.label, color = if (live) C.textMid else C.warm)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            // Scrolls when More's section chips leave less height than the details need.
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            pc.model?.let { Info("Model", it) }
            Info("Windows", pc.os)
            Info("Processor", pc.cpu.replace("(R)", "").replace("(TM)", "").replace(" CPU", "") + " · ${pc.cores} threads")
            pc.gpu?.let { Info("Graphics", it) }
            pc.ram?.let { Info("Memory", "${it.toInt()} GB") }
            s?.battery?.let { Info("Battery", "$it %" + if (s.plugged == true) ", plugged in" else "") }
            s?.uptime?.let { Info("Up for", uptime(it)) }
            Info("Address", if (usb) "USB cable" else host)
            Info("Agent", "Version ${pc.version}")
            }
        }
        Card(Modifier.weight(0.5f).fillMaxHeight(), padding = 20.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Your PCs", style = T.section, color = C.textHi)
                    Text(if (searching) "Looking on this network…" else "Paired PCs and any String Deck found on this network.",
                        style = T.label, color = C.textMid)
                }
                IconButton(Icons.Outlined.Refresh, "Search again", search)
            }
            Spacer(Modifier.height(8.dp))
            val rows = buildList {
                saved.forEach { p -> add(PcRow(p.name, p.host, p, found.firstOrNull { it.host == p.host }, p.host == host)) }
                found.filter { f -> saved.none { it.host == f.host } }.forEach { f -> add(PcRow(f.name, f.host, null, f, false)) }
            }
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(rows, key = { it.host }) { r -> PcListRow(r, live, switchTo, wake, { r.found?.takeIf { it.canAsk }?.let(askToPair) ?: pairNew() }, forget) }
            }
            Spacer(Modifier.height(8.dp))
            Text("To wake a PC that sleeps, turn on Wake-on-LAN in its network adapter settings (and in the BIOS for a desktop).",
                style = T.label, color = C.textLow)
        }
    }
}

private data class PcRow(val name: String, val host: String, val saved: SavedPc?, val found: Found?, val current: Boolean) {
    val onNetwork get() = found != null
}

@Composable
private fun PcListRow(r: PcRow, live: Boolean, switchTo: (SavedPc) -> Unit, wake: (SavedPc) -> Unit, pairNew: () -> Unit, forget: (String) -> Unit) {
    val shape = RoundedCornerShape(minOf(Dock.config.look.radius, 8).dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(shape).background(if (r.current) C.selected else C.bg)
            .border(1.dp, if (r.current) C.accent else C.line, shape).padding(start = 12.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Computer, null, tint = C.textMid, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(r.name, style = T.body, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val (state, color) = when {
                r.current && live -> "Connected" to C.accent
                r.current -> "Reconnecting" to C.warm
                r.onNetwork -> (if (r.saved != null) "On this network" else "Found, not paired") to C.textMid
                else -> "Not found, may be asleep" to C.textLow
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(color))
                Spacer(Modifier.width(6.dp))
                Text(state, style = T.label, color = C.textMid)
            }
        }
        when {
            r.current -> Unit
            r.saved == null -> SmallButton(Icons.Outlined.SwapHoriz, "Pair", pairNew)
            r.onNetwork -> SmallButton(Icons.Outlined.SwapHoriz, "Switch") { switchTo(r.saved) }
            else -> SmallButton(Icons.Outlined.PowerSettingsNew, "Wake") { wake(r.saved) }
        }
        if (r.saved != null && !r.current) IconButton(Icons.Outlined.LinkOff, "Forget ${r.name}") { forget(r.host) }
    }
}

@Composable
private fun SmallButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    ActionTile(icon, label, onClick, Modifier.padding(start = 6.dp))
}

@Composable
private fun Info(label: String, value: String) {
    Row(Modifier.padding(bottom = 10.dp)) {
        Text(label, style = T.text, color = C.textMid, modifier = Modifier.width(96.dp))
        Text(value, style = T.text, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
