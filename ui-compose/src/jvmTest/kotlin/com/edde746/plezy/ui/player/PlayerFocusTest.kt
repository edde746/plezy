package com.edde746.plezy.ui.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import com.edde746.plezy.input.PlayerCommand
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.presentation.player.EpisodeButtons
import com.edde746.plezy.presentation.player.PlayerPrompt
import com.edde746.plezy.presentation.player.PromptKind
import com.edde746.plezy.strings.T
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class PlayerFocusTest {
    private val error = testError()

    /**
     * A stream that fails at once (a 404) opens the player with its error already there: on TV the error's first
     * action has focus, so the remote can act on it, rather than the player behind the panel.
     */
    @Test
    fun onTvAnErrorThereAsThePlayerOpensHasFocus() = runComposeUiTest {
        tvPlayer { testPlayerState(error = error) }
        onNodeWithText(T.player.error.retry).assertIsFocused()
    }

    /** An error that comes while the TV controls have focus takes it to Retry, so the remote's first Select retries. */
    @Test
    fun onTvAnErrorTakesFocusFromTheControlsAndSelectRetries() = runComposeUiTest {
        val commands = mutableListOf<PlayerCommand>()
        var state by mutableStateOf(testPlayerState())
        player(FormFactor.TV, onCommand = { commands += it }) { state }
        state = state.copy(error = error)
        onNodeWithText(T.player.error.retry).assertIsFocused()
        press(Key.Enter)
        runOnIdle { assertEquals(listOf<PlayerCommand>(PlayerCommand.Retry), commands) }
    }

    /**
     * Previous on the second episode plays the first, which has none before it: the focused button turns off. It keeps
     * its place and focus, dimmed, so the remote goes on from where it was; a press on it does nothing.
     */
    @Test
    fun onTvTheFocusedPreviousTurningOffKeepsFocusDimmed() = runComposeUiTest {
        val probe = PlayerProbe()
        val commands = mutableListOf<PlayerCommand>()
        var state by mutableStateOf(testPlayerState())
        player(FormFactor.TV, probe = probe, onCommand = { commands += it }) { state }
        waitForIdle()
        assertEquals("player.playPause", probe.focused)
        repeat(3) { press(Key.DirectionLeft) }
        assertEquals("player.previous", probe.focused)
        state = state.copy(episodes = EpisodeButtons(previous = false, next = true))
        waitForIdle()
        assertEquals("player.previous", probe.focused)
        press(Key.DirectionCenter)
        runOnIdle { assertTrue(PlayerCommand.PreviousEpisode !in commands, "an off Previous pressed: $commands") }
        press(Key.DirectionRight)
        assertEquals("player.previousChapter", probe.focused)
    }

    /**
     * Previous and Next going (the series has this episode alone) leaves focus on the row: on play/pause from one of
     * them, where it was from any other button; and them coming moves it nowhere.
     */
    @Test
    fun onTvPreviousAndNextGoingAndComingKeepFocusInTheRow() = runComposeUiTest {
        val probe = PlayerProbe()
        var state by mutableStateOf(testPlayerState(episodes = EpisodeButtons(previous = false, next = false)))
        player(FormFactor.TV, probe = probe) { state }
        for ((presses, before, after) in listOf(Triple(3, "player.previous", "player.playPause"), Triple(1, "player.rewind", "player.rewind"))) {
            repeat(presses) { press(Key.DirectionLeft) }
            assertEquals(before, probe.focused)
            state = state.copy(episodes = null)
            waitForIdle()
            assertEquals(after, probe.focused, "them gone")
            state = state.copy(episodes = EpisodeButtons(previous = false, next = true))
            waitForIdle()
            assertEquals(after, probe.focused, "them back")
        }
    }

    /**
     * With the controls up and the player itself holding focus (where Android puts focus that dropped), a D-pad key
     * takes focus to play/pause; the player has no neighbour to move to, so the key would do nothing.
     */
    @Test
    fun onTvAKeyWithTheControlsUpAndNoneFocusedFocusesPlayPause() = runComposeUiTest {
        val probe = PlayerProbe()
        tvPlayer(probe) { testPlayerState() }
        onNode(playerItself, useUnmergedTree = true).requestFocus().assertIsFocused()
        assertEquals(null, probe.focused)
        press(Key.DirectionUp)
        assertEquals("player.playPause", probe.focused)
    }

    /** On the desktop a skip button that comes or goes leaves the control the keyboard is on alone. */
    @Test
    fun onTheDesktopAPromptLeavesTheFocusedControlFocused() = runComposeUiTest {
        val probe = PlayerProbe()
        var state by mutableStateOf(testPlayerState())
        player(FormFactor.DESKTOP, probe = probe) { state }
        waitForIdle()
        onNodeWithContentDescription(T.common.pause).requestFocus()
        waitForIdle()
        assertEquals("player.playPause", probe.focused)
        val intro = PlayerPrompt(PromptKind.INTRO, lead = null, text = "Skip intro", progress = null, secondsLeft = null, command = PlayerCommand.SkipSegment, withControls = false)
        for (prompt in listOf(intro, null)) {
            state = state.copy(prompt = prompt)
            waitForIdle()
            assertEquals("player.playPause", probe.focused, "$prompt")
        }
    }

    /** The player's own focus target: the outermost one, around the video and every control. */
    private val playerItself = SemanticsMatcher("the player itself") { node ->
        SemanticsActions.RequestFocus in node.config && generateSequence(node.parent) { it.parent }.none { SemanticsActions.RequestFocus in it.config }
    }
}
