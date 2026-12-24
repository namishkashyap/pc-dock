package dev.stringdeck.ui

import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Forward10
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Replay10
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.stringdeck.data.MediaState
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.S
import dev.stringdeck.ui.theme.T
import kotlinx.coroutines.delay

/** 3:07 or 1:02:45. */
fun mediaTime(sec: Double): String {
    val s = sec.toLong().coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** The track position right now, ticking while it plays. */
@Composable
private fun livePos(m: MediaState): Double {
    val now by produceState(SystemClock.elapsedRealtime(), m) {
        value = SystemClock.elapsedRealtime()
        while (m.playing) { delay(250); value = SystemClock.elapsedRealtime() }
    }
    return m.posNow(now)
}

/**
 * What the PC is playing, from any app (Windows media sessions): art, title, a scrubber and controls.
 * [cells] is the tile height in Home grid cells (1 = one-line strip); the Controls page uses the full card.
 */
@Composable
fun NowPlayingCard(m: MediaState, art: ImageBitmap?, send: Send, modifier: Modifier = Modifier, cells: Int = 3, editing: Boolean = false) {
    if (!m.active) {
        Card(modifier) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ArtBox(null, 48.dp)
                Column(Modifier.padding(start = 12.dp).weight(1f)) {
                    Text("Nothing playing on the PC", style = T.section, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (cells >= 2) Text("Play something in Spotify, a browser or any player and it shows here.",
                        style = T.label, color = C.textMid, maxLines = 2)
                }
            }
        }
        return
    }
    val act: (String, Map<String, Any>) -> Unit = { a, args -> if (!editing) send(a, args) }
    if (cells <= 1) { NowPlayingStrip(m, art, act, modifier); return }
    if (cells == 2) {
        // The deck's Home rows are short: below ~190 dp, art beside the title and buttons, the scrubber under them.
        BoxWithConstraints(modifier) {
            if (maxHeight < 190.dp) NowPlayingSquat(m, art, act, maxHeight)
            else NowPlayingFull(m, art, act, Modifier.fillMaxSize(), dense = true)
        }
        return
    }
    NowPlayingFull(m, art, act, modifier, dense = false)
}

