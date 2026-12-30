package com.edde746.plezy.presentation.libraries

import com.edde746.plezy.app.testData
import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.backend.MediaServerHttpErrorType
import com.edde746.plezy.backend.MediaServerHttpException
import com.edde746.plezy.jellyfin.FakeResponse
import com.edde746.plezy.jellyfin.JellyfinApiCache
import com.edde746.plezy.jellyfin.JellyfinCacheResolver
import com.edde746.plezy.jellyfin.JellyfinClient
import com.edde746.plezy.jellyfin.JellyfinDeviceIdentity
import com.edde746.plezy.jellyfin.JellyfinTestServer
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.LibraryChangeEvent
import com.edde746.plezy.model.LibraryFilter
import com.edde746.plezy.profiles.ProfileIdentity
import com.edde746.plezy.model.LibraryFilterResult
import com.edde746.plezy.model.LibrarySortDirection
import com.edde746.plezy.model.MediaBrowserDialect
import com.edde746.plezy.model.MediaFilter
import com.edde746.plezy.model.MediaHub
import com.edde746.plezy.model.LibraryGenre
import com.edde746.plezy.presentation.browse.MediaCardUi
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.MediaLibrary
import com.edde746.plezy.model.MediaPlaylist
import com.edde746.plezy.model.MediaSort
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.playback.queue.PlayQueueLaunch
import com.edde746.plezy.playback.queue.PlayQueueResult
import com.edde746.plezy.plex.jsonResponse
import com.edde746.plezy.plex.testPlexClient
import com.edde746.plezy.presentation.browse.ItemActivation
import com.edde746.plezy.presentation.browse.LoadState
import com.edde746.plezy.presentation.layout.CardShape
import com.edde746.plezy.presentation.browse.SortMenu
import com.edde746.plezy.presentation.browse.activationOf
import com.edde746.plezy.presentation.MainProbe
import com.edde746.plezy.presentation.browse.CardOptions
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.servers.DeletionEvent
import com.edde746.plezy.servers.DeletionNotifier
import com.edde746.plezy.servers.DeletionOrigin
import com.edde746.plezy.servers.HiddenLibrariesStore
import com.edde746.plezy.servers.LibrariesStore
import com.edde746.plezy.servers.LibraryRefreshType
import com.edde746.plezy.servers.ObservedRow
import com.edde746.plezy.servers.RemovalNotifier
import com.edde746.plezy.servers.RemovedFrom
import com.edde746.plezy.servers.WatchStateChangeType
import com.edde746.plezy.servers.WatchStateEvent
import com.edde746.plezy.servers.WatchStateNotifier
import com.edde746.plezy.servers.WatchStateStore
import com.edde746.plezy.settings.AppSettings
import com.edde746.plezy.settings.ContinueWatchingAction
import com.edde746.plezy.settings.EpisodeAction
import com.edde746.plezy.strings.T
import com.edde746.plezy.testmain.MainSwitch
import io.ktor.client.request.HttpRequestData
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.merge

/** The Libraries screen over [list] on one Jellyfin server, [backend]. */
private class Harness(val test: TestScope, var list: List<MediaLibrary>) {
    val data = test.testData()
    val prefs = data.libraryPrefs
    val events = MutableSharedFlow<LibraryChangeEvent>(extraBufferCapacity = 16)
    val backend = BrowseBackend()
    val visible = MutableStateFlow(true)
    val routes = mutableListOf<Route>()
    val plays = mutableListOf<MediaItem>()
    var episodeAction = EpisodeAction.PLAY
    var fetches = 0
    lateinit var libraries: LibrariesStore

    /** Servers that answer without a library, and those that don't answer. */
    var empty: Set<ServerId> = emptySet()
    var failed: Set<ServerId> = emptySet()
    val hidden = HiddenLibrariesStore(prefs, scope = test.backgroundScope)

    suspend fun start(): Harness {
        libraries = loadedLibraries(prefs, test.backgroundScope, events, { empty }, { failed }) { fetches++; list }
        return this
    }

    /** The servers the user administers. */
    var admins: Set<String> = emptySet()

    /** The libraries whose server is connected. */
    var connected: (MediaLibrary) -> Boolean = { true }
    val notices = mutableListOf<Pair<String, Boolean>>()

    /** The profile the app has active, the screen's own while null. */
    var activeProfile: String? = null

    /** The servers whose sign-in expired. */
    val expired = MutableStateFlow<List<String>>(emptyList())

    fun screen(profileId: String? = null, playback: LibraryPlayback? = null) = LibrariesScreenStore(
        libraries = libraries,
        hidden = hidden,
        prefs = prefs,
        profileId = profileId,
        activeProfileId = { activeProfile ?: profileId },
        settings = data.deviceSettings,
        clientFor = { if (connected(it)) backend else null },
        libraryEvents = events,
        watchStates = MutableSharedFlow(),
        watchState = null,
        deletions = MutableSharedFlow(),
        removals = MutableSharedFlow(),
        refreshes = MutableSharedFlow(),
        visible = visible,
        navigate = { routes += it },
        // What the app's MediaActions does with an item away from Continue Watching.
        activate = { item ->
            when (val activation = activationOf(item, playDirectly = false, ContinueWatchingAction.PLAY, episodeAction)) {
                is ItemActivation.Open -> routes += activation.route
                is ItemActivation.Play -> plays += activation.item
                is ItemActivation.Unsupported -> notices += activation.message to false
                else -> Unit
            }
        },
        playback = playback,
        menu = null,
        canAdminister = { it.serverId in admins },
        sessionExpired = expired,
        notify = { text, isError -> notices += text to isError },
        parentScope = test.backgroundScope,
    )

    val watchStates = MutableSharedFlow<WatchStateEvent>(extraBufferCapacity = 16)
    val deletionNotifier = DeletionNotifier()
    val deletions = MutableSharedFlow<DeletionEvent>(extraBufferCapacity = 16)
    val removals = RemovalNotifier()
    var options = CardOptions()
    val marks = WatchStateNotifier()
    val known = WatchStateStore(marks, test.backgroundScope)
    val refreshes = MutableSharedFlow<LibraryRefreshType>(extraBufferCapacity = 16)
    val errors = mutableListOf<String>()

    fun context(library: MediaLibrary, client: MediaBackend = backend) = LibraryTabContext(
        library,
        { client },
        libraries,
        events,
        watchStates = watchStates,
        watchState = known,
        deletions = merge(deletions, deletionNotifier.events),
        removals = removals.events,
        cardOptions = { options },
        refreshes = refreshes,
        visible = { visible.value },
        timeSource = test.testScheduler.timeSource,
        notifyError = { errors += it },
    )
}

/** Runs the stores' work, which lives in the background scope (advanceUntilIdle leaves that alone), past every pacing window. */
private fun TestScope.settle() {
    advanceTimeBy(10.minutes)
    runCurrent()
}

private val movies = lib("movies", MediaKind.MOVIE)
private val shows = lib("shows", MediaKind.SHOW)
private val shared = lib("shared", MediaKind.MOVIE, shared = true)

class LibrariesScreenStoreTest {
    @Test
    fun theSavedLibraryIsSelectedWhileVisibleElseTheFirstVisible() = runTest {
        val h = Harness(this, listOf(movies, shows)).start()
        h.prefs.setSelectedLibraryKey(shows.globalKey)
        val screen = h.screen()
        settle()
        assertEquals(shows.globalKey, screen.state.value.selected?.globalKey)
        assertEquals(LibrariesLoad.CONTENT, screen.state.value.load)

        val again = Harness(this, listOf(movies, shows)).start()
        again.prefs.setSelectedLibraryKey(shows.globalKey)
        again.hidden.hideLibrary(shows.globalKey)
        val other = again.screen()
        settle()
        assertEquals(movies.globalKey, other.state.value.selected?.globalKey)
    }

    @Test
    fun aSidebarSelectionAtFirstMountSurvivesInitialization() = runTest {
        val h = Harness(this, listOf(movies, shows)).start()
        h.prefs.setSelectedLibraryKey(movies.globalKey)
        h.hidden.hideLibrary(shows.globalKey)
        val screen = h.screen()
        screen.selectLibrary(shows.globalKey)
        settle()
        assertEquals(shows.globalKey, screen.state.value.selected?.globalKey, "a hidden library opened from the rail stays")
    }

    @Test
    fun withoutALibraryTheScreenNamesTheServersWhoseSignInExpired() = runTest {
        val h = Harness(this, emptyList()).start()
        val screen = h.screen()
        settle()
        assertEquals(T.libraries.noLibrariesFound, screen.state.value.noLibraries)

        h.expired.value = listOf("Living Room")
        settle()
        assertEquals(LibrariesLoad.NO_LIBRARIES, screen.state.value.load)
        assertEquals(T.libraries.sessionExpiredOne("Living Room"), screen.state.value.noLibraries)
        h.expired.value = listOf("Living Room", "Den")
        settle()
        assertEquals(T.libraries.sessionExpiredMany("Living Room, Den"), screen.state.value.noLibraries)
    }

    @Test
    fun librariesArrivingAfterAnEmptyFirstLoadSelectTheDefaultLibrary() = runTest {
        val h = Harness(this, emptyList()).start()
        val screen = h.screen()
        settle()
        assertEquals(LibrariesLoad.NO_LIBRARIES, screen.state.value.load)
        h.list = listOf(movies)
        screen.refresh()
        settle()
        assertEquals(2, h.fetches, "the toolbar refresh reloads the library list while none is selected")
        assertEquals(movies.globalKey, screen.state.value.selected?.globalKey)
    }

    @Test
    fun aRefreshWithALibraryOpenReloadsTheLibraryListToo() = runTest {
        for (refresh in listOf(LibrariesScreenStore::refresh, LibrariesScreenStore::refreshTab)) {
            val h = Harness(this, listOf(movies)).start()
            val screen = h.screen()
            settle()
            h.list = listOf(movies, shows)
            refresh(screen)
            settle()
            assertEquals(2, h.fetches)
            assertEquals(listOf(movies, shows), screen.state.value.libraries)
            assertEquals(movies.globalKey, screen.state.value.selected?.globalKey)
        }
    }

    @Test
    fun aSelectedLibraryGoneFromItsServerLeavesTheFirstVisibleOneSelected() = runTest {
        val h = Harness(this, listOf(movies, shows)).start()
        val screen = h.screen()
        settle()
        assertEquals(movies.globalKey, screen.state.value.selected?.globalKey)

        h.list = listOf(shows)
        screen.refresh()
        settle()
        assertEquals(shows.globalKey, screen.state.value.selected?.globalKey)
    }

    @Test
    fun aServersOnlyLibraryClosesOnceTheServerAnswersWithoutItAndNotWhileItDoesNotAnswer() = runTest {
        val elsewhere = shows.copy(serverId = "server_2")
        for (others in listOf(emptyList(), listOf(elsewhere))) {
            val h = Harness(this, listOf(movies) + others).start()
            val screen = h.screen()
            settle()
            assertEquals(movies.globalKey, screen.state.value.selected?.globalKey)
            val server = setOf(ServerId(movies.serverId!!))

            h.list = others
            h.failed = server
            screen.refresh()
            settle()
            assertEquals(movies.globalKey, screen.state.value.selected?.globalKey)
            assertTrue(movies in screen.state.value.libraries)

            // A rebind clears the list, and the server still doesn't answer.
            h.libraries.clear()
            h.libraries.loadLibraries()
            settle()
            assertEquals(movies.globalKey, screen.state.value.selected?.globalKey)

            h.failed = emptySet()
            h.empty = server
            screen.refresh()
            settle()
            assertEquals(others.firstOrNull()?.globalKey, screen.state.value.selected?.globalKey)
            assertEquals(if (others.isEmpty()) LibrariesLoad.NO_LIBRARIES else LibrariesLoad.CONTENT, screen.state.value.load)
        }
    }

