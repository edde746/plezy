package com.edde746.plezy.ui.detail

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.TvFrame
import com.edde746.plezy.ui.focus.rememberFocusMemory
import kotlin.test.Test
import kotlin.test.assertTrue

/** On TV an overview taller than the screen opens whole in a sheet, its text focused, and Down scrolls through it. */
@OptIn(ExperimentalTestApi::class)
class OverviewTvTest {
    @Test
    fun moreOpensTheOverviewInASheetThatDownScrolls() = runComposeUiTest {
        val overview = (1..80).joinToString("\n") { "Line $it of the plot" }
        setContent {
            TvFrame {
                Overview(overview, "Show", rememberFocusMemory(), up = null)
            }
        }
        waitForIdle()
        onNodeWithText(T.discover.more).performClick()
        waitForIdle()
        // The sheet's text, focused: the page's three lines can't take focus.
        val text = onNode(hasText(overview) and isFocused())
        val top = text.fetchSemanticsNode().positionInRoot.y
        onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        waitForIdle()
        text.assertIsFocused()
        val after = text.fetchSemanticsNode().positionInRoot.y
        assertTrue(after < top, "Down scrolls the overview")
    }
}
