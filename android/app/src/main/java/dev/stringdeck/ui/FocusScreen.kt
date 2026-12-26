package dev.stringdeck.ui

import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.foundation.BorderStroke
import dev.stringdeck.ui.theme.Dock
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.DropdownMenu
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.RepeatMode
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DoNotDisturbOn
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.stringdeck.data.Focus
import dev.stringdeck.data.Project
import dev.stringdeck.data.Session
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.T
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/** 1:05:09 or 25:00. */
internal fun timerText(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%02d:%02d".format(s / 60, s % 60)
}

/** 2h 15m, 45m, 0m. */
internal fun hoursText(ms: Long): String {
    val m = (ms / 60_000).toInt()
    return if (m >= 60) "${m / 60}h ${m % 60}m" else "${m}m"
}

internal fun moneyText(v: Double, currency: String): String =
    currency + if (v >= 100) "%,.0f".format(v) else "%.2f".format(v)

/** Ticks once a second while shown, and returns now. */
@Composable
private fun rememberTick(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000L - now % 1000L) } }
    return now
}

/** The Focus page: the timer on the left, your hours and earnings on the right. */
@Composable
fun FocusScreen(f: Focus, sendLog: () -> Unit) {
    val now = rememberTick()
    var editing by remember { mutableStateOf<Project?>(null) }
    var adding by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxSize().padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TimerCard(f, now, Modifier.weight(1.3f).fillMaxHeight(), edit = { editing = it }, add = { adding = true })
            HoursCard(f, Modifier.weight(1f).fillMaxHeight(), sendLog)
        }
        if (editing != null || adding) {
            // Above the keyboard: in landscape it covers most of the phone, so the form moves up and scrolls.
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f))
                .clickable(remember { MutableInteractionSource() }, indication = null) { editing = null; adding = false }
                .imePadding(),
                contentAlignment = Alignment.Center) {
                ProjectEditor(f, editing) { editing = null; adding = false }
            }
        }
    }
}

/** What the timer shows now, how far through it is, and the colour of its state. */
private class TimerState(f: Focus, now: Long) {
    val elapsed = f.elapsed(now)
    val onBreak = f.breakUntil > now
    val block = f.blockMin * 60_000L
    val shown = when {
        onBreak -> f.breakUntil - now
        f.running && block > 0 -> block - elapsed
        f.running -> elapsed
        block > 0 -> block
        else -> 0L
    }
    val progress = when {
        onBreak -> 1f - (f.breakUntil - now) / (5 * 60_000f)
        block > 0 -> (elapsed / block.toFloat()).coerceIn(0f, 1f)
        else -> (elapsed % 3_600_000L) / 3_600_000f
    }
    val word = when {
        f.finished != null -> "Block done"
        onBreak -> "Break"
        f.paused -> "Paused"
        f.running -> "Focusing"
        else -> "Ready"
    }
}

private val clock = DateTimeFormatter.ofLocalizedTime(java.time.format.FormatStyle.SHORT)   // 4:28 pm or 16:28, as the phone does
private fun at(ms: Long): String = clock.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

