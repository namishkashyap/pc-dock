package dev.stringdeck.ui

import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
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
import dev.stringdeck.data.Meeting
import dev.stringdeck.data.Stats
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.T

/**
 * What the phone just pressed in the call, shown the moment you tap: the PC's word comes a moment later.
 * Kept until the PC reports the same, or for 3 s (then the PC's state wins, so a press that didn't work shows).
 */
private object MeetPending {
    val values = mutableStateMapOf<String, Boolean>()
    val until = HashMap<String, Long>()
}

/** The call as the phone should show it: the PC's state, with any press still on its way laid over it. */
@Composable
internal fun liveMeeting(s: Stats?): Meeting? {
    val m = s?.meeting ?: return null
    LaunchedEffect(m.mic, m.cam, m.hand) {
        for ((k, actual) in listOf("mic" to m.mic, "cam" to m.cam, "hand" to m.hand)) {
            if (MeetPending.values[k] == actual) MeetPending.values.remove(k)
        }
    }
    val now = android.os.SystemClock.uptimeMillis()
    fun pick(k: String, actual: Boolean?) =
        MeetPending.values[k]?.takeIf { now < (MeetPending.until[k] ?: 0L) } ?: actual
    return m.copy(mic = pick("mic", m.mic), cam = pick("cam", m.cam), hand = pick("hand", m.hand))
}

/** Presses a call button on the PC, and shows its result at once. */
internal fun pressMeeting(send: Send, m: Meeting?, what: String) {
    val now = when (what) { "mic" -> m?.mic; "cam" -> m?.cam; "hand" -> m?.hand; else -> null }
    if (now != null) {
        MeetPending.until[what] = android.os.SystemClock.uptimeMillis() + 3000
        MeetPending.values[what] = !now
    }
    send("meeting", mapOf("do" to what))
}

/** Shows in the top bar while a call is on in any app or browser tab on the PC. */
fun meetingChipShown(s: Stats?) = s?.meeting != null

@Composable
fun MeetingChip(s: Stats?, onClick: () -> Unit) {
    val m = liveMeeting(s) ?: return
    val muted = m.mic == false
    val shape = RoundedCornerShape(16.dp)
    val tint = if (muted) C.hot else C.textHi
    Row(
        Modifier.heightIn(min = 36.dp).clip(shape).background(if (muted) C.hot.copy(alpha = 0.16f) else C.surfaceHi)
            .border(1.dp, if (muted) C.hot.copy(alpha = 0.6f) else C.line, shape)
            .clickable(role = Role.Button, onClickLabel = "Open the call controls", onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (muted) Icons.Outlined.MicOff else Icons.Outlined.Mic, contentDescription = if (muted) "Muted" else "Mic on",
            tint = tint, modifier = Modifier.size(18.dp))
        if (m.cam == true) {
            Spacer(Modifier.width(6.dp))
            Icon(Icons.Outlined.Videocam, contentDescription = "Camera on", tint = C.textHi, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(8.dp))
        Text(m.app, style = T.text, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 140.dp))
    }
}

private fun apps(list: List<String>) = if (list.isEmpty()) "nothing" else list.joinToString(", ")

/**
 * The call panel: the call's own mic, camera, share, hand and leave (a hold), whatever app or browser tab it is in.
 * Only that call's mic is muted, never the PC's. A tap outside closes it.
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
            val m = liveMeeting(s)
            val press: (String) -> Unit = { pressMeeting(send, m, it) }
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
                        Text(if (m != null) "The buttons here press the call's own buttons on the PC."
                             else "Join a call in any app or browser tab and its buttons show up here.",
                            style = T.label, color = C.textMid, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = "Close", onClick = close),
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Close, contentDescription = "Close", tint = C.textMid, modifier = Modifier.size(20.dp))
                    }
                }
                if (m != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if ("mic" in m.can) {
                            val muted = m.mic == false
                            MeetButton(if (muted) Icons.Outlined.MicOff else Icons.Outlined.Mic,
                                when (m.mic) { true -> "Mic on"; false -> "Muted"; null -> "Mic" },
                                if (muted) "Tap to unmute" else if (m.mic == true) "Tap to mute" else "Mute / unmute",
                                alert = muted, modifier = Modifier.weight(1f)) { press("mic") }
                        }
                        if ("cam" in m.can) {
                            MeetButton(if (m.cam == false) Icons.Outlined.VideocamOff else Icons.Outlined.Videocam,
                                when (m.cam) { true -> "Camera on"; false -> "Camera off"; null -> "Camera" },
                                if (m.cam == true) "Tap to turn off" else if (m.cam == false) "Tap to turn on" else "On / off",
                                on = m.cam == true, modifier = Modifier.weight(1f)) { press("cam") }
                        }
                        if ("deafen" in m.can) {
                            MeetButton(Icons.Outlined.HeadsetOff, "Deafen", "Sound off / on", modifier = Modifier.weight(1f)) { press("deafen") }
                        }
                        if ("share" in m.can) {
                            MeetButton(Icons.Outlined.PresentToAll, "Share", "Pick on the PC", modifier = Modifier.weight(1f)) { press("share") }
                        }
                        if ("hand" in m.can) {
                            MeetButton(Icons.Outlined.PanTool, if (m.hand == true) "Hand up" else "Hand",
                                if (m.hand == true) "Tap to lower" else "Raise / lower", on = m.hand == true,
                                modifier = Modifier.weight(1f)) { press("hand") }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    ActionTile(Icons.Outlined.ScreenShare, "See the PC screen", seeScreen, Modifier.weight(1f))
                    if (m != null && "leave" in m.can) {
                        HoldButton(Icons.Outlined.CallEnd, "Leave the call", { press("leave") }, Modifier.weight(1f))
                    }
                }
                Text("Using the mic: ${apps(s?.micApps.orEmpty())}  ·  Camera: ${apps(s?.camApps.orEmpty())}",
                    style = T.label, color = C.textLow, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
    }, tween(90), label = "meetFill")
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

/**
 * Home's call tile: the call's mic, camera, hand (or deafen) and leave, one tap away. One cell high it keeps to the icons.
 * With no call on it says so, and its buttons come by themselves when you join one.
 */
