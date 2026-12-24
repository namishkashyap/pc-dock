package dev.stringdeck.ui

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Celebration
import androidx.compose.material.icons.outlined.CellTower
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Coffee
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FiberManualRecord
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.LayersClear
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Scoreboard
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WavingHand
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.stringdeck.data.StreamSource
import dev.stringdeck.data.StreamState
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.S
import dev.stringdeck.ui.theme.T
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The three parts of the Stream page. */
enum class StreamTab(val label: String, val icon: ImageVector) {
    Live("Live", Icons.Outlined.CellTower),
    Graphics("Graphics", Icons.Outlined.AutoAwesome),
    Mixer("Mixer", Icons.Outlined.Tune),
}

/** The red of "on air", the same on every theme: it has to mean one thing. */
private val OnAir = Color(0xFFD9304A)

internal fun hms(s: Int): String =
    if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)

private fun obs(send: Send, what: String, vararg a: Pair<String, Any>) = send("stream_obs", mapOf("do" to what, *a))
private fun gfx(send: Send, what: String, vararg a: Pair<String, Any>) = send("stream_gfx", mapOf("do" to what, *a))

/** Stream: scenes, the live buttons, graphics on the picture and the sound, through OBS on the PC. */
@Composable
fun StreamScreen(tab: StreamTab, s: StreamState, shots: Map<String, ImageBitmap>, send: Send, copy: (String) -> Unit,
                 editText: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().padding(start = S.pad, end = S.pad, top = S.padV / 2, bottom = if (S.short) 10.dp else 16.dp)) {
        when {
            tab == StreamTab.Graphics && s.obs != "old" -> GraphicsTab(s, send, copy, editText)
            !s.connected -> SetUp(s, send)
            tab == StreamTab.Mixer -> MixerTab(s, send)
            else -> LiveTab(s, shots, send)
        }
    }
}

// ---------- the top bar's part ----------

/** "LIVE 1:02:33" while on air, and a second chip while recording. */
@Composable
fun StreamChips(s: StreamState) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (s.rec) Chip(if (s.recPaused) "Paused ${hms(s.recSeconds)}" else "REC ${hms(s.recSeconds)}", OnAir, filled = false)
        if (s.live) Chip(if (s.reconnecting) "Reconnecting…" else "LIVE ${hms(s.seconds)}", if (s.reconnecting) C.warm else OnAir, filled = true)
    }
}

@Composable
private fun Chip(text: String, color: Color, filled: Boolean) {
    Row(
        Modifier.height(32.dp).clip(CircleShape).background(if (filled) color else C.bg.copy(alpha = 0.7f)).border(1.dp, color, CircleShape).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (filled) Color.White else color))
        Spacer(Modifier.width(8.dp))
        Text(text, style = T.section.copy(fontFeatureSettings = "tnum"), color = if (filled) Color.White else C.textHi, maxLines = 1)
    }
}

// ---------- Live ----------

