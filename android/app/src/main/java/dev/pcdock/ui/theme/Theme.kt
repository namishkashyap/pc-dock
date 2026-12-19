package dev.pcdock.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.pcdock.R

/** Colour tokens. See docs/DESIGN.md: screens use these, never raw hex. */
object C {
    val bg = Color(0xFF000000)        // true black: OLED pixels off
    val surface = Color(0xFF0E0F10)   // rail
    val surfaceHi = Color(0xFF17191B) // tiles, tracks
    val line = Color(0xFF24272A)      // hairlines, pressed tiles
    val textHi = Color(0xFFECEDEE)
    val textMid = Color(0xFFA3A8AD)
    val textLow = Color(0xFF767C82)
    val accent = Color(0xFFC6F36B)    // live, selected, slider fill. Nothing else.
    val onAccent = Color(0xFF0E0F10)
    val warm = Color(0xFFF5B942)
    val hot = Color(0xFFFF6A4D)
}

val Sans = FontFamily(
    Font(R.font.plex_sans_regular, FontWeight.Normal),
    Font(R.font.plex_sans_semibold, FontWeight.SemiBold),
)
val Mono = FontFamily(
    Font(R.font.plex_mono_regular, FontWeight.Normal),
    Font(R.font.plex_mono_medium, FontWeight.Medium),
)

/** Type scale: Sans 12/14/16/20, Mono 20/32/56. */
object T {
    val label = TextStyle(fontFamily = Sans, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.2.sp)
    val text = TextStyle(fontFamily = Sans, fontSize = 14.sp, lineHeight = 20.sp)
    val section = TextStyle(fontFamily = Sans, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
    val body = TextStyle(fontFamily = Sans, fontSize = 16.sp, lineHeight = 24.sp)
    val title = TextStyle(fontFamily = Sans, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
    val num = TextStyle(fontFamily = Mono, fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum")
    val numL = TextStyle(fontFamily = Mono, fontSize = 32.sp, lineHeight = 36.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum")
    val numXL = TextStyle(fontFamily = Mono, fontSize = 56.sp, lineHeight = 60.sp, fontWeight = FontWeight.Medium,
        letterSpacing = (-1.5).sp, fontFeatureSettings = "tnum")
}

/** Temperature reading → colour and the word that always goes with it (colour is never the only signal). */
fun tempState(t: Double?): Pair<Color, String> = when {
    t == null -> C.textLow to ""
    t >= 85 -> C.hot to "Hot"
    t >= 70 -> C.warm to "Warm"
    else -> C.textHi to "Normal"
}

@Composable
fun PcDockTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = C.accent, onPrimary = C.onAccent,
            background = C.bg, onBackground = C.textHi,
            surface = C.surface, onSurface = C.textHi,
            surfaceVariant = C.surfaceHi, onSurfaceVariant = C.textMid,
            outline = C.line, error = C.hot,
        ),
        content = content,
    )
}
