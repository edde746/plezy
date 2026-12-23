@file:OptIn(ExperimentalFoundationApi::class)

package com.edde746.plezy.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListPrefetchScope
import androidx.compose.foundation.lazy.LazyListPrefetchStrategy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.layout.NestedPrefetchScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Constraints
import com.edde746.plezy.presentation.layout.CardShape

/**
 * A hub shelf's list state: saveable as [rememberLazyListState]'s, and when a list of shelves prepares the shelf ahead
 * of its scroll (Home's cache window), the shelf's cards of [shape] are prepared one by one ([ShelfPrefetchStrategy]).
 */
@Composable
fun rememberShelfListState(shape: CardShape): LazyListState =
    rememberLazyListState(prefetchStrategy = remember(shape) { ShelfPrefetchStrategy(shape, shelfCards) })

/**
 * A lazy row's own prefetch, but for what the row prepares when the list around it prefetches the shelf: every card
 * the shelf will show, each composed and measured as a request of its own, so each is a step short enough to run
 * between two frames.
 *
 * The row's own strategy composes cards ahead and leaves measuring them to the shelf's measure, one step no frame can
 * interrupt; and it composes as many as Compose's average over the shelves before it, which a few hubs of a card or
 * two halve. Here the count is what the shelves of the same [shape] showed ([ShelfCardCounts]); until one has been
 * laid out, the row prepares as its own strategy does.
 */
private class ShelfPrefetchStrategy(
    private val shape: CardShape,
    private val counts: ShelfCardCounts,
    private val row: LazyListPrefetchStrategy = LazyListPrefetchStrategy(),
) : LazyListPrefetchStrategy by row {
    override fun LazyListPrefetchScope.onVisibleItemsUpdated(layoutInfo: LazyListLayoutInfo) {
        counts.record(shape, layoutInfo.viewportSize.width, layoutInfo.visibleItemsInfo.size)
        with(row) { onVisibleItemsUpdated(layoutInfo) }
    }

    override fun NestedPrefetchScope.onNestedPrefetch(firstVisibleItemIndex: Int) {
        val count = counts[shape] ?: return with(row) { onNestedPrefetch(firstVisibleItemIndex) }
        // A lazy row in a column of shelves measures its cards unbounded both ways. An index past the last card is dropped.
        repeat(count) { schedulePrecompositionAndPremeasure(firstVisibleItemIndex + it, Constraints()) }
    }
}

/** How many cards a shelf of each shape has in view, as the shelves laid out so far showed. */
internal class ShelfCardCounts {
    private class InView(val width: Int, val count: Int)

    private val inView = HashMap<CardShape, InView>()

    /** A shelf of [shape] cards, [width] px wide, has [count] of them in view. */
    fun record(shape: CardShape, width: Int, count: Int) {
        if (count == 0) return
        val known = inView[shape]
        // A shelf with fewer cards than fit shows fewer than its shape does; another width shows another count.
        if (known == null || known.width != width || count > known.count) inView[shape] = InView(width, count)
    }

    /** The cards a shelf of [shape] has in view at the width the latest one had; null before any was laid out. */
    operator fun get(shape: CardShape): Int? = inView[shape]?.count
}

/** The window's shelves: one entry a card shape, read and written on the UI thread. */
private val shelfCards = ShelfCardCounts()
