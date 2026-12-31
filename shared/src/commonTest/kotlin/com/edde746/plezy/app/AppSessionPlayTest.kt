package com.edde746.plezy.app

import com.edde746.plezy.crash.Breadcrumb
import com.edde746.plezy.crash.CrashCapture
import com.edde746.plezy.data.LocalData
import com.edde746.plezy.data.inMemoryDatabase
import com.edde746.plezy.downloads.ObservedDriver
import com.edde746.plezy.input.PlayerCommand
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.playback.session.PlayRequest
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.presentation.player.SleepSetting
import com.edde746.plezy.profiles.LocalProfile
import com.edde746.plezy.profiles.ProfileIdentity
import com.edde746.plezy.settings.AppSettings
import dev.edde746.mpv.engine.AudioChannels
import dev.edde746.mpv.engine.Downmix
import dev.edde746.mpv.engine.DynamicRange
import dev.edde746.mpv.engine.VideoInfo
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The running app's playbacks: how they open the player, end in their release order, and come once per launch. */
class AppSessionPlayTest {
    private suspend fun TestScope.app(exitFullscreenOnClose: Boolean = false): Pair<AppSession, FakeAppPlatform> {
        val platform = FakeAppPlatform()
        val graph = testGraph()
        graph.data.deviceSettings.set(AppSettings.exitFullscreenOnPlayerClose, exitFullscreenOnClose)
        return AppSession(graph, platform) to platform
    }

    @Test
    fun aPlayOpensThePlayerOverItsOwnPlayback() = runTest {
        val (app, platform) = app()
        app.play(FIRST)
        runCurrent()
        val active = assertNotNull(app.player.value)
        assertSame(active.store, platform.playbacks.single().attached)
        assertSame(platform.playbacks.single().engine, active.engine)
        assertEquals(listOf(Route.Home, Route.Player), app.navigator.backStack.value)
        assertEquals(FIRST.url, platform.playbacks.single().scripted.loads.single().url)
        app.close()
    }

    /** The player's center boost and Settings' are one value: a pick in the player is stored, a change there reaches it. */
    @Test
    fun theCenterBoostPickedInThePlayerIsTheSetting() = runTest {
        val platform = FakeAppPlatform()
        val graph = testGraph()
        graph.data.deviceSettings.set(AppSettings.audioChannelLimit, AudioChannels.STEREO)
        val app = AppSession(graph, platform)
        app.play(FIRST)
        runCurrent()
        val store = assertNotNull(app.player.value).store
        store.dispatch(PlayerCommand.SetCenterBoost(6))
        runCurrent()
        assertEquals(6, graph.data.deviceSettings.value(AppSettings.downmixCenterBoost))
        val engine = platform.playbacks.single().scripted
        assertEquals(AudioChannels.STEREO to Downmix(centerBoostDb = 6), engine.mixes.last())

        graph.data.deviceSettings.set(AppSettings.downmixCenterBoost, 3)
        runCurrent()
        assertEquals(AudioChannels.STEREO to Downmix(centerBoostDb = 3), engine.mixes.last())
        assertEquals("3 dB", store.state.value.audioOptions.last().value)
        app.close()
    }

    @Test
    fun playingAgainEndsTheCurrentPlaybackFirstInReleaseOrder() = runTest {
        val (app, platform) = app()
        app.play(FIRST)
        runCurrent()
        assertNotNull(app.player.value).store.dispatch(PlayerCommand.ToggleFullscreen)
        runCurrent()

        app.play(SECOND)
        runCurrent()
        assertEquals(
            listOf(
                "1: attached",
                "fullscreen true",
                // The first playback ends before the second one's engine exists; its fullscreen stays on.
                "1: controls hidden",
                "1: platform released",
                "1: engine released",
                "2: attached",
            ),
            platform.log.filter { !it.startsWith("1: display") },
        )
        assertSame(platform.playbacks[1].engine, assertNotNull(app.player.value).engine)
        // Still one player on the stack.
        assertEquals(listOf(Route.Home, Route.Player), app.navigator.backStack.value)
        app.close()
    }

