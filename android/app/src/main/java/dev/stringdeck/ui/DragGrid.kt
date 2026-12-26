package dev.stringdeck.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.stringdeck.ui.theme.S
import kotlin.math.ceil
import kotlin.math.roundToInt

/** True while a finger is on a slider. */
object SliderTouch {
    var held = false
}

/** Where a tile sits: column [x], row [y], [w] x [h] cells. */
data class Cell(val x: Int, val y: Int, val w: Int, val h: Int)

/**
 * First-fit packing in reading order: each tile takes the first free spot, scanning rows top to bottom.
 * A tile with no room at its size shrinks (narrower first, then shorter) into the first gap it fits;
 * only a tile with no free cell at all gets null. The Windows designer packs with the same rule.
 */
fun pack(sizes: List<Pair<Int, Int>>, cols: Int, rows: Int): List<Cell?> {
    val used = Array(rows) { BooleanArray(cols) }
    fun fits(x: Int, y: Int, w: Int, h: Int) = (y until y + h).all { yy -> (x until x + w).none { xx -> used[yy][xx] } }
    return sizes.map { (w0, h0) ->
        var found: Cell? = null
        search@ for (h in h0.coerceIn(1, rows) downTo 1) for (w in w0.coerceIn(1, cols) downTo 1) {
            for (y in 0..rows - h) for (x in 0..cols - w) {
                if (fits(x, y, w, h)) { found = Cell(x, y, w, h); break@search }
            }
        }
        found?.let { c -> for (yy in c.y until c.y + c.h) for (xx in c.x until c.x + c.w) used[yy][xx] = true }
        found
    }
}

/**
 * A grid you rearrange by hand. Hold a tile (about half a second) to start editing; keep holding and drag
 * to move it, and the other tiles make room as you go. While editing, a plain drag moves a tile, a drag
 * from a tile's bottom-right corner resizes it (when [resize] is given), and taps still reach the tile,
 * so its own buttons (remove, open) keep working. [onCommit] gets the new order when you let go.
 */
