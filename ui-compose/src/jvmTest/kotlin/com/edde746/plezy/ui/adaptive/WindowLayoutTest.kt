package com.edde746.plezy.ui.adaptive

import androidx.compose.ui.unit.dp
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.ui.theme.PlezyDimens
import kotlin.test.Test
import kotlin.test.assertEquals

/** How the destinations are offered: the TV's column on any TV window, else the window's width decides. */
class WindowLayoutTest {
    @Test
    fun onlyAShrunkenTvInterfaceCompensatesItsOverscanInsets() {
        val tv = WindowLayout(FormFactor.TV, WidthClass.EXPANDED)
        val stock = PlezyDimens.of(tv)
        for (percent in 50..150 step 5) {
            val scale = percent / 100.0
            val tokens = PlezyDimens.of(tv, tvScale = scale)
            val insetScale = minOf(1f, scale.toFloat())
            assertEquals(stock.copy(screenPadding = 48.dp / insetScale, tvSafeVertical = 27.dp / insetScale), tokens)
        }
        for (device in listOf(FormFactor.HANDHELD, FormFactor.DESKTOP)) {
            val own = tv.copy(formFactor = device)
            assertEquals(PlezyDimens.of(own), PlezyDimens.of(own, tvScale = 0.5))
            assertEquals(PlezyDimens.of(tv, device), PlezyDimens.of(tv, device, tvScale = 0.5))
        }
    }

    @Test
    fun shrinkingFrom100To95PercentKeepsASmallerStockInsetAtItsPhysicalSize() {
        val tv = WindowLayout(FormFactor.TV, WidthClass.EXPANDED)
        for (scale in listOf(1.0, 0.95, 0.5)) {
            val tokens = PlezyDimens.of(tv, tvScale = scale)
            assertEquals(48f, tokens.tvVerticalInset(24.dp).value * 2f * scale.toFloat(), 0.001f)
        }
    }

    @Test
    fun aTvAlwaysGetsItsColumnAndOtherWindowsABarOnlyWhenCompact() {
        for (width in WidthClass.entries) assertEquals(NavigationKind.TV_SIDE, WindowLayout(FormFactor.TV, width).navigation)
        assertEquals(NavigationKind.BAR, WindowLayout(FormFactor.HANDHELD, WidthClass.of(412.dp)).navigation)
        assertEquals(NavigationKind.RAIL, WindowLayout(FormFactor.HANDHELD, WidthClass.of(600.dp)).navigation)
        assertEquals(NavigationKind.RAIL, WindowLayout(FormFactor.DESKTOP, WidthClass.of(1280.dp)).navigation)
        assertEquals(NavigationKind.BAR, WindowLayout(FormFactor.DESKTOP, WidthClass.of(599.dp)).navigation)
    }
}
