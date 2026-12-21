package dev.stringdeck.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CallEnd
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Headset
import androidx.compose.material.icons.outlined.HeadsetOff
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.PanTool
import androidx.compose.material.icons.outlined.PresentToAll
import androidx.compose.material.icons.outlined.ScreenShare
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.VideocamOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.stringdeck.data.Stats
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.T

/** Shows in the top bar while a call is on, an app is using the mic or camera, or the PC's mic is muted. */
fun meetingChipShown(s: Stats?) = s != null && (s.meeting != null || s.micApps.isNotEmpty() || s.camApps.isNotEmpty() || s.micMuted == true)

@Composable
fun MeetingChip(s: Stats?, onClick: () -> Unit) {
    if (!meetingChipShown(s)) return
    s!!
    val muted = s.micMuted == true
    val shape = RoundedCornerShape(16.dp)
    val tint = if (muted) C.hot else C.textHi
    Row(
        Modifier.heightIn(min = 36.dp).clip(shape).background(if (muted) C.hot.copy(alpha = 0.16f) else C.surfaceHi)
            .border(1.dp, if (muted) C.hot.copy(alpha = 0.6f) else C.line, shape)
            .clickable(role = Role.Button, onClickLabel = "Open the meeting controls", onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (muted) Icons.Outlined.MicOff else Icons.Outlined.Mic, contentDescription = if (muted) "Mic muted" else "Mic on",
            tint = tint, modifier = Modifier.size(18.dp))
        if (s.camApps.isNotEmpty()) {
            Spacer(Modifier.width(6.dp))
            Icon(Icons.Outlined.Videocam, contentDescription = "Camera on", tint = C.textHi, modifier = Modifier.size(18.dp))
        }
        val name = s.meeting?.app ?: s.micApps.firstOrNull() ?: s.camApps.firstOrNull()
        if (name != null) {
            Spacer(Modifier.width(8.dp))
            Text(name, style = T.text, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 140.dp))
        }
    }
}

private fun apps(list: List<String>) = if (list.isEmpty()) "nothing" else list.joinToString(", ")

/**
 * The meeting panel: the PC's mic for everything, then the call's own buttons (camera, share, hand, leave) when a meeting
 * app is in a call. Leave needs a hold. A tap outside closes it.
 */
@Composable
fun MeetingPanel(open: Boolean, s: Stats?, send: Send, seeScreen: () -> Unit, close: () -> Unit) {
    if (open) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { close() } })
    Box(Modifier.fillMaxSize().padding(top = 60.dp, end = 16.dp), contentAlignment = Alignment.TopEnd) {
        AnimatedVisibility(
            open,
            enter = fadeIn(tween(160)) + scaleIn(spring(dampingRatio = 0.82f, stiffness = 520f), initialScale = 0.94f, transformOrigin = TransformOrigin(0.9f, 0f)),
            exit = fadeOut(tween(110)) + scaleOut(tween(110), targetScale = 0.96f, transformOrigin = TransformOrigin(0.9f, 0f)),
        ) {
            val shape = RoundedCornerShape(20.dp)
            val m = s?.meeting
            val camOn = m != null && s.camApps.isNotEmpty()
            Column(
                Modifier.width(560.dp).clip(shape).background(C.surface).border(1.dp, C.line, shape)
                    .clickable(remember { MutableInteractionSource() }, indication = null) {}.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(if (m != null) C.hot else C.textLow))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (m != null) "${m.app} call" else "No call on the PC", style = T.section, color = C.textHi, maxLines = 1)
                        Text("Mic: ${apps(s?.micApps.orEmpty())}  ·  Camera: ${apps(s?.camApps.orEmpty())}", style = T.label,
                            color = C.textMid, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = "Close", onClick = close),
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Close, contentDescription = "Close", tint = C.textMid, modifier = Modifier.size(20.dp))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val muted = s?.micMuted == true
                    MeetButton(if (muted) Icons.Outlined.MicOff else Icons.Outlined.Mic, if (muted) "Mic muted" else "Mic on",
                        if (s?.micMuted == null) "No mic" else "All apps", alert = muted, enabled = s?.micMuted != null,
                        modifier = Modifier.weight(1f)) { send("mic_toggle", emptyMap()) }
                    if (m != null && "cam" in m.can) {
                        MeetButton(if (camOn) Icons.Outlined.Videocam else Icons.Outlined.VideocamOff, if (camOn) "Camera on" else "Camera off",
                            "In ${m.app}", alert = false, on = camOn, modifier = Modifier.weight(1f)) { send("meeting", mapOf("do" to "cam")) }
                    }
                    if (m != null && "deafen" in m.can) {
                        MeetButton(Icons.Outlined.HeadsetOff, "Deafen", "In ${m.app}", modifier = Modifier.weight(1f)) { send("meeting", mapOf("do" to "deafen")) }
                    }
                    if (m != null && "share" in m.can) {
                        MeetButton(Icons.Outlined.PresentToAll, "Share", "Pick on the PC", modifier = Modifier.weight(1f)) { send("meeting", mapOf("do" to "share")) }
                    }
                    if (m != null && "hand" in m.can) {
                        MeetButton(Icons.Outlined.PanTool, "Hand", "Raise / lower", modifier = Modifier.weight(1f)) { send("meeting", mapOf("do" to "hand")) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (m != null && "mic" in m.can) {
                        ActionTile(Icons.Outlined.Headset, "Mute in ${m.app}", { send("meeting", mapOf("do" to "mic")) }, Modifier.weight(1f))
                    }
                    ActionTile(Icons.Outlined.ScreenShare, "See the PC screen", seeScreen, Modifier.weight(1f))
                    if (m != null && "leave" in m.can) {
                        HoldButton(Icons.Outlined.CallEnd, "Leave", { send("meeting", mapOf("do" to "leave")) }, Modifier.weight(1f))
                    }
                }
                if (m == null) {
                    Text("Join a call in Zoom, Teams, Google Meet, Discord or Slack and its buttons show up here. The mic switch works anytime.",
                        style = T.label, color = C.textLow)
                }
            }
        }
    }
}

