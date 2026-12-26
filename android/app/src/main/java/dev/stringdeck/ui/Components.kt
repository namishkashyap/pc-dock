package dev.stringdeck.ui

import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.S
import dev.stringdeck.ui.theme.T
import kotlinx.coroutines.launch

val shape get() = RoundedCornerShape(S.radius)

internal fun tap(view: android.view.View) = view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)

/** Fluent card: tile fill with a 1 dp stroke (Windows outlines with strokes rather than key shadows). */
@Composable
fun Card(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, padding: Dp = 16.dp, content: @Composable ColumnScope.() -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val view = LocalView.current
    val fill by animateColorAsState(if (pressed) C.pressed else C.card, tween(120), label = "card")
    val edge = C.line
    Column(
        modifier
            .clip(shape)
            .background(fill)
            .then(if (C.aurora) Modifier.background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.035f), Color.Transparent))) else Modifier)
            .border(1.dp, if (C.aurora) edge.copy(alpha = 0.7f) else edge, shape)
            .then(if (onClick != null) Modifier.clickable(interaction, null, role = Role.Button) { tap(view); onClick() } else Modifier)
            .padding(padding),
        content = content,
    )
}

/** Pill meter. On the aurora look it fills with a gradient into the second accent, with a soft glow at its tip. */
@Composable
fun Meter(fraction: Float, modifier: Modifier = Modifier, color: Color = C.accent) {
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(300, easing = FastOutSlowInEasing), label = "meter")
    val track = C.line
    val aurora = C.aurora
    val end = if (color == C.accent) C.accent2 else color
    Canvas(modifier.fillMaxWidth().height(if (aurora) 8.dp else 4.dp)) {
        val h = if (aurora) 6.dp.toPx() else size.height
        val top = (size.height - h) / 2
        val r = androidx.compose.ui.geometry.CornerRadius(h / 2)
        drawRoundRect(track, Offset(0f, top), Size(size.width, h), r)
        val w = size.width * f
        if (w < 1f) return@Canvas
        if (aurora) {
            val brush = Brush.horizontalGradient(listOf(color, end), startX = 0f, endX = size.width)
            drawRoundRect(brush, Offset(0f, top - 1.dp.toPx()), Size(w, h + 2.dp.toPx()), r, alpha = 0.25f)
            drawRoundRect(brush, Offset(0f, top), Size(w, h), r)
        } else {
            drawRoundRect(color, Offset(0f, top), Size(w, h), r)
        }
    }
}

/** Last [capacity] samples, newest on the right, with a soft area under the line. */
@Composable
fun Sparkline(
    values: List<Float>,
    modifier: Modifier = Modifier,
    color: Color = C.accent,
    capacity: Int = 90,
    fixedRange: ClosedFloatingPointRange<Float>? = null,
    minSpan: Float = 10f,
) {
    val baseColor = C.line
    val aurora = C.aurora
    val end = if (color == C.accent) C.accent2 else color
    Canvas(modifier) {
        val base = size.height - 0.5f
        if (aurora) {
            // A faint dotted scale at 25, 50 and 75 %: reads as an instrument, not decoration.
            val dash = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 6.dp.toPx()))
            for (q in 1..3) {
                val y = size.height * q / 4f
                drawLine(baseColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f, pathEffect = dash)
            }
        }
        drawLine(baseColor, Offset(0f, base), Offset(size.width, base), strokeWidth = 1f)
        if (values.size < 2) return@Canvas
        val mid = (values.min() + values.max()) / 2
        val span = maxOf(values.max() - values.min() + 4f, minSpan)
        val lo = fixedRange?.start ?: (mid - span / 2)
        val hi = fixedRange?.endInclusive ?: (mid + span / 2)
        val range = (hi - lo).coerceAtLeast(1f)
        val step = size.width / (capacity - 1)
        val pad = 6.dp.toPx()
        fun x(i: Int) = size.width - (values.size - 1 - i) * step
        fun y(v: Float) = pad + (size.height - 2 * pad) * (1f - ((v - lo) / range).coerceIn(0f, 1f))
        val line = Path()
        values.forEachIndexed { i, v -> if (i == 0) line.moveTo(x(i), y(v)) else line.lineTo(x(i), y(v)) }
        val area = Path().apply {
            addPath(line)
            lineTo(x(values.lastIndex), size.height)
            lineTo(x(0), size.height)
            close()
        }
        val tip = Offset(x(values.lastIndex), y(values.last()))
        if (!aurora) {
            drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = 0.22f), color.copy(alpha = 0f))))
            drawPath(line, color, style = Stroke(width = 2.dp.toPx(), join = StrokeJoin.Round, cap = StrokeCap.Round))
            drawCircle(color, radius = 3.5.dp.toPx(), center = tip)
            return@Canvas
        }
        // Futuristic: a gradient line with a glow under it, a deep fade below, and a lit tip.
        val stroke = Brush.horizontalGradient(listOf(color, end), startX = x(0), endX = size.width)
        drawPath(area, Brush.verticalGradient(listOf(end.copy(alpha = 0.10f), color.copy(alpha = 0.26f), color.copy(alpha = 0f)),
            startY = 0f, endY = size.height))
        drawPath(line, stroke, alpha = 0.16f, style = Stroke(width = 10.dp.toPx(), join = StrokeJoin.Round, cap = StrokeCap.Round))
        drawPath(line, stroke, alpha = 0.30f, style = Stroke(width = 5.dp.toPx(), join = StrokeJoin.Round, cap = StrokeCap.Round))
        drawPath(line, stroke, style = Stroke(width = 2.dp.toPx(), join = StrokeJoin.Round, cap = StrokeCap.Round))
        drawLine(end.copy(alpha = 0.35f), Offset(tip.x, tip.y), Offset(tip.x, size.height), strokeWidth = 1.dp.toPx(),
            pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())))
        drawCircle(end.copy(alpha = 0.25f), radius = 9.dp.toPx(), center = tip)
        drawCircle(end, radius = 4.dp.toPx(), center = tip)
        drawCircle(Color.White, radius = 1.6.dp.toPx(), center = tip)
    }
}

