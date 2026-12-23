package com.edde746.plezy.presentation.player

import com.edde746.plezy.data.settings.DeviceSettings
import com.edde746.plezy.input.InputProfile
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.playback.output.DisplayInfo
import com.edde746.plezy.playback.output.OutputPlan
import com.edde746.plezy.playback.output.PlaybackOutput
import com.edde746.plezy.playback.output.PlaybackOutputHost
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlin.time.times

/** One playback following the app into the background and back ([PlayerLifecycle]). */
class PlayerLifecycleTest {
    private class ControlsHost : MediaControlsHost {
        var shown = 0
        var hidden = 0
        var commands: MediaCommandHandler? = null

        override fun show(nowPlaying: NowPlaying, commands: MediaCommandHandler) {
            shown++
            this.commands = commands
        }

        override fun hide() {
            hidden++
        }
    }

    private class DisplayHost : PlaybackOutputHost {
        var restores = 0
        override suspend fun display() = DisplayInfo(modes = emptyList(), current = null, hdrSupported = false, hdrEnabled = false)
        override suspend fun apply(plan: OutputPlan) = true
        override fun restore() {
            restores++
        }
    }

    private class Rig(private val scope: TestScope, policy: BackgroundPolicy, inFront: Boolean = true, opens: Boolean = false) {
        val player = PlayerHarness(scope, PlayerConfig.defaults(InputProfile.TV, doubleClickIntervalMillis = 300)).also { it.session.opens = opens }
        val controlsHost = ControlsHost()
        val controls = MediaControls(player.store, player.session, controlsHost, scope.backgroundScope, scope.testScheduler.timeSource)
        val display = DisplayHost()
        val output = PlaybackOutput(player.session.engineState, flowOf(false), FormFactor.TV, flowOf(DeviceSettings.DEFAULT), display, scope.backgroundScope)
        val foreground = MutableStateFlow(inFront)
        var pictureInPicture = false
        val lifecycle = PlayerLifecycle(
            player.store, player.session, controls, output, policy, { pictureInPicture }, player.host::close, foreground, scope.backgroundScope, player.clock,
        )

        init {
            scope.runCurrent()
        }

        fun background() {
            foreground.value = false
            scope.runCurrent()
        }

        fun back() {
            foreground.value = true
            scope.runCurrent()
        }

        fun advance(duration: Duration) {
            sleep(duration)
            scope.advanceTimeBy(duration)
            scope.runCurrent()
        }

        /** The device sleeps for [duration]: the wall clock goes on, and no delay runs. */
        fun sleep(duration: Duration) {
            player.clock.nowMillis += duration.inWholeMilliseconds
        }

        fun perform(command: MediaCommand) {
            controls.perform(command)
            scope.runCurrent()
        }
    }

    private val phone = BackgroundPolicy.of(FormFactor.HANDHELD, appleTv = false, automotive = false)
    private val androidTv = BackgroundPolicy.of(FormFactor.TV, appleTv = false, automotive = false)
    private val appleTv = BackgroundPolicy.of(FormFactor.TV, appleTv = true, automotive = false)

    private fun lifecycleTest(policy: BackgroundPolicy, body: Rig.() -> Unit) = runTest { Rig(this, policy).body() }

    @Test
    fun `phones TVs and cars pause in the background and only an android TV suspends`() {
        assertEquals(BackgroundPolicy(pauses = true, tv = false, suspends = false), phone)
        assertEquals(BackgroundPolicy(pauses = true, tv = true, suspends = true), androidTv)
        assertEquals(BackgroundPolicy(pauses = true, tv = true, suspends = false), BackgroundPolicy.of(FormFactor.TV, appleTv = true, automotive = false))
        assertEquals(BackgroundPolicy(pauses = false, tv = false, suspends = false), BackgroundPolicy.of(FormFactor.DESKTOP, appleTv = false, automotive = false))
        assertTrue(BackgroundPolicy.of(FormFactor.DESKTOP, appleTv = false, automotive = true).pauses, "a car pauses whatever it calls itself")
    }

    @Test
    fun `a phone pauses the playing video in the background and plays it again rewound once back`() = lifecycleTest(phone) {
        player.sessionInfo { it.copy(rewindOnResumeSeconds = 5) }
        player.playing(position = 100.0)

        background()
        assertEquals(listOf(true), player.engine.paused)
        assertEquals(1, controlsHost.hidden, "the media controls go")
        val shown = controlsHost.shown
        perform(MediaCommand.Play)
        perform(MediaCommand.TogglePause)
        player.position(120.0)
        assertEquals(listOf(true), player.engine.paused, "nothing the system's controls send starts it")
        assertEquals(shown, controlsHost.shown, "nothing is published while away")
        assertTrue(lifecycle.holdsPlayback, "nor does anything else")

        back()
        assertEquals(false, player.engine.paused.last())
        assertEquals(115.0, player.engine.seeks.last().first)
        assertTrue(controlsHost.shown > shown, "the controls are back")
        assertEquals(0, player.session.suspendCalls)
    }