    @Test
    fun everyLibraryHiddenIsItsOwnState() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.hidden.hideLibrary(movies.globalKey)
        val screen = h.screen()
        settle()
        assertEquals(LibrariesLoad.ALL_HIDDEN, screen.state.value.load)
    }

    @Test
    fun restorationAppliesTheSavedTabAndAUserPickIsSaved() = runTest {
        val h = Harness(this, listOf(movies, shows)).start()
        h.prefs.setTab(movies.globalKey, "collections")
        val screen = h.screen()
        settle()
        assertEquals(LibraryTab.COLLECTIONS, screen.state.value.tab)
        screen.selectTab(LibraryTab.GENRES)
        settle()
        assertEquals("genres", h.prefs.tab(movies.globalKey))
    }

    @Test
    fun aTabSetChangeRestoresTheDestinationLibrarysSavedTab() = runTest {
        val h = Harness(this, listOf(movies, shared)).start()
        h.prefs.setTab(shared.globalKey, "playlists")
        val screen = h.screen()
        settle()
        screen.selectTab(LibraryTab.COLLECTIONS)
        settle()
        screen.selectLibrary(shared.globalKey)
        settle()
        assertEquals(listOf(LibraryTab.BROWSE, LibraryTab.PLAYLISTS), screen.state.value.tabs)
        assertEquals(LibraryTab.PLAYLISTS, screen.state.value.tab)
        assertEquals("playlists", h.prefs.tab(shared.globalKey), "the destination's saved tab is kept")
        assertEquals("collections", h.prefs.tab(movies.globalKey))
    }

    @Test
    fun aLibraryWithNoSavedTabOpensOnBrowseWhateverTabWasShown() = runTest {
        val h = Harness(this, listOf(movies, shows)).start()
        val screen = h.screen()
        settle()
        screen.selectTab(LibraryTab.COLLECTIONS)
        screen.selectLibrary(shows.globalKey)
        settle()
        assertEquals(LibraryTab.BROWSE, screen.state.value.tab)
        assertNull(h.prefs.tab(shows.globalKey), "the default isn't saved as the library's tab")
        screen.selectLibrary(movies.globalKey)
        settle()
        assertEquals(LibraryTab.COLLECTIONS, screen.state.value.tab, "a library's own saved tab still wins")
    }

    @Test
    fun aLibraryWithNoSavedTabOpensOnBrowseWithItsItemsLoaded() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.backend.pageItems = (1..3).map { mediaItem("m$it") }
        val screen = h.screen()
        settle()
        assertEquals(LibraryTab.BROWSE, screen.state.value.tab)
        val browse = screen.browse()!!.state.value
        assertEquals(LoadState.CONTENT, browse.load)
        assertEquals(3, browse.total)
        assertEquals(0, h.backend.hubCalls, "Recommended loads only once picked")
        assertNull(h.prefs.tab(movies.globalKey), "the default isn't saved as the library's tab")
    }

    @Test
    fun turningShowUnwatchedCountOffDropsTheBadgesOfTheCardsShownAtOnce() = runTest {
        val h = Harness(this, listOf(shows)).start()
        h.backend.pageItems = listOf(mediaItem("show", MediaKind.SHOW).copy(leafCount = 6, viewedLeafCount = 2))
        val screen = h.screen()
        settle()
        assertEquals("4", screen.browse()!!.state.value.cards[0]?.unwatchedLabel)

        h.data.deviceSettings.set(AppSettings.showUnwatchedCount, false)
        settle()
        assertNull(screen.browse()!!.state.value.cards[0]?.unwatchedLabel, "the card on screen drops its badge without a reload")

        h.data.deviceSettings.set(AppSettings.showUnwatchedCount, true)
        settle()
        assertEquals("4", screen.browse()!!.state.value.cards[0]?.unwatchedLabel)
    }

    @Test
    fun openingAGenreShowsBrowseFilteredToThatGenreAlone() = runTest {
        val h = Harness(this, listOf(shows)).start()
        h.prefs.setGrouping(shows.globalKey, "episodes")
        h.prefs.setFilters(listOf(LibraryFilter("year", listOf("2001"))), shows.globalKey)
        val screen = h.screen()
        settle()
        screen.openGenre("42")
        settle()
        assertEquals(LibraryTab.BROWSE, screen.state.value.tab)
        assertEquals("browse", h.prefs.tab(shows.globalKey))
        val browse = screen.browse()!!.state.value
        assertEquals(listOf(LibraryFilter("genre", listOf("42"))), browse.selectedFilters)
        assertEquals(BrowseGrouping.SHOWS, browse.grouping)
        assertEquals(listOf(LibraryFilter("genre", listOf("42"))), h.backend.queries.last().filters)
        assertTrue(screen.state.value.filtersActive)
    }

    @Test
    fun aHideOrMoveMadeOnTheLastProfilesScreenChangesNothingOfTheNextOnes() = runTest {
        val h = Harness(this, listOf(movies, shows)).start()
        val screen = h.screen(profileId = "profile-a")
        settle()
        h.activeProfile = "profile-b"

        screen.setHidden(movies.globalKey, hide = true)
        screen.moveLibrary(shows.globalKey, 0)
        settle()

        assertEquals(setOf<String>(), h.hidden.hiddenLibraryKeys)
        assertEquals(listOf(movies.globalKey, shows.globalKey), h.libraries.libraries.map { it.globalKey })
    }

    @Test
    fun aHideFromTheLastProfilesScreenAfterTheNextIsStoredIsKeptAsTheLastProfiles() = runTest {
        val h = Harness(this, listOf(movies, shows)).start()
        h.data.deviceSettings.set(AppSettings.activeAppProfileId, "profile-a")
        val screen = h.screen(profileId = "profile-a")
        settle()
        h.data.deviceSettings.set(AppSettings.activeAppProfileId, "profile-b")

        screen.setHidden(movies.globalKey, hide = true)
        settle()

        assertEquals(setOf(movies.globalKey), h.prefs.hiddenLibraries("profile-a"))
        assertEquals(setOf<String>(), h.prefs.hiddenLibraries("profile-b"))
    }

    @Test
    fun hidingTheSelectedLibrarySelectsTheFirstVisibleAndUnhidingChangesNothing() = runTest {
        val h = Harness(this, listOf(movies, shows)).start()
        val screen = h.screen()
        settle()
        screen.setHidden(movies.globalKey, hide = true)
        settle()
        assertEquals(shows.globalKey, screen.state.value.selected?.globalKey)
        screen.setHidden(movies.globalKey, hide = false)
        settle()
        assertEquals(shows.globalKey, screen.state.value.selected?.globalKey)
        assertEquals(setOf<String>(), h.prefs.hiddenLibraries())
    }

    @Test
    fun hidingTheLastVisibleLibraryShowsAllHiddenAndShowingOneSelectsIt() = runTest {
        val h = Harness(this, listOf(movies, shows)).start()
        h.backend.pageItems = (1..3).map { mediaItem("m$it") }
        h.hidden.hideLibrary(shows.globalKey)
        h.prefs.setFilters(listOf(LibraryFilter("year", listOf("2001"))), movies.globalKey)
        val screen = h.screen { null }
        settle()
        assertEquals(movies.globalKey, screen.state.value.selected?.globalKey)
        assertTrue(screen.state.value.canShuffle)
        assertTrue(screen.state.value.filtersActive)

        screen.setHidden(movies.globalKey, hide = true)
        settle()
        val hiddenAll = screen.state.value
        assertEquals(LibrariesLoad.ALL_HIDDEN, hiddenAll.load)
        assertNull(hiddenAll.selected)
        assertEquals(emptyList<LibraryTab>(), hiddenAll.tabs)
        assertFalse(hiddenAll.canShuffle)
        assertFalse(hiddenAll.filtersActive)
        assertNull(screen.browse(), "no tab of the hidden library is left")

        screen.setHidden(shows.globalKey, hide = false)
        settle()
        val shown = screen.state.value
        assertEquals(LibrariesLoad.CONTENT, shown.load)
        assertEquals(shows.globalKey, shown.selected?.globalKey)
        assertEquals(LibraryTab.BROWSE, shown.tab)
        assertTrue(shown.canShuffle)
        assertEquals(LoadState.CONTENT, screen.browse()!!.state.value.load)
        assertEquals(3, screen.browse()!!.state.value.total)
    }

    @Test
    fun movingALibrarySavesTheOrderOverTheLoadedLibraries() = runTest {
        val h = Harness(this, listOf(movies, shows)).start()
        val screen = h.screen()
        settle()
        screen.moveLibrary(movies.globalKey, 1)
        settle()
        assertEquals(listOf(shows.globalKey, movies.globalKey), h.prefs.libraryOrder())
        assertEquals(listOf(shows, movies), screen.state.value.libraries)
        screen.moveLibrary(movies.globalKey, 2)
        screen.moveLibrary("missing", 0)
        settle()
        assertEquals(listOf(shows, movies), screen.state.value.libraries)
    }

    @Test
    fun anEpisodeCardFollowsTheEpisodeAction() = runTest {
        val h = Harness(this, listOf(shows)).start()
        h.prefs.setTab(shows.globalKey, "browse")
        val episode = mediaItem("e1", MediaKind.EPISODE).copy(parentId = "season-1", grandparentId = "show-1")
        h.backend.pageItems = listOf(episode)
        val screen = h.screen()
        settle()
        screen.browse()
        settle()
        screen.open(episode.globalKey)
        assertEquals(listOf(episode), h.plays)
        assertEquals(emptyList(), h.routes)

        h.episodeAction = EpisodeAction.DETAILS
        screen.open(episode.globalKey)
        assertEquals(listOf<Route>(Route.MediaDetail(ServerId("s1"), "show-1", "season-1", "e1")), h.routes)
        assertEquals(listOf(episode), h.plays)
    }

    @Test
    fun shuffleShowsOnlyWithPlaybackAndPlaysTheSelectedLibrary() = runTest {
        val h = Harness(this, listOf(movies)).start()
        assertFalse(h.screen().also { settle() }.state.value.canShuffle)
        val played = mutableListOf<LibraryPlayRequest>()
        val screen = h.screen { played += it; null }
        settle()
        assertTrue(screen.state.value.canShuffle)
        screen.shuffle()
        settle()
        assertEquals(listOf<LibraryPlayRequest>(LibraryPlayRequest.ShuffleLibrary(movies)), played)
    }

    @Test
    fun shuffleHoldsTheLaunchWithCancelAndShowsItsFailure() = runTest {
        val h = Harness(this, listOf(movies)).start()
        var gate = CompletableDeferred<PlayQueueResult>()
        val launches = mutableListOf<PlayQueueLaunch>()
        val screen = h.screen {
            val answer = gate
            PlayQueueLaunch("Shuffle", backgroundScope) { answer.await() }.also { launches += it }
        }
        settle()
        screen.shuffle()
        settle()
        assertEquals("Shuffle", screen.state.value.launching)
        screen.shuffle()
        assertEquals(1, launches.size)
        gate.complete(PlayQueueResult.Empty)
        settle()
        assertNull(screen.state.value.launching)
        assertEquals(listOf(PlayQueueResult.Empty.message to true), h.notices)

        gate = CompletableDeferred()
        screen.shuffle()
        settle()
        screen.cancelLaunch()
        settle()
        assertNull(screen.state.value.launching)
        assertEquals(1, h.notices.size)
    }

    @Test
    fun aMusicLibraryOffersShuffleAndPlaysItself() = runTest {
        val music = lib("music", MediaKind.ARTIST)
        val h = Harness(this, listOf(music)).start()
        val played = mutableListOf<LibraryPlayRequest>()
        val screen = h.screen { played += it; null }
        settle()
        assertTrue(screen.state.value.canShuffle)
        screen.shuffle()
        settle()
        assertEquals(listOf<LibraryPlayRequest>(LibraryPlayRequest.ShuffleLibrary(music)), played)
    }

    @Test
    fun libraryAdminActionsAreOfferedOnlyOnServersTheUserAdministers() = runTest {
        val plex = lib("plexlib", server = "s2", backend = BackendKind.PLEX)
        val h = Harness(this, listOf(movies, plex)).start()
        val screen = h.screen()
        settle()
        assertEquals(emptyList(), screen.adminActions(movies))
        screen.runAdminAction(movies, LibraryAdminAction.SCAN)
        settle()
        assertEquals(emptyList(), h.backend.adminCalls, "an action the user may not run never reaches the server")

        h.admins = setOf("s1", "s2")
        assertEquals(listOf(LibraryAdminAction.SCAN, LibraryAdminAction.REFRESH_METADATA), screen.adminActions(movies))
        assertEquals(
            listOf(LibraryAdminAction.SCAN, LibraryAdminAction.ANALYZE, LibraryAdminAction.REFRESH_METADATA, LibraryAdminAction.EMPTY_TRASH),
            screen.adminActions(plex),
        )
    }

    @Test
    fun anAdminActionReportsProgressThenTheServersAnswer() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.admins = setOf("s1")
        val screen = h.screen()
        settle()
        screen.runAdminAction(movies, LibraryAdminAction.REFRESH_METADATA)
        settle()
        assertEquals(listOf("refresh:movies"), h.backend.adminCalls)
        assertEquals(listOf(false, false), h.notices.map { it.second })

        h.notices.clear()
        h.backend.adminFailure = MediaServerHttpException(MediaServerHttpErrorType.CONNECTION_TIMEOUT, "private detail")
        screen.runAdminAction(movies, LibraryAdminAction.SCAN)
        settle()
        assertEquals(listOf(false, true), h.notices.map { it.second })
        assertTrue(h.notices.last().first.contains(T.errors.reasonTimedOut))
        assertFalse(h.notices.last().first.contains("private detail"))
    }

    @Test
    fun anAdminActionRefusesALibraryWhoseServerIsAbsent() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.admins = setOf("s1")
        h.connected = { false }
        val screen = h.screen()
        settle()
        screen.runAdminAction(movies, LibraryAdminAction.SCAN)
        settle()
        assertEquals(emptyList(), h.backend.adminCalls)
        assertEquals(listOf(true), h.notices.map { it.second }, "only the failure shows")
    }

    @Test
    fun aMusicLibrarysTrackPlaysAndItsArtistOpensTheArtist() = runTest {
        val music = lib("music", MediaKind.ARTIST)
        val h = Harness(this, listOf(music)).start()
        val artist = mediaItem("ar", MediaKind.ARTIST)
        val track = mediaItem("t", MediaKind.TRACK)
        h.backend.pageItems = listOf(artist, track)
        val played = mutableListOf<LibraryPlayRequest>()
        val screen = h.screen { played += it; null }
        settle()
        screen.selectTab(LibraryTab.BROWSE)
        settle()
        screen.open(track.globalKey)
        screen.open(artist.globalKey)
        settle()
        assertEquals(listOf<LibraryPlayRequest>(LibraryPlayRequest.Track(track)), played)
        assertEquals(listOf<Route>(Route.MusicArtist("s1", "ar")), h.routes)
    }

    @Test
    fun aPhotoOpensNothingAndSaysPhotosAreUnsupported() = runTest {
        val photos = lib("photos", MediaKind.PHOTO)
        val h = Harness(this, listOf(photos)).start()
        val photo = mediaItem("p", MediaKind.PHOTO)
        h.backend.pageItems = listOf(photo)
        val screen = h.screen()
        settle()
        screen.selectTab(LibraryTab.BROWSE)
        settle()
        screen.open(photo.globalKey)
        settle()
        assertEquals(emptyList(), h.routes)
        assertEquals(listOf(T.messages.photosNotSupported to false), h.notices)
    }

    @Test
    fun theToolbarRefreshWithALibrarySelectedReloadsEveryTabMadeSoFar() = runTest {
        val h = Harness(this, listOf(movies)).start()
        val screen = h.screen()
        settle()
        screen.recommended()
        settle()
        val hubs = h.backend.hubCalls
        val pages = h.backend.queries.size
        screen.refresh()
        settle()
        assertEquals(hubs + 1, h.backend.hubCalls, "Recommended loads again")
        assertEquals(pages + 1, h.backend.queries.size, "Browse loads again")
        assertTrue(h.backend.collectionRequests.isEmpty(), "a tab never made stays unmade")
        assertEquals(2, h.fetches, "the library list loads again too")
        assertEquals(movies.globalKey, screen.state.value.selected?.globalKey)
    }

    @Test
    fun anEmptyCollectionsOrPlaylistsTabSaysSo() = runTest {
        val h = Harness(this, listOf(movies)).start()
        val collections = LibraryCollectionsStore(h.context(movies), backgroundScope)
        val playlists = LibraryPlaylistsStore(h.context(movies), backgroundScope)
        collections.reload()
        playlists.reload()
        settle()
        assertEquals(LoadState.EMPTY, collections.state.value.load)
        assertEquals(LoadState.EMPTY, playlists.state.value.load)
    }

    @Test
    fun aMusicLibrarysServerWideCollectionsAreSquareOnlyWhenTheirItemsAreMusic() = runTest {
        val music = lib("music", MediaKind.ARTIST)
        val h = Harness(this, listOf(music)).start()
        h.backend.collections = listOf(mediaItem("c1", MediaKind.COLLECTION))
        val jellyfin = LibraryCollectionsStore(h.context(music), backgroundScope)
        jellyfin.reload()
        settle()
        assertEquals(CardShape.POSTER, jellyfin.state.value.shape)
        h.backend.collections = listOf(mediaItem("c1", MediaKind.COLLECTION, backend = BackendKind.PLEX))
        val plex = LibraryCollectionsStore(h.context(music), backgroundScope)
        plex.reload()
        settle()
        assertEquals(CardShape.SQUARE, plex.state.value.shape)
    }
}