@Composable
private fun LiveTab(s: StreamState, shots: Map<String, ImageBitmap>, send: Send) {
    val keys = if (S.short) 66.dp else 80.dp
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(S.gap)) {
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(S.gap)) {
            Preview(s, s.scene?.let { shots[it] }, Modifier.weight(1f).fillMaxWidth())
            Row(Modifier.fillMaxWidth().height(keys), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Going on air and off it are the two presses that can't be taken back, so both are a hold.
                val key = Modifier.weight(1f).fillMaxHeight()
                HoldButton(if (s.live) Icons.Outlined.Stop else Icons.Outlined.CellTower, if (s.live) "End" else "Go live",
                    { obs(send, "live", "on" to !s.live) }, key, color = OnAir, stacked = true)
                ActionTile(if (s.rec) Icons.Outlined.Stop else Icons.Outlined.FiberManualRecord, if (s.rec) "Stop rec" else "Record",
                    { obs(send, "record", "on" to !s.rec) }, key, toggled = s.rec, stacked = true, alert = OnAir)
                ActionTile(Icons.Outlined.ContentCut, if (s.replay == true) "Clip" else "Clips", { obs(send, "clip") }, key, stacked = true)
                ActionTile(Icons.Outlined.Videocam, "OBS cam", { obs(send, "vcam") }, key, toggled = s.vcam == true, enabled = s.vcam != null, stacked = true)
            }
        }
        Column(Modifier.weight(1.25f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(S.gap)) {
            LazyVerticalGrid(GridCells.Fixed(3), Modifier.weight(1f).fillMaxWidth().clip(shape),
                horizontalArrangement = Arrangement.spacedBy(S.gap), verticalArrangement = Arrangement.spacedBy(S.gap)) {
                items(s.scenes, key = { it }) { name -> SceneKey(name, name == s.scene, s.live, shots[name]) { obs(send, "scene", "name" to name) } }
            }
            Row(Modifier.fillMaxWidth().height(keys), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val key = Modifier.weight(1f).fillMaxHeight()
                s.mic?.let { m ->
                    ActionTile(if (m.muted) Icons.Outlined.MicOff else Icons.Outlined.Mic, if (m.muted) "Mic off" else "Mic on",
                        { obs(send, "mute", "name" to m.name, "on" to !m.muted) }, key, toggled = m.muted, stacked = true, alert = OnAir)
                }
                val away = s.graphics.card == "brb"
                ActionTile(Icons.Outlined.Coffee, "BRB", { gfx(send, "show", "name" to "brb", "on" to !away) }, key, toggled = away, stacked = true)
                Effects.take(if (s.mic != null) 2 else 3).forEach { FxKey(it, send, key) }
            }
        }
    }
}

/** The picture viewers get, with the stream's health on it. */
@Composable
private fun Preview(s: StreamState, pic: ImageBitmap?, modifier: Modifier) {
    val edge by animateColorAsState(if (s.live) OnAir else C.line, tween(300), label = "air")
    Box(modifier.clip(shape).background(Color.Black).border(if (s.live) 2.dp else 1.dp, edge, shape)) {
        if (pic != null) Image(pic, contentDescription = "What viewers see: ${s.scene}", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        Row(Modifier.fillMaxWidth().padding(10.dp)) {
            if (s.live || s.rec) StreamChips(s) else Chip("Off air", C.textLow, filled = false)
        }
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f)))).padding(start = 14.dp, end = 14.dp, top = 22.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(s.scene ?: "", style = T.section, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            val bad = s.live && s.dropped >= 2
            Text(if (s.live) "%.1f Mbps  ·  %s".format(s.kbps / 1000f, if (bad) "%.1f%% dropped".format(s.dropped) else "${s.fps} fps") else "${s.fps} fps",
                style = T.label.copy(fontFeatureSettings = "tnum"), color = if (bad) C.warm else Color.White.copy(alpha = 0.85f), maxLines = 1)
        }
    }
}

