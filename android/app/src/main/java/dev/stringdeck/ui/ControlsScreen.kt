package dev.stringdeck.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.DesktopAccessDisabled
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.stringdeck.data.Stats
import dev.stringdeck.data.Welcome
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.S
import dev.stringdeck.ui.theme.T

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ControlsScreen(pc: Welcome, s: Stats?, send: Send, media: dev.stringdeck.data.MediaState = dev.stringdeck.data.MediaState(false),
                   mediaArt: androidx.compose.ui.graphics.ImageBitmap? = null, openMeeting: () -> Unit = {}) {
    Row(Modifier.fillMaxSize().padding(S.pad), horizontalArrangement = Arrangement.spacedBy(S.gap)) {
        Column(Modifier.weight(1f).fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(S.gap)) {
            NowPlayingCard(media, mediaArt, send, Modifier.fillMaxWidth())
            Card(Modifier.fillMaxWidth()) {
                SectionTitle("Sound")
                LiveSlider("Volume", s?.volume, enabled = s?.volume != null) { send("volume", mapOf("level" to it)) }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val muted = s?.muted == true
                    ActionTile(if (muted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,
                        if (muted) "Unmute" else "Mute", { send("toggle_mute", emptyMap()) }, Modifier.weight(1f), toggled = muted, stacked = true)
                    if (!media.active) { // media keys for players that don't report to Windows; otherwise Now Playing has them
                        ActionTile(Icons.Outlined.SkipPrevious, "Previous", { send("prev", emptyMap()) }, Modifier.weight(1f), stacked = true)
                        ActionTile(Icons.Outlined.PlayArrow, "Play", { send("play_pause", emptyMap()) }, Modifier.weight(1f), stacked = true)
                        ActionTile(Icons.Outlined.SkipNext, "Next", { send("next", emptyMap()) }, Modifier.weight(1f), stacked = true)
                    }
                }
            }
            Card(Modifier.fillMaxWidth()) {
                SectionTitle("Display")
                if (s?.brightness != null) {
                    LiveSlider("Brightness", s.brightness, enabled = true) { send("brightness", mapOf("level" to it)) }
                    Spacer(Modifier.height(8.dp))
                }
                ActionTile(Icons.Outlined.DesktopAccessDisabled, "Turn screen off", { send("screen_off", emptyMap()) }, Modifier.fillMaxWidth())
            }
        }

        Column(Modifier.weight(1f).fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(S.gap)) {
            MicCard(s, send, openMeeting, Modifier.fillMaxWidth())
            Card(Modifier.fillMaxWidth()) {
                SectionTitle("Power")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionTile(Icons.Outlined.Lock, "Lock", { send("lock", emptyMap()) }, Modifier.weight(1f))
                    ActionTile(Icons.Outlined.Bedtime, "Sleep", { send("sleep", emptyMap()) }, Modifier.weight(1f))
                }
                Spacer(Modifier.height(12.dp))
                // Destructive actions sit apart from the safe ones and need a hold.
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HoldButton(Icons.Outlined.RestartAlt, "Restart", { send("restart", emptyMap()) }, Modifier.weight(1f))
                    HoldButton(Icons.Outlined.PowerSettingsNew, "Shut down", { send("shutdown", emptyMap()) }, Modifier.weight(1f))
                }
            }
            Card(Modifier.fillMaxWidth()) {
                SectionTitle("Open on PC")
                if (pc.apps.isEmpty()) {
                    Text("Add shortcuts in the String Deck app on your PC.", style = T.text, color = C.textMid)
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        pc.apps.forEachIndexed { i, name ->
                            ActionTile(Icons.AutoMirrored.Outlined.OpenInNew, name, { send("launch", mapOf("index" to i)) })
                        }
                    }
                }
            }
        }
    }
}

/**
 * Slider that follows the PC's value, except while the finger is on it.
 * Sends at most every 100 ms while dragging, and once more on release.
 */
@Composable
internal fun LiveSlider(label: String, remote: Int?, enabled: Boolean, lead: (@Composable () -> Unit)? = null, onSend: (Int) -> Unit) {
    var dragging by remember { mutableStateOf(false) }
    var local by remember { mutableFloatStateOf((remote ?: 0).toFloat()) }
    var lastSent by remember { mutableLongStateOf(0L) }
    var settleUntil by remember { mutableLongStateOf(0L) }
    LaunchedEffect(remote) {
        if (!dragging && remote != null && System.currentTimeMillis() > settleUntil) local = remote.toFloat()
    }
    // Then show what it really is: a level the PC didn't take must not stay on the slider.
    val latest by rememberUpdatedState(remote)
    LaunchedEffect(settleUntil) {
        if (settleUntil == 0L) return@LaunchedEffect
        kotlinx.coroutines.delay(SETTLE + 100)
        if (!dragging) latest?.let { local = it.toFloat() }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (lead != null) lead() else Text(label, style = T.text, color = C.textMid, modifier = Modifier.width(88.dp))
        DockSlider(
            value = local,
            onChange = {
                dragging = true
                local = it
                val now = System.currentTimeMillis()
                if (now - lastSent > 100) {
                    lastSent = now
                    onSend(it.toInt())
                }
            },
            onDone = {
                dragging = false
                settleUntil = System.currentTimeMillis() + SETTLE // let the PC catch up before following it again
                onSend(local.toInt())
            },
            enabled = enabled,
            modifier = Modifier.weight(1f),
        )
        Text("${local.toInt()}%", style = T.text.copy(fontFeatureSettings = "tnum"), color = if (enabled) C.textHi else C.textLow,
            textAlign = TextAlign.End, modifier = Modifier.width(52.dp))
    }
}

private const val SETTLE = 1500L