@Composable
fun MeetingTile(s: Stats?, send: Send, cells: Int, editing: Boolean, openMeeting: () -> Unit) {
    val m = liveMeeting(s)
    val slim = cells <= 1
    Card(Modifier.fillMaxSize(), onClick = if (editing) null else openMeeting, padding = if (slim) 8.dp else 12.dp) {
        if (m == null) {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).clip(CircleShape).background(C.surface), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Groups, contentDescription = null, tint = C.textMid, modifier = Modifier.size(24.dp))
                }
                Column(Modifier.padding(start = 12.dp).weight(1f)) {
                    Text("No call now", style = T.section, color = C.textHi, maxLines = 1)
                    if (!slim) Text("Join one on the PC and its buttons show here.",
                        style = T.label, color = C.textMid, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
            return@Card
        }
        val press: (String) -> Unit = { if (!editing) pressMeeting(send, m, it) }
        val muted = m.mic == false
        val buttons: @Composable (Modifier) -> Unit = { mod ->
            Row(mod, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val each = Modifier.weight(1f).fillMaxHeight()
                if ("mic" in m.can) CallKey(if (muted) Icons.Outlined.MicOff else Icons.Outlined.Mic,
                    if (muted) "Muted" else if (m.mic == true) "Mic on" else "Mic", !slim, each, if (muted) C.hot else null) { press("mic") }
                if ("cam" in m.can) CallKey(if (m.cam == false) Icons.Outlined.VideocamOff else Icons.Outlined.Videocam,
                    when (m.cam) { true -> "Cam on"; false -> "Cam off"; null -> "Camera" }, !slim, each, if (m.cam == true) C.accent else null) { press("cam") }
                if (!slim && "hand" in m.can) CallKey(Icons.Outlined.PanTool, if (m.hand == true) "Hand up" else "Hand", true, each,
                    if (m.hand == true) C.accent else null) { press("hand") }
                else if (!slim && "deafen" in m.can) CallKey(Icons.Outlined.HeadsetOff, "Deafen", true, each, null) { press("deafen") }
                if (!slim && "leave" in m.can) HoldButton(Icons.Outlined.CallEnd, "Leave", { press("leave") }, each, stacked = true)
            }
        }
        if (slim) Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Text(m.app, style = T.section, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 6.dp))
            buttons(Modifier.width(120.dp).fillMaxHeight())
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(C.hot))
                Spacer(Modifier.width(8.dp))
                Text("${m.app} call", style = T.section, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(8.dp))
            buttons(Modifier.fillMaxWidth().weight(1f))
        }
    }
}

/** One call button on Home: tinted and outlined in [tint] when its state matters (muted, camera live, hand up). */
@Composable
internal fun CallKey(icon: ImageVector, label: String, showLabel: Boolean, modifier: Modifier, tint: Color?, onClick: () -> Unit) {
    val view = LocalView.current
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier.clip(shape).background(tint?.copy(alpha = 0.2f) ?: C.surface).border(1.dp, tint ?: C.line, shape)
            .clickable(role = Role.Button, onClickLabel = label) { tap(view); onClick() },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = label, tint = if (tint == C.hot) C.hot else C.textHi, modifier = Modifier.size(24.dp))
        if (showLabel) {
            Spacer(Modifier.height(4.dp))
            Text(label, style = T.label, color = C.textHi, maxLines = 1)
        }
    }
}

/** For the Controls page: the call on the PC (its mic and the way into the call panel), and who uses the mic and camera. */
@Composable
fun MicCard(s: Stats?, send: Send, openMeeting: () -> Unit, modifier: Modifier = Modifier) {
    val m = liveMeeting(s)
    Card(modifier) {
        SectionTitle(if (m != null) "${m.app} call" else "Calls")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (m != null && "mic" in m.can) {
                val muted = m.mic == false
                ActionTile(if (muted) Icons.Outlined.MicOff else Icons.Outlined.Mic, if (muted) "Unmute" else "Mute",
                    { pressMeeting(send, m, "mic") }, Modifier.weight(1f), toggled = muted, stacked = true)
            }
            ActionTile(Icons.Outlined.Groups, if (m != null) "Call controls" else "No call now", openMeeting, Modifier.weight(1f), stacked = true)
        }
        Spacer(Modifier.height(8.dp))
        Text("Using the mic: ${apps(s?.micApps.orEmpty())}", style = T.label, color = C.textMid, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("Using the camera: ${apps(s?.camApps.orEmpty())}", style = T.label, color = C.textMid, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
