package dev.stringdeck.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Stop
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.stringdeck.data.AssistantUi
import dev.stringdeck.data.AsstPhase
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.T

/** What the assistant suggests, by how often it is useful. */
val AssistantSuggestions = listOf("What's using the CPU?", "Mute for 1 hour", "How hot is the GPU?", "Take a screenshot",
    "Open my downloads", "How's my PC doing?")

/** Everything the overlay can ask the app to do. */
class AssistantActions(
    val listen: () -> Unit,
    val stop: () -> Unit,
    val ask: (String) -> Unit,
    val undo: () -> Unit,
    val close: () -> Unit,
    val setSpeak: (Boolean) -> Unit,
)

/**
 * The assistant, full screen: the string orb on the left (it swings with your voice), what you said under it,
 * the answer with what was done on the right, and suggestions, the mic and the keyboard along the bottom.
 */
@Composable
fun AssistantOverlay(ui: AssistantUi, level: Float, speak: Boolean, act: AssistantActions) {
    var typing by remember { mutableStateOf(false) }
    Box(
        Modifier.fillMaxSize().background(C.bg)
            // Swallow taps so nothing behind the overlay reacts.
            .clickable(remember { MutableInteractionSource() }, indication = null) {},
    ) {
        Column(Modifier.fillMaxSize().padding(rememberSafeEdges().padding).padding(horizontal = 24.dp, vertical = 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Assistant", style = T.section, color = C.textMid)
                Spacer(Modifier.weight(1f))
                RoundIcon(if (speak) Icons.AutoMirrored.Outlined.VolumeUp else Icons.AutoMirrored.Outlined.VolumeOff,
                    if (speak) "Spoken answers on" else "Spoken answers off", size = 44.dp) { act.setSpeak(!speak) }
                Spacer(Modifier.width(8.dp))
                RoundIcon(Icons.Outlined.Close, "Close", size = 44.dp, onClick = act.close)
            }
            Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                // ---- left: the orb, the status and what was heard
                BoxWithConstraints(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    val orb = minOf(maxHeight - 96.dp, maxWidth * 0.6f, 240.dp).coerceAtLeast(96.dp)
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        StringOrb(
                            Modifier.size(orb).clip(CircleShape)
                                .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
                                    if (ui.phase == AsstPhase.Listening) act.stop() else act.listen()
                                },
                            energy = if (ui.phase == AsstPhase.Listening) level else if (ui.speaking) 0.35f else 0f,
                            busy = ui.phase == AsstPhase.Listening || ui.phase == AsstPhase.Thinking || ui.speaking,
                            strands = 6,
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(status(ui), style = T.text, color = if (ui.phase == AsstPhase.Error) C.warm else C.textMid,
                            textAlign = TextAlign.Center, maxLines = 2)
                        if (ui.heard.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(ui.heard, style = T.title, color = C.textHi, textAlign = TextAlign.Center, maxLines = 2,
                                overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 520.dp))
                        }
                    }
                }
                Spacer(Modifier.width(24.dp))
                // ---- right: the answer, or what to try
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    Crossfade(ui.say.isNotBlank(), animationSpec = tween(200), label = "answer") { answered ->
                        if (answered) AnswerCard(ui, act.undo) else TryCard(act.ask)
                    }
                }
            }
            // ---- bottom: suggestions or the text field, the keyboard and the mic
            Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
                if (typing) TypeField(Modifier.weight(1f)) { act.ask(it); typing = false }
                else Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AssistantSuggestions.take(3).forEach { s -> SuggestionChip(s) { act.ask(s) } }
                }
                Spacer(Modifier.width(16.dp))
                RoundIcon(Icons.Outlined.Keyboard, if (typing) "Hide keyboard" else "Type instead", size = 56.dp,
                    selected = typing) { if (ui.phase == AsstPhase.Listening) act.stop(); typing = !typing }
                Spacer(Modifier.width(12.dp))
                val listening = ui.phase == AsstPhase.Listening
                RoundIcon(if (listening) Icons.Outlined.Stop else Icons.Outlined.Mic, if (listening) "Stop listening" else "Speak",
                    size = 64.dp, primary = true) { if (listening) act.stop() else { typing = false; act.listen() } }
            }
        }
    }
}

private fun status(ui: AssistantUi) = when (ui.phase) {
    AsstPhase.Idle -> "Tap the mic and speak, or type"
    AsstPhase.Listening -> "Listening…"
    AsstPhase.Thinking -> "Working on it…"
    AsstPhase.Answered -> if (ui.speaking) "Speaking" else "Done"
    AsstPhase.Error -> ui.error ?: "That didn't work"
}

