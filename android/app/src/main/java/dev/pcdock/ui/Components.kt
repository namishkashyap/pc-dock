package dev.pcdock.ui

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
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
import androidx.compose.ui.unit.dp
import dev.pcdock.ui.theme.C
import dev.pcdock.ui.theme.T
import kotlinx.coroutines.launch

val TileShape = RoundedCornerShape(12.dp)

/** Thin horizontal meter. */
@Composable
fun Meter(fraction: Float, modifier: Modifier = Modifier, color: Color = C.textMid) {
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(300, easing = FastOutSlowInEasing), label = "meter")
    Box(modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(C.surfaceHi)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(f).background(color))
    }
}

/** Last [capacity] samples, newest on the right. */
@Composable
fun Sparkline(
    values: List<Float>,
    modifier: Modifier = Modifier,
    lineColor: Color = C.textMid,
    dotColor: Color = C.textHi,
    capacity: Int = 90,
    fixedRange: ClosedFloatingPointRange<Float>? = null,
    minSpan: Float = 10f,
) {
    Canvas(modifier) {
        val base = size.height - 0.5f
        drawLine(C.line, Offset(0f, base), Offset(size.width, base), strokeWidth = 1f)
        if (values.size < 2) return@Canvas
        // Auto range never narrower than minSpan, so small wobbles stay small.
        val mid = (values.min() + values.max()) / 2
        val span = maxOf(values.max() - values.min() + 4f, minSpan)
        val lo = fixedRange?.start ?: (mid - span / 2)
        val hi = fixedRange?.endInclusive ?: (mid + span / 2)
        val range = (hi - lo).coerceAtLeast(1f)
        val step = size.width / (capacity - 1)
        val pad = 4.dp.toPx()
        fun x(i: Int) = size.width - (values.size - 1 - i) * step
        fun y(v: Float) = pad + (size.height - 2 * pad) * (1f - (v - lo) / range)
        val path = Path()
        values.forEachIndexed { i, v -> if (i == 0) path.moveTo(x(i), y(v)) else path.lineTo(x(i), y(v)) }
        drawPath(path, lineColor, style = Stroke(width = 1.5.dp.toPx(), join = StrokeJoin.Round))
        drawCircle(dotColor, radius = 3.dp.toPx(), center = Offset(x(values.lastIndex), y(values.last())))
    }
}

/** A tappable tile: icon + label, 56 dp tall. */
@Composable
fun ActionTile(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    stacked: Boolean = false, // icon above a small label, for narrow tiles
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val view = LocalView.current
    val tint = if (enabled) C.textHi else C.textLow
    val base = modifier
        .heightIn(min = if (stacked) 64.dp else 56.dp)
        .clip(TileShape)
        .background(if (pressed) C.line else C.surfaceHi)
        .then(if (selected) Modifier.border(1.dp, C.accent, TileShape) else Modifier)
        .clickable(interaction, indication = null, enabled = enabled, role = Role.Button) {
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            onClick()
        }
    if (stacked) {
        Column(base.padding(horizontal = 8.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
            Spacer(Modifier.height(4.dp))
            Text(label, style = T.label, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    } else {
        Row(base.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(12.dp))
            Text(label, style = T.text, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Destructive action: press and hold for 900 ms. Letting go early cancels. */
@Composable
fun HoldButton(
    icon: ImageVector,
    label: String,
    onConfirmed: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = C.hot,
) {
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val confirm by rememberUpdatedState(onConfirmed)
    Box(
        modifier
            .heightIn(min = 56.dp)
            .clip(TileShape)
            .border(1.dp, color.copy(alpha = 0.55f), TileShape)
            .drawBehind {
                drawRect(color.copy(alpha = 0.22f), size = Size(size.width * progress.value, size.height))
            }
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
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(12.dp))
            Column {
                Text(label, style = T.text, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (progress.value > 0.02f) "Keep holding…" else "Hold to confirm", style = T.label, color = C.textLow, maxLines = 1)
            }
        }
    }
}

@Composable
fun DockSlider(value: Float, onChange: (Float) -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Slider(
        value = value,
        onValueChange = onChange,
        onValueChangeFinished = onDone,
        valueRange = 0f..100f,
        enabled = enabled,
        modifier = modifier.height(48.dp),
        colors = SliderDefaults.colors(
            thumbColor = C.textHi,
            activeTrackColor = C.accent,
            inactiveTrackColor = C.surfaceHi,
            disabledThumbColor = C.textLow,
            disabledActiveTrackColor = C.line,
            disabledInactiveTrackColor = C.surfaceHi,
        ),
    )
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = T.section, color = C.textMid, modifier = modifier.padding(bottom = 8.dp))
}