/**
 * Fluent button. [toggled] uses the accent fill (Fluent: brand colour marks selected states).
 * [stacked] puts the icon above a short label for narrow buttons.
 */
@Composable
fun ActionTile(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    toggled: Boolean = false,
    enabled: Boolean = true,
    stacked: Boolean = false,
    /** Its colour while on, when "on" is a warning (a muted mic). The label is then white. */
    alert: Color? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val view = LocalView.current
    val fill by animateColorAsState(
        when {
            toggled -> (alert ?: C.accent).let { if (pressed) it.copy(alpha = 0.85f) else it }
            pressed -> C.pressed
            else -> C.card
        }, tween(120), label = "tile",
    )
    val tint = when {
        !enabled -> C.textLow
        toggled -> if (alert != null) Color.White else C.onAccent
        else -> C.textHi
    }
    val base = modifier
        .heightIn(min = if (stacked && !S.short) S.tileHeight else 52.dp)
        .clip(shape)
        .background(fill)
        .then(if (!toggled) Modifier.border(1.dp, C.line, shape) else Modifier)
        .clickable(interaction, indication = null, enabled = enabled, role = Role.Button) { tap(view); onClick() }
    if (stacked) {
        Column(base.padding(horizontal = if (S.short) 4.dp else 8.dp, vertical = if (S.short) 4.dp else 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(if (S.short) 22.dp else 24.dp))
            Spacer(Modifier.height(if (S.short) 2.dp else 4.dp))
            Text(label, style = T.label, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    } else {
        Row(base.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(label, style = T.text, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The one primary action on a screen: accent fill. */
@Composable
fun PrimaryButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val view = LocalView.current
    Box(
        modifier.heightIn(min = 52.dp).clip(shape)
            .background(if (!enabled) C.tile else if (pressed) C.accent.copy(alpha = 0.85f) else C.accent)
            .then(if (!enabled) Modifier.border(1.dp, C.line, shape) else Modifier)
            .clickable(interaction, null, enabled = enabled, role = Role.Button) { tap(view); onClick() },
        contentAlignment = Alignment.Center,
    ) { Text(label, style = T.section, color = if (enabled) C.onAccent else C.textLow) }
}

/** Destructive action: press and hold for 900 ms. Letting go early cancels. [small] is a one-line pill for a corner of the screen. */
@Composable
fun HoldButton(
    icon: ImageVector,
    label: String,
    onConfirmed: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = C.hot,
    stacked: Boolean = false,
    small: Boolean = false,
) {
    val shape = if (small) RoundedCornerShape(24.dp) else shape
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val confirm by rememberUpdatedState(onConfirmed)
    Box(
        modifier
            .heightIn(min = if (small) 48.dp else if (stacked) 44.dp else 56.dp)
            .clip(shape)
            .background(if (small) Color.Transparent else C.tile)
            .border(1.dp, color.copy(alpha = if (small) 0.3f else 0.6f), shape)
            .drawBehind { drawRect(color.copy(alpha = 0.25f), size = Size(size.width * progress.value, size.height)) }
            .semantics(mergeDescendants = true) {
                role = Role.Button
                onClick(label) { confirm(); true }
            }
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    val job = scope.launch {
                        progress.snapTo(0f)
                        progress.animateTo(1f, tween(900, easing = LinearEasing))
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        confirm()
                        progress.snapTo(0f)
                    }
                    tryAwaitRelease()
                    if (job.isActive) {
                        job.cancel()
                        scope.launch { progress.animateTo(0f, tween(150)) }
                    }
                })
            },
        contentAlignment = if (stacked || small) Alignment.Center else Alignment.CenterStart,
    ) {
        if (stacked) Column(Modifier.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(24.dp))
            Spacer(Modifier.height(4.dp))
            Text(if (progress.value > 0.02f) "Hold…" else label, style = T.label, color = C.textHi, maxLines = 1)
        } else if (small) Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (progress.value > 0.02f) "Hold…" else label, style = T.text, color = color, maxLines = 1)
        } else Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Column {
                Text(label, style = T.text, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (progress.value > 0.02f) "Keep holding…" else "Hold to confirm", style = T.label, color = C.textLow, maxLines = 1)
            }
        }
    }
}

