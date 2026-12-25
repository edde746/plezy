package com.edde746.plezy.ui.music

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.edde746.plezy.presentation.music.MusicProgress
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

/**
 * Now Playing's seek bar as screen readers have it: one slider whose value moves in 10 s steps, so the playhead's
 * ticks (four a second) don't send every accessibility service a content change each time.
 */
@OptIn(ExperimentalTestApi::class)
class SeekBarSemanticsTest {
    private val slider = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)

    private fun heard(seconds: Int): SemanticsMatcher {
        val at = MusicProgress(seconds.seconds, 60.seconds)
        return SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "${at.positionLabel}, ${at.remainingLabel}")
    }

    @Test
    fun theSliderHoldsItsValueBetweenTenSecondSteps() = runComposeUiTest {
        val playhead = MutableStateFlow(MusicProgress(21.seconds, 60.seconds))
        val seeks = mutableListOf<Float>()
        setContent { SeekBar(playhead, { _, _ -> }, {}, { seeks += it }) }

        onNode(slider).assert(heard(20))
        playhead.value = MusicProgress(24.seconds, 60.seconds)
        waitForIdle()
        onNode(slider).assert(heard(20))
        onAllNodesWithText("0:24").assertCountEquals(0)
        playhead.value = MusicProgress(31.seconds, 60.seconds)
        waitForIdle()
        onNode(slider).assert(heard(30))

        onNode(slider).performSemanticsAction(SemanticsActions.SetProgress) { it(45f) }
        assertEquals(listOf(0.75f), seeks)
    }

    @Test
    fun aDragLetGoOnTheNextTrackSeeksNothing() = runComposeUiTest {
        val playhead = MutableStateFlow(MusicProgress(21.seconds, 60.seconds, track = "one"))
        val seeks = mutableListOf<Float>()
        setContent { SeekBar(playhead, { _, _ -> }, {}, { seeks += it }) }

        onNode(slider).performTouchInput { down(centerLeft + Offset(20f, 0f)) }
        onNode(slider).performTouchInput { moveTo(center) }
        waitForIdle()
        playhead.value = MusicProgress(0.seconds, 90.seconds, track = "two")
        waitForIdle()
        onNode(slider).performTouchInput { moveTo(center + Offset(30f, 0f)) }
        onNode(slider).performTouchInput { up() }
        waitForIdle()
        assertEquals(emptyList(), seeks)

        onNode(slider).performTouchInput { down(centerLeft + Offset(20f, 0f)) }
        onNode(slider).performTouchInput { moveTo(center) }
        onNode(slider).performTouchInput { up() }
        waitForIdle()
        assertEquals(1, seeks.size)
    }
}