@Composable
private fun TimerCard(f: Focus, now: Long, modifier: Modifier, edit: (Project) -> Unit, add: () -> Unit) {
    val t = TimerState(f, now)
    val accent = when { t.onBreak || f.finished != null -> C.accent2; f.paused -> C.warm; else -> C.accent }
    Card(modifier, padding = 20.dp) {
        // A status light and word, the project, and the phone's silence switch.
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusLight(accent, lit = f.running || t.onBreak || f.finished != null, blink = f.running && !f.paused)
            Spacer(Modifier.width(10.dp))
            Text(t.word.uppercase(), style = statusStyle(f.digits), color = accent)
            val name = (f.finished?.name ?: f.project?.name).takeIf { f.running || f.finished != null }
            if (name != null) Text("  ·  $name", style = T.text, color = C.textMid, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false))
            Spacer(Modifier.weight(1f))
            FontMenu(f)
            Spacer(Modifier.width(8.dp))
            SilenceSwitch(f)
        }
        // The time, as big as the card allows.
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
            val text = f.finished?.let { timerText(it.ms) } ?: timerText(t.shown)
            val size = minOf(maxWidth.value / (text.length * 0.62f), maxHeight.value / 1.08f, 200f)
            Digits(text, T.display(size, f.digits), if (f.paused) C.warm else C.textHi, ghost = 0.07f,
                modifier = Modifier.semantics { contentDescription = "Timer $text" })
        }
        SegmentBar(if (f.finished != null) 1f else t.progress, accent, Modifier.fillMaxWidth().height(10.dp), segments = 36,
            label = "${(t.progress * 100).toInt()} percent through")
        Text(
            when {
                f.finished != null -> f.finished!!.let { s ->
                    "${hoursText(s.ms)} on ${s.name}" + if (s.rate > 0) " · " + moneyText(s.ms / 3_600_000.0 * s.rate, f.currency) else ""
                }
                t.onBreak -> "Stand up, look away from the screen. Back at ${at(f.breakUntil)}."
                f.paused -> "Paused. The block waits for you."
                f.running && t.block > 0 -> "${f.blockMin} min block · ends at ${at(now + t.shown)}"
                f.running -> "Counting up since ${at(now - t.elapsed)}"
                t.block > 0 -> "A ${f.blockMin} minute block, then a 5 minute break"
                else -> "Counts up until you stop"
            },
            style = T.text, color = C.textMid, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp, bottom = 14.dp),
        )
        when {
            f.finished != null -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                PrimaryButton("Take 5", { f.takeBreak(5) }, Modifier.width(120.dp))
                Pill("Another block", false, icon = Icons.Outlined.Replay) { f.start() }
                Pill("Done", false) { f.finished = null }
            }
            t.onBreak -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                PrimaryButton("Start the next block", { f.start() }, Modifier.width(200.dp))
                Pill("End break", false) { f.endBreak() }
            }
            f.running -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (f.paused) PrimaryButton("Resume", { f.resume() }, Modifier.width(140.dp))
                else PrimaryButton("Pause", { f.pause() }, Modifier.width(140.dp))
                RoundAction(Icons.Outlined.Stop, "Stop and log it") { f.stop() }
                RoundAction(Icons.Outlined.Fullscreen, "Focus screen") { f.fullScreen = true }
            }
            else -> Setup(f, edit, add)
        }
    }
}

/** The timer's font: a small button that opens the three to pick from, each drawn in its own font. */
@Composable
private fun FontMenu(f: Focus) {
    var open by remember { mutableStateOf(false) }
    Box {
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(C.surfaceHi).border(1.dp, C.line, CircleShape)
                .clickable(role = Role.Button, onClickLabel = "Choose the timer's font") { open = true },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Outlined.TextFields, contentDescription = "Timer font", tint = C.textMid, modifier = Modifier.size(20.dp)) }
        DropdownMenu(open, { open = false }, containerColor = C.surface, shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, C.line)) {
            Text("Timer font", style = T.label, color = C.textMid, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DigitStyles.forEach { (key, name) -> FontChoice(name, key, f.digits == key) { f.changeDigits(key); open = false } }
            }
        }
    }
}

/** A small round light: on and breathing while the clock runs, dim when it doesn't. */
@Composable
private fun StatusLight(color: Color, lit: Boolean, blink: Boolean) {
    val pulse = if (blink) rememberInfiniteTransition(label = "light").animateFloat(
        0.45f, 1f, infiniteRepeatable(tween(1000), RepeatMode.Reverse), label = "pulse").value else 1f
    Box(Modifier.size(10.dp).clip(CircleShape).background(if (lit) color.copy(alpha = pulse) else C.textLow.copy(alpha = 0.5f)))
}

@Composable
private fun SilenceSwitch(f: Focus) {
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        // Android asks the person once, in its own settings, before an app may turn on Do Not Disturb.
        if (f.silence && !f.canSilence) {
            Text("Allow", style = T.section, color = C.warm,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) {
                    runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
                }.padding(horizontal = 12.dp, vertical = 12.dp))
        }
        Pill("Silence phone", f.silence, icon = Icons.Outlined.DoNotDisturbOn) { f.toggleSilence() }
    }
}

