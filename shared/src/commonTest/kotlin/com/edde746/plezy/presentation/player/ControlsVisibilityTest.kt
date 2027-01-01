package com.edde746.plezy.presentation.player

import com.edde746.plezy.downloads.testMediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.input.InputEvent
import com.edde746.plezy.input.InputKey
import com.edde746.plezy.input.InputProfile
import com.edde746.plezy.input.KeySource
import com.edde746.plezy.input.PlayerCommand
import com.edde746.plezy.input.PlayerMenu
import com.edde746.plezy.playback.PlaybackFailure
import dev.edde746.mpv.engine.Chapter
import dev.edde746.mpv.engine.EngineError
import kotlinx.coroutines.flow.update
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class ControlsVisibilityTest {
    @Test
    fun controlsHideAfterTheDelayWhilePlaying() = playerTest {
        playing()
        advance(2999.milliseconds)
        assertTrue(state.controlsVisible)
        advance(1.milliseconds)
        assertFalse(state.controlsVisible)
    }

    @Test
    fun tvAndTouchWaitLonger() = playerTest(InputProfile.TV) {
        playing()
        dispatch(PlayerCommand.ShowControls)
        advance(4999.milliseconds)
        assertTrue(state.controlsVisible)
        advance(1.milliseconds)
        assertFalse(state.controlsVisible)
    }

    @Test
    fun hoverShowsTheControlsAndRestartsTheTimer() = playerTest {
        playing()
        advance(3.seconds)
        assertFalse(state.controlsVisible)
        input(InputEvent.PointerMove)
        assertTrue(state.controlsVisible)
        advance(2.seconds)
        input(InputEvent.PointerMove)
        advance(2999.milliseconds)
        assertTrue(state.controlsVisible)
        advance(1.milliseconds)
        assertFalse(state.controlsVisible)
    }

    @Test
    fun anyKeyWhileTheControlsAreUpRestartsTheTimer() = playerTest(InputProfile.TV) {
        playing()
        dispatch(PlayerCommand.ShowControls)
        advance(4.seconds)
        // Focus navigation among the controls: the store leaves the key to the platform but counts it as activity.
        input(InputEvent.ControlFocus(onControl = true))
        assertFalse(press(InputKey.DOWN))
        advance(4999.milliseconds)
        assertTrue(state.controlsVisible)
        advance(1.milliseconds)
        assertFalse(state.controlsVisible)
    }

    @Test
    fun pausedTheControlsStayUpUntilPlayingAgain() = playerTest {
        playing()
        dispatch(PlayerCommand.TogglePause)
        assertEquals(PlaybackStatus.PAUSED, state.status)
        advance(30.seconds)
        assertTrue(state.controlsVisible)
        dispatch(PlayerCommand.TogglePause)
        advance(2999.milliseconds)
        assertTrue(state.controlsVisible)
        advance(1.milliseconds)
        assertFalse(state.controlsVisible)
    }

    /** Playing with the controls gone by themselves. */
    private fun PlayerHarness.playingHidden() {
        playing()
        advance(10.seconds)
        assertFalse(state.controlsVisible)
    }

    /** The viewer's own pause and play with the controls hidden only flash their symbol: the paused picture stays clear. */
    @Test
    fun theViewersPauseAndPlayLeaveHiddenControlsHidden() {
        val ways = listOf<Triple<String, InputProfile, PlayerHarness.() -> Unit>>(
            Triple("Space", InputProfile.DESKTOP) { press(InputKey.SPACE) },
            Triple("a keyboard's media key", InputProfile.DESKTOP) { press(InputKey.MEDIA_PLAY_PAUSE) },
            Triple("a click on the video", InputProfile.DESKTOP) { input(InputEvent.Click(x = 0.5f)) },
            Triple("a remote's Play/Pause", InputProfile.TV) {
                input(InputEvent.KeyDown(InputKey.MEDIA_PLAY_PAUSE, source = KeySource.REMOTE))
                input(InputEvent.KeyUp(InputKey.MEDIA_PLAY_PAUSE))
            },
            Triple("a headset's key", InputProfile.TOUCH) { press(InputKey.MEDIA_PLAY_PAUSE) },
            Triple("a tap in the middle", InputProfile.TOUCH) { loneTap(CENTRE) },
            Triple("two fingers", InputProfile.TOUCH) { twoFingerTap() },
            Triple("a command (the Mac's menu, Magic Tap)", InputProfile.DESKTOP) { dispatch(PlayerCommand.TogglePause) },
        )
        for ((name, profile, act) in ways) playerTest(profile) {
            playingHidden()
            act()
            assertTrue(state.paused, name)
            assertFalse(state.controlsVisible, "$name pauses under hidden controls")
            assertEquals(TransportFlash(paused = true, serial = 1), state.transportFlash, name)
            advance(30.seconds)
            assertFalse(state.controlsVisible, "$name: still hidden while paused")
            assertNull(state.transportFlash, name)
            assertFalse(state.keepAwake, name)

            act()
            assertFalse(state.paused, name)
            assertFalse(state.controlsVisible, "$name plays on under hidden controls")
            assertEquals(TransportFlash(paused = false, serial = 2), state.transportFlash, name)
        }
    }

    @Test
    fun aPauseThatIsntTheViewersBringsTheControlsUp() {
        val ways = listOf<Pair<String, PlayerHarness.() -> Unit>>(
            "the engine" to { engineState { it.copy(paused = true) } },
            "the system" to { dispatch(PlayerCommand.SystemPause) },
            "the app going to the background" to { store.pauseForBackground() },
            "the sleep timer" to {
                dispatch(PlayerCommand.SetSleepTimer(1))
                advance(1.minutes + SleepTimer.STILL_WATCHING_SECONDS.seconds + 1.seconds)
            },
            "someone else in the room" to {
                store.attachWatch(FakeWatch(canControl = true, canChangeEpisode = false).also { it.routesControls = true })
                start { store.watchPlayer.pause() }
            },
        )
        for ((name, pause) in ways) playerTest(InputProfile.TV) {
            playingHidden()
            pause()
            assertTrue(state.paused, name)
            assertTrue(state.controlsVisible, "$name paused it")
            advance(30.seconds)
            assertTrue(state.controlsVisible, "$name: they stay while paused")
        }
    }

    /** In a room the viewer's pause lands once the room pauses this player: theirs stays hidden, the next one's shows. */
    @Test
    fun inARoomOnlyTheViewersOwnPauseLeavesTheControlsHidden() = playerTest(InputProfile.TV) {
        val watch = FakeWatch(canControl = true, canChangeEpisode = false)
        store.attachWatch(watch)
        watch.routesControls = true
        playingHidden()
        press(InputKey.MEDIA_PLAY_PAUSE)
        assertEquals(listOf("pause"), watch.presses)
        assertFalse(state.paused, "the room hasn't paused it yet")
        start { store.watchPlayer.pause() }
        assertTrue(state.paused)
        assertFalse(state.controlsVisible)

        press(InputKey.MEDIA_PLAY)
        start { store.watchPlayer.play() }
        assertFalse(state.controlsVisible)
        start { store.watchPlayer.pause() }
        assertTrue(state.controlsVisible, "someone else paused it")
    }

    /** The room never answers the viewer's pause: the next one, which isn't theirs, shows the controls. */
    @Test
    fun aPauseTheRoomNeverAnsweredHidesNoOther() {
        val others = listOf<Pair<String, PlayerHarness.(FakeWatch) -> Unit>>(
            "the app going to the background" to { store.pauseForBackground() },
            "the system, the room answering it" to {
                dispatch(PlayerCommand.SystemPause)
                start { store.watchPlayer.pause() }
            },
            "a car that forbids video" to {
                host.playbackAllowed = false
                store.onPlaybackAllowedChanged()
                start { store.watchPlayer.pause() }
            },
            "the system, after the room is gone" to { watch ->
                watch.routesControls = false
                watch.state.value = null
                advance(1.milliseconds)
                dispatch(PlayerCommand.SystemPause)
            },
            "someone else, after a reconnection" to { watch ->
                watch.state.update { it?.copy(reconnecting = "Reconnecting…") }
                advance(1.milliseconds)
                watch.state.update { it?.copy(reconnecting = null) }
                advance(1.milliseconds)
                start { store.watchPlayer.pause() }
            },
        )
        for ((name, pause) in others) playerTest(InputProfile.TV) {
            val watch = FakeWatch(canControl = true, canChangeEpisode = false)
            store.attachWatch(watch)
            watch.routesControls = true
            playingHidden()
            press(InputKey.MEDIA_PAUSE)
            assertFalse(state.paused, name)
            pause(watch)
            assertTrue(state.paused, name)
            assertTrue(state.controlsVisible, "$name paused it")
        }
    }

    /** Pressed twice before the engine reports either: its late reports of both leave the controls hidden too. */
    @Test
    fun aQuickPauseAndPlayLeaveTheControlsHiddenAsTheEngineCatchesUp() = playerTest {
        playingHidden()
        engine.echo = false
        press(InputKey.SPACE)
        press(InputKey.SPACE)
        engineState { it.copy(paused = true) }
        assertFalse(state.controlsVisible)
        engineState { it.copy(paused = false) }
        assertFalse(state.controlsVisible)

        engine.echo = true
        press(InputKey.SPACE)
        advance(5.seconds)
        engine.echo = false
        press(InputKey.SPACE)
        press(InputKey.SPACE)
        engineState { it.copy(paused = false) }
        engineState { it.copy(paused = true) }
        assertTrue(state.paused)
        advance(5.seconds)
        assertFalse(state.controlsVisible)

        engine.echo = true
        press(InputKey.SPACE)
        dispatch(PlayerCommand.SystemPause)
        assertTrue(state.controlsVisible, "the system's pause right after the viewer's play")
    }

    /** Paused as it opened, a file that never came: the next one's pause by the system shows the controls. */
    @Test
    fun aPauseOfAFileThatFailedHidesNoOther() = playerTest(InputProfile.TV) {
        press(InputKey.MEDIA_PAUSE)
        sessionInfo { it.copy(failure = PlaybackFailure.Engine(EngineError("HTTP error 404", httpStatus = 404))) }
        sessionInfo { it.copy(failure = null) }
        dispatch(PlayerCommand.HideControls)
        engineState { it.copy(loaded = true, durationSeconds = 600.0, paused = true) }
        assertTrue(state.controlsVisible)
    }

    /** What the viewer's hidden pause leaves for later: the next pause that isn't theirs shows the controls, and so does the end. */
    @Test
    fun aHiddenPauseIsForItselfAlone() = playerTest(InputProfile.TV) {
        playingHidden()
        press(InputKey.MEDIA_PAUSE)
        press(InputKey.MEDIA_PAUSE)
        press(InputKey.MEDIA_PLAY)
        dispatch(PlayerCommand.SystemPause)
        assertTrue(state.controlsVisible, "the system paused it")

        dispatch(PlayerCommand.HideControls)
        press(InputKey.MEDIA_PLAY)
        press(InputKey.MEDIA_PAUSE)
        assertFalse(state.controlsVisible)
        engineState { it.copy(eof = true) }
        assertTrue(state.controlsVisible, "the end of the file")
    }

    /** Paused while it opens, the file comes up paused, its picture clear. */
    @Test
    fun aPauseWhileTheFileOpensLeavesTheControlsHiddenOnceItIsThere() = playerTest(InputProfile.TV) {
        press(InputKey.MEDIA_PAUSE)
        engineState { it.copy(loaded = true, durationSeconds = 600.0, paused = true) }
        assertEquals(PlaybackStatus.PAUSED, state.status)
        assertFalse(state.controlsVisible)
    }

    /** Over the paused picture what brings the controls up while playing still does, and they stay. */
    @Test
    fun pausedUnderHiddenControlsTheUsualInputsBringThemUp() {
        val ways = listOf<Triple<String, InputProfile, PlayerHarness.() -> Unit>>(
            Triple("the mouse", InputProfile.DESKTOP) { input(InputEvent.PointerMove) },
            Triple("Tab", InputProfile.DESKTOP) { press(InputKey.TAB) },
            Triple("a remote's Select", InputProfile.TV) { input(InputEvent.KeyDown(InputKey.SELECT, source = KeySource.REMOTE)) },
            Triple("a remote's Up", InputProfile.TV) { input(InputEvent.KeyDown(InputKey.UP, source = KeySource.REMOTE)) },
            Triple("a tap in a skip zone", InputProfile.TOUCH) { loneTap(FORWARD) },
        )
        for ((name, profile, show) in ways) playerTest(profile) {
            playingHidden()
            press(InputKey.MEDIA_PAUSE)
            show()
            assertTrue(state.controlsVisible, name)
            assertTrue(state.paused, name)
            advance(30.seconds)
            assertTrue(state.controlsVisible, "$name: they stay while paused")
        }
    }

    @Test
    fun anOpenMenuKeepsTheControlsUp() = playerTest {
        playing()
        dispatch(PlayerCommand.OpenMenu(PlayerMenu.SUBTITLES))
        advance(30.seconds)
        assertTrue(state.controlsVisible)
        assertEquals(PlayerMenu.SUBTITLES, state.menu)
        dispatch(PlayerCommand.CloseMenu)
        advance(3.seconds)
        assertFalse(state.controlsVisible)
    }

    @Test
    fun scrubbingKeepsTheControlsUp() = playerTest {
        playing()
        advance(3.seconds)
        dispatch(PlayerCommand.ScrubTo(0.5))
        advance(30.seconds)
        assertTrue(state.controlsVisible)
        dispatch(PlayerCommand.CommitScrub)
        advance(3.seconds)
        assertFalse(state.controlsVisible)
    }

    @Test
    fun anErrorKeepsTheControlsUp() = playerTest {
        playing()
        advance(3.seconds)
        sessionInfo { it.copy(failure = PlaybackFailure.Engine(EngineError("HTTP error 404", httpStatus = 404))) }
        advance(30.seconds)
        assertTrue(state.controlsVisible)
    }

    @Test
    fun loadingKeepsTheControlsUp() = playerTest {
        advance(30.seconds)
        assertTrue(state.controlsVisible)
        assertEquals(PlaybackStatus.OPENING, state.status)
        playing()
        advance(3.seconds)
        assertFalse(state.controlsVisible)
    }

    @Test
    fun aPressOnTheControlsKeepsThemUpAndLeavingTheWindowHidesThem() = playerTest {
        playing()
        input(InputEvent.PointerDown(pointer = 1))
        advance(30.seconds)
        assertTrue(state.controlsVisible)
        input(InputEvent.PointerUp(pointer = 1))
        input(InputEvent.PointerExit)
        assertFalse(state.controlsVisible)
    }

    /**
     * A finger on a control as the touch timer runs out keeps the controls up until it lifts, so the tap acts on the
     * button it went down on; the timer starts over from the lift.
     */
    @Test
    fun aFingerOnTheControlsHoldsThemPastTheTimerUntilItLifts() = playerTest(InputProfile.TOUCH) {
        playing()
        advance(4900.milliseconds)
        input(InputEvent.PointerDown(pointer = 1))
        advance(2.seconds)
        assertTrue(state.controlsVisible)
        input(InputEvent.PointerUp(pointer = 1))
        advance(4900.milliseconds)
        assertTrue(state.controlsVisible)
        advance(200.milliseconds)
        assertFalse(state.controlsVisible)
    }

    /** Under a pointer the content strip keeps the controls up, and goes with them when the pointer leaving the player hides them. */
    @Test
    fun theContentStripGoesWithTheControls() = playerTest(preferences = PlayerChoices(playerNavigation = false)) {
        playing()
        engineState { it.copy(chapters = listOf(Chapter("Opening", 0.0), Chapter("Part A", 90.0))) }
        dispatch(PlayerCommand.OpenMenu(PlayerMenu.CONTENT_STRIP))
        assertEquals(PlayerMenu.CONTENT_STRIP, state.menu)
        advance(30.seconds)
        assertTrue(state.controlsVisible)
        input(InputEvent.PointerExit)
        assertFalse(state.controlsVisible)
        assertNull(state.menu)
        // Raised again, they come back without it.
        input(InputEvent.PointerMove)
        assertTrue(state.controlsVisible)
        assertNull(state.menu)
    }

    /**
     * With a remote the content strip goes with the controls once no key has come for ten seconds, each key starting that
     * over; the controls come back without it.
     */
    @Test
    fun withARemoteTheContentStripHidesAfterTheLastKey() = playerTest(InputProfile.TV) {
        playing()
        engineState { it.copy(chapters = listOf(Chapter("Opening", 0.0), Chapter("Part A", 90.0))) }
        dispatch(PlayerCommand.OpenMenu(PlayerMenu.CONTENT_STRIP))
        advance(9.seconds)
        assertTrue(state.controlsVisible)
        assertEquals(PlayerMenu.CONTENT_STRIP, state.menu)
        // A move among the strip's items: the platform's focus navigation, which the store counts as activity.
        input(InputEvent.ControlFocus(onControl = true))
        press(InputKey.DOWN)
        advance(9999.milliseconds)
        assertEquals(PlayerMenu.CONTENT_STRIP, state.menu)
        advance(1.milliseconds)
        assertFalse(state.controlsVisible)
        assertNull(state.menu)
        dispatch(PlayerCommand.ShowControls)
        assertTrue(state.controlsVisible)
        assertNull(state.menu)
    }

    @Test
    fun anAssistiveTechnologyKeepsTheControlsUpUntilItStops() = playerTest {
        playing()
        advance(3.seconds)
        assertFalse(state.controlsVisible)
        store.onAssistiveTechnologyChanged(true)
        assertTrue(state.controlsVisible, "VoiceOver starting brings the controls up")
        assertTrue(state.assistiveTechnology, "the video stops offering to hide them")
        advance(30.seconds)
        assertTrue(state.controlsVisible, "past the auto-hide delay while it runs")
        dispatch(PlayerCommand.ToggleControls)
        assertTrue(state.controlsVisible, "a tap on the video doesn't take them away either")
        store.onAssistiveTechnologyChanged(false)
        assertFalse(state.assistiveTechnology)
        advance(2999.milliseconds)
        assertTrue(state.controlsVisible, "stopping it restarts the timer")
        advance(1.milliseconds)
        assertFalse(state.controlsVisible)
    }

    @Test
    fun theTimeToTakeActionKeepsTheControlsUpAtLeastThatLong() = playerTest(InputProfile.TOUCH) {
        store.onControlsTimeoutChanged(1.minutes)
        playing()
        advance(59999.milliseconds)
        assertTrue(state.controlsVisible, "past the five seconds of a touch screen")
        advance(1.milliseconds)
        assertFalse(state.controlsVisible)
        store.onControlsTimeoutChanged(1.seconds)
        dispatch(PlayerCommand.ShowControls)
        advance(4999.milliseconds)
        assertTrue(state.controlsVisible, "a shorter time never shortens the delay")
        advance(1.milliseconds)
        assertFalse(state.controlsVisible)
    }

    @Test
    fun backClosesTheInnermostLayerFirst() = playerTest {
        playing()
        dispatch(PlayerCommand.ToggleInfo)
        dispatch(PlayerCommand.OpenMenu(PlayerMenu.AUDIO))
        dispatch(PlayerCommand.ScrubTo(0.5))

        dispatch(PlayerCommand.Back)
        assertEquals(null, timeline.scrub)
        assertEquals(PlayerMenu.AUDIO, state.menu)
        dispatch(PlayerCommand.Back)
        assertEquals(null, state.menu)
        assertTrue(state.controlsVisible)
        dispatch(PlayerCommand.Back)
        assertFalse(state.controlsVisible)
        assertTrue(preferences.choices.value.showPlaybackInfo, "Back never turns the playback info off: it is no layer")
        assertNotNull(state.playbackInfo)
        assertEquals(0, host.closed)
        dispatch(PlayerCommand.Back)
        assertEquals(1, host.closed)
        // The scrub's seek along went back where it started as Back dropped it; nothing else seeked.
        assertEquals(listOf(300.0 to true, 100.0 to true), engine.seeks)
    }

    @Test
    fun backWhilePausedHidesTheControlsThenLeavesThePlayer() = playerTest {
        playing()
        dispatch(PlayerCommand.Pause)
        dispatch(PlayerCommand.Back)
        assertFalse(state.controlsVisible)
        assertEquals(0, host.closed)
        dispatch(PlayerCommand.Back)
        assertEquals(1, host.closed)
    }

    @Test
    fun subtitlesMoveAboveTheControlsWhileTheyShow() = playerTest {
        playing()
        // Nothing moves before the view has measured the controls.
        assertTrue(engine.subtitleLifts.isEmpty())
        store.onControlsHeightChanged(0.2)
        assertEquals(listOf(0.2), engine.subtitleLifts)
        advance(3.seconds)
        assertFalse(state.controlsVisible)
        assertEquals(listOf(0.2, 0.0), engine.subtitleLifts)
        // Hidden controls keep their measured height: the next show lifts at once.
        input(InputEvent.PointerMove)
        assertEquals(listOf(0.2, 0.0, 0.2), engine.subtitleLifts)
        // Sub-pixel layout changes stay in the view.
        store.onControlsHeightChanged(0.2002)
        assertEquals(3, engine.subtitleLifts.size)
        // No controls drawn (picture-in-picture): subtitles back in place while the store still has the controls up.
        store.onControlsHeightChanged(0.0)
        assertTrue(state.controlsVisible)
        assertEquals(0.0, engine.subtitleLifts.last())
        // Never more than half the player.
        store.onControlsHeightChanged(0.8)
        assertEquals(0.5, engine.subtitleLifts.last())
    }

    @Test
    fun anotherItemShowsTheControlsWithItsTitleForTheUsualTime() = playerTest {
        sessionInfo { it.copy(item = testMediaItem("e1", MediaKind.EPISODE, "srv"), title = "Episode 1") }
        playing()
        advance(3.seconds)
        assertFalse(state.controlsVisible)
        // Autoplay or a remote's Next moves on with the controls down: the next file opens and plays.
        engineState { it.copy(loaded = false, positionSeconds = 0.0) }
        sessionInfo { it.copy(item = testMediaItem("e2", MediaKind.EPISODE, "srv"), title = "Episode 2") }
        assertTrue(state.controlsVisible)
        assertEquals("Episode 2", state.title)
        // Loading takes as long as it takes; the time counts from the first frame.
        advance(10.seconds)
        assertTrue(state.controlsVisible)
        playing(position = 0.0)
        advance(2999.milliseconds)
        assertTrue(state.controlsVisible)
        advance(1.milliseconds)
        assertFalse(state.controlsVisible)
        // The same item again (another version, a reload) leaves them as they are.
        sessionInfo { it.copy(title = "Episode 2 (720p)") }
        assertFalse(state.controlsVisible)
    }
}
