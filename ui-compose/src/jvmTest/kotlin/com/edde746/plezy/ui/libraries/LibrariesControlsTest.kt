package com.edde746.plezy.ui.libraries

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.edde746.plezy.model.LibraryFirstCharacter
import com.edde746.plezy.presentation.layout.CardShape
import com.edde746.plezy.presentation.libraries.AlphaJump
import com.edde746.plezy.presentation.libraries.BooleanFilterState
import com.edde746.plezy.presentation.libraries.LibraryTab
import com.edde746.plezy.presentation.libraries.alphaLetterDown
import com.edde746.plezy.ui.TvFrame
import com.edde746.plezy.ui.components.BooleanFilterRow
import com.edde746.plezy.ui.components.FilterFieldRow
import dev.edde746.focus.rememberFocusMemory
import com.edde746.plezy.ui.movieCard
import com.edde746.plezy.ui.theme.LocalAppearance
import com.edde746.plezy.ui.theme.TvSafeVertical
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * The Libraries screen's controls under a keyboard or remote: a yes/no filter, Exclude, the alphabet bar, and focus
 * handed back when a tab empties.
 */
@OptIn(ExperimentalTestApi::class)
class LibrariesControlsTest {
    /** A yes/no filter is one focus stop: Right steps Any, Yes, No and round to Any; Left steps back. */
    @Test
    fun aYesNoFilterStepsWithLeftAndRightAsOneFocusStop() = runComposeUiTest {
        var value by mutableStateOf(BooleanFilterState.ANY)
        setContent {
            TvFrame {
                BooleanFilterRow("Unwatched", value, supportsExclusion = true, onChange = { value = it }, modifier = Modifier.testTag("row"))
            }
        }
        onNodeWithTag("row").requestFocus()
        // The navigation's button and the row.
        onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Focused)).assertCountEquals(2)
        key(Key.DirectionRight)
        assertEquals(BooleanFilterState.YES, value)
        key(Key.DirectionRight)
        assertEquals(BooleanFilterState.NO, value)
        key(Key.DirectionRight)
        assertEquals(BooleanFilterState.ANY, value)
        key(Key.DirectionLeft)
        assertEquals(BooleanFilterState.NO, value)
        onNodeWithTag("row").assertIsFocused()
    }

    /**
     * A set filter reads bold, its name and its value, one at Any plain; at any width its row keeps its height as it
     * turns bold: a yes/no field's, and a field with a page as a long pick comes and goes.
     */
    @Test
    fun aSetFilterIsBoldAndKeepsItsRowsHeight() = runComposeUiTest {
        val label = "Unwatched episodes still in progress"
        val field = "Content rating of the episodes"
        var value by mutableStateOf(BooleanFilterState.ANY)
        var picked by mutableStateOf<String?>(null)
        var width by mutableStateOf(400.dp)
        setContent {
            TvFrame {
                Column(Modifier.width(width)) {
                    BooleanFilterRow(label, value, supportsExclusion = true, onChange = {}, modifier = Modifier.testTag("row"))
                    FilterFieldRow(field, picked, onClick = {}, modifier = Modifier.testTag("field"))
                }
            }
        }
        fun weight(text: String): FontWeight? {
            val layouts = mutableListOf<TextLayoutResult>()
            onNodeWithText(text, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            return layouts.single().layoutInput.style.fontWeight
        }
        assertNotEquals(FontWeight.SemiBold, weight(label))
        assertNotEquals(FontWeight.SemiBold, weight("Any"))
        value = BooleanFilterState.YES
        assertEquals(FontWeight.SemiBold, weight(label))
        assertEquals(FontWeight.SemiBold, weight("Yes"))
        assertNotEquals(FontWeight.SemiBold, weight(field))
        picked = "Action, Adventure, Comedy, Drama"
        assertEquals(FontWeight.SemiBold, weight(field))
        fun height(tag: String) = onNodeWithTag(tag).getUnclippedBoundsInRoot().let { it.bottom - it.top }
        for (dp in 160..400 step 4) {
            width = dp.dp
            value = BooleanFilterState.ANY
            picked = null
            val plain = height("row")
            val unset = height("field")
            value = BooleanFilterState.YES
            picked = "Action, Adventure, Comedy, Drama"
            assertEquals(plain, height("row"), "at $dp dp")
            assertEquals(unset, height("field"), "at $dp dp")
        }
    }

    /** A field that can't be negated steps between Any and Yes alone. */
    @Test
    fun aFieldThatCannotBeNegatedStepsBetweenAnyAndYes() = runComposeUiTest {
        var value by mutableStateOf(BooleanFilterState.YES)
        setContent { TvFrame { BooleanFilterRow("In progress", value, supportsExclusion = false, onChange = { value = it }, modifier = Modifier.testTag("row")) } }
        onNodeWithTag("row").requestFocus()
        key(Key.DirectionRight)
        assertEquals(BooleanFilterState.ANY, value)
    }

    /** Exclude: one focus stop, Right excludes and Left includes. */
    @Test
    fun excludeIsOneStopLeftIncludesRightExcludes() = runComposeUiTest {
        var excluded by mutableStateOf(false)
        setContent { TvFrame { IncludeExcludeRow(excluded, onChange = { excluded = it }, modifier = Modifier.testTag("pair")) } }
        onNodeWithTag("pair").requestFocus()
        key(Key.DirectionRight)
        assertEquals(true, excluded)
        key(Key.DirectionLeft)
        assertEquals(false, excluded)
        onNodeWithTag("pair").assertIsFocused()
    }

    /** A bar too short for 40 letters asks for the rows that fit, a line of text tall each, and draws a run as a dot. */
    @Test
    fun aLongAlphabetIsThinnedToTheRowsThatFit() = runComposeUiTest {
        var asked = 0
        var line = 0.dp
        setContent {
            TvFrame {
                line = with(LocalDensity.current) { MaterialTheme.typography.labelSmall.lineHeight.toDp() }
                Box(Modifier.height(400.dp + BarPadding)) {
                    AlphaJumpBar(LONG.letters, null, rows = { asked = it; LONG.rows(it) }, Modifier, onJump = {}, onSettle = {}, onExit = {})
                }
            }
        }
        assertEquals((400.dp / line).toInt(), asked)
        onNode(hasContentDescription("Alphabet navigation")).assertIsDisplayed()
        onAllNodes(hasText(LONG.letters[0])).assertCountEquals(1)
        onAllNodes(hasText(LONG.letters[1])).assertCountEquals(0)
        onAllNodes(hasText("•")).assertCountEquals(LONG.rows(asked).count { it.size > 1 })
    }

    /**
     * A bar two lines tall holds the 40 letters in one run: its row carries 31 actions, as many as Compose on Android
     * takes on a node, from its first letter to its last.
     */
    @Test
    fun aRunOfMoreThan31LettersCarries31ActionsFromItsFirstLetterToItsLast() = runComposeUiTest {
        val jumps = mutableListOf<String>()
        setContent {
            TvFrame {
                val line = with(LocalDensity.current) { MaterialTheme.typography.labelSmall.lineHeight.toDp() }
                Box(Modifier.height(line * 2 + BarPadding)) {
                    AlphaJumpBar(LONG.letters, null, rows = { LONG.rows(it) }, Modifier, onJump = { jumps += it }, onSettle = {}, onExit = {})
                }
            }
        }
        val run = onNode(hasContentDescription("L0–L39"))
        val actions = run.fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(31, actions.size)
        assertEquals(LETTERS.first(), actions.first().label)
        assertEquals(LETTERS.last(), actions.last().label)
        assertEquals(actions.map { it.label }.distinct(), actions.map { it.label })
        assertTrue(actions.last().action())
        assertEquals(listOf(LETTERS.last()), jumps)
    }

    /**
     * The alphabet's 27 letters: all of them where each gets a line of text, however tight (a TV's bar); in a landscape
     * phone's shorter bar, only the rows that fit, none over another, while a drag down the bar crosses every letter
     * in order whatever its height, the letter under the finger shown in its run's row while the finger is down.
     */
    @Test
    fun aDragDownTheAlphabetReachesEveryLetterWhateverItsHeight() = runComposeUiTest {
        val jumps = mutableListOf<String>()
        var lines by mutableStateOf(27)
        setContent {
            TvFrame {
                val line = with(LocalDensity.current) { MaterialTheme.typography.labelSmall.lineHeight.toDp() }
                // Rows of a line each, and the bar's padding.
                Box(Modifier.height(line * lines + BarPadding + 0.5.dp)) {
                    AlphaJumpBar(ALPHABET, null, rows = { MEDIA_BROWSER.rows(it) }, Modifier, onJump = { jumps += it }, onSettle = {}, onExit = {})
                }
            }
        }
        ALPHABET.forEach { onAllNodes(hasText(it)).assertCountEquals(1) }
        for (height in listOf(27, 20, 14, 9, 5, 2)) {
            lines = height
            waitForIdle()
            jumps.clear()
            onNodeWithContentDescription("Alphabet navigation").performTouchInput {
                down(Offset(centerX, 0f))
                for (step in 1..540) moveTo(Offset(centerX, this.height * step / 540f))
                up()
            }
            assertEquals(ALPHABET, jumps, "$height lines")
        }

        // A letter the bar has no room to draw, inside a run's row: shown in its row while the finger rests on it.
        lines = 14
        waitForIdle()
        val rows = MEDIA_BROWSER.rows(14)
        val hidden = rows.first { it.size > 1 }[1]
        onAllNodes(hasText(hidden)).assertCountEquals(0)
        val at = (0 until 1000).filter { alphaLetterDown(rows, it / 1000.0) == hidden }.average() / 1000
        jumps.clear()
        onNodeWithContentDescription("Alphabet navigation").performTouchInput {
            down(Offset(centerX, 0f))
            moveTo(Offset(centerX, height * at.toFloat()))
        }
        onAllNodes(hasText(hidden)).assertCountEquals(1)
        onNodeWithContentDescription("Alphabet navigation").performTouchInput { up() }
        assertEquals(hidden, jumps.last())
        onAllNodes(hasText(hidden)).assertCountEquals(0)
    }

    /** Each of the alphabet's 27 letters sits inside the bar whatever fraction of a pixel its height leaves each row. */
    @Test
    fun everyLetterSitsInsideTheBarWhateverItsHeight() = runComposeUiTest {
        var row by mutableStateOf(0.dp)
        setContent {
            TvFrame {
                Box(Modifier.height(row * ALPHABET.size + BarPadding)) {
                    AlphaJumpBar(ALPHABET, null, rows = { MEDIA_BROWSER.rows(it) }, Modifier, onJump = {}, onSettle = {}, onExit = {})
                }
            }
        }
        for (tenths in 0..9) {
            row = 20.dp + (tenths / 10f).dp
            waitForIdle()
            val bar = onNodeWithContentDescription("Alphabet navigation").getUnclippedBoundsInRoot()
            ALPHABET.forEach {
                val letter = onNode(hasText(it)).getUnclippedBoundsInRoot()
                assertTrue(letter.top >= bar.top && letter.bottom <= bar.bottom, "$it at $row a row: $letter outside $bar")
            }
        }
    }

    /**
     * The current letter, inside a run's row on a short bar, shows there marked; a tap anywhere on that row picks it
     * (Jellyfin and Emby: again, which clears it), and the rows stay where they were.
     */
    @Test
    fun aTapOnARunShowingTheCurrentLetterPicksIt() = runComposeUiTest {
        val jumps = mutableListOf<String>()
        val rows = MEDIA_BROWSER.rows(14)
        val run = rows.indexOfFirst { it.size > 1 }
        val current = rows[run].last()
        setContent {
            TvFrame {
                val line = with(LocalDensity.current) { MaterialTheme.typography.labelSmall.lineHeight.toDp() }
                Box(Modifier.height(line * 14 + BarPadding + 0.5.dp)) {
                    AlphaJumpBar(ALPHABET, current, rows = { MEDIA_BROWSER.rows(it) }, Modifier, onJump = { jumps += it }, onSettle = {}, onExit = {})
                }
            }
        }
        onNode(hasText(current) and SemanticsMatcher.expectValue(SemanticsProperties.Selected, true)).assertExists()
        onNodeWithContentDescription("Alphabet navigation").performTouchInput {
            // The row's top, where a drag would find the run's first letter.
            click(Offset(centerX, height * (run + 0.05f) / rows.size))
        }
        assertEquals(listOf(current), jumps)
        onAllNodes(hasText("•")).assertCountEquals(rows.count { it.size > 1 } - 1)
    }

    private fun ComposeUiTest.showEmptyAlphabetGrid(
        currentLetter: () -> String?,
        onLetter: (String) -> Int?,
        filterLetter: () -> String? = { null },
        onClearLetter: () -> Unit = {},
        empty: (@Composable () -> Unit)? = null,
    ) = setContent {
        TvFrame {
            val memory = rememberFocusMemory()
            val focus = remember { LibrariesFocus(memory) }
            Box(Modifier.size(900.dp, 600.dp)) {
                PagedItemsGrid(
                    tab = LibraryTab.BROWSE,
                    focus = focus,
                    total = 0,
                    card = { null },
                    shape = CardShape.POSTER,
                    appearance = LocalAppearance.current,
                    onMissing = {},
                    onClick = {},
                    onLongClick = {},
                    letters = ABC,
                    currentLetter = currentLetter(),
                    onLetter = onLetter,
                    filterLetter = filterLetter(),
                    onClearLetter = onClearLetter,
                    empty = empty,
                )
            }
        }
    }

    /** A letter that leaves nothing to show (Jellyfin, Emby) keeps the bar beside the message, so the letter can be cleared. */
    @Test
    fun aLetterThatLeavesNothingKeepsTheBarBesideTheMessage() = runComposeUiTest {
        val picks = mutableStateListOf<String>()
        showEmptyAlphabetGrid(currentLetter = { "Q" }, onLetter = { picks += it; null }) { Text("No titles start with Q") }
        onNodeWithText("No titles start with Q").assertIsDisplayed()
        onNodeWithContentDescription("Alphabet navigation").assertIsDisplayed()
        // The marked letter is one button named by its letter, selected.
        onNode(hasText("Q") and SemanticsMatcher.expectValue(SemanticsProperties.Selected, true)).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf("Q"), picks.toList())
    }

    /** The letter filter's 'Starting with M · Clear' sits over the grid alone: the bar's letters stay where they were. */
    @Test
    fun theLetterFilterOverTheGridLeavesTheBarInPlace() = runComposeUiTest {
        var filtered by mutableStateOf<String?>(null)
        var cleared = 0
        showEmptyAlphabetGrid(
            currentLetter = { filtered },
            onLetter = { filtered = it; null },
            filterLetter = { filtered },
            onClearLetter = { cleared++; filtered = null },
        )
        val bar = onNodeWithContentDescription("Alphabet navigation").getUnclippedBoundsInRoot()
        val ends = listOf("A", "Z").map { onNodeWithText(it).getUnclippedBoundsInRoot() }
        filtered = "M"
        waitForIdle()
        onNodeWithText("Starting with M · Clear").assertIsDisplayed()
        assertEquals(bar, onNodeWithContentDescription("Alphabet navigation").getUnclippedBoundsInRoot(), "the bar keeps its place")
        assertEquals(ends, listOf("A", "Z").map { onNodeWithText(it).getUnclippedBoundsInRoot() }, "no letter moves")
        onNodeWithText("Starting with M · Clear").performClick()
        waitForIdle()
        assertEquals(1, cleared)
        assertTrue(onAllNodesWithText("Starting with M · Clear").fetchSemanticsNodes().isEmpty())
    }

    /**
     * Up and Down move the bar's highlight from the current letter and jump once it has rested; Enter jumps at once;
     * Left leaves the bar for the grid.
     */
    @Test
    fun theAlphabetBarsKeysMoveJumpAndLeave() = runComposeUiTest {
        val jumps = mutableStateListOf<String>()
        var exits = 0
        setContent {
            TvFrame {
                Box(Modifier.size(40.dp, 500.dp)) {
                    AlphaJumpBar(ABC, "C", rows = { ABC.map(::listOf) }, Modifier, onJump = { jumps += it }, onSettle = { jumps += it }, onExit = { exits++ })
                }
            }
        }
        onNodeWithContentDescription("Alphabet navigation").requestFocus()
        onNodeWithContentDescription("Alphabet navigation").assertIsFocused()
        mainClock.autoAdvance = false
        key(Key.DirectionDown)
        key(Key.DirectionDown)
        // A key press takes some of the clock itself, so the jump is checked before and after a full rest.
        assertEquals(emptyList(), jumps.toList(), "before the debounce")
        mainClock.advanceTimeBy(ALPHA_KEY_DEBOUNCE_MS)
        assertEquals(listOf("E"), jumps.toList(), "after the debounce")

        key(Key.DirectionUp)
        key(Key.Enter)
        assertEquals(listOf("E", "D"), jumps.toList(), "after Enter")
        mainClock.advanceTimeBy(ALPHA_KEY_DEBOUNCE_MS * 2)
        assertEquals(listOf("E", "D"), jumps.toList(), "Enter cancels the pending jump")

        key(Key.DirectionLeft)
        assertEquals(1, exits, "Left leaves")
    }

    /** A jump from the focused bar that reloads the list (Jellyfin, Emby) leaves the bar focused once it shows again. */
    @Test
    fun theAlphabetBarKeepsFocusThroughAReloadingJump() = runComposeUiTest {
        var loading by mutableStateOf(false)
        setContent {
            TvFrame {
                val memory = rememberFocusMemory()
                val focus = remember { LibrariesFocus(memory) }
                Box(Modifier.size(900.dp, 600.dp)) {
                    if (loading) {
                        Text("loading")
                    } else {
                        PagedItemsGrid(
                            tab = LibraryTab.BROWSE,
                            focus = focus,
                            total = 3,
                            card = { movieCard("m$it") },
                            shape = CardShape.POSTER,
                            appearance = LocalAppearance.current,
                            onMissing = {},
                            onClick = {},
                            onLongClick = {},
                            letters = ABC,
                            onLetter = { loading = true; null },
                        )
                    }
                }
            }
        }
        onNodeWithContentDescription("Alphabet navigation").requestFocus()
        key(Key.Enter)
        onNodeWithText("loading").assertIsDisplayed()
        loading = false
        waitForIdle()
        onNodeWithContentDescription("Alphabet navigation").assertIsFocused()
    }

    /**
     * Select on the letter the bar's Down has already jumped to keeps it, through the reload that jump made (Jellyfin,
     * Emby: picking the shown letter again clears it); a second Select picks it again.
     */
    @Test
    fun selectOnTheLetterTheBarAlreadyJumpedToKeepsIt() = runComposeUiTest {
        var loading by mutableStateOf(false)
        val picks = mutableStateListOf<String>()
        setContent {
            TvFrame {
                val memory = rememberFocusMemory()
                val focus = remember { LibrariesFocus(memory) }
                Box(Modifier.size(900.dp, 600.dp)) {
                    if (loading) {
                        Text("loading")
                    } else {
                        PagedItemsGrid(
                            tab = LibraryTab.BROWSE,
                            focus = focus,
                            total = 3,
                            card = { movieCard("m$it") },
                            shape = CardShape.POSTER,
                            appearance = LocalAppearance.current,
                            onMissing = {},
                            onClick = {},
                            onLongClick = {},
                            letters = ABC,
                            currentLetter = picks.lastOrNull(),
                            onLetter = { picks += it; loading = true; null },
                        )
                    }
                }
            }
        }
        onNodeWithContentDescription("Alphabet navigation").requestFocus()
        key(Key.DirectionDown)
        mainClock.advanceTimeBy(ALPHA_KEY_DEBOUNCE_MS * 2)
        onNodeWithText("loading").assertIsDisplayed()
        loading = false
        waitForIdle()
        onNodeWithContentDescription("Alphabet navigation").assertIsFocused()
        assertEquals(listOf("B"), picks.toList(), "Down jumps")

        key(Key.DirectionCenter)
        assertEquals(listOf("B"), picks.toList(), "Select keeps the letter jumped to")

        key(Key.DirectionCenter)
        assertEquals(listOf("B", "B"), picks.toList(), "a second Select picks it again")
    }

    /** Focus in a tab whose reload leaves nothing goes back to the chip rather than dropping out. */
    @Test
    fun focusInATabThatEmptiesGoesBackToItsChip() = runComposeUiTest {
        var shown by mutableStateOf(true)
        setContent {
            TvFrame {
                val chip = remember { FocusRequester() }
                Column {
                    Text("chip", Modifier.focusRequester(chip).focusable().testTag("chip"))
                    Box(Modifier.handsFocusBack(shown) { chip.requestFocus() }) {
                        if (shown) Text("item", Modifier.focusable().testTag("item"))
                    }
                }
            }
        }
        onNodeWithTag("item").requestFocus()
        shown = false
        waitForIdle()
        onNodeWithTag("chip").assertIsFocused()
    }

    private fun ComposeUiTest.key(key: Key) {
        onRoot().performKeyInput { pressKey(key) }
        waitForIdle()
    }

    private companion object {
        val ABC = ('A'..'Z').map { it.toString() }
        val ALPHABET = listOf("#") + ABC
        val LETTERS = (0 until 40).map { "L$it" }
        val LONG = AlphaJump(LETTERS.map { LibraryFirstCharacter(it, it, 1) })
        val MEDIA_BROWSER = AlphaJump(AlphaJump.JELLYFIN_ALPHABET)
    }
}

/** The alphabet bar's padding on TV: 8 dp above, the overscan-safe band below. */
private val BarPadding = 8.dp + TvSafeVertical
