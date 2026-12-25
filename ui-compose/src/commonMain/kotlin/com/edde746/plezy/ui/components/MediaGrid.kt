package com.edde746.plezy.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import com.edde746.plezy.ui.focus.StaysPut
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.LocalPlatformContext
import com.edde746.plezy.presentation.browse.MediaCardUi
import com.edde746.plezy.presentation.browse.primaryArtwork
import com.edde746.plezy.presentation.layout.CardShape
import com.edde746.plezy.presentation.layout.GridLayout
import com.edde746.plezy.presentation.theme.Appearance
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.icons.PlezyIcons
import com.edde746.plezy.ui.image.LocalArtworkDisplay
import com.edde746.plezy.ui.image.prefetchImage
import com.edde746.plezy.ui.probe.layoutProbe
import com.edde746.plezy.ui.theme.LocalAppearance
import com.edde746.plezy.ui.theme.LocalPlezyDimens
import com.edde746.plezy.ui.theme.PlezyColors
import com.edde746.plezy.ui.theme.PlezyDimens
import coil3.request.Disposable
import com.edde746.plezy.ui.adaptive.LocalWindowSize
import com.edde746.plezy.ui.navigation.navigationInset
import androidx.compose.runtime.derivedStateOf

/**
 * The app's grid of items; every grid of cards is one. [count] cells, [card] each, as [PosterCard]s of [shape] in the
 * columns [mediaGridCells] gives (the library density setting), the gutter between them, [padding] around the grid,
 * scrolled by [state]. With [list] they are the library's list instead: one column of [MediaRow]s at the density. A cell
 * whose card is null (its page not loaded yet) is a [BlankCard] (a blank row in the list), and [onMissing] comes with its
 * index once it shows. Each card tells screen readers its row and column ("Row 2 of 5, column 3 of 4").
 *
 * [header] goes above the cards; under them, while [loadingMore] the loading indicator, or with [moreError] the error
 * with Retry ([onRetryMore]) ([MoreFooter]). [onNearEnd] comes as the last cards come into view, once for each [count].
 * [cardModifier] goes on each card or row (given its index); [onClick] and [onLongClick] are its press and long press.
 * After each move the posters of the two rows past the last shown cell are fetched at the cells' size. With
 * [layerMotion] (a TV's library) focus moves the grid through a layer ([GridMotion]), as the platform would scroll it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaGrid(
    count: Int,
    card: (Int) -> MediaCardUi?,
    shape: CardShape,
    padding: PaddingValues,
    onClick: (MediaCardUi) -> Unit,
    modifier: Modifier = Modifier,
    state: LazyGridState = rememberLazyGridState(),
    appearance: Appearance = LocalAppearance.current,
    list: Boolean = false,
    cardModifier: (index: Int, card: MediaCardUi) -> Modifier = { _, _ -> Modifier },
    onLongClick: ((MediaCardUi) -> Unit)? = null,
    onMissing: (Int) -> Unit = {},
    onNearEnd: (() -> Unit)? = null,
    loadingMore: Boolean = false,
    moreError: String? = null,
    onRetryMore: () -> Unit = {},
    layerMotion: Boolean = false,
    header: LazyGridScope.() -> Unit = {},
) {
    val dimens = LocalPlezyDimens.current
    // A plain state set only when the count changes: the items read it, and a read of layoutInfo (or a state derived
    // from it) would schedule every card's composition on each frame the grid scrolls.
    var columns by remember(state) { mutableIntStateOf(1) }
    LaunchedEffect(state) { snapshotFlow { state.layoutInfo.maxSpan.coerceAtLeast(1) }.collect { columns = it } }
    val cardText = LocalCardText.current ?: rememberCardText()
    val platformScroll = LocalBringIntoViewSpec.current
    val motion = if (layerMotion && !list) remember(state) { GridMotion(state) } else null
    val reach = if (motion != null) gridMotionReach() else 0
    val reachDp = with(LocalDensity.current) { reach.toDp() }
    val gutter = with(LocalDensity.current) { dimens.gutter.toPx() }
    val direction = LocalLayoutDirection.current
    val keepSemantics = keepsListSemantics()
    CompositionLocalProvider(
        LocalBringIntoViewSpec provides if (motion != null) StaysPut else platformScroll,
        LocalCardText provides cardText,
    ) {
        LazyVerticalGrid(
            columns = if (list) GridCells.Fixed(1) else mediaGridCells(shape, appearance),
            state = state,
            contentPadding = if (motion == null) {
                padding
            } else {
                PaddingValues(
                    start = padding.calculateStartPadding(direction),
                    top = padding.calculateTopPadding() + reachDp,
                    end = padding.calculateEndPadding(direction),
                    bottom = padding.calculateBottomPadding() + reachDp,
                )
            },
            horizontalArrangement = Arrangement.spacedBy(dimens.gutter),
            verticalArrangement = Arrangement.spacedBy(if (list) GroupGap else dimens.gutter),
            modifier = modifier.fillMaxSize().then(if (motion != null) Modifier.gridMotion(motion, reach, platformScroll) else Modifier).then(if (keepSemantics) Modifier else Modifier.clearAndSetSemantics {}),
        ) {
            header()
            items(
                count,
                key = { index -> card(index)?.let { "${it.id}$CELL$index" } ?: "$SLOT$index" },
                contentType = { index -> if (card(index) == null) BLANK else CARD },
            ) { index ->
                val item = card(index)
                when {
                    item == null -> if (list) Box(Modifier.fillMaxWidth().height(rowArtworkWidth(shape) / shape.aspectRatio + RowInset * 2)) else BlankCard(shape, Modifier.fillMaxWidth())
                    list -> MediaRow(
                        item,
                        onClick = remember(onClick, item) { { onClick(item) } },
                        modifier = cardModifier(index, item),
                        shape = shape,
                        density = appearance.libraryDensity,
                        onLongClick = remember(onLongClick, item) { onLongClick?.let { cb -> { cb(item) } } },
                    )
                    else -> PosterCard(
                        item,
                        onClick = remember(onClick, item) { { onClick(item) } },
                        modifier = (if (motion != null) Modifier.drawnNearView(motion, gutter) else Modifier).then(cardModifier(index, item)).fillMaxWidth(),
                        shape = shape,
                        onLongClick = remember(onLongClick, item) { onLongClick?.let { cb -> { cb(item) } } },
                        position = if (keepSemantics) position(index, count, columns) else null,
                        titleLines = GridLayout.titleLines(appearance.libraryDensity),
                    )
                }
            }
            if (loadingMore || moreError != null) {
                item(key = "more", span = { GridItemSpan(maxLineSpan) }, contentType = MORE) { MoreFooter(moreError, onRetryMore) }
            }
        }
    }
    val missing by rememberUpdatedState(onMissing)
    LaunchedEffect(state) {
        snapshotFlow {
            val visible = state.layoutInfo.visibleItemsInfo
            var blanks: MutableList<Int>? = null
            for (i in visible.indices) {
                val info = visible[i]
                if (info.contentType == BLANK) {
                    val cell = info.cell()
                    if (cell != null) (blanks ?: ArrayList<Int>(4).also { blanks = it }).add(cell)
                }
            }
            blanks ?: emptyList()
        }.collect { blanks -> blanks.forEach { missing(it) } }
    }
    if (onNearEnd != null) {
        val nearEnd by rememberUpdatedState(onNearEnd)
        LaunchedEffect(state, count) {
            snapshotFlow {
                val info = state.layoutInfo
                (info.visibleItemsInfo.lastOrNull()?.index ?: -1) >= info.totalItemsCount - NEAR_END_CARDS
            }.collect { if (it) nearEnd() }
        }
    }
    if (!list) PrefetchPosters(state, card, shape)
}

/** Under a paged grid: the loading indicator while its next page comes, or why it failed ([error]) with Retry. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MoreFooter(error: String?, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (error == null) {
            LoadingIndicator(Modifier.size(40.dp))
        } else {
            Text(error, style = MaterialTheme.typography.bodyMedium, color = PlezyColors.TextMuted)
            PlezyButton(T.common.retry, onRetry, Modifier.layoutProbe("grid.retry"), style = ButtonStyle.PRIMARY, icon = PlezyIcons.Refresh)
        }
    }
}

/** A media grid's columns at the density setting ([PlezyDimens.gridColumns]). */
@Composable
fun mediaGridCells(shape: CardShape, appearance: Appearance): GridCells = MediaGridCells(LocalPlezyDimens.current, shape, appearance.libraryDensity)

