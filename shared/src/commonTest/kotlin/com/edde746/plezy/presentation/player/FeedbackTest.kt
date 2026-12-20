package com.edde746.plezy.presentation.player

import com.edde746.plezy.input.Hotkeys
import com.edde746.plezy.input.InputEvent
import com.edde746.plezy.input.InputKey
import com.edde746.plezy.input.InputProfile
import com.edde746.plezy.input.KeyModifiers
import com.edde746.plezy.input.KeySource
import com.edde746.plezy.input.PlayerCommand
import com.edde746.plezy.input.PlayerMenu
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.MediaVersion
import com.edde746.plezy.playback.PlaybackFailure
import com.edde746.plezy.playback.session.NextEpisode
import com.edde746.plezy.playback.session.SessionChoice
import com.edde746.plezy.playback.session.SessionNotice
import com.edde746.plezy.playback.session.SourceTrack
import com.edde746.plezy.strings.T
import dev.edde746.mpv.engine.Chapter
import dev.edde746.mpv.engine.DynamicRange
import dev.edde746.mpv.engine.EngineError
import dev.edde746.mpv.engine.Track
import dev.edde746.mpv.engine.TrackKind
import dev.edde746.mpv.engine.VideoInfo
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** The transient feedback over the video: the seek badge, the play/pause flash, the toasts and their icons. */
class FeedbackTest {
    /** Playing at [position] with the controls gone (a mouse's 3 s). */
    private fun PlayerHarness.hiddenAt(position: Double, duration: Double = 3600.0) {
        playing(position = position, duration = duration)
        advance(3.seconds)
        assertFalse(state.controlsVisible)
    }

    @Test
    fun aSeekKeyWithTheControlsHiddenSeeksAndShowsItsBadge() = playerTest {
        hiddenAt(600.0)
        press(InputKey.RIGHT)
        assertEquals(SkipBadge(forward = true, label = "10s", serial = 1), state.skipBadge)
        assertEquals(listOf(610.0 to true), engine.seeks)
    }

    @Test
    fun repeatedSkipsOneWayAddUpToARunningTotal() = playerTest {
        hiddenAt(600.0)
        repeat(3) { press(InputKey.RIGHT) }
        assertEquals("30s", state.skipBadge?.label)
        assertEquals(3, state.skipBadge?.serial)
    }

    @Test
    fun flippingDirectionStartsTheCountOver() = playerTest {
        hiddenAt(600.0)
        press(InputKey.RIGHT)
        press(InputKey.LEFT)
        assertEquals("10s", state.skipBadge?.label)
        assertEquals(false, state.skipBadge?.forward)
    }

    @Test
    fun aBurstThatReachesTheStartCountsOnlyWhatItTravelled() = playerTest {
        hiddenAt(25.0)
        repeat(5) { press(InputKey.LEFT) }
        assertEquals("25s", state.skipBadge?.label)
        assertEquals(listOf(15.0, 5.0, 0.0), engine.seeks.map { it.first })
    }

    @Test
    fun aPressWithNothingToRewindThroughRaisesNoBadgeAndNoSeek() = playerTest {
        hiddenAt(0.0)
        press(InputKey.LEFT)
        assertNull(state.skipBadge)
        assertTrue(engine.seeks.isEmpty())

        press(InputKey.RIGHT)
        assertEquals("10s", state.skipBadge?.label)
        assertEquals(listOf(10.0 to true), engine.seeks)
    }

    @Test
    fun theBadgeShowsFor1200msAfterItsLastSkip() = playerTest {
        hiddenAt(600.0)
        press(InputKey.RIGHT)
        advance(1000.milliseconds)
        press(InputKey.RIGHT)
        advance(1199.milliseconds)
        assertEquals("20s", state.skipBadge?.label)
        advance(1.milliseconds)
        assertNull(state.skipBadge)
    }

    @Test
    fun aSeekButtonWithTheControlsUpShowsNoBadge() = playerTest {
        playing(position = 600.0, duration = 3600.0)
        dispatch(PlayerCommand.SeekBy(10.0))
        assertNull(state.skipBadge)
        assertEquals(listOf(610.0 to true), engine.seeks)
    }

    @Test
    fun theBadgeReadsATimecodeFromAMinuteOn() = playerTest {
        hiddenAt(600.0)
        dispatch(PlayerCommand.SeekBy(59.0))
        assertEquals("59s", state.skipBadge?.label)
        advance(2.seconds)
        dispatch(PlayerCommand.SeekBy(60.0))
        assertEquals("1:00", state.skipBadge?.label)
        dispatch(PlayerCommand.SeekBy(115.0))
        assertEquals("2:55", state.skipBadge?.label)
    }

