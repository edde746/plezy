package com.edde746.plezy.ui.components

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.zIndex
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.collectLatest

/**
 * Dragging items of [list] to a new place (desktop mouse, touch): the dragged item follows the pointer, the items it
 * passes make room, the list scrolls while the item is held past its edge, and dropping reports the item's key and its
 * new index. The items' keys are their keys in [list]. Keyboard and D-pad users move items with the rows' up and down
 * buttons (or move mode) instead.
 */
@Stable
internal class ReorderState(private val list: LazyListState, private val spacingPx: Float, private val density: Float) {
    /** The key of the item being dragged, or null. */
    var dragging: String? by mutableStateOf(null)
        private set

    /** How far the pointer has gone, and the list under it. */
    private var moved by mutableFloatStateOf(0f)
    private var scrolled by mutableFloatStateOf(0f)

    /** How far the dragged item is from its place in the list. */
    private val offset: Float get() = moved + scrolled
    private var from = -1
    private var count: () -> Int = { 0 }

    // Where the dragged item was as the drag began: in the list's viewport, and in the window.
    private var startTop = 0
    private var startInRoot = Float.NaN

    // Each item's height by its place in the list, as last measured there.
    private val heights = HashMap<Int, Int>()

    /** How far each item the dragged one passes moves to make room: the dragged item's height and the spacing. */
    private val step: Float get() = if (dragging == null) 0f else (heights[from] ?: 0) + spacingPx

    /**
     * Where the dragged item drops: past each item, one after the other, once the drag has gone half of that item's own
     * height (with the spacing) beyond the items before it, so it drops where it is drawn among rows of any height.
     */
    private val target: Int
        get() {
            val direction = if (offset > 0f) 1 else -1
            var left = abs(offset)
            var to = from
            while (to + direction in 0 until count()) {
                val passed = (heights[to + direction] ?: break) + spacingPx
                if (left < passed / 2) break
                left -= passed
                to += direction
            }
            return to
        }

    internal fun measured(index: Int, height: Int) {
        heights[index] = height
    }

    internal fun start(key: String, index: Int, count: () -> Int) {
        startTop = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }?.offset ?: return
        startInRoot = Float.NaN
        from = index
        this.count = count
        moved = 0f
        scrolled = 0f
        dragging = key
    }

    internal fun drag(dy: Float) {
        moved += dy
    }

    internal fun end(onMove: (key: String, toIndex: Int) -> Unit) {
        val key = dragging ?: return
        val to = target
        val moved = to != from
        cancel()
        if (!moved) return
        // The rows it passed take the places they were drawn at: the list stays where it is, not at its first row.
        list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        onMove(key, to)
    }

    internal fun cancel() {
        dragging = null
        moved = 0f
        scrolled = 0f
        from = -1
    }

    /**
     * How fast the list scrolls, in pixels a second (backwards when negative): the faster the further the dragged item
     * is past the edge it was dragged to, while the list goes on there.
     */
    private val speed: Float
        get() {
            if (dragging == null) return 0f
            val top = startTop + moved
            val layout = list.layoutInfo
            val after = top + (heights[from] ?: 0) - (layout.viewportEndOffset - layout.afterContentPadding)
            val past = when {
                moved < 0f && top < 0f && list.canScrollBackward -> top
                moved > 0f && after > 0f && list.canScrollForward -> after
                else -> return 0f
            }
            return past.coerceIn(-MAX_PAST * density, MAX_PAST * density) * SPEED_PER_PAST
        }

    /** Scrolls the list while an item is held past its edge ([speed]). */
    internal suspend fun scrollAtEdges() {
        snapshotFlow { speed != 0f }.collectLatest { scrolls ->
            if (!scrolls) return@collectLatest
            var last = withFrameNanos { it }
            while (true) {
                val now = withFrameNanos { it }
                scrolled += list.dispatchRawDelta(speed * (now - last) / NANOS_PER_SECOND)
                last = now
            }
        }
    }

    /**
     * How far the dragged item is placed from where the list has it, [inRoot] down the window, to stay under the
     * pointer: scrolled out of view, the list keeps it just past its edge instead of at its place.
     */
    internal fun follow(inRoot: Float): Float {
        if (startInRoot.isNaN()) startInRoot = inRoot
        return startInRoot + moved - inRoot
    }

    /** How far the item [key] at [index] is drawn from its place to make room for the dragged one. */
    internal fun shift(key: String, index: Int): Float {
        val dragged = dragging ?: return 0f
        if (key == dragged) return 0f
        val to = target
        return when {
            index in (from + 1)..to -> -step
            index in to until from -> step
            else -> 0f
        }
    }

    private companion object {
        /** How far past the edge the scrolling is at its fastest, in dp. */
        const val MAX_PAST = 20f

        /** Pixels a second for each one past the edge. */
        const val SPEED_PER_PAST = 50f
        const val NANOS_PER_SECOND = 1e9f
    }
}

