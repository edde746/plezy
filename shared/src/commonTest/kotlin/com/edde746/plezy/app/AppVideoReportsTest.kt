package com.edde746.plezy.app

import com.edde746.plezy.backend.TranscodeQualityPreset
import com.edde746.plezy.data.connections.ConnectionStore
import com.edde746.plezy.data.connections.StoredConnection
import com.edde746.plezy.input.InputEvent
import com.edde746.plezy.input.InputKey
import com.edde746.plezy.input.KeyModifiers
import com.edde746.plezy.input.PlayerCommand
import com.edde746.plezy.jellyfin.FakeResponse
import com.edde746.plezy.jellyfin.JellyfinTestServer
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.music.FakeCarSource
import com.edde746.plezy.playback.session.PlayRequest
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.profiles.LocalProfile
import com.edde746.plezy.profiles.ProfileConnection
import com.edde746.plezy.profiles.ProfileConnectionRegistry
import com.edde746.plezy.profiles.ProfileIdentity
import com.edde746.plezy.secrets.MemorySecretStore
import com.edde746.plezy.servers.OfflineWatchActionType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * A server item's playback in the running app: its server hears it stopped where it was as the app ends, and the
 * player's pause key while the file reopens is how the new file opens.
 */
class AppVideoReportsTest {
    /** The movie's playback info answers once this completes. */
    private var playbackInfo = CompletableDeferred(Unit)

    /** The server answers a stopped report once this completes. */
    private var stopAnswered = CompletableDeferred(Unit)

    /** Stopped reports the server answered: their client waited for the answer. */
    private var stopsAnswered = 0

    private val server = JellyfinTestServer(
        handler = { request ->
            when {
                request.path == "/Users/user-1" || request.path == "/Users/Me" ->
                    FakeResponse(200, """{"Id":"user-1","Name":"edde","Policy":{"IsAdministrator":false}}""")
                request.path == "/UserViews" ->
                    FakeResponse(200, """{"Items":[{"Id":"lib-movies","Name":"Movies","CollectionType":"movies","Type":"CollectionFolder"}]}""")
                request.path == "/Items/movie-1" -> FakeResponse(200, """{"Id":"movie-1","Type":"Movie","Name":"Heat","MediaSources":$SOURCES}""")
                request.path == "/Items/movie-1/PlaybackInfo" -> {
                    playbackInfo.await()
                    FakeResponse(200, """{"PlaySessionId":"play-1","MediaSources":$SOURCES}""")
                }
                request.path == "/Sessions/Playing/Stopped" -> {
                    stopAnswered.await()
                    stopsAnswered++
                    FakeResponse(204, "")
                }
                request.path.startsWith("/Sessions/Playing") -> FakeResponse(204, "")
                request.path == "/UserPlayedItems/movie-1" -> FakeResponse(200, """{"Played":true,"PlaybackPositionTicks":0}""")
                else -> FakeResponse(404)
            }
        },
    )

    @Test
    fun `closing the app reports the playing video stopped where it was`() = runTest {
        val app = appWithJellyfin()
        val movie = MediaItem("movie-1", BackendKind.JELLYFIN, MediaKind.MOVIE, title = "Heat", serverId = "machine-1", durationMs = 600_000)
        app.play(PlayRequest.Item(ServerId("machine-1"), "movie-1", item = movie))
        runCurrent()
        val engine = platform.playbacks.single().scripted
        engine.open(600.0)
        engine.play(120.0)
        runCurrent()
        assertTrue(server.requests.any { it.path == "/Sessions/Playing" }, "${server.requests.map { it.path }}")

        app.close()
        runCurrent()
        val stopped = server.requests.filter { it.path == "/Sessions/Playing/Stopped" }
        assertEquals(1, stopped.size, "${server.requests.map { it.path }}")
        assertTrue("\"PositionTicks\":1200000000" in stopped.single().body, stopped.single().body)
        assertTrue(engine.released)
    }

    @Test
    fun `a switch to a profile without the videos server still reports where the video stopped`() = runTest {
        stopAnswered = CompletableDeferred()
        val app = appWithJellyfin()
        app.graph.data.profiles.upsert(LocalProfile(id = "profile-2", displayName = "Other", createdAt = 0))
        val other = app.profiles.profiles.first { all -> all.any { it.id == "profile-2" } }.single { it.id == "profile-2" }
        val movie = MediaItem("movie-1", BackendKind.JELLYFIN, MediaKind.MOVIE, title = "Heat", serverId = "machine-1", durationMs = 600_000)
        app.play(PlayRequest.Item(ServerId("machine-1"), "movie-1", item = movie))
        runCurrent()
        val engine = platform.playbacks.single().scripted
        engine.open(600.0)
        engine.play(120.0)
        runCurrent()

        app.profiles.switchProfile(other) { _, _ -> null }
        advanceTimeBy(5.seconds)
        assertFalse(ServerId("machine-1") in app.servers.manager.registeredServerIds, "the server went with its profile")
        stopAnswered.complete(Unit)
        advanceTimeBy(5.seconds)

        val stopped = server.requests.filter { it.path == "/Sessions/Playing/Stopped" }
        assertEquals(1, stopped.size, "${server.requests.map { it.path }}")
        assertTrue("\"PositionTicks\":1200000000" in stopped.single().body, stopped.single().body)
        assertEquals(1, stopsAnswered, "the report was cut off")
        app.close()
    }

