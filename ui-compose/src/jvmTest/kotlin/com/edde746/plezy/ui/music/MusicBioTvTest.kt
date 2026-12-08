package com.edde746.plezy.ui.music

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import com.edde746.plezy.presentation.browse.PlaceholderKind
import com.edde746.plezy.presentation.music.MusicHeaderUi
import com.edde746.plezy.ui.TvFrame
import kotlin.test.Test
import kotlin.test.assertTrue

/** On TV an artist's bio opens whole in a sheet, its text focused, and Down scrolls through it. */
@OptIn(ExperimentalTestApi::class)
class MusicBioTvTest {
    @Test
    fun theBioOpensInASheetThatDownScrolls() = runComposeUiTest {
        val bio = (1..80).joinToString("\n") { "Line $it of the artist history" }
        setContent {
            TvFrame {
                MusicDetailHeader(MusicHeaderUi("Artist", artwork = null, bio = bio), PlaceholderKind.ARTIST, 160, onArtist = null, actions = {})
            }
        }
        waitForIdle()
        onNode(hasText(bio)).performClick()
        waitForIdle()
        // The sheet's text, focused: the header's three lines can't take focus.
        val text = onNode(hasText(bio) and isFocused())
        val top = text.fetchSemanticsNode().positionInRoot.y
        onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        waitForIdle()
        text.assertIsFocused()
        val after = text.fetchSemanticsNode().positionInRoot.y
        assertTrue(after < top, "Down scrolls the bio")
    }
}