    @Test
    fun anotherEpisodeTakesTheBadgeWithTheOldTimeline() = playerTest {
        sessionInfo { it.copy(nextEpisode = NextEpisode("Next", autoplay = false)) }
        hiddenAt(600.0)
        press(InputKey.RIGHT)
        dispatch(PlayerCommand.NextEpisode)
        assertNull(state.skipBadge)
        assertEquals(1, session.nextEpisodes)
    }

    @Test
    fun aPauseWithTheControlsHiddenBringsThemUpAndFlashesNothingOverThem() = playerTest {
        hiddenAt(600.0)
        press(InputKey.MEDIA_PAUSE)
        assertTrue(state.controlsVisible, "the pause brings the controls up")
        assertNull(state.transportFlash, "their Play/Pause says it: no message over it")
    }

    @Test
    fun aPauseWithShowOsdOnPauseOffKeepsControlsHiddenAndFlashesPause() = playerTest(
        profile = InputProfile.TV,
        preferences = PlayerChoices(showOsdOnPause = false),
    ) {
        hiddenAt(600.0)
        press(InputKey.MEDIA_PAUSE)
        assertFalse(state.controlsVisible, "showOsdOnPause=false keeps controls hidden on pause")
        assertEquals(TransportFlash(paused = true, serial = 1), state.transportFlash)
        advance(800.milliseconds)
        assertNull(state.transportFlash)
    }

    @Test
    fun nowPlayingInfoTogglesAutoHidesAndDismissesOnBack() = playerTest(
        profile = InputProfile.TV,
        config = PlayerConfig.defaults(InputProfile.TV, doubleClickIntervalMillis = 500).copy(supportsNowPlayingInfo = true),
    ) {
        hiddenAt(600.0)
        dispatch(PlayerCommand.ToggleNowPlayingInfo)
        assertNotNull(state.nowPlayingInfo)
        assertFalse(state.controlsVisible)
        // Pressing Back dismisses Now Playing without closing the player.
        dispatch(PlayerCommand.Back)
        assertNull(state.nowPlayingInfo)
        assertEquals(0, host.closed)

        // Opening again auto-hides after 8 seconds while playing.
        dispatch(PlayerCommand.ToggleNowPlayingInfo)
        assertNotNull(state.nowPlayingInfo)
        advance(7.seconds)
        assertNotNull(state.nowPlayingInfo)
        advance(2.seconds)
        assertNull(state.nowPlayingInfo)

        // Opening Now Playing while a menu holds chrome open closes the menu, hides controls, and shows the card.
        dispatch(PlayerCommand.OpenMenu(PlayerMenu.OPTIONS))
        assertEquals(PlayerMenu.OPTIONS, state.menu)
        assertTrue(state.controlsVisible)
        dispatch(PlayerCommand.ToggleNowPlayingInfo)
        assertNull(state.menu)
        assertFalse(state.controlsVisible)
        assertNotNull(state.nowPlayingInfo)
    }

    @Test
    fun nowPlayingInfoHoldsTimerWhilePausedAndRestartsOnResume() = playerTest(
        profile = InputProfile.TV,
        config = PlayerConfig.defaults(InputProfile.TV, doubleClickIntervalMillis = 500).copy(supportsNowPlayingInfo = true),
        preferences = PlayerChoices(showOsdOnPause = false),
    ) {
        hiddenAt(600.0)
        dispatch(PlayerCommand.ToggleNowPlayingInfo)
        assertNotNull(state.nowPlayingInfo)
        // Pausing cancels the 8s auto-hide timer and keeps the card up indefinitely.
        engineState { it.copy(paused = true) }
        advance(30.seconds)
        assertNotNull(state.nowPlayingInfo, "Now Playing card stays up while paused")

        // Resuming restarts the 8s hide timer from zero.
        engineState { it.copy(paused = false) }
        advance(7.seconds)
        assertNotNull(state.nowPlayingInfo)
        advance(2.seconds)
        assertNull(state.nowPlayingInfo, "auto-hides 8s after resuming")
    }