@Composable
fun <T> DragGrid(
    items: List<T>,
    keyOf: (T) -> String,
    sizeOf: (T) -> Pair<Int, Int>,
    cols: Int,
    rows: Int,
    editing: Boolean,
    onStartEditing: () -> Unit,
    onCommit: (List<T>) -> Unit,
    modifier: Modifier = Modifier,
    gap: Dp = S.gap,
    resize: ((T, Int, Int) -> T)? = null,
    minWidth: (T) -> Int = { 1 },
    fixed: (T) -> Boolean = { false },
    /** Tiles whose own long press comes first, so holding them doesn't start editing. */
    holds: (T) -> Boolean = { false },
    tile: @Composable (item: T, w: Int, h: Int, lifted: Boolean) -> Unit,
) {
    var local by remember { mutableStateOf(items) }
    var dragKey by remember { mutableStateOf<String?>(null) }
    var sizingKey by remember { mutableStateOf<String?>(null) }
    var dragPos by remember { mutableStateOf(Offset.Zero) }
    var settle by remember { mutableStateOf<Pair<String, IntOffset>?>(null) }
    LaunchedEffect(items) { if (dragKey == null && sizingKey == null) local = items }

    val cells = pack(local.map(sizeOf), cols, rows)
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val handle = with(density) { 40.dp.toPx() }

    BoxWithConstraints(modifier) {
        val gapPx = with(density) { gap.toPx() }
        val cw = (constraints.maxWidth - gapPx * (cols - 1)) / cols
        val ch = (constraints.maxHeight - gapPx * (rows - 1)) / rows
        fun rectOf(c: Cell): Rect {
            val l = c.x * (cw + gapPx)
            val t = c.y * (ch + gapPx)
            return Rect(l, t, l + c.w * cw + (c.w - 1) * gapPx, t + c.h * ch + (c.h - 1) * gapPx)
        }
        val now = rememberUpdatedState(Triple(local, cells, editing))
        val commit = rememberUpdatedState(onCommit)
        val startEdit = rememberUpdatedState(onStartEditing)

        Box(
            Modifier.fillMaxSize().pointerInput(cols, rows, cw, ch, resize != null) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val list0 = local
                    val cells0 = pack(list0.map(sizeOf), cols, rows)
                    val edit0 = now.value.third
                    val idx = cells0.indexOfFirst { it != null && rectOf(it).contains(down.position) }
                    if (idx < 0 || fixed(list0[idx]) || (!edit0 && holds(list0[idx]))) return@awaitEachGesture
                    val r0 = rectOf(cells0[idx]!!)
                    val k = keyOf(list0[idx])
                    val sizing = edit0 && resize != null &&
                        down.position.x > r0.right - handle && down.position.y > r0.bottom - handle
                    if (!edit0) {
                        // Not editing yet: wait for a long press. A tap or a swipe before then belongs to the tile.
                        val early = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                            var gone = false
                            while (!gone) {
                                val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                                gone = c == null || !c.pressed || (c.position - down.position).getDistance() > viewConfiguration.touchSlop
                            }
                            true
                        }
                        if (early != null || SliderTouch.held) return@awaitEachGesture // a finger resting on a slider is not a hold on the tile
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        startEdit.value()
                    } else if (!sizing) {
                        // Editing: a tap still reaches the tile; only a real drag picks it up.
                        var moved = false
                        while (!moved) {
                            val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                                ?: return@awaitEachGesture
                            if (!c.pressed) return@awaitEachGesture
                            moved = (c.position - down.position).getDistance() > viewConfiguration.touchSlop
                        }
                    }
                    val grab = down.position - r0.topLeft
                    if (sizing) sizingKey = k else { dragKey = k; dragPos = r0.topLeft }
                    var lastTarget: String? = null
                    try {
                        while (true) {
                            val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                            c.consume()
                            if (!c.pressed) break
                            val p = c.position
                            val cur = local
                            val curCells = pack(cur.map(sizeOf), cols, rows)
                            val i = cur.indexOfFirst { keyOf(it) == k }
                            if (i < 0) break
                            if (sizing) {
                                val cell = curCells[i] ?: continue
                                val left = cell.x * (cw + gapPx)
                                val top = cell.y * (ch + gapPx)
                                val w = ceil((p.x - left) / (cw + gapPx)).toInt().coerceIn(minWidth(cur[i]), cols - cell.x)
                                val h = ceil((p.y - top) / (ch + gapPx)).toInt().coerceIn(1, rows - cell.y)
                                if ((w to h) != sizeOf(cur[i])) {
                                    local = cur.toMutableList().also { it[i] = resize!!(cur[i], w, h) }
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            } else {
                                dragPos = p - grab
                                val ti = curCells.indexOfFirst { it != null && rectOf(it).contains(p) }
                                val tk = if (ti >= 0) keyOf(cur[ti]) else null
                                if (tk != null && tk != k && tk != lastTarget && !fixed(cur[ti])) {
                                    local = cur.toMutableList().apply { add(ti, removeAt(i)) }
                                    lastTarget = tk
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                } else if (tk == null || tk == k) {
                                    lastTarget = null
                                }
                            }
                        }
                    } finally {
                        if (!sizing) settle = k to IntOffset(dragPos.x.roundToInt(), dragPos.y.roundToInt())
                        dragKey = null
                        sizingKey = null
                        commit.value(local)
                    }
                }
            },
        ) {
            // Only while editing: an animation that never ends keeps the phone drawing frames all day.
            val angle = if (editing) rememberInfiniteTransition(label = "wiggle")
                .animateFloat(-0.5f, 0.5f, infiniteRepeatable(tween(170), RepeatMode.Reverse), label = "angle").value else 0f
            local.forEachIndexed { i, item ->
                val k = keyOf(item)
                val lifted = k == dragKey
                val cell = cells[i]
                if (cell == null && !lifted) return@forEachIndexed
                key(k) {
                    val (w, h) = cell?.let { it.w to it.h } ?: sizeOf(item)
                    val r = rectOf(cell ?: Cell(0, 0, w.coerceAtMost(cols), h.coerceAtMost(rows)))
                    val target = IntOffset(r.left.roundToInt(), r.top.roundToInt())
                    val slot = remember { Animatable(target, IntOffset.VectorConverter) }
                    LaunchedEffect(target, lifted) {
                        if (lifted) return@LaunchedEffect
                        settle?.takeIf { it.first == k }?.let { slot.snapTo(it.second); settle = null }
                        slot.animateTo(target, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow))
                    }
                    val wDp = with(density) { (if (lifted) w * cw + (w - 1) * gapPx else r.width).toDp() }
                    val hDp = with(density) { (if (lifted) h * ch + (h - 1) * gapPx else r.height).toDp() }
                    Box(
                        Modifier
                            .offset { if (lifted) IntOffset(dragPos.x.roundToInt(), dragPos.y.roundToInt()) else slot.value }
                            .size(wDp, hDp)
                            .zIndex(if (lifted) 2f else if (k == sizingKey) 1f else 0f)
                            .graphicsLayer {
                                if (lifted) { scaleX = 1.04f; scaleY = 1.04f; alpha = 0.95f }
                            }
                            .then(if (editing && !lifted && k != sizingKey) Modifier.rotate(if (i % 2 == 0) angle else -angle) else Modifier),
                    ) { tile(item, w, h, lifted) }
                }
            }
        }
    }
}
