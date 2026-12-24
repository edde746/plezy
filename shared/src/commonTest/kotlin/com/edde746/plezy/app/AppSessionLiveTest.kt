package com.edde746.plezy.app

import com.edde746.plezy.backend.FakeMediaBackend
import com.edde746.plezy.input.PlayerCommand
import com.edde746.plezy.livetv.FakeLiveTv
import com.edde746.plezy.livetv.LiveTimelineState
import com.edde746.plezy.livetv.LiveTvChannel
import com.edde746.plezy.livetv.LiveTvLaunch
import com.edde746.plezy.livetv.LiveTvStartPosition
import com.edde746.plezy.livetv.liveTvChannelItem
import com.edde746.plezy.livetv.playback.FakeLivePlaybackSession
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.music.FakeCarSource
import com.edde746.plezy.playback.session.PlayRequest
import com.edde746.plezy.presentation.livetv.FakeLiveTvServers
import com.edde746.plezy.servers.LiveTvServerEntry
import com.edde746.plezy.settings.AppSettings
import dev.edde746.mpv.engine.DynamicRange
import dev.edde746.mpv.engine.VideoInfo
import kotlin.test.assertNotNull
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class AppSessionLiveTest {
    private val tuned = FakeLivePlaybackSession("ch-1")

    /** [app] plays a channel, tuned as [tuned] once [tune] is done. */
    private fun play(app: AppSession, tune: CompletableDeferred<Unit> = CompletableDeferred(Unit)) {
        val backend = FakeMediaBackend("srv-1").also {
            it.liveTv = FakeLiveTv().apply {
                start = { _, _, _ ->
                    tune.await()
                    tuned
                }
                schedule = { _, _ -> emptyList() }
            }
        }
        val entry = LiveTvServerEntry(ServerId("srv-1"), "dvr-1")
        val servers = FakeLiveTvServers(listOf(entry), listOf(backend))
        val channel = LiveTvChannel(key = "ch-1", serverId = "srv-1", liveDvrKey = "dvr-1")
        app.play(
            PlayRequest.Live(
                LiveTvLaunch(entry.serverId, "dvr-1", channel, listOf(channel), LiveTvStartPosition.LIVE, liveTvChannelItem(channel, backend.backend, "srv-1")),
                servers,
            ),
        )
    }

    @Test
    fun quittingWaitsForTheLiveSessionsLastReport() = runTest {
        tuned.holdReports = true
        val app = AppSession(testGraph(), FakeAppPlatform())
        play(app)
        advanceTimeBy(3.seconds)
        runCurrent()
        assertEquals(listOf(LiveTimelineState.PLAYING), tuned.states)

        val quit = async { app.playbacks.shutdownVideo() }
        runCurrent()
        assertFalse(quit.isCompleted)
        tuned.completeReport(0, null)
        runCurrent()
        assertEquals(listOf(LiveTimelineState.PLAYING, LiveTimelineState.STOPPED), tuned.states)
        assertFalse(quit.isCompleted, "the stop is on its way")
        tuned.completeReport(1, null)
        runCurrent()
        assertTrue(quit.isCompleted)
        app.close()
    }

    @Test
    fun aChannelStillTuningAsAPhoneAppLeavesOpensPausedAndPlaysOnReturn() = runTest {
        val tune = CompletableDeferred<Unit>()
        val platform = FakeAppPlatform(formFactor = FormFactor.HANDHELD)
        val graph = testGraph()
        val app = AppSession(graph, platform)
        graph.setForeground(true)
        play(app, tune)
        runCurrent()
        graph.setForeground(false)
        runCurrent()
        tune.complete(Unit)
        runCurrent()
        val engine = platform.playbacks.single().scripted
        engine.open(0.0)
        runCurrent()
        assertTrue(engine.state.paused)

        graph.setForeground(true)
        runCurrent()
        assertFalse(engine.state.paused, "back: it was about to play")
        app.close()
    }

    /** The app comes to the front while the channel is still tuning. */
    @Test
    fun aChannelOpenedBeforeTheAppIsInFrontPlaysOnceItIsButNotInACarThatNeverAnswered() = runTest {
        for (car in listOf(null, FakeCarSource().apply { neverAnswer = true })) {
            val tune = CompletableDeferred<Unit>()
            val platform = FakeAppPlatform(formFactor = FormFactor.HANDHELD, car = car)
            val graph = testGraph()
            val app = AppSession(graph, platform)
            play(app, tune)
            advanceTimeBy(3.seconds)
            runCurrent()
            graph.setForeground(true)
            runCurrent()
            tune.complete(Unit)
            runCurrent()
            val engine = platform.playbacks.single().scripted
            engine.open(0.0)
            runCurrent()
            assertEquals(car != null, engine.state.paused, "car: ${car != null}, ${engine.pauses}")
            app.close()
        }
    }

    @Test
    fun aStreamEndingWhileTheClosingTvPlayerWaitsForTheDisplayIsNotTunedAgain() = runTest {
        val restored = CompletableDeferred<Unit>()
        val platform = FakeAppPlatform(formFactor = FormFactor.TV, exitRestore = restored)
        val graph = testGraph()
        graph.data.deviceSettings.set(AppSettings.matchContentFrameRate, true)
        val app = AppSession(graph, platform)
        graph.setForeground(true)
        play(app)
        runCurrent()
        val engine = platform.playbacks.single().scripted
        engine.report { it.copy(loaded = true, playbackRestarts = 1, video = VideoInfo(1920, 1080, "hevc", 23.976, DynamicRange.SDR)) }
        runCurrent()

        assertNotNull(app.player.value).store.dispatch(PlayerCommand.Close)
        runCurrent()
        assertTrue(assertNotNull(app.player.value).exiting.value)
        engine.report { it.copy(eof = true) }
        advanceTimeBy(3.seconds)
        runCurrent()
        assertEquals(0, tuned.recoveries.size)
        assertEquals(1, engine.loads.size)
        assertTrue(tuned.states.isEmpty(), "no heartbeat of a player on its way out")

        restored.complete(Unit)
        runCurrent()
        assertEquals(listOf(LiveTimelineState.STOPPED), tuned.states)
        app.close()
    }
}
