package dev.stringdeck.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.stringdeck.data.UpdatePhase
import dev.stringdeck.data.UpdateUi
import dev.stringdeck.data.Updater
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.T

/** In the top bar while a newer version waits: opens the Updates page. */
@Composable
fun UpdateChip(u: Updater, onClick: () -> Unit) {
    val s by u.ui.collectAsStateWithLifecycle()
    if (s.release == null) return
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.padding(start = 8.dp).heightIn(min = 36.dp).clip(shape).background(C.accent.copy(alpha = 0.18f))
            .border(1.dp, C.accent.copy(alpha = 0.6f), shape)
            .clickable(role = Role.Button, onClickLabel = "See the update", onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.SystemUpdate, contentDescription = null, tint = C.textHi, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(if (s.phase == UpdatePhase.Downloading) "${(s.progress * 100).toInt()}%" else "Update", style = T.text, color = C.textHi, maxLines = 1)
    }
}

private fun mb(bytes: Long) = if (bytes > 0) "%.1f MB".format(bytes / 1_000_000f) else ""

/** What's going on, and the buttons for it. The same in the question and on the Updates page. */
@Composable
private fun UpdateActions(u: Updater, s: UpdateUi, later: (() -> Unit)?) {
    when (s.phase) {
        UpdatePhase.Downloading -> {
            Text("Downloading, ${(s.progress * 100).toInt()}%", style = T.body, color = C.textMid)
            Spacer(Modifier.height(8.dp))
            Meter(s.progress)
            Spacer(Modifier.height(16.dp))
            ActionTile(Icons.Outlined.Close, "Cancel", u::cancel, Modifier.fillMaxWidth())
        }
        UpdatePhase.NeedsPermission -> {
            Text("Android needs your OK once: turn on \"Allow from this source\" for String Deck, then come back here.",
                style = T.body, color = C.textMid)
            Spacer(Modifier.height(16.dp))
            Buttons("Open settings", u::openInstallSettings, later)
        }
        else -> {
            if (s.error != null) {
                Text(s.error, style = T.body, color = C.hot)
                Spacer(Modifier.height(16.dp))
            } else if (s.phase == UpdatePhase.Ready) {
                Text("Downloaded. Android asks once more before it installs.", style = T.body, color = C.textMid)
                Spacer(Modifier.height(16.dp))
            }
            Buttons(when { s.phase == UpdatePhase.Ready -> "Install"; s.error != null -> "Try again"; else -> "Update now" }, u::start, later)
        }
    }
}

@Composable
private fun Buttons(main: String, onMain: () -> Unit, later: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (later != null) ActionTile(Icons.Outlined.Schedule, "Later", later, Modifier.weight(1f))
        PrimaryButton(main, onMain, Modifier.weight(1f))
    }
}

/** Asked once per version, over any page. "Later" leaves the chip in the top bar. */
@Composable
fun UpdateDialog(u: Updater) {
    val s by u.ui.collectAsStateWithLifecycle()
    AnimatedVisibility(s.asking && s.release != null, enter = fadeIn(), exit = fadeOut()) {
        val r = s.release ?: return@AnimatedVisibility
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).pointerInput(Unit) { detectTapGestures { } },
            contentAlignment = Alignment.Center) {
            Column(Modifier.width(480.dp).clip(RoundedCornerShape(24.dp)).background(C.bg).background(C.card)
                .border(1.dp, C.line, RoundedCornerShape(24.dp)).padding(24.dp)) {
                Text("String Deck ${Updater.spoken(r.version)} is ready", style = T.title, color = C.textHi)
                Text("You have ${Updater.spoken(u.version)}. ${mb(r.size)}", style = T.label, color = C.textMid)
                if (r.notes.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(r.notes, style = T.text, color = C.textMid,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 110.dp).verticalScroll(rememberScrollState()))
                }
                Spacer(Modifier.height(16.dp))
                UpdateActions(u, s, u::later)
            }
        }
    }
}

/** More > Updates: this version, stable or beta, what's new, and whether the app looks by itself. */
@Composable
fun UpdateScreen(u: Updater) {
    val s by u.ui.collectAsStateWithLifecycle()
    val auto by u.auto.collectAsStateWithLifecycle()
    val beta by u.beta.collectAsStateWithLifecycle()
    Row(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(Modifier.weight(1f)) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Text("String Deck ${Updater.spoken(u.version)}", style = T.title, color = C.textHi)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PageTab(Icons.Outlined.Verified, "Stable", !beta, true) { u.setBeta(false) }
                    PageTab(Icons.Outlined.Science, "Beta", beta, true) { u.setBeta(true) }
                }
                Spacer(Modifier.height(8.dp))
                Text(if (beta) "New features first. A beta can have bugs." else "Finished versions only.", style = T.label, color = C.textMid)
                Spacer(Modifier.height(12.dp))
                ActionTile(Icons.Outlined.Refresh, if (s.phase == UpdatePhase.Checking) "Looking…" else "Check for updates",
                    { u.check(false) }, Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                ActionTile(Icons.Outlined.Autorenew, if (auto) "Check automatically: on" else "Check automatically: off",
                    { u.setAuto(!auto) }, Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Text("Updates come from the project's GitHub page. Nothing about you or your PC is sent.", style = T.label, color = C.textLow)
            }
        }
        Card(Modifier.weight(1.6f)) {
            val r = s.release
            if (r == null) {
                SectionTitle("Updates")
                Text(when (s.phase) {
                    UpdatePhase.Checking -> "Looking on GitHub…"
                    UpdatePhase.Current -> when {
                        beta -> "You have the newest version, betas included."
                        '-' in u.version -> "You have a beta, which is newer than the stable version. You'll get the next stable version when it's out."
                        else -> "You have the newest version."
                    }
                    UpdatePhase.Failed -> s.error ?: "Couldn't check for updates."
                    else -> "Not checked yet."
                }, style = T.body, color = if (s.phase == UpdatePhase.Failed) C.hot else C.textMid)
            } else {
                SectionTitle("New: ${Updater.spoken(r.version)}  ${mb(r.size)}")
                Text(r.notes.ifBlank { "No notes with this release." }, style = T.text, color = C.textMid,
                    modifier = Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()))
                Spacer(Modifier.height(16.dp))
                UpdateActions(u, s, null)
            }
        }
    }
}