/** Before a block: which project, how long, and Start. The chosen project shows a pencil: tap it again to edit. */
@Composable
private fun Setup(f: Focus, edit: (Project) -> Unit, add: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            f.projects.forEach { p ->
                val on = p.id == f.projectId
                Pill(p.name, on, icon = if (on) Icons.Outlined.Edit else null) { if (on) edit(p) else f.chooseProject(p.id) }
            }
            Pill(if (f.projects.isEmpty()) "Add a project" else "Add", false, icon = Icons.Outlined.Add, onClick = add)
        }
        // On a narrower card (Pixel 7a) Start and the time buttons get tighter, so all four times stay in view.
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val narrow = maxWidth < 420.dp
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0 to "Count up", 25 to "25", 50 to "50", 90 to "90").forEach { (m, label) ->
                        Pill(label, f.blockMin == m, pad = if (narrow) 11.dp else 14.dp) { f.chooseBlock(m) }
                    }
                }
                PrimaryButton("Start", { f.start() }, Modifier.width(if (narrow) 84.dp else 112.dp))
                RoundAction(Icons.Outlined.Fullscreen, "Start on the focus screen") { f.start(); f.fullScreen = true }
            }
        }
    }
}

/** 2h 05m: the numbers in the number font, h and m in the text font. */
@Composable
private fun HoursValue(ms: Long, style: androidx.compose.ui.text.TextStyle, color: Color, digits: String) {
    val m = (ms / 60_000).toInt()
    val unit = T.text.copy(fontSize = style.fontSize * 0.5f / T.digitScale(digits))
    Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = hoursText(ms) }) {
        if (m >= 60) {
            Digits("${m / 60}", style, color)
            Text("h", style = unit, color = C.textMid, modifier = Modifier.padding(start = 2.dp, end = 8.dp))
            Digits("%02d".format(m % 60), style, color)
        } else Digits("$m", style, color)
        Text("m", style = unit, color = C.textMid, modifier = Modifier.padding(start = 2.dp))
    }
}

/** Today, the week as LED columns, hours and money per project, and the latest entries. */
@Composable
private fun HoursCard(f: Focus, modifier: Modifier, sendLog: () -> Unit) {
    val today = f.today()
    val week = f.lastWeek()
    var removed by remember { mutableStateOf<Session?>(null) }
    LaunchedEffect(removed) { if (removed != null) { delay(6000); removed = null } }
    Card(modifier, padding = 20.dp) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text("TODAY", style = statusStyle("clean"), color = C.textMid)
                    Spacer(Modifier.height(6.dp))
                    HoursValue(today.sumOf { it.ms }, T.numL, C.textHi, "clean")
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("7 DAYS", style = statusStyle("clean"), color = C.textMid)
                    Spacer(Modifier.height(6.dp))
                    HoursValue(week.sumOf { it.ms }, T.num, C.textHi, "clean")
                    val money = f.earned(week)
                    if (money > 0) Text(moneyText(money, f.currency), style = T.text.copy(fontFeatureSettings = "tnum"), color = C.accent2)
                }
            }
            WeekBars(f)
            val perProject = week.groupBy { it.name }.map { (name, list) -> Triple(name, list.sumOf { it.ms }, f.earned(list)) }
                .sortedByDescending { it.second }
            if (perProject.isEmpty()) {
                Text("Hours you track show up here, with what they earned.", style = T.text, color = C.textLow)
            }
            perProject.forEach { (name, ms, money) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(name, style = T.text, color = C.textHi, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(hoursText(ms), style = T.text.copy(fontFeatureSettings = "tnum"), color = C.textMid)
                    Text(if (money > 0) moneyText(money, f.currency) else "–", style = T.text.copy(fontFeatureSettings = "tnum"),
                        color = C.textHi, textAlign = TextAlign.End, modifier = Modifier.width(96.dp))
                }
            }
            if (f.sessions.isNotEmpty()) {
                Text("LATEST", style = statusStyle("clean"), color = C.textMid, modifier = Modifier.padding(top = 4.dp))
                val t = DateTimeFormatter.ofPattern("EEE HH:mm")
                f.sessions.take(4).forEach { s ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t.format(Instant.ofEpochMilli(s.start).atZone(ZoneId.systemDefault())), style = T.label, color = C.textLow,
                            modifier = Modifier.width(76.dp))
                        Text(s.name, style = T.text, color = C.textMid, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(hoursText(s.ms), style = T.text.copy(fontFeatureSettings = "tnum"), color = C.textMid)
                        Box(Modifier.size(40.dp).clip(CircleShape).clickable(role = Role.Button) { f.deleteSession(s.id); removed = s },
                            contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.Close, contentDescription = "Remove this entry", tint = C.textLow, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
            removed?.let { s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Removed ${hoursText(s.ms)} on ${s.name}.", style = T.text, color = C.textMid, modifier = Modifier.weight(1f))
                    Text("Undo", style = T.section, color = C.accent, modifier = Modifier.clip(RoundedCornerShape(8.dp))
                        .clickable(role = Role.Button) { f.restoreSession(s); removed = null }.padding(horizontal = 12.dp, vertical = 10.dp))
                }
            }
            if (f.sessions.isNotEmpty()) {
                Pill("Send the log to the PC (CSV)", false, icon = Icons.Outlined.UploadFile, onClick = sendLog)
            }
        }
    }
}