    /** The sleep timer goes on over a new playback, replaced or opened after leaving; turned off, it stays off. */
    @Test
    fun theSleepTimerStartsAgainWithTheNextPlayback() = runTest {
        val (app, _) = app()
        app.play(FIRST)
        runCurrent()
        assertNotNull(app.player.value).store.dispatch(PlayerCommand.SetSleepTimer(30))
        app.play(SECOND)
        runCurrent()
        val second = assertNotNull(app.player.value).store
        assertEquals(SleepSetting(30), second.sleepSetting)
        assertNotNull(second.state.value.sleepTimer, "it counts down")

        second.dispatch(PlayerCommand.SleepAtEndOfVideo)
        app.navigator.pop(Route.Player)
        runCurrent()
        assertNull(app.player.value)
        app.play(FIRST)
        runCurrent()
        val third = assertNotNull(app.player.value).store
        assertEquals(SleepSetting(minutes = null), third.sleepSetting)

        third.dispatch(PlayerCommand.CancelSleepTimer)
        app.play(SECOND)
        runCurrent()
        assertNull(assertNotNull(app.player.value).store.sleepSetting)
        app.close()
    }

    @Test
    fun aPlayOfWhatAlreadyPlaysOnlyShowsThePlayer() = runTest {
        val (app, platform) = app()
        app.play(FIRST)
        app.play(FIRST)
        runCurrent()
        val active = assertNotNull(app.player.value)
        app.play(FIRST)
        runCurrent()
        assertEquals(1, platform.playbacks.size, "a second launch of the same video while it opens or plays")
        assertSame(active, app.player.value)

        app.play(SECOND)
        runCurrent()
        assertEquals(2, platform.playbacks.size)
        app.close()
    }

    @Test
    fun theMusicSessionIsGoneBeforeTheVideosEngineIsBuilt() = runTest {
        val graph = testGraph()
        val platform = FakeAppPlatform()
        val app = AppSession(graph, platform)
        val musicGone = CompletableDeferred<Unit>()
        var playbacksAtStop: Int? = null
        graph.playbackCoordinator.registerMusicSession {
            playbacksAtStop = platform.playbacks.size
            musicGone.await()
        }
        app.play(FIRST)
        runCurrent()
        assertEquals(0, playbacksAtStop, "the music stops before the video's playback exists")
        assertTrue(platform.playbacks.isEmpty(), "the video waits until the music's core is gone")

        musicGone.complete(Unit)
        runCurrent()
        assertEquals(1, platform.playbacks.size)
        app.close()
    }

    /** Each playback gets the stored brightness as it starts, and a change while it plays; one that ended gets no more. */
    @Test
    fun hdrSubtitleBrightnessReachesThePlaybackAsItStartsAndAsItChanges() = runTest {
        val graph = testGraph()
        val platform = FakeAppPlatform(hdrSubtitleBrightness = true)
        val app = AppSession(graph, platform)
        app.play(FIRST)
        runCurrent()
        val first = platform.playbacks.single()
        assertEquals(listOf(100), first.subtitleBrightness)
        graph.data.deviceSettings.set(AppSettings.hdrSubtitleBrightness, 50)
        runCurrent()
        assertEquals(listOf(100, 50), first.subtitleBrightness)

        app.play(SECOND)
        runCurrent()
        graph.data.deviceSettings.set(AppSettings.hdrSubtitleBrightness, 20)
        runCurrent()
        assertEquals(listOf(100, 50), first.subtitleBrightness)
        assertEquals(listOf(50, 20), platform.playbacks[1].subtitleBrightness)
        app.close()
    }

    @Test
    fun theDisplayStaysAwakeAsThePlayerSaysAndIsLetGoWhenThePlaybackEnds() = runTest {
        val (app, platform) = app()
        app.play(FIRST)
        runCurrent()
        val first = platform.playbacks.single()
        val store = assertNotNull(app.player.value).store
        assertEquals(store.state.value.keepAwake, first.awake.last(), "as the player says")
        store.onVisibleChanged(false)
        runCurrent()
        assertFalse(first.awake.last(), "out of sight")

        // Replaced: whatever its player said last, the display may sleep, and nothing more comes from it.
        val before = first.awake.toList()
        app.play(SECOND)
        runCurrent()
        assertEquals(before + false, first.awake)

        val second = platform.playbacks[1]
        val playing = second.awake.toList()
        app.close()
        runCurrent()
        assertEquals(playing + false, second.awake)
    }

