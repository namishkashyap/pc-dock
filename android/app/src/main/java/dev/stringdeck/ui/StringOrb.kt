package dev.stringdeck.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import kotlin.math.exp
import kotlin.math.sin

/**
 * How far the strings have moved. The waves' phase is added up frame by frame, so a change of speed (a voice
 * getting louder) bends the motion smoothly instead of jumping it; energy rises quickly and settles slowly.
 */
internal class StringMotion {
    var phase = 0f; var spin = 0f; var energy = 0f; var lively = 0f

    fun advance(dt: Float, target: Float, busy: Float, speed: Float) {
        val tau = if (target > energy) 0.22f else 0.75f
        energy += (target - energy) * (1f - exp(-dt / tau))
        lively += (busy - lively) * (1f - exp(-dt / 0.9f))
        phase += dt * (0.30f + 0.25f * lively + 0.45f * energy) * speed
        spin += dt * speed * (1f + 0.4f * lively)
    }
}

/** Runs [m] every frame and returns a counter that changes at most [fps] times a second, for the canvas to redraw on. */
@Composable
internal fun rememberStringClock(m: StringMotion, fps: Int, energy: Float, busy: Boolean, speed: Float): Int {
    val target by rememberUpdatedState(energy.coerceIn(0f, 1f))
    val busyNow by rememberUpdatedState(busy)
    val speedNow by rememberUpdatedState(speed)
    val tick = remember { mutableIntStateOf(0) }
    LaunchedEffect(fps) {
        val step = 1000L / fps.coerceIn(1, 60)
        var prev = -1L
        var last = 0L
        while (true) withFrameMillis { now ->
            if (prev < 0) prev = now
            m.advance(((now - prev) / 1000f).coerceIn(0f, 0.1f), target, if (busyNow) 1f else 0f, speedNow)
            prev = now
            if (now - last >= step) { tick.intValue++; last = now }
        }
    }
    return tick.intValue
}

/**
 * The assistant's mark: a few very thin, glowing strands that loop around a centre like vibrating strings.
 * [energy] 0..1 makes them swing wider (the mic level while listening); [busy] keeps them lively while the
 * assistant thinks or speaks. [fps] caps the redraw rate: the small orb in the top bar stays cheap.
 * [glow] 0..2 scales the soft light around each string; [speed] scales how fast they move.
 */
@Composable
fun StringOrb(
    modifier: Modifier, energy: Float = 0f, busy: Boolean = false, strands: Int = 5, fps: Int = 60,
    colors: List<Color>? = null, seed: Int = 0, glow: Float = 1f, speed: Float = 1f,
) {
    val m = remember { StringMotion() }
    val tick = rememberStringClock(m, fps, energy, busy, speed)
    val cols = colors?.takeIf { it.size >= 2 } ?: listOf(C.accent, C.accent2)
    // seed 0 is the assistant's own orb; any other seed weaves the strands differently (the string wallpaper).
    val weave = remember(seed, strands) {
        if (seed == 0) null else java.util.Random(seed.toLong()).let { r -> List(strands) { intArrayOf(2 + r.nextInt(5), r.nextInt(100)) } }
    }
    Canvas(modifier) {
        tick // redraw when the clock ticks
        val small = size.minDimension < 80.dp.toPx()
        val r0 = size.minDimension / 2f * 0.80f
        val c = Offset(size.width / 2f, size.height / 2f)
        val thin = (if (small) 1.1f else 1.3f).dp.toPx()
        val e = m.energy
        val amp = 0.06f + 0.05f * m.lively + 0.13f * e
        val brush = Brush.sweepGradient(cols + cols + cols.first(), c)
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
                val w = sin(lobes * th + m.phase * (0.8f + 0.4f * k) + phase) * 0.65f +
                    sin((lobes + 2) * th - m.phase * (0.6f + 0.5f * k) + phase * 1.7f) * 0.35f
                val rr = r0 * (0.90f + amp * w)
                val x = rr * cos(th)
                val y = rr * sin(th) * squash
                if (j == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            val tilt = i * (180f / strands) + m.spin * 5f * (if (i % 2 == 0) 1 else -1)
            rotate(degrees = tilt % 360f, pivot = c) {
                translate(c.x, c.y) {
                    // A faint glow, then the bright core of the string.
                    if (!small && glow > 0f) drawPath(path, brush, alpha = ((0.07f + 0.10f * e) * glow).coerceAtMost(0.5f),
                        style = Stroke(width = thin * (3f + 2f * glow), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    drawPath(path, brush, alpha = (0.18f + 0.12f * e) * (0.4f + 0.6f * glow.coerceAtMost(1.5f)),
                        style = Stroke(width = thin * 2.4f, cap = StrokeCap.Round))
                    drawPath(path, brush, alpha = 0.9f, style = Stroke(width = thin, cap = StrokeCap.Round))
                }
            }
        }
    }
}