/** The last seven days as stacks of LED blocks, one block per half hour (taller days scale down); today in the accent. */
@Composable
private fun WeekBars(f: Focus) {
    val days = f.daily(7)
    val blocks = 8
    val max = (days.maxOf { it.second }).coerceAtLeast(blocks * 1_800_000L)
    val accent = C.accent
    val dim = C.accent.copy(alpha = 0.45f)
    val off = C.line.copy(alpha = 0.6f)
    Row(Modifier.fillMaxWidth().height(84.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        days.forEachIndexed { i, (d, ms) ->
            val isToday = i == days.lastIndex
            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                Canvas(Modifier.weight(1f).fillMaxWidth().semantics { contentDescription = "${d.dayOfWeek} ${hoursText(ms)}" }) {
                    val gap = 3.dp.toPx()
                    val h = (size.height - gap * (blocks - 1)) / blocks
                    val lit = ms / max.toFloat() * blocks
                    val r = CornerRadius(2.dp.toPx())
                    for (b in 0 until blocks) {
                        val y = size.height - (b + 1) * h - b * gap
                        val fill = (lit - b).coerceIn(0f, 1f)
                        drawRoundRect(off, Offset(0f, y), Size(size.width, h), r)
                        if (fill > 0f) drawRoundRect((if (isToday) accent else dim).copy(alpha = if (isToday) 0.4f + 0.6f * fill else 0.2f + 0.25f * fill),
                            Offset(0f, y), Size(size.width, h), r)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(d.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()), style = T.label,
                    color = if (isToday) C.textHi else C.textLow)
            }
        }
    }
}

@Composable
private fun ProjectEditor(f: Focus, p: Project?, close: () -> Unit) {
    var name by remember { mutableStateOf(p?.name ?: "") }
    var rate by remember { mutableStateOf(p?.rate?.takeIf { it > 0 }?.let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() } ?: "") }
    var cur by remember { mutableStateOf(f.currency) }
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.width(620.dp).clip(shape).background(C.surface).border(1.dp, C.line, shape)
            .clickable(remember { MutableInteractionSource() }, indication = null) {}
            .verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(if (p == null) "New project" else "Edit project", style = T.title, color = C.textHi)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Field("Client or project", name, { name = it }, Modifier.weight(2f))
            Field("Rate per hour", rate, { rate = it.filter { c -> c.isDigit() || c == '.' } }, Modifier.weight(1f), KeyboardType.Decimal)
            Field("Currency", cur, { cur = it.take(4) }, Modifier.width(96.dp))
        }
        Text("Leave the rate empty to track hours only.", style = T.label, color = C.textLow)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            PrimaryButton("Save", {
                f.saveProject(p?.id, name, rate.toDoubleOrNull() ?: 0.0)
                if (cur.isNotBlank()) f.changeCurrency(cur)
                close()
            }, Modifier.width(120.dp), enabled = name.isNotBlank())
            Pill("Cancel", false, onClick = close)
            Spacer(Modifier.weight(1f))
            if (p != null) Text("Remove", style = T.section, color = C.hot, modifier = Modifier.clip(RoundedCornerShape(8.dp))
                .clickable(role = Role.Button) { f.removeProject(p.id); close() }.padding(horizontal = 12.dp, vertical = 12.dp))
        }
    }
}

