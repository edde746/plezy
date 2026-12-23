package com.edde746.plezy.app

import com.edde746.plezy.backend.FakeMediaBackend
import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.livetv.FakeLiveTv
import com.edde746.plezy.livetv.LiveTimelineState
import com.edde746.plezy.livetv.LiveTvChannel
import com.edde746.plezy.livetv.LiveTvLaunch
import com.edde746.plezy.livetv.LiveTvStartPosition
import com.edde746.plezy.livetv.liveTvChannelItem
import com.edde746.plezy.livetv.playback.FakeLivePlaybackSession
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.playback.session.PlayRequest
import com.edde746.plezy.presentation.livetv.LiveTvServers
import com.edde746.plezy.servers.LiveTvServerEntry
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class AppSessionLiveQuitTest {
    @Test
    fun quittingWaitsForTheLiveSessionsLastReport() = runTest {
        val tuned = FakeLivePlaybackSession("ch-1").apply { holdReports = true }
        val backend = FakeMediaBackend("srv-1").also { it.liveTv = FakeLiveTv().apply {
            start = { _, _, _ -> tuned }
            schedule = { _, _ -> emptyList() }
        } }
        val entry = LiveTvServerEntry(ServerId("srv-1"), "dvr-1")
        val servers = object : LiveTvServers {
            override val entries = listOf(entry)
            override fun client(serverId: ServerId): MediaBackend = backend
        }
        val channel = LiveTvChannel(key = "ch-1", serverId = "srv-1", liveDvrKey = "dvr-1")
        val app = AppSession(testGraph(), FakeAppPlatform())
        app.play(
            PlayRequest.Live(
                LiveTvLaunch(entry.serverId, "dvr-1", channel, listOf(channel), LiveTvStartPosition.LIVE, liveTvChannelItem(channel, backend.backend, "srv-1")),
                servers,
            ),
        )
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
}