class LibraryTabStoreTest {
    private fun hub(vararg ids: String) = MediaHub("recent", "Recently Added", "movie", ids.map { mediaItem(it) })

    @Test
    fun aCardShowsAndKeepsTheProgressMadeSinceItsRowWasRead() = runTest {
        val h = Harness(this, listOf(movies)).start()
        val film = mediaItem("film").copy(durationMs = 100_000)
        h.backend.hubs = listOf(MediaHub("recent", "Recently Added", "movie", listOf(film)))
        val store = LibraryRecommendedStore(h.context(movies), backgroundScope)
        store.reload()
        settle()
        fun card() = store.state.value.items.single().items.single()

        h.marks.notifyProgress(film, viewOffset = 25_000, isNowWatched = false, serverAcknowledged = true)
        settle()
        assertEquals(0.25, card().progress)
        assertEquals(25_000, store.item(card().id)?.viewOffsetMs)

        h.known.recordObservations(listOf(ObservedRow(film, null)), h.known.observationWatermark, h.known.observationEpoch)
        settle()
        assertEquals(0.25, card().progress)
        assertEquals(1, h.backend.hubCalls)
    }

    @Test
    fun aPushMarkedLibraryReloadsOnceWhenItsTabIsNextActivated() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.backend.hubs = listOf(hub("a"))
        val store = LibraryRecommendedStore(h.context(movies), backgroundScope)
        store.reload()
        settle()
        h.events.emit(LibraryChangeEvent(ServerId("s1"), setOf("movies"), itemsAdded = true))
        settle()
        assertEquals(1, h.backend.hubCalls, "an inactive tab never fetches on a push")
        store.setActive(true)
        settle()
        assertEquals(2, h.backend.hubCalls)
        store.setActive(false)
        store.setActive(true)
        settle()
        assertEquals(2, h.backend.hubCalls, "the reload credited the push")
    }

    @Test
    fun aFailedActivationReloadLeavesTheLibraryStale() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.backend.hubs = listOf(hub("a"))
        val store = LibraryRecommendedStore(h.context(movies), backgroundScope)
        store.reload()
        settle()
        h.events.emit(LibraryChangeEvent(ServerId("s1"), setOf("movies"), itemsUpdated = true))
        settle()
        h.backend.hubsFailure = IllegalStateException("down")
        store.setActive(true)
        settle()
        assertTrue(store.isStale)
        h.backend.hubsFailure = null
        store.setActive(false)
        store.setActive(true)
        settle()
        assertFalse(store.isStale)
        assertEquals(3, h.backend.hubCalls)
    }

    @Test
    fun aLivePushSwapsItemsInPlaceWithoutClearing() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.backend.hubs = listOf(hub("a"))
        val store = LibraryRecommendedStore(h.context(movies), backgroundScope)
        store.setActive(true)
        store.reload()
        settle()
        h.backend.hubs = listOf(hub("a", "b"))
        val seen = mutableListOf<LoadState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { store.state.collect { seen += it.load } }
        h.events.emit(LibraryChangeEvent(ServerId("s1"), setOf("movies"), itemsAdded = true))
        runCurrent()
        advanceTimeBy(2.seconds)
        assertEquals(1, h.backend.hubCalls, "a burst is merged over 3 s")
        settle()
        assertEquals(2, h.backend.hubCalls)
        assertEquals(listOf("a", "b"), store.state.value.items.single().items.map { it.title })
        assertFalse(LoadState.LOADING in seen)
    }

    @Test
    fun aLivePushForADifferentLibraryOrAHiddenScreenDoesNothing() = runTest {
        val h = Harness(this, listOf(movies, shows)).start()
        h.backend.hubs = listOf(hub("a"))
        val store = LibraryRecommendedStore(h.context(movies), backgroundScope)
        store.setActive(true)
        store.reload()
        settle()
        h.events.emit(LibraryChangeEvent(ServerId("s1"), setOf("shows"), itemsAdded = true))
        settle()
        h.visible.value = false
        h.events.emit(LibraryChangeEvent(ServerId("s1"), setOf("movies"), itemsAdded = true))
        settle()
        assertEquals(1, h.backend.hubCalls)
        h.visible.value = true
        store.onSurfaceVisible()
        settle()
        assertEquals(2, h.backend.hubCalls, "the push dropped while hidden replays once visible")
    }

    /**
     * Back from a playlist, a collection or a title after a push: the tab asks for its content at once, the card it was
     * opened from still there meanwhile, and shows what changed once it comes.
     */
    @Test
    fun aTabAPushMarkedWhileCoveredRefreshesInPlaceAsSoonAsItIsBack() = runTest {
        val h = Harness(this, listOf(movies)).start()
        fun serve(id: String) {
            h.backend.hubs = listOf(hub(id))
            h.backend.pageItems = listOf(mediaItem(id))
            h.backend.collections = listOf(mediaItem(id))
            h.backend.playlists = listOf(playlist(id))
            h.backend.genres = listOf(LibraryGenre(id, id))
        }
        serve("old")
        val screen = h.screen()
        settle()
        val recommended = screen.recommended()!!.state
        val browse = screen.browse()!!.state
        val collections = screen.collections()!!.state
        val playlists = screen.playlists()!!.state
        val genres = screen.genres()!!.state
        val tabs = mapOf(
            LibraryTab.RECOMMENDED to (recommended.map { it.load to it.items.flatMap { hub -> hub.items.map { card -> card.title } } } to { h.backend.hubCalls }),
            LibraryTab.BROWSE to (browse.map { it.load to it.cards.toSortedTitles() } to { h.backend.queries.size }),
            LibraryTab.COLLECTIONS to (collections.map { it.load to it.cards.toSortedTitles() } to { h.backend.collectionRequests.size }),
            LibraryTab.PLAYLISTS to (playlists.map { it.load to it.cards.toSortedTitles() } to { h.backend.playlistRequests.size }),
            LibraryTab.GENRES to (genres.map { it.load to it.items.map { genre -> genre.title } } to { h.backend.genreCalls }),
        )
        for ((tab, shown) in tabs) {
            val (state, requests) = shown
            serve("old")
            screen.selectTab(tab)
            settle()
            h.visible.value = false
            serve("new")
            h.events.emit(LibraryChangeEvent(ServerId("s1"), emptySet(), itemsUpdated = true))
            settle()
            val asked = requests()
            val seen = mutableListOf<Pair<LoadState, List<String>>>()
            val watch = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { state.collect { seen += it } }
            val gate = CompletableDeferred<Unit>()
            h.backend.gate = gate

            h.visible.value = true
            runCurrent()
            assertEquals(asked + 1, requests(), "$tab asks as it comes back")
            assertEquals(setOf(LoadState.CONTENT to listOf("old")), seen.toSet(), "$tab keeps its card meanwhile")

            h.backend.gate = null
            gate.complete(Unit)
            runCurrent()
            assertEquals(LoadState.CONTENT to listOf("new"), seen.last(), "$tab")
            assertTrue(seen.all { it.first == LoadState.CONTENT }, "$tab emptied on the way")
            h.visible.value = false
            runCurrent()
            h.visible.value = true
            settle()
            assertEquals(asked + 1, requests(), "$tab took the push in once")
            watch.cancel()
        }
    }

    private fun Map<Int, MediaCardUi>.toSortedTitles() = entries.sortedBy { it.key }.map { it.value.title }

    /** A push while the tab shows, the screen covered and back before its pass: the return's refresh takes it in alone. */
    @Test
    fun aPassOwedFromBeforeTheTabWasCoveredIsNotRunAgainAfterItsReturn() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.backend.hubs = listOf(hub("a"))
        val store = LibraryRecommendedStore(h.context(movies), backgroundScope)
        store.setActive(true)
        store.reload()
        settle()
        h.events.emit(LibraryChangeEvent(ServerId("s1"), setOf("movies"), itemsAdded = true))
        runCurrent()
        h.visible.value = false
        advanceTimeBy(1.seconds)
        h.visible.value = true
        store.onSurfaceVisible()
        runCurrent()
        assertEquals(2, h.backend.hubCalls)
        settle()
        assertEquals(2, h.backend.hubCalls)
    }

    /** What failed before the tab was covered doesn't outlive a refresh on its return: the tab loads from the start. */
    @Test
    fun aTabWithAFailureLoadsFromTheStartAsItComesBackAfterAPush() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.backend.collections = (0 until 37).map { mediaItem("c$it") }
        val store = LibraryCollectionsStore(h.context(movies), backgroundScope)
        store.setActive(true)
        store.reload()
        settle()
        suspend fun comeBack() {
            h.visible.value = false
            h.events.emit(LibraryChangeEvent(ServerId("s1"), setOf("movies"), itemsUpdated = true))
            settle()
            h.backend.collectionsFailure = null
            h.visible.value = true
            store.onSurfaceVisible()
            assertEquals(LoadState.LOADING, store.state.value.load)
            settle()
        }
        h.backend.collectionsFailure = IllegalStateException("down")
        store.ensureIndexLoaded(36)
        settle()
        assertNotNull(store.state.value.pageError)
        h.backend.collections = h.backend.collections.take(36)
        comeBack()
        assertEquals(36, store.state.value.total)
        assertNull(store.state.value.pageError, "the page that failed is gone from the server")

        h.backend.collectionsFailure = IllegalStateException("down")
        store.reload()
        settle()
        assertEquals(LoadState.ERROR, store.state.value.load)
        comeBack()
        assertEquals(LoadState.CONTENT, store.state.value.load)
    }

    @Test
    fun aPushLandingMidFetchKeepsTheLibraryStale() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.backend.hubs = listOf(hub("a"))
        h.backend.gate = CompletableDeferred()
        val store = LibraryRecommendedStore(h.context(movies), backgroundScope)
        store.reload()
        runCurrent()
        h.events.emit(LibraryChangeEvent(ServerId("s1"), setOf("movies"), itemsAdded = true))
        runCurrent()
        h.backend.gate!!.complete(Unit)
        settle()
        assertEquals(LoadState.CONTENT, store.state.value.load)
        assertTrue(store.isStale)
    }

    @Test
    fun recommendedPutsContinueWatchingFirstAndDropsEmptyHubs() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.backend.hubs = listOf(hub("a"), MediaHub("empty", "Empty", "movie", emptyList()), MediaHub("cw", "Continue Watching", "movie", listOf(mediaItem("c")), identifier = "continueWatching"))
        val store = LibraryRecommendedStore(h.context(movies), backgroundScope)
        store.reload()
        settle()
        assertEquals(listOf(true, false), store.state.value.items.map { it.continueWatching })
    }

    @Test
    fun aDeletionEvictsTheItemAndWhatItHeldAndOnlyALocalOneReloads() = runTest {
        val h = Harness(this, listOf(shows)).start()
        val show = mediaItem("show", MediaKind.SHOW)
        val episode = mediaItem("ep", MediaKind.EPISODE).copy(parentId = "season", grandparentId = "show")
        val other = mediaItem("other", MediaKind.SHOW)
        h.backend.hubs = listOf(MediaHub("recent", "Recent", "show", listOf(show, other)), MediaHub("eps", "Episodes", "episode", listOf(episode)))
        val store = LibraryRecommendedStore(h.context(shows), backgroundScope)
        store.reload()
        settle()

        h.deletions.emit(DeletionEvent("ep", ServerId("s1"), listOf("season", "show"), MediaKind.EPISODE, origin = DeletionOrigin.SERVER_PUSH))
        settle()
        assertEquals(listOf(listOf("show", "other")), store.state.value.items.map { hub -> hub.items.map { it.title } }, "an episode's show stays")
        assertEquals(1, h.backend.hubCalls, "a pushed deletion leaves the refetch to the library change")

        h.backend.hubs = listOf(MediaHub("recent", "Recent", "show", listOf(other)))
        h.deletions.emit(DeletionEvent("show", ServerId("s1"), emptyList(), MediaKind.SHOW))
        settle()
        assertEquals(listOf(listOf("other")), store.state.value.items.map { hub -> hub.items.map { it.title } })
        assertEquals(2, h.backend.hubCalls, "a deletion made here reloads")
    }

    @Test
    fun aContinueWatchingRemovalDropsTheCardAndReloads() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.backend.hubs = listOf(MediaHub("cw", "Continue Watching", "movie", listOf(mediaItem("c"), mediaItem("d")), identifier = "continueWatching"), hub("c"))
        val store = LibraryRecommendedStore(h.context(movies), backgroundScope)
        store.reload()
        settle()
        val seen = mutableListOf<List<String>>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { store.state.collect { state -> seen += state.items.first().items.map { it.title } } }
        h.backend.gate = CompletableDeferred()
        h.watchStates.emit(WatchStateEvent("c", ServerId("s1"), WatchStateChangeType.REMOVED_FROM_CONTINUE_WATCHING, emptyList()))
        runCurrent()
        assertEquals(listOf("d"), seen.last(), "the card leaves the row at once")
        assertEquals(listOf("c"), store.state.value.items.last().items.map { it.title }, "other rows keep it")
        h.backend.hubs = listOf(MediaHub("cw", "Continue Watching", "movie", listOf(mediaItem("d")), identifier = "continueWatching"))
        h.backend.gate!!.complete(Unit)
        settle()
        assertEquals(2, h.backend.hubCalls)
        assertEquals(1, store.state.value.items.size)
    }

    @Test
    fun collectionsAndPlaylistsReloadOnlyOnTheirOwnChange() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.backend.collections = listOf(mediaItem("c1"))
        h.backend.playlists = listOf(playlist("p1"))
        val collections = LibraryCollectionsStore(h.context(movies), backgroundScope)
        val playlists = LibraryPlaylistsStore(h.context(movies), backgroundScope)
        collections.reload()
        playlists.reload()
        settle()
        h.backend.collections = listOf(mediaItem("c1"), mediaItem("c2"))
        h.backend.playlists = listOf(playlist("p1"), playlist("p2"))

        h.refreshes.emit(LibraryRefreshType.COLLECTIONS)
        settle()
        assertEquals(2, collections.state.value.total)
        assertEquals(1, playlists.state.value.total)

        h.refreshes.emit(LibraryRefreshType.PLAYLISTS)
        settle()
        assertEquals(2, playlists.state.value.total)
    }

    @Test
    fun aReloadShowsTheSpinnerButAFailedLivePassKeepsWhatShowsSilently() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.backend.hubs = listOf(hub("a"))
        val store = LibraryRecommendedStore(h.context(movies), backgroundScope)
        store.setActive(true)
        store.reload()
        settle()
        assertEquals(LoadState.CONTENT, store.state.value.load)
        store.reload()
        assertEquals(LoadState.LOADING, store.state.value.load, "a normal reload clears to the spinner")
        assertTrue(store.state.value.items.isEmpty())
        settle()
        h.backend.hubsFailure = IllegalStateException("down")
        h.events.emit(LibraryChangeEvent(ServerId("s1"), setOf("movies"), itemsAdded = true))
        settle()
        assertEquals(3, h.backend.hubCalls, "the live pass ran")
        assertEquals(LoadState.CONTENT, store.state.value.load)
        assertEquals(listOf("a"), store.state.value.items.single().items.map { it.title })
        assertNull(store.state.value.error)
        assertTrue(h.errors.isEmpty())
    }

    @Test
    fun aWatchChangeToAShownItemOrItsChildRefreshesButProgressAndOtherItemsDoNot() = runTest {
        val h = Harness(this, listOf(shows)).start()
        val show = mediaItem("show", MediaKind.SHOW)
        h.backend.hubs = listOf(MediaHub("recent", "Recent", "show", listOf(show)))
        val store = LibraryRecommendedStore(h.context(shows), backgroundScope)
        store.reload()
        settle()
        h.watchStates.emit(WatchStateEvent("ep", ServerId("s1"), WatchStateChangeType.PROGRESS_UPDATE, listOf("season", "show"), viewOffset = 10_000))
        h.watchStates.emit(WatchStateEvent("elsewhere", ServerId("s1"), WatchStateChangeType.WATCHED, emptyList()))
        settle()
        assertEquals(1, h.backend.hubCalls)

        h.backend.hubs = listOf(MediaHub("recent", "Recent", "show", listOf(show.copy(viewCount = 1))))
        h.watchStates.emit(WatchStateEvent("ep", ServerId("s1"), WatchStateChangeType.WATCHED, listOf("season", "show")))
        settle()
        assertEquals(2, h.backend.hubCalls)
        assertEquals(1, store.item(show.globalKey)?.viewCount)

        h.deletions.emit(DeletionEvent("show", ServerId("s1"), emptyList(), MediaKind.SHOW, isDownloadOnly = true))
        settle()
        assertNotNull(store.item(show.globalKey), "a deleted download leaves the server's item")
        assertEquals(2, h.backend.hubCalls)
    }

    @Test
    fun aLivePushRefetchesAShownGridInPlaceButAFailedOneReloadsFully() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.backend.collectionsFailure = IllegalStateException("down")
        val store = LibraryCollectionsStore(h.context(movies), backgroundScope)
        store.setActive(true)
        store.reload()
        settle()
        assertEquals(LoadState.ERROR, store.state.value.load)
        val seen = mutableListOf<LoadState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { store.state.collect { seen += it.load } }

        h.backend.collectionsFailure = null
        h.backend.collections = listOf(mediaItem("c1"))
        h.events.emit(LibraryChangeEvent(ServerId("s1"), setOf("movies"), itemsAdded = true))
        settle()
        assertTrue(LoadState.LOADING in seen, "an error takes the clearing reload")
        assertEquals(LoadState.CONTENT, store.state.value.load)

        seen.clear()
        h.backend.collections = listOf(mediaItem("c0"), mediaItem("c1"))
        h.events.emit(LibraryChangeEvent(ServerId("s1"), setOf("movies"), itemsAdded = true))
        settle()
        assertFalse(LoadState.LOADING in seen, "a shown grid never clears")
        assertEquals(Triple("movies", 0, 1), h.backend.collectionRequests.last(), "the loaded span is refetched")
        assertEquals(2, store.state.value.total)
    }

    @Test
    fun collectionsPageBy36WithinTheLibraryAndGoSquareOnlyWhenAllMusic() = runTest {
        val plexMusic = lib("music", MediaKind.ARTIST, backend = BackendKind.PLEX)
        val h = Harness(this, listOf(plexMusic, movies)).start()
        h.backend.collections = listOf(mediaItem("c", MediaKind.COLLECTION, backend = BackendKind.PLEX))
        val music = LibraryCollectionsStore(h.context(plexMusic), backgroundScope)
        music.reload()
        settle()
        assertEquals(Triple("music", 0, 36), h.backend.collectionRequests.single())
        assertEquals(CardShape.SQUARE, music.state.value.shape, "a Plex collection of a music library is music")

        val album = mediaItem("al", MediaKind.ALBUM).copy(subtype = "album")
        h.backend.collections = listOf(album, mediaItem("v", MediaKind.COLLECTION))
        val video = LibraryCollectionsStore(h.context(movies), backgroundScope)
        video.reload()
        settle()
        assertEquals(CardShape.POSTER, video.state.value.shape, "one video collection keeps the posters")
        h.backend.collections = listOf(album)
        video.reload()
        settle()
        assertEquals(CardShape.SQUARE, video.state.value.shape)
    }

    @Test
    fun playlistsPageBy200AsAudioInAMusicLibraryElseVideo() = runTest {
        val music = lib("music", MediaKind.ARTIST)
        val h = Harness(this, listOf(music, movies)).start()
        h.backend.playlists = listOf(playlist("p1"), playlist("p2", "audio"))
        val audio = LibraryPlaylistsStore(h.context(music), backgroundScope)
        val video = LibraryPlaylistsStore(h.context(movies), backgroundScope)
        audio.reload()
        settle()
        video.reload()
        settle()
        assertEquals(listOf<Pair<String, Int?>>("audio" to 200, "video" to 200), h.backend.playlistRequests)
        assertEquals(CardShape.SQUARE, audio.state.value.shape)
        assertEquals(CardShape.SQUARE, audio.state.value.card(0)?.shape)
        assertEquals(CardShape.POSTER, video.state.value.shape)
    }

    @Test
    fun theSharedLibrarysPlaylistsTabListsThePlaylistsSharedWithTheUser() = runTest {
        val h = Harness(this, listOf(shared, movies)).start()
        h.backend.playlists = listOf(playlist("own"))
        h.backend.sharedPlaylists = listOf(playlist("films"), playlist("songs", "audio"))
        val sharedTab = LibraryPlaylistsStore(h.context(shared), backgroundScope)
        val moviesTab = LibraryPlaylistsStore(h.context(movies), backgroundScope)
        sharedTab.reload()
        moviesTab.reload()
        settle()

        assertEquals(listOf("films", "songs"), sharedTab.state.value.cards.values.map { it.title })
        assertEquals(listOf<Pair<Int?, Int?>>(0 to 200), h.backend.sharedPlaylistRequests)
        assertEquals(listOf("own"), moviesTab.state.value.cards.values.map { it.title })
    }

    @Test
    fun aMusicLibrarysPlaylistsTabListsOnlyAudioPlaylistsAsSquares() = runTest {
        val music = lib("music", MediaKind.ARTIST)
        val h = Harness(this, listOf(music, movies)).start()
        h.backend.playlists = listOf(playlist("films"), playlist("songs", "audio"))
        val musicTab = LibraryPlaylistsStore(h.context(music), backgroundScope)
        val moviesTab = LibraryPlaylistsStore(h.context(movies), backgroundScope)
        musicTab.reload()
        moviesTab.reload()
        settle()

        assertEquals(listOf("songs"), musicTab.state.value.cards.values.map { it.title })
        assertEquals(CardShape.SQUARE, musicTab.state.value.shape)
        assertEquals(listOf("films"), moviesTab.state.value.cards.values.map { it.title })
        assertEquals(CardShape.POSTER, moviesTab.state.value.shape)
    }

    @Test
    fun aMusicLibrarysPlaylistOpensTheMusicPlaylistPageAndAVideoLibrarysThePlaylistScreen() = runTest {
        val music = lib("music", MediaKind.ARTIST)
        val h = Harness(this, listOf(music, movies)).start()
        val songs = playlist("songs", "audio")
        val films = playlist("films")
        h.backend.playlists = listOf(films, songs)
        h.prefs.setTab(music.globalKey, "playlists")
        h.prefs.setTab(movies.globalKey, "playlists")
        h.prefs.setSelectedLibraryKey(music.globalKey)
        val screen = h.screen()
        settle()
        screen.playlists()
        settle()
        screen.open(songs.globalKey)
        screen.selectLibrary(movies.globalKey)
        settle()
        screen.playlists()
        settle()
        screen.open(films.globalKey)
        assertEquals(listOf(Route.MusicPlaylist("s1", "songs"), Route.PlaylistDetail(ServerId("s1"), "films")), h.routes)
    }

    private fun playlist(id: String, type: String = "video") = MediaPlaylist(id = id, backend = BackendKind.JELLYFIN, title = id, playlistType = type, serverId = "s1")
}