/** Fluent slider: 4 dp track, round thumb with an accent centre that grows while you hold it. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun DockSlider(value: Float, onChange: (Float) -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val interaction = remember { MutableInteractionSource() }
    val dragged by interaction.collectIsDraggedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val inner by animateFloatAsState(if (dragged || pressed) 0.72f else 0.55f, tween(120), label = "thumb")
    val accent = if (enabled) C.accent else C.textLow
    val ring = C.tile
    val stroke = C.line
    val track = C.line
    Slider(
        value = value,
        onValueChange = onChange,
        onValueChangeFinished = onDone,
        valueRange = 0f..100f,
        enabled = enabled,
        interactionSource = interaction,
        modifier = modifier.height(44.dp).pointerInput(enabled) {
            if (enabled) awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                SliderTouch.held = true
                try {
                    while (awaitPointerEvent(PointerEventPass.Final).changes.any { it.pressed }) Unit
                } finally {
                    SliderTouch.held = false
                }
            }
        },
        thumb = {
            Canvas(Modifier.size(22.dp)) {
                drawCircle(stroke, radius = size.minDimension / 2)
                drawCircle(ring, radius = size.minDimension / 2 - 1.dp.toPx())
                drawCircle(accent, radius = size.minDimension / 2 * inner)
            }
        },
        track = { state ->
            val f = ((state.value - state.valueRange.start) / (state.valueRange.endInclusive - state.valueRange.start)).coerceIn(0f, 1f)
            Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                val r = androidx.compose.ui.geometry.CornerRadius(size.height / 2)
                drawRoundRect(track, cornerRadius = r)
                drawRoundRect(accent, size = Size(size.width * f, size.height), cornerRadius = r)
            }
        },
    )
}

/** Fluent "Body strong" group header. */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = T.section, color = C.textHi, modifier = modifier.padding(bottom = 8.dp))
}

/**
 * Stacks children in a box that fills the dock's background: solid, a gentle vertical gradient, or the aurora:
 * the first accent glowing from the top left, the second from the bottom right, over the base colour.
 */
@Composable
fun DockBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val look = dev.stringdeck.ui.theme.Dock.config.look
    val g = look.gradientTo
    val bg = C.bg
    val a1 = C.accent
    val a2 = C.accent2
    val m = when {
        look.aurora -> modifier.background(bg).drawBehind {
            val r = size.maxDimension
            drawRect(Brush.radialGradient(listOf(a1.copy(alpha = 0.30f), a1.copy(alpha = 0.08f), Color.Transparent),
                center = Offset(size.width * 0.12f, -size.height * 0.15f), radius = r * 0.62f))
            drawRect(Brush.radialGradient(listOf(a2.copy(alpha = 0.20f), a2.copy(alpha = 0.05f), Color.Transparent),
                center = Offset(size.width * 0.95f, size.height * 1.1f), radius = r * 0.55f))
            drawRect(Brush.radialGradient(listOf(lerpColor(a1, a2, 0.5f).copy(alpha = 0.07f), Color.Transparent),
                center = Offset(size.width * 0.55f, size.height * 0.5f), radius = r * 0.4f))
        }
        g != null -> modifier.background(Brush.verticalGradient(listOf(bg, g)))
        else -> modifier.background(bg)
    }
    Box(m, content = content)
}

fun lerpColor(a: Color, b: Color, t: Float) = Color(
    red = a.red + (b.red - a.red) * t, green = a.green + (b.green - a.green) * t, blue = a.blue + (b.blue - a.blue) * t, alpha = 1f)
