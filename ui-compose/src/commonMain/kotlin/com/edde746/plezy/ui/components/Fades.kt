package com.edde746.plezy.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.edde746.plezy.ui.theme.PlezyColors

/**
 * Gradient stops taking [color] from alpha [from] at [start] to alpha [to] at [end] (either way round), eased at both
 * ends ([eased]): the fade meets what lies past its ends without a change of slope, so it shows no edge there. Every
 * backdrop's fade is one of these.
 */
internal fun fadeStops(color: Color, start: Float, end: Float, from: Float, to: Float = 0f): Array<Pair<Float, Color>> {
    val stops = Array(FADE_STEPS + 1) { i ->
        val t = i / FADE_STEPS.toFloat()
        (start + (end - start) * t) to color.copy(alpha = from + (to - from) * eased(t))
    }
    return if (end < start) stops.reversedArray() else stops
}

/**
 * The dimming of a narrow page's picture across its top (a media item's, a catalog title's) towards the page's [color],
 * every length from the picture's top, [height] its own: behind the status bar's icons 0.6 at the very top, 0.55 at the
 * bar's foot ([statusBar]), clear at [statusFoot] (Back and the cast button have circles of their own); the picture
 * itself through the middle; then behind
 * the title, which starts at [titleTop]. A [logo] keeps the picture until there and fades to 0.85 at [titleFoot] (the
 * line under the logo's box). A name (large and bold: 3:1) has [TITLE_SCRIM] behind it, eased in over the length of its
 * first line above it, and 0.85 from that line's foot ([titleFoot]), so the lines under it read ≥4.5:1 even on a white or
 * a black picture. The page's colour at the foot.
 */
internal fun heroScrimStops(color: Color, height: Float, statusBar: Float, statusFoot: Float, titleTop: Float, titleFoot: Float, logo: Boolean): Array<Pair<Float, Color>> {
    // A short window's picture can end above the title's foot: the fade then ends at the picture's.
    val bar = (statusBar / height).coerceAtMost(1f)
    val barFoot = (statusFoot / height).coerceIn(bar, 1f)
    val foot = (titleFoot / height).coerceIn(barFoot, 1f)
    val title = (titleTop / height).coerceIn(barFoot, foot)
    val top = fadeStops(color, 0f, bar, from = 0.6f, to = 0.55f) + fadeStops(color, bar, barFoot, from = 0.55f)
    val behind = if (logo) {
        fadeStops(color, title, foot, from = 0f, to = TEXT_SCRIM)
    } else {
        fadeStops(color, (2 * title - foot).coerceAtLeast(barFoot), title, from = 0f, to = TITLE_SCRIM) +
            fadeStops(color, title, foot, from = TITLE_SCRIM, to = TEXT_SCRIM)
    }
    return top + behind + fadeStops(color, foot, 1f, from = TEXT_SCRIM, to = 1f)
}

/** How dark [heroScrimStops] is behind a name: its first line stands ≥3:1 in every theme. */
private const val TITLE_SCRIM = 0.52f

/** How dark [heroScrimStops] is from the line under the title on: muted text stands ≥4.5:1 in every theme. */
private const val TEXT_SCRIM = 0.85f

/** A fade's share done at [t] of its way (smoothstep): flat at both ends. */
internal fun eased(t: Float): Float = t * t * (3 - 2 * t)

/** The straight pieces of a [fadeStops] curve: enough that a fade across a TV's width shows no corners. */
private const val FADE_STEPS = 16

/**
 * A sheet's scrolling list's edges: while [above] (a row of the list is hidden above its top or cut there past its
 * label's margin: [hidesRowsAbove]) the sheet's surface lies over the list's top [SCROLL_EDGE_FADE], easing out to clear
 * ([fadeStops]), so the rows above read as cut off rather than as the list's start; while [below] ([hidesRowsBelow]) the
 * same over its bottom, so the rows below read as more to come (TV's sort panels). A row whose label shows whole is
 * never faded for an edge that holds nothing more: a faded label reads as disabled.
 */
@Composable
internal fun Modifier.scrollEdgeFades(above: () -> Boolean, below: () -> Boolean): Modifier {
    val color = PlezyColors.Surface
    return drawWithCache {
        val fade = SCROLL_EDGE_FADE.toPx().coerceAtMost(size.height)
        if (fade <= 0f) return@drawWithCache onDrawWithContent { drawContent() }
        val top = size.height - fade
        val fadeSize = Size(size.width, fade)
        val topBrush = Brush.verticalGradient(*fadeStops(color, 0f, 1f, from = 1f), startY = 0f, endY = fade)
        val bottomBrush = Brush.verticalGradient(*fadeStops(color, 1f, 0f, from = 1f), startY = top, endY = size.height)
        onDrawWithContent {
            drawContent()
            if (above()) drawRect(topBrush, size = fadeSize)
            if (below()) drawRect(bottomBrush, topLeft = Offset(0f, top), size = fadeSize)
        }
    }
}

/** The height of a [scrollEdgeFades] fade, which a focused row is kept clear of. */
internal val SCROLL_EDGE_FADE = 40.dp

/**
 * Whether a row of this list is hidden above its top, or cut there by more than the list's padding (a sheet list's is
 * its rows' focus reach, under their label's margin): not just its top padding scrolled away, or a row's margin.
 */
internal fun LazyListState.hidesRowsAbove(): Boolean {
    val info = layoutInfo
    val first = info.visibleItemsInfo.firstOrNull() ?: return false
    return first.index > 0 || first.offset < info.viewportStartOffset - info.beforeContentPadding
}

/** Whether a row of this list is hidden below its bottom, or cut there by more than the list's padding. */
internal fun LazyListState.hidesRowsBelow(): Boolean {
    val info = layoutInfo
    val last = info.visibleItemsInfo.lastOrNull() ?: return false
    return last.index < info.totalItemsCount - 1 || last.offset + last.size > info.viewportEndOffset + info.afterContentPadding
}

/** Whether a scrolling column padded by [paddingPx] at both ends hides a row above its top or cuts it past [paddingPx]. */
internal fun ScrollState.hidesRowsAbove(paddingPx: Int): Boolean = value > 2 * paddingPx

/** Whether a scrolling column padded by [paddingPx] at both ends hides a row below its bottom or cuts it past [paddingPx]. */
internal fun ScrollState.hidesRowsBelow(paddingPx: Int): Boolean = value < maxValue - 2 * paddingPx
