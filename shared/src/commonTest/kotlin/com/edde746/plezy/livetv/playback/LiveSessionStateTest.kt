@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.edde746.plezy.livetv.playback

import com.edde746.plezy.livetv.CaptureBuffer
import com.edde746.plezy.model.MediaSubtitleTrack
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration

/** Replacement failure deferral, the subtitle re-map across tunes, and the live clock's calibration and anchoring. */
class LiveSessionStateTest {
    private fun track(id: Int, index: Int? = null, languageCode: String? = null) =
        MediaSubtitleTrack(id = id, index = index, languageCode = languageCode, selected = false, forced = false)

    // Replacement failure deferral

    @Test
    fun aFailureOfTheStreamBeingReplacedIsNotDeferred() {
        val state = LiveSessionState()
        val token = state.beginReplacement()
        assertFalse(state.deferReplacementFailure(), "the zap still tunes: the old stream is the one failing")
        state.streamGeneration++
        assertFalse(state.endReplacement(token, committed = true))
    }

    @Test
    fun aReplacementStreamsFailureRunsOnceTheReplacementCommits() {
        val state = LiveSessionState()
        val token = state.beginReplacement()
        state.streamGeneration++
        assertTrue(state.deferReplacementFailure())
        assertTrue(state.endReplacement(token, committed = true))
        assertFalse(state.endReplacement(token, committed = true), "consumed: a second end doesn't replay it")
    }

    @Test
    fun anUncommittedReplacementDropsItsParkedFailure() {
        val state = LiveSessionState()
        val token = state.beginReplacement()
        state.streamGeneration++
        assertTrue(state.deferReplacementFailure())
        assertFalse(state.endReplacement(token, committed = false))
    }

    @Test
    fun aFailureIsDroppedWhenANewerStreamReplacedTheFailedOne() {
        val state = LiveSessionState()
        val token = state.beginReplacement()
        state.streamGeneration++
        assertTrue(state.deferReplacementFailure())
        state.streamGeneration++
        assertFalse(state.endReplacement(token, committed = true))
    }

    @Test
    fun aSupersededReplacementCannotEndTheNewerOne() {
        val state = LiveSessionState()
        val stale = state.beginReplacement()
        val current = state.beginReplacement()
        state.streamGeneration++
        assertTrue(state.deferReplacementFailure())
        assertFalse(state.endReplacement(stale, committed = true))
        assertTrue(state.endReplacement(current, committed = true))
    }

    @Test
    fun nothingIsDeferredOutsideAReplacement() {
        val state = LiveSessionState()
        state.streamGeneration++
        assertFalse(state.deferReplacementFailure())
    }

    // Subtitle re-map

    @Test
    fun noPreviousSelectionStaysOff() {
        assertNull(LiveSessionState.remapSubtitleSelection(listOf(track(1)), null))
    }

    @Test
    fun theSameStreamIdWins() {
        val tracks = listOf(track(1, languageCode = "fin"), track(2, languageCode = "fin"))
        assertEquals(2, LiveSessionState.remapSubtitleSelection(tracks, track(2, languageCode = "fin"))?.id)
    }

    @Test
    fun aRetuneFallsBackToLanguageAndStreamIndex() {
        val tracks = listOf(track(101, 3, "fin"), track(102, 4, "fin"), track(103, 5, "swe"))
        assertEquals(102, LiveSessionState.remapSubtitleSelection(tracks, track(92, 4, "fin"))?.id)
    }

    @Test
    fun languageAloneMatchesWhenTheIndexMoved() {
        val tracks = listOf(track(101, 3, "swe"), track(102, 4, "fin"))
        assertEquals(102, LiveSessionState.remapSubtitleSelection(tracks, track(92, 9, "fin"))?.id)
    }

    @Test
    fun noEquivalentTrackDropsTheSelection() {
        assertNull(LiveSessionState.remapSubtitleSelection(listOf(track(101, 3, "swe")), track(92, 4, "fin")))
    }

    @Test
    fun adoptingASessionClearsTheSubtitleChoice() {
        val state = LiveSessionState()
        state.selectedSubtitle = track(92, languageCode = "fin")
        state.adoptSession(FakeLivePlaybackSession())
        assertNull(state.selectedSubtitle)
    }

    // Source clock