    @Test
    fun leavingThePlayerEndsThePlaybackAndKeepsTheApp() = runTest {
        val (app, platform) = app()
        app.play(FIRST)
        runCurrent()
        assertNotNull(app.player.value).store.dispatch(PlayerCommand.Close)
        runCurrent()
        assertEquals(listOf(Route.Home), app.navigator.backStack.value)
        assertNull(app.player.value)
        assertTrue(platform.playbacks.single().scripted.released)
        assertEquals(0, platform.exits)
        app.close()
    }

    @Test
    fun aSecondCloseWhileThePlayerLeavesDoesNothing() = runTest {
        val (app, platform) = app()
        app.play(FIRST)
        runCurrent()
        val store = assertNotNull(app.player.value).store
        store.dispatch(PlayerCommand.Close)
        store.dispatch(PlayerCommand.Close)
        runCurrent()
        assertEquals(listOf(Route.Home), app.navigator.backStack.value)
        assertEquals(1, platform.log.count { it == "1: engine released" })
        assertEquals(0, platform.exits)
        app.close()
    }

    private suspend fun TestScope.tvPlayingInASwitchedMode(restored: CompletableDeferred<Unit>): Triple<AppSession, FakeAppPlatform, ActivePlayback> {
        val platform = FakeAppPlatform(formFactor = FormFactor.TV, exitRestore = restored)
        val graph = testGraph()
        graph.data.deviceSettings.set(AppSettings.matchContentFrameRate, true)
        val app = AppSession(graph, platform)
        app.play(FIRST)
        runCurrent()
        platform.playbacks.single().scripted.report { it.copy(loaded = true, video = VideoInfo(1920, 1080, "hevc", 23.976, DynamicRange.SDR)) }
        runCurrent()
        return Triple(app, platform, assertNotNull(app.player.value))
    }

    @Test
    fun onATvThePlayerStaysUpPausedWithoutItsVideoUntilTheSwitchedModeIsRestored() = runTest {
        val restored = CompletableDeferred<Unit>()
        val (app, platform, active) = tvPlayingInASwitchedMode(restored)
        active.store.dispatch(PlayerCommand.Close)
        runCurrent()
        assertEquals(listOf(Route.Home, Route.Player), app.navigator.backStack.value, "the player stays up")
        assertTrue(platform.playbacks.single().scripted.state.paused)
        assertTrue(active.exiting.value)
        assertEquals(1, platform.log.count { it == "1: display restored before the exit" })

        active.store.dispatch(PlayerCommand.Close)
        restored.complete(Unit)
        runCurrent()
        assertEquals(listOf(Route.Home), app.navigator.backStack.value)
        assertEquals(1, platform.log.count { it == "1: display restored before the exit" }, "a second close waits with the first")
        assertEquals(0, platform.log.count { it == "1: display restored" }, "the release restores nothing more")
        assertEquals(1, platform.log.count { it == "1: engine released" })
        app.close()
    }

    @Test
    fun nothingPlaysAgainWhileThePlayerWaitsForTheDisplayOnItsWayOut() = runTest {
        val (app, platform, active) = tvPlayingInASwitchedMode(CompletableDeferred())
        active.store.dispatch(PlayerCommand.Close)
        runCurrent()
        active.store.dispatch(PlayerCommand.Play)
        runCurrent()
        assertTrue(platform.playbacks.single().scripted.state.paused, "Play")
        active.store.dispatch(PlayerCommand.TogglePause)
        runCurrent()
        assertTrue(platform.playbacks.single().scripted.state.paused, "Play and Pause")
        app.close()
    }