@Composable
internal fun Field(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier,
                  keyboard: KeyboardType = KeyboardType.Text) {
    val shape = RoundedCornerShape(10.dp)
    Column(modifier) {
        Text(label, style = T.label, color = C.textMid, modifier = Modifier.padding(bottom = 4.dp))
        BasicTextField(value, onChange, singleLine = true, textStyle = T.body.copy(color = C.textHi), cursorBrush = SolidColor(C.accent),
            keyboardOptions = KeyboardOptions(keyboardType = keyboard),
            modifier = Modifier.fillMaxWidth().clip(shape).background(C.tile).border(1.dp, C.line, shape)
                .padding(horizontal = 12.dp, vertical = 12.dp))
    }
}

@Composable
private fun Pill(text: String, on: Boolean, enabled: Boolean = true, icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
                 pad: Dp = 14.dp, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier.heightIn(min = 44.dp).widthIn(min = 44.dp).clip(shape).background(if (on) C.accent.copy(alpha = 0.22f) else C.surfaceHi)
            .border(1.dp, if (on) C.accent else C.line, shape).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = pad),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = if (on) C.textHi else C.textMid, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, style = T.text, color = if (!enabled) C.textLow else if (on) C.textHi else C.textMid, maxLines = 1)
    }
}

@Composable
private fun RoundAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(52.dp).clip(CircleShape).background(C.surfaceHi).border(1.dp, C.line, CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = label, tint = C.textHi) }
}

/** A small running-timer chip for the top bar: tap it to go to Focus. */
@Composable
fun FocusChip(f: Focus, onClick: () -> Unit) {
    if (!f.running) return
    val now = rememberTick()
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.heightIn(min = 36.dp).clip(shape).background(C.accent.copy(alpha = 0.16f)).border(1.dp, C.accent.copy(alpha = 0.5f), shape)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (f.paused) C.warm else C.accent))
        Spacer(Modifier.width(8.dp))
        val block = f.blockMin * 60_000L
        val e = f.elapsed(now)
        Text(timerText(if (block > 0) block - e else e), style = T.text.copy(fontFeatureSettings = "tnum"), color = C.textHi, maxLines = 1)
    }
}

/**
 * The focus view: the time as big as the phone's screen allows, on black. Everything else is one quiet line above it:
 * what you're on, and small Pause, End (hold) and Leave buttons in the corner.
 */
@Composable
fun FocusMode(f: Focus, safe: SafeEdges) {
    val now = rememberTick()
    BackHandler { f.fullScreen = false }
    val t = TimerState(f, now)
    val accent = when { t.onBreak || f.finished != null -> C.accent2; f.paused -> C.warm; else -> C.accent }
    val quiet = Color.White.copy(alpha = 0.7f)
    // Digits this big stay put for hours, so the picture creeps a little every minute to spare the screen.
    val step = if (Dock.config.behavior.burnInShift) (now / 60_000L % 4).toInt() else 0
    val drift = listOf(0 to 0, 4 to 0, 4 to 4, 0 to 4)[step]
    Column(Modifier.fillMaxSize().background(Color.Black).clickable(remember { MutableInteractionSource() }, indication = null) {}
        .padding(safe.padding).padding(start = 12.dp, end = 16.dp, top = 6.dp, bottom = 14.dp).offset(drift.first.dp, drift.second.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                val name = f.finished?.name ?: f.project?.name ?: "Focus"
                Text(if (f.running && !f.paused) name else "${t.word} · $name", style = T.body, color = if (f.paused) C.warm else quiet,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (f.silence && f.canSilence && f.running) {
                    Spacer(Modifier.width(10.dp))
                    Icon(Icons.Outlined.DoNotDisturbOn, contentDescription = "Phone silenced", tint = Color.White.copy(alpha = 0.5f),
                        modifier = Modifier.size(18.dp))
                }
            }
            when {
                f.finished != null -> {
                    CornerButton(null, "Take 5", accent) { f.takeBreak(5) }
                    CornerButton(Icons.Outlined.Replay, "Again", quiet) { f.start() }
                }
                t.onBreak -> CornerButton(Icons.Outlined.PlayArrow, "Next block", accent) { f.start() }
                f.running -> {
                    if (f.paused) CornerButton(Icons.Outlined.PlayArrow, "Resume", accent) { f.resume() }
                    else CornerButton(Icons.Outlined.Pause, "Pause", quiet) { f.pause() }
                    HoldButton(Icons.Outlined.Stop, "End", { f.stop(); f.fullScreen = false }, Modifier.widthIn(min = 96.dp), color = quiet, small = true)
                }
                else -> CornerButton(Icons.Outlined.PlayArrow, "Start", accent) { f.start() }
            }
            CornerButton(Icons.Outlined.FullscreenExit, "Leave", quiet) { f.fullScreen = false }
        }
        BigDigits(f.finished?.let { timerText(it.ms) } ?: timerText(t.shown), f.digits, if (f.paused) C.warm else Color.White,
            Modifier.weight(1f).fillMaxWidth().padding(vertical = 12.dp))
        if (f.running && t.block > 0 || t.onBreak) SegmentBar(t.progress, accent, Modifier.fillMaxWidth().height(6.dp), segments = 60)
    }
}

