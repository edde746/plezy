package com.edde746.plezy.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.presentation.layout.CardShape
import com.edde746.plezy.presentation.layout.densityFactor
import com.edde746.plezy.settings.GridSpacing
import com.edde746.plezy.ui.adaptive.WidthClass
import com.edde746.plezy.ui.adaptive.WindowLayout
import kotlin.math.ceil

/** The overscan-safe band along a TV's top and bottom edges: 5 % of its 540 dp height. */
val TvSafeVertical = 27.dp

/**
 * Size tokens for the window at hand ([com.edde746.plezy.ui.adaptive.AdaptiveLayout] provides them): dense on
 * phones, a step roomier on tablets and desktop, larger on TV (10-foot viewing) where focused elements also grow.
 *
 * @param screenPadding the horizontal inset of screen content (TV: overscan-safe).
 * @param gutter the gap between items in a row or grid.
 * @param sectionSpacing the gap between shelves and between groups of a page.
 * @param shelfHeaderGap the gap between a shelf's heading and its cards, well under [sectionSpacing]: the heading
 *   belongs to the row under it.
 * @param posterWidth a grid's poster at the middle library density: on phones and tablets the least, the grid fitting
 *   as many columns of at least it as its width holds; with [gridRoundsUp] the most ([gridColumns]).
 * @param sectionTitleSize a shelf's or group's heading.
 * @param chipHeight a chip's height.
 * @param controlHeight a button's height.
 * @param iconButtonSize a round icon button's diameter.
 * @param controlFocusScale how much a focused button, chip or row grows (TV only; 1 elsewhere).
 * @param posterFocusScale how much a focused poster or thumbnail grows (TV only; 1 elsewhere).
 * @param focusRing the width of the focus ring.
 * @param contentMaxWidth lists and text columns stay this narrow on wide windows, centred
 *   ([com.edde746.plezy.ui.components.contentColumn]).
 * @param gridRoundsUp on TV and desktop, grids round their columns up under a most width instead of fitting columns of
 *   at least a width, which fills a big screen with larger cards.
 * @param device in Force TV mode on a device that isn't a TV, the device's own tokens, which its grids size from
 *   ([gridColumns]).
 */
