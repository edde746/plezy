package com.edde746.plezy.ui.detail

import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The wide detail page's columns ([wideColumns]) at the usable widths of a 1080p window (1790 dp), a 1440p screen at
 * 125 % (1918 dp) and at 100 % (2430 dp).
 */
class WideColumnsTest {
    @Test
    fun aShowsEpisodesStopAt960DpOnA1080pWindowWithTheirRowsAsUsual() {
        val columns = wideColumns(1790.dp, series = true)
        assertEquals(960.dp, columns.episodes)
        assertEquals(1790.dp - 48.dp - 960.dp, columns.details)
        assertEquals(560.dp, columns.text)
        assertFalse(columns.largeRows)
    }

    @Test
    fun aShowsEpisodesGrowToHalfTheWidthOnA1440pScreenWithLargerRowsAndWiderText() {
        val columns = wideColumns(2430.dp, series = true)
        assertEquals(1215.dp, columns.episodes)
        assertEquals(2430.dp - 48.dp - 1215.dp, columns.details)
        assertEquals(720.dp, columns.text)
        assertTrue(columns.largeRows)
    }

    @Test
    fun theTextStaysAt560DpUntilTheUsableWidthPasses2000Dp() {
        val columns = wideColumns(1918.dp, series = true)
        assertEquals(960.dp, columns.episodes)
        assertEquals(560.dp, columns.text)
        assertFalse(columns.largeRows)
    }

    @Test
    fun aMoviesColumnFillsTheWidthWithItsTextCappedByTheSameRule() {
        assertEquals(WideColumns(details = 1790.dp, text = 560.dp, episodes = 0.dp), wideColumns(1790.dp, series = false))
        assertEquals(WideColumns(details = 2430.dp, text = 720.dp, episodes = 0.dp), wideColumns(2430.dp, series = false))
    }
}
