package com.edde746.plezy.trackers

import com.edde746.plezy.model.WatchedRule
import com.edde746.plezy.settings.AppSettings
import dev.edde746.trackers.mdblist.MdblistProvider
import dev.edde746.trackers.simkl.SimklProvider
import dev.edde746.trackers.trakt.TraktProvider
import dev.edde746.trackers.TrackerService
import dev.edde746.trackers.TrackerSession
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

/**
 * Playback through the services' own clients against their scripted APIs: which endpoints one playback reaches, so
 * that a watch is recorded once, by the service's own rule or by a history write when the server's threshold is lower.
 */
class TrackerServicesPlaybackTest {
    private val fixtures = mutableListOf<TrackerFixture>()

    @AfterTest
    fun close() = fixtures.forEach { it.close() }

    private val now = 1_790_000_000L
    private val session = TrackerSession("a0", "r0", expiresAt = 4_000_000_000, username = "alex", createdAt = now)

    /** One service's real client against [service], connected; the media server's threshold is [thresholdPercent]. */
    private suspend fun TestScope.connected(name: TrackerService, service: ScriptedService, thresholdPercent: Int): TrackerFixture {
        val setup = service.setup()
        val provider = when (name) {
            TrackerService.TRAKT -> TraktProvider(setup, "client-id", "client-secret")
            TrackerService.SIMKL -> SimklProvider(setup, "client-id", "legacy-client-id")
            else -> MdblistProvider(setup, "client-id")
        }
        val f = TrackerFixture(this, services = emptyList(), realProviders = listOf(provider)).also { fixtures += it }
        f.backend.rule = WatchedRule.Plex(thresholdPercent = thresholdPercent)
        f.connect(name, session)
        return f
    }

    private fun answering(statuses: Map<String, Int> = emptyMap()): (Recorded) -> Answer =
        { request -> json("{}", statuses[request.path] ?: 201) }

    private val episode = episodeItem("tt0903747", 1, 3)

    /** Plays [episode] from 0 to [to] % in 5 % steps, then leaves it there. */
    private fun TrackerFixture.play(to: Int) {
        observer.start(episode, backend, at(0, 100))
        for (position in 5..to step 5) observer.onPosition(at(position, 100))
        observer.onPosition(at(to, 100))
        observer.onVideoStopped(at(to, 100))
        drain()
    }

    private fun ScriptedService.paths() = requests.map { it.path }

    @Test
    fun traktFilesAWatchBelowItsOwnRuleInHistory() = runTest {
        val answer = answering()
        val trakt = ScriptedService(this) { answer(it) }
        val f = connected(TrackerService.TRAKT, trakt, thresholdPercent = 50)
        f.play(60)
        assertEquals(listOf("/scrobble/start", "/scrobble/stop", "/sync/history"), trakt.paths())
        assertEquals(60.0, trakt.to("/scrobble/stop").single().field("progress")!!.toDouble())
        assertEquals(
            parse("""{"shows":[{"ids":{"imdb":"tt0903747"},"seasons":[{"number":1,"episodes":[{"number":3}]}]}]}"""),
            parse(trakt.to("/sync/history").single().body),
        )
    }

    @Test
    fun traktLeavesAWatchAtItsOwnRuleToTheStopUnlessTheStopFailed() = runTest {
        val answer = answering()
        val trakt = ScriptedService(this) { answer(it) }
        connected(TrackerService.TRAKT, trakt, thresholdPercent = 70).play(85)
        assertEquals(listOf("/scrobble/start", "/scrobble/stop"), trakt.paths())

        val failing = answering(mapOf("/scrobble/stop" to 500))
        val unconfirmed = ScriptedService(this) { failing(it) }
        connected(TrackerService.TRAKT, unconfirmed, thresholdPercent = 70).play(85)
        assertEquals(listOf("/scrobble/start", "/scrobble/stop", "/sync/history"), unconfirmed.paths())
    }

    @Test
    fun traktCheckpointsASeekAsPauseThenStart() = runTest {
        val answer = answering()
        val trakt = ScriptedService(this) { answer(it) }
        val f = connected(TrackerService.TRAKT, trakt, thresholdPercent = 90)
        f.observer.start(episode, f.backend, at(10, 100))
        f.observer.onPosition(at(40, 100))
        f.drain()
        assertEquals(listOf("/scrobble/start", "/scrobble/pause", "/scrobble/start"), trakt.paths())
        assertEquals(listOf("10.0", "40.0", "40.0"), trakt.requests.map { it.field("progress") })
    }