@Immutable
data class PlezyDimens(
    val screenPadding: Dp,
    val gutter: Dp,
    val sectionSpacing: Dp,
    val shelfHeaderGap: Dp,
    val posterWidth: Dp,
    val sectionTitleSize: TextUnit,
    val chipHeight: Dp,
    val controlHeight: Dp,
    val iconButtonSize: Dp,
    val controlFocusScale: Float,
    val posterFocusScale: Float,
    val focusRing: Dp,
    val contentMaxWidth: Dp,
    val gridRoundsUp: Boolean = false,
    val device: PlezyDimens? = null,
) {
    /** Whether focused elements grow (TV). */
    val focusGrows: Boolean get() = controlFocusScale > 1f

    /**
     * The columns of a grid of [shape] cards [width] wide (its width less its padding) at the library density setting
     * ([density], 1 most compact to 5 most comfortable), the [gutter] between them. On phones and tablets as many as
     * fit, each at least [posterWidth] at the middle setting, from 20 % narrower to 20 % wider (a square card 1.2
     * posters, a wide one 1.9). With [gridRoundsUp] as few as keep each at most [posterWidth] at the middle setting,
     * from a third narrower to a third wider (a square card as wide as a poster, a wide one 1.9 times). Wide cards
     * stand at least two across: one would take the whole width. With [device] (Force TV mode on a device that isn't a
     * TV), wide cards stand as many across as in the device's own grid and posters and squares as many as are each at
     * least 1.2 times the device's own, so they read from across a room.
     */
    fun gridColumns(shape: CardShape, density: Int, width: Dp): Int {
        device?.let { own ->
            if (shape == CardShape.WIDE) return own.gridColumns(shape, density, width)
            val least = own.cardWidth(shape, density, width) * 1.2f
            return ((width + gutter) / (least + gutter)).toInt().coerceAtLeast(1)
        }
        val factor = densityFactor(density).toFloat()
        val columns = if (gridRoundsUp) {
            val most = posterWidth * (2f / 3f + 2f / 3f * factor) * (if (shape == CardShape.WIDE) 1.9f else 1f)
            ceil(width / (most + gutter)).toInt()
        } else {
            val shaped = when (shape) {
                CardShape.POSTER -> 1f
                CardShape.SQUARE -> 1.2f
                CardShape.WIDE -> 1.9f
            }
            ((width + gutter) / (posterWidth * shaped * (0.8f + 0.4f * factor) + gutter)).toInt()
        }
        return columns.coerceAtLeast(if (shape == CardShape.WIDE) 2 else 1)
    }

    /**
     * The width of a card of [shape] across [width] at the library density setting ([density]): a column of
     * [gridColumns]. A grid's cards are its columns; a row's are the columns of a grid across the screen's content
     * width ([com.edde746.plezy.ui.components.rowCardWidth]), so a row's card is the card of its View all grid.
     */
    fun cardWidth(shape: CardShape, density: Int, width: Dp): Dp {
        val columns = gridColumns(shape, density, width)
        return ((width - gutter * (columns - 1)) / columns).coerceAtLeast(0.dp)
    }

    companion object {
        /**
         * The tokens for [layout] on [device], the form factor the device itself has. A TV layout on a handheld or a
         * desktop (Force TV mode) sizes its grids from the device's own ([PlezyDimens.device]).
         */
        fun of(
            layout: WindowLayout,
            device: FormFactor = layout.formFactor,
            gridSpacing: GridSpacing = GridSpacing.NORMAL,
        ): PlezyDimens {
            if (layout.formFactor != FormFactor.TV) return own(layout)
            val tv = own(layout, gridSpacing)
            return if (device == FormFactor.TV) tv else tv.copy(device = own(WindowLayout(device, layout.widthClass)))
        }

        /** The tokens of [layout]'s own form factor. */
        private fun own(layout: WindowLayout, gridSpacing: GridSpacing = GridSpacing.NORMAL): PlezyDimens = when {
            layout.formFactor == FormFactor.TV -> {
                val tvGutter = when (gridSpacing) {
                    GridSpacing.TIGHT -> 8.dp
                    GridSpacing.NORMAL -> 16.dp
                    GridSpacing.SPACIOUS -> 22.dp
                }
                PlezyDimens(
                    // Keep Android TV 5% overscan-safe horizontal margin (48dp) and 48dp focusable controls while
                    // preserving tighter vertical section/header density.
                    screenPadding = 48.dp, gutter = tvGutter, sectionSpacing = 16.dp, shelfHeaderGap = 4.dp, posterWidth = 105.dp,
                    sectionTitleSize = 20.sp, chipHeight = 40.dp, controlHeight = 48.dp, iconButtonSize = 48.dp,
                    controlFocusScale = 1.05f, posterFocusScale = 1.06f, focusRing = 2.dp, contentMaxWidth = 1100.dp,
                    gridRoundsUp = true,
                )
            }
            layout.widthClass == WidthClass.COMPACT -> PlezyDimens(
                screenPadding = 16.dp, gutter = 10.dp, sectionSpacing = 16.dp, shelfHeaderGap = 4.dp, posterWidth = 104.dp,
                sectionTitleSize = 18.sp, chipHeight = 32.dp, controlHeight = 40.dp, iconButtonSize = 40.dp,
                controlFocusScale = 1f, posterFocusScale = 1f, focusRing = 2.dp, contentMaxWidth = 600.dp,
            )
            layout.formFactor == FormFactor.DESKTOP -> PlezyDimens(
                screenPadding = 24.dp, gutter = 12.dp, sectionSpacing = 20.dp, shelfHeaderGap = 4.dp, posterWidth = 210.dp,
                sectionTitleSize = 18.sp, chipHeight = 32.dp, controlHeight = 40.dp, iconButtonSize = 40.dp,
                controlFocusScale = 1f, posterFocusScale = 1f, focusRing = 2.dp, contentMaxWidth = 960.dp,
                gridRoundsUp = true,
            )
            else -> PlezyDimens(
                screenPadding = 24.dp, gutter = 12.dp, sectionSpacing = 16.dp, shelfHeaderGap = 4.dp, posterWidth = 120.dp,
                sectionTitleSize = 18.sp, chipHeight = 32.dp, controlHeight = 40.dp, iconButtonSize = 40.dp,
                controlFocusScale = 1f, posterFocusScale = 1f, focusRing = 2.dp, contentMaxWidth = 760.dp,
            )
        }
    }
}

val LocalPlezyDimens = staticCompositionLocalOf { PlezyDimens.of(WindowLayout(FormFactor.DESKTOP, WidthClass.EXPANDED)) }