class LibraryBrowseStoreTest {
    private suspend fun TestScope.browse(h: Harness, library: MediaLibrary = movies, client: MediaBackend = h.backend): LibraryBrowseStore =
        LibraryBrowseStore(h.context(library, client), backgroundScope, h.prefs, canGroupByFolders = true).also {
            it.reload()
            settle()
        }

    /** A Plex server whose sections hold [total] titles and whose alphabet has [letters] letters, or fails. */
    private class PlexAlphabet {
        var letters = 6
        var total = 100
        var fails = false
        val asked = mutableListOf<HttpRequestData>()
        val client = testPlexClient({ request ->
            val path = request.url.encodedPath
            val params = request.url.parameters
            when {
                path.endsWith("/firstCharacter") -> {
                    asked += request
                    if (fails) {
                        jsonResponse("{}", status = 500)
                    } else {
                        val dirs = (0 until letters).joinToString(",") { """{"key":"${'A' + it}","title":"${'A' + it}","size":1}""" }
                        jsonResponse("""{"MediaContainer":{"Directory":[$dirs]}}""")
                    }
                }
                path.endsWith("/all") && params["includeMeta"] == null -> {
                    val start = params["X-Plex-Container-Start"]?.toInt() ?: 0
                    val size = params["X-Plex-Container-Size"]?.toInt() ?: total
                    val rows = (start until minOf(total, start + size)).joinToString(",") { """{"ratingKey":"r$it","type":"movie","title":"Movie $it"}""" }
                    jsonResponse("""{"MediaContainer":{"totalSize":$total,"Metadata":[$rows]}}""")
                }
                else -> jsonResponse("""{"MediaContainer":{}}""")
            }
        })
    }

    @Test
    fun aPlexAlphabetAsksWithTheFiltersAndCollectionsAndShowsFromSixLettersAndEightyTitles() = runTest {
        val h = Harness(this, listOf(movies)).start()
        val plex = PlexAlphabet()
        val section = lib("1", backend = BackendKind.PLEX)
        val store = browse(h, section, plex.client)
        assertEquals(6, store.state.value.alphaLetters.size)
        assertEquals("/library/sections/1/firstCharacter", plex.asked.single().url.encodedPath)
        assertEquals("1", plex.asked.single().url.parameters["includeCollections"])

        store.applyFilters(listOf(LibraryFilter("genre", listOf("7"))))
        settle()
        assertEquals("7", plex.asked.last().url.parameters["genre"], "the alphabet follows the filters")
        assertEquals("1", plex.asked.last().url.parameters["includeCollections"])

        plex.letters = 5
        store.reload()
        settle()
        assertTrue(store.state.value.alphaLetters.isEmpty(), "five letters hide the bar")

        plex.letters = 6
        plex.total = 79
        store.reload()
        settle()
        assertTrue(store.state.value.alphaLetters.isEmpty(), "79 titles hide the bar")
    }

    @Test
    fun aPlexAlphabetShowsOnlyForATitleSortAndHidesForFoldersAndAFailure() = runTest {
        val h = Harness(this, listOf(movies)).start()
        val plex = PlexAlphabet()
        val section = lib("1", backend = BackendKind.PLEX)
        h.prefs.setSort(section.globalKey, "addedAt", descending = true)
        val store = browse(h, section, plex.client)
        assertTrue(store.state.value.alphaLetters.isEmpty(), "date added has no bar")
        assertTrue(plex.asked.isEmpty(), "nor asks for its letters")

        h.prefs.setSort(section.globalKey, "titleSort", descending = true)
        store.reload()
        settle()
        assertEquals(6, store.state.value.alphaLetters.size, "title descending keeps it")

        store.setGrouping(BrowseGrouping.FOLDERS)
        settle()
        assertTrue(store.state.value.alphaLetters.isEmpty(), "folders have no bar")

        store.setGrouping(BrowseGrouping.ALL)
        plex.fails = true
        settle()
        store.reload()
        settle()
        assertEquals(LoadState.CONTENT, store.state.value.load, "the items still load")
        assertTrue(store.state.value.alphaLetters.isEmpty(), "a failed alphabet hides the bar")
    }

    @Test
    fun aPlexAlphabetAsksForTheGroupingsTypeAndASharedLibraryHasNone() = runTest {
        val h = Harness(this, listOf(movies)).start()
        val plex = PlexAlphabet()
        val section = lib("2", MediaKind.SHOW, backend = BackendKind.PLEX)
        val store = browse(h, section, plex.client)
        store.setGrouping(BrowseGrouping.SHOWS)
        settle()
        assertEquals("2", plex.asked.last().url.parameters["type"])

        val asked = plex.asked.size
        store.setGrouping(BrowseGrouping.EPISODES)
        settle()
        assertEquals(asked, plex.asked.size, "episodes have no bar to ask letters for")
        val sharedSection = lib("shared", backend = BackendKind.PLEX, shared = true)
        val sharedStore = browse(h, sharedSection, plex.client)
        assertEquals(asked, plex.asked.size, "shared content asks for no alphabet")
        assertTrue(sharedStore.state.value.alphaLetters.isEmpty())
    }