    @Test
    fun nowPlayingInfoDismissesOnChromeAndBlockingStates() {
        fun nowPlayingConfig(profile: InputProfile = InputProfile.TV) =
            PlayerConfig.defaults(profile, doubleClickIntervalMillis = 500).copy(supportsNowPlayingInfo = true)

        playerTest(InputProfile.TV, config = nowPlayingConfig()) {
            hiddenAt(600.0)
            dispatch(PlayerCommand.ToggleNowPlayingInfo)
            assertNotNull(state.nowPlayingInfo)
            dispatch(PlayerCommand.ShowControls)
            assertNull(state.nowPlayingInfo, "dismisses when controls open")

            dispatch(PlayerCommand.ToggleNowPlayingInfo)
            assertNotNull(state.nowPlayingInfo)
            store.onPictureInPictureChanged(true)
            assertNull(state.nowPlayingInfo, "dismisses on PiP")
            store.onPictureInPictureChanged(false)

            dispatch(PlayerCommand.ToggleNowPlayingInfo)
            assertNotNull(state.nowPlayingInfo)
            sessionInfo { it.copy(choice = SessionChoice("Resume?", listOf("Yes", "No"))) }
            assertNull(state.nowPlayingInfo, "dismisses on session choice")
            sessionInfo { it.copy(choice = null) }

            dispatch(PlayerCommand.ToggleNowPlayingInfo)
            assertNotNull(state.nowPlayingInfo)
            sessionInfo { it.copy(connectionLost = true) }
            assertNull(state.nowPlayingInfo, "dismisses on connection loss")
            sessionInfo { it.copy(connectionLost = false) }

            dispatch(PlayerCommand.ToggleNowPlayingInfo)
            assertNotNull(state.nowPlayingInfo)
            store.onAssistiveTechnologyChanged(true)
            assertNull(state.nowPlayingInfo, "dismisses on assistive technology")
            store.onAssistiveTechnologyChanged(false)

            dispatch(PlayerCommand.ToggleNowPlayingInfo)
            assertNotNull(state.nowPlayingInfo)
            sessionInfo { it.copy(failure = PlaybackFailure.Engine(EngineError("loading failed"))) }
            assertNull(state.nowPlayingInfo, "dismisses on failure")
        }

        playerTest(InputProfile.TOUCH, config = nowPlayingConfig(InputProfile.TOUCH)) {
            playing(position = 600.0, duration = 3600.0)
            dispatch(PlayerCommand.HideControls)
            dispatch(PlayerCommand.ToggleNowPlayingInfo)
            assertNotNull(state.nowPlayingInfo)
            dispatch(PlayerCommand.LockScreen)
            assertNull(state.nowPlayingInfo, "dismisses on screen lock")
        }

        playerTest(InputProfile.TV, config = nowPlayingConfig()) {
            hiddenAt(600.0)
            dispatch(PlayerCommand.SetSleepTimer(5))
            dispatch(PlayerCommand.HideControls)
            advance(4.minutes + 58.seconds)
            dispatch(PlayerCommand.ToggleNowPlayingInfo)
            assertNotNull(state.nowPlayingInfo)
            advance(3.seconds)
            assertNotNull(state.stillWatching)
            assertNull(state.nowPlayingInfo, "dismisses when sleep timer prompt appears")
        }
    }