/** A small outlined button for the focus view's corner. */
@Composable
private fun CornerButton(icon: androidx.compose.ui.graphics.vector.ImageVector?, label: String, color: Color, onClick: () -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Row(
        Modifier.heightIn(min = 48.dp).clip(shape).border(1.dp, color.copy(alpha = color.alpha * 0.4f), shape)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(label, style = T.text, color = color, maxLines = 1)
    }
}

/**
 * The time drawn to fill its space. The size comes from the shape of the digits themselves (every digit measured as an 8,
 * the widest), not from the font's line height, so nothing is wasted above or below and the size never jumps between seconds.
 */
@Composable
private fun BigDigits(text: String, digits: String, color: Color, modifier: Modifier) {
    val style = T.display(100f, digits, FontWeight.Light)
    val face by LocalFontFamilyResolver.current.resolve(style.fontFamily, style.fontWeight ?: FontWeight.Normal)
    val paint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    Canvas(modifier.semantics { contentDescription = "Timer $text" }) {
        // Past an hour the seconds get smaller, so the hours and minutes stay big.
        val long = text.count { it == ':' } == 2
        val parts = if (long) listOf(text.substringBeforeLast(':') to 1f, text.substringAfterLast(':') to 0.42f) else listOf(text to 1f)
        paint.typeface = face as? android.graphics.Typeface
        paint.fontFeatureSettings = "tnum"
        paint.letterSpacing = if (digits == "clean") -0.025f else 0f
        fun eights(s: String) = s.map { if (it.isDigit()) '8' else it }.joinToString("")
        val boxes = parts.map { (s, scale) ->
            paint.textSize = 200f * scale
            android.graphics.Rect().also { paint.getTextBounds(eights(s), 0, s.length, it) }
        }
        val gap = 26f
        val wide = boxes.sumOf { it.width() } + gap * (boxes.size - 1)
        val high = boxes[0].height()
        if (wide <= 0f || high <= 0) return@Canvas
        val k = minOf(size.width / wide, size.height / high)
        var left = (size.width - wide * k) / 2
        val y = (size.height - high * k) / 2 - boxes[0].top * k   // one baseline for both
        drawIntoCanvas { c ->
            parts.forEachIndexed { i, (s, scale) ->
                paint.textSize = 200f * scale * k
                val x = left - boxes[i].left * k
                if (digits == "lcd") {
                    paint.color = color.copy(alpha = 0.06f).toArgb()
                    c.nativeCanvas.drawText(eights(s), x, y, paint)
                }
                paint.color = color.copy(alpha = if (i == 0) 1f else 0.7f).toArgb()
                c.nativeCanvas.drawText(s, x, y, paint)
                left += (boxes[i].width() + gap) * k
            }
        }
    }
}