    @Test
    fun aWatchChangeFetchesTheLoadedItemsItTouchesAgainButNotProgressOrContinueWatching() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.backend.pageItems = (1..5).map { mediaItem("m$it") }
        h.backend.items = { id -> mediaItem(id).copy(title = "$id fresh") }
        val store = browse(h)
        h.watchStates.emit(WatchStateEvent("m1", ServerId("s1"), WatchStateChangeType.PROGRESS_UPDATE, emptyList()))
        h.watchStates.emit(WatchStateEvent("m1", ServerId("s1"), WatchStateChangeType.REMOVED_FROM_CONTINUE_WATCHING, emptyList()))
        h.watchStates.emit(WatchStateEvent("m1", ServerId("s2"), WatchStateChangeType.WATCHED, emptyList()))
        h.watchStates.emit(WatchStateEvent("m2", ServerId("s1"), WatchStateChangeType.WATCHED, emptyList()))
        h.watchStates.emit(WatchStateEvent("child", ServerId("s1"), WatchStateChangeType.UNWATCHED, listOf("m4")))
        settle()
        assertEquals(listOf("fetchItem:m2", "fetchItem:m4"), h.backend.calls.filter { it.startsWith("fetchItem") })
        val titles = (0 until 5).map { store.state.value.cards[it]?.title }
        assertEquals(listOf("m1", "m2 fresh", "m3", "m4 fresh", "m5"), titles)
    }

    @Test
    fun aCardShowsAndKeepsTheProgressMadeSinceItsPageWasReadUntilAReloadBringsNewer() = runTest {
        val h = Harness(this, listOf(movies)).start()
        val film = mediaItem("film").copy(durationMs = 100_000)
        h.backend.pageItems = listOf(film)
        val store = browse(h)
        fun card() = store.state.value.cards.getValue(0)

        h.marks.notifyProgress(film, viewOffset = 25_000, isNowWatched = false, serverAcknowledged = true)
        settle()
        assertEquals(0.25, card().progress)
        assertEquals(25_000, store.item(card().id)?.viewOffsetMs)

        // Another screen reads the title: the overlay leaves its say to that answer.
        h.known.recordObservations(listOf(ObservedRow(film, null)), h.known.observationWatermark, h.known.observationEpoch)
        settle()
        assertEquals(0.25, card().progress)

        // Watched on from another app since.
        h.marks.notifyProgress(film, viewOffset = 50_000, isNowWatched = false, serverAcknowledged = true)
        h.backend.pageItems = listOf(film.copy(viewOffsetMs = 75_000))
        settle()
        store.reload()
        settle()
        assertEquals(0.75, card().progress)
    }

    @Test
    fun aPageOnItsWayWhileATitleIsPlayedLandsWithTheProgress() = runTest {
        val h = Harness(this, listOf(movies)).start()
        val film = mediaItem("film").copy(durationMs = 100_000)
        h.backend.pageItems = listOf(film)
        val gate = CompletableDeferred<Unit>()
        h.backend.gate = gate
        val store = browse(h)
        h.marks.notifyProgress(film, viewOffset = 25_000, isNowWatched = false, serverAcknowledged = true)
        settle()
        // Continue Watching reads the title before the older page lands.
        h.known.recordObservations(listOf(ObservedRow(film, null)), h.known.observationWatermark, h.known.observationEpoch)
        settle()

        gate.complete(Unit)
        settle()

        val card = store.state.value.cards.getValue(0)
        assertEquals(0.25, card.progress)
        assertEquals(25_000, store.item(card.id)?.viewOffsetMs)
    }

    @Test
    fun `a watch refresh landing after a sort change does not put its title in another titles place`() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.backend.pageItems = (1..3).map { mediaItem("m$it") }
        val gate = CompletableDeferred<Unit>()
        h.backend.items = { id -> gate.await(); mediaItem(id).copy(title = "$id fresh") }
        val store = browse(h)
        h.watchStates.emit(WatchStateEvent("m1", ServerId("s1"), WatchStateChangeType.WATCHED, emptyList()))
        settle()
        h.backend.pageItems = h.backend.pageItems.reversed()
        store.applySort(MediaSort("SortName", "Title"), descending = true)
        settle()
        gate.complete(Unit)
        settle()
        val titles = (0 until 3).map { store.state.value.cards[it]?.title }
        assertEquals(listOf("m3", "m2", "m1"), titles)
    }

    @Test
    fun aServerDeletionRemovesTheItemAndCountsDownItsParentWhileADownloadDeletionChangesNothing() = runTest {
        val h = Harness(this, listOf(shows)).start()
        h.backend.pageItems = listOf("a" to 3, "b" to 2, "c" to 5, "d" to 1).map { (id, leaves) -> mediaItem(id, MediaKind.SHOW).copy(leafCount = leaves) }
        val store = browse(h, shows)
        fun ids() = (0 until store.state.value.total).map { store.state.value.cards[it]?.let { card -> store.item(card.id) } }.map { it?.id to it?.leafCount }

        h.deletions.emit(DeletionEvent("b", ServerId("s1"), emptyList(), MediaKind.SHOW, isDownloadOnly = true))
        h.deletions.emit(DeletionEvent("b", ServerId("s2"), emptyList(), MediaKind.SHOW))
        settle()
        assertEquals(listOf<Pair<String?, Int?>>("a" to 3, "b" to 2, "c" to 5, "d" to 1), ids())

        h.deletions.emit(DeletionEvent("b", ServerId("s1"), emptyList(), MediaKind.SHOW, leafCount = 2, origin = DeletionOrigin.SERVER_PUSH))
        settle()
        assertEquals(listOf<Pair<String?, Int?>>("a" to 3, "c" to 5, "d" to 1), ids(), "later items move down")

        val left = mutableMapOf("c" to 4, "a" to 0)
        h.backend.items = { id -> mediaItem(id, MediaKind.SHOW).copy(leafCount = left.getValue(id)) }
        h.deletions.emit(DeletionEvent("ep", ServerId("s1"), listOf("season", "c"), MediaKind.EPISODE, origin = DeletionOrigin.SERVER_PUSH))
        settle()
        assertEquals(listOf<Pair<String?, Int?>>("a" to 3, "c" to 4, "d" to 1), ids())

        h.deletions.emit(DeletionEvent("season", ServerId("s1"), listOf("a"), MediaKind.SEASON, leafCount = 4, origin = DeletionOrigin.SERVER_PUSH))
        settle()
        assertEquals(listOf<Pair<String?, Int?>>("c" to 4, "d" to 1), ids(), "a parent left with no episodes goes")
        assertEquals(2, store.state.value.total)
    }

    @Test
    fun aDeletedShowTakesItsEpisodesOutOfTheGrid() = runTest {
        val h = Harness(this, listOf(shows)).start()
        fun episode(id: String, show: String) = mediaItem(id, MediaKind.EPISODE).copy(parentId = "$show-1", grandparentId = show)
        h.backend.pageItems = listOf(episode("a1", "a"), episode("b1", "b"), episode("a2", "a"), episode("b2", "b"))
        val store = browse(h, shows)

        h.deletions.emit(DeletionEvent("a", ServerId("s1"), emptyList(), MediaKind.UNKNOWN, origin = DeletionOrigin.SERVER_PUSH))
        settle()

        assertEquals(listOf("b1", "b2"), (0 until store.state.value.total).map { store.item(store.state.value.cards.getValue(it).id)?.id })
    }

    @Test
    fun deletingAnEpisodeHereCountsItsShowDownOnce() = runTest {
        val h = Harness(this, listOf(shows)).start()
        h.backend.pageItems = listOf(mediaItem("a", MediaKind.SHOW).copy(leafCount = 2))
        val store = browse(h, shows)
        val episode = mediaItem("ep", MediaKind.EPISODE).copy(parentId = "season", grandparentId = "a")

        fun leaves() = store.item(store.state.value.cards.getValue(0).id)?.leafCount

        h.removals.remove(episode, RemovedFrom.Server) { true }
        settle()
        assertEquals(1, leaves(), "at once")

        // Deleting the watched one leaves an unwatched show: the server knows.
        h.backend.items = { mediaItem("a", MediaKind.SHOW).copy(leafCount = 1, viewedLeafCount = 0) }
        h.deletionNotifier.notifyDeletedItem(episode)
        settle()
        assertEquals(1, leaves())
        assertEquals(false, store.item(store.state.value.cards.getValue(0).id)?.isWatched)
    }

    @Test
    fun aFolderRowShowsAWatchedMarkMadeAnywhere() = runTest {
        val h = Harness(this, listOf(movies)).start()
        val item = mediaItem("a")
        h.backend.rootFolders = listOf(item)
        val store = browse(h)
        store.setGrouping(BrowseGrouping.FOLDERS)
        settle()
        store.setActive(true)
        h.marks.notifyWatched(item, true)
        settle()
        assertEquals(true, store.folders!!.state.rows.single().watched)
    }

    @Test
    fun aMarkMakesOnlyTheFolderRowItChangedAnew() = runTest {
        val h = Harness(this, listOf(movies)).start()
        val items = listOf(mediaItem("a"), mediaItem("b"))
        h.backend.rootFolders = items
        val store = browse(h)
        store.setGrouping(BrowseGrouping.FOLDERS)
        settle()
        store.setActive(true)
        val before = store.folders!!.state.rows

        h.marks.notifyWatched(items[0], true)
        settle()

        val after = store.folders!!.state.rows
        assertEquals(listOf(true, false), after.map { it.watched })
        assertSame(before[1], after[1])
    }

    @Test
    fun marksMadeOutOfViewReachTheFolderRowsAsTheyShowAgain() = runTest {
        val h = Harness(this, listOf(movies)).start()
        val item = mediaItem("a")
        h.backend.rootFolders = listOf(item)
        val store = browse(h)
        store.setGrouping(BrowseGrouping.FOLDERS)
        settle()
        store.setActive(true)
        h.visible.value = false
        h.marks.notifyWatched(item, true, serverAcknowledged = true)
        settle()
        h.known.recordObservations(listOf(ObservedRow(item, null)), h.known.observationWatermark, h.known.observationEpoch)
        settle()
        assertEquals(false, store.folders!!.state.rows.single().watched, "nothing is made anew under the player")

        h.visible.value = true
        store.onSurfaceVisible()
        assertEquals(true, store.folders!!.state.rows.single().watched)
        assertEquals(true, store.state.value.folders!!.rows.single().watched)
    }

    @Test
    fun aFolderRowFollowsTheCardsRuleForTheWatchedMark() = runTest {
        val h = Harness(this, listOf(movies)).start()
        val watched = mediaItem("seen").copy(viewCount = 1)
        h.backend.rootFolders = listOf(watched, watched.copy(id = "again", viewOffsetMs = 60_000, durationMs = 600_000), mediaItem("song", MediaKind.TRACK).copy(viewCount = 1))
        val store = browse(h)
        store.setGrouping(BrowseGrouping.FOLDERS)
        settle()
        fun marks() = store.folders!!.state.rows.map { it.watched }
        assertEquals(listOf(true, false, false), marks())

        h.options = CardOptions(showWatchedIndicators = false)
        store.refreshCards()
        assertEquals(listOf(false, false, false), marks())
    }

    @Test
    fun aLibraryWhoseServerReconnectedLoadsFromItsNewClient() = runTest {
        val h = Harness(this, listOf(movies)).start()
        var client: MediaBackend? = null
        val context = h.context(movies)
        val store = LibraryBrowseStore(LibraryTabContext(context.library, { client }, context.libraries, context.libraryEvents), backgroundScope, h.prefs, canGroupByFolders = false)
        store.reload()
        settle()
        assertEquals(LoadState.ERROR, store.state.value.load)
        h.backend.pageItems = listOf(mediaItem("a"))
        client = h.backend
        store.reload()
        settle()
        assertEquals(LoadState.CONTENT, store.state.value.load)
    }

    @Test
    fun theRestoredSortRidesOnTheFirstPageRequest() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.backend.pageItems = (1..5).map { mediaItem("m$it") }
        h.prefs.setSort(movies.globalKey, "DateCreated", descending = true)
        val store = browse(h)
        assertEquals(1, h.backend.queries.size)
        assertEquals("DateCreated", h.backend.queries.single().sort?.field)
        assertEquals(LibrarySortDirection.DESCENDING, h.backend.queries.single().sort?.direction)
        assertEquals(LoadState.CONTENT, store.state.value.load)
        assertEquals(5, store.state.value.total)
    }

    @Test
    fun aSavedSortTheLibraryNoLongerOffersIsDropped() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.prefs.setSort(movies.globalKey, "Gone", descending = true)
        val store = browse(h)
        assertNull(store.state.value.sort)
        assertNull(h.backend.queries.single().sort)
    }

    @Test
    fun aSortChangeAfterAFailedLoadClearsTheStaleError() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.backend.pageFailure = IllegalStateException("down")
        val store = browse(h)
        assertEquals(LoadState.ERROR, store.state.value.load)
        h.backend.pageFailure = null
        store.applySort(MediaSort("SortName", "Title"), descending = false)
        settle()
        assertEquals(LoadState.EMPTY, store.state.value.load)
        assertNull(store.state.value.error)
        assertEquals("SortName", h.prefs.sort(movies.globalKey)?.field)
    }

    @Test
    fun browseChoicesMadeAsAnotherProfileBecomesActiveStayTheScreensProfiles() = runTest {
        val h = Harness(this, listOf(movies)).start()
        val identity = ProfileIdentity(h.data)
        identity.setActiveProfileId("profile-a")
        val store = LibraryBrowseStore(h.context(movies), backgroundScope, h.prefs, canGroupByFolders = false, profileId = "profile-a")
        store.reload()
        settle()
        identity.setActiveProfileId("profile-b")

        store.applySort(MediaSort("SortName", "Title"), descending = true)
        store.applyFilters(listOf(LibraryFilter("genre", listOf("g1"))))
        settle()

        assertNull(h.prefs.sort(movies.globalKey))
        assertEquals(emptyList(), h.prefs.filters(movies.globalKey, legacyGlobalFallback = false))
        identity.setActiveProfileId("profile-a")
        assertEquals("SortName", h.prefs.sort(movies.globalKey)?.field)
        assertEquals(listOf("genre"), h.prefs.filters(movies.globalKey, legacyGlobalFallback = false).map { it.field })
    }

    @Test
    fun clearingTheSortRemovesItsSavedValue() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.prefs.setSort(movies.globalKey, "SortName")
        val store = browse(h)
        store.applySort(null, descending = false)
        settle()
        assertNull(h.prefs.sort(movies.globalKey))
        assertNull(h.backend.queries.last().sort)
    }

    private fun LibraryBrowseStore.pick(name: String) = pickSort(state.value.sortMenu.rows.indexOfFirst { it.name == name })

    /**
     * The sort menu picks a field from the unsorted state in its own direction (Date Added newest first), while a sort
     * is set in the direction in effect; the directions turn the field shown; Clear forgets the pick.
     */
    @Test
    fun theSortMenuPicksAFieldInItsOwnDirectionThenKeepsTheDirection() = runTest {
        val title = MediaSort("SortName", "Title", unsortedDirection = "asc")
        val dateAdded = MediaSort("DateCreated", "Date Added", defaultDirection = "desc")
        val h = Harness(this, listOf(movies)).start()
        h.backend.sorts = listOf(title, dateAdded)
        val store = browse(h)
        fun library() = store.state.value.sort to store.state.value.sortDescending

        store.pick("DateCreated")
        settle()
        assertEquals(dateAdded to true, library(), "Date Added from the unsorted state: newest first")
        assertEquals(LibrarySortDirection.DESCENDING, h.backend.queries.last().sort?.direction)

        store.pick("SortName")
        settle()
        assertEquals(title to true, library(), "Title keeps the direction in effect")

        store.pick(SortMenu.ASCENDING)
        settle()
        assertEquals(title to false, library(), "Ascending turns the field shown")

        store.pick("DateCreated")
        settle()
        assertEquals(dateAdded to false, library(), "Date Added keeps ascending")
        assertEquals(LibrarySortDirection.ASCENDING, h.backend.queries.last().sort?.direction)

        val queries = h.backend.queries.size
        store.pick("DateCreated")
        store.pick(SortMenu.ASCENDING)
        settle()
        assertEquals(queries, h.backend.queries.size, "the field and direction shown picked again change nothing")

        store.pick(SortMenu.CLEAR)
        settle()
        assertEquals(null to false, library(), "Clear")
        assertNull(h.prefs.sort(movies.globalKey))
        store.pick("DateCreated")
        settle()
        assertEquals(dateAdded to true, library(), "cleared, Date Added newest first again")
    }

    @Test
    fun withNothingSavedTheServersOwnOrderIsShownAndADirectionTurnsIt() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.backend.sorts = listOf(MediaSort("SortName", "Title", unsortedDirection = "asc"), MediaSort("DateCreated", "Date Added", defaultDirection = "desc"))
        val store = browse(h)
        assertNull(store.state.value.sort, "nothing saved")
        assertEquals("SortName", store.state.value.sortMenu.shown?.key)
        assertFalse(store.state.value.sortMenu.shownDescending)

        store.pick(SortMenu.DESCENDING)
        settle()
        assertEquals("SortName", store.state.value.sort?.key)
        assertTrue(store.state.value.sortMenu.shownDescending)
        assertEquals(LibrarySortDirection.DESCENDING, h.backend.queries.last().sort?.direction)
    }

    @Test
    fun anUnknownServerOrderChecksNoSortAndADirectionSortsByTheFirstField() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.backend.sorts = listOf(MediaSort("SortName", "Title"), MediaSort("DateCreated", "Date Added", defaultDirection = "desc"))
        val store = browse(h)
        val menu = store.state.value.sortMenu
        assertNull(menu.shown)
        assertEquals(listOf(SortMenu.ASCENDING, SortMenu.DESCENDING, "SortName", "DateCreated"), menu.rows.map { it.name })
        assertTrue(menu.rows.none { it.selected })

        store.pick(SortMenu.DESCENDING)
        settle()
        assertEquals("SortName" to true, store.state.value.sort?.key to store.state.value.sortDescending)
    }

    @Test
    fun mixedLibraryAllGroupingAppliesItsExplicitRootKinds() = runTest {
        val mixed = lib("mixed", MediaKind.UNKNOWN).copy(defaultBrowseKinds = listOf(MediaKind.MOVIE, MediaKind.SHOW))
        val h = Harness(this, listOf(mixed)).start()
        browse(h, mixed)
        assertEquals(listOf(MediaKind.MOVIE, MediaKind.SHOW), h.backend.queries.single().includeKinds)
    }

    @Test
    fun aSharedLibraryOnAllListsVideoOnly() = runTest {
        val h = Harness(this, listOf(shared)).start()
        browse(h, shared)
        assertEquals(listOf(LibraryFilter("type", listOf("1", "2", "3", "4"))), h.backend.queries.single().filters)
    }

    @Test
    fun groupingPersistsAndQueriesItsType() = runTest {
        val h = Harness(this, listOf(shows)).start()
        val store = browse(h, shows)
        store.setGrouping(BrowseGrouping.EPISODES)
        settle()
        assertEquals("episodes", h.prefs.grouping(shows.globalKey))
        assertEquals(MediaKind.EPISODE, h.backend.queries.last().kind)
    }

    @Test
    fun aRootListingThatFailsMidWaySaysSoAndALaterOneKeepsTheFoldersShown() = runTest {
        val h = Harness(this, listOf(movies)).start()
        val (a, b) = listOf(mediaItem("a", MediaKind.FOLDER), mediaItem("b", MediaKind.FOLDER))
        h.backend.rootPages = listOf(listOf(a), null)
        val store = browse(h)
        store.setGrouping(BrowseGrouping.FOLDERS)
        settle()
        assertEquals(LoadState.ERROR, store.folders!!.state.load, "part of the folders is not all of them")
        assertTrue(store.folders!!.state.rows.isEmpty())

        h.backend.rootPages = listOf(listOf(a), listOf(b))
        store.reload()
        settle()
        val tree = store.folders!!
        assertEquals(listOf("a", "b"), tree.state.rows.map { it.title })

        h.backend.rootPages = listOf(listOf(a), null)
        assertFalse(tree.loadRoot())
        assertEquals(listOf("a", "b"), tree.state.rows.map { it.title }, "a refresh that failed half way")
    }

    @Test
    fun aFolderThatFailsMidListingDropsItsPagesAndSaysSo() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.backend.rootFolders = listOf(mediaItem("dir", MediaKind.FOLDER))
        h.backend.folderPages = listOf(listOf(mediaItem("a")), null)
        val store = browse(h)
        store.setGrouping(BrowseGrouping.FOLDERS)
        settle()
        val tree = assertNotNull(store.folders)
        tree.toggle(tree.state.rows.single().id)
        settle()
        assertEquals(listOf("dir"), tree.state.rows.map { it.title }, "the partial page is gone")
        assertFalse(tree.state.rows.single().expanded)
        assertEquals(1, h.errors.size)
    }

    @Test
    fun aFoldersSeasonsAndEpisodesAreTitledByTheirOwnTitlesNotTheShows() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.backend.rootFolders = listOf(mediaItem("dir", MediaKind.FOLDER))
        val season = mediaItem("s1", MediaKind.SEASON).copy(title = "Season 1", parentTitle = "Maestro Show", grandparentTitle = "Maestro Show")
        val episode = mediaItem("e1", MediaKind.EPISODE).copy(title = "Pilot", grandparentTitle = "Maestro Show", parentIndex = 1, index = 1)
        h.backend.folderPages = listOf(listOf(season, episode))
        val store = browse(h)
        store.setGrouping(BrowseGrouping.FOLDERS)
        settle()
        val tree = assertNotNull(store.folders)
        tree.toggle(tree.state.rows.single().id)
        settle()
        assertEquals(listOf("dir", "Season 1", "Pilot"), tree.state.rows.map { it.title })
        assertEquals(listOf(null, null, "S1 E1"), tree.state.rows.map { it.subtitle }, "no subtitle repeats its title")
    }

    @Test
    fun deletingAnItemInAnExpandedFolderFetchesThatFolderAgain() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.backend.rootFolders = listOf(mediaItem("dir", MediaKind.FOLDER))
        h.backend.folderPages = listOf(listOf(mediaItem("a"), mediaItem("b")))
        val store = browse(h)
        store.setGrouping(BrowseGrouping.FOLDERS)
        settle()
        val tree = assertNotNull(store.folders)
        tree.toggle(tree.state.rows.single().id)
        settle()
        assertEquals(listOf("dir", "a", "b"), tree.state.rows.map { it.title })

        h.backend.folderPages = listOf(listOf(mediaItem("b")))
        h.deletions.emit(DeletionEvent("a", ServerId("s1"), listOf("dir"), MediaKind.MOVIE))
        settle()
        assertEquals(listOf("dir", "b"), tree.state.rows.map { it.title })
        assertTrue(tree.state.rows.first().expanded)
    }

    /** The folders after a push while covered load from the start: an opened folder's kept children would stay old. */
    @Test
    fun foldersLoadFromTheStartAsBrowseComesBackAfterAPush() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.backend.rootFolders = listOf(mediaItem("dir", MediaKind.FOLDER))
        h.backend.folderPages = listOf(listOf(mediaItem("old")))
        val store = browse(h)
        store.setActive(true)
        store.setGrouping(BrowseGrouping.FOLDERS)
        settle()
        store.folders!!.toggle(store.folders!!.state.rows.single().id)
        settle()
        fun titles() = store.state.value.folders?.rows?.map { it.title }
        assertEquals(listOf("dir", "old"), titles())

        h.visible.value = false
        h.backend.folderPages = listOf(listOf(mediaItem("new")))
        h.events.emit(LibraryChangeEvent(ServerId("s1"), setOf("movies"), itemsUpdated = true))
        settle()
        h.visible.value = true
        store.onSurfaceVisible()
        assertEquals(LoadState.LOADING, store.state.value.load)
        settle()
        store.folders!!.toggle(store.folders!!.state.rows.single().id)
        settle()
        assertEquals(listOf("dir", "new"), titles())
        assertFalse(store.isStale)
    }

    @Test
    fun theFilterOptionsLoadAgainAsBrowseComesBackAfterAPush() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.backend.pageItems = listOf(mediaItem("m"))
        h.backend.filters = LibraryFilterResult(listOf(MediaFilter("genre", "Genre")), emptyMap())
        val store = browse(h)
        store.setActive(true)
        h.visible.value = false
        h.backend.filters = LibraryFilterResult(listOf(MediaFilter("genre", "Genre"), MediaFilter("tag", "Tag")), emptyMap())
        h.events.emit(LibraryChangeEvent(ServerId("s1"), setOf("movies"), itemsUpdated = true))
        settle()
        h.visible.value = true
        store.onSurfaceVisible()
        assertEquals(listOf("Genre"), store.state.value.filters.map { it.title }, "the chips stay as they are meanwhile")
        settle()
        assertEquals(listOf("Genre", "Tag"), store.state.value.filters.map { it.title })
    }

    @Test
    fun filtersCommitOnceOnlyWhenChangedAndForTheirLibrary() = runTest {
        val h = Harness(this, listOf(movies)).start()
        val store = browse(h)
        val genre = listOf(LibraryFilter("genre", listOf("7")))
        store.applyFilters(genre, libraryKey = shows.globalKey)
        store.applyFilters(emptyList())
        settle()
        assertEquals(1, h.backend.queries.size)
        store.applyFilters(genre)
        settle()
        assertEquals(genre, h.prefs.filters(movies.globalKey))
        assertEquals(genre, h.backend.queries.last().filters)
        assertEquals(1, store.state.value.filterCount)
    }

    @Test
    fun jellyfinLettersFilterByNamePrefixAndTheActiveLetterClearsIt() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.backend.pageItems = (1..100).map { mediaItem("m$it") }
        val store = browse(h)
        store.setLayout(columns = 5, visibleRows = 4)
        assertEquals(27, store.state.value.alphaLetters.size)
        assertNull(store.selectLetter("M"))
        settle()
        assertEquals("M", h.backend.queries.last().nameStartsWith)
        assertEquals("M", store.state.value.filterLetter)
        store.selectLetter("M")
        settle()
        assertNull(h.backend.queries.last().nameStartsWith)
    }

    /** Emby's letters come from the server: the grid's first page shows with them, and a filter keeps the old ones until its own come. */
    @Test
    fun embyLettersShowWithTheirPageAndAFilterKeepsTheOldOnesUntilTheNewCome() = runTest {
        val h = Harness(this, listOf(movies)).start()
        var gate = CompletableDeferred<Unit>()
        var prefixes = """[{"Name":"Z"},{"Name":"А"},{"Name":"Б"}]"""
        val rows = (1..100).joinToString(",") { """{"Id":"m$it","Type":"Movie","Name":"Movie $it"}""" }
        val server = JellyfinTestServer(handler = { request ->
            when {
                request.path == "/Items/Prefixes" -> {
                    gate.await()
                    FakeResponse(body = prefixes)
                }
                request.path == "/Items" && "StartIndex" in request.query -> FakeResponse(body = """{"Items":[$rows],"TotalRecordCount":100}""")
                else -> FakeResponse()
            }
        })
        val emby = JellyfinClient(
            connection = server.connection(MediaBrowserDialect.EMBY),
            http = server.http,
            identity = JellyfinDeviceIdentity("Plezy", "Test", "1", "dev-1"),
            cache = JellyfinApiCache(server.store, JellyfinCacheResolver(server.store, { emptyList() }, { emptyList() })),
            scope = backgroundScope,
            favorites = h.data.liveTvFavorites,
        )
        val store = LibraryBrowseStore(h.context(lib("movies", backend = BackendKind.EMBY, server = "machine-1"), emby), backgroundScope, h.prefs, canGroupByFolders = true)
        val seen = mutableListOf<Pair<Int, List<String>>>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { store.state.collect { seen += it.cards.size to it.alphaLetters } }
        store.setLayout(columns = 5, visibleRows = 4)
        store.reload()
        // Time stands still while the letters are held: a moved clock would time their request out.
        runCurrent()
        assertEquals(1, server.requests.count { it.path == "/Items" && "StartIndex" in it.query }, "the first page came")
        assertTrue(store.state.value.load == LoadState.LOADING && seen.all { (cards, _) -> cards == 0 }, "the first page waits for its letters: $seen")
        gate.complete(Unit)
        settle()
        assertEquals(listOf("Z", "А", "Б"), store.state.value.alphaLetters)
        assertTrue(seen.none { (cards, letters) -> cards > 0 && letters.isEmpty() }, "no page without its letters: $seen")

        gate = CompletableDeferred()
        prefixes = """[{"Name":"Б"}]"""
        seen.clear()
        store.applyFilters(listOf(LibraryFilter("genre", listOf("Drama"))))
        runCurrent()
        assertEquals(2, server.requests.count { it.path == "/Items" && "StartIndex" in it.query }, "the filtered page came")
        assertTrue(seen.all { (_, letters) -> letters == listOf("Z", "А", "Б") }, "the old letters stay meanwhile: $seen")
        gate.complete(Unit)
        settle()
        assertEquals(listOf("Б"), store.state.value.alphaLetters)
        // The old grid shows on with its letters until the reload clears it; every page after has the new ones.
        val reloaded = seen.dropWhile { (cards, _) -> cards > 0 }.filter { (cards, _) -> cards > 0 }
        assertTrue(reloaded.isNotEmpty() && reloaded.all { (_, letters) -> letters == listOf("Б") }, "the new page with the new letters: $seen")
    }

    /** Episodes and seasons show their show's name while a letter would match their own: no bar for them. */
    @Test
    fun episodesAndSeasonsHaveNoAlphabetBar() = runTest {
        val h = Harness(this, listOf(shows)).start()
        h.backend.pageItems = (1..100).map { mediaItem("e$it", MediaKind.EPISODE) }
        val store = browse(h, shows)
        store.setLayout(columns = 5, visibleRows = 4)
        assertEquals(27, store.state.value.alphaLetters.size, "the shows have the bar")
        store.setGrouping(BrowseGrouping.EPISODES)
        settle()
        assertTrue(store.state.value.alphaLetters.isEmpty())
        store.setGrouping(BrowseGrouping.SEASONS)
        settle()
        assertTrue(store.state.value.alphaLetters.isEmpty())
    }

    /** The letter filtering the list shows over the grid ('Starting with M'), and its Clear lists everything again. */
    @Test
    fun aJellyfinLetterFilterNamesItsLetterAndClearsFromOverTheGrid() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.backend.pageItems = (1..100).map { mediaItem("m$it") }
        val store = browse(h)
        store.setLayout(columns = 5, visibleRows = 4)
        assertNull(store.state.value.filterLetter)
        store.selectLetter("M")
        settle()
        assertEquals("M", store.state.value.filterLetter)
        store.clearLetter()
        settle()
        assertNull(h.backend.queries.last().nameStartsWith)
        assertNull(store.state.value.filterLetter)
        assertEquals(27, store.state.value.alphaLetters.size, "the bar stays")
    }

    /** Jellyfin and Emby mark the letter filtering the list: each state names it once, with its empty result and clear. */
    @Test
    fun aFilteringLetterItsEmptyResultAndItsClearAgreeInEachState() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.backend.pageItems = (1..100).map { mediaItem("m$it") }
        val store = browse(h)
        store.setLayout(columns = 5, visibleRows = 4)
        val seen = mutableListOf<BrowseUiState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { store.state.collect { seen += it } }
        store.selectLetter("#")
        settle()
        assertEquals("#", store.state.value.emptyLetter)
        store.selectLetter("M")
        settle()
        assertEquals("M", store.state.value.filterLetter)
        store.clearLetter()
        settle()
        assertNull(store.state.value.filterLetter)
        for (state in seen) {
            if (state.load == LoadState.EMPTY && state.alphaLetters.isNotEmpty()) assertNotNull(state.filterLetter, "an empty result names its letter")
            if (state.load == LoadState.CONTENT) assertNull(state.emptyLetter)
        }
        assertTrue(seen.any { it.load == LoadState.EMPTY && it.filterLetter == "#" })
        assertNull(store.scrollLetter.value, "only Plex marks a scroll letter")
    }

    @Test
    fun aJellyfinLetterWithNoTitlesKeepsTheBarAndNamesTheLetter() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.backend.pageItems = (1..100).map { mediaItem("m$it") }
        val store = browse(h)
        store.setLayout(columns = 2, visibleRows = 3)
        assertEquals(27, store.state.value.alphaLetters.size, "phones have the bar too")
        assertNull(store.state.value.emptyLetter)
        store.selectLetter("#")
        settle()
        assertEquals(LoadState.EMPTY, store.state.value.load)
        assertEquals(27, store.state.value.alphaLetters.size)
        assertEquals("#", store.state.value.emptyLetter)
        store.selectLetter("#")
        settle()
        assertEquals(LoadState.CONTENT, store.state.value.load)
        assertEquals(100, store.state.value.total)
        assertNull(store.state.value.emptyLetter)
    }

    @Test
    fun aMissingOwnerShowsAnErrorWithoutQueryingAnotherServer() = runTest {
        val h = Harness(this, listOf(movies)).start()
        val store = LibraryBrowseStore(h.context(movies).let { LibraryTabContext(it.library, { null }, it.libraries, it.libraryEvents) }, backgroundScope, h.prefs, canGroupByFolders = false)
        store.reload()
        settle()
        assertEquals(LoadState.ERROR, store.state.value.load)
        assertTrue(h.backend.queries.isEmpty())
    }

    /** A drag begun while a live refresh fetched keeps the user's place: the anchor jump stands down. */
    @Test
    fun aLiveRefreshKeepsTheAnchorStillUnlessADragBeganWhileItFetched() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.backend.pageItems = (1..100).map { mediaItem("m$it") }
        val store = browse(h)
        store.setActive(true)
        store.visibleRange(first = 10, count = 10)
        settle()
        val jumps = mutableListOf<Int>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { store.jumps.collect { jumps += it } }

        suspend fun push(drag: Boolean) {
            h.backend.pageItems = listOf(mediaItem("new${h.backend.queries.size}")) + h.backend.pageItems
            val gate = CompletableDeferred<Unit>()
            h.backend.gate = gate
            val asked = h.backend.queries.size
            h.events.emit(LibraryChangeEvent(ServerId("s1"), setOf("movies"), itemsAdded = true))
            settle()
            assertTrue(h.backend.queries.size > asked, "the refresh is fetching")
            if (drag) {
                store.setScrolling(true)
                store.setScrolling(false)
            }
            h.backend.gate = null
            gate.complete(Unit)
            settle()
        }

        push(drag = false)
        assertEquals(listOf(11), jumps, "the first visible item moved down one and is kept in view")
        push(drag = true)
        assertEquals(listOf(11), jumps, "a drag in the meantime owns the scroll position")
    }

    @Test
    fun aPlexLibraryWaitsForFiltersAndSortsBeforeItsFirstPage() = runTest {
        val h = Harness(this, listOf(movies)).start()
        val plex = lib("p", backend = BackendKind.PLEX)
        h.backend.pageItems = emptyList()
        browse(h, plex)
        assertEquals(1, h.backend.queries.size)
        assertEquals(listOf<String?>("movie"), h.backend.sortTypes)
    }

    /** A live refresh far down refetches at most 600 items centred on the first visible one. */
    @Test
    fun aLiveRefreshRefetchesAt600ItemsCentredOnTheFirstVisible() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.backend.pageItems = (0 until 2000).map { mediaItem("m$it") }
        val store = browse(h)
        store.setActive(true)
        store.visibleRange(1500, 12)
        settle()
        assertTrue(store.state.value.cards.keys.any { it < 100 } && 1500 in store.state.value.cards)
        val before = h.backend.queries.size
        h.backend.pageItems = listOf(mediaItem("new")) + h.backend.pageItems
        h.events.emit(LibraryChangeEvent(ServerId("s1"), setOf("movies"), itemsAdded = true))
        settle()
        val refetched = h.backend.queries.drop(before)
        assertTrue(refetched.isNotEmpty())
        assertTrue(refetched.all { it.offset in 1200 until 1800 }, "$refetched")
        assertTrue(store.state.value.cards.keys.all { it in 1200 until 1801 }, "the span far from the anchor is dropped")
        assertEquals("m1500", store.state.value.cards[1501]?.let { store.item(it.id) }?.id)
    }

    @Test
    fun aPlexLibrarysFirstPageWaitsForItsFiltersAndCarriesTheRestoredSort() = runTest {
        val plex = lib("p", backend = BackendKind.PLEX)
        val h = Harness(this, listOf(plex)).start()
        h.prefs.setSort(plex.globalKey, "DateCreated", descending = true)
        val gate = CompletableDeferred<Unit>()
        h.backend.filtersGate = gate
        val store = LibraryBrowseStore(h.context(plex), backgroundScope, h.prefs, canGroupByFolders = false)
        store.reload()
        settle()
        assertTrue(h.backend.queries.isEmpty(), "no page before the filters land")
        gate.complete(Unit)
        settle()
        assertEquals("DateCreated", h.backend.queries.single().sort?.field)
    }

    /**
     * Jellyfin's filter fields load beside the items: the options show whole (the Filters chip with them) before the
     * fields land, a reload keeps showing them, and a failure keeps the Filters chip, whose sheet says so with Retry.
     */
    @Test
    fun aJellyfinLibrarysFirstPageSkipsTheFiltersWhoseFailureOffersRetry() = runTest {
        val h = Harness(this, listOf(movies)).start()
        val genre = MediaFilter("genre", "Genre")
        h.backend.pageItems = listOf(mediaItem("m1"))
        h.backend.filters = LibraryFilterResult(listOf(genre), emptyMap())
        val gate = CompletableDeferred<Unit>()
        h.backend.filtersGate = gate
        val store = LibraryBrowseStore(h.context(movies), backgroundScope, h.prefs, canGroupByFolders = false)
        store.reload()
        settle()
        assertEquals(1, h.backend.queries.size)
        assertEquals(LoadState.CONTENT, store.state.value.load)
        assertTrue(store.state.value.filters.isEmpty())
        assertTrue(store.state.value.optionsLoaded && store.state.value.showsFilters, "the options show whole while the fields load")
        gate.complete(Unit)
        settle()
        assertEquals(listOf(genre), store.state.value.filters)

        h.backend.filtersGate = null
        h.backend.filtersFailure = IllegalStateException("down")
        store.reload()
        assertTrue(store.state.value.optionsLoaded && store.state.value.showsFilters, "a reload hid the options")
        settle()
        assertTrue(store.state.value.filtersFailed && store.state.value.showsFilters, "the sheet says the fields failed")
        assertTrue(store.state.value.filters.isEmpty())
        assertEquals(LoadState.CONTENT, store.state.value.load)
        assertNull(store.state.value.error)
        assertTrue(h.errors.isEmpty())

        h.backend.filtersFailure = null
        store.retryFilters()
        assertTrue(store.state.value.filtersPending && !store.state.value.filtersFailed, "Retry shows the fields loading at once")
        settle()
        assertEquals(listOf(genre), store.state.value.filters)
        assertFalse(store.state.value.filtersFailed)
    }

    @Test
    fun aBrowsePageFailingAfterTheFirstShowsItsErrorWaitsForRetryAndFillsOnRetry() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.backend.pageItems = (0 until 3000).map { mediaItem("m$it") }
        val store = LibraryBrowseStore(h.context(movies), backgroundScope, h.prefs, canGroupByFolders = false)
        store.reload()
        settle()
        assertEquals(LoadState.CONTENT, store.state.value.load)
        assertNull(store.state.value.pageError)

        h.backend.pageFailure = IllegalStateException("down")
        store.ensureIndexLoaded(2500)
        settle()
        val asked = h.backend.queries.size
        assertNotNull(store.state.value.pageError)
        assertNull(store.state.value.card(2500))
        settle()
        assertEquals(asked, h.backend.queries.size, "a failed page waits for Retry")

        h.backend.pageFailure = null
        val gate = CompletableDeferred<Unit>()
        h.backend.gate = gate
        store.retryPage()
        runCurrent()
        assertTrue(store.state.value.pageRetrying, "Retry shows at once")
        assertNotNull(store.state.value.pageError, "the notice stays while asked again")
        gate.complete(Unit)
        settle()
        assertNull(store.state.value.pageError)
        assertFalse(store.state.value.pageRetrying)
        assertNotNull(store.state.value.card(2500))
    }

    @Test
    fun aCollectionsPageFailingAfterTheFirstShowsItsErrorAndRetryFillsIt() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.backend.collections = (0 until 100).map { mediaItem("c$it", MediaKind.COLLECTION) }
        val store = LibraryCollectionsStore(h.context(movies), backgroundScope)
        store.reload()
        settle()
        assertEquals(100, store.state.value.total)

        h.backend.collectionsFailure = IllegalStateException("down")
        store.ensureIndexLoaded(80)
        settle()
        val asked = h.backend.collectionRequests.size
        assertEquals(LoadState.CONTENT, store.state.value.load)
        assertNotNull(store.state.value.pageError)
        settle()
        assertEquals(asked, h.backend.collectionRequests.size, "a failed page waits for Retry")

        h.backend.collectionsFailure = null
        store.retryPage()
        settle()
        assertNull(store.state.value.pageError)
        assertNotNull(store.state.value.card(80))
    }

    @Test
    fun aMusicGroupingThatSortsAsAnotherTypeRefetchesSortsBeforeItsItemsAndDropsAMissingSort() = runTest {
        val music = lib("music", MediaKind.ARTIST)
        val h = Harness(this, listOf(music)).start()
        h.prefs.setSort(music.globalKey, "DateCreated", descending = true)
        val store = browse(h, music)
        assertEquals("DateCreated", store.state.value.sort?.key)
        h.backend.sorts = listOf(MediaSort("SortName", "Title"))
        store.setGrouping(BrowseGrouping.ALBUMS)
        settle()
        assertEquals(listOf<String?>(MediaKind.ARTIST.id, MediaKind.ALBUM.id), h.backend.sortTypes)
        assertEquals("albums", h.prefs.grouping(music.globalKey))
        val albums = h.backend.queries.last()
        assertEquals(MediaKind.ALBUM, albums.kind)
        assertNull(albums.sort, "the items never ask with a sort the albums' list lacks")
        assertNull(store.state.value.sort)
        assertFalse(store.state.value.sortDescending)

        store.applySort(h.backend.sorts.single(), descending = true)
        settle()
        store.setGrouping(BrowseGrouping.TRACKS)
        settle()
        assertEquals(MediaKind.TRACK.id, h.backend.sortTypes.last())
        assertEquals(MediaKind.TRACK, h.backend.queries.last().kind)
        assertEquals("SortName", h.backend.queries.last().sort?.field, "a sort the new list has stays")
        assertEquals(LibrarySortDirection.DESCENDING, h.backend.queries.last().sort?.direction)
    }

    @Test
    fun aSlowSortFetchOfAnEarlierGroupingNeverReplacesTheCurrentGroupingsSorts() = runTest {
        val music = lib("music", MediaKind.ARTIST)
        val h = Harness(this, listOf(music)).start()
        val store = browse(h, music)
        val albumSorts = listOf(MediaSort("AlbumOnly", "Album"))
        val trackSorts = listOf(MediaSort("TrackOnly", "Track"))
        h.backend.sortsByType[MediaKind.ALBUM.id] = albumSorts
        h.backend.sortsByType[MediaKind.TRACK.id] = trackSorts
        val albums = CompletableDeferred<Unit>()
        h.backend.sortGates[MediaKind.ALBUM.id] = albums
        store.setGrouping(BrowseGrouping.ALBUMS)
        settle()
        store.setGrouping(BrowseGrouping.TRACKS)
        settle()
        albums.complete(Unit)
        settle()
        assertEquals(BrowseGrouping.TRACKS, store.state.value.grouping)
        assertEquals(trackSorts, store.state.value.sorts)
        assertEquals(MediaKind.TRACK, h.backend.queries.last().kind)
    }

    /** A settings import that leaves this library's choices as they are keeps the grid, its letter and its pages. */
    @Test
    fun choicesReadAgainUnchangedKeepTheGridAsItIs() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.backend.pageItems = (1..100).map { mediaItem("m$it") }
        h.prefs.setSort(movies.globalKey, "DateCreated", descending = true)
        val store = browse(h)
        store.selectLetter("M")
        settle()
        val shown = store.state.value
        val asked = h.backend.queries.size

        // An empty file, the same choices again, another library's.
        store.readChoicesAgain()
        settle()
        h.prefs.setSort(movies.globalKey, "DateCreated", descending = true)
        store.readChoicesAgain()
        settle()
        h.prefs.setSort(shows.globalKey, "SortName")
        store.readChoicesAgain()
        settle()

        assertEquals("M", store.state.value.filterLetter)
        assertEquals(shown, store.state.value)
        assertEquals(asked, h.backend.queries.size)
    }

    /** Each choice changed on its own loads the grid by it, the shared filters of a library without its own too. */
    @Test
    fun eachStoredChoiceThatChangedLoadsTheGridByIt() = runTest {
        val h = Harness(this, listOf(shows)).start()
        val store = browse(h, shows)
        suspend fun queriesAfter(change: suspend () -> Unit): Int {
            val before = h.backend.queries.size
            change()
            store.readChoicesAgain()
            settle()
            return h.backend.queries.size - before
        }
        val year = listOf(LibraryFilter("year", listOf("2001")))

        assertEquals(1, queriesAfter { h.prefs.setFilters(year) }, "the shared filters")
        assertEquals(year, store.state.value.selectedFilters)
        assertEquals(1, queriesAfter { h.prefs.setSort(shows.globalKey, "DateCreated") }, "the sort")
        assertEquals(1, queriesAfter { h.prefs.setSort(shows.globalKey, "DateCreated", descending = true) }, "its direction")
        assertTrue(store.state.value.sortDescending)
        assertEquals(1, queriesAfter { h.prefs.setGrouping(shows.globalKey, "episodes") }, "the grouping")
        assertEquals(BrowseGrouping.EPISODES, store.state.value.grouping)
    }

    /** A sort picked while the grid still loads by imported choices keeps the imported filters. */
    @Test
    fun aSortPickedDuringTheLoadByImportedChoicesKeepsTheOthers() = runTest {
        val h = Harness(this, listOf(movies)).start()
        val store = browse(h)
        val year = listOf(LibraryFilter("year", listOf("2001")))
        val gate = CompletableDeferred<Unit>()
        h.backend.sortGates[MediaKind.MOVIE.id] = gate
        h.prefs.setFilters(year, movies.globalKey)
        store.readChoicesAgain()
        settle()
        store.applySort(h.backend.sorts[1], descending = true)
        settle()
        gate.complete(Unit)
        settle()

        val state = store.state.value
        assertEquals(Triple(year, "DateCreated", true), Triple(state.selectedFilters, state.sort?.key, state.sortDescending))
        assertEquals("DateCreated" to year, h.backend.queries.last().let { it.sort?.field to it.filters })
    }

    /** The sorts of a grouping picked before an import arrive after it: the imported choices stay. */
    @Test
    fun sortsOfAnEarlierGroupingArrivingAfterAnImportChangeNothing() = runTest {
        val music = lib("music", MediaKind.ARTIST)
        val h = Harness(this, listOf(music)).start()
        val trackSorts = listOf(MediaSort("TrackOnly", "Track"))
        h.backend.sortsByType[MediaKind.ALBUM.id] = listOf(MediaSort("AlbumOnly", "Album"))
        h.backend.sortsByType[MediaKind.TRACK.id] = trackSorts
        val store = browse(h, music)
        val albums = CompletableDeferred<Unit>()
        h.backend.sortGates[MediaKind.ALBUM.id] = albums
        store.setGrouping(BrowseGrouping.ALBUMS)
        settle()

        h.prefs.setGrouping(music.globalKey, "tracks")
        h.prefs.setSort(music.globalKey, "TrackOnly", descending = true)
        store.readChoicesAgain()
        settle()
        albums.complete(Unit)
        settle()

        val state = store.state.value
        assertEquals(Triple(BrowseGrouping.TRACKS, "TrackOnly", trackSorts), Triple(state.grouping, state.sort?.key, state.sorts))
        assertEquals(MediaKind.TRACK, h.backend.queries.last().kind)
        assertEquals("TrackOnly", h.backend.queries.last().sort?.field)
    }

    @Test
    fun pickingTheCurrentSortAgainCommitsNothing() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.prefs.setSort(movies.globalKey, "DateCreated", descending = true)
        val store = browse(h)
        store.applySort(h.backend.sorts[1], descending = true)
        settle()
        assertEquals(1, h.backend.queries.size)
        store.applySort(h.backend.sorts[1], descending = false)
        settle()
        assertEquals(2, h.backend.queries.size)
        assertEquals(LibrarySortDirection.ASCENDING, h.prefs.sort(movies.globalKey)?.direction)
    }

    @Test
    fun theFirstPageIsSizedFromTheMeasuredGrid() = runTest {
        val plex = lib("p", backend = BackendKind.PLEX)
        val h = Harness(this, listOf(movies, plex)).start()
        val plexStore = LibraryBrowseStore(h.context(plex), backgroundScope, h.prefs, canGroupByFolders = false)
        plexStore.setLayout(columns = 6, visibleRows = 5)
        plexStore.reload()
        settle()
        assertEquals(108, h.backend.queries.last().limit, "(5 + 1) rows of 6, three screens")
        val jellyfinStore = LibraryBrowseStore(h.context(movies), backgroundScope, h.prefs, canGroupByFolders = false)
        jellyfinStore.setLayout(columns = 7, visibleRows = 4)
        jellyfinStore.reload()
        settle()
        assertEquals(70, h.backend.queries.last().limit, "(4 + 1) rows of 7, two screens")
    }

    @Test
    fun aScrollPrefetchesAheadAtOnceAndBackfillsTheVisibleRangeWithHalfAPageOnceSettled() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.backend.pageItems = (0 until 1000).map { mediaItem("m$it") }
        val store = browse(h)
        val before = h.backend.queries.size
        store.visibleRange(first = 500, count = 10)
        runCurrent()
        assertEquals(listOf(510 to 72), h.backend.queries.drop(before).map { it.offset to it.limit }, "the page after the visible span")
        advanceTimeBy(199.milliseconds)
        runCurrent()
        assertEquals(before + 1, h.backend.queries.size, "nothing more until the scroll settles")
        advanceTimeBy(2.milliseconds)
        runCurrent()
        assertEquals(464 to 46, h.backend.queries.last().let { it.offset to it.limit }, "500 less 36, up to what the prefetch holds")
    }

    @Test
    fun aDeletionWhilePagesLoadAsksForTheVisibleOnesAgain() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.backend.pageItems = (0 until 1000).map { mediaItem("m$it") }
        val store = browse(h)
        val answer = CompletableDeferred<Unit>()
        h.backend.gate = answer
        store.visibleRange(first = 500, count = 10)
        settle()
        h.backend.pageItems = h.backend.pageItems.drop(1)
        h.deletions.emit(DeletionEvent("m0", ServerId("s1"), emptyList(), MediaKind.MOVIE))
        settle()
        answer.complete(Unit)
        settle()
        assertEquals((501..510).map { "m$it" }, (500 until 510).map { store.state.value.cards[it]?.title })
    }

    @Test
    fun aLivePassWaitsWhileTheUserScrollsAndRunsWithinFifteenSecondsOfStopping() = runTest {
        val h = Harness(this, listOf(movies)).start()
        h.backend.pageItems = (1..10).map { mediaItem("m$it") }
        val store = browse(h)
        store.setActive(true)
        val before = h.backend.queries.size
        store.setScrolling(true)
        h.events.emit(LibraryChangeEvent(ServerId("s1"), setOf("movies"), itemsAdded = true))
        advanceTimeBy(2.minutes)
        runCurrent()
        assertEquals(before, h.backend.queries.size, "no pass while the user scrolls")
        store.setScrolling(false)
        advanceTimeBy(15.seconds)
        runCurrent()
        assertTrue(h.backend.queries.size > before)
    }
}

