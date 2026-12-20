package dev.stringdeck.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import dev.stringdeck.ui.theme.C
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * The assistant's mark: a few very thin, glowing strands that loop around a centre like vibrating strings.
 * [energy] 0..1 makes them swing wider and faster (the mic level while listening); [busy] keeps them lively while
 * the assistant thinks or speaks. [fps] caps the redraw rate: the small orb in the top bar stays cheap.
 */
@Composable
fun StringOrb(
    modifier: Modifier, energy: Float = 0f, busy: Boolean = false, strands: Int = 5, fps: Int = 60,
    colors: List<Color>? = null, seed: Int = 0,
) {
    var time by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(fps) {
        var last = 0L
        val step = 1000L / fps.coerceIn(1, 60)
        while (true) withFrameMillis { now ->
            if (now - last >= step) { time = now / 1000f; last = now }
        }
    }
    val e by animateFloatAsState(energy.coerceIn(0f, 1f), tween(120), label = "energy")
    val lively by animateFloatAsState(if (busy) 1f else 0f, tween(600), label = "busy")
    val a = colors?.getOrNull(0) ?: C.accent
    val b = colors?.getOrNull(1) ?: C.accent2
    // seed 0 is the assistant's own orb; any other seed weaves the strands differently (the string wallpaper).
    val weave = remember(seed, strands) {
        if (seed == 0) null else java.util.Random(seed.toLong()).let { r -> List(strands) { intArrayOf(2 + r.nextInt(5), r.nextInt(100)) } }
    }
    Canvas(modifier) {
        val small = size.minDimension < 80.dp.toPx()
        val r0 = size.minDimension / 2f * 0.80f
        val c = Offset(size.width / 2f, size.height / 2f)
        val thin = (if (small) 1.1f else 1.3f).dp.toPx()
        val amp = 0.06f + 0.05f * lively + 0.16f * e
        val speed = 0.30f + 0.45f * lively + 1.2f * e
        val brush = Brush.sweepGradient(listOf(a, b, a, b, a), c)
        for (i in 0 until strands) {
            val k = i.toFloat() / strands
            val phase = k * 2f * PI.toFloat()
            // Each string has its own wave count, squash and tilt, so they cross like woven threads.
            val lobes = weave?.get(i)?.get(0) ?: intArrayOf(3, 2, 4, 3, 5, 2)[i % 6]
            val squash = weave?.get(i)?.get(1)?.let { 0.55f + 0.45f * it / 100f } ?: (0.62f + 0.38f * ((i * 7 % strands).toFloat() / strands))
            val path = Path()
            val n = 160
            for (j in 0..n) {
                val th = j.toFloat() / n * 2f * PI.toFloat()
                val w = sin(lobes * th + time * speed * (0.8f + 0.4f * k) + phase) * 0.65f +
                    sin((lobes + 2) * th - time * speed * (0.6f + 0.5f * k) + phase * 1.7f) * 0.35f
                val rr = r0 * (0.90f + amp * w)
                val x = rr * cos(th)
                val y = rr * sin(th) * squash
                if (j == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            val tilt = i * (180f / strands) + time * 5f * (if (i % 2 == 0) 1 else -1)
            rotate(degrees = tilt % 360f, pivot = c) {
                translate(c.x, c.y) {
                    // A faint glow, then the bright core of the string.
                    if (!small) drawPath(path, brush, alpha = 0.07f + 0.10f * e, style = Stroke(width = thin * 5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    drawPath(path, brush, alpha = 0.18f + 0.12f * e, style = Stroke(width = thin * 2.4f, cap = StrokeCap.Round))
                    drawPath(path, brush, alpha = 0.9f, style = Stroke(width = thin, cap = StrokeCap.Round))
                }
            }
        }
    }
}