    @Test
    fun aNonZeroSourceBaselineIsSubtractedFromLaterPositions() = runTest {
        val state = LiveSessionState()
        val calibrated = state.beginClockOpen(7, 1093)
        assertEquals(1093L, state.epochForPosition(52.0), "the target until the first frame")
        assertTrue(state.calibrateClock(7, 47.0))
        assertTrue(calibrated.await())
        assertEquals(1098L, state.epochForPosition(52.0))
    }

    @Test
    fun aSupersededLoadCannotCalibrateOrFailTheLatestOpen() = runTest {
        val state = LiveSessionState()
        val first = state.beginClockOpen(11, 1085)
        val second = state.beginClockOpen(12, 1070)
        assertFalse(first.await())
        assertFalse(state.calibrateClock(11, 52.0))
        state.failClock(11)
        assertTrue(state.calibrateClock(12, 40.0))
        assertTrue(second.await())
        assertEquals(1075L, state.epochForPosition(45.0))
    }

    @Test
    fun aFailedLoadEndsItsOpen() = runTest {
        val state = LiveSessionState()
        val calibrated = state.beginClockOpen(7, 1093)
        state.failClock(7)
        assertFalse(calibrated.await())
        assertFalse(state.calibrating)
        assertFalse(state.calibrateClock(7, 47.0))
    }

    @Test
    fun twoBackwardSkipsCompoundFromTheCalibratedSourceClock() = runTest {
        val state = LiveSessionState().apply { streamStartEpoch = 1000.0 }
        var position = 100.0
        val requested = mutableListOf<Long>()
        val accumulator = LiveSeekAccumulator(
            scope = backgroundScope,
            seek = { target ->
                requested += target
                val load = requested.size.toLong()
                val result = state.beginClockOpen(load, target)
                val firstFrame = if (load == 1L) 52.0 else 40.0
                state.calibrateClock(load, firstFrame)
                position = firstFrame + 5
                result.await()
            },
            currentEpoch = { state.epochForPosition(position) },
            bounds = { LiveSeekBounds(0, 2000) },
            debounce = Duration.ZERO,
        )
        accumulator.seekBy(-15)
        runCurrent()
        assertEquals(listOf(1085L), requested)
        assertEquals(1090L, state.epochForPosition(position))
        accumulator.seekBy(-15)
        runCurrent()
        assertEquals(listOf(1085L, 1075L), requested)
        assertEquals(1080L, state.epochForPosition(position))
    }

    // Stream anchor

    private val capture = CaptureBuffer(1000.0, 0.0, 40.0)

    @Test
    fun anOpenAtTheEdgeAnchorsOnTheCaptureEdgeNotTheWallClock() {
        val state = LiveSessionState()
        state.markStreamRestartedAtLiveEdge(capture)
        assertEquals(1040.0, state.streamStartEpoch)
        assertTrue(state.atLiveEdge)
        assertEquals(1050L, state.epochForPosition(10.0))
    }

    @Test
    fun aHeartbeatReanchorsTheClockOnThePlaybackTranscodeOrigin() {
        val state = LiveSessionState().apply { markStreamRestartedAtLiveEdge(capture) }
        val playback = CaptureBuffer(1027.5, 0.033, 12.0)
        assertTrue(state.adoptPlaybackStreamOrigin(playback, state.streamGeneration))
        assertEquals(1048L, state.epochForPosition(20.0))
        assertFalse(state.adoptPlaybackStreamOrigin(playback, state.streamGeneration))
    }

    @Test
    fun aHeartbeatSentBeforeAReopenCannotAnchorTheReplacementStream() {
        val state = LiveSessionState().apply { streamStartEpoch = 1040.0 }
        val stale = state.streamGeneration
        state.streamGeneration++
        state.beginClockOpen(3, 990)
        assertTrue(state.calibrateClock(3, 0.0))
        assertFalse(state.adoptPlaybackStreamOrigin(CaptureBuffer(1027.5, 0.0, 60.0), stale))
        assertEquals(990L, state.epochForPosition(0.0))
    }

    @Test
    fun aHeartbeatCannotReanchorWhileAnOpenCalibrates() {
        val state = LiveSessionState().apply { streamStartEpoch = 1040.0 }
        state.beginClockOpen(3, 990)
        assertFalse(state.adoptPlaybackStreamOrigin(CaptureBuffer(1027.5, 0.0, 60.0), state.streamGeneration))
        assertEquals(990L, state.epochForPosition(5.0))
    }
}