/** Plex's alphabet jump bar: its firstCharacter request, when the bar shows, and the letter scrolling highlights. */
class PlexAlphaBarTest {
    private class Server(val total: Int, val letters: List<Pair<String, Int>>, val failLetters: Boolean = false) {
        val requests = mutableListOf<HttpRequestData>()
        val client = testPlexClient({ request ->
            requests += request
            val path = request.url.encodedPath
            when {
                path.endsWith("/firstCharacter") ->
                    if (failLetters) {
                        jsonResponse("down", 500)
                    } else {
                        jsonResponse("""{"MediaContainer":{"Directory":[${letters.joinToString(",") { (l, n) -> """{"key":"$l","title":"$l","size":$n}""" }}]}}""")
                    }
                path.endsWith("/sorts") -> jsonResponse("""{"MediaContainer":{"Directory":[{"key":"titleSort","title":"Title"},{"key":"addedAt","title":"Added"}]}}""")
                path.endsWith("/all") -> {
                    val start = request.url.parameters["X-Plex-Container-Start"]?.toInt() ?: 0
                    val size = request.url.parameters["X-Plex-Container-Size"]?.toInt() ?: total
                    val end = minOf(total, start + size)
                    val rows = (start until end).joinToString(",") { """{"ratingKey":"m$it","type":"movie","title":"M$it"}""" }
                    jsonResponse("""{"MediaContainer":{"size":${end - start},"totalSize":$total,"offset":$start,"Metadata":[$rows]}}""")
                }
                else -> jsonResponse("""{"MediaContainer":{"size":0}}""")
            }
        })
        val letterRequests get() = requests.filter { it.url.encodedPath.endsWith("/firstCharacter") }
    }

