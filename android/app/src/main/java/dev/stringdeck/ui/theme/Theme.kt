package dev.stringdeck.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.stringdeck.R
import java.util.Locale

/**
 * Everything the PC can change about the dock. The Windows app edits it, the agent sends it, and every
 * colour, size and layout choice on screen reads from [Dock.config]. Because that is Compose state,
 * a change from the PC recomposes the screen immediately.
 */
data class Palette(
    val bg: Color, val surface: Color, val tile: Color, val line: Color,
    val textHi: Color, val textMid: Color, val textLow: Color,
    val accent: Color, val onAccent: Color, val warm: Color, val hot: Color,
    val accent2: Color = accent,   // second accent: graph gradients, upload, healthy states
)

data class Look(
    val palette: Palette,
    val gradientTo: Color?,   // null = solid background
    val aurora: Boolean = false, // soft glows of both accents behind translucent tiles
    val radius: Int,
    val font: String,         // "system" (Roboto, Fluent's native choice on Android) or "plex"
    val monoNumbers: Boolean,
    val scale: Float,
)

data class Layout(
    val hero: String,
    val heroGraph: Boolean,
    val heroStyle: String,      // number | gauge
    val readouts: List<String>,
    val quickActions: List<String>,
    val pages: List<String>,
    val railRight: Boolean,
    val showClock: Boolean,
    val compact: Boolean,
    val navStyle: String,       // rail | icons | floating | tabs
    val homeRow: String,        // apps | actions
    val appColumns: Int,
    val keyStyle: String,       // tiles | plain
    val tiles: List<Tile> = DefaultTiles,
    val gridCols: Int = 6,
    val gridRows: Int = 4,
)

/** One tile of the bento home: [w] x [h] grid cells. */
data class Tile(val id: String, val w: Int, val h: Int)

/** Home (6 x 4): every reading in one slim strip, then the controls (sound, call, player, buttons), then apps. */
val DefaultTiles = listOf(Tile("stats", 6, 1), Tile("sound", 2, 2), Tile("meeting", 2, 2), Tile("media", 2, 1),
    Tile("actions", 2, 1), Tile("apps", 6, 1))
/** The earlier Home (5 x 3): the big CPU reading, six readings around it, then apps. */
val ClassicTiles = listOf(Tile("hero", 2, 2), Tile("gpu", 1, 1), Tile("memory", 1, 1), Tile("disk", 1, 1),
    Tile("network", 1, 1), Tile("battery", 1, 1), Tile("pc", 1, 1), Tile("apps", 5, 1))
val TileIds = listOf("hero", "cpu", "gpu", "memory", "disk", "network", "battery", "volume", "uptime", "pc", "clock", "apps", "actions", "media",
    "assistant", "stats", "sound", "meeting")

data class Behavior(
    val refreshMs: Int,
    val dimAfterMin: Int,
    val burnInShift: Boolean,
    val fahrenheit: Boolean,
    val warmAt: Int,
    val hotAt: Int,
    val clipToPhone: Boolean,
    val clipAutoCopy: Boolean,
)

data class DockConfig(val look: Look, val layout: Layout, val behavior: Behavior) {
    companion object {
        /** Bento: graphite tiles, electric blue and mint over an aurora background; the PC replaces it on connect. */
        val Default = DockConfig(
            Look(
                Palette(
                    bg = Color(0xFF0B0C10), surface = Color(0xFF15161B), tile = Color(0xFF1D1E24), line = Color(0xFF2A2B33),
                    textHi = Color(0xFFFFFFFF), textMid = Color(0xFFB4B5BF), textLow = Color(0xFF868794),
                    accent = Color(0xFF3B82F6), onAccent = Color(0xFFFFFFFF), warm = Color(0xFFFBBF24), hot = Color(0xFFF87171),
                    accent2 = Color(0xFF34D399),
                ),
                gradientTo = null, aurora = true, radius = 20, font = "system", monoNumbers = false, scale = 1f,
            ),
            Layout(
                hero = "cpu_temp", heroGraph = true, heroStyle = "number",
                readouts = listOf("gpu", "memory", "disk", "network", "battery"),
                quickActions = listOf("lock", "toggle_mute", "play_pause", "screen_off"),
                pages = listOf("apps", "controls", "clipboard", "processes"),
                railRight = false, showClock = true, compact = false,
                navStyle = "tabs", homeRow = "apps", appColumns = 6, keyStyle = "tiles",
            ),
            Behavior(refreshMs = 1000, dimAfterMin = 5, burnInShift = true, fahrenheit = false, warmAt = 70, hotAt = 85,
                clipToPhone = true, clipAutoCopy = false),
        )
    }
}

