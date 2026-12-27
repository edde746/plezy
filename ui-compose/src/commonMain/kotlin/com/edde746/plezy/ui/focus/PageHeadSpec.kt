package com.edde746.plezy.ui.focus

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.edde746.focus.FocusVisibility
import dev.edde746.focus.LocalFocusVisibility

/** How far a page is scrolled and where its head ends, both in px down the page from its top. */
internal class PageHead(val scrolled: Float, val end: Float)

/**
 * A page's scrolling for focus under its head (a poster and description, a title and its lines, and the first controls
 * among them): an element that lies within the head brings the page as near its top as shows the element whole, so
 * the topmost control, whatever it is, has the top with it, and a page opening on one that fits there doesn't move. One
 * below the head comes in as [platform] brings it, as does every element while [page] can't tell (a lazy page whose head
 * is out of sight and was never measured) and while [focus] doesn't show: a pointer's page stays where the pointer left
 * it when focus is handed back (a sheet closing).
 */
internal class PageHeadSpec(private val platform: BringIntoViewSpec, private val focus: FocusVisibility, private val page: () -> PageHead?) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val head = if (focus.visible) page() else null
        // Half a pixel's slack: the offset comes through float coordinates, the head's end from whole pixels.
        if (head == null || head.scrolled + offset + size > head.end + 0.5f) return platform.calculateScrollDistance(offset, size, containerSize)
        val top = (head.scrolled + offset).coerceAtLeast(0f)
        return (top + size - containerSize).coerceIn(0f, top) - head.scrolled
    }
}

/**
 * [PageHeadSpec] over [platform] for a lazy grid whose head is its first item and the row under it, whose first cards
 * can be a page's topmost controls. The grid has no padding above its first item.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LazyGridState.rememberPageHeadSpec(platform: BringIntoViewSpec): BringIntoViewSpec {
    val focus = LocalFocusVisibility.current
    return remember(this, platform, focus) {
        // The first item's height with the gap under it, and the next row's height, as last laid out.
        var first = 0
        var row = 0
        PageHeadSpec(platform, focus) {
            val info = layoutInfo
            val head = info.visibleItemsInfo.firstOrNull { it.index == 0 }
            val next = info.visibleItemsInfo.firstOrNull { it.index == 1 }
            if (head != null) first = head.size.height + info.mainAxisItemSpacing
            if (next != null) row = next.size.height
            val scrolled = head?.let { -it.offset.y } ?: next?.takeIf { first > 0 }?.let { first - it.offset.y }
            scrolled?.let { PageHead(it.toFloat(), (first + row).toFloat()) }
        }
    }
}

/** [PageHeadSpec] over [platform] for a lazy list whose head is its first item. The list has no padding above it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LazyListState.rememberPageHeadSpec(platform: BringIntoViewSpec): BringIntoViewSpec {
    val focus = LocalFocusVisibility.current
    return remember(this, platform, focus) {
        // The first item's height, as last laid out.
        var first = 0
        PageHeadSpec(platform, focus) {
            val info = layoutInfo
            val head = info.visibleItemsInfo.firstOrNull { it.index == 0 }
            if (head != null) first = head.size
            val scrolled = head?.let { -it.offset }
                ?: info.visibleItemsInfo.firstOrNull { it.index == 1 }?.takeIf { first > 0 }?.let { first + info.mainAxisItemSpacing - it.offset }
            scrolled?.let { PageHead(it.toFloat(), first.toFloat()) }
        }
    }
}