@Composable
private fun AnswerCard(ui: AssistantUi, undo: () -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(C.surface.copy(alpha = 0.85f)).border(1.dp, C.line, shape).padding(24.dp),
    ) {
        Text(ui.say, style = T.title, color = C.textHi, maxLines = 5, overflow = TextOverflow.Ellipsis)
        // Receipts only when something was done (a plain answer needs none), and only when it adds to the answer.
        val receipts = ui.steps.takeIf { it.size > 1 || (it.size == 1 && !ui.say.startsWith(it[0].text)) }.orEmpty()
        if (receipts.isNotEmpty()) Spacer(Modifier.height(12.dp))
        receipts.take(4).forEach { s ->
            Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (s.ok) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline, null,
                    tint = if (s.ok) C.accent2 else C.warm, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text(s.text, style = T.body, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (ui.undo.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text("Undo", style = T.body, color = C.accent,
                modifier = Modifier.clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button, onClick = undo).heightIn(min = 44.dp).padding(horizontal = 4.dp, vertical = 11.dp))
        }
    }
}

@Composable
private fun TryCard(ask: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Try", style = T.section, color = C.textMid)
        listOf("Open VS Code and Chrome", "Set volume to 30", "Search for weather in my city", "Lock the PC").forEach { s ->
            Text("“$s”", style = T.body, color = C.textHi,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { ask(s) }
                    .heightIn(min = 40.dp).padding(vertical = 9.dp))
        }
    }
}

@Composable
private fun TypeField(modifier: Modifier, send: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val shape = RoundedCornerShape(28.dp)
    Row(
        modifier.height(56.dp).clip(shape).background(C.surface).border(1.dp, C.line, shape).padding(start = 20.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) {
            if (text.isEmpty()) Text("Ask your PC…", style = T.body, color = C.textLow)
            BasicTextField(text, { text = it }, singleLine = true, textStyle = T.body.copy(color = C.textHi),
                cursorBrush = SolidColor(C.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { if (text.isNotBlank()) send(text) }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus))
        }
        RoundIcon(Icons.AutoMirrored.Outlined.Send, "Send", size = 44.dp, primary = text.isNotBlank()) { if (text.isNotBlank()) send(text) }
    }
}

@Composable
fun SuggestionChip(text: String, modifier: Modifier = Modifier, height: Dp = 44.dp, onClick: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Box(
        modifier.heightIn(min = height).clip(shape).border(1.dp, C.line, shape)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp),
        contentAlignment = Alignment.CenterStart,
    ) { Text(text, style = T.text, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

@Composable
private fun RoundIcon(icon: ImageVector, label: String, size: Dp, primary: Boolean = false, selected: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape)
            .background(if (primary) C.accent else if (selected) C.selected else C.surface.copy(alpha = 0f))
            .border(1.dp, if (primary) C.accent else C.line, CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = label, tint = if (primary) C.onAccent else C.textHi, modifier = Modifier.size(size * 0.42f)) }
}

/**
 * Home's assistant tile: a small orb (tap it to talk) and a few things to ask, each one tap.
 */
@Composable
fun AssistantTile(w: Int, h: Int, editing: Boolean, ask: (String?) -> Unit) {
    Card(Modifier.fillMaxSize(), padding = 12.dp) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val orb = minOf(maxHeight, maxWidth * 0.36f, 150.dp)
            // As many suggestions as fit the tile's height.
            val fit = ((maxHeight - 30.dp) / 46.dp).toInt().coerceIn(0, 3)
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                StringOrb(
                    Modifier.size(orb).clip(CircleShape)
                        .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, enabled = !editing) { ask(null) },
                    strands = 5, fps = 30,
                )
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
                    Text(if (h >= 2) "Ask your PC anything" else "Ask your PC", style = if (h >= 2) T.title else T.section,
                        color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    AssistantSuggestions.take(fit).forEach { s ->
                        SuggestionChip(s, Modifier.fillMaxWidth(), height = 38.dp) { if (!editing) ask(s) }
                    }
                    if (fit == 0) Text("Tap the orb and speak", style = T.label, color = C.textMid)
                }
            }
        }
    }
}

/** The small orb in the top bar or the rail that opens the assistant. */
@Composable
fun AssistantButton(size: Dp = 40.dp, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { StringOrb(Modifier.size(size), strands = 4, fps = 24) }
}

@Composable
fun AssistantLayer(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(visible, enter = fadeIn(tween(180)), exit = fadeOut(tween(140))) { content() }
}