    @Test
    fun aDisplayThatNeverSettlesLetsThePlayerGoAfterFourSeconds() = runTest {
        val (app, _, active) = tvPlayingInASwitchedMode(CompletableDeferred())
        active.store.dispatch(PlayerCommand.Close)
        advanceTimeBy(3_999)
        assertEquals(listOf(Route.Home, Route.Player), app.navigator.backStack.value)
        advanceTimeBy(2)
        assertEquals(listOf(Route.Home), app.navigator.backStack.value)
        app.close()
    }

    @Test
    fun goingOfflineWhileAStreamPlaysKeepsItPlayingAndClosedTheAppShowsOffline() = runTest {
        val graph = testGraph()
        val platform = FakeAppPlatform()
        val app = AppSession(graph, platform)
        app.play(FIRST)
        runCurrent()
        val active = assertNotNull(app.player.value)

        graph.holdOffline(true)
        runCurrent()
        assertEquals(listOf(Route.Home, Route.Player), app.navigator.backStack.value)
        assertSame(active, app.player.value)
        assertFalse(platform.playbacks.single().scripted.released)

        active.store.dispatch(PlayerCommand.Close)
        runCurrent()
        assertTrue(platform.playbacks.single().scripted.released)
        val shell = app.shell.state.value
        assertTrue(shell.offline)
        // This device keeps no downloads: offline only Settings shows.
        assertEquals(listOf(com.edde746.plezy.presentation.navigation.TopLevelDestination.SETTINGS), shell.destinations)
        assertEquals(com.edde746.plezy.presentation.navigation.TopLevelDestination.SETTINGS, shell.selected)
        app.close()
    }

    @Test
    fun aPlaybacksOpeningFirstFrameAndDisposalAreLeftInTheCrashReportsTrail() = runTest {
        val trail = mutableListOf<Breadcrumb>()
        // The trail earlier tests left waiting for a reporter goes to one that drops it.
        CrashCapture.breadcrumbs = CrashCapture.BreadcrumbSink {}
        CrashCapture.breadcrumbs = CrashCapture.BreadcrumbSink { trail += it }
        try {
            val (app, platform) = app()
            app.play(FIRST)
            runCurrent()
            platform.playbacks.single().scripted.report { it.copy(loaded = true, video = VideoInfo(1920, 1080, "h264", 24.0, DynamicRange.SDR)) }
            runCurrent()
            assertNotNull(app.player.value).store.dispatch(PlayerCommand.Close)
            runCurrent()
            val lifecycle = trail.filter { it.category == "player.lifecycle" }
            assertEquals(listOf("Player opened", "First frame", "Player disposed"), lifecycle.map { it.message })
            assertEquals(true, lifecycle.first().data["url"])
            assertEquals(false, lifecycle.last().data["replaced"])
            app.close()
        } finally {
            CrashCapture.breadcrumbs = null
        }
    }

    @Test
    fun settingsNeverOpensOverThePlayer() = runTest {
        val (app, _) = app()
        app.play(FIRST)
        runCurrent()
        assertFalse(app.openSettings())
        assertEquals(listOf(Route.Home, Route.Player), app.navigator.backStack.value)
        assertNotNull(app.player.value).store.dispatch(PlayerCommand.Close)
        runCurrent()
        assertTrue(app.openSettings())
        runCurrent()
        assertEquals(com.edde746.plezy.presentation.navigation.TopLevelDestination.SETTINGS, app.shell.state.value.selected)
        app.close()
    }

