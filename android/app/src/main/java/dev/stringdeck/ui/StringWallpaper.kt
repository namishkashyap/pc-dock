package dev.stringdeck.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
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
import dev.stringdeck.data.Ambient
import dev.stringdeck.ui.theme.C
import kotlin.math.PI
import kotlin.math.sin

/** Two string colours. The first set follows the deck's own accent colours. */
class StringPalette(val name: String, private val a: Color?, private val b: Color?) {
    val first: Color get() = a ?: C.accent
    val second: Color get() = b ?: C.accent2
}

/** The colours of palette [index]: a built-in pair, or (100 + i) a gradient made on the phone. */
fun stringColors(a: Ambient, index: Int = a.stringPalette): List<Color> =
    if (index >= 100) a.gradients.getOrNull(index - 100)?.map { Color(it) } ?: listOf(C.accent, C.accent2)
    else StringPalettes.getOrElse(index) { StringPalettes[0] }.let { listOf(it.first, it.second) }

/** A touch on the wallpaper plucks the strings: they swing wider for a moment, then settle. */
object StringTouch {
    var plucks by mutableIntStateOf(0)
    fun pluck() { plucks++ }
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
 * The string wallpaper. The seed picks the arrangement (0 is the original single orb); the page's settings pick
 * the pattern (one orb, a big and a small orb, or long strings across the screen), how many strings, their glow,
 * speed and colours, and where they sit (dragged while customising).
 */
@Composable
fun StringWallpaper(a: Ambient, modifier: Modifier) {
    val seed = a.stringSeed
    val colors = stringColors(a)
    val bg = StringBackgrounds.getOrNull(a.stringBackground)?.second
    val r = remember(seed) { java.util.Random(seed.toLong()) }
    val seeded = remember(seed) { if (seed == 0) 0 else r.nextInt(3) }
    val style = if (a.stringStyle in 0..2) a.stringStyle else seeded
    val count = a.stringCount
    // A pluck: up quickly, back down slowly.
    val kick = remember { Animatable(0f) }
    LaunchedEffect(StringTouch.plucks) {
        if (StringTouch.plucks > 0) {
            kick.animateTo(1f, tween(220, easing = FastOutSlowInEasing))
            kick.animateTo(0f, tween(1800, easing = FastOutSlowInEasing))
        }
    }
    val energy = 0.15f + 0.55f * kick.value
    BoxWithConstraints(modifier) {
        if (bg != null) Box(Modifier.fillMaxSize().background(bg))
        val w = maxWidth
        val h = maxHeight
        Box(Modifier.fillMaxSize().offset(w * a.stringX, h * a.stringY)) {
            when (style) {
                1 -> {
                    // A big orb and a smaller one, each woven differently.
                    val big = remember(seed) { floatArrayOf(0.28f + r.nextFloat() * 0.14f, 0.5f + (r.nextFloat() - 0.5f) * 0.2f) }
                    val small = remember(seed) { floatArrayOf(0.68f + r.nextFloat() * 0.16f, 0.45f + r.nextFloat() * 0.25f) }
                    Glow(colors[0], big[0], big[1], a.stringGlow)
                    PlacedOrb(w, h, big[0], big[1], minOf(h * 0.9f, w * 0.5f), colors, seed,
                        if (count > 0) count else 6, a, energy)
                    PlacedOrb(w, h, small[0], small[1], minOf(h * 0.45f, w * 0.26f), colors.reversed(), seed + 1,
                        if (count > 0) (count * 2 / 3).coerceAtLeast(2) else 4, a, energy)
                }
                2 -> Waves(seed, colors, count, a.stringGlow, a.stringSpeed, kick.value, Modifier.fillMaxSize())
                else -> {
                    // One orb in the middle of the screen, filling its height; the seed picks its size and how many strings.
                    val at = remember(seed) {
                        if (seed == 0) floatArrayOf(0.5f, 0.5f, 1.05f, 6f)
                        else floatArrayOf(0.5f.also { r.nextInt(3) }, 0.5f.also { r.nextFloat() }, 1f + r.nextFloat() * 0.2f, (4 + r.nextInt(5)).toFloat())
                    }
                    Glow(colors[0], at[0], at[1], a.stringGlow)
                    PlacedOrb(w, h, at[0], at[1], minOf(h * at[2], w * 0.7f), colors, seed,
                        if (count > 0) count else at[3].toInt(), a, energy)
                }
            }
        }
    }
}

@Composable
private fun PlacedOrb(w: Dp, h: Dp, cx: Float, cy: Float, d: Dp, colors: List<Color>, seed: Int, strands: Int, a: Ambient, energy: Float) {
    StringOrb(
        Modifier.offset(w * cx - d / 2, h * cy - d / 2).size(d).alpha(0.8f),
        energy = energy, busy = false, strands = strands, fps = 30, colors = colors, seed = seed,
        glow = a.stringGlow, speed = a.stringSpeed,
    )
}

/** A soft light of the strings' colour behind them, so a plain background doesn't look flat. */
@Composable
private fun Glow(color: Color, cx: Float, cy: Float, glow: Float) {
    if (glow <= 0f) return
    Canvas(Modifier.fillMaxSize()) {
        val c = Offset(size.width * cx, size.height * cy)
        drawCircle(Brush.radialGradient(listOf(color.copy(alpha = (0.10f * glow).coerceAtMost(0.3f)), Color.Transparent), c, size.minDimension * 0.75f),
            radius = size.minDimension * 0.75f, center = c)
    }
}

/** Long strings across the whole screen, each a slow sum of two waves. */
@Composable
private fun Waves(seed: Int, colors: List<Color>, count: Int, glow: Float, speed: Float, kick: Float, modifier: Modifier) {
    val lines = remember(seed, count) {
        val r = java.util.Random(seed.toLong() * 31 + 7)
        val picked = 5 + r.nextInt(5)
        val n = if (count > 0) count else picked
        // Centred on the screen and spread over nearly all its height (the seed still picks how wide).
        val centre = 0.5f.also { r.nextFloat() }
        val spread = 0.3f + r.nextFloat() * 0.08f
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
    // The same smooth clock as the orbs: time is added up, so a pluck or a new speed never makes the waves jump.
    val m = remember { StringMotion() }
    val tick = rememberStringClock(m, 30, kick, false, speed)
    Canvas(modifier) {
        tick
        val thin = 1.3.dp.toPx()
        val brush = Brush.linearGradient(colors + colors.first(), Offset.Zero, Offset(size.width, size.height))
        if (glow > 0f) drawCircle(Brush.radialGradient(listOf(colors[0].copy(alpha = (0.08f * glow).coerceAtMost(0.25f)), Color.Transparent),
            Offset(size.width / 2, size.height / 2), size.width * 0.6f), radius = size.width * 0.6f, center = Offset(size.width / 2, size.height / 2))
        val swing = 1f + 0.8f * m.energy
        for (l in lines) {
            val path = Path()
            // From half a screen off the left to half a screen off the right, so moved strings never end at an edge.
            val steps = 200
            for (j in 0..steps) {
                val x = -0.5f + 2f * j / steps
                val t = m.phase * 3.3f * l[4]
                val y = l[0] + l[1] * swing * (0.7f * sin(2f * PI.toFloat() * l[2] * x + l[5] + t) +
                    0.3f * sin(2f * PI.toFloat() * l[3] * x - l[5] * 1.3f - t * 1.4f))
                val px = x * size.width
                val py = y * size.height
                if (j == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            if (glow > 0f) drawPath(path, brush, alpha = (0.06f * glow).coerceAtMost(0.2f), style = Stroke(width = thin * (4f + 2f * glow), cap = StrokeCap.Round))
            drawPath(path, brush, alpha = 0.16f * (0.4f + 0.6f * glow.coerceAtMost(1.5f)), style = Stroke(width = thin * 2.4f, cap = StrokeCap.Round))
            drawPath(path, brush, alpha = 0.8f, style = Stroke(width = thin, cap = StrokeCap.Round))
        }
    }
}