    @Test
    fun nowPlayingInfoBuildsBadgesCurrentChapterAndPosterWithoutArtworkFallback() = playerTest(
        profile = InputProfile.TV,
        config = PlayerConfig.defaults(InputProfile.TV, doubleClickIntervalMillis = 500).copy(supportsNowPlayingInfo = true),
    ) {
        val episode = MediaItem(
            id = "ep3",
            backend = BackendKind.PLEX,
            kind = MediaKind.EPISODE,
            title = "Reckoning",
            grandparentTitle = "Andor",
            parentIndex = 1,
            index = 3,
            originallyAvailableAt = "2022-09-21",
            contentRating = "TV-14",
            durationMs = 2_520_000L,
            summary = "A reckoning arrives.",
            mediaVersions = listOf(MediaVersion(id = "v1", width = 3840, height = 2160, videoResolution = "4k")),
        )
        sessionInfo {
            it.copy(
                item = episode,
                artworkUrl = "https://srv/ep-16x9.jpg",
                posterUrl = "https://srv/series.jpg",
                osdPosterUrl = "https://srv/season-512.jpg",
                transcoding = false,
            )
        }
        engineState {
            it.copy(
                loaded = true,
                positionSeconds = 150.0,
                durationSeconds = 2520.0,
                paused = false,
                video = VideoInfo(3840, 2160, "hevc", 23.976, DynamicRange.DOLBY_VISION),
                chapters = listOf(Chapter("Cold Open", 0.0), Chapter("Act I", 120.0), Chapter("Credits", 2400.0)),
            )
        }
        dispatch(PlayerCommand.ToggleNowPlayingInfo)
        val card = assertNotNull(state.nowPlayingInfo)
        assertEquals("https://srv/season-512.jpg", state.posterUrl)
        assertEquals("Andor", card.seriesTitle)
        assertEquals("S1 E3 · Reckoning", card.title)
        assertEquals("TV-14", card.contentRating)
        assertEquals(listOf("2022-09-21", "42 min", "4K", "Dolby Vision", T.fileInfo.directPlay), card.badges)
        assertEquals("Act I", card.currentChapterTitle)
        assertEquals("A reckoning arrives.", card.summary)
        assertEquals("https://srv/season-512.jpg", card.posterUrl)

        position(2410.0)
        assertEquals("Credits", assertNotNull(state.nowPlayingInfo).currentChapterTitle)

        // Never fall back to 16:9 artworkUrl when no vertical poster is available.
        sessionInfo { it.copy(osdPosterUrl = null, posterUrl = null, artworkUrl = "https://srv/ep-16x9.jpg") }
        assertNull(state.posterUrl)
        assertNull(assertNotNull(state.nowPlayingInfo).posterUrl)

        // Movie uses year, engine video dimensions fallback, HDR badge, and Transcoding badge.
        val movie = MediaItem(
            id = "m1",
            backend = BackendKind.PLEX,
            kind = MediaKind.MOVIE,
            title = "Arrival",
            year = 2016,
            durationMs = 6_960_000L,
        )
        sessionInfo { it.copy(item = movie, transcoding = true, posterUrl = "https://srv/movie.jpg", osdPosterUrl = null) }
        engineState { it.copy(video = VideoInfo(1920, 1080, "h264", 24.0, DynamicRange.HDR10), chapters = emptyList()) }
        assertNull(state.nowPlayingInfo, "switching to another item shows controls and dismisses the previous card")
        dispatch(PlayerCommand.ToggleNowPlayingInfo)
        val movieCard = assertNotNull(state.nowPlayingInfo)
        assertNull(movieCard.seriesTitle)
        assertEquals("Arrival", movieCard.title)
        assertNull(movieCard.currentChapterTitle)
        assertEquals("https://srv/movie.jpg", movieCard.posterUrl)
        assertEquals(listOf("2016", "1 h 56 min", "1080p", "HDR", T.fileInfo.transcoding), movieCard.badges)
    }

    @Test
    fun nowPlayingInfoShortcutRespectsHotkeysAndModifiers() = playerTest(
        profile = InputProfile.DESKTOP,
        config = PlayerConfig.defaults(InputProfile.DESKTOP, doubleClickIntervalMillis = 500).copy(supportsNowPlayingInfo = true),
    ) {
        hiddenAt(600.0)
        assertFalse(press(InputKey.I, KeyModifiers(ctrl = true)), "Ctrl+I does not open Now Playing Info")
        assertFalse(press(InputKey.I, KeyModifiers(shift = true)), "Shift+I does not open Now Playing Info")
        assertNull(state.nowPlayingInfo)

        assertTrue(press(InputKey.I))
        assertNotNull(state.nowPlayingInfo)
        assertTrue(press(InputKey.I))
        assertNull(state.nowPlayingInfo)

        // Remapping now_playing_info to O moves the binding and frees I.
        choices {
            it.copy(
                hotkeys = Hotkeys.decode(
                    Json.parseToJsonElement("""{"now_playing_info":{"key":"00070012","modifiers":[]}}""").jsonObject,
                ),
            )
        }
        assertFalse(press(InputKey.I), "I is freed after remapping")
        assertNull(state.nowPlayingInfo)
        assertTrue(press(InputKey.O))
        assertNotNull(state.nowPlayingInfo)
        assertTrue(press(InputKey.O))
        assertNull(state.nowPlayingInfo)

        // Clearing now_playing_info disables the keyboard shortcut.
        choices {
            it.copy(
                hotkeys = Hotkeys.decode(
                    Json.parseToJsonElement("""{"now_playing_info":{"disabled":true}}""").jsonObject,
                ),
            )
        }
        assertFalse(press(InputKey.I))
        assertFalse(press(InputKey.O))
        assertNull(state.nowPlayingInfo)
    }