    @Test
    fun traktHearsAPlaybackFromTheStartOnceItPassesTheFirstPercent() = runTest {
        val answer = answering()
        val trakt = ScriptedService(this) { answer(it) }
        val f = connected(TrackerService.TRAKT, trakt, thresholdPercent = 90)
        f.observer.start(episode, f.backend, at(0, 1000))
        f.drain()
        assertEquals(emptyList(), trakt.paths(), "Trakt ignores a stop below 1 %")
        f.observer.onPosition(at(5, 1000))
        f.observer.onPosition(at(10, 1000))
        f.drain()
        assertEquals(listOf("/scrobble/start"), trakt.paths())
        assertEquals("1.0", trakt.requests.single().field("progress"))
    }

    @Test
    fun simklRecordsAWatchItself() = runTest {
        val answer = answering()
        val simkl = ScriptedService(this) { answer(it) }
        connected(TrackerService.SIMKL, simkl, thresholdPercent = 90).play(95)
        assertEquals(listOf("/scrobble/start", "/scrobble/stop"), simkl.paths())

        val low = ScriptedService(this) { answer(it) }
        connected(TrackerService.SIMKL, low, thresholdPercent = 75).play(76)
        assertEquals(listOf("/scrobble/start", "/scrobble/stop"), low.paths(), "Simkl records it from the server's 75 %")
    }

    @Test
    fun simklAndMdblistAreToldTheServersThresholdInEveryReport() = runTest {
        val answer = answering()
        val simkl = ScriptedService(this) { answer(it) }
        connected(TrackerService.SIMKL, simkl, thresholdPercent = 75).play(76)
        assertEquals(listOf("75", "75"), simkl.requests.map { it.url.parameters["min_progress"] })

        val mdblist = ScriptedService(this) { answer(it) }
        val f = connected(TrackerService.MDBLIST, mdblist, thresholdPercent = 90)
        f.observer.start(episode, f.backend, at(0, 100))
        f.observer.onPosition(at(85, 100))
        f.observer.onPlayingChanged(false, at(85, 100))
        f.observer.onVideoStopped(at(85, 100))
        f.drain()
        assertEquals(4, mdblist.requests.size, "a stop below the server's 90 % is no watch, so nothing more goes")
        assertEquals(listOf("90", "90", "90", "90"), mdblist.requests.map { it.url.parameters["min_progress"] })
    }

    @Test
    fun aStopJustBelowTheThresholdIsJudgedOnceAtTheProgressSent() = runTest {
        val answer = answering()
        val simkl = ScriptedService(this) { answer(it) }
        val f = connected(TrackerService.SIMKL, simkl, thresholdPercent = 90)
        f.observer.start(episode, f.backend, at(0, 100))
        for (position in 5..95 step 5) f.observer.onPosition(at(position, 100))
        // Counted at the crossing; the stop is a hair under 90 %, and Simkl hears it as such.
        f.observer.onPosition(TrackedPosition(89_999, 100_000))
        f.observer.onVideoStopped(TrackedPosition(89_999, 100_000))
        f.drain()
        assertEquals(listOf("/scrobble/start", "/scrobble/stop", "/sync/history"), simkl.paths())
        assertEquals("89.99", simkl.to("/scrobble/stop").single().field("progress"))
    }

    @Test
    fun mdblistCheckpointsASeekThroughStartAndStaysSilentWhenOff() = runTest {
        val answer = answering()
        val mdblist = ScriptedService(this) { answer(it) }
        val f = connected(TrackerService.MDBLIST, mdblist, thresholdPercent = 90)
        f.observer.start(episode, f.backend, at(0, 100))
        f.observer.onPosition(at(40, 100))
        f.drain()
        assertEquals(listOf("/v2/scrobble/start", "/v2/scrobble/start"), mdblist.paths())

        f.set(AppSettings.scrobble(TrackerService.MDBLIST), false)
        f.observer.onVideoStopped(at(95, 100))
        f.coordinator.watchMarks.mark(movieItem(), f.backend, true)
        f.drain()
        assertEquals(2, mdblist.requests.size)
    }
}
