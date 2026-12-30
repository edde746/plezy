package com.edde746.plezy.app

import com.edde746.plezy.playback.players.ExternalLaunchStatus
import com.edde746.plezy.playback.players.ExternalPlaybackResult
import com.edde746.plezy.playback.players.ExternalPlayerLaunch
import com.edde746.plezy.playback.players.ExternalPlayerLauncher
import com.edde746.plezy.playback.players.ExternalPlayerPlatform
import com.edde746.plezy.playback.players.FakeProbe
import com.edde746.plezy.presentation.browse.LoadState
import com.edde746.plezy.presentation.libraries.LibrariesLoad
import com.edde746.plezy.presentation.libraries.LibraryListEntry
import com.edde746.plezy.presentation.browse.PLAY_EXTERNAL
import com.edde746.plezy.catalog.CatalogItemIds
import com.edde746.plezy.catalog.CatalogSourceId
import com.edde746.plezy.data.connections.ConnectionStore
import com.edde746.plezy.data.LocalData
import com.edde746.plezy.data.connections.StoredConnection
import com.edde746.plezy.data.inMemoryDatabase
import com.edde746.plezy.downloads.ObservedDriver
import com.edde746.plezy.jellyfin.FakeResponse
import com.edde746.plezy.jellyfin.JellyfinConnection
import com.edde746.plezy.jellyfin.JellyfinTestServer
import com.edde746.plezy.links.AppLinks
import com.edde746.plezy.links.DeepLink
import com.edde746.plezy.links.PlayLinkResolution
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.ExternalIds
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.music.MusicPlayContext
import com.edde746.plezy.music.MusicPlayContextKind
import com.edde746.plezy.music.MusicPlaybackStatus
import com.edde746.plezy.music.track
import com.edde746.plezy.playback.session.PlayRequest
import com.edde746.plezy.presentation.browse.MenuMessage
import com.edde746.plezy.presentation.browse.UNWATCH
import com.edde746.plezy.presentation.browse.WATCH
import com.edde746.plezy.presentation.explore.FakeCatalogSource
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.presentation.navigation.TopLevelDestination
import com.edde746.plezy.profiles.LocalProfile
import com.edde746.plezy.profiles.ProfileConnection
import com.edde746.plezy.profiles.ProfileConnectionRegistry
import com.edde746.plezy.profiles.ProfileIdentity
import com.edde746.plezy.profiles.profileUserScope
import com.edde746.plezy.presentation.settings.SettingsPageId
import com.edde746.plezy.secrets.MemorySecretStore
import com.edde746.plezy.seerr.session
import com.edde746.plezy.servers.MultiServerManager
import com.edde746.plezy.servers.LibrariesLoadState
import com.edde746.plezy.settings.AppSettings
import com.edde746.plezy.settings.ProfileSettings
import com.edde746.plezy.settings.RememberedLibrary
import com.edde746.plezy.settings.ProfileSetting
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import com.edde746.plezy.presentation.home.LibraryRow
import com.edde746.plezy.strings.InterfaceLocale
import com.edde746.plezy.strings.T
import dev.edde746.trackers.TrackerService
import dev.edde746.trackers.TrackerSession
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.websocket.WebSockets
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class AppServersTest {
    private val server = JellyfinTestServer(
        handler = { request ->
            when (request.path) {
                "/Users/user-1", "/Users/Me" -> FakeResponse(200, """{"Id":"user-1","Name":"edde","Policy":{"IsAdministrator":false}}""")
                "/UserViews" -> FakeResponse(
                    200,
                    """{"Items":[{"Id":"lib-movies","Name":"Movies","CollectionType":"movies","Type":"CollectionFolder"}]}""",
                )
                "/Items/Latest" -> FakeResponse(200, """{"Items":[{"Id":"movie-1","Name":"Movie One","Type":"Movie"}]}""")
                // Continue Watching's rows: a failed resume read fails the shelf before its Next Up request goes out.
                "/UserItems/Resume", "/Shows/NextUp" -> FakeResponse(200, """{"Items":[]}""")
                "/UserPlayedItems/movie-1" -> FakeResponse(200, """{"Played":${request.method == "POST"}}""")
                "/Items/movie-1/PlaybackInfo" -> FakeResponse(200, """{"MediaSources":[{"Id":"source-1","Container":"mkv","MediaStreams":[]}]}""")
                else -> FakeResponse(404)
            }
        },
    )

    @Test
    fun aStoredJellyfinConnectionOfTheActiveProfileComesOnlineAndItsLibrariesLoad() = runTest {
        val app = appWithJellyfin()
        val libraries = app.servers.libraries.state.first { it.hasLoaded }

        assertTrue(app.servers.manager.isServerOnline(ServerId("machine-1")))
        assertEquals(listOf("lib-movies"), libraries.libraries.map { it.id })
        // The connection's own device id, and this device's name for itself.
        // Home and the library list both read the views.
        val authorization = server.requests.first { it.path == "/UserViews" }.headers.getValue("Authorization")
        assertTrue("DeviceId=\"dev-1\"" in authorization, authorization)
        assertTrue("Client=\"Plezy%20Linux\"" in authorization, authorization)
        assertTrue("Device=\"test-box\"" in authorization, authorization)
        app.close()
    }

    @Test
    fun aLibraryHiddenRightAfterAColdStartIsHiddenAtOnce() = runTest {
        val app = appWithJellyfin()
        app.servers.libraries.state.first { it.hasLoaded }
        val profileId = checkNotNull(app.servers.profiles.active.value).id

        app.servers.hiddenLibraries.hideLibrary("machine-1:lib-movies", profileId)

        assertEquals(setOf("machine-1:lib-movies"), app.servers.hiddenLibraries.hiddenLibraryKeys)
        app.close()
    }

    @Test
    fun aConnectionWithoutItsOwnDeviceIdSpeaksAsThisDevicesClientIdentifier() = runTest {
        val app = appWithJellyfin(connection = server.connection().copy(deviceId = ""))
        val clientIdentifier = app.servers.identity.getOrCreateClientIdentifier()
        assertTrue(Regex("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}").matches(clientIdentifier), clientIdentifier)
        val authorization = server.requests.first { it.path == "/UserViews" }.headers.getValue("Authorization")
        assertTrue("DeviceId=\"$clientIdentifier\"" in authorization, authorization)
        app.close()
    }

    @Test
    fun aMacWindowLeftInSightBehindAnotherAppIsNotStaleButAHiddenOneIs() = runTest {
        val app = appWithJellyfin(frontAfterStart = true)
        app.graph.setWindowVisible(true)
        runCurrent()
        fun viewFetches() = server.requests.count { it.path == "/UserViews" }
        val before = viewFetches()

        app.graph.setForeground(false)
        advanceTimeBy(10.minutes)
        app.graph.setForeground(true)
        runCurrent()
        assertEquals(before, viewFetches(), "another app in front for 10 minutes reloads nothing")

        app.graph.setWindowVisible(false)
        advanceTimeBy(10.minutes)
        app.graph.setWindowVisible(true)
        runCurrent()
        assertTrue(viewFetches() > before, "a window hidden for 10 minutes reloads")
        app.close()
    }

    @Test
    fun anOfflineServerIsLeftAloneInTheBackgroundAndAskedAtOnceOnTheReturn() = runTest {
        val app = appWithJellyfin(frontAfterStart = true)
        server.handler = { FakeResponse(500) }
        app.servers.manager.checkServerHealth()
        assertFalse(app.servers.manager.isServerOnline(ServerId("machine-1")))
        fun probes() = server.requests.count { it.path == "/Users/user-1" || it.path == "/Users/Me" }

        app.graph.setForeground(false)
        advanceTimeBy(1.minutes)
        val before = probes()
        advanceTimeBy(30.minutes)
        assertEquals(before, probes())

        app.graph.setForeground(true)
        runCurrent()
        assertTrue(probes() > before)
        app.close()
    }

    @Test
    fun aTrackParkedOnAFailureDoesNotKeepItsServerCheckedInTheBackgroundButAPlaybackDoes() = runTest {
        val app = appWithJellyfin(frontAfterStart = true)
        server.handler = { FakeResponse(500) }
        app.servers.manager.checkServerHealth()
        app.music.playFromList(listOf(track("t1", serverId = "machine-1")), null, MusicPlayContext("Album", MusicPlayContextKind.ALBUM), false)
        app.music.state.first { it.status == MusicPlaybackStatus.ERROR }
        fun probes() = server.requests.count { it.path == "/Users/user-1" || it.path == "/Users/Me" }

        app.graph.setForeground(false)
        advanceTimeBy(1.minutes)
        val parked = probes()
        advanceTimeBy(30.minutes)
        assertEquals(parked, probes())

        app.play(PlayRequest.Item(ServerId("machine-1"), "movie-1"))
        advanceTimeBy(1.minutes)
        assertTrue(probes() > parked)
        app.close()
    }

    @Test
    fun aMenuOpenedAfterAWatchMarkOffersTheOppositeMark() = runTest {
        val app = appWithJellyfin()
        val menu = app.mediaActions.menu
        // The card's item, as Home fetched it before the mark: the menu must not trust its stale watch state.
        val movie = MediaItem("movie-1", BackendKind.JELLYFIN, MediaKind.MOVIE, title = "Heat", serverId = "machine-1")

        menu.open(movie)
        assertEquals(WATCH, menu.menu.filterNotNull().first().entries.first().id)
        menu.select(WATCH)
        assertEquals(T.messages.markedAsWatched, menu.message.filterNotNull().first().text)
        menu.messageShown()
        runCurrent()

        menu.open(movie)
        val watched = menu.menu.filterNotNull().first().entries.map { it.id }
        assertTrue(UNWATCH in watched && WATCH !in watched, "$watched")
        menu.select(UNWATCH)
        assertEquals(T.messages.markedAsUnwatched, menu.message.filterNotNull().first().text)
        runCurrent()

        menu.open(movie)
        val unwatched = menu.menu.filterNotNull().first().entries.map { it.id }
        assertTrue(WATCH in unwatched && UNWATCH !in unwatched, "$unwatched")
        assertEquals(listOf("POST", "DELETE"), server.requests.filter { it.path == "/UserPlayedItems/movie-1" }.map { it.method })
        app.close()
    }

    /**
     * No profile once the start settles (a sign-in on its way to its profile): Home stays loading, with no error, for the
     * profile's store to take over.
     */
    @Test
    fun homeWithoutAProfileStaysLoadingOnceTheStartSettles() = runTest {
        val app = AppSession(testGraph(), FakeAppPlatform())
        val home = assertNotNull(app.home(Route.Home))
        app.profiles.bindState.first { !it.unsettled }
        runCurrent()
        assertNull(app.profiles.active.value)
        assertEquals(LoadState.LOADING, home.state.value.load)
        assertNull(home.state.value.error)
        app.close()
    }

    /** A launch whose profile binds: Home loads once the bind settles, once, and never shows the error on the way. */
    @Test
    fun aLaunchThatBindsAProfileLoadsHomeOnceWithNoErrorFirst() = runTest {
        val loads = mutableListOf<LoadState>()
        val app = appWithJellyfin(started = { app ->
            val home = assertNotNull(app.home(Route.Home))
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { home.state.collect { loads += it.load } }
        })
        assertNotNull(app.home(Route.Home)).state.first { it.load == LoadState.CONTENT }
        runCurrent()

        assertTrue(LoadState.ERROR !in loads, "$loads")
        assertEquals(1, server.requests.count { it.path == "/Items/Latest" })
        app.close()
    }

    @Test
    fun aRebindOfTheActiveProfileLoadsHomeOnce() = runTest {
        val app = appWithJellyfin()
        assertNotNull(app.home(Route.Home))
        app.discover.value.state.first { !it.isLoading && !it.areHubsLoading }
        runCurrent()
        val before = server.requests.count { it.path == "/Shows/NextUp" }

        app.profiles.rebindActive()
        advanceTimeBy(1.minutes)
        runCurrent()
        assertEquals(before + 1, server.requests.count { it.path == "/Shows/NextUp" })
        app.close()
    }

    @Test
    fun pickingHomeWhileItShowsRefreshesContinueWatching() = runTest {
        val app = appWithJellyfin()
        assertNotNull(app.home(Route.Home))
        app.discover.value.state.first { !it.isLoading && !it.areHubsLoading }
        runCurrent()
        val before = server.requests.count { it.path == "/Shows/NextUp" }

        app.shell.select(TopLevelDestination.HOME)
        runCurrent()
        assertEquals(before + 1, server.requests.count { it.path == "/Shows/NextUp" })
        app.close()
    }

    @Test
    fun exploreShowsWhileACatalogSourceIsConnectedAndTheTabIsOn() = runTest {
        val app = appWithJellyfin()
        fun explore() = TopLevelDestination.EXPLORE in app.shell.state.value.destinations
        assertFalse(explore())

        app.awaitAccounts("profile-1")
        app.seerr.adoptSession("profile-1", session())
        app.catalogSources.first { it.hasAnySource }
        runCurrent()
        assertTrue(explore())

        app.graph.data.deviceSettings.set(AppSettings.showExploreTab, false)
        runCurrent()
        assertFalse(explore())
        app.graph.data.deviceSettings.set(AppSettings.showExploreTab, true)
        runCurrent()
        assertTrue(explore())

        app.seerr.disconnect("profile-1")
        app.catalogSources.first { !it.hasAnySource }
        runCurrent()
        assertFalse(explore())
        app.close()
    }

    /**
     * Back at the front after five minutes or more in the background, the content tabs and the libraries load again
     * (Home's full pass and the library list both read the views); a shorter background, an offline app or one whose
     * start isn't over reloads nothing.
     */
    @Test
    fun aLongBackgroundReloadsTheContentTabsUnlessOfflineOrBeforeTheStartIsOver() = runTest {
        val app = appWithJellyfin()
        assertNotNull(app.home(Route.Home))
        app.discover.value.state.first { !it.isLoading && !it.areHubsLoading }
        app.graph.setForeground(true)
        runCurrent()
        fun viewsReads() = server.requests.count { it.path == "/UserViews" }
        fun resumeAfter(background: Duration): Int {
            app.graph.setForeground(false)
            runCurrent()
            testScheduler.advanceTimeBy(background)
            runCurrent()
            val before = viewsReads()
            app.graph.setForeground(true)
            runCurrent()
            return viewsReads() - before
        }

        assertEquals(0, resumeAfter(4.minutes))
        assertTrue(resumeAfter(5.minutes) > 0)

        app.graph.holdOffline(true)
        runCurrent()
        assertEquals(0, resumeAfter(5.minutes))
        app.graph.holdOffline(false)
        runCurrent()

        app.primed = false
        assertEquals(0, resumeAfter(5.minutes))
        app.close()
    }

    @Test
    fun aRefreshThatReachesNoServerSaysHomeCouldNotLoad() = runTest {
        val app = appWithJellyfin()
        val home = assertNotNull(app.home(Route.Home))
        app.discover.value.state.first { !it.isLoading && !it.areHubsLoading }
        runCurrent()
        assertNull(home.state.value.message)

        server.handler = { FakeResponse(500) }
        home.refresh()

        assertEquals(T.errors.unableToLoad(T.common.home), home.state.first { it.message != null }.message)
        app.close()
    }

    /**
     * Home refreshes Continue Watching when it first shows and each time a screen pushed over it closes (its hubs fresh:
     * Continue Watching alone), and fetches nothing while the screen covers it.
     */
    @Test
    fun homeRefreshesContinueWatchingWhenItShowsAndWhenAScreenOverItCloses() = runTest {
        val app = appWithJellyfin()
        val discover = app.discover.first { it.profileId != null }
        discover.state.first { !it.isLoading && !it.areHubsLoading }
        runCurrent()
        fun continueWatchingFetches() = server.requests.count { it.path == "/Shows/NextUp" }
        val loaded = continueWatchingFetches()

        assertNotNull(app.home(Route.Home))
        runCurrent()
        assertEquals(loaded + 1, continueWatchingFetches())

        app.navigator.navigate(Route.HubDetail("recent", "Recently Added"))
        runCurrent()
        assertEquals(loaded + 1, continueWatchingFetches())

        assertTrue(app.navigator.back())
        runCurrent()
        assertEquals(loaded + 2, continueWatchingFetches())
        app.close()
    }

    /**
     * Each profile's screens are Home's own: after two profile switches, each drawing Home anew, a screen over Home
     * closing refreshes Continue Watching once, not once for every Home the switches left behind.
     */
    @Test
    fun afterTwoProfileSwitchesHomeShowingAgainRefreshesContinueWatchingOnce() = runTest {
        val app = appWithJellyfin()
        app.graph.data.profiles.upsert(LocalProfile(id = "profile-2", displayName = "Other", createdAt = 0))
        assertNotNull(app.home(Route.Home))
        runCurrent()
        for (id in listOf("profile-2", "profile-1")) {
            app.profiles.switchProfile(app.profiles.profiles.value.single { it.id == id }) { _, _ -> null }
            app.awaitScreensFor(id)
            assertNotNull(app.home(Route.Home))
        }
        app.discover.value.state.first { !it.isLoading && !it.areHubsLoading }
        runCurrent()
        fun continueWatchingFetches() = server.requests.count { it.path == "/Shows/NextUp" }

        app.navigator.navigate(Route.HubDetail("recent", "Recently Added"))
        runCurrent()
        val covered = continueWatchingFetches()
        assertTrue(app.navigator.back())
        runCurrent()
        assertEquals(covered + 1, continueWatchingFetches())
        app.close()
    }

    /**
     * A profile without connections, switched to from one whose libraries are on Home, never shows them: not on Home's
     * chip row while the switch settles, not afterwards, and not on the next launch.
     */
    @Test
    fun aProfileWithoutConnectionsNeverShowsThePreviousProfilesLibraries() = runTest {
        val app = appWithJellyfin()
        app.graph.data.profiles.upsert(LocalProfile(id = "profile-2", displayName = "Other", createdAt = 0))
        val home = assertNotNull(app.home(Route.Home))
        home.state.first { it.libraries.isNotEmpty() }
        val shown = mutableListOf<List<String>>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            app.libraryRow.state.collect { row -> shown += row.libraries.map { it.title } }
        }

        app.profiles.switchProfile(app.profiles.profiles.value.single { it.id == "profile-2" }) { _, _ -> null }
        app.awaitScreensFor("profile-2")
        runCurrent()
        val after = assertNotNull(app.home(Route.Home)).state.value
        assertEquals(emptyList(), after.libraries)
        assertEquals(emptyList(), after.rows)
        assertTrue(after.shortcutsShown)
        assertEquals(listOf("Movies"), shown.first(), "the first profile's row")
        assertEquals(emptyList(), shown.drop(1).flatten(), "rows shown since the switch")
        val kept = app.graph.data.profileSettings.value(profileUserScope("profile-2"), ProfileSettings.homeLibraryRow)
        assertTrue(kept.isNullOrEmpty(), "$kept")
        app.close()
    }

    /**
     * A new profile's Continue opens its Add connection in the form's place: Back from there leaves the form behind, so
     * no second Continue stores the profile again.
     */
    @Test
    fun backFromANewProfilesAddConnectionLeavesTheFormBehind() = runTest {
        val app = appWithJellyfin()
        app.navigator.navigate(Route.Settings)
        app.navigator.navigate(Route.AddProfile)
        val form = assertNotNull(app.addProfile(Route.AddProfile))
        form.setName("Kids")
        form.save()
        runCurrent()
        val kids = app.profiles.profiles.value.single { it.displayName == "Kids" }
        assertEquals(listOf(Route.Settings, Route.AddConnection(kids.id)), app.navigator.backStack.value)

        assertTrue(app.navigator.back())
        assertEquals(listOf<Route>(Route.Settings), app.navigator.backStack.value)
        assertEquals(1, app.profiles.profiles.value.count { it.displayName == "Kids" })
        app.close()
    }

    /**
     * A chip row and Live TV answer an earlier release kept for a profile without connections (another profile's, kept
     * under its id) show at no point after an upgrade, from the first frame.
     */
    @Test
    fun aRowAndLiveTvKeptWronglyByAnEarlierReleaseNeverShow() = runTest {
        val data = testData()
        data.profiles.upsert(LocalProfile(id = "profile-2", displayName = "Other", createdAt = 0))
        ProfileIdentity(data).setActiveProfileId("profile-2")
        val wrong = listOf(RememberedLibrary("machine-1:lib-movies", "Movies", null, MediaKind.MOVIE.id, BackendKind.JELLYFIN.id))
        val scope = profileUserScope("profile-2")
        data.profileSettings.set(scope, ProfileSetting("home_library_row", null, ListSerializer(RememberedLibrary.serializer()).nullable), wrong)
        data.profileSettings.set(scope, ProfileSetting<Boolean?>("live_tv_offered", null, Boolean.serializer().nullable), true)
        val app = AppSession(testGraph(data), FakeAppPlatform())
        val rows = mutableListOf<LibraryRow>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { app.libraryRow.state.collect { rows += it } }
        app.profiles.hydrated.first { it }
        runCurrent()
        assertTrue(rows.all { it.libraries.isEmpty() }, "$rows")
        assertEquals(LibraryRow(emptyList(), settled = true), app.libraryRow.state.value)
        assertFalse(app.shell.state.value.destinations.contains(TopLevelDestination.LIVE_TV))
        app.close()
    }

    /** Libraries of a profile without connections say it has none, after a launch as after a switch to it. */
    @Test
    fun theLibrariesOfAProfileWithoutConnectionsSayItHasNone() = runTest {
        val data = testData()
        data.profiles.upsert(LocalProfile(id = "profile-1", displayName = "Me", createdAt = 0))
        data.profiles.upsert(LocalProfile(id = "profile-2", displayName = "Other", createdAt = 0))
        ProfileIdentity(data).setActiveProfileId("profile-1")
        val app = AppSession(testGraph(data), FakeAppPlatform())
        app.profiles.hydrated.first { it }
        assertNotNull(app.libraries())
        runCurrent()
        assertEquals(LibrariesLoadState.LOADED, app.servers.libraries.loadState)
        assertEquals(LibrariesLoad.NO_LIBRARIES, assertNotNull(app.libraries()).state.value.load)

        app.profiles.switchProfile(app.profiles.profiles.value.single { it.id == "profile-2" }) { _, _ -> null }
        app.awaitScreensFor("profile-2")
        assertNotNull(app.libraries())
        runCurrent()
        assertEquals(LibrariesLoad.NO_LIBRARIES, assertNotNull(app.libraries()).state.value.load)
        app.close()
    }

    /** Home drawn anew for each profile switched to reads Show Server Name on Hubs through one observer, not one each. */
    @Test
    fun homeDrawnForEachProfileObservesTheServerNameSettingOnce() = runTest {
        var reads = 0
        val factory = inMemoryDatabase()
        val data = LocalData(
            { schema ->
                ObservedDriver(factory.createDriver(schema)) { sql, args ->
                    if ("device_setting" in sql && args == listOf(AppSettings.showServerNameOnHubs.key)) reads++
                }
            },
            { 1_790_000_000_000L }, StandardTestDispatcher(testScheduler), {}, null,
        )
        data.profiles.upsert(LocalProfile(id = "profile-a", displayName = "A", createdAt = 0))
        data.profiles.upsert(LocalProfile(id = "profile-b", displayName = "B", createdAt = 0))
        ProfileIdentity(data).setActiveProfileId("profile-a")
        val app = AppSession(testGraph(data), FakeAppPlatform())
        app.profiles.hydrated.first { it }
        assertNotNull(app.home(Route.Home))
        for (id in listOf("profile-b", "profile-a")) {
            app.profiles.switchProfile(app.profiles.profiles.value.single { it.id == id }) { _, _ -> null }
            app.awaitScreensFor(id)
            assertNotNull(app.home(Route.Home))
        }
        runCurrent()

        reads = 0
        data.deviceSettings.set(AppSettings.showServerNameOnHubs, true)
        runCurrent()
        assertEquals(1, reads)
        app.close()
    }

    /**
     * The app coming to the front right after its start, before anything the start launched has run, opens the online
     * server's push socket: the start found it in the background and stopped the push channels.
     */
    @Test
    fun theAppComingToTheFrontRightAfterItsStartOpensThePushSocket() = runTest {
        // The app's own client takes WebSockets: the fake server sees the socket's upgrade request.
        val http = HttpClient(server.engine) {
            install(HttpTimeout)
            install(WebSockets)
            expectSuccess = false
        }
        val app = appWithJellyfin(http = http, frontAfterStart = true)
        runCurrent()

        assertTrue(server.requests.any { it.path == "/socket" }, server.requests.joinToString { it.path })
        app.close()
    }

    /** Plex can't find a library item by catalogue id on its current agent: a link without `plex=` asks Discover. */
    @Test
    fun aCatalogLinkWithoutAPlexGuidAsksTheConnectedPlexCatalogForIt() = runTest {
        val app = appWithJellyfin()
        val plex = object : FakeCatalogSource(CatalogSourceId.PLEX) {
            val asked = mutableListOf<Pair<MediaKind, ExternalIds>>()

            override suspend fun resolveItemIds(kind: MediaKind, external: ExternalIds): CatalogItemIds {
                asked += kind to external
                return CatalogItemIds(plex = "5d7768ba96b655001fdc0408", tmdb = 603)
            }
        }
        val links = AppLinks(backgroundScope).apply { open("plezy://play?type=movie&tmdb=603") }
        val resolved = CompletableDeferred<PlayLinkResolution>()
        links.start(
            app.servers,
            NothingDownloaded,
            isOffline = { false },
            plexCatalog = { plex },
            beforeSwitch = {},
            screensFor = { true },
            entered = { true },
            picking = { false },
            picked = {},
            enteredChanges = emptyFlow<Unit>(),
            launch = { link, resolver, _ -> resolved.complete(resolver.resolve(link as DeepLink.Play)) },
            externalPlayerReturn = {},
        )

        resolved.await()
        assertEquals(listOf(MediaKind.MOVIE to ExternalIds(tmdb = 603)), plex.asked)
        app.close()
    }

    /** Each return to the front probes the servers' health again, at most once per cooldown: two minutes on a desktop. */
    @Test
    fun comingToTheFrontProbesTheServersAtMostOncePerCooldown() = runTest {
        val app = appWithJellyfin()
        runCurrent()
        fun probes() = server.requests.count { it.path == "/Users/Me" || it.path == "/Users/user-1" }

        val before = probes()
        app.graph.setForeground(true)
        runCurrent()
        val afterFirst = probes()
        assertTrue(afterFirst > before, "$before -> $afterFirst")

        app.graph.setForeground(false)
        app.graph.setForeground(true)
        runCurrent()
        assertEquals(afterFirst, probes())

        app.graph.setForeground(false)
        advanceTimeBy(MultiServerManager.RESUME_PROBE_COOLDOWN_DESKTOP)
        app.graph.setForeground(true)
        runCurrent()
        assertTrue(probes() > afterFirst)
        app.close()
    }

    @Test
    fun anItemsMenuOffersTheExternalPlayerAndPlaysTheItemThere() = runTest {
        val launched = CompletableDeferred<ExternalPlayerLaunch>()
        val launcher = object : ExternalPlayerLauncher {
            override val platform = ExternalPlayerPlatform.ANDROID
            override val probe = FakeProbe(everything = true)

            override suspend fun launch(launch: ExternalPlayerLaunch, ended: (ExternalPlaybackResult) -> Unit): ExternalLaunchStatus {
                launched.complete(launch)
                return ExternalLaunchStatus.LAUNCHED
            }
        }
        val app = appWithJellyfin(platform = FakeAppPlatform(externalPlayers = launcher))
        val menu = app.mediaActions.menu
        val movie = MediaItem("movie-1", BackendKind.JELLYFIN, MediaKind.MOVIE, title = "Heat", serverId = "machine-1")

        menu.open(movie)
        assertTrue(menu.menu.filterNotNull().first().entries.any { it.id == PLAY_EXTERNAL })
        menu.select(PLAY_EXTERNAL)

        val launch = launched.await()
        assertEquals("Heat", launch.title)
        assertTrue("movie-1" in launch.url, launch.url)
        app.close()
    }

    @Test
    fun anItemTheExternalPlayerDidNotStartSaysWhyAndPlaysHere() = runTest {
        val tried = CompletableDeferred<Unit>()
        val launcher = object : ExternalPlayerLauncher {
            override val platform = ExternalPlayerPlatform.ANDROID
            override val probe = FakeProbe(everything = true)

            override suspend fun launch(launch: ExternalPlayerLaunch, ended: (ExternalPlaybackResult) -> Unit): ExternalLaunchStatus {
                tried.complete(Unit)
                return ExternalLaunchStatus.FAILED
            }
        }
        val app = appWithJellyfin(platform = FakeAppPlatform(externalPlayers = launcher))
        app.graph.data.deviceSettings.set(AppSettings.useExternalPlayer, true)
        val movie = MediaItem("movie-1", BackendKind.JELLYFIN, MediaKind.MOVIE, title = "Heat", serverId = "machine-1")

        app.play(PlayRequest.Item(ServerId("machine-1"), movie.id, movie))

        tried.await()
        runCurrent()
        assertEquals(MenuMessage(T.externalPlayer.launchFailed, isError = true), app.notice.value)
        assertEquals(PlayRequest.Item(ServerId("machine-1"), movie.id, movie), app.player.filterNotNull().first().request)
        app.close()
    }

    @Test
    fun withTheExternalPlayerOnPlayingAnItemOpensItThereFromItsResumePoint() = runTest {
        val launched = CompletableDeferred<ExternalPlayerLaunch>()
        val launcher = object : ExternalPlayerLauncher {
            override val platform = ExternalPlayerPlatform.ANDROID
            override val probe = FakeProbe(everything = true)

            override suspend fun launch(launch: ExternalPlayerLaunch, ended: (ExternalPlaybackResult) -> Unit): ExternalLaunchStatus {
                launched.complete(launch)
                return ExternalLaunchStatus.LAUNCHED
            }
        }
        val app = appWithJellyfin(platform = FakeAppPlatform(externalPlayers = launcher))
        app.graph.data.deviceSettings.set(AppSettings.useExternalPlayer, true)
        val movie = MediaItem("movie-1", BackendKind.JELLYFIN, MediaKind.MOVIE, title = "Heat", serverId = "machine-1", viewOffsetMs = 600_000)

        app.play(PlayRequest.Item(ServerId("machine-1"), movie.id, movie))

        val launch = launched.await()
        assertTrue("movie-1" in launch.url, launch.url)
        assertEquals(600_000, launch.startPositionMs)
        runCurrent()
        assertNull(app.player.value)
        app.close()
    }

    @Test
    fun whereTheExternalPlayerStoppedReachesTheServer() = runTest {
        val playerEnded = CompletableDeferred<(ExternalPlaybackResult) -> Unit>()
        val launcher = object : ExternalPlayerLauncher {
            override val platform = ExternalPlayerPlatform.ANDROID
            override val probe = FakeProbe(everything = true)

            override suspend fun launch(launch: ExternalPlayerLaunch, ended: (ExternalPlaybackResult) -> Unit): ExternalLaunchStatus {
                playerEnded.complete(ended)
                return ExternalLaunchStatus.LAUNCHED
            }
        }
        val app = appWithJellyfin(platform = FakeAppPlatform(externalPlayers = launcher))
        val movie = MediaItem("movie-1", BackendKind.JELLYFIN, MediaKind.MOVIE, title = "Heat", serverId = "machine-1")

        val menu = app.mediaActions.menu
        menu.open(movie)
        menu.menu.filterNotNull().first()
        menu.select(PLAY_EXTERNAL)
        playerEnded.await()(ExternalPlaybackResult(positionMs = 600_000, durationMs = 6_000_000))
        runCurrent()

        val stop = assertNotNull(server.requests.lastOrNull { it.path == "/Sessions/Playing/Stopped" }, "${server.requests.map { it.path }}")
        assertTrue("\"PositionTicks\":6000000000" in stop.body, stop.body)
        app.close()
    }

    @Test
    fun aPlayerAppsWatchReachesTheTrackersOfTheProfileItWasLaunchedAs() = runTest {
        val stopping = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        val views = server.handler
        server.handler = { request ->
            when {
                request.url.host == "api.trakt.tv" -> FakeResponse(201, "{}")
                request.path == "/Items" && request.url.parameters["Ids"] == "movie-1" ->
                    FakeResponse(200, """{"Items":[{"Id":"movie-1","Type":"Movie","ProviderIds":{"Imdb":"tt0113277","Tmdb":"949"}}]}""")
                request.path == "/Sessions/Playing" -> FakeResponse(204, "")
                request.path == "/Sessions/Playing/Stopped" -> {
                    stopping.complete(Unit)
                    stopped.await()
                    FakeResponse(204, "")
                }
                else -> views(request)
            }
        }
        val playerEnded = CompletableDeferred<(ExternalPlaybackResult) -> Unit>()
        val launcher = object : ExternalPlayerLauncher {
            override val platform = ExternalPlayerPlatform.ANDROID
            override val probe = FakeProbe(everything = true)

            override suspend fun launch(launch: ExternalPlayerLaunch, ended: (ExternalPlaybackResult) -> Unit): ExternalLaunchStatus {
                playerEnded.complete(ended)
                return ExternalLaunchStatus.LAUNCHED
            }
        }
        val app = appWithJellyfin(platform = FakeAppPlatform(externalPlayers = launcher))
        // The other profile signs into the same server.
        app.graph.data.profiles.upsert(LocalProfile(id = "profile-2", displayName = "Other", createdAt = 0))
        ProfileConnectionRegistry(app.graph.data, app.graph.secrets).upsert(
            ProfileConnection(profileId = "profile-2", connectionId = server.connection().id, userIdentifier = "user-1"),
            makeDefault = true,
        )
        val other = app.profiles.profiles.first { all -> all.any { it.id == "profile-2" } }.single { it.id == "profile-2" }
        for (profileId in listOf("profile-1", "profile-2")) {
            app.graph.trackers.accounts.connect(
                profileId,
                TrackerService.TRAKT,
                TrackerSession(accessToken = "trakt-$profileId", refreshToken = "refresh", expiresAt = Long.MAX_VALUE / 2, username = profileId, createdAt = 0),
            )
        }
        val movie = MediaItem("movie-1", BackendKind.JELLYFIN, MediaKind.MOVIE, title = "Heat", serverId = "machine-1", durationMs = 6_000_000)
        val menu = app.mediaActions.menu
        menu.open(movie)
        menu.menu.filterNotNull().first()
        menu.select(PLAY_EXTERNAL)

        // Watched to the end; the server takes the stop once another profile is active.
        playerEnded.await()(ExternalPlaybackResult(positionMs = 6_000_000, durationMs = 6_000_000))
        stopping.await()
        val switch = async { app.profiles.switchProfile(other) { _, _ -> null } }
        app.profiles.active.first { it?.id == "profile-2" }
        stopped.complete(Unit)
        switch.await()
        advanceTimeBy(1.minutes)

        val trakt = server.requests.filter { it.url.host == "api.trakt.tv" }
        val history = trakt.filter { it.path == "/sync/history" }.map { it.headers["Authorization"] }
        assertEquals(listOf("Bearer trakt-profile-1"), history, "${trakt.map { "${it.method} ${it.path} ${it.headers["Authorization"]}" }}")
        app.close()
    }

    @Test
    fun aPlayerAppsReturnAfterSwitchingBackGoesThroughTheLaunchingUsersClient() = runTest {
        var holdUserOne: CompletableDeferred<Unit>? = null
        val views = server.handler
        server.handler = { request ->
            when {
                "tok-abc" in request.headers["Authorization"].orEmpty() && holdUserOne != null -> {
                    holdUserOne?.await()
                    views(request)
                }
                request.path == "/Users/user-2" -> FakeResponse(200, """{"Id":"user-2","Name":"other","Policy":{"IsAdministrator":false}}""")
                request.path.startsWith("/Sessions/Playing") -> FakeResponse(204, "")
                else -> views(request)
            }
        }
        val playerEnded = CompletableDeferred<(ExternalPlaybackResult) -> Unit>()
        val launcher = object : ExternalPlayerLauncher {
            override val platform = ExternalPlayerPlatform.ANDROID
            override val probe = FakeProbe(everything = true)

            override suspend fun launch(launch: ExternalPlayerLaunch, ended: (ExternalPlaybackResult) -> Unit): ExternalLaunchStatus {
                playerEnded.complete(ended)
                return ExternalLaunchStatus.LAUNCHED
            }
        }
        val app = appWithJellyfin(platform = FakeAppPlatform(externalPlayers = launcher))
        // The other profile is another user of the same server.
        val otherUser = server.connection().copy(id = "machine-1/user-2", userId = "user-2", userName = "other", accessToken = "tok-other")
        ConnectionStore(app.graph.data, app.graph.secrets).upsert(StoredConnection(otherUser.id, otherUser.kind, otherUser.toConfigJson(), otherUser.createdAt))
        app.graph.data.profiles.upsert(LocalProfile(id = "profile-2", displayName = "Other", createdAt = 0))
        ProfileConnectionRegistry(app.graph.data, app.graph.secrets).upsert(
            ProfileConnection(profileId = "profile-2", connectionId = otherUser.id, userIdentifier = "user-2"),
            makeDefault = true,
        )
        fun profile(id: String) = app.profiles.profiles.value.single { it.id == id }
        app.profiles.profiles.first { all -> all.any { it.id == "profile-2" } }
        val movie = MediaItem("movie-1", BackendKind.JELLYFIN, MediaKind.MOVIE, title = "Heat", serverId = "machine-1")
        val menu = app.mediaActions.menu
        menu.open(movie)
        menu.menu.filterNotNull().first()
        menu.select(PLAY_EXTERNAL)
        val ended = playerEnded.await()

        // The other profile plays meanwhile; the result comes once it is back, while its own bind still connects.
        app.profiles.switchProfile(profile("profile-2")) { _, _ -> null }
        ended(ExternalPlaybackResult(positionMs = 600_000, durationMs = 6_000_000))
        runCurrent()
        val reconnected = CompletableDeferred<Unit>().also { holdUserOne = it }
        val back = async { app.profiles.switchProfile(profile("profile-1")) { _, _ -> null } }
        app.profiles.active.first { it?.id == "profile-1" }
        runCurrent()
        holdUserOne = null
        reconnected.complete(Unit)
        back.await()
        advanceTimeBy(1.minutes)

        val stops = server.requests.filter { it.path == "/Sessions/Playing/Stopped" }.map { it.headers["Authorization"].orEmpty() }
        assertTrue(stops.isNotEmpty(), "${server.requests.map { it.path }}")
        assertTrue(stops.all { "tok-abc" in it }, "$stops")
        app.close()
    }

    @Test
    fun theNextProfilesLibrariesNeverListTheLastProfilesServerWhileOneOfItsOwnIsHeld() = runTest {
        val held = CompletableDeferred<Unit>()
        val views = server.handler
        fun libraries(id: String, name: String) = FakeResponse(200, """{"Items":[{"Id":"$id","Name":"$name","CollectionType":"movies","Type":"CollectionFolder"}]}""")
        server.handler = { request ->
            when (request.url.host) {
                "jf2.local" -> if (request.path == "/UserViews") libraries("lib-y", "Y") else views(request)
                "jf3.local" -> {
                    held.await()
                    if (request.path == "/UserViews") libraries("lib-z", "Z") else views(request)
                }
                else -> views(request)
            }
        }
        val app = appWithJellyfin()
        assertEquals(listOf("lib-movies"), app.servers.libraries.state.value.libraries.map { it.id })
        app.graph.data.profiles.upsert(LocalProfile(id = "profile-2", displayName = "Other", createdAt = 0))
        for ((machine, host) in listOf("machine-2" to "jf2.local", "machine-3" to "jf3.local")) {
            val connection = server.connection().copy(id = "$machine/user-1", baseUrl = "http://$host:8096", serverMachineId = machine, serverName = machine)
            ConnectionStore(app.graph.data, app.graph.secrets).upsert(StoredConnection(connection.id, connection.kind, connection.toConfigJson(), connection.createdAt))
            ProfileConnectionRegistry(app.graph.data, app.graph.secrets).upsert(
                ProfileConnection(profileId = "profile-2", connectionId = connection.id, userIdentifier = "user-1"),
                makeDefault = machine == "machine-2",
            )
        }
        val other = app.profiles.profiles.first { all -> all.any { it.id == "profile-2" } }.single { it.id == "profile-2" }
        // Every list shown while the other profile is active.
        val shown = mutableListOf<Set<String?>>()
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            app.servers.libraries.state.collect { state ->
                if (app.profiles.active.value?.id == "profile-2") shown += state.libraries.map { it.serverId }.toSet()
            }
        }

        app.profiles.switchProfile(other) { _, _ -> null }
        app.servers.libraries.state.first { state -> state.libraries.any { it.id == "lib-y" } }
        held.complete(Unit)
        app.servers.manager.checkServerHealth()
        val libraries = app.servers.libraries.state.first { it.libraries.size == 2 }

        assertEquals(setOf("lib-y", "lib-z"), libraries.libraries.map { it.id }.toSet())
        assertTrue(shown.isNotEmpty())
        assertTrue(shown.none { "machine-1" in it }, "$shown")
        app.close()
    }

    /** A hold on the bar's Libraries item lists the one visible library, checked; with it hidden, nothing opens. */
    @Test
    fun aHoldListsTheVisibleLibrariesWithTheShownOneAndNothingOnceAllAreHidden() = runTest {
        val app = appWithJellyfin()
        val held = assertNotNull(app.heldLibraries())
        assertEquals(listOf("lib-movies"), held.entries.filterIsInstance<LibraryListEntry.Row>().map { it.library.id })
        assertEquals("machine-1:lib-movies", held.shown)

        app.servers.hiddenLibraries.hideLibrary("machine-1:lib-movies", checkNotNull(app.profiles.active.value).id)
        assertNull(app.heldLibraries())
        app.close()
    }

    /**
     * While a profile switch hasn't reached the screens, a hold opens nothing rather than the last profile's libraries,
     * or the next profile's with the last one's Libraries screen's library checked.
     */
    @Test
    fun aHoldDuringAProfileSwitchNeverListsTheLastProfilesLibraries() = runTest {
        val views = server.handler
        server.handler = { request ->
            if (request.url.host == "jf2.local" && request.path == "/UserViews") {
                FakeResponse(200, """{"Items":[{"Id":"lib-y","Name":"Y","CollectionType":"movies","Type":"CollectionFolder"}]}""")
            } else {
                views(request)
            }
        }
        val app = appWithJellyfin()
        app.navigator.select(TopLevelDestination.LIBRARIES)
        assertNotNull(app.libraries()).state.first { it.selected != null }
        assertEquals("machine-1:lib-movies", assertNotNull(app.heldLibraries()).shown)
        app.graph.data.profiles.upsert(LocalProfile(id = "profile-2", displayName = "Other", createdAt = 0))
        val connection = server.connection().copy(id = "machine-2/user-1", baseUrl = "http://jf2.local:8096", serverMachineId = "machine-2", serverName = "machine-2")
        ConnectionStore(app.graph.data, app.graph.secrets).upsert(StoredConnection(connection.id, connection.kind, connection.toConfigJson(), connection.createdAt))
        ProfileConnectionRegistry(app.graph.data, app.graph.secrets).upsert(
            ProfileConnection(profileId = "profile-2", connectionId = connection.id, userIdentifier = "user-1"),
            makeDefault = true,
        )
        val other = app.profiles.profiles.first { all -> all.any { it.id == "profile-2" } }.single { it.id == "profile-2" }
        // A hold as each library list shows while the other profile is active: its servers and the library checked.
        val listed = mutableListOf<List<String?>>()
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            app.servers.libraries.state.collect {
                if (app.profiles.active.value?.id == "profile-2") {
                    app.heldLibraries()?.let { held -> listed += held.entries.filterIsInstance<LibraryListEntry.Row>().map { it.library.serverId } + held.shown }
                }
            }
        }

        app.profiles.switchProfile(other) { _, _ -> null }
        app.awaitScreensFor("profile-2")
        app.servers.libraries.state.first { state -> state.libraries.any { it.id == "lib-y" } }
        val after = assertNotNull(app.heldLibraries())

        assertEquals(listOf("lib-y"), after.entries.filterIsInstance<LibraryListEntry.Row>().map { it.library.id })
        assertTrue(listed.none { held -> held.any { it?.startsWith("machine-1") == true } }, "$listed")
        app.close()
    }

    @Test
    fun aSecondServerThatAnswersAfterTheBindAddsItsLibraries() = runTest {
        val answer = CompletableDeferred<Unit>()
        val views = server.handler
        server.handler = { request ->
            if (request.url.host == "jf2.local") {
                answer.await()
                if (request.path == "/UserViews") {
                    FakeResponse(200, """{"Items":[{"Id":"lib-shows","Name":"Shows","CollectionType":"tvshows","Type":"CollectionFolder"}]}""")
                } else {
                    views(request)
                }
            } else {
                views(request)
            }
        }
        val second = server.connection().copy(id = "machine-2/user-1", baseUrl = "http://jf2.local:8096", serverMachineId = "machine-2", serverName = "Second")
        val app = appWithJellyfin(others = listOf(second))
        assertEquals(listOf("lib-movies"), app.servers.libraries.state.value.libraries.map { it.id })

        // It answers the next health check, with no bind of its own.
        answer.complete(Unit)
        app.servers.manager.checkServerHealth()

        val libraries = app.servers.libraries.state.first { it.libraries.size == 2 }
        assertEquals(setOf("lib-movies", "lib-shows"), libraries.libraries.map { it.id }.toSet())
        assertEquals(setOf(ServerId("machine-1"), ServerId("machine-2")), app.servers.store.state.value.onlineServerIds.toSet())
        app.close()
    }

    @Test
    fun aServerThatRefusedTheStartListsItsLibrariesOnceAReconnectReachesIt() = runTest {
        var refusing = true
        val views = server.handler
        server.handler = { request ->
            if (refusing && request.path.startsWith("/Users/")) FakeResponse(401, "") else views(request)
        }
        val app = appWithJellyfin()
        assertEquals(LibrariesLoadState.LOADED, app.servers.libraries.state.value.loadState, "the start settles without a server")
        assertEquals(emptyList(), app.servers.libraries.state.value.libraries)

        refusing = false
        app.reconnect.reconnect()
        app.reconnect.state.first { !it.reconnecting }

        val libraries = app.servers.libraries.state.first { it.libraries.isNotEmpty() }
        assertEquals(listOf("lib-movies"), libraries.libraries.map { it.id })
        app.close()
    }

    /** Importing a settings file: the open Browse tab takes the library choices it brought. */
    @Test
    fun anImportedLibrarySortShowsInTheOpenBrowseTab() = runTest {
        val app = appWithJellyfin()
        val prefs = app.graph.data.libraryPrefs
        val movies = app.servers.libraries.libraries.single().globalKey
        prefs.setSort(movies, "addedAt", descending = true)
        val file = app.graph.data.settingsBackup.export(profileUserScope("profile-1"), "1.0", "linux", Instant.fromEpochMilliseconds(0))
        prefs.setSort(movies, "productionYear")
        app.navigator.select(TopLevelDestination.LIBRARIES)
        val libraries = assertNotNull(app.libraries())
        libraries.state.first { it.selected != null }
        val browse = assertNotNull(libraries.browse())
        browse.state.first { it.sort?.key == "productionYear" }
        runCurrent()

        app.settings.page(SettingsPageId.HUB).imported(file)
        advanceTimeBy(1.minutes)

        assertEquals("addedAt" to true, browse.state.value.sort?.key to browse.state.value.sortDescending)
        app.close()
    }

    /**
     * The app with [server]'s Jellyfin connection bound to the active profile, its libraries loaded, in the interface
     * [language] (an [AppSettings.appLocale] name) where given, over [http], on [platform]; with [frontAfterStart] it
     * comes to the front as soon as its session is built. [started] sees the session as soon as it is built.
     */
    private suspend fun TestScope.appWithJellyfin(
        language: String? = null,
        http: HttpClient = server.http,
        frontAfterStart: Boolean = false,
        connection: JellyfinConnection = server.connection(),
        others: List<JellyfinConnection> = emptyList(),
        platform: FakeAppPlatform = FakeAppPlatform(),
        started: (AppSession) -> Unit = {},
    ): AppSession {
        val data = testData()
        language?.let { data.deviceSettings.set(AppSettings.appLocale, it) }
        val secrets = MemorySecretStore()
        data.profiles.upsert(LocalProfile(id = "profile-1", displayName = "Me", createdAt = 0))
        for (each in listOf(connection) + others) {
            ConnectionStore(data, secrets).upsert(StoredConnection(each.id, each.kind, each.toConfigJson(), each.createdAt))
            ProfileConnectionRegistry(data, secrets).upsert(
                ProfileConnection(profileId = "profile-1", connectionId = each.id, userIdentifier = "user-1"),
                makeDefault = each == connection,
            )
        }
        ProfileIdentity(data).setActiveProfileId("profile-1")
        val graph = testGraph(data, http = http, secrets = secrets)
        val app = AppSession(graph, platform)
        started(app)
        if (frontAfterStart) graph.setForeground(true)
        app.servers.libraries.state.first { it.hasLoaded }
        return app
    }

    @Test
    fun aFavouritesOrderSavedAfterAProfileSwitchIsTheProfilesWhoseScreenItWas() = runTest {
        val removing = CompletableDeferred<Unit>()
        val removed = CompletableDeferred<Unit>()
        val views = server.handler
        server.handler = { request ->
            when {
                request.path == "/LiveTv/Channels" -> FakeResponse(
                    200,
                    """{"Items":[{"Id":"c1","Name":"One","Number":"1"},{"Id":"c2","Name":"Two","Number":"2"},""" +
                        """{"Id":"c3","Name":"Three","Number":"3"}],"TotalRecordCount":3}""",
                )
                request.path == "/LiveTv/Programs" -> FakeResponse(200, """{"Items":[],"TotalRecordCount":0}""")
                request.method == "DELETE" && request.path.endsWith("/c3") -> {
                    removing.complete(Unit)
                    removed.await()
                    FakeResponse(204, "")
                }
                // The other profile's server never answers: its bind, and the screens' restart after it, wait.
                request.url.host == "jf2.local" -> awaitCancellation()
                else -> views(request)
            }
        }
        val app = appWithJellyfin()
        val second = server.connection().copy(id = "machine-2/user-1", baseUrl = "http://jf2.local:8096", serverMachineId = "machine-2")
        ConnectionStore(app.graph.data, app.graph.secrets).upsert(StoredConnection(second.id, second.kind, second.toConfigJson(), second.createdAt))
        app.graph.data.profiles.upsert(LocalProfile(id = "profile-2", displayName = "Other", createdAt = 0))
        ProfileConnectionRegistry(app.graph.data, app.graph.secrets).upsert(
            ProfileConnection(profileId = "profile-2", connectionId = second.id, userIdentifier = "user-1"),
            makeDefault = true,
        )
        val other = app.profiles.profiles.first { all -> all.any { it.id == "profile-2" } }.single { it.id == "profile-2" }
        app.servers.store.state.first { it.liveTvServers.isNotEmpty() }
        val screen = assertNotNull(app.liveTv(Route.LiveTv, use24HourClock = true)).screen
        screen.state.first { it.favoriteChannelKeys.size == 3 }

        // The removal waits for the server, and the new order with it.
        screen.openReorder()
        screen.moveFavorite(0, 1)
        screen.removeFavorite(2)
        removing.await()
        val switch = async { app.profiles.switchProfile(other) { _, _ -> null } }
        app.profiles.active.first { it?.id == "profile-2" }
        runCurrent()
        removed.complete(Unit)
        runCurrent()

        suspend fun order(profileId: String) = app.graph.data.profileSettings.value(profileUserScope(profileId), ProfileSettings.liveTvFavoriteOrder)
        assertEquals(listOf("c2", "c1"), order("profile-1")?.map { it.substringAfterLast('\u0000') })
        assertNull(order("profile-2"))
        switch.cancel()
        app.close()
    }

    @Test
    fun jellyfinIsAskedInNoLanguageWhateverTheInterfaces() = runTest {
        try {
            val app = appWithJellyfin(language = "de")
            assertEquals("de", InterfaceLocale.tag.value)
            app.close()
        } finally {
            InterfaceLocale.setChosen(null)
        }
        assertTrue(server.requests.isNotEmpty())
        for (request in server.requests) {
            assertNull(request.headers["Accept-Language"], request.path)
            assertTrue(request.url.parameters.names().none { it.contains("language", ignoreCase = true) }, request.path)
        }
    }

    /** The interface language changing while Home shows: its rows load again and are titled in the new language. */
    @Test
    fun homesRowsLoadAgainInANewInterfaceLanguage() = runTest {
        try {
            val app = appWithJellyfin(language = "en")
            val home = assertNotNull(app.home(Route.Home))
            val english = T.discover.recentlyAddedIn("Movies")
            home.state.first { state -> state.hubs.any { it.title == english } }

            InterfaceLocale.setChosen("de")
            val german = T.discover.recentlyAddedIn("Movies")
            assertTrue(german != english, "German titles the row \"$english\" too")
            runCurrent()
            val titles = home.state.value.hubs.map { it.title }
            assertTrue(german in titles, "Home's rows after the switch to German: $titles")
            app.close()
        } finally {
            InterfaceLocale.setChosen(null)
        }
    }

    /** The interface language changing: Settings' Services row describes itself in the new language. */
    @Test
    fun theServicesRowsDescriptionFollowsTheInterfaceLanguage() = runTest {
        try {
            val app = appWithJellyfin(language = "en")
            runCurrent()
            assertEquals("Connect Trakt, MyAnimeList, Seerr, and more", app.servicesSummary.value)

            InterfaceLocale.setChosen("de")
            runCurrent()
            assertEquals("Trakt, MyAnimeList, Seerr und mehr verbinden", app.servicesSummary.value)
            app.close()
        } finally {
            InterfaceLocale.setChosen(null)
        }
    }

    @Test
    fun plexIsAskedInTheInterfacesLanguageTraditionalChineseAsTaiwans() {
        assertEquals("de", plexLanguageCode("de-AT"))
        assertEquals("zh", plexLanguageCode("zh"))
        assertEquals("zh", plexLanguageCode("zh-CN"))
        assertEquals("zh-TW", plexLanguageCode("zh-Hant"))
        assertEquals("zh-TW", plexLanguageCode("zh-HK"))
        assertEquals("en", plexLanguageCode("fi-FI"))
    }
}