    @Test
    fun `a TV leaving a video past its credits closes it as finished and refreshes continue watching`() = runTest {
        val app = appWithJellyfin(tv)
        app.graph.setForeground(true)
        val movie = MediaItem("movie-1", BackendKind.JELLYFIN, MediaKind.MOVIE, title = "Heat", serverId = "machine-1", durationMs = 600_000)
        app.play(PlayRequest.Item(ServerId("machine-1"), "movie-1", item = movie))
        runCurrent()
        val engine = tv.playbacks.single().scripted
        engine.open(600.0)
        engine.play(590.0)
        runCurrent()
        fun resumeReads() = server.requests.count { it.path.endsWith("/Items/Resume") || it.path == "/UserItems/Resume" }
        val before = resumeReads()

        app.graph.setForeground(false)
        runCurrent()
        assertFalse(Route.Player in app.navigator.stacks.value, "the player closed")
        assertTrue(engine.released)
        val stopped = server.requests.single { it.path == "/Sessions/Playing/Stopped" }
        assertTrue("\"PositionTicks\":6000000000" in stopped.body, "reported at its end: ${stopped.body}")
        assertTrue(resumeReads() > before, "continue watching refreshed: ${server.requests.map { it.path }}")
        app.close()
    }

    @Test
    fun `continue watching is read again once the server took what was watched offline`() = runTest {
        val app = appWithJellyfin(queuedWatched = "movie-1")
        runCurrent()
        val paths = server.requests.map { it.path }
        val replayed = paths.indexOf("/UserPlayedItems/movie-1")
        assertTrue(replayed >= 0, "$paths")
        assertTrue(paths.drop(replayed).any { it == "/UserItems/Resume" }, "$paths")
        app.close()
    }

    @Test
    fun `the pause key while the file reopens opens the new file paused`() = runTest {
        val app = appWithJellyfin()
        val movie = MediaItem("movie-1", BackendKind.JELLYFIN, MediaKind.MOVIE, title = "Heat", serverId = "machine-1", durationMs = 600_000)
        app.play(PlayRequest.Item(ServerId("machine-1"), "movie-1", item = movie))
        runCurrent()
        val engine = platform.playbacks.single().scripted
        engine.open(600.0)
        engine.play(120.0)
        runCurrent()
        val store = assertNotNull(app.player.value).store

        store.dispatch(PlayerCommand.SelectQuality(TranscodeQualityPreset.P720_2MBPS))
        store.onInput(InputEvent.KeyDown(InputKey.MEDIA_PAUSE, KeyModifiers.NONE))
        runCurrent()
        assertEquals(2, engine.loads.size)
        assertEquals(true, engine.pauses.last(), "paused as it reopened, the file opens paused: ${engine.pauses}")
        app.close()
    }

    /** The app comes to the front while the movie is still resolving. */
    @Test
    fun `a movie opened before the app is in front plays once it is but not in a car that never answered`() = runTest {
        for (car in listOf(null, FakeCarSource().apply { neverAnswer = true })) {
            playbackInfo = CompletableDeferred()
            val handheld = FakeAppPlatform(formFactor = FormFactor.HANDHELD, car = car)
            val app = appWithJellyfin(handheld)
            val movie = MediaItem("movie-1", BackendKind.JELLYFIN, MediaKind.MOVIE, title = "Heat", serverId = "machine-1", durationMs = 600_000)
            app.play(PlayRequest.Item(ServerId("machine-1"), "movie-1", item = movie))
            advanceTimeBy(3.seconds)
            runCurrent()
            app.graph.setForeground(true)
            runCurrent()
            playbackInfo.complete(Unit)
            runCurrent()
            val engine = handheld.playbacks.single().scripted
            engine.open(600.0)
            runCurrent()
            assertEquals(car != null, engine.state.paused, "car: ${car != null}, ${engine.pauses}")
            app.close()
            runCurrent()
        }
    }

    private val platform = FakeAppPlatform()
    private val tv = FakeAppPlatform(formFactor = FormFactor.TV)

    /** The app on [platform] with [server]'s Jellyfin connection bound to the active profile, its libraries loaded. */
    private suspend fun TestScope.appWithJellyfin(platform: FakeAppPlatform = this@AppVideoReportsTest.platform, queuedWatched: String? = null): AppSession {
        val data = testData()
        if (queuedWatched != null) {
            data.offlineWatch.insertMark("profile-1", ServerId("machine-1"), "machine-1/user-1", queuedWatched, OfflineWatchActionType.WATCHED)
        }
        val secrets = MemorySecretStore()
        val connection = server.connection()
        ConnectionStore(data, secrets).upsert(StoredConnection(connection.id, connection.kind, connection.toConfigJson(), connection.createdAt))
        data.profiles.upsert(LocalProfile(id = "profile-1", displayName = "Me", createdAt = 0))
        ProfileConnectionRegistry(data, secrets).upsert(
            ProfileConnection(profileId = "profile-1", connectionId = connection.id, userIdentifier = "user-1"),
            makeDefault = true,
        )
        ProfileIdentity(data).setActiveProfileId("profile-1")
        val app = AppSession(testGraph(data, http = server.http, secrets = secrets), platform)
        app.servers.libraries.state.first { it.hasLoaded }
        return app
    }

    private companion object {
        const val SOURCES = """[{"Id":"src-1","Container":"mkv","SupportsDirectPlay":true,"MediaStreams":[{"Index":0,"Type":"Video"}]}]"""
    }
}
