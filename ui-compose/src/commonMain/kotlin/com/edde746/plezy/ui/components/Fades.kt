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
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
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
 * Where a narrow page's picture and headline lie (a media item's, a catalog title's), as on an iPhone, from the page's
 * top under the status bar ([overlap] of it there): the picture 9:16 of the [width] (at most half the [height]) over the
 * status bar's room, which counts as at least the iPhone's (62 of 402 points' width), and 40 more ([picture]); the
 * headline's [head] 96 above that 9:16's foot, at least 12 under the bars' foot ([overlap] and [backButtonSpace]).
 * The title's [slot] is [TITLE_SLOT] tall from there: a name starts at its head, a logo stands on its foot
 * ([slotFoot]), as tall as [logoHeight] lets it: up to [LOGO_HEIGHT], its top at least 8 under the bars' foot. Without
 * a [hasPicture] the headline starts 12 under the bars' foot and a logo has a box of its own there, with no slot.
 */
internal class NarrowHero(width: Dp, height: Dp, overlap: Dp, backButtonSpace: Dp, hasPicture: Boolean) {
    private val room = maxOf(overlap, width * (62f / 402f))
    private val nineSixteen = minOf(width * (9f / 16f), height / 2) + room
    private val barsFoot = overlap + backButtonSpace
    val head = if (hasPicture) maxOf(nineSixteen - 96.dp, barsFoot + 12.dp) else barsFoot + 12.dp
    val picture = nineSixteen + 40.dp
    val slot = TITLE_SLOT.takeIf { hasPicture }
    val slotFoot = head + TITLE_SLOT
    val logoHeight = if (hasPicture) minOf(LOGO_HEIGHT, slotFoot - barsFoot - 8.dp) else LOGO_HEIGHT

    companion object {
        /** The title's place on a narrow page, as tall as a logo is at the least. */
        val TITLE_SLOT = 70.dp

        /** A logo's largest height on a narrow page. */
        val LOGO_HEIGHT = 140.dp
    }
}

/**
 * Lays the content out [height] tall at most, its foot on this element's foot, reaching up past the element's top (a
 * logo standing on [NarrowHero.slotFoot]); the element keeps its own height.
 */
internal fun Modifier.rising(height: Dp): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = height.roundToPx()))
    val own = if (constraints.hasBoundedHeight) constraints.maxHeight else placeable.height
    layout(placeable.width, own) { placeable.place(0, own - placeable.height) }
}

/**
 * The dimming of a narrow page's picture across its top (a media item's, a catalog title's) towards the page's [color],
 * every length from the picture's top, [height] its own, in one soft curve with no edge anywhere: behind the status
 * bar's icons 0.6 at the very top and 0.55 at the bar's foot ([statusBar]); from there easing out to [HERO_LOW], and in
 * one ease back up to 0.85 at [titleFoot], so the lines under the title read ≥4.5:1 even on a white or a black picture.
 * Above a name, which starts at [titleTop], the low lies halfway, or higher where the ease would pass the name's top
 * under [NAME_SCRIM] (the 3:1 its large bold letters need), and on a page too short even for that the low stays darker;
 * [titleFoot] is its first line's foot. Above a [logo] the low lies at the logo's top and
 * [titleFoot] is the line under it. The page's colour at the foot. Every piece is eased at both ends ([softly]), meeting
 * the next with no change of slope.
 */
internal fun heroScrimStops(color: Color, height: Float, statusBar: Float, titleTop: Float, titleFoot: Float, logo: Boolean): Array<Pair<Float, Color>> {
    // A short window's picture can end above the title's foot: the fade then ends at the picture's.
    val bar = (statusBar / height).coerceAtMost(1f)
    val foot = (titleFoot / height).coerceIn(bar, 1f)
    val title = (titleTop / height).coerceIn(bar, foot)
    // The name's top at least halfway along the ease, which is NAME_SCRIM there at the least.
    val low = if (logo) title else minOf((bar + title) / 2, 2 * title - foot).coerceAtLeast(bar)
    val passed = if (logo || foot <= low) 1f else smootherstep((title - low) / (foot - low))
    val lowest = if (logo || passed >= 1f) HERO_LOW else maxOf(HERO_LOW, (NAME_SCRIM - TEXT_SCRIM * passed) / (1 - passed))
    // Without a status bar over it (a window, a tablet's split screen below another app) the top needs nothing.
    val atBar = if (bar > 0f) 0.55f else lowest
    return softly(color, 0f, bar, 0.6f, atBar) + softly(color, bar, low, atBar, lowest) + softly(color, low, foot, lowest, TEXT_SCRIM) +
        softly(color, foot, 1f, TEXT_SCRIM, 1f)
}

/**
 * Stops taking [color] from alpha [from] at [start] to [to] at [end] along smootherstep, flat in slope and in curvature at
 * both ends, in [SOFT_STEPS] pieces, so no join shows as a line.
 */
private fun softly(color: Color, start: Float, end: Float, from: Float, to: Float): Array<Pair<Float, Color>> = Array(SOFT_STEPS + 1) { i ->
    val t = i / SOFT_STEPS.toFloat()
    (start + (end - start) * t) to color.copy(alpha = from + (to - from) * smootherstep(t))
}

/** A fade's share done at [t] of its way, flat in slope and curvature at both ends. */
private fun smootherstep(t: Float): Float = t * t * t * (t * (6 * t - 15) + 10)

private const val SOFT_STEPS = 32

/** How light [heroScrimStops] gets between the status bar and the title. */
internal const val HERO_LOW = 0.2f

/** How dark [heroScrimStops] is at a name's top at the least: its large bold letters stand ≥3:1 in every theme. */
private const val NAME_SCRIM = 0.52f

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
