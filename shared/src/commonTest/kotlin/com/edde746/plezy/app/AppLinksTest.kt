package com.edde746.plezy.app

import com.edde746.plezy.data.connections.ConnectionStore
import com.edde746.plezy.jellyfin.FakeResponse
import com.edde746.plezy.jellyfin.JellyfinTestServer
import com.edde746.plezy.playback.session.PlayRequest
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.profiles.BootRoute
import com.edde746.plezy.profiles.LocalProfile
import com.edde746.plezy.profiles.ProfileConnection
import com.edde746.plezy.profiles.ProfileConnectionRegistry
import com.edde746.plezy.profiles.ProfileIdentity
import com.edde746.plezy.profiles.computePinHash
import com.edde746.plezy.profiles.jellyfin
import com.edde746.plezy.profiles.stored
import com.edde746.plezy.secrets.MemorySecretStore
import com.edde746.plezy.strings.T
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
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
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** Links in the running app, its one server (Ben's) never answering. */
class AppLinksTest {
    private suspend fun TestScope.app(active: String, pin: String? = null): Pair<AppSession, FakeAppPlatform> {
        val data = testData()
        val secrets = MemorySecretStore()
        data.profiles.upsert(LocalProfile(id = "a", displayName = "Ann", createdAt = 0))
        data.profiles.upsert(LocalProfile(id = "b", displayName = "Ben", pinHash = pin?.let(::computePinHash), createdAt = 0))
        val server = jellyfin()
        ConnectionStore(data, secrets).upsert(server.stored())
        ProfileConnectionRegistry(data, secrets).upsert(ProfileConnection("b", server.id, server.accessToken, server.userId))
        ProfileIdentity(data).setActiveProfileId(active)
        val platform = FakeAppPlatform()
        return AppSession(testGraph(data, secrets = secrets), platform)
            // The servers' answers come off the test's scheduler.
            .also { app -> app.profiles.bindState.first { !it.unsettled } } to platform
    }

    @Test
    fun `backing out of the PIN a link asks leaves the video playing`() = runTest {
        val (app, platform) = app(active = "a", pin = "1234")
        app.play(PlayRequest.Url("http://h/video.mkv"))
        runCurrent()

        app.links.open("plezy://open?profile=b")
        app.onboarding.pin.request.filterNotNull().first()
        app.onboarding.pin.cancel()
        runCurrent()

        assertNotNull(app.playbacks.active.value)
        assertEquals(1, platform.playbacks.size)
        app.close()
    }

    @Test
    fun `a video started by hand stops a link still waiting for its server`() = runTest {
        val (app, platform) = app(active = "b")
        app.links.open("plezy://play?server=jf-machine&id=1")
        advanceTimeBy(1.seconds)
        app.play(PlayRequest.Url("http://h/video.mkv"))
        advanceTimeBy(5.minutes)
        runCurrent()
        assertEquals(1, platform.playbacks.size)
        assertNull(app.links.message.value)
        app.close()
    }

    @Test
    fun `a link whose profile switch fails says so`() = runTest {
        val (app, _) = app(active = "a")
        app.links.open("plezy://open?profile=Ben")
        assertEquals(T.errors.failedToSwitchProfile("Ben"), app.links.message.filterNotNull().first())
        assertEquals("a", app.profiles.active.value?.id)
        app.close()
    }

    @Test
    fun `a newer link takes the PIN of the one it replaces off the screen`() = runTest {
        val (app, _) = app(active = "a", pin = "1234")
        app.links.open("plezy://open?profile=Ben")
        val pin = app.onboarding.pin
        assertEquals("Ben", pin.request.filterNotNull().first().title)

        app.links.open("plezy://open")
        runCurrent()
        assertNull(pin.request.value)
        assertNull(app.links.message.value)
        assertEquals("a", app.profiles.active.value?.id)
        app.close()
    }

    @Test
    fun `a video started by hand takes the PIN of a link off the screen`() = runTest {
        val (app, platform) = app(active = "a", pin = "1234")
        app.links.open("plezy://open?profile=Ben")
        app.onboarding.pin.request.filterNotNull().first()
        app.play(PlayRequest.Url("http://h/video.mkv"))
        runCurrent()
        assertNull(app.onboarding.pin.request.value)
        assertEquals(1, platform.playbacks.size)
        assertNotNull(app.player.value)
        app.close()
    }

    @Test
    fun `a link waits for a required profile choice and then runs once`() = runTest {
        val (app, _) = app(active = "a")
        app.onboarding.enter(BootRoute.PICK_PROFILE, recoveryRequired = false)
        app.links.open("plezy://play?server=gone&id=1&profile=Ann")
        advanceTimeBy(5.minutes)
        assertNull(app.links.message.value, "it neither plays nor gives up under the picker")

        app.onboarding.profileChosen(Route.ProfilePicker(required = true))
        assertEquals(T.deepLinks.serverUnavailable, app.links.message.filterNotNull().first())
        app.links.dismissMessage(T.deepLinks.serverUnavailable)
        advanceTimeBy(5.minutes)
        assertNull(app.links.message.value)
        app.close()
    }

    @Test
    fun `a link to the only server waits for it when it answers seconds after the app is entered`() = runTest {
        var down = true
        val server = JellyfinTestServer(handler = { request -> if (down) FakeResponse(503) else answer(request.path) })
        val (app, platform) = appOn(server, "b" to listOf(server.connection()), active = "b")

        app.links.open("plezy://play?server=machine-1&id=movie-1")
        advanceTimeBy(3.seconds)
        // Back 3 s later: the app's next check of its servers finds it within the link's wait.
        down = false
        advanceTimeBy(15.seconds)
        runCurrent()

        assertNull(app.links.message.value)
        assertEquals(1, platform.playbacks.size, "the link's video plays")
        app.close()
    }

    @Test
    fun `a link into another profile waits for its slow server though the app was offline`() = runTest {
        val server = JellyfinTestServer(
            dispatcher = StandardTestDispatcher(testScheduler),
            handler = { request ->
                when (request.url.host) {
                    "a.local" -> FakeResponse(503)
                    "fast.local" -> answer(request.path, "machine-f")
                    else -> {
                        // Its user's health answers 7 s late.
                        if (request.path == "/Users/Me") delay(7.seconds)
                        answer(request.path)
                    }
                }
            },
        )
        val slow = server.connection()
        val fast = slow.copy(id = "machine-f/user-1", baseUrl = "http://fast.local:8096", serverMachineId = "machine-f", serverName = "machine-f")
        val down = slow.copy(id = "machine-a/user-1", baseUrl = "http://a.local:8096", serverMachineId = "machine-a", serverName = "machine-a")
        val (app, platform) = appOn(server, "a" to listOf(down), "b" to listOf(slow, fast), active = "a")
        advanceTimeBy(2.seconds)
        assertTrue(app.offline, "the first profile's only server is down")

        app.links.open("plezy://play?server=machine-1&id=movie-1&profile=b")
        advanceTimeBy(20.seconds)
        runCurrent()

        assertEquals("b", app.profiles.active.value?.id)
        assertNull(app.links.message.value)
        assertEquals(1, platform.playbacks.size, "the link's video plays")
        app.close()
    }

    @Test
    fun `a link that replaces another during its switch waits for the slow server of the profile it lands in`() = runTest {
        val server = JellyfinTestServer(
            dispatcher = StandardTestDispatcher(testScheduler),
            handler = { request ->
                when (request.url.host) {
                    "a.local" -> FakeResponse(503)
                    "fast.local" -> {
                        if (request.path == "/Users/Me") delay(2.seconds)
                        answer(request.path, "machine-f")
                    }
                    else -> {
                        if (request.path == "/Users/Me") delay(7.seconds)
                        answer(request.path)
                    }
                }
            },
        )
        val slow = server.connection()
        val fast = slow.copy(id = "machine-f/user-1", baseUrl = "http://fast.local:8096", serverMachineId = "machine-f", serverName = "machine-f")
        val down = slow.copy(id = "machine-a/user-1", baseUrl = "http://a.local:8096", serverMachineId = "machine-a", serverName = "machine-a")
        val (app, platform) = appOn(server, "a" to listOf(down), "b" to listOf(slow, fast), active = "a")
        advanceTimeBy(2.seconds)
        assertTrue(app.offline, "the first profile's only server is down")

        app.links.open("plezy://open?profile=b")
        advanceTimeBy(1.seconds)
        // Opened while the switch to the second profile is under way, still offline.
        app.links.open("plezy://play?server=machine-1&id=movie-1")
        advanceTimeBy(20.seconds)
        runCurrent()

        assertEquals("b", app.profiles.active.value?.id)
        assertNull(app.links.message.value)
        assertEquals(1, platform.playbacks.size, "the second link's video plays")
        app.close()
    }

    @Test
    fun `an invalid link while another waits for its server leaves that one waiting`() = runTest {
        var down = true
        val server = JellyfinTestServer(handler = { request -> if (down) FakeResponse(503) else answer(request.path) })
        val (app, platform) = appOn(server, "b" to listOf(server.connection()), active = "b")

        app.links.open("plezy://play?server=machine-1&id=movie-1")
        advanceTimeBy(2.seconds)
        app.links.open("plezy://nothing")
        assertEquals(T.deepLinks.invalid, app.links.message.value)
        app.links.dismissMessage(T.deepLinks.invalid)
        down = false
        advanceTimeBy(15.seconds)
        runCurrent()

        assertNull(app.links.message.value)
        assertEquals(1, platform.playbacks.size, "the waiting link's video plays")
        app.close()
    }

    /** The app in the foreground with [profiles] (id to its servers, each on [server]), [active] active, its bind settled. */
    private suspend fun TestScope.appOn(
        server: JellyfinTestServer,
        vararg profiles: Pair<String, List<com.edde746.plezy.jellyfin.JellyfinConnection>>,
        active: String,
    ): Pair<AppSession, FakeAppPlatform> {
        val data = testData()
        val secrets = MemorySecretStore()
        for ((id, connections) in profiles) {
            data.profiles.upsert(LocalProfile(id = id, displayName = id, createdAt = 0))
            for ((i, connection) in connections.withIndex()) {
                ConnectionStore(data, secrets).upsert(connection.stored())
                ProfileConnectionRegistry(data, secrets).upsert(ProfileConnection(id, connection.id, connection.accessToken, connection.userId), makeDefault = i == 0)
            }
        }
        ProfileIdentity(data).setActiveProfileId(active)
        val platform = FakeAppPlatform()
        val app = AppSession(testGraph(data, http = server.http, secrets = secrets), platform)
        app.graph.setForeground(true)
        app.profiles.bindState.first { !it.unsettled }
        return app to platform
    }

    private fun answer(path: String, machine: String = "machine-1"): FakeResponse = when (path) {
        "/System/Info/Public" -> FakeResponse(200, """{"Id":"$machine","ServerName":"$machine","Version":"10.11.0"}""")
        "/Users/user-1", "/Users/Me" -> FakeResponse(200, """{"Id":"user-1","Name":"edde","Policy":{"IsAdministrator":false}}""")
        "/Items/movie-1" -> FakeResponse(200, """{"Id":"movie-1","Type":"Movie","Name":"Heat","MediaSources":$SOURCES}""")
        "/Items/movie-1/PlaybackInfo" -> FakeResponse(200, """{"PlaySessionId":"play-1","MediaSources":$SOURCES}""")
        else -> FakeResponse(204, "")
    }

    private companion object {
        const val SOURCES = """[{"Id":"src-1","Container":"mkv","SupportsDirectPlay":true,"MediaStreams":[{"Index":0,"Type":"Video"}]}]"""
    }
}
