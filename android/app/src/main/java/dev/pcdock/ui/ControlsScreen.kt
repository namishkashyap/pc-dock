package dev.pcdock.ui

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
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.DesktopAccessDisabled
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.pcdock.data.Stats
import dev.pcdock.data.Welcome
import dev.pcdock.ui.theme.C
import dev.pcdock.ui.theme.T

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ControlsScreen(pc: Welcome, s: Stats?, send: (String, Map<String, Any>) -> Unit) {
    Row(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        // ---- left: sound and display ----
        Column(Modifier.weight(1f).fillMaxSize().verticalScroll(rememberScrollState())) {
            SectionTitle("Sound")
            LiveSlider("Volume", s?.volume, enabled = s?.volume != null) { send("volume", mapOf("level" to it)) }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val muted = s?.muted == true
                ActionTile(if (muted) Icons.Outlined.VolumeOff else Icons.Outlined.VolumeUp, if (muted) "Unmute" else "Mute",
                    { send("toggle_mute", emptyMap()) }, Modifier.weight(1f), selected = muted, stacked = true)
                ActionTile(Icons.Outlined.SkipPrevious, "Previous", { send("prev", emptyMap()) }, Modifier.weight(1f), stacked = true)
                ActionTile(Icons.Outlined.PlayArrow, "Play", { send("play_pause", emptyMap()) }, Modifier.weight(1f), stacked = true)
                ActionTile(Icons.Outlined.SkipNext, "Next", { send("next", emptyMap()) }, Modifier.weight(1f), stacked = true)
            }
            Spacer(Modifier.height(24.dp))
            SectionTitle("Display")
            if (s?.brightness != null) {
                LiveSlider("Brightness", s.brightness, enabled = true) { send("brightness", mapOf("level" to it)) }
                Spacer(Modifier.height(8.dp))
            }
            ActionTile(Icons.Outlined.DesktopAccessDisabled, "Turn screen off", { send("screen_off", emptyMap()) }, Modifier.fillMaxWidth())
        }

        // ---- right: power and apps ----
        Column(Modifier.weight(1f).fillMaxSize().verticalScroll(rememberScrollState())) {
            SectionTitle("Power")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionTile(Icons.Outlined.Lock, "Lock", { send("lock", emptyMap()) }, Modifier.weight(1f))
                ActionTile(Icons.Outlined.Bedtime, "Sleep", { send("sleep", emptyMap()) }, Modifier.weight(1f))
            }
            Spacer(Modifier.height(16.dp))
            // Destructive actions sit apart from the safe ones and need a hold.
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HoldButton(Icons.Outlined.RestartAlt, "Restart", { send("restart", emptyMap()) }, Modifier.weight(1f))
                HoldButton(Icons.Outlined.PowerSettingsNew, "Shut down", { send("shutdown", emptyMap()) }, Modifier.weight(1f))
            }
            Spacer(Modifier.height(24.dp))
            SectionTitle("Open on PC")
            if (pc.apps.isEmpty()) {
                Text("Add apps to config.json on the PC to see them here.", style = T.text, color = C.textMid)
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

/**
 * Slider that follows the PC's value, except while the finger is on it.
 * Sends at most every 150 ms while dragging, and once more on release.
 */
@Composable
private fun LiveSlider(label: String, remote: Int?, enabled: Boolean, onSend: (Int) -> Unit) {
    var dragging by remember { mutableStateOf(false) }
    var local by remember { mutableFloatStateOf((remote ?: 0).toFloat()) }
    var lastSent by remember { mutableLongStateOf(0L) }
    var settleUntil by remember { mutableLongStateOf(0L) }
    LaunchedEffect(remote) {
        if (!dragging && remote != null && System.currentTimeMillis() > settleUntil) local = remote.toFloat()
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = T.text, color = C.textMid, modifier = Modifier.width(88.dp))
        DockSlider(
            value = local,
            onChange = {
                dragging = true
                local = it
                val now = System.currentTimeMillis()
                if (now - lastSent > 150) {
                    lastSent = now
                    onSend(it.toInt())
                }
            },
            onDone = {
                dragging = false
                settleUntil = System.currentTimeMillis() + 1500 // let the PC catch up before following it again
                onSend(local.toInt())
            },
            enabled = enabled,
            modifier = Modifier.weight(1f),
        )
        Text("${local.toInt()}%", style = T.num, color = if (enabled) C.textHi else C.textLow,
            textAlign = TextAlign.End, modifier = Modifier.width(64.dp))
    }
}