    @Test
    fun aPlayerIsDisposedOfOnceItsWatchTogetherRoomLetGoOfItOrAfterTwoSeconds() = runTest {
        val (app, platform) = app()
        val releasing = mutableListOf<Boolean>()
        var held = Job()
        app.playbacks.roomRelease = { _, replaced ->
            releasing += replaced
            held
        }
        app.play(FIRST)
        runCurrent()
        assertNotNull(app.player.value).store.dispatch(PlayerCommand.Close)
        runCurrent()
        assertEquals(listOf(false), releasing)
        assertNull(app.player.value)
        assertFalse(platform.playbacks.single().scripted.released, "the room still commands the player")
        held.complete()
        runCurrent()
        assertTrue(platform.playbacks.single().scripted.released)

        held = Job()
        app.play(SECOND)
        runCurrent()
        app.play(FIRST)
        runCurrent()
        assertEquals(listOf(false, true), releasing)
        assertEquals(2, platform.playbacks.size, "the next player waits for the one before to go")
        advanceTimeBy(1_999)
        assertFalse(platform.playbacks[1].scripted.released)
        advanceTimeBy(2)
        runCurrent()
        assertTrue(platform.playbacks[1].scripted.released, "a room that never lets go holds the player 2 s at most")
        assertEquals(3, platform.playbacks.size)
        assertEquals(FIRST.url, platform.playbacks[2].scripted.loads.single().url)
        app.playbacks.roomRelease = null
        app.close()
    }

    @Test
    fun cancellingAPlayWhileTheRoomStillHoldsTheOneItReplacesLeavesNoEmptyPlayer() = runTest {
        val (app, platform) = app()
        val held = Job()
        app.play(FIRST)
        runCurrent()
        app.playbacks.roomRelease = { _, _ -> held }
        app.play(SECOND)
        runCurrent()
        assertNull(app.player.value)

        assertTrue(app.cancelOpening())
        held.complete()
        runCurrent()
        assertEquals(listOf<Route>(Route.Home), app.navigator.backStack.value)
        assertEquals(1, platform.playbacks.size)
        assertTrue(platform.playbacks.single().scripted.released)
        app.playbacks.roomRelease = null
        app.close()
    }

    @Test
    fun aPlayAfterTheClosedPlayerWaitsForItsRoomToLetGoOfIt() = runTest {
        val (app, platform) = app()
        val held = Job()
        app.play(FIRST)
        runCurrent()
        app.playbacks.roomRelease = { _, _ -> held }
        assertNotNull(app.player.value).store.dispatch(PlayerCommand.Close)
        app.play(SECOND)
        runCurrent()
        assertEquals(1, platform.playbacks.size, "two engines never play at once")

        held.complete()
        runCurrent()
        assertTrue(platform.playbacks.first().scripted.released)
        assertEquals(SECOND.url, platform.playbacks.last().scripted.loads.single().url)
        app.playbacks.roomRelease = null
        app.close()
    }

    /** A cast that gives up on its player after another play of the same was asked for. */
    @Test
    fun cancellingOnePlayLeavesALaterOneOfTheSameVideoOpening() = runTest {
        val graph = testGraph()
        val platform = FakeAppPlatform()
        val app = AppSession(graph, platform)
        val teardown = CompletableDeferred<Unit>()
        graph.playbackCoordinator.registerMusicSession { teardown.await() }
        val given = PlayRequest.Url(FIRST.url)
        app.playbacks.play(given)
        runCurrent()
        assertTrue(app.cancelOpening())
        app.playbacks.play(PlayRequest.Url(FIRST.url))
        runCurrent()

        app.playbacks.cancelOpening(given)
        teardown.complete(Unit)
        runCurrent()
        assertEquals(1, platform.playbacks.size)
        app.close()
    }

    @Test
    fun theEndedPlaybacksAreAwaitedWhileTheirWatchTogetherRoomStillHoldsThePlayer() = runTest {
        val (app, platform) = app()
        val held = Job()
        app.playbacks.roomRelease = { _, _ -> held }
        app.play(FIRST)
        runCurrent()
        assertNotNull(app.player.value).store.dispatch(PlayerCommand.Close)
        runCurrent()
        var ended = false
        backgroundScope.launch {
            app.playbacks.awaitEnded()
            ended = true
        }
        runCurrent()
        assertFalse(ended, "the playback isn't disposed of yet: its last reports haven't gone")

        held.complete()
        runCurrent()
        assertTrue(platform.playbacks.single().scripted.released)
        assertTrue(ended)
        app.playbacks.roomRelease = null
        app.close()
    }