    @Test
    fun showOsdOnPauseAutoHidesOnResumeAndClearsAfterControlInteraction() = playerTest(InputProfile.TV) {
        hiddenAt(600.0)
        // Pause from hidden controls opens OSD; immediate resume hides it.
        press(InputKey.MEDIA_PAUSE)
        assertTrue(state.controlsVisible)
        press(InputKey.MEDIA_PLAY)
        assertFalse(state.controlsVisible, "resuming auto-hides controls opened by pause")

        // Double MEDIA_PAUSE keeps the pause-opened flag so resuming still hides controls.
        press(InputKey.MEDIA_PAUSE)
        assertTrue(state.controlsVisible)
        press(InputKey.MEDIA_PAUSE)
        assertTrue(state.controlsVisible)
        press(InputKey.MEDIA_PLAY)
        assertFalse(state.controlsVisible, "repeated pause does not clear pause-opened flag")

        // Focus movement while paused clears osdOpenedByPause so resume leaves controls up.
        press(InputKey.MEDIA_PAUSE)
        assertTrue(state.controlsVisible)
        input(InputEvent.FocusMove)
        press(InputKey.MEDIA_PLAY)
        assertTrue(state.controlsVisible, "focus movement while paused keeps controls visible on resume")
        dispatch(PlayerCommand.HideControls)

        // Pointer movement while paused clears osdOpenedByPause.
        press(InputKey.MEDIA_PAUSE)
        input(InputEvent.PointerMove)
        press(InputKey.MEDIA_PLAY)
        assertTrue(state.controlsVisible, "pointer activity while paused keeps controls visible on resume")
        dispatch(PlayerCommand.HideControls)

        // Seeking while paused clears osdOpenedByPause.
        press(InputKey.MEDIA_PAUSE)
        dispatch(PlayerCommand.SeekBy(10.0))
        press(InputKey.MEDIA_PLAY)
        assertTrue(state.controlsVisible, "seeking while paused keeps controls visible on resume")
        dispatch(PlayerCommand.HideControls)

        // Opening a menu while paused clears osdOpenedByPause.
        press(InputKey.MEDIA_PAUSE)
        dispatch(PlayerCommand.OpenMenu(PlayerMenu.OPTIONS))
        dispatch(PlayerCommand.CloseMenu)
        press(InputKey.MEDIA_PLAY)
        assertTrue(state.controlsVisible, "opening a menu while paused keeps controls visible on resume")
        dispatch(PlayerCommand.HideControls)

        // Explicit ShowControls while paused clears osdOpenedByPause.
        press(InputKey.MEDIA_PAUSE)
        dispatch(PlayerCommand.ShowControls)
        press(InputKey.MEDIA_PLAY)
        assertTrue(state.controlsVisible, "explicit ShowControls keeps controls visible on resume")
    }

    @Test
    fun surfaceSelectWithRemoteSelectPausesMatchesMediaPlayPause() {
        val appleTvConfig = PlayerConfig.defaults(InputProfile.TV, doubleClickIntervalMillis = 300, remoteSelectPauses = true)
        playerTest(InputProfile.TV, config = appleTvConfig) {
            hiddenAt(600.0)
            input(InputEvent.KeyDown(InputKey.SELECT, source = KeySource.REMOTE))
            input(InputEvent.KeyUp(InputKey.SELECT))
            assertTrue(state.paused)
            assertTrue(state.controlsVisible)
            press(InputKey.MEDIA_PLAY_PAUSE)
            assertFalse(state.paused)
            assertFalse(state.controlsVisible, "resuming auto-hides controls raised by remoteSelectPauses")
        }
        playerTest(InputProfile.TV, config = appleTvConfig, preferences = PlayerChoices(showOsdOnPause = false)) {
            hiddenAt(600.0)
            input(InputEvent.KeyDown(InputKey.SELECT, source = KeySource.REMOTE))
            input(InputEvent.KeyUp(InputKey.SELECT))
            assertTrue(state.paused)
            assertFalse(state.controlsVisible, "showOsdOnPause=false keeps controls hidden on remoteSelectPauses")
            assertEquals(TransportFlash(paused = true, serial = 1), state.transportFlash)
        }
    }