object Dock {
    var config by mutableStateOf(DockConfig.Default)
}

/** Colour tokens (Fluent alias roles). Read from the live config. */
object C {
    private val p get() = Dock.config.look.palette
    val bg get() = p.bg
    val surface get() = p.surface
    val tile get() = p.tile
    val surfaceHi get() = p.tile
    val line get() = p.line
    val textHi get() = p.textHi
    val textMid get() = p.textMid
    val textLow get() = p.textLow
    val accent get() = p.accent
    val onAccent get() = p.onAccent
    val warm get() = p.warm
    val hot get() = p.hot
    val accent2 get() = p.accent2
    val aurora get() = Dock.config.look.aurora
    /** Tile fill: a little see-through over the aurora so its light shows in the tiles. */
    val card get() = if (aurora) p.tile.copy(alpha = 0.78f) else p.tile

    /** Windows-style interaction: controls get lighter (on dark) as you press them. */
    val pressed get() = if (p.tile.luminance() < 0.5f) lerp(p.tile, Color.White, 0.08f) else lerp(p.tile, Color.Black, 0.06f)
    val selected get() = if (p.tile.luminance() < 0.5f) lerp(p.tile, Color.White, 0.05f) else lerp(p.tile, Color.Black, 0.04f)
    val isDark get() = p.bg.luminance() < 0.4f
}

private fun lerp(a: Color, b: Color, t: Float) = Color(
    red = a.red + (b.red - a.red) * t, green = a.green + (b.green - a.green) * t,
    blue = a.blue + (b.blue - a.blue) * t, alpha = 1f,
)

/** Shape and spacing tokens. */
object S {
    val radius get() = Dock.config.look.radius.dp
    val compact get() = Dock.config.layout.compact
    val pad get() = if (compact) 16.dp else 24.dp
    val gap get() = if (compact || short) 8.dp else 12.dp
    /** A screen under 385 dp high (a phone with large display size): bars and gaps get slimmer so every tile keeps its text. */
    var short by mutableStateOf(false)
    val bar get() = if (short) 54.dp else 64.dp
    val padV get() = if (short) 6.dp else 16.dp
    val tileHeight get() = if (compact) 56.dp else 64.dp
}

val Plex = FontFamily(Font(R.font.plex_sans_regular, FontWeight.Normal), Font(R.font.plex_sans_semibold, FontWeight.SemiBold))
val PlexMono = FontFamily(Font(R.font.plex_mono_regular, FontWeight.Normal), Font(R.font.plex_mono_medium, FontWeight.Medium))

/** 7-segment digits (DSEG7 Classic, SIL OFL). Regular is the thin clock, Bold everything else. */
val Lcd = FontFamily(
    Font(R.font.dseg7_regular, FontWeight.Light), Font(R.font.dseg7_regular, FontWeight.Normal),
    Font(R.font.dseg7_bold, FontWeight.SemiBold), Font(R.font.dseg7_bold, FontWeight.Bold),
)

/** 8-bit pixels (Departure Mono, SIL OFL): one weight. */
val Pixel = FontFamily(Font(R.font.departure_mono, FontWeight.Normal))

/** Fluent 2 mobile type ramp: Caption 12, Body 14/16, Title 20, Large title 34, Display 60. Scaled by the user's text size. */
object T {
    private val look get() = Dock.config.look
    private val sans: FontFamily get() = if (look.font == "plex") Plex else FontFamily.Default
    private val numbers: FontFamily get() = if (look.monoNumbers) PlexMono else sans
    private fun style(family: FontFamily, size: Int, line: Int, weight: FontWeight = FontWeight.Normal, tnum: Boolean = false, track: Float = 0f) =
        TextStyle(fontFamily = family, fontSize = (size * look.scale).sp, lineHeight = (line * look.scale).sp, fontWeight = weight,
            letterSpacing = track.sp, fontFeatureSettings = if (tnum) "tnum" else null)