    @Test
    fun `a video still opening as the app leaves opens paused and plays once back`() = lifecycleTest(phone) {
        player.session.opens = true
        background()
        assertEquals(listOf(true), player.engine.paused)
        assertEquals(1, controlsHost.hidden)
        back()
        assertEquals(listOf(true, false), player.engine.paused)
    }

    @Test
    fun `the next episode opening as the app leaves opens paused and plays once back`() = lifecycleTest(phone) {
        player.playing()
        // The old file is paused while the next one resolves.
        player.engineState { it.copy(paused = true) }
        player.sessionInfo { it.copy(resolving = true) }
        player.session.opens = true
        background()
        assertEquals(listOf(true), player.engine.paused)
        back()
        assertEquals(listOf(true, false), player.engine.paused)
    }

    @Test
    fun `a video opened with the app already away opens paused and plays once in front`() = runTest {
        with(Rig(this, phone, inFront = false, opens = true)) {
            assertEquals(listOf(true), player.engine.paused)
            back()
            assertEquals(listOf(true, false), player.engine.paused)
        }
    }

    @Test
    fun `a video paused before the background stays paused once back`() = lifecycleTest(phone) {
        player.playing()
        player.dispatch(com.edde746.plezy.input.PlayerCommand.Pause)
        background()
        back()
        assertEquals(listOf(true), player.engine.paused)
    }

    @Test
    fun `the system stopping playback still reaches it in the background`() = lifecycleTest(phone) {
        player.playing()
        background()
        perform(MediaCommand.Stop)
        assertEquals(1, player.host.closed)
    }

    @Test
    fun `a desktop plays on behind other windows`() = lifecycleTest(BackgroundPolicy.of(FormFactor.DESKTOP, appleTv = false, automotive = false)) {
        player.playing()
        background()
        advance(60.seconds)
        assertEquals(emptyList(), player.engine.paused)
        assertEquals(0, controlsHost.hidden)
    }

    @Test
    fun `picture in picture keeps the video playing`() = lifecycleTest(phone) {
        player.playing()
        pictureInPicture = true
        background()
        assertFalse(lifecycle.holdsPlayback)
        assertEquals(emptyList(), player.engine.paused)
        assertEquals(0, controlsHost.hidden)
        back()
        assertEquals(emptyList(), player.engine.paused)
    }

    @Test
    fun `an android TV holds starts and gives the video back after thirty seconds away`() = lifecycleTest(androidTv) {
        player.playing()
        background()
        assertTrue(lifecycle.holdsPlayback)
        advance(PlayerLifecycle.SUSPEND_GRACE - 1.seconds)
        assertEquals(0, player.session.suspendCalls)
        advance(1.seconds)
        assertEquals(1, player.session.suspendCalls)
        assertEquals(1, display.restores, "the display goes back to its own mode")
        advance(5 * PlayerLifecycle.SUSPEND_GRACE)
        assertEquals(1, player.session.suspendCalls, "once")

        back()
        assertFalse(lifecycle.holdsPlayback)
        assertEquals(1, player.session.restores)
    }

    @Test
    fun `a TV away longer than thirty seconds comes back paused where it was until Play`() {
        for (tv in listOf(androidTv, appleTv)) for (live in listOf(false, true)) lifecycleTest(tv) {
            val case = "$tv live $live"
            player.sessionInfo { it.copy(live = live, rewindOnResumeSeconds = 5) }
            player.playing(position = 100.0)
            background()
            advance(PlayerLifecycle.SUSPEND_GRACE + 1.seconds)
            back()
            assertEquals(listOf(true), player.engine.paused, case)
            assertTrue(player.engine.seeks.isEmpty(), case)

            player.dispatch(com.edde746.plezy.input.PlayerCommand.Play)
            assertEquals(listOf(true, false), player.engine.paused, case)
            background()
            advance(5.seconds)
            back()
            assertEquals(listOf(true, false, true, false), player.engine.paused, "$case: a short leave after it plays again")
        }
    }

