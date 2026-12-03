package com.edde746.plezy.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.presentation.browse.MediaCardUi
import com.edde746.plezy.presentation.browse.PlaceholderKind
import com.edde746.plezy.presentation.layout.CardShape
import com.edde746.plezy.presentation.theme.Appearance
import com.edde746.plezy.presentation.theme.AppearanceSettings
import com.edde746.plezy.ui.adaptive.AdaptiveLayout
import com.edde746.plezy.ui.theme.LocalAppearance
import com.edde746.plezy.ui.theme.LocalPlezyDimens
import com.edde746.plezy.ui.theme.PlezyTheme
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A card in a row is the size of the card in the grid under the same window (a hub's View all, the library's): for every
 * shape at the most compact and the default density, on a desktop, a phone and a TV.
 */
@OptIn(ExperimentalTestApi::class)
class RowCardWidthTest {
    @Test
    fun aRowsCardIsTheGridsCardForEveryShapeAtTwoDensities() {
        val windows = mapOf(
            FormFactor.DESKTOP to DpSize(1280.dp, 720.dp),
            FormFactor.HANDHELD to DpSize(412.dp, 860.dp),
            FormFactor.TV to DpSize(960.dp, 540.dp),
        )
        for ((formFactor, window) in windows) {
            for (density in listOf(1, 3)) {
                for (shape in CardShape.entries) {
                    val (row, grid) = widths(formFactor, window, density, shape)
                    assertTrue(abs((row - grid).value) <= 1f, "$formFactor density $density $shape: the row's card $row, the grid's $grid")
                }
            }
        }
    }

    @Test
    fun aPhonesWideCardsStandAtLeastTwoAcrossAtEveryDensity() {
        for (width in listOf(320.dp, 360.dp, 412.dp)) for (density in listOf(1, 3, 5)) {
            val (row, grid) = widths(FormFactor.HANDHELD, DpSize(width, 860.dp), density, CardShape.WIDE)
            // The content between the phone's 16 dp sides holds two of them and the gap between.
            val content = width - 32.dp
            assertTrue(row * 2 < content && abs((row - grid).value) <= 1f, "a $width phone at density $density: the row's wide card $row, the grid's $grid, across $content")
        }
    }

    @Test
    fun forceTvPostersAreLargerThanTheDevicesOwnAndItsWideCardsAtMostTwoPosters() {
        val windows = listOf(FormFactor.HANDHELD to DpSize(412.dp, 860.dp), FormFactor.HANDHELD to DpSize(800.dp, 1280.dp), FormFactor.DESKTOP to DpSize(1280.dp, 720.dp))
        for ((device, window) in windows) {
            for (density in listOf(1, 3, 5)) {
                for (shape in listOf(CardShape.POSTER, CardShape.SQUARE)) {
                    val own = widths(device, window, density, shape).first
                    val (row, grid) = widths(FormFactor.TV, window, density, shape, device)
                    assertTrue(row > own && abs((row - grid).value) <= 1f, "$device ${window.width} density $density $shape: Force TV's row card $row, grid card $grid, the device's own $own")
                }
                val poster = widths(FormFactor.TV, window, density, CardShape.POSTER, device).first
                val (wide, grid) = widths(FormFactor.TV, window, density, CardShape.WIDE, device)
                // Two posters and the TV's 16 dp gap between them.
                assertTrue(wide <= poster * 2 + 17.dp && abs((wide - grid).value) <= 1f, "$device ${window.width} density $density: Force TV's wide card $wide, grid card $grid, its poster $poster")
            }
        }
    }

    /**
     * The width of a row's first card and of a grid's first card of [shape] at [density] in a [formFactor] [window], on a
     * [device] of its own form factor (another in Force TV mode).
     */
    private fun widths(formFactor: FormFactor, window: DpSize, density: Int, shape: CardShape, device: FormFactor = formFactor): Pair<Dp, Dp> {
        var widths = 0.dp to 0.dp
        runComposeUiTest {
            val appearance = Appearance.of(AppearanceSettings(libraryDensity = density), formFactor, supporterUnlocked = false)
            val row = cards("row", shape)
            val grid = cards("grid", shape)
            setContent {
                PlezyTheme {
                    Box(Modifier.requiredSize(window)) {
                        AdaptiveLayout(formFactor, device = device) {
                            CompositionLocalProvider(LocalAppearance provides appearance) {
                                Column {
                                    ShelfRow("Row", row, key = { it.id }) { _, card -> PosterCard(card, onClick = {}, shape = shape) }
                                    // A View all's grid: the screen's padding at its sides.
                                    val side = LocalPlezyDimens.current.screenPadding
                                    MediaGrid(grid.size, grid::getOrNull, shape, PaddingValues(horizontal = side), onClick = {}, appearance = appearance)
                                }
                            }
                        }
                    }
                }
            }
            waitForIdle()
            widths = onNodeWithContentDescription("row 0").getBoundsInRoot().width to onNodeWithContentDescription("grid 0").getBoundsInRoot().width
        }
        return widths
    }

    private fun cards(prefix: String, shape: CardShape): List<MediaCardUi> = (0 until 6).map {
        MediaCardUi(id = "$prefix$it", title = "$prefix $it", caption = null, shape = shape, placeholder = PlaceholderKind.MOVIE, artwork = null)
    }
}
