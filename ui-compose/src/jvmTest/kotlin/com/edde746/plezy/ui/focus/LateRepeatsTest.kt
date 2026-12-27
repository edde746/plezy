package com.edde746.plezy.ui.focus

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyPress
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.edde746.plezy.presentation.music.MusicProgress
import com.edde746.plezy.ui.music.SeekBar
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.time.Duration.Companion.seconds

/**
 * A held arrow's repeats that came late reach a focused seek bar holding that key's press, which counts each as a step of
 * its one seek, so a hold seeks as far however slow the frames; without the press, or with focus elsewhere, they go
 * nowhere.
 */
@OptIn(ExperimentalTestApi::class, InternalComposeUiApi::class)
class LateRepeatsTest {
    private val right = KeyEvent(Key.DirectionRight, KeyEventType.KeyDown)

    @Test
    fun aFocusedSeekBarCountsLateRepeats() = runComposeUiTest {
        val steps = mutableListOf<Pair<Boolean, Boolean>>()
        var ends = 0
        val seekBar = FocusRequester()
        setContent { SeekBar(MutableStateFlow(MusicProgress(20.seconds, 600.seconds)), { f, r -> steps += f to r }, { ends++ }, {}, Modifier.focusRequester(seekBar)) }
        runOnIdle { seekBar.requestFocus() }
        runOnIdle { ends = 0 }
        onRoot().performKeyPress(right)
        runOnIdle {
            LateRepeats.take(right)
            LateRepeats.take(right)
        }
        onRoot().performKeyPress(KeyEvent(Key.DirectionRight, KeyEventType.KeyUp))
        assertEquals(listOf(true to false, true to true, true to true), steps, "the press and both late repeats step the seek")
        assertEquals(1, ends, "one seek, at the release")
    }

    @Test
    fun lateRepeatsGoNowhereWithFocusElsewhere() = runComposeUiTest {
        val steps = mutableListOf<Pair<Boolean, Boolean>>()
        val seekBar = FocusRequester()
        val other = FocusRequester()
        setContent {
            Column {
                SeekBar(MutableStateFlow(MusicProgress(20.seconds, 600.seconds)), { f, r -> steps += f to r }, {}, {}, Modifier.focusRequester(seekBar))
                Box(Modifier.size(40.dp).focusRequester(other).focusable())
            }
        }
        runOnIdle { seekBar.requestFocus() }
        runOnIdle { other.requestFocus() }
        runOnIdle { assertFalse(LateRepeats.take(right), "nothing took the late repeat") }
        assertEquals(emptyList(), steps)
    }

    @Test
    fun aLateRepeatWithoutItsPressGoesNowhere() = runComposeUiTest {
        val steps = mutableListOf<Pair<Boolean, Boolean>>()
        val seekBar = FocusRequester()
        val other = FocusRequester()
        setContent {
            Column {
                SeekBar(MutableStateFlow(MusicProgress(20.seconds, 600.seconds)), { f, r -> steps += f to r }, {}, {}, Modifier.focusRequester(seekBar))
                Box(Modifier.size(40.dp).focusRequester(other).focusable())
            }
        }
        runOnIdle { seekBar.requestFocus() }
        runOnIdle { assertFalse(LateRepeats.take(right), "no press of Right on the seek bar") }
        onRoot().performKeyPress(right)
        runOnIdle { other.requestFocus() }
        runOnIdle { seekBar.requestFocus() }
        runOnIdle { assertFalse(LateRepeats.take(right), "the press went with the focus") }
        assertEquals(listOf(true to false), steps)
    }

    @Test
    fun aLateRepeatFromTheTrackBeforeGoesNowhere() = runComposeUiTest {
        val steps = mutableListOf<Pair<Boolean, Boolean>>()
        val playhead = MutableStateFlow(MusicProgress(20.seconds, 600.seconds, track = "one"))
        val seekBar = FocusRequester()
        setContent { SeekBar(playhead, { f, r -> steps += f to r }, {}, {}, Modifier.focusRequester(seekBar)) }
        runOnIdle { seekBar.requestFocus() }
        onRoot().performKeyPress(right)
        runOnIdle {
            // Before the seek bar has seen the new track.
            playhead.value = MusicProgress(0.seconds, 300.seconds, track = "two")
            assertFalse(LateRepeats.take(right), "the press was the track before's")
        }
        assertEquals(listOf(true to false), steps)
    }
}
