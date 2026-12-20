package dev.stringdeck.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.Dock
import dev.stringdeck.ui.theme.Lcd
import dev.stringdeck.ui.theme.T

/** The unlit segments of an LCD: every digit or letter becomes an 8, so the lit ones sit on a full grid. */
private fun unlit(text: String) = buildString { text.forEach { append(if (it.isLetterOrDigit()) '8' else it) } }

/**
 * A number in the deck's number font. In the LCD style the unlit segments glow faintly behind it,
 * the way a real segment display looks, and a narrow 1 no longer leaves a hole ("31.9", not "3 1.9").
 */
@Composable
fun Digits(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier, maxLines: Int = 1, ghost: Float = 0.2f) {
    if (style.fontFamily != Lcd) {
        Text(text, style = style, color = color, modifier = modifier, maxLines = maxLines, softWrap = false)
        return
    }
    Box(modifier) {
        Text(unlit(text), style = style.copy(shadow = null), color = color.copy(alpha = color.alpha * ghost), maxLines = 1, softWrap = false,
            modifier = Modifier.clearAndSetSemantics {})
        Text(text, style = style, color = color, maxLines = 1, softWrap = false)
    }
}

/** "3 KB/s" → the number in the number font, the unit in the text font (no segment font spells KB/s). */
@Composable
fun DigitsWithUnit(text: String, style: TextStyle, unitStyle: TextStyle, color: Color, unitColor: Color = C.textMid) {
    val cut = text.indexOfFirst { !(it.isDigit() || it == '.' || it == ',' || it == ':' || it == '-') }
    if (cut <= 0) { Text(text, style = T.numPlain.copy(fontSize = style.fontSize), color = color, maxLines = 1, softWrap = false); return }
    Row(verticalAlignment = Alignment.Bottom) {
        Digits(text.substring(0, cut), style, color)
        Text(text.substring(cut).trimEnd(), style = unitStyle, color = unitColor, maxLines = 1, softWrap = false)
    }
}

/**
 * A row of small LED blocks lit from the left: the deck's progress bar. [progress] 0..1; the block
 * being filled lights part-way, so slow progress still moves.
 */
@Composable
fun SegmentBar(progress: Float, color: Color, modifier: Modifier, segments: Int = 30, label: String? = null) {
    val off = C.line.copy(alpha = 0.7f)
    Canvas(modifier.then(if (label != null) Modifier.semantics { contentDescription = label } else Modifier)) {
        val gap = 4.dp.toPx()
        val w = (size.width - gap * (segments - 1)) / segments
        val r = CornerRadius(minOf(w, size.height) * 0.3f)
        val lit = progress.coerceIn(0f, 1f) * segments
        for (i in 0 until segments) {
            val x = i * (w + gap)
            drawRoundRect(off, Offset(x, 0f), Size(w, size.height), r)
            val f = (lit - i).coerceIn(0f, 1f)
            if (f > 0f) drawRoundRect(color.copy(alpha = 0.35f + 0.65f * f), Offset(x, 0f), Size(w, size.height), r)
        }
    }
}

/** A short spaced-out label for status words over a display ("FOCUSING", "TODAY"): the pixel font reads well this small, the others don't. */
val statusStyle: TextStyle get() = T.label.copy(fontFamily = if (Dock.config.look.digits == "pixel") T.digitFamily else T.numPlain.fontFamily,
    fontWeight = FontWeight.SemiBold, letterSpacing = T.label.fontSize * 0.12f)