/** A big square button with a state: [alert] (red) for a muted mic, [on] (accent) for a live camera. */
@Composable
private fun MeetButton(icon: ImageVector, label: String, hint: String, modifier: Modifier = Modifier, alert: Boolean = false,
                       on: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    val down by press.collectIsPressedAsState()
    val view = LocalView.current
    val scale by animateFloatAsState(if (down) 0.96f else 1f, spring(dampingRatio = 0.7f, stiffness = 700f), label = "meet")
    val shape = RoundedCornerShape(16.dp)
    val fill by animateColorAsState(when {
        alert -> C.hot.copy(alpha = 0.22f)
        on -> C.accent.copy(alpha = 0.22f)
        else -> C.surfaceHi
    }, tween(150), label = "meetFill")
    val edge: Color = when {
        alert -> C.hot
        on -> C.accent
        else -> C.line
    }
    Column(
        modifier.height(104.dp).graphicsLayer { scaleX = scale; scaleY = scale }.clip(shape).background(fill).border(1.dp, edge, shape)
            .clickable(press, indication = null, enabled = enabled, role = Role.Button) { tap(view); onClick() }
            .semantics { contentDescription = "$label, $hint" }
            .padding(12.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Icon(icon, contentDescription = null, tint = if (!enabled) C.textLow else if (alert) C.hot else C.textHi, modifier = Modifier.size(26.dp))
        Column {
            Text(label, style = T.body, color = if (enabled) C.textHi else C.textLow, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(hint, style = T.label, color = C.textLow, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** For the Controls page: the PC's mic, who is using the mic and camera, and the way into the meeting panel. */
@Composable
fun MicCard(s: Stats?, send: Send, openMeeting: () -> Unit, modifier: Modifier = Modifier) {
    Card(modifier) {
        SectionTitle("Mic and camera")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val muted = s?.micMuted == true
            ActionTile(if (muted) Icons.Outlined.MicOff else Icons.Outlined.Mic, if (muted) "Unmute mic" else "Mute mic",
                { send("mic_toggle", emptyMap()) }, Modifier.weight(1f), toggled = muted, enabled = s?.micMuted != null, stacked = true)
            ActionTile(Icons.Outlined.Groups, s?.meeting?.let { "${it.app} call" } ?: "Meeting", openMeeting, Modifier.weight(1f), stacked = true)
        }
        Spacer(Modifier.height(8.dp))
        Text("Using the mic: ${apps(s?.micApps.orEmpty())}", style = T.label, color = C.textMid, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("Using the camera: ${apps(s?.camApps.orEmpty())}", style = T.label, color = C.textMid, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
