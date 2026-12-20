package dev.stringdeck.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.stringdeck.ui.theme.C
import kotlin.math.PI
import kotlin.math.sin

/** Two string colours. The first set follows the deck's own accent colours. */
class StringPalette(val name: String, private val a: Color?, private val b: Color?) {
    val first: Color get() = a ?: C.accent
    val second: Color get() = b ?: C.accent2
}

val StringPalettes = listOf(
    StringPalette("Deck", null, null),
    StringPalette("Ember", Color(0xFFFF8A4C), Color(0xFFFF4D8D)),
    StringPalette("Aurora", Color(0xFF34D399), Color(0xFFA78BFA)),
    StringPalette("Ice", Color(0xFF7DD3FC), Color(0xFFF0F9FF)),
    StringPalette("Gold", Color(0xFFFCD34D), Color(0xFFF97316)),
    StringPalette("Rose", Color(0xFFF9A8D4), Color(0xFFC084FC)),
    StringPalette("Silver", Color(0xFFF5F5F5), Color(0xFF94A3B8)),
)

/** What the strings sit on. null = the deck's own background shows through. */
val StringBackgrounds: List<Pair<String, Color?>> = listOf(
    "Deck" to null,
    "Black" to Color(0xFF000000),
    "Ink" to Color(0xFF0B1020),
    "Navy" to Color(0xFF0A1A3A),
    "Plum" to Color(0xFF1C0A2E),
    "Forest" to Color(0xFF051E17),
    "Wine" to Color(0xFF26070F),
    "Slate" to Color(0xFF1B1F27),
)

/**
 * The string wallpaper. [seed] picks the pattern: 0 is the original single orb; any other seed makes its own
 * arrangement (one orb placed somewhere, a big and a small orb, or long strings flowing across the screen).
 */
@Composable
fun StringWallpaper(seed: Int, palette: Int, background: Int, modifier: Modifier) {
    val p = StringPalettes.getOrElse(palette) { StringPalettes[0] }
    val colors = listOf(p.first, p.second)
    val bg = StringBackgrounds.getOrNull(background)?.second
    val r = remember(seed) { java.util.Random(seed.toLong()) }
    val style = remember(seed) { if (seed == 0) 0 else r.nextInt(3) }
    BoxWithConstraints(modifier) {
        if (bg != null) Box(Modifier.fillMaxSize().background(bg))
        when (style) {
            1 -> {
                // A big orb and a smaller one, each woven differently.
                val big = remember(seed) { floatArrayOf(0.28f + r.nextFloat() * 0.14f, 0.5f + (r.nextFloat() - 0.5f) * 0.2f) }
                val small = remember(seed) { floatArrayOf(0.68f + r.nextFloat() * 0.16f, 0.45f + r.nextFloat() * 0.25f) }
                Glow(colors[0], big[0], big[1])
                PlacedOrb(maxWidth, maxHeight, big[0], big[1], minOf(maxHeight * 0.9f, maxWidth * 0.5f), colors, seed, 6)
                PlacedOrb(maxWidth, maxHeight, small[0], small[1], minOf(maxHeight * 0.45f, maxWidth * 0.26f), colors.reversed(), seed + 1, 4)
            }
            2 -> Waves(seed, colors, Modifier.fillMaxSize())
            else -> {
                // One orb: in the middle for the original look, otherwise a little to one side and its own size.
                val at = remember(seed) {
                    if (seed == 0) floatArrayOf(0.5f, 0.5f, 0.95f, 6f)
                    else floatArrayOf(listOf(0.35f, 0.5f, 0.65f)[r.nextInt(3)], 0.45f + r.nextFloat() * 0.1f, 0.8f + r.nextFloat() * 0.3f, (4 + r.nextInt(5)).toFloat())
                }
                Glow(colors[0], at[0], at[1])
                PlacedOrb(maxWidth, maxHeight, at[0], at[1], minOf(maxHeight * at[2], maxWidth * 0.6f), colors, seed, at[3].toInt())
            }
        }
    }
}

@Composable
private fun PlacedOrb(w: Dp, h: Dp, cx: Float, cy: Float, d: Dp, colors: List<Color>, seed: Int, strands: Int) {
    StringOrb(
        Modifier.offset(w * cx - d / 2, h * cy - d / 2).size(d).alpha(0.8f),
        energy = 0.15f, busy = false, strands = strands, fps = 30, colors = colors, seed = seed,
    )
}

/** A soft light of the strings' colour behind them, so a plain background doesn't look flat. */
@Composable
private fun Glow(color: Color, cx: Float, cy: Float) {
    Canvas(Modifier.fillMaxSize()) {
        val c = Offset(size.width * cx, size.height * cy)
        drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.10f), Color.Transparent), c, size.minDimension * 0.75f),
            radius = size.minDimension * 0.75f, center = c)
    }
}

/** Long strings across the whole screen, each a slow sum of two waves. */
@Composable
private fun Waves(seed: Int, colors: List<Color>, modifier: Modifier) {
    val lines = remember(seed) {
        val r = java.util.Random(seed.toLong() * 31 + 7)
        val n = 5 + r.nextInt(5)
        val centre = 0.35f + r.nextFloat() * 0.3f
        val spread = 0.12f + r.nextFloat() * 0.18f
        List(n) { i ->
            val k = if (n == 1) 0.5f else i.toFloat() / (n - 1)
            floatArrayOf(
                centre + (k - 0.5f) * spread * 2f,     // where it sits
                0.05f + r.nextFloat() * 0.12f,         // how far it swings
                0.6f + r.nextFloat() * 1.6f,           // waves across the screen
                1.5f + r.nextFloat() * 2.5f,           // the second, finer wave
                (r.nextFloat() - 0.5f) * 0.5f,         // speed and direction
                r.nextFloat() * 2f * PI.toFloat(),     // phase
            )
        }
    }
    var time by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) withFrameMillis { now -> if (now - last >= 33) { time = now / 1000f; last = now } }
    }
    Canvas(modifier) {
        val thin = 1.3.dp.toPx()
        val brush = Brush.linearGradient(listOf(colors[0], colors[1], colors[0]), Offset.Zero, Offset(size.width, size.height))
        drawCircle(Brush.radialGradient(listOf(colors[0].copy(alpha = 0.08f), Color.Transparent),
            Offset(size.width / 2, size.height / 2), size.width * 0.6f), radius = size.width * 0.6f, center = Offset(size.width / 2, size.height / 2))
        for (l in lines) {
            val path = Path()
            val steps = 120
            for (j in 0..steps) {
                val x = j.toFloat() / steps
                val t = time * l[4]
                val y = l[0] + l[1] * (0.7f * sin(2f * PI.toFloat() * l[2] * x + l[5] + t) +
                    0.3f * sin(2f * PI.toFloat() * l[3] * x - l[5] * 1.3f - t * 1.4f))
                val px = x * size.width
                val py = y * size.height
                if (j == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            drawPath(path, brush, alpha = 0.06f, style = Stroke(width = thin * 6f, cap = StrokeCap.Round))
            drawPath(path, brush, alpha = 0.16f, style = Stroke(width = thin * 2.4f, cap = StrokeCap.Round))
            drawPath(path, brush, alpha = 0.8f, style = Stroke(width = thin, cap = StrokeCap.Round))
        }
    }
}