    /**
     * The number fonts the page under Home and the Focus page can each pick: "lcd" (7-segment), "pixel" or "clean"
     * (the deck's own numbers). Every other screen uses clean.
     */
    fun digitFamily(digits: String): FontFamily = when (digits) { "lcd" -> Lcd; "pixel" -> Pixel; else -> numbers }
    /** How much to shrink a display font so it reads at the size of the text font's digits: the 7-segment ones fill the em. */
    fun digitScale(digits: String): Float = when (digits) { "lcd" -> 0.72f; "pixel" -> 0.88f; else -> 1f }

    /** A big display number (clocks, the Focus timer): [size] is the height it should read at, in the text font's terms. */
    fun display(size: Float, digits: String, weight: FontWeight = FontWeight.SemiBold): TextStyle {
        val clean = digits !in setOf("lcd", "pixel")
        return TextStyle(fontFamily = digitFamily(digits), fontSize = (size * digitScale(digits)).sp, lineHeight = (size * 1.02f).sp,
            fontWeight = if (clean && weight == FontWeight.SemiBold) FontWeight.Light else weight,
            letterSpacing = if (clean) (-size / 40f).sp else 0.sp, fontFeatureSettings = "tnum")
    }

    /** A smaller reading in one of those fonts, [size] in the text font's terms (20 = [num], 34 = [numL]). */
    fun reading(size: Int, digits: String): TextStyle =
        style(digitFamily(digits), size, size + 6, FontWeight.SemiBold, tnum = true).let {
            it.copy(fontSize = it.fontSize * digitScale(digits))
        }

    val label get() = style(sans, 12, 16)
    val text get() = style(sans, 14, 20)
    val section get() = style(sans, 14, 20, FontWeight.SemiBold)
    val body get() = style(sans, 16, 22)
    val title get() = style(sans, 20, 26, FontWeight.SemiBold)
    val num get() = style(numbers, 20, 26, FontWeight.SemiBold, tnum = true)
    val numL get() = style(numbers, 34, 40, FontWeight.SemiBold, tnum = true)
    val numXL get() = style(numbers, 60, 68, FontWeight.SemiBold, tnum = true, track = -1f)
    val numM get() = style(numbers, 28, 32, FontWeight.SemiBold, tnum = true, track = -0.5f)
}

/** Temperature → colour and the word that always goes with it (colour is never the only signal). */
fun tempState(t: Double?): Pair<Color, String> {
    val b = Dock.config.behavior
    return when {
        t == null -> C.textLow to ""
        t >= b.hotAt -> C.hot to "Hot"
        t >= b.warmAt -> C.warm to "Warm"
        else -> C.textHi to "Normal"
    }
}

/** "62", "°C" (or °F) */
fun temp(c: Double): Pair<String, String> =
    if (Dock.config.behavior.fahrenheit) String.format(Locale.US, "%.0f", c * 9 / 5 + 32) to "°F"
    else String.format(Locale.US, "%.0f", c) to "°C"

@Composable
fun StringDeckTheme(content: @Composable () -> Unit) {
    val p = Dock.config.look.palette
    val scheme = if (C.isDark) darkColorScheme(
        primary = p.accent, onPrimary = p.onAccent, background = p.bg, onBackground = p.textHi,
        surface = p.surface, onSurface = p.textHi, surfaceVariant = p.tile, onSurfaceVariant = p.textMid,
        outline = p.line, error = p.hot,
    ) else lightColorScheme(
        primary = p.accent, onPrimary = p.onAccent, background = p.bg, onBackground = p.textHi,
        surface = p.surface, onSurface = p.textHi, surfaceVariant = p.tile, onSurfaceVariant = p.textMid,
        outline = p.line, error = p.hot,
    )
    MaterialTheme(colorScheme = scheme, content = content)
}