    @Test
    fun aQuitWhileAPlayWaitsForTheRoomToLetGoOpensNothing() = runTest {
        val (app, platform) = app()
        val held = Job()
        app.playbacks.roomRelease = { _, _ -> held }
        app.play(FIRST)
        runCurrent()
        app.play(SECOND)
        runCurrent()
        val quit = backgroundScope.launch { app.playbacks.shutdownVideo() }
        runCurrent()
        assertFalse(quit.isCompleted, "the first player still has its room")

        held.complete()
        runCurrent()
        assertTrue(quit.isCompleted)
        assertTrue(platform.playbacks.single().scripted.released, "the waiting play opened no player")
        app.play(SECOND)
        runCurrent()
        assertEquals(1, platform.playbacks.size, "nor does a later one")
        app.playbacks.roomRelease = null
        app.close()
    }

    @Test
    fun fullscreenThePlayerEnteredCarriesToTheNextEpisodeAndOutlivesThePlayerByDefault() = runTest {
        val (app, platform) = app()
        app.play(FIRST)
        runCurrent()
        assertNotNull(app.player.value).store.dispatch(PlayerCommand.ToggleFullscreen)
        app.play(SECOND)
        runCurrent()
        val next = assertNotNull(app.player.value).store
        assertTrue(next.state.value.fullscreen)
        assertTrue(next.ownsFullscreen, "the replaced player's fullscreen is the next one's")
        assertEquals(listOf("fullscreen true"), platform.log.filter { it.startsWith("fullscreen") })

        next.dispatch(PlayerCommand.Close)
        runCurrent()
        assertEquals(listOf("fullscreen true"), platform.log.filter { it.startsWith("fullscreen") })
        assertTrue(platform.isFullscreen, "Exit fullscreen on player close is off")
        app.close()
    }

    @Test
    fun withExitFullscreenOnPlayerCloseClosingThePlayerLeavesFullscreen() = runTest {
        val (app, platform) = app(exitFullscreenOnClose = true)
        platform.windowFullscreen = true
        app.play(FIRST)
        runCurrent()
        val store = assertNotNull(app.player.value).store
        assertFalse(store.ownsFullscreen)

        store.dispatch(PlayerCommand.Close)
        runCurrent()
        assertFalse(platform.isFullscreen)
        assertEquals(listOf("fullscreen false"), platform.log.filter { it.startsWith("fullscreen") })
        app.close()
    }

    @Test
    fun withExitFullscreenOnPlayerCloseTheNextEpisodeKeepsFullscreen() = runTest {
        val (app, platform) = app(exitFullscreenOnClose = true)
        platform.windowFullscreen = true
        app.play(FIRST)
        runCurrent()
        app.play(SECOND)
        runCurrent()
        assertTrue(platform.isFullscreen, "a playback replaced at once keeps the window fullscreen")
        app.close()
    }

    @Test
    fun fullscreenFromBeforeThePlayerOutlivesIt() = runTest {
        val (app, platform) = app()
        // Start in fullscreen, or F11 at a screen.
        platform.windowFullscreen = true
        app.play(FIRST)
        runCurrent()
        val store = assertNotNull(app.player.value).store
        assertTrue(store.state.value.fullscreen, "the player shows the window's fullscreen")
        assertFalse(store.ownsFullscreen)

        store.dispatch(PlayerCommand.Close)
        runCurrent()
        assertTrue(platform.isFullscreen)
        assertTrue(platform.log.none { it.startsWith("fullscreen") })
        app.close()
    }

    @Test
    fun aUrlsVideoHasNoPlayingKey() = runTest {
        val (app, _) = app()
        app.play(FIRST)
        runCurrent()
        assertNotNull(app.player.value)
        assertNull(app.playingKey.value)
        app.close()
    }

