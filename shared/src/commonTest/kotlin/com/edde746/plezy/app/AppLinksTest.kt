package com.edde746.plezy.app

import com.edde746.plezy.data.connections.ConnectionStore
import com.edde746.plezy.jellyfin.FakeResponse
import com.edde746.plezy.jellyfin.JellyfinTestServer
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.music.MusicPlayContext
import com.edde746.plezy.music.MusicPlayContextKind
import com.edde746.plezy.music.track
import com.edde746.plezy.playback.session.PlayRequest
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.presentation.search.SearchPhase
import com.edde746.plezy.profiles.BootRoute
import com.edde746.plezy.profiles.LocalProfile
import com.edde746.plezy.profiles.ProfileConnection
import com.edde746.plezy.profiles.ProfileConnectionRegistry
import com.edde746.plezy.profiles.ProfileIdentity
import com.edde746.plezy.profiles.computePinHash
import com.edde746.plezy.profiles.jellyfin
import com.edde746.plezy.profiles.stored
import com.edde746.plezy.secrets.MemorySecretStore
import com.edde746.plezy.settings.AppSettings
import com.edde746.plezy.strings.T
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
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

    /** Search's text, once a link has it searched and answered: the server finds nothing. */
    private suspend fun AppSession.searched(): String {
        navigator.backStack.first { it == listOf<Route>(Route.Search) }
        return checkNotNull(search(Route.Search)).state.first { it.phase == SearchPhase.EMPTY }.query
    }

    /** An app whose one server answers a search with nothing found, once not [down]. */
    private suspend fun TestScope.searchable(requests: MutableList<String> = mutableListOf(), down: () -> Boolean = { false }): Pair<AppSession, FakeAppPlatform> {
        val server = JellyfinTestServer(handler = { request ->
            requests += request.url.toString()
            when {
                down() -> FakeResponse(503)
                request.url.toString().contains("searchTerm=", ignoreCase = true) -> FakeResponse(200, """{"Items":[],"TotalRecordCount":0}""")
                else -> answer(request.path)
            }
        })
        return appOn(server, "b" to listOf(server.connection()), active = "b")
    }

    @Test
    fun `a search link searches its text on Search and plays nothing`() = runTest {
        val requests = mutableListOf<String>()
        val (app, platform) = searchable(requests)
        app.links.open("plezy://search?query=the+matrix")

        assertEquals("the matrix", app.searched())
        assertTrue(requests.any { it.contains("searchTerm=the", ignoreCase = true) }, "the server is asked")
        assertEquals(0, platform.playbacks.size)
        assertNull(app.links.message.value)
        app.close()
    }

    @Test
    fun `a search link replaces an earlier search and pops what was opened from it`() = runTest {
        val (app, _) = searchable()
        app.links.open("plezy://search?query=alien")
        assertEquals("alien", app.searched())
        app.navigator.navigate(Route.Person(ServerId("machine-1"), "1", "Ann"))

        app.links.open("plezy://search?query=dune")
        assertEquals("dune", app.searched())
        app.close()
    }

    @Test
    fun `a search link ends the video playing`() = runTest {
        val (app, platform) = searchable()
        app.play(PlayRequest.Url("http://h/video.mkv"))
        runCurrent()
        assertEquals(Route.Player, app.navigator.current)

        app.links.open("plezy://search?query=dune")
        assertEquals("dune", app.searched())
        assertNull(app.playbacks.active.value)
        assertEquals(1, platform.playbacks.size)
        assertFalse(Route.Player in app.navigator.stacks.value)
        app.close()
    }

    @Test
    fun `a search link without text opens an empty Search and ends the video playing`() = runTest {
        val requests = mutableListOf<String>()
        val (app, _) = searchable(requests)
        app.links.open("plezy://search?query=alien")
        assertEquals("alien", app.searched())
        app.play(PlayRequest.Url("http://h/video.mkv"))
        runCurrent()
        requests.clear()

        app.links.open("plezy://search")
        val store = checkNotNull(app.search(Route.Search))
        store.state.first { it.phase == SearchPhase.IDLE }
        store.fieldFocusRequests.first()
        assertEquals("", store.state.value.query)
        assertEquals(listOf<Route>(Route.Search), app.navigator.backStack.value)
        assertNull(app.playbacks.active.value)
        assertNull(app.links.message.value)
        assertFalse(requests.any { it.contains("searchTerm=", ignoreCase = true) }, "nothing is searched")
        app.close()
    }

    @Test
    fun `a search link that is not valid leaves the video playing`() = runTest {
        val (app, _) = searchable()
        app.play(PlayRequest.Url("http://h/video.mkv"))
        runCurrent()

        app.links.open("plezy://search?query=" + "a".repeat(201))
        runCurrent()
        assertEquals(T.deepLinks.invalid, app.links.message.value)
        assertNotNull(app.playbacks.active.value)
        app.close()
    }

    @Test
    fun `a search link waits for a required profile choice`() = runTest {
        val (app, _) = searchable()
        app.onboarding.enter(BootRoute.PICK_PROFILE, recoveryRequired = false)
        app.links.open("plezy://search?query=dune")
        advanceTimeBy(1.minutes)
        assertEquals(listOf<Route>(Route.ProfilePicker(required = true)), app.navigator.backStack.value)

        app.onboarding.profileChosen(Route.ProfilePicker(required = true))
        assertEquals("dune", app.searched())
        app.close()
    }

    @Test
    fun `a search link waits for the only server to come back`() = runTest {
        var down = true
        val (app, _) = searchable { down }
        app.links.open("plezy://search?query=dune")
        advanceTimeBy(3.seconds)
        down = false
        advanceTimeBy(15.seconds)
        runCurrent()
        assertNull(app.links.message.value)
        assertEquals("dune", app.searched())
        app.close()
    }

    /**
     * A search link that waited for the only server, now back but not saying yet whether it has Live TV, as the app was
     * left and opened again: the profile picker shows over it, and the server has answered since.
     */
    private suspend fun TestScope.searchUnderPicker(
        down: MutableStateFlow<Boolean>,
        requests: MutableList<String> = mutableListOf(),
    ): Pair<AppSession, Route.ProfilePicker> {
        val liveTv = CompletableDeferred<Unit>()
        val server = JellyfinTestServer(handler = { request ->
            requests += request.url.toString()
            if (request.path == "/LiveTv/Channels") liveTv.await()
            if (down.value) FakeResponse(503) else answer(request.path)
        })
        val (app, _) = appOn(server, "a" to listOf(server.connection()), "b" to listOf(server.connection()), active = "b", formFactor = FormFactor.HANDHELD)
        app.graph.data.deviceSettings.set(AppSettings.requireProfileSelectionOnOpen, true)
        app.links.open("plezy://search?query=dune")
        advanceTimeBy(3.seconds)
        down.value = false
        advanceTimeBy(11.seconds)
        app.graph.setForeground(false)
        runCurrent()
        app.graph.setForeground(true)
        runCurrent()
        liveTv.complete(Unit)
        advanceTimeBy(2.seconds)
        runCurrent()
        return app to app.navigator.backStack.value.last() as Route.ProfilePicker
    }

    @Test
    fun `a search link still waiting as the app returns waits for the profile pick`() = runTest {
        val requests = mutableListOf<String>()
        val (app, picker) = searchUnderPicker(MutableStateFlow(true), requests)
        assertFalse(Route.Search in app.navigator.backStack.value)
        assertFalse(requests.any { it.contains("searchTerm=", ignoreCase = true) }, "nothing is searched before the pick")

        app.onboarding.profileChosen(picker)
        assertEquals("dune", app.searched())
        app.close()
    }

    @Test
    fun `a search link whose server is gone by the profile pick says so`() = runTest {
        val down = MutableStateFlow(true)
        val (app, picker) = searchUnderPicker(down)
        down.value = true
        app.servers.manager.checkServerHealth()
        runCurrent()

        app.onboarding.profileChosen(picker)
        runCurrent()
        assertEquals(T.deepLinks.serverUnavailable, app.links.message.value)
        assertFalse(Route.Search in app.navigator.backStack.value)
        app.close()
    }

    @Test
    fun `a search link with no server to ask says so and leaves the video playing`() = runTest {
        val (app, _) = searchable { true }
        app.play(PlayRequest.Url("http://h/video.mkv"))
        app.links.open("plezy://search?query=dune")
        assertEquals(T.deepLinks.serverUnavailable, app.links.message.filterNotNull().first())
        assertNotNull(app.playbacks.active.value)
        assertEquals(Route.Player, app.navigator.current)

        // Offline by now: said at once.
        app.links.dismissMessage(T.deepLinks.serverUnavailable)
        assertTrue(app.offline)
        app.links.open("plezy://search?query=alien")
        runCurrent()
        assertEquals(T.deepLinks.serverUnavailable, app.links.message.value)
        app.close()
    }

    @Test
    fun `an open link shows the title over what showed and ends the video playing`() = runTest {
        val server = JellyfinTestServer(handler = { request -> answer(request.path) })
        val (app, platform) = appOn(server, "b" to listOf(server.connection()), active = "b")
        app.navigator.navigate(Route.Search)
        app.play(PlayRequest.Url("http://h/video.mkv"))
        runCurrent()
        assertNotNull(app.playbacks.active.value)

        app.links.open("plezy://open?server=machine-1&id=movie-1")
        val movie = Route.MediaDetail(ServerId("machine-1"), "movie-1")
        app.navigator.backStack.first { it.last() == movie }
        runCurrent()

        assertEquals(listOf(Route.Search, movie), app.navigator.backStack.value)
        assertNull(app.playbacks.active.value)
        assertEquals(1, platform.playbacks.size, "the title doesn't play")
        assertNull(app.links.message.value)
        app.close()
    }

    @Test
    fun `an open link whose title is found while the app is away waits for its return and the pick`() = runTest {
        val answers = CompletableDeferred<Unit>()
        val server = JellyfinTestServer(
            dispatcher = StandardTestDispatcher(testScheduler),
            handler = { request ->
                if (request.path.endsWith("/movie-1")) answers.await()
                answer(request.path)
            },
        )
        val (app, _) = appOn(server, "a" to emptyList(), "b" to listOf(server.connection()), active = "b", formFactor = FormFactor.HANDHELD)
        app.play(PlayRequest.Url("http://h/video.mkv"))
        runCurrent()
        app.graph.data.deviceSettings.set(AppSettings.requireProfileSelectionOnOpen, true)
        app.links.open("plezy://open?server=machine-1&id=movie-1")
        advanceTimeBy(1.seconds)
        app.graph.setForeground(false)
        runCurrent()
        answers.complete(Unit)
        advanceTimeBy(1.seconds)
        assertNotNull(app.playbacks.active.value, "the video stays while the app is away")
        assertEquals(listOf(Route.Home, Route.Player), app.navigator.backStack.value)

        app.graph.setForeground(true)
        advanceTimeBy(1.seconds)
        assertNotNull(app.playbacks.active.value, "the video stays under the picker")
        val picker = Route.ProfilePicker(required = true, covers = true)
        assertEquals(listOf(Route.Home, Route.Player, picker), app.navigator.backStack.value)

        app.onboarding.profileChosen(picker)
        advanceTimeBy(1.seconds)
        assertNull(app.playbacks.active.value)
        assertEquals(listOf(Route.Home, Route.MediaDetail(ServerId("machine-1"), "movie-1")), app.navigator.backStack.value)
        app.close()
    }

    @Test
    fun `an open link to an episode shows its show at that episode`() = runTest {
        val server = JellyfinTestServer(handler = { request -> answer(request.path) })
        val (app, _) = appOn(server, "b" to listOf(server.connection()), active = "b")
        app.links.open("plezy://open?server=machine-1&id=episode-1")
        val episode = Route.MediaDetail(ServerId("machine-1"), "show-1", initialSeasonId = "season-1", initialEpisodeId = "episode-1")
        assertEquals(listOf(Route.Home, episode), app.navigator.backStack.first { it.size > 1 })
        app.close()
    }

    @Test
    fun `an open link to nothing or to what has no page says so and leaves the video playing`() = runTest {
        val server = JellyfinTestServer(handler = { request -> answer(request.path) })
        val (app, _) = appOn(server, "b" to listOf(server.connection()), active = "b")
        app.play(PlayRequest.Url("http://h/video.mkv"))
        runCurrent()

        for ((id, message) in listOf("gone" to T.deepLinks.notFound, "album-1" to T.deepLinks.invalid)) {
            app.links.open("plezy://open?server=machine-1&id=$id")
            assertEquals(message, app.links.message.filterNotNull().first())
            app.links.dismissMessage(message)
            assertNotNull(app.playbacks.active.value)
            assertEquals(listOf(Route.Home, Route.Player), app.navigator.backStack.value)
        }
        app.close()
    }

    /** A server with the video playlist `films` (two movies), the music one `mix` (a track) and the empty one `none`. */
    private fun TestScope.playlistServer(entries: suspend (limit: String?) -> Unit = {}) = JellyfinTestServer(
        dispatcher = StandardTestDispatcher(testScheduler),
        handler = { request ->
            val rows = when (request.path) {
                "/Playlists/films/Items" -> listOf("movie-1" to "Movie", "movie-2" to "Movie")
                "/Playlists/mix/Items" -> listOf("track-1" to "Audio")
                "/Playlists/none/Items" -> emptyList()
                "/Items" -> listOf("films" to "Playlist", "mix" to "Playlist", "none" to "Playlist").takeIf { request.query["IncludeItemTypes"] == "Playlist" }
                else -> null
            }
            val name = request.path.substringAfterLast('/')
            when {
                rows != null -> {
                    if (request.path.startsWith("/Playlists/")) entries(request.query["Limit"])
                    FakeResponse(200, """{"Items":[${rows.joinToString { (id, type) -> """{"Id":"$id","Type":"$type","Name":"$id"}""" }}],"TotalRecordCount":${rows.size}}""")
                }
                name in listOf("films", "mix", "none") -> FakeResponse(200, """{"Id":"$name","Type":"Playlist","Name":"$name"}""")
                else -> answer(request.path)
            }
        },
    )

    private fun AppSession.queued() = servers.playbackState.loadedItems.map { it.id }

    @Test
    fun `a playlist link plays the playlist as a queue by its id or its title`() = runTest {
        val server = playlistServer()
        for (link in listOf("server=machine-1&id=films", "type=playlist&title=FILMS", "type=playlist&title=films&server=machine-1&mode=shuffle")) {
            val (app, platform) = appOn(server, "b" to listOf(server.connection()), active = "b")
            app.links.open("plezy://play?$link")
            advanceTimeBy(5.seconds)
            assertEquals(setOf("movie-1", "movie-2"), app.queued().toSet(), link)
            if ("shuffle" !in link) assertEquals("movie-1", app.queued().first(), link)
            assertEquals("shuffle" in link, app.servers.playbackState.state.value.isShuffled, link)
            assertEquals(1, platform.playbacks.size, link)
            assertNull(app.links.message.value)
            app.close()
        }
    }

    @Test
    fun `a playlist link to music plays it in the music player and ends the video`() = runTest {
        val server = playlistServer()
        val (app, _) = appOn(server, "b" to listOf(server.connection()), active = "b")
        app.play(PlayRequest.Url("http://h/video.mkv"))
        runCurrent()
        app.links.open("plezy://play?type=playlist&title=mix")
        advanceTimeBy(5.seconds)
        assertNull(app.playbacks.active.value)
        assertFalse(Route.Player in app.navigator.stacks.value)
        assertEquals("track-1", app.music.state.value.currentTrack?.id)
        assertNull(app.links.message.value)
        app.close()
    }

    @Test
    fun `music played while a playlist link reads the playlist or its tracks stays`() = runTest {
        // Its type is read from its one first entry.
        for (readsType in listOf(true, false)) {
            val entries = CompletableDeferred<Unit>()
            val server = playlistServer { limit -> if ((limit == "1") == readsType) entries.await() }
            val (app, _) = appOn(server, "b" to listOf(server.connection()), active = "b")
            app.links.open("plezy://play?type=playlist&title=mix")
            advanceTimeBy(5.seconds)
            app.music.playFromList(listOf(track("newer")), null, MusicPlayContext("Album", MusicPlayContextKind.ALBUM))
            entries.complete(Unit)
            advanceTimeBy(5.seconds)
            assertEquals("newer", app.music.state.value.currentTrack?.id, "reads the type: $readsType")
            assertNull(app.links.message.value)
            app.close()
        }
    }

    @Test
    fun `a playlist link to an empty playlist or to none says so and leaves the video playing`() = runTest {
        val server = playlistServer()
        val (app, _) = appOn(server, "b" to listOf(server.connection()), active = "b")
        app.play(PlayRequest.Url("http://h/video.mkv"))
        runCurrent()
        for ((title, message) in listOf("none" to T.messages.failedToCreatePlayQueueNoItems, "nothing" to T.deepLinks.notFound)) {
            app.links.open("plezy://play?type=playlist&title=$title")
            assertEquals(message, app.links.message.filterNotNull().first())
            app.links.dismissMessage(message)
            assertNotNull(app.playbacks.active.value)
        }
        app.close()
    }

    @Test
    fun `a playlist read while the app is away replaces nothing before the pick`() = runTest {
        val entries = CompletableDeferred<Unit>()
        val server = playlistServer { entries.await() }
        val (app, platform) = appOn(server, "a" to emptyList(), "b" to listOf(server.connection()), active = "b", formFactor = FormFactor.HANDHELD)
        app.play(PlayRequest.Url("http://h/video.mkv"))
        runCurrent()
        app.graph.data.deviceSettings.set(AppSettings.requireProfileSelectionOnOpen, true)
        app.links.open("plezy://play?server=machine-1&id=films")
        advanceTimeBy(2.seconds)
        app.graph.setForeground(false)
        runCurrent()
        entries.complete(Unit)
        advanceTimeBy(1.seconds)
        app.graph.setForeground(true)
        advanceTimeBy(1.seconds)
        assertEquals(emptyList(), app.queued(), "the held video keeps its own queue")
        assertEquals(1, platform.playbacks.size)

        app.onboarding.profileChosen(app.navigator.backStack.value.last() as Route.ProfilePicker)
        advanceTimeBy(5.seconds)
        assertEquals(listOf("movie-1", "movie-2"), app.queued())
        assertEquals(2, platform.playbacks.size)
        app.close()
    }

    /** The app in the foreground with [profiles] (id to its servers, each on [server]), [active] active, its bind settled. */
    private suspend fun TestScope.appOn(
        server: JellyfinTestServer,
        vararg profiles: Pair<String, List<com.edde746.plezy.jellyfin.JellyfinConnection>>,
        active: String,
        formFactor: FormFactor = FormFactor.DESKTOP,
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
        val platform = FakeAppPlatform(formFactor = formFactor)
        val app = AppSession(testGraph(data, http = server.http, secrets = secrets), platform)
        app.graph.setForeground(true)
        app.profiles.bindState.first { !it.unsettled }
        return app to platform
    }

    private fun answer(path: String, machine: String = "machine-1"): FakeResponse = when (path) {
        "/System/Info/Public" -> FakeResponse(200, """{"Id":"$machine","ServerName":"$machine","Version":"10.11.0"}""")
        "/Users/user-1", "/Users/Me" -> FakeResponse(200, """{"Id":"user-1","Name":"edde","Policy":{"IsAdministrator":false}}""")
        "/Items/movie-1" -> FakeResponse(200, """{"Id":"movie-1","Type":"Movie","Name":"Heat","MediaSources":$SOURCES}""")
        "/Items/episode-1" ->
            FakeResponse(200, """{"Id":"episode-1","Type":"Episode","Name":"Pilot","SeriesId":"show-1","SeasonId":"season-1","ParentIndexNumber":1,"IndexNumber":1}""")
        "/Items/album-1" -> FakeResponse(200, """{"Id":"album-1","Type":"MusicAlbum","Name":"Blue"}""")
        "/Items/gone" -> FakeResponse(404)
        "/Items/movie-1/PlaybackInfo" -> FakeResponse(200, """{"PlaySessionId":"play-1","MediaSources":$SOURCES}""")
        else -> FakeResponse(204, "")
    }

    private companion object {
        const val SOURCES = """[{"Id":"src-1","Container":"mkv","SupportsDirectPlay":true,"MediaStreams":[{"Index":0,"Type":"Video"}]}]"""
    }
}