    @Test
    fun showOsdOnPauseOffKeepsControlsHiddenOnSystemAndExternalPauseAndFlashesPlay() = playerTest(
        profile = InputProfile.TV,
        preferences = PlayerChoices(showOsdOnPause = false),
    ) {
        hiddenAt(600.0)
        dispatch(PlayerCommand.SystemPause)
        assertTrue(state.paused)
        assertFalse(state.controlsVisible, "system pause keeps controls hidden when showOsdOnPause=false")
        press(InputKey.MEDIA_PLAY)
        assertFalse(state.paused)
        assertFalse(state.controlsVisible)
        assertEquals(TransportFlash(paused = false, serial = 1), state.transportFlash)

        // External pause from engine/room/cast keeps controls hidden too.
        engineState { it.copy(paused = true) }
        assertFalse(state.controlsVisible, "external pause keeps controls hidden when showOsdOnPause=false")
        press(InputKey.MEDIA_PLAY)
        assertFalse(state.controlsVisible)
        assertEquals(TransportFlash(paused = false, serial = 2), state.transportFlash)
    }

    @Test
    fun aQuickBackAfterPauseOpeningControlsDoesNotFlashAStalePauseGlyph() = playerTest(InputProfile.TV) {
        hiddenAt(600.0)
        press(InputKey.MEDIA_PAUSE)
        assertTrue(state.controlsVisible)
        assertNull(state.transportFlash)
        dispatch(PlayerCommand.HideControls)
        assertFalse(state.controlsVisible)
        assertNull(state.transportFlash, "dismissing controls within 800ms must not uncover a stale pause flash")
    }

    /** A play with the controls down flashes its glyph, each time anew. */
    @Test
    fun aRepeatedTransportCommandFlashesAgain() = playerTest(InputProfile.TV) {
        playing()
        press(InputKey.MEDIA_PAUSE)
        dispatch(PlayerCommand.HideControls)
        press(InputKey.MEDIA_PLAY_PAUSE)
        assertEquals(TransportFlash(paused = false, serial = 2), state.transportFlash)
        advance(800.milliseconds)
        assertNull(state.transportFlash)
        press(InputKey.MEDIA_PAUSE)
        dispatch(PlayerCommand.HideControls)
        press(InputKey.MEDIA_PLAY)
        assertEquals(TransportFlash(paused = false, serial = 4), state.transportFlash)
    }

    @Test
    fun theControlsUpOrTheSystemsPauseFlashNothing() = playerTest {
        playing()
        dispatch(PlayerCommand.TogglePause)
        assertNull(state.transportFlash)
        dispatch(PlayerCommand.TogglePause)
        advance(3.seconds)
        dispatch(PlayerCommand.SystemPause)
        assertNull(state.transportFlash)
    }

    @Test
    fun aDirectedPlayOnAPausedVideoRewindsThenResumes() = playerTest(InputProfile.TV) {
        sessionInfo { it.copy(rewindOnResumeSeconds = 5) }
        playing(position = 600.0, duration = 3600.0)
        engineState { it.copy(paused = true) }
        dispatch(PlayerCommand.HideControls)
        press(InputKey.MEDIA_PLAY)
        assertEquals(listOf(595.0 to true), engine.seeks)
        assertEquals(listOf(false), engine.paused)
        assertEquals(TransportFlash(paused = false, serial = 1), state.transportFlash)
    }

    @Test
    fun aDirectedPauseOnAPausedVideoNeitherResumesNorRewinds() = playerTest {
        sessionInfo { it.copy(rewindOnResumeSeconds = 5) }
        hiddenAt(600.0)
        engineState { it.copy(paused = true) }
        press(InputKey.MEDIA_PAUSE)
        assertTrue(engine.seeks.isEmpty())
        assertEquals(listOf(true), engine.paused)
    }

    @Test
    fun theSystemsResumeAndLiveNeverRewind() = playerTest {
        sessionInfo { it.copy(rewindOnResumeSeconds = 5) }
        playing(position = 600.0, duration = 3600.0)
        dispatch(PlayerCommand.SystemPause)
        dispatch(PlayerCommand.SystemResume)
        assertTrue(engine.seeks.isEmpty())

        sessionInfo { it.copy(live = true) }
        dispatch(PlayerCommand.Pause)
        dispatch(PlayerCommand.Play)
        assertTrue(engine.seeks.isEmpty())
    }