    @Test
    fun aSettingWrittenWhilePlayingRereadsTheSettingsOnlyAFewTimes() = runTest {
        var reads = 0
        val factory = inMemoryDatabase()
        val data = LocalData(
            { schema -> ObservedDriver(factory.createDriver(schema)) { sql, _ -> if ("device_setting" in sql) reads++ } },
            { 1_790_000_000_000L }, StandardTestDispatcher(testScheduler), {}, null,
        )
        val app = AppSession(testGraph(data), FakeAppPlatform())
        app.play(FIRST)
        runCurrent()
        assertNotNull(app.player.value)
        reads = 0
        data.deviceSettings.set(AppSettings.volume, 30.0)
        runCurrent()
        assertTrue(reads <= MAX_SETTINGS_READS, "a write read the device settings $reads times")
        app.close()
    }

    @Test
    fun aServerItemPlaysInItsOwnPlaybackUnderItsKey() = runTest {
        val (app, platform) = app()
        app.play(ITEM)
        runCurrent()
        assertNotNull(app.player.value)
        assertEquals("server-1:42", app.playingKey.value)
        assertEquals(listOf(Route.Home, Route.Player), app.navigator.backStack.value)

        app.play(ITEM)
        runCurrent()
        assertEquals(1, platform.playbacks.size, "the same item again only shows the player")
        app.close()
        assertNull(app.playingKey.value)
        assertTrue(platform.playbacks.single().scripted.released)
    }

    @Test
    fun aCardPlaysOnFromWhereItWasStoppedSinceItsListWasRead() = runTest {
        val (app, _) = app()
        val item = MediaItem("42", BackendKind.PLEX, MediaKind.MOVIE, title = "Film", serverId = "server-1", viewOffsetMs = 60_000)
        app.servers.watchStates.notifyProgress(item, viewOffset = 1_200_000, isNowWatched = false, serverAcknowledged = true)
        runCurrent()

        app.mediaActions.play(item)
        runCurrent()

        assertEquals(1_200_000L, (assertNotNull(app.player.value).request as PlayRequest.Item).item?.viewOffsetMs)
        app.close()
    }

    @Test
    fun closingEndsThePlaybackOnceAndForAll() = runTest {
        val (app, platform) = app()
        app.play(FIRST)
        runCurrent()

        app.close()
        assertNull(app.player.value)
        assertTrue(platform.playbacks.single().scripted.released)

        app.close()
        app.play(SECOND)
        runCurrent()
        assertEquals(1, platform.playbacks.size, "a closed app starts no playback")
        assertEquals(1, platform.log.count { it.endsWith("engine released") })
    }

    @Test
    fun aPlayStillOpeningWhenTheAppClosesNeverStarts() = runTest {
        val (app, platform) = app()
        app.play(FIRST)
        app.close()
        runCurrent()
        assertTrue(platform.playbacks.isEmpty())
        assertNull(app.player.value)
    }

    @Test
    fun aPlayWaitingOnTheMusicsTeardownOpensNothingOnceTheProfileSwitched() = runTest {
        val data = testData()
        data.profiles.upsert(LocalProfile(id = "profile-a", displayName = "A", createdAt = 0))
        data.profiles.upsert(LocalProfile(id = "profile-b", displayName = "B", createdAt = 0))
        ProfileIdentity(data).setActiveProfileId("profile-a")
        val graph = testGraph(data)
        val platform = FakeAppPlatform()
        val app = AppSession(graph, platform)
        app.profiles.hydrated.first { it }
        val teardown = CompletableDeferred<Unit>()
        graph.playbackCoordinator.registerMusicSession { teardown.await() }

        app.play(FIRST)
        runCurrent()
        app.profiles.switchProfile(app.profiles.profiles.value.single { it.id == "profile-b" }) { _, _ -> null }
        runCurrent()
        teardown.complete(Unit)
        runCurrent()

        assertEquals("profile-b", app.profiles.active.value?.id)
        assertTrue(platform.playbacks.isEmpty(), "the last profile's play never starts")
        assertNull(app.player.value)
        assertFalse(Route.Player in app.navigator.backStack.value)
        app.close()
    }

