package com.edde746.plezy.ui.theme

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.settings.GridSpacing
import com.edde746.plezy.ui.adaptive.WidthClass
import com.edde746.plezy.ui.adaptive.WindowLayout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * [PlezyDimens.of] wires [GridSpacing] into TV gutters without altering other TV spacing tokens, non-TV layouts, or
 * Force TV device tokens.
 */
class DimensTest {
    @Test
    fun tvGridSpacingMapsTightNormalAndSpaciousGuttersAndKeepsOtherTvTokensIntact() {
        val layout = WindowLayout(FormFactor.TV, WidthClass.EXPANDED)
        val tight = PlezyDimens.of(layout, gridSpacing = GridSpacing.TIGHT)
        val normal = PlezyDimens.of(layout, gridSpacing = GridSpacing.NORMAL)
        val spacious = PlezyDimens.of(layout, gridSpacing = GridSpacing.SPACIOUS)

        assertEquals(8.dp, tight.gutter)
        assertEquals(16.dp, normal.gutter)
        assertEquals(22.dp, spacious.gutter)
        assertNull(normal.device)

        assertEquals(48.dp, normal.screenPadding)
        assertEquals(24.dp, normal.sectionSpacing)
        assertEquals(6.dp, normal.shelfHeaderGap)
        assertEquals(22.sp, normal.sectionTitleSize)
        assertEquals(48.dp, normal.controlHeight)
        assertEquals(48.dp, normal.iconButtonSize)
    }

    @Test
    fun nonTvLayoutsIgnoreGridSpacing() {
        val layouts = listOf(
            WindowLayout(FormFactor.HANDHELD, WidthClass.COMPACT) to 10.dp,
            WindowLayout(FormFactor.HANDHELD, WidthClass.MEDIUM) to 12.dp,
            WindowLayout(FormFactor.HANDHELD, WidthClass.EXPANDED) to 12.dp,
            WindowLayout(FormFactor.DESKTOP, WidthClass.EXPANDED) to 12.dp,
        )
        for ((layout, expectedGutter) in layouts) {
            val tight = PlezyDimens.of(layout, gridSpacing = GridSpacing.TIGHT)
            val normal = PlezyDimens.of(layout, gridSpacing = GridSpacing.NORMAL)
            val spacious = PlezyDimens.of(layout, gridSpacing = GridSpacing.SPACIOUS)
            assertEquals(expectedGutter, normal.gutter, "$layout")
            assertEquals(normal, tight, "$layout TIGHT should match NORMAL")
            assertEquals(normal, spacious, "$layout SPACIOUS should match NORMAL")
            assertNull(normal.device, "$layout")
        }
    }

    @Test
    fun forceTvAppliesGridSpacingToTvTokensWithoutChangingNonTvDeviceTokens() {
        val layout = WindowLayout(FormFactor.TV, WidthClass.EXPANDED)
        for (device in listOf(FormFactor.DESKTOP, FormFactor.HANDHELD)) {
            val tight = PlezyDimens.of(layout, device = device, gridSpacing = GridSpacing.TIGHT)
            val normal = PlezyDimens.of(layout, device = device, gridSpacing = GridSpacing.NORMAL)
            val spacious = PlezyDimens.of(layout, device = device, gridSpacing = GridSpacing.SPACIOUS)

            assertEquals(8.dp, tight.gutter, "$device TIGHT")
            assertEquals(16.dp, normal.gutter, "$device NORMAL")
            assertEquals(22.dp, spacious.gutter, "$device SPACIOUS")

            val normalDevice = assertNotNull(normal.device, "$device")
            assertEquals(12.dp, normalDevice.gutter, "$device device gutter")
            assertEquals(normalDevice, tight.device, "$device TIGHT device tokens")
            assertEquals(normalDevice, spacious.device, "$device SPACIOUS device tokens")
        }
    }
}