    @Test
    fun everyVolumeChangeShowsAToastWithTheIconOfItsLevel() = playerTest {
        playing()
        dispatch(PlayerCommand.SetVolume(30.0))
        assertEquals("Volume 30%", state.osd)
        assertEquals(OsdIcon.VOLUME_DOWN, state.osdIcon)
        dispatch(PlayerCommand.SetVolume(80.0))
        assertEquals(OsdIcon.VOLUME_UP, state.osdIcon)
        dispatch(PlayerCommand.SetVolume(0.0))
        assertEquals(OsdIcon.VOLUME_OFF, state.osdIcon)
        dispatch(PlayerCommand.ToggleMute)
        assertEquals("Muted", state.osd)
        assertEquals(OsdIcon.VOLUME_OFF, state.osdIcon)
        advance(1500.milliseconds)
        assertNull(state.osd)
        assertNull(state.osdIcon)
    }

    @Test
    fun theVolumeGoesUpToTheProfilesTop() = playerTest(preferences = PlayerChoices(maxVolume = 200)) {
        playing()
        dispatch(PlayerCommand.SetVolume(250.0))
        assertEquals(200.0, engine.volumes.last())
        dispatch(PlayerCommand.SetVolume(150.0))
        assertEquals(200, state.volume.maxPercent)
        assertEquals(0.75f, state.volume.fraction)
    }

    @Test
    fun theViewersVolumeIsKeptForTheNextPlaybackWithinTheTop() = playerTest(preferences = PlayerChoices(maxVolume = 150)) {
        playing()
        dispatch(PlayerCommand.SetVolume(80.0))
        advance(1.seconds)
        dispatch(PlayerCommand.SetVolume(400.0))
        advance(1.seconds)
        assertEquals(listOf(80.0, 150.0), preferences.volumes)
    }

    @Test
    fun aVolumeSetJustBeforeThePlayerClosesIsKept() = playerTest {
        playing()
        dispatch(PlayerCommand.SetVolume(42.0))
        store.release()
        assertEquals(listOf(42.0), preferences.volumes)
    }

    @Test
    fun aSpeedChangeShowsFastForwardOrSlowMotionAndIsKeptForTheTitle() = playerTest {
        playing()
        dispatch(PlayerCommand.SetSpeed(1.5))
        assertEquals(OsdIcon.FAST_FORWARD, state.osdIcon)
        dispatch(PlayerCommand.SetSpeed(0.5))
        assertEquals(OsdIcon.SLOW_MOTION, state.osdIcon)
        assertEquals(listOf("speed 1.5", "speed 0.5"), session.actions)
    }

    @Test
    fun aHeldFingersSpeedIsNotKept() = playerTest(InputProfile.TOUCH) {
        playing()
        dispatch(PlayerCommand.HoldSpeed)
        dispatch(PlayerCommand.ReleaseSpeed)
        assertTrue(session.actions.isEmpty())
    }

    @Test
    fun aSessionNoticeShowsOnceForEachSerial() = playerTest {
        playing()
        sessionInfo { it.copy(notice = SessionNotice("Transcoding unavailable", 1)) }
        assertEquals("Transcoding unavailable", state.osd)
        advance(1500.milliseconds)
        sessionInfo { it.copy(title = "Other") }
        assertNull(state.osd)
        sessionInfo { it.copy(notice = SessionNotice("Transcoding unavailable", 2)) }
        assertEquals("Transcoding unavailable", state.osd)
    }

    @Test
    fun theSessionsQuestionShowsItsOptionsAndBackDismissesIt() = playerTest {
        playing()
        sessionInfo { it.copy(choice = SessionChoice("Play from", listOf("Start", "Resume"))) }
        val choice = assertNotNullChoice()
        assertEquals("Play from", choice.title)
        assertEquals(listOf("Start", "Resume"), choice.options.map { it.label })
        dispatch(choice.options[1].command)
        assertEquals(listOf<Int?>(1), session.answers)
        assertNull(state.choice)

        sessionInfo { it.copy(choice = SessionChoice("Play from", listOf("Start", "Resume"))) }
        assertTrue(state.remoteHeld)
        dispatch(PlayerCommand.Back)
        assertEquals(listOf(1, null), session.answers)
        assertEquals(0, host.closed)
    }

    /** A mouse press held on the video plays at 2× under its own label, and lifting gives the speed back, both without a toast. */
    @Test
    fun aHeldMousePressPlaysTwiceAsFastWithoutASpeedToast() = playerTest {
        playing()
        dispatch(PlayerCommand.SetSpeed(1.5))
        advance(1500.milliseconds)
        input(InputEvent.Hold(held = true))
        assertEquals(2.0, engine.speeds.last())
        assertEquals("2×", state.heldSpeed)
        assertNull(state.osd)
        input(InputEvent.Hold(held = false))
        assertEquals(1.5, engine.speeds.last())
        assertNull(state.heldSpeed)
        assertNull(state.osd, "giving the speed back shows no toast")
    }