    @Test
    fun aVideoOpenWithNoProfilePlaysOnAsTheFirstProfileBecomesActive() = runTest {
        val data = testData()
        val graph = testGraph(data)
        val platform = FakeAppPlatform()
        val app = AppSession(graph, platform)
        app.profiles.hydrated.first { it }
        app.play(FIRST)
        runCurrent()
        val active = assertNotNull(app.player.value)

        // A sign-in makes the session's first profile active while the video plays.
        data.profiles.upsert(LocalProfile(id = "profile-a", displayName = "A", createdAt = 0))
        runCurrent()
        app.profiles.switchProfile(app.profiles.profiles.value.single()) { _, _ -> null }
        runCurrent()

        assertEquals("profile-a", app.profiles.active.value?.id)
        assertEquals(1, app.profileSession.value.count, "the screens start anew")
        assertSame(active, app.player.value, "the video plays on")
        assertFalse(platform.playbacks.single().scripted.released)
        assertEquals(listOf(Route.Home, Route.Player), app.navigator.backStack.value)
        app.close()
    }

    @Test
    fun aSwitchOnTheSignInStartsEveryScreenButTheSignInsAnew() = runTest {
        val data = testData()
        data.profiles.upsert(LocalProfile(id = "profile-a", displayName = "A", createdAt = 0))
        data.profiles.upsert(LocalProfile(id = "profile-b", displayName = "B", createdAt = 0))
        ProfileIdentity(data).setActiveProfileId("profile-a")
        val app = AppSession(testGraph(data), FakeAppPlatform())
        app.profiles.hydrated.first { it }
        val released = mutableListOf<Route>()
        app.navigator.retain(Route.Libraries, "probe", { Any() }) { released += Route.Libraries }
        app.onboarding.signedOut()
        app.navigator.retain(Route.SignIn, "probe", { Any() }) { released += Route.SignIn }

        app.profiles.switchProfile(app.profiles.profiles.value.single { it.id == "profile-b" }) { _, _ -> null }
        app.awaitScreensFor("profile-b")

        assertEquals(listOf<Route>(Route.Libraries), released, "the last profile's libraries go, the sign-in's flow stays")
        assertEquals(listOf<Route>(Route.SignIn), app.navigator.backStack.value)
        app.close()
    }

    @Test
    fun aScreenOpenedOnceTheScreensAreTheNewProfilesStays() = runTest {
        val data = testData()
        val graph = testGraph(data)
        val app = AppSession(graph, FakeAppPlatform())
        app.profiles.hydrated.first { it }
        data.profiles.upsert(LocalProfile(id = "profile-a", displayName = "A", createdAt = 0))
        runCurrent()

        // The switch returns before the screens restart for it (the dev launch's Watch Together room went with that
        // restart): opened after the wait, the screen is the new profile's and stays.
        app.profiles.switchProfile(app.profiles.profiles.value.single()) { _, _ -> null }
        app.awaitScreensFor("profile-a")
        assertEquals(1, app.profileSession.value.count, "the screens started anew first")
        app.navigator.navigate(Route.WatchTogether)
        runCurrent()

        assertEquals(listOf(Route.Home, Route.WatchTogether), app.navigator.backStack.value)
        app.close()
    }

    @Test
    fun aStopBeforeThePlayerOpensCancelsThePlay() = runTest {
        val graph = testGraph()
        val platform = FakeAppPlatform()
        val app = AppSession(graph, platform)
        val teardown = CompletableDeferred<Unit>()
        graph.playbackCoordinator.registerMusicSession { teardown.await() }

        app.play(FIRST)
        runCurrent()
        app.playbacks.stop()
        teardown.complete(Unit)
        runCurrent()
        assertTrue(platform.playbacks.isEmpty())
        assertNull(app.player.value)
        assertFalse(Route.Player in app.navigator.backStack.value)

        // The same video plays when asked again.
        app.play(FIRST)
        runCurrent()
        assertEquals(1, platform.playbacks.size)
        app.close()
    }

    private companion object {
        val FIRST = PlayRequest.Url("http://h/first.mkv")
        val SECOND = PlayRequest.Url("http://h/second.mkv")
        val ITEM = PlayRequest.Item(ServerId("server-1"), "42")

        /** The queries one device setting's write may rerun while a video plays: one per group of settings observed. */
        const val MAX_SETTINGS_READS = 24
    }
}