/** A [ReorderState] for [list], whose items are [spacing] apart. */
@Composable
internal fun rememberReorderState(list: LazyListState, spacing: Dp): ReorderState {
    val density = LocalDensity.current
    val state = remember(list, density, spacing) { ReorderState(list, with(density) { spacing.toPx() }, density.density) }
    LaunchedEffect(state) { state.scrollAtEdges() }
    return state
}

/**
 * An item of a reorderable list: measured (again at each new [index]), drawn where the drag puts it, and above the
 * others while dragged, when the list keeps it even scrolled out of view.
 */
@Composable
internal fun Modifier.reorderItem(state: ReorderState, key: String, index: Int): Modifier {
    val dragged = state.dragging == key
    val container = LocalPinnableContainer.current
    if (dragged) {
        DisposableEffect(container) {
            val pinned = container?.pin()
            onDispose { pinned?.release() }
        }
    }
    return layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        state.measured(index, placeable.height)
        layout(placeable.width, placeable.height) {
            val inRoot = if (dragged) coordinates?.positionInRoot()?.y else null
            placeable.place(0, if (inRoot != null) state.follow(inRoot).roundToInt() else 0)
        }
    }
        .zIndex(if (dragged) 1f else 0f)
        .graphicsLayer { translationY = state.shift(key, index) }
}

/**
 * Dragging the item [key] at [index] of [count] by this element; dropping calls [onMove] with its new index. Presses
 * that never move stay the element's own (a button's click). More items coming in at the list's end leave a drag be.
 */
@Composable
internal fun Modifier.reorderDrag(state: ReorderState, key: String, index: Int, count: Int, onMove: (key: String, toIndex: Int) -> Unit): Modifier {
    val currentCount by rememberUpdatedState(count)
    val currentOnMove by rememberUpdatedState(onMove)
    return pointerInput(state, key, index) {
        try {
            detectDragGestures(
                onDragStart = { state.start(key, index) { currentCount } },
                onDragEnd = { state.end(currentOnMove) },
                onDragCancel = { state.cancel() },
                onDrag = { change, amount ->
                    change.consume()
                    state.drag(amount.y)
                },
            )
        } finally {
            // The item left the list, or another took its index, under the finger.
            if (state.dragging == key) state.cancel()
        }
    }
}

/**
 * The drag handle of the item [key] at [index] of [count] ([reorderDrag]). A press on the handle is the drag's alone:
 * the row around it never takes it as a click, whether or not the pointer then moves.
 */
@Composable
internal fun Modifier.reorderHandle(state: ReorderState, key: String, index: Int, count: Int, onMove: (key: String, toIndex: Int) -> Unit): Modifier =
    pointerHoverIcon(PointerIcon.Hand)
        // After the drag below has seen each change (the main pass reaches the handle's inner modifier first), so the
        // row's click, an ancestor, finds the press and its release taken.
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) awaitPointerEvent().changes.forEach { if (it.pressed || it.previousPressed) it.consume() }
            }
        }
        .reorderDrag(state, key, index, count, onMove)