/**
 * The width of a card of [shape] in a row (a shelf, a page's row of cards): the card of a grid across the screen's
 * content width, the window less the rail or the TV column and the screen's padding at both sides, at the library
 * density ([PlezyDimens.cardWidth]). A row's card is so the card of its View all grid and of the library's.
 */
@Composable
fun rowCardWidth(shape: CardShape): Dp {
    val dimens = LocalPlezyDimens.current
    val density = LocalAppearance.current.libraryDensity
    val window = LocalWindowSize.current
    val beside = navigationInset + dimens.screenPadding * 2
    // Read through a derived state: the window's height changing (the keyboard's slide) doesn't recompose the card.
    val width by remember(dimens, density, window, beside, shape) { derivedStateOf { dimens.cardWidth(shape, density, window.value.width - beside) } }
    return width
}

/** [PlezyDimens.gridColumns]' columns, the gap between them; the pixels a whole division leaves go to the first. */
private data class MediaGridCells(val dimens: PlezyDimens, val shape: CardShape, val libraryDensity: Int) : GridCells {
    override fun Density.calculateCrossAxisCellSizes(availableSize: Int, spacing: Int): List<Int> {
        val count = dimens.gridColumns(shape, libraryDensity, availableSize.toDp())
        val cells = (availableSize - spacing * (count - 1)).coerceAtLeast(0)
        return List(count) { cells / count + if (it < cells % count) 1 else 0 }
    }
}