@Composable
private fun NowPlayingSquat(m: MediaState, art: ImageBitmap?, act: (String, Map<String, Any>) -> Unit, height: Dp) {
    Card(Modifier.fillMaxSize(), padding = 10.dp) {
        val artSize = (height - 20.dp - 52.dp).coerceIn(48.dp, 120.dp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            ArtBox(art, artSize)
            Column(Modifier.padding(start = 14.dp).weight(1f)) {
                Text(m.title.ifBlank { m.app }, style = T.section, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val sub = listOf(m.artist, m.app).filter { it.isNotBlank() }.joinToString(" · ")
                Text(sub, style = T.label, color = C.textMid, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Transport(if (m.playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, if (m.playing) "Pause" else "Play",
                        m.canPlayPause, primary = true, size = 44.dp) { act("media_toggle", emptyMap()) }
                    Transport(Icons.Outlined.SkipNext, "Next", m.canNext, size = 44.dp) { act("media_next", emptyMap()) }
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Scrubber(m, act, inline = true)
    }
}

@Composable
private fun NowPlayingFull(m: MediaState, art: ImageBitmap?, act: (String, Map<String, Any>) -> Unit, modifier: Modifier, dense: Boolean) {
    Card(modifier, padding = if (dense) 12.dp else 14.dp) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val artSize = if (dense) 64.dp else (maxWidth * 0.28f).coerceIn(72.dp, 132.dp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                ArtBox(art, artSize)
                Column(Modifier.padding(start = 14.dp).weight(1f)) {
                    AppChip(m)
                    Spacer(Modifier.height(6.dp))
                    Text(m.title.ifBlank { m.app }, style = if (dense) T.section else T.title, color = C.textHi,
                        maxLines = if (dense) 1 else 2, overflow = TextOverflow.Ellipsis)
                    val sub = listOf(m.artist, m.album).filter { it.isNotBlank() }.joinToString(" · ")
                    if (sub.isNotBlank()) Text(sub, style = T.text, color = C.textMid, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Spacer(Modifier.height(if (dense) 2.dp else 6.dp))
        Scrubber(m, act, inline = dense)
        val small = if (dense) 44.dp else 48.dp
        val big = if (dense) 48.dp else 56.dp
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            Transport(Icons.Outlined.SkipPrevious, "Previous", m.canPrev, size = small) { act("media_prev", emptyMap()) }
            Transport(Icons.Outlined.Replay10, "Back 10 seconds", m.canSeek, size = small) { act("media_skip", mapOf("by" to -10)) }
            Transport(if (m.playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, if (m.playing) "Pause" else "Play",
                m.canPlayPause, primary = true, size = big) { act("media_toggle", emptyMap()) }
            Transport(Icons.Outlined.Forward10, "Forward 10 seconds", m.canSeek, size = small) { act("media_skip", mapOf("by" to 10)) }
            Transport(Icons.Outlined.SkipNext, "Next", m.canNext, size = small) { act("media_next", emptyMap()) }
        }
        if (m.sessions.size > 1 && !dense) {
            Spacer(Modifier.height(8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                m.sessions.forEach { s ->
                    Pill(s.app, s.current) { act("media_select", mapOf("id" to s.id)) }
                }
            }
        }
    }
}

/** One Home cell high: art, title, play and next, and a thin progress line. */
@Composable
private fun NowPlayingStrip(m: MediaState, art: ImageBitmap?, act: (String, Map<String, Any>) -> Unit, modifier: Modifier) {
    val pos = livePos(m)
    Card(modifier, padding = 10.dp) {
        Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.fillMaxHeight().aspectRatio(1f)) { ArtBox(art, null) }
            Column(Modifier.padding(horizontal = 10.dp).weight(1f)) {
                Text(m.title.ifBlank { m.app }, style = T.section, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!S.short) Text(m.artist.ifBlank { m.app }, style = T.label, color = C.textMid, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val key = if (S.short) 34.dp else 44.dp
            Transport(if (m.playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, if (m.playing) "Pause" else "Play",
                m.canPlayPause, primary = true, size = key) { act("media_toggle", emptyMap()) }
            if (m.canNext) Transport(Icons.Outlined.SkipNext, "Next", true, size = key) { act("media_next", emptyMap()) }
        }
        if (m.dur > 0) {
            Spacer(Modifier.height(if (S.short) 2.dp else 6.dp))
            Meter((pos / m.dur).toFloat(), Modifier.fillMaxWidth())
        }
    }
}

/** Drag to seek (sent when you let go); the times show where you are and how long the track is. */
@Composable
private fun Scrubber(m: MediaState, act: (String, Map<String, Any>) -> Unit, inline: Boolean = false) {
    val pos = livePos(m)
    var dragging by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(m) { dragging = null } // a fresh state from the PC replaces the finger's value
    if (m.dur <= 0) {
        Text(if (m.playing) "Playing" else "Paused", style = T.label, color = C.textMid, modifier = Modifier.padding(vertical = 6.dp))
        return
    }
    val shown = dragging?.let { it / 100.0 * m.dur } ?: pos
    val timeStyle = T.label.copy(fontFeatureSettings = "tnum")
    if (inline) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(mediaTime(shown), style = timeStyle, color = C.textMid)
            DockSlider(
                value = dragging ?: (pos / m.dur * 100).toFloat(),
                onChange = { dragging = it },
                onDone = { dragging?.let { act("media_seek", mapOf("pos" to it / 100.0 * m.dur)) } },
                enabled = m.canSeek,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            Text("-" + mediaTime(m.dur - shown), style = timeStyle, color = C.textMid)
        }
        return
    }
    DockSlider(
        value = dragging ?: (pos / m.dur * 100).toFloat(),
        onChange = { dragging = it },
        onDone = { dragging?.let { act("media_seek", mapOf("pos" to it / 100.0 * m.dur)) } },
        enabled = m.canSeek,
        modifier = Modifier.fillMaxWidth(),
    )
    Row(Modifier.fillMaxWidth()) {
        Text(mediaTime(shown), style = T.label.copy(fontFeatureSettings = "tnum"), color = C.textMid, modifier = Modifier.weight(1f))
        Text("-" + mediaTime(m.dur - shown), style = T.label.copy(fontFeatureSettings = "tnum"), color = C.textMid)
    }
}

@Composable
private fun ArtBox(art: ImageBitmap?, size: Dp?) {
    val shape = RoundedCornerShape(12.dp)
    val mod = (if (size != null) Modifier.size(size) else Modifier.fillMaxSize()).clip(shape)
    if (art != null) Image(art, contentDescription = "Album art", contentScale = ContentScale.Crop, modifier = mod)
    else Box(mod.background(C.line), contentAlignment = Alignment.Center) {
        Icon(Icons.Outlined.MusicNote, contentDescription = null, tint = C.textMid, modifier = Modifier.size(28.dp))
    }
}

/** Which app on the PC is playing: a tinted pill with a dot that shows play state (never colour alone: the word says it). */
@Composable
private fun AppChip(m: MediaState) {
    val tint = if (m.playing) C.accent2 else C.textMid
    Row(Modifier.clip(RoundedCornerShape(10.dp)).background(tint.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(tint))
        Spacer(Modifier.width(6.dp))
        Text("${if (m.playing) "Playing" else "Paused"} in ${m.app}", style = T.label, color = tint, maxLines = 1)
    }
}

@Composable
private fun Pill(text: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Box(Modifier.clip(shape).background(if (selected) C.accent.copy(alpha = 0.18f) else C.tile)
        .border(1.dp, if (selected) C.accent else C.line, shape)
        .clickable(role = Role.Tab, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp)) {
        Text(text, style = T.label, color = if (selected) C.textHi else C.textMid)
    }
}

/** Round transport button, 48 dp touch target; the primary one (play/pause) is filled with the accent. */
@Composable
private fun Transport(icon: ImageVector, label: String, enabled: Boolean, primary: Boolean = false, size: Dp = if (primary) 56.dp else 48.dp,
                      onClick: () -> Unit) {
    val view = LocalView.current
    val bg = when { !enabled -> C.line.copy(alpha = 0.4f); primary -> C.accent; else -> C.tile }
    val fg = when { !enabled -> C.textLow; primary -> C.onAccent; else -> C.textHi }
    Box(Modifier.size(size).clip(CircleShape).background(bg)
        .then(if (!primary) Modifier.border(1.dp, C.line, CircleShape) else Modifier)
        .clickable(enabled = enabled, role = Role.Button) { view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); onClick() },
        contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = label, tint = fg, modifier = Modifier.size(if (primary) 30.dp else 24.dp))
    }
}
