package com.edde746.plezy.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.edde746.plezy.presentation.browse.CardLink
import com.edde746.plezy.presentation.browse.MediaCardUi
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.ui.TvFrame
import com.edde746.plezy.ui.card
import com.edde746.plezy.ui.movieCard
import dev.edde746.focus.FocusVisibility
import dev.edde746.focus.LocalFocusVisibility
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The text of a card under a finger or a mouse: a tap opens the item, or the detail its link names, and a long press or
 * a right click opens the item's menu, on a link too.
 */
@OptIn(ExperimentalTestApi::class)
class CardTextTouchTest {
    private val calls = mutableListOf<String>()

    @Test
    fun theTextUnderAPosterIsTheCardsOwn() = runComposeUiTest {
        poster(movieCard("m1", TITLE).copy(caption = "2024"))
        everyGesture(title())
        assertEquals(listOf("open", "menu", "menu"), calls)
    }

    @Test
    fun aLinkedTitleOpensItsDetailAndHoldingItTheMenu() = runComposeUiTest {
        poster(movieCard("m1", TITLE).copy(caption = "2024", titleLink = Route.Home))
        everyGesture(title())
        assertEquals(listOf("link", "menu", "menu"), calls)
    }

    @Test
    fun aLinkedSeasonOpensItsDetailAndHoldingItTheMenu() = runComposeUiTest {
        poster(movieCard("m1", TITLE).copy(caption = "S2 E5", captionLink = CardLink("S2", Route.Home)))
        everyGesture(caption())
        assertEquals(listOf("link", "menu", "menu"), calls)
    }

    @Test
    fun holdingALinkedTitleInAListRowOpensTheMenu() = runComposeUiTest {
        frame { MediaRow(movieCard("m1", TITLE).copy(titleLink = Route.Home), { calls += "open" }, Modifier.testTag(TAG), onLongClick = { calls += "menu" }) }
        val inset = with(density) { RowInset.toPx() }
        val row = onNodeWithTag(TAG)
        val artwork = (row.fetchSemanticsNode().size.height - inset * 2) * 2 / 3
        everyGesture(Offset(inset * 2 + artwork + inset / 2, row.fetchSemanticsNode().size.height / 2f))
        assertEquals(listOf("link", "menu", "menu"), calls)
    }

    /** A tap, a long press and a right click at [at] in the element tagged [TAG]. */
    private fun ComposeUiTest.everyGesture(at: Offset) {
        onNodeWithTag(TAG).performTouchInput { click(at) }
        // Past the time in which a second tap would make a double one.
        mainClock.advanceTimeBy(1_000)
        onNodeWithTag(TAG).performTouchInput { longClick(at) }
        mainClock.advanceTimeBy(1_000)
        onNodeWithTag(TAG).performMouseInput { rightClick(at) }
        waitForIdle()
    }

    /** A point on the title under the poster's artwork, in the card. */
    private fun ComposeUiTest.title(): Offset {
        val whole = onNodeWithTag(TAG).fetchSemanticsNode().boundsInRoot
        val artwork = onNode(card(TITLE)).fetchSemanticsNode().boundsInRoot
        // The gap under the artwork on TV, then well into the first line.
        return with(density) { Offset(8f, artwork.bottom - whole.top + 18f * density) }
    }

    /** A point on the caption, the card's last line. */
    private fun ComposeUiTest.caption(): Offset {
        val whole = onNodeWithTag(TAG).fetchSemanticsNode().boundsInRoot
        return with(density) { Offset(6f, whole.height - 6f * density) }
    }

    private fun ComposeUiTest.poster(item: MediaCardUi) =
        frame { PosterCard(item, { calls += "open" }, Modifier.testTag(TAG), onLongClick = { calls += "menu" }) }

    /** [content] as a touch or a pointer uses it: no focus shows, and links open. */
    private fun ComposeUiTest.frame(content: @Composable () -> Unit) {
        setContent {
            TvFrame {
                CompositionLocalProvider(LocalFocusVisibility provides FocusVisibility(false), LocalOpenRoute provides { calls += "link" }) { content() }
            }
        }
        waitForIdle()
    }

    private companion object {
        const val TITLE = "Movie One"
        const val TAG = "card"
    }
}