    private val sixLetters = listOf("A" to 30, "B" to 30, "C" to 30, "D" to 10, "E" to 5, "F" to 5)

    private suspend fun TestScope.browse(h: Harness, server: Server, library: MediaLibrary): LibraryBrowseStore {
        val context = h.context(library)
        val store = LibraryBrowseStore(
            LibraryTabContext(library, { server.client }, context.libraries, context.libraryEvents),
            backgroundScope,
            h.prefs,
            canGroupByFolders = false,
        )
        store.setLayout(columns = 5, visibleRows = 4)
        store.reload()
        settle()
        return store
    }

    @Test
    fun theLettersRequestCarriesTheFiltersCollectionsAndTheGroupingsType() = runTest {
        val plex = lib("p", backend = BackendKind.PLEX)
        val h = Harness(this, listOf(plex)).start()
        h.prefs.setFilters(listOf(LibraryFilter("genre", listOf("7"))), sectionId = plex.globalKey)
        val server = Server(total = 110, letters = sixLetters)
        val store = browse(h, server, plex)
        val request = server.letterRequests.single().url
        assertEquals("/library/sections/p/firstCharacter", request.encodedPath)
        assertEquals("7", request.parameters["genre"])
        assertEquals("1", request.parameters["includeCollections"])
        assertEquals("1", request.parameters["type"])
        assertEquals(listOf("A", "B", "C", "D", "E", "F"), store.state.value.alphaLetters)
        server.client.close()
    }

