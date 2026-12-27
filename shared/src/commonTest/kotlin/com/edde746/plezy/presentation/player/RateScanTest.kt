package com.edde746.plezy.presentation.player

import com.edde746.plezy.input.InputEvent
import com.edde746.plezy.input.InputKey
import com.edde746.plezy.input.InputProfile
import com.edde746.plezy.input.KeySource
import com.edde746.plezy.input.PlayerCommand
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

class RateScanTest {
    @Test
    fun aScanSeeksOnFromKeyframeToKeyframeAtTheFirstRateWithTheVideoPausedAndTheControlsUp() = playerTest(InputProfile.TV) {
        playing(position = 100.0, duration = 600.0)
        dispatch(PlayerCommand.Scan(forward = true))
        assertEquals(true, engine.paused.last())
        assertEquals(ScanRate(forward = true, label = null), state.scan)
        assertTrue(state.controlsVisible)
        advance(200.milliseconds)
        advance(200.milliseconds)
        // 8 times the playback each 200 ms: 1.6 s a step, to the keyframe there.
        assertEquals(listOf(101.6 to false, 103.2 to false), engine.seeks.takeLast(2).map { (seconds, exact) -> round(seconds) to exact })
        assertEquals("1:43", timeline.position)
    }

    @Test
    fun selectPlaysOnFromWhereTheScanReached() = playerTest(InputProfile.TV) {
        playing(position = 100.0, duration = 600.0)
        dispatch(PlayerCommand.Scan(forward = false))
        advance(600.milliseconds)
        assertTrue(input(InputEvent.KeyDown(InputKey.SELECT, source = KeySource.REMOTE)))
        input(InputEvent.KeyUp(InputKey.SELECT))
        assertNull(state.scan)
        assertEquals(95.2 to true, engine.seeks.last().let { (seconds, exact) -> round(seconds) to exact })
        assertEquals(false, engine.paused.last())
        val seeks = engine.seeks.size
        advance(1000.milliseconds)
        assertEquals(seeks, engine.seeks.size, "no step after the scan ended")
    }

    @Test
    fun pressesTheSameWayTakeTheNextRateAndPastTheLastPlayOn() = playerTest(InputProfile.TV) {
        playing(position = 100.0, duration = 600.0)
        dispatch(PlayerCommand.Scan(forward = true))
        for (label in listOf("2", "3", "4")) {
            remote(InputKey.RIGHT)
            assertEquals(ScanRate(forward = true, label = label), state.scan)
        }
        advance(200.milliseconds)
        // 96 times the playback: 19.2 s a step.
        assertEquals(119.2, round(engine.seeks.last().first))
        remote(InputKey.RIGHT)
        assertNull(state.scan)
        assertEquals(false, engine.paused.last())
    }

    @Test
    fun pressesTheOtherWayTakeTheRateBeforeAndBeforeTheFirstPlayOn() = playerTest(InputProfile.TV) {
        playing(position = 100.0, duration = 600.0)
        dispatch(PlayerCommand.Scan(forward = false))
        dispatch(PlayerCommand.Scan(forward = false))
        assertEquals(ScanRate(forward = false, label = "2"), state.scan)
        remote(InputKey.RIGHT)
        assertEquals(ScanRate(forward = false, label = null), state.scan)
        remote(InputKey.RIGHT)
        assertNull(state.scan)
        assertEquals(false, engine.paused.last())
    }

    @Test
    fun aRewindReachingTheStartPlaysFromTheStart() = playerTest(InputProfile.TV) {
        playing(position = 3.0, duration = 600.0)
        dispatch(PlayerCommand.Scan(forward = false))
        advance(400.milliseconds)
        assertNull(state.scan)
        assertEquals(0.0 to true, engine.seeks.last())
        assertEquals(false, engine.paused.last())
    }

    @Test
    fun backEndsTheScanWhereItReachedAndTheVideoPlaysOnThere() = playerTest(InputProfile.TV) {
        playing(position = 100.0, duration = 600.0)
        dispatch(PlayerCommand.Scan(forward = true))
        advance(200.milliseconds)
        remote(InputKey.BACK)
        assertNull(state.scan)
        assertEquals(101.6 to true, engine.seeks.last().let { (seconds, exact) -> round(seconds) to exact })
        assertEquals(false, engine.paused.last())
        assertEquals(0, host.closed)
    }

    @Test
    fun pausePlayAndAnotherRemotesReleaseEndTheScan() = playerTest(InputProfile.TV) {
        playing(position = 100.0, duration = 600.0)
        dispatch(PlayerCommand.Scan(forward = true))
        dispatch(PlayerCommand.Pause)
        assertNull(state.scan)
        assertEquals(true, engine.paused.last())
        dispatch(PlayerCommand.Scan(forward = true))
        dispatch(PlayerCommand.TogglePause)
        assertNull(state.scan)
        assertEquals(false, engine.paused.last())
        dispatch(PlayerCommand.Scan(forward = false))
        dispatch(PlayerCommand.EndScan)
        assertNull(state.scan)
        assertEquals(false, engine.paused.last())
    }

    /** Home, or a call: the scan ends where it reached and the video stays paused there, nothing seeking on unseen. */
    @Test
    fun leavingAndTheSystemsPauseEndTheScanPaused() {
        val stops = listOf<PlayerHarness.() -> Unit>({ assertTrue(store.pauseForBackground(), "it plays again on the return") }, { dispatch(PlayerCommand.SystemPause) })
        for (stop in stops) playerTest(InputProfile.TV) {
            playing(position = 100.0, duration = 600.0)
            dispatch(PlayerCommand.Scan(forward = true))
            advance(200.milliseconds)
            stop()
            assertNull(state.scan)
            assertEquals(true, engine.paused.last())
            assertEquals(101.6 to true, engine.seeks.last().let { (seconds, exact) -> round(seconds) to exact })
            val seeks = engine.seeks.size
            advance(1000.milliseconds)
            assertEquals(seeks, engine.seeks.size)
        }
    }

    private fun PlayerHarness.remote(key: InputKey) {
        input(InputEvent.KeyDown(key, source = KeySource.REMOTE))
        input(InputEvent.KeyUp(key))
    }

    private fun round(seconds: Double): Double = kotlin.math.round(seconds * 10) / 10
}
