package com.edde746.plezy.ui.libraries

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.TvFrame
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runComposeUiTest
import com.edde746.plezy.presentation.browse.PlaceholderKind
import com.edde746.plezy.presentation.libraries.FolderRowUi
import com.edde746.plezy.ui.theme.PlezyTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.math.roundToInt
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage

/**
 * A folder row in Browse by folders tells a screen reader whether it is open, and opens or closes on its actions; a
 * remote reaches its Play and Shuffle.
 */
@OptIn(ExperimentalTestApi::class)
class FolderRowSemanticsTest {
    @Test
    fun aFolderReportsAndTogglesItsDisclosure() = runComposeUiTest {
        var expanded by mutableStateOf(false)
        var toggles = 0
        setContent {
            PlezyTheme {
                FolderRow(folder(expanded), playable = false, Modifier, onClick = { toggles++ }, onMenu = {}, onPlay = {})
            }
        }
        val row = onNodeWithText("Holiday 2026")
        row.assert(SemanticsMatcher.keyNotDefined(SemanticsActions.Collapse))
        row.performSemanticsAction(SemanticsActions.Expand)
        runOnIdle { assertEquals(1, toggles) }

        expanded = true
        row.assert(SemanticsMatcher.keyNotDefined(SemanticsActions.Expand))
        row.performSemanticsAction(SemanticsActions.Collapse)
        runOnIdle { assertEquals(2, toggles) }
    }

    /**
     * On TV Right from a folder that plays reaches its Play, then its Shuffle, and Select on them plays; Left from Play
     * goes back to the row. The focused row's fill still reaches under them to its end.
     */
    @Test
    fun onTvRightFromAPlayableFolderReachesPlayAndShuffle() = reachesPlayAndShuffle(LayoutDirection.Ltr)

    /** Right to left, where Play and Shuffle sit at the row's left end: Left reaches them, Right comes back. */
    @Test
    fun onTvInARightToLeftLayoutLeftFromAPlayableFolderReachesPlayAndShuffle() = reachesPlayAndShuffle(LayoutDirection.Rtl)

    private fun reachesPlayAndShuffle(direction: LayoutDirection) = runComposeUiTest {
        val played = mutableListOf<Boolean>()
        setContent {
            TvFrame {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    FolderRow(folder(false), playable = true, Modifier, onClick = {}, onMenu = {}, onPlay = { played += it })
                }
            }
        }
        waitForIdle()
        val toEnd = if (direction == LayoutDirection.Ltr) Key.DirectionRight else Key.DirectionLeft
        val toStart = if (direction == LayoutDirection.Ltr) Key.DirectionLeft else Key.DirectionRight
        val row = onNode(hasText("Holiday 2026") and hasClickAction())
        row.requestFocus().assertIsFocused()
        // As tall as Play and Shuffle with the row's padding, as when they sat inside it.
        row.assertHeightIsAtLeast(48.dp)
        val shuffle = onNode(hasContentDescription(T.common.shuffle) and hasClickAction()).fetchSemanticsNode().boundsInRoot
        // Past Shuffle, inside the row's end: the row's fill while the row has focus.
        val past = with(density) { 4.dp.toPx() }
        val endX = (if (direction == LayoutDirection.Ltr) shuffle.right + past else shuffle.left - past).roundToInt()
        val endY = shuffle.center.y.roundToInt()
        val filled = onRoot().captureToImage().toPixelMap()[endX, endY]
        key(toEnd)
        onNode(hasContentDescription(T.common.play) and hasClickAction()).assertIsFocused()
        assertNotEquals(onRoot().captureToImage().toPixelMap()[endX, endY], filled, "the focused row's fill under its end")
        key(toStart)
        row.assertIsFocused()
        key(toEnd)
        key(Key.DirectionCenter)
        key(toEnd)
        onNode(hasContentDescription(T.common.shuffle) and hasClickAction()).assertIsFocused()
        key(Key.DirectionCenter)
        runOnIdle { assertEquals(listOf(false, true), played) }
    }

    private fun ComposeUiTest.key(key: Key) {
        onRoot().performKeyInput { pressKey(key) }
        waitForIdle()
    }

    @Test
    fun anItemWithoutChildrenHasNoDisclosure() = runComposeUiTest {
        setContent {
            PlezyTheme {
                FolderRow(folder(false).copy(folder = false, expandable = false), playable = false, Modifier, onClick = {}, onMenu = {}, onPlay = {})
            }
        }
        onNodeWithText("Holiday 2026")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.Expand))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.Collapse))
    }

    private fun folder(expanded: Boolean) = FolderRowUi(
        id = "holiday", depth = 0, title = "Holiday 2026", folder = true, expandable = true, expanded = expanded, loading = false,
        subtitle = null, metadata = null, thumb = null, placeholder = PlaceholderKind.entries.first(), wide = false, watched = false,
        blurred = false,
    )
}
