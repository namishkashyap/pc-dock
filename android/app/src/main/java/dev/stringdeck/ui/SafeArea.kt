package dev.stringdeck.ui

import android.os.Build
import android.view.RoundedCorner
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.waterfall
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.max

/**
 * The margin that keeps the deck clear of the phone's camera cut-out, curved edges and rounded corners.
 * It is the same on both sides (and on top and bottom), so the layout sits centred on every phone,
 * whichever way it is turned, instead of leaving a gap on the camera side and touching the other edge.
 */
@Immutable
data class SafeEdges(val h: Dp, val v: Dp) {
    val padding get() = PaddingValues(horizontal = h, vertical = v)
}

@Composable
fun rememberSafeEdges(): SafeEdges {
    val density = LocalDensity.current
    val dir = LocalLayoutDirection.current
    val cut = WindowInsets.displayCutout
    val fall = WindowInsets.waterfall
    // Rounded screen corners: a straight edge needs about 0.3 of the radius to clear the curve.
    var corner = 0
    if (Build.VERSION.SDK_INT >= 31) {
        val display = LocalView.current.display
        if (display != null) {
            for (p in intArrayOf(RoundedCorner.POSITION_TOP_LEFT, RoundedCorner.POSITION_TOP_RIGHT,
                    RoundedCorner.POSITION_BOTTOM_LEFT, RoundedCorner.POSITION_BOTTOM_RIGHT)) {
                corner = max(corner, display.getRoundedCorner(p)?.radius ?: 0)
            }
        }
    }
    val round = (corner * 0.3f).toInt()
    val h = maxOf(cut.getLeft(density, dir), cut.getRight(density, dir), fall.getLeft(density, dir), fall.getRight(density, dir), round)
    val v = maxOf(cut.getTop(density), cut.getBottom(density), fall.getTop(density), fall.getBottom(density), round)
    return with(density) { SafeEdges(h.toDp(), max(v, 6.dp.roundToPx()).toDp()) }
}