/** Where cell [index] of [count] sits for screen readers: "Row 2 of 5, column 3 of 4" ("Row 2 of 5" in one column). */
private fun position(index: Int, count: Int, columns: Int): String {
    val rows = ((count + columns - 1) / columns).toString()
    val row = (index / columns + 1).toString()
    return if (columns == 1) T.accessibility.rowPosition(row, rows) else T.accessibility.rowColumnPosition(row, rows, (index % columns + 1).toString(), columns.toString())
}

/** A cell's own index (the grid's counts the header's items too), from its key; null for the header and footer. */
private fun LazyGridItemInfo.cell(): Int? = (key as? String)?.let { key ->
    when {
        key.startsWith(SLOT) -> key.removePrefix(SLOT).toIntOrNull()
        CELL in key -> key.substringAfterLast(CELL).toIntOrNull()
        else -> null
    }
}

/**
 * Once each move of [grid] ends, the posters of the two rows past its last shown cell, fetched at a card's artwork size
 * in pixels; the shown cards load their own. A fetch still going when the grid has moved past its poster, or leaves, is
 * cancelled, so it never queues ahead of the posters on screen; one whose poster shows by then goes on, as its card
 * waits for it.
 */
@Composable
private fun PrefetchPosters(grid: LazyGridState, card: (Int) -> MediaCardUi?, shape: CardShape) {
    val context = LocalPlatformContext.current
    val display = LocalArtworkDisplay.current
    val density = LocalDensity.current.density
    val cards by rememberUpdatedState(card)
    LaunchedEffect(grid, shape) {
        // The rows ahead's posters asked for, by key, done or not.
        val asked = HashMap<String, Disposable>()
        try {
            snapshotFlow {
                // Nothing while the grid moves: the decodes would take the CPU from the frames that move it.
                if (grid.isScrollInProgress) return@snapshotFlow null
                val info = grid.layoutInfo
                val cells = info.visibleItemsInfo.filter { it.contentType == CARD || it.contentType == BLANK }
                val sized = cells.firstOrNull { it.contentType == CARD } ?: return@snapshotFlow null
                val first = cells.first().cell() ?: return@snapshotFlow null
                val last = cells.last().cell() ?: return@snapshotFlow null
                // The cards too: a page that loads brings posters to fetch without a move.
                Shown(first..last, last + 1..last + 2 * info.maxSpan, sized.size.width, (sized.size.width / shape.aspectRatio).toInt(), cards)
            }.collect { shown ->
                if (shown == null || shown.width <= 0 || shown.height <= 0) return@collect
                val ahead = shown.ahead.mapNotNull { shown.cards(it)?.primaryArtwork }.associateBy { it.key }
                val onScreen = shown.cells.mapNotNullTo(HashSet()) { shown.cards(it)?.primaryArtwork?.key }
                asked.entries.removeAll { (key, fetch) -> (key !in ahead && key !in onScreen).also { gone -> if (gone) fetch.dispose() } }
                for ((key, artwork) in ahead) {
                    if (key !in asked) asked[key] = prefetchImage(context, artwork, display, density, shown.width, shown.height)
                }
            }
        } finally {
            asked.values.forEach { it.dispose() }
        }
    }
}

/** The [cells] a grid at rest shows and those [ahead] of them. */
private class Shown(val cells: IntRange, val ahead: IntRange, val width: Int, val height: Int, val cards: (Int) -> MediaCardUi?) {
    override fun equals(other: Any?) =
        other is Shown && cells == other.cells && ahead == other.ahead && width == other.width && height == other.height && cards === other.cards

    override fun hashCode() = ahead.hashCode()
}

/** How many items from a grid's end [MediaGrid]'s `onNearEnd` comes. */
private const val NEAR_END_CARDS = 12

/** The cells' content types: a card or row, a cell still loading, the footer. */
private const val CARD = 1
private const val BLANK = 0
private const val MORE = 2

/** A cell's key: its card's id and its index (an item may be at two places), or a blank cell's index. */
private const val CELL = "@"
private const val SLOT = "slot-"