@Composable
private fun SceneKey(name: String, on: Boolean, live: Boolean, pic: ImageBitmap?, onClick: () -> Unit) {
    val view = LocalView.current
    val edge by animateColorAsState(if (!on) C.line else if (live) OnAir else C.accent, tween(160), label = "scene")
    val round = RoundedCornerShape(minOf(S.radius, 16.dp))
    Box(
        Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(round).background(C.card).border(if (on) 2.dp else 1.dp, edge, round)
            .clickable(role = Role.Button) { tap(view); onClick() }.semantics { selected = on },
    ) {
        if (pic != null) Image(pic, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().padding(if (on) 2.dp else 1.dp))
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f)))).padding(start = 10.dp, end = 10.dp, top = 16.dp, bottom = 7.dp)) {
            Text(name, style = T.label.copy(fontWeight = FontWeight.SemiBold), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// ---------- Graphics ----------

private class Fx(val id: String, val label: String, val icon: ImageVector?, val color: Color)

private val Effects = listOf(
    Fx("confetti", "Confetti", Icons.Outlined.Celebration, Color(0xFFFBBF24)), Fx("gg", "GG", Icons.Outlined.EmojiEvents, Color(0xFF60A5FA)),
    Fx("hype", "Hype", Icons.Outlined.Bolt, Color(0xFF34D399)), Fx("hearts", "Hearts", Icons.Outlined.Favorite, Color(0xFFFB7185)),
    Fx("fireworks", "Fireworks", Icons.Outlined.AutoAwesome, Color(0xFFF472B6)), Fx("f", "Respect", null, Color(0xFFD4D4DC)),
)

/** An effect key lights up in its own colour as it goes off. */
@Composable
private fun FxKey(fx: Fx, send: Send, modifier: Modifier, tall: Boolean = true) {
    val view = LocalView.current
    val glow = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val key = modifier.clip(shape).background(C.card).background(fx.color.copy(alpha = 0.10f + 0.5f * glow.value))
        .border(1.dp, fx.color.copy(alpha = 0.35f + 0.65f * glow.value), shape)
        .clickable(role = Role.Button) {
            tap(view); gfx(send, "fx", "name" to fx.id)
            scope.launch { glow.snapTo(1f); glow.animateTo(0f, tween(900)) }
        }.padding(4.dp)
    val sign: @Composable () -> Unit = {
        if (fx.icon != null) Icon(fx.icon, null, tint = fx.color, modifier = Modifier.size(if (tall) 24.dp else 20.dp))
        else Text("F", style = T.section.copy(fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold), color = fx.color)
    }
    val name: @Composable () -> Unit = { Text(fx.label, style = T.label, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    if (tall) Column(key, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        sign(); Spacer(Modifier.height(if (S.short) 2.dp else 4.dp)); name()
    } else Row(key, horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        sign(); Spacer(Modifier.width(6.dp)); name()
    }
}

@Composable
private fun GraphicsTab(s: StreamState, send: Send, copy: (String) -> Unit, edit: () -> Unit) {
    val g = s.graphics
    val show: (String) -> Unit = { id -> gfx(send, "show", "name" to id, "on" to !(id in g.on || g.card == id)) }
    // Name and message have nothing to show until their words are written.
    val words: (String) -> Unit = { id -> if (g.texts[id].isNullOrBlank()) edit() else show(id) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(S.gap)) {
        if (s.connected && !s.overlay) Banner("The graphics aren't in the scene “${s.scene}” yet.", "Add to this scene") { send("stream_overlay", emptyMap()) }
        else if (!s.connected && g.pages == 0 && g.url != null) Banner("Not using OBS? Add this browser source: ${g.url}", "Copy on PC") { copy(g.url) }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            // With a banner above, the keys are too low for an icon over its label: then they stand side by side.
            val tall = (maxHeight - (if (S.short) 48.dp else 54.dp)) / 3 >= if (S.short) 48.dp else 60.dp
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(S.gap * 2)) {
                Group("Full screen", Modifier.weight(1f)) {
                    val left = countdown(g.endsAt)
                    Line { Toggle(tall, Icons.Outlined.HourglassTop, if (g.card == "soon") left ?: "0:00" else "Starting soon", g.card == "soon") { show("soon") } }
                    Line { Toggle(tall, Icons.Outlined.Coffee, "Be right back", g.card == "brb") { show("brb") } }
                    Line { Toggle(tall, Icons.Outlined.WavingHand, "Ending", g.card == "end") { show("end") } }
                }
                Group("On the picture", Modifier.weight(1.7f), action = { SmallButton(Icons.Outlined.Edit, "Edit text", edit) }) {
                    Line {
                        Toggle(tall, Icons.Outlined.Badge, "Name", "name" in g.on) { words("name") }
                        Toggle(tall, Icons.Outlined.Campaign, "Message", "message" in g.on) { words("message") }
                        Toggle(tall, Icons.Outlined.MusicNote, "Song", "song" in g.on) { show("song") }
                    }
                    Line {
                        Toggle(tall, Icons.Outlined.Memory, "PC stats", "stats" in g.on) { show("stats") }
                        Toggle(tall, Icons.Outlined.Timer, if ("timer" in g.on) countdown(g.endsAt) ?: "0:00" else "Timer", "timer" in g.on) { show("timer") }
                        Toggle(tall, Icons.Outlined.Scoreboard, "Score", "score" in g.on) { show("score") }
                    }
                    Line {
                        Score(g.texts["left"] ?: "Us", g.score.first) { gfx(send, "score", "side" to "left", "by" to it) }
                        Score(g.texts["right"] ?: "Them", g.score.second) { gfx(send, "score", "side" to "right", "by" to it) }
                    }
                }
                Group("Effects", Modifier.weight(1.15f), action = {
                    if (g.on.isNotEmpty() || g.card != null) SmallButton(Icons.Outlined.LayersClear, "Clear all") { gfx(send, "clear") }
                }) {
                    Effects.chunked(2).forEach { row -> Line { row.forEach { FxKey(it, send, Modifier.weight(1f).fillMaxHeight(), tall) } } }
                }
            }
        }
    }
}

/** Time left, counted on this phone between the PC's messages. */
@Composable
private fun countdown(endsAt: Long?): String? {
    if (endsAt == null) return null
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(endsAt) { while (true) { now = SystemClock.elapsedRealtime(); delay(250) } }
    return hms(((endsAt - now + 500) / 1000).toInt().coerceAtLeast(0))
}

@Composable
private fun Group(title: String, modifier: Modifier, action: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxHeight()) {
        Row(Modifier.fillMaxWidth().height(if (S.short) 32.dp else 38.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = T.section, color = C.textMid, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            action()
        }
        Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
private fun ColumnScope.Line(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)

@Composable
private fun RowScope.Toggle(tall: Boolean, icon: ImageVector, label: String, on: Boolean, onClick: () -> Unit) {
    val place = Modifier.weight(1f).fillMaxHeight()
    if (tall) { ActionTile(icon, label, onClick, place, toggled = on, stacked = true); return }
    val view = LocalView.current
    val fill by animateColorAsState(if (on) C.accent else C.card, tween(120), label = "toggle")
    val tint = if (on) C.onAccent else C.textHi
    Row(place.clip(shape).background(fill).border(1.dp, if (on) C.accent else C.line, shape).clickable(role = Role.Switch) { tap(view); onClick() }.padding(4.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = T.label, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun RowScope.Score(name: String, points: Int, change: (Int) -> Unit) {
    Row(Modifier.weight(1f).fillMaxHeight().clip(shape).background(C.card).border(1.dp, C.line, shape).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        RoundKey(Icons.Outlined.Remove, "$name minus one", 40.dp, C.textMid, null, points > 0) { change(-1) }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$points", style = T.section.copy(fontSize = 20.sp, lineHeight = 24.sp, fontFeatureSettings = "tnum"), color = C.textHi, maxLines = 1)
            Text(name, style = T.label, color = C.textMid, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        RoundKey(Icons.Outlined.Add, "$name plus one", 40.dp, C.textHi, null, true) { change(1) }
    }
}

@Composable
private fun SmallButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxHeight().clip(CircleShape).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = C.accent, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = T.label.copy(fontWeight = FontWeight.SemiBold), color = C.accent, maxLines = 1)
    }
}

@Composable
private fun Banner(text: String, button: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(shape).background(C.accent.copy(alpha = 0.14f)).border(1.dp, C.accent.copy(alpha = 0.5f), shape).padding(start = 16.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = T.text, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Box(Modifier.heightIn(min = 44.dp).clip(shape).background(C.accent).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
            Text(button, style = T.section, color = C.onAccent, maxLines = 1)
        }
    }
}

// ---------- Mixer ----------

@Composable
private fun MixerTab(s: StreamState, send: Send) {
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(S.gap)) {
        Card(Modifier.weight(1.3f).fillMaxHeight()) {
            SectionTitle("Sound")
            if (s.sound.isEmpty()) Text("This scene collection has no sound sources in OBS yet.", style = T.text, color = C.textMid)
            LazyColumn(Modifier.weight(1f, fill = false)) {
                items(s.sound, key = { it.name }) { a ->
                    Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                        val mic = a.name.contains("mic", ignoreCase = true)
                        RoundKey(when { mic && a.muted -> Icons.Outlined.MicOff; mic -> Icons.Outlined.Mic; a.muted -> Icons.AutoMirrored.Outlined.VolumeOff
                            else -> Icons.AutoMirrored.Outlined.VolumeUp }, if (a.muted) "Unmute ${a.name}" else "Mute ${a.name}", 44.dp,
                            if (a.muted) C.hot else C.textHi, if (a.muted) C.hot else null, true) { obs(send, "mute", "name" to a.name, "on" to !a.muted) }
                        Spacer(Modifier.width(12.dp))
                        Text(a.name, style = T.text, color = if (a.muted) C.textLow else C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(112.dp))
                        Box(Modifier.weight(1f)) { LiveSlider(a.name, a.level, enabled = !a.muted, lead = {}) { obs(send, "level", "name" to a.name, "level" to it) } }
                    }
                }
            }
        }
        Card(Modifier.weight(1f).fillMaxHeight()) {
            SectionTitle("In “${s.scene ?: "this scene"}”")
            val seen = s.sources.filter { src -> s.sound.none { it.name == src.name } } // sound is on the left already
            if (seen.isEmpty()) Text("Nothing in this scene yet. Add a camera or a game in OBS.", style = T.text, color = C.textMid)
            LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(seen, key = { it.id }) { SourceRow(it) { obs(send, "source", "id" to it.id, "on" to !it.on) } }
            }
        }
    }
}

@Composable
private fun SourceRow(x: StreamSource, onClick: () -> Unit) {
    val view = LocalView.current
    val round = RoundedCornerShape(14.dp)
    val fill by animateColorAsState(if (x.on) C.accent.copy(alpha = 0.18f) else C.surface, tween(150), label = "source")
    Row(Modifier.fillMaxWidth().height(48.dp).clip(round).background(fill).border(1.dp, if (x.on) C.accent.copy(alpha = 0.7f) else C.line, round)
        .clickable(role = Role.Switch) { tap(view); onClick() }.semantics { selected = x.on }.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (x.on) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff, if (x.on) "Shown" else "Hidden", tint = if (x.on) C.textHi else C.textLow, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(x.name, style = T.text, color = if (x.on) C.textHi else C.textMid, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(if (x.on) "On" else "Off", style = T.label, color = if (x.on) C.textHi else C.textLow)
    }
}

// ---------- before OBS is connected ----------

@Composable
private fun SetUp(s: StreamState, send: Send) {
    val (title, text, button) = when (s.obs) {
        "none" -> Triple("Get OBS Studio on the PC", "String Deck runs your stream through OBS, the free streaming app from obsproject.com. Install it, open it once, and this page fills in by itself.", null)
        "off" -> Triple("Let String Deck control OBS", "OBS keeps its remote control off until you allow it. Close OBS, then let String Deck turn it on. Or do it in OBS: Tools > WebSocket Server Settings > Enable WebSocket server.", "Turn it on and open OBS")
        "closed" -> Triple("OBS isn't open", "Open it on the PC and your scenes show up here.", "Open OBS")
        "refused" -> Triple("OBS didn't accept the connection", "Its password may have changed. Restart OBS on the PC, then come back here.", null)
        "old" -> Triple("Update String Deck on the PC", "The version on your PC doesn't have streaming yet.", null)
        else -> Triple("Looking for OBS…", "This takes a second.", null)
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Card(Modifier.widthIn(max = 540.dp), padding = 24.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.CellTower, null, tint = C.accent, modifier = Modifier.size(28.dp))
                Spacer(Modifier.width(12.dp))
                Text(title, style = T.title, color = C.textHi)
            }
            Spacer(Modifier.height(6.dp))
            Text(text, style = T.text, color = C.textMid)
            if (button != null) {
                Spacer(Modifier.height(16.dp))
                PrimaryButton(button, { send("stream_open", if (s.obs == "off") mapOf("allow" to true) else emptyMap()) }, Modifier.fillMaxWidth())
            }
        }
    }
}

// ---------- the words on the graphics ----------

private val Fields = listOf("name" to "Your name", "about" to "Under your name", "message" to "Message", "soon" to "Starting card", "brb" to "Break card",
    "end" to "Ending card", "left" to "Score, left", "right" to "Score, right")

/** The words, the countdown's length and the slide switch, over the whole app. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StreamSettings(open: Boolean, s: StreamState, send: Send, slide: Boolean, setSlide: (Boolean) -> Unit, close: () -> Unit) {
    AnimatedVisibility(open, enter = fadeIn(tween(160)), exit = fadeOut(tween(120))) {
        BackHandler { close() }
        // On its side a phone has room for one row over the keyboard: while typing, only the fields stay.
        val typing = WindowInsets.isImeVisible
        val texts = remember { mutableStateMapOf<String, String>().apply { putAll(s.graphics.texts) } }
        var minutes by remember { mutableStateOf("${s.graphics.minutes}") }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).pointerInput(Unit) { detectTapGestures { close() } }.imePadding(), contentAlignment = Alignment.Center) {
            val round = RoundedCornerShape(24.dp)
            Column(Modifier.padding(vertical = 8.dp).width(620.dp).clip(round).background(C.bg).background(C.card).border(1.dp, C.line, round)
                .pointerInput(Unit) { detectTapGestures { } }.padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = if (typing) 10.dp else 16.dp)) {
                if (!typing) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Text on your stream", style = T.title, color = C.textHi, modifier = Modifier.weight(1f))
                    RoundKey(Icons.Outlined.Close, "Close", 40.dp, C.textMid, null, true, close)
                }
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Fields.chunked(2).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            row.forEach { (id, label) -> Field(label, texts[id].orEmpty(), { texts[id] = it.take(120) }, Modifier.weight(1f)) }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom) {
                        Field("Countdown, minutes", minutes, { m -> minutes = m.filter(Char::isDigit).take(3) }, Modifier.weight(1f), KeyboardType.Number)
                        ActionTile(if (slide) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                            if (slide) "Slide beside Home: on" else "Slide beside Home: off", { setSlide(!slide) }, Modifier.weight(1f))
                    }
                }
                if (!typing) Spacer(Modifier.height(12.dp))
                if (!typing) PrimaryButton("Save", {
                    gfx(send, "text", "texts" to org.json.JSONObject(texts.toMap()).put("minutes", minutes.toIntOrNull() ?: 5))
                    close()
                }, Modifier.fillMaxWidth())
            }
        }
    }
}

/** The Stream page as a slide beside Home: its three parts as small tabs, and the way into the stream-only deck. */
@Composable
fun StreamSlide(s: StreamState, shots: Map<String, ImageBitmap>, send: Send, copy: (String) -> Unit, tab: StreamTab, setTab: (StreamTab) -> Unit,
                editText: () -> Unit, only: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = S.pad, end = S.pad, top = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            StreamTab.entries.forEach { t -> PageTab(t.icon, t.label, t == tab, true) { setTab(t) } }
            Spacer(Modifier.weight(1f))
            StreamChips(s)
            Box(Modifier.height(32.dp)) { SmallButton(Icons.Outlined.CellTower, "Stream only", only) }
        }
        StreamScreen(tab, s, shots, send, copy, editText, Modifier.weight(1f))
    }
}