    @Test
    fun noHoldLiveNorForAGuestWhoMayNotControl() = playerTest {
        sessionInfo { it.copy(live = true) }
        playing()
        input(InputEvent.Hold(held = true))
        assertTrue(engine.speeds.isEmpty(), "live")
        input(InputEvent.Hold(held = false))

        sessionInfo { it.copy(live = false) }
        store.attachWatch(FakeWatch(canControl = false, canChangeEpisode = false))
        advance(0.seconds)
        input(InputEvent.Hold(held = true))
        assertTrue(engine.speeds.isEmpty(), "a guest")
        assertNull(state.heldSpeed)
    }

    @Test
    fun aSpeedThatChangesNothingShowsNoToast() = playerTest {
        playing()
        dispatch(PlayerCommand.SetSpeed(1.0))
        assertNull(state.osd)
        dispatch(PlayerCommand.SetSpeed(1.25))
        assertEquals("Speed 1.25×", state.osd)
        advance(1500.milliseconds)
        dispatch(PlayerCommand.SetSpeed(1.252))
        assertNull(state.osd, "under half a hundredth")
    }

    @Test
    fun theTrackShortcutsCycleTheAudioAndTheSubtitlesThroughOff() = playerTest {
        playing()
        engineState {
            it.copy(
                tracks = listOf(
                    Track(1, TrackKind.AUDIO, "English", "en", "aac", selected = true, external = false),
                    Track(2, TrackKind.AUDIO, "German", "de", "aac", selected = false, external = false),
                    Track(3, TrackKind.SUBTITLE, "English", "en", "subrip", selected = true, external = false),
                ),
            )
        }
        repeat(2) { dispatch(PlayerCommand.CycleAudio) }
        repeat(2) { dispatch(PlayerCommand.CycleSubtitles) }
        assertEquals(
            listOf<Pair<TrackKind, Long?>>(TrackKind.AUDIO to 2, TrackKind.AUDIO to 1, TrackKind.SUBTITLE to null, TrackKind.SUBTITLE to 3),
            engine.selections,
        )
    }

    /** Subtitles the server burns into a transcode are pixels: the shortcut says where to change them and hides nothing. */
    @Test
    fun theSubtitleShortcutOnBurnedSubtitlesPointsToTheMenu() = playerTest {
        sessionInfo { it.copy(transcoding = true, sourceSubtitles = listOf(SourceTrack(7, "English (PGS)", selected = true))) }
        playing()
        dispatch(PlayerCommand.ToggleSubtitles)
        assertEquals("Subtitles are burned into this stream. Change them from the subtitle menu.", state.osd)
        assertTrue(engine.selections.isEmpty())
    }

    @Test
    fun theBadgeRoundsItsRunningTotalToWholeSecondsAndShowsNothingForATravelOfNoWholeSecond() = playerTest {
        hiddenAt(0.4)
        press(InputKey.LEFT)
        assertNull(state.skipBadge, "0.4 s rounds to no second")
        position(10.6)
        press(InputKey.LEFT)
        assertEquals("10s", state.skipBadge?.label)
        press(InputKey.LEFT)
        assertEquals("11s", state.skipBadge?.label, "10.6 s in all, rounded once")
    }

    @Test
    fun theRoomsSpeedShowsNoToast() = playerTest {
        playing()
        val watch = FakeWatch(canControl = true, canChangeEpisode = false)
        store.attachWatch(watch)
        watch.roomRate = 1.5
        start { store.watchPlayer.setRate(1.5) }
        assertEquals(listOf(1.5), engine.speeds)
        assertNull(state.osdIcon)
    }

    @Test
    fun muteLeavesTheVolumeAndUnmuteGivesItBack() = playerTest {
        playing()
        dispatch(PlayerCommand.SetVolume(37.0))
        dispatch(PlayerCommand.ToggleMute)
        assertTrue(state.volume.muted)
        dispatch(PlayerCommand.ToggleMute)
        assertEquals(listOf(true, false), engine.mutes)
        assertEquals(listOf(37.0), engine.volumes, "muting never touched the volume")
        assertEquals(37, state.volume.percent)
        assertEquals("Volume 37%", state.osd)
        advance(1.seconds)
        assertEquals(listOf(37.0), preferences.volumes)
    }

    private fun PlayerHarness.assertNotNullChoice(): ChoiceState = state.choice ?: error("no choice shows")
}
