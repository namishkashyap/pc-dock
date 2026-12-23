package dev.stringdeck.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.BatterySaver
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.stringdeck.Dimmer
import dev.stringdeck.data.MediaState
import dev.stringdeck.data.Stats
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.T
import dev.stringdeck.ui.theme.temp
import dev.stringdeck.ui.theme.tempState
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private val Ink = Color(0xFFB8B8B8)
private val Faint = Color(0xFF7C7C7C)

/**
 * What a phone left alone shows: black (an OLED's black pixels are off), a clock that moves a little every minute so
 * nothing burns in, the few readings that matter, and the mute and pause buttons. Those work as they are; a tap
 * anywhere else brings the deck back.
 */
@Composable
fun PowerSaver(s: Stats?, live: Boolean, media: MediaState, send: Send, wake: () -> Unit) {
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { now = LocalDateTime.now(); delay(60_050L - System.currentTimeMillis() % 60_000) } }
    val step = now.minute
    val dx = listOf(0, 18, 34, 18, 0, -18, -34, -18)[step % 8]
    val dy = listOf(0, 10, 0, -10, -16, -10, 0, 10, 16)[step % 9]
    Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures { wake() } }, contentAlignment = Alignment.Center) {
        Column(Modifier.offset(dx.dp, dy.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(clockText(now), style = T.display(112f, "clean", FontWeight.Light), color = Ink, maxLines = 1)
            Text(DateTimeFormatter.ofPattern("EEEE d MMMM").format(now), style = T.body, color = Faint)
            Spacer(Modifier.height(20.dp))
            if (live && s != null) Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                val (cpuColor, cpuWord) = tempState(s.cpuTemp)
                SaverReading("CPU", s.cpuTemp?.let { temp(it).let { (v, u) -> "$v$u" } } ?: "${s.cpuLoad.roundToInt()}%", cpuWord, cpuColor)
                s.gpu?.temp?.let { t -> val (c, w) = tempState(t); SaverReading("GPU", temp(t).let { (v, u) -> "$v$u" }, w, c) }
                s.battery?.let { SaverReading("PC battery", "$it%", if (it <= 20 && s.plugged != true) "Low" else "", C.warm) }
            } else Text("The PC isn't connected", style = T.text, color = Faint)
            val m = liveMeeting(s)
            if (live) Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (m != null && "mic" in m.can) SaverKey(if (m.mic == false) Icons.Outlined.MicOff else Icons.Outlined.Mic,
                    if (m.mic == false) "Unmute the call" else "Mute the call", m.mic == false) { pressMeeting(send, m, "mic") }
                if (media.active) SaverKey(if (media.playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                    if (media.playing) "Pause" else "Play", false) { send("media_toggle", emptyMap()) }
                if (s?.volume != null) SaverKey(if (s.muted == true) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,
                    if (s.muted == true) "Unmute the PC" else "Mute the PC", s.muted == true) { send("toggle_mute", emptyMap()) }
            }
        }
        Text("Tap to wake", style = T.label, color = Faint, modifier = Modifier.align(Alignment.BottomCenter).offset(dx.dp, 0.dp).padding(bottom = 14.dp))
    }
}

/** One reading; it only takes a colour, and a word, when something needs a look. */
@Composable
private fun SaverReading(label: String, value: String, word: String, color: Color) {
    val alert = word.isNotEmpty() && word != "Normal"
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = T.num, color = if (alert) color else Ink)
        Text(if (alert) "$label · $word" else label, style = T.label, color = if (alert) color else Faint)
    }
}

@Composable
private fun SaverKey(icon: ImageVector, label: String, alert: Boolean, onClick: () -> Unit) {
    val tint = if (alert) C.hot else Ink
    Box(
        Modifier.size(56.dp).clip(CircleShape).border(1.dp, if (alert) C.hot.copy(alpha = 0.7f) else Color(0xFF3A3A3A), CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(24.dp)) }
}

/** More > Power saver: on or off, after how long, waking on pick-up, and a way to see it now. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PowerSaverScreen(d: Dimmer) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Card(Modifier.fillMaxWidth(), padding = 20.dp) {
            Text("Power saver", style = T.title, color = C.textHi)
            Text("When nobody has touched or moved the phone for a while, it goes black and dim, and shows just the time, the PC's temperatures " +
                "and battery, and the mute and pause buttons. It stays off while you use Screen or a full-screen Focus timer.",
                style = T.text, color = C.textMid, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(16.dp))
            Text("Turn on after", style = T.label, color = C.textMid)
            FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(2, 5, 10, 20, 30).forEach { n -> Choice("$n min", d.saverMinutes == n) { d.changeSaver(n) } }
                Choice("Never", d.saverMinutes == 0) { d.changeSaver(0) }
            }
            Spacer(Modifier.height(16.dp))
            Text("Wake up", style = T.label, color = C.textMid)
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("On a tap or when picked up", d.wakeOnMove) { d.changeWakeOnMove(true) }
                Choice("Only on a tap", !d.wakeOnMove) { d.changeWakeOnMove(false) }
            }
            Spacer(Modifier.height(20.dp))
            ActionTile(Icons.Outlined.BatterySaver, "Turn on now", { d.startSaver() }, Modifier.width(200.dp))
        }
    }
}
