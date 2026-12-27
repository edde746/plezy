package com.edde746.plezy.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.model.MediaSort
import com.edde746.plezy.presentation.browse.SortMenu
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.TvFrame
import com.edde746.plezy.ui.adaptive.AdaptiveLayout
import com.edde746.plezy.ui.theme.PlezyTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The sort chip of Libraries and every View all: its menu shows the directions from its first open, leads with Clear
 * once an order is picked, and on TV opens with focus on the order shown; on a phone the chip names the order beside a
 * long title too, which wraps to a second line instead.
 */
@OptIn(ExperimentalTestApi::class)
class SortChipTest {
    private var menu by mutableStateOf(SortMenu(FIELDS))
    private val picks = mutableListOf<Int>()

    @Test
    fun `the directions show on the first open while the page keeps its own order`() = runComposeUiTest {
        setContent { TvFrame { Sort() } }
        onNode(hasContentDescription(T.libraries.sort)).performClick()
        waitForIdle()
        val rows = listOf(T.libraries.ascending, T.libraries.descending, T.libraries.sortBy) + FIELDS.map { it.title }
        val tops = rows.map { onNode(hasText(it)).getBoundsInRoot().top }
        assertEquals(tops.sorted(), tops, "the rows in the order $rows")
        onAllNodes(hasText(T.common.clear)).assertCountEquals(0)
        // Nothing is checked: the focus starts on the first order, as Libraries' starts on the order in effect.
        onNode(isFocused()).assert(hasText(FIELDS[0].title))
        onNode(hasText(T.libraries.descending)).performClick()
        assertEquals(listOf(1), picks, "Descending")
    }

    @Test
    fun `on TV a picked order leads with clear and opens on the order shown`() = runComposeUiTest {
        menu = SortMenu(FIELDS, sort = FIELDS[1], descending = true)
        setContent { TvFrame { Sort() } }
        onNode(hasContentDescription("${T.libraries.sortBy}: ${FIELDS[1].title}, ${T.libraries.descending}")).performClick()
        waitForIdle()
        // Date Added is the chip's text too.
        val rows = listOf(T.common.clear, T.libraries.ascending, T.libraries.descending, T.libraries.sortBy, FIELDS[0].title, FIELDS[2].title)
        val tops = rows.map { onNode(hasText(it)).getBoundsInRoot().top }
        assertEquals(tops.sorted(), tops, "the rows in the order $rows")
        onNode(isFocused()).assert(hasText(FIELDS[1].title))
    }

    @Test
    fun `the pages own order is shown checked without clear`() = runComposeUiTest {
        menu = SortMenu(FIELDS, own = FIELDS[1], ownDescending = true)
        setContent { TvFrame { Sort() } }
        onNode(hasContentDescription("${T.libraries.sortBy}: ${FIELDS[1].title}, ${T.libraries.descending}")).performClick()
        waitForIdle()
        onAllNodes(hasText(T.common.clear)).assertCountEquals(0)
        onNode(isFocused()).assert(hasText(FIELDS[1].title))
    }

    @Test
    fun `on a phone the chip names the order beside a long title which wraps`() = runComposeUiTest {
        setContent {
            PlezyTheme {
                Box(Modifier.size(412.dp, 300.dp)) {
                    AdaptiveLayout(FormFactor.HANDHELD) {
                        ScreenHeader(LONG_TITLE, onBack = {}, titleLines = 2) { Sort() }
                    }
                }
            }
        }
        for (order in listOf(null) + FIELDS) {
            menu = SortMenu(FIELDS, sort = order)
            waitForIdle()
            assertTrue(onAllNodes(hasText(order?.title ?: T.libraries.sort), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(), "the chip names ${order?.title ?: "no order"}")
            val layouts = mutableListOf<TextLayoutResult>()
            onAllNodes(hasText(LONG_TITLE), useUnmergedTree = true).fetchSemanticsNodes().single().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
            assertEquals(2, layouts.single().lineCount, "the title wraps to a second line beside ${order?.title ?: "no order"}")
            assertTrue(!layouts.single().isLineEllipsized(1), "the title shows whole")
        }
    }

    @Composable
    private fun Sort() {
        SortChip(menu, onPick = { picks += it }, probe = "hubDetail.sort", rows = "hubDetail.sort")
    }

    private companion object {
        val FIELDS = listOf(MediaSort("titleSort", "Title"), MediaSort("addedAt", "Date Added", defaultDirection = "desc"), MediaSort("rating", "Rating"))
        // Two whole lines beside each chip at a phone's width, in the desktop's default font: Windows' is narrower.
        val LONG_TITLE = if (System.getProperty("os.name").startsWith("Windows")) "Recently Added TV Shows" else "Recently Added in TV"
    }
}