    @Test
    fun theBarNeedsSixLettersEightyItemsAndATitleSort() = runTest {
        val plex = lib("p", backend = BackendKind.PLEX)
        val h = Harness(this, listOf(plex)).start()
        assertTrue(browse(h, Server(total = 79, letters = sixLetters), plex).state.value.alphaLetters.isEmpty(), "fewer than 80 items")
        assertTrue(browse(h, Server(total = 110, letters = sixLetters.take(5)), plex).state.value.alphaLetters.isEmpty(), "fewer than 6 letters")
        assertEquals(6, browse(h, Server(total = 80, letters = sixLetters), plex).state.value.alphaLetters.size)
        h.prefs.setSort(plex.globalKey, "titleSort", descending = true)
        assertEquals(6, browse(h, Server(total = 110, letters = sixLetters), plex).state.value.alphaLetters.size, "a descending title sort keeps it")
        h.prefs.setSort(plex.globalKey, "addedAt")
        assertTrue(browse(h, Server(total = 110, letters = sixLetters), plex).state.value.alphaLetters.isEmpty(), "another sort hides it")
    }

    @Test
    fun aFailedLetterLoadHidesTheBarAndASharedLibraryAsksForNone() = runTest {
        val plex = lib("p", backend = BackendKind.PLEX)
        val h = Harness(this, listOf(plex)).start()
        val store = browse(h, Server(total = 110, letters = sixLetters, failLetters = true), plex)
        assertTrue(store.state.value.alphaLetters.isEmpty())
        assertEquals(LoadState.CONTENT, store.state.value.load)
        assertNull(store.state.value.error)

        val shared = lib("shared", backend = BackendKind.PLEX, shared = true)
        val server = Server(total = 110, letters = sixLetters)
        assertTrue(browse(h, server, shared).state.value.alphaLetters.isEmpty())
        assertTrue(server.letterRequests.isEmpty())
    }

    @Test
    fun theHighlightedLetterIsTheLastItemOfTheFirstVisibleRow() = runTest {
        val plex = lib("p", backend = BackendKind.PLEX)
        val h = Harness(this, listOf(plex)).start()
        val store = browse(h, Server(total = 110, letters = sixLetters), plex)
        store.visibleRange(first = 25, count = 20)
        assertEquals("A", store.scrollLetter.value, "item 29 is the last A")
        store.visibleRange(first = 26, count = 20)
        assertEquals("B", store.scrollLetter.value, "item 30 starts B")
        store.visibleRange(first = 95, count = 15)
        assertEquals("D", store.scrollLetter.value, "item 99 is the last D")
    }

    @Test
    fun crossingALetterLeavesTheGridStateAsItWas() = runTest {
        val plex = lib("p", backend = BackendKind.PLEX)
        val h = Harness(this, listOf(plex)).start()
        val store = browse(h, Server(total = 110, letters = sixLetters), plex)
        store.visibleRange(first = 25, count = 20)
        settle()
        val shown = store.state.value
        store.visibleRange(first = 26, count = 20)
        settle()
        assertEquals("B", store.scrollLetter.value)
        assertSame(shown, store.state.value)
    }

    @Test
    fun plexFilterValuesAskedOffTheMainThreadAreFetchedAndNamedOnIt() = runTest {
        val main = MainProbe(StandardTestDispatcher(testScheduler))
        MainSwitch.use(main)
        try {
            val h = Harness(this, listOf(movies)).start()
            var fetchedOnMain: Boolean? = null
            val client = testPlexClient({ request ->
                if (request.url.encodedPath == "/library/sections/1/genre") {
                    fetchedOnMain = main.running
                    jsonResponse("""{"MediaContainer":{"Directory":[{"key":"7","title":"Drama"}]}}""")
                } else {
                    jsonResponse("""{"MediaContainer":{}}""")
                }
            })
            val section = lib("1", backend = BackendKind.PLEX)
            val store = LibraryBrowseStore(h.context(section, client), backgroundScope, h.prefs, canGroupByFolders = false)
            val genre = MediaFilter("genre", "Genre", key = "/library/sections/1/genre")

            val values = withContext(Dispatchers.Default) { store.filterValues(genre) }

            assertEquals(listOf("Drama"), values.map { it.title })
            assertEquals(true, fetchedOnMain, "the fetch runs on the main thread")
            assertEquals("Drama", FilterValueNames.lookup("s1", section.globalKey, "genre", store.valueId(genre, values.single())))
        } finally {
            MainSwitch.reset()
        }
    }
}