    @Test
    fun `a TV asleep before the grace ran out comes back paused`() {
        for (tv in listOf(androidTv, appleTv)) for (live in listOf(false, true)) lifecycleTest(tv) {
            player.sessionInfo { it.copy(live = live) }
            player.playing()
            background()
            advance(10.seconds)
            sleep(8.hours)
            back()
            assertEquals(0, player.session.suspendCalls, "$tv live $live")
            assertEquals(listOf(true), player.engine.paused, "$tv live $live")
        }
    }

    @Test
    fun `a TV away for less than thirty seconds plays again`() {
        for (tv in listOf(androidTv, appleTv)) for (live in listOf(false, true)) lifecycleTest(tv) {
            player.sessionInfo { it.copy(live = live, rewindOnResumeSeconds = 5) }
            player.playing(position = 100.0)
            background()
            advance(PlayerLifecycle.SUSPEND_GRACE - 1.seconds)
            back()
            assertEquals(listOf(true, false), player.engine.paused, "$tv live $live")
            assertEquals(if (live) emptyList() else listOf(95.0), player.engine.seeks.map { it.first }, "$tv live $live: live doesn't rewind")
        }
    }

    @Test
    fun `a phone plays again however long it was away`() = lifecycleTest(phone) {
        player.playing()
        background()
        advance(8.hours)
        back()
        assertEquals(listOf(true, false), player.engine.paused)
    }

    @Test
    fun `a TV video that cant be given back yet is asked again a grace later`() = lifecycleTest(androidTv) {
        player.playing()
        player.session.suspends = false
        background()
        advance(PlayerLifecycle.SUSPEND_GRACE)
        assertEquals(1, player.session.suspendCalls)
        assertEquals(0, display.restores)
        player.session.suspends = true
        advance(PlayerLifecycle.SUSPEND_GRACE)
        assertEquals(2, player.session.suspendCalls)
        assertEquals(1, display.restores)
    }

    @Test
    fun `back within the grace nothing was given back`() = lifecycleTest(androidTv) {
        player.playing()
        background()
        advance(10.seconds)
        back()
        advance(PlayerLifecycle.SUSPEND_GRACE)
        assertEquals(0, player.session.suspendCalls)
        assertEquals(0, player.session.restores)
    }

    @Test
    fun `live TV pauses in the background and keeps its stream`() = lifecycleTest(androidTv) {
        player.sessionInfo { it.copy(live = true) }
        player.playing()
        background()
        assertEquals(listOf(true), player.engine.paused)
        advance(5 * PlayerLifecycle.SUSPEND_GRACE)
        assertEquals(0, player.session.suspendCalls)
        assertTrue(lifecycle.holdsPlayback)
    }

    @Test
    fun `a TV closes a video left past its credits instead of pausing it`() {
        for (tv in listOf(androidTv, appleTv)) lifecycleTest(tv) {
            player.playing(position = 590.0)
            player.session.finishes = true
            background()
            assertEquals(1, player.host.closed, "$tv")
            assertEquals(emptyList(), player.engine.paused, "$tv")
            assertFalse(lifecycle.holdsPlayback, "$tv")
            advance(5 * PlayerLifecycle.SUSPEND_GRACE)
            assertEquals(0, player.session.suspendCalls, "$tv")
            back()
            assertEquals(1, player.host.closed, "$tv")
            assertEquals(emptyList(), player.engine.paused, "$tv: nothing plays again")
        }
    }

    @Test
    fun `a TV pauses a video left before its credits and plays it again once back`() = lifecycleTest(androidTv) {
        player.playing(position = 300.0)
        background()
        assertEquals(0, player.host.closed)
        assertEquals(listOf(true), player.engine.paused)
        back()
        assertEquals(0, player.host.closed)
        assertEquals(false, player.engine.paused.last())
    }

    @Test
    fun `a phone pauses a video left past its credits`() = lifecycleTest(phone) {
        player.playing(position = 590.0)
        player.session.finishes = true
        background()
        assertEquals(0, player.host.closed)
        assertEquals(listOf(true), player.engine.paused)
    }

    @Test
    fun `live TV on a TV stays open in the background`() = lifecycleTest(androidTv) {
        player.sessionInfo { it.copy(live = true) }
        player.playing(position = 590.0)
        player.session.finishes = true
        background()
        assertEquals(0, player.host.closed)
        assertEquals(listOf(true), player.engine.paused)
    }

    @Test
    fun `an apple TV holds starts but never gives the video back`() = lifecycleTest(appleTv) {
        player.playing()
        background()
        assertTrue(lifecycle.holdsPlayback)
        advance(5 * PlayerLifecycle.SUSPEND_GRACE)
        assertEquals(0, player.session.suspendCalls)
    }
}
