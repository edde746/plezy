package com.edde746.plezy.presentation.detail

import com.edde746.plezy.backend.FakeMediaBackend
import com.edde746.plezy.data.downloads.DownloadedMediaStatus
import com.edde746.plezy.backend.ItemWithOnDeck
import com.edde746.plezy.backend.MediaServerHttpErrorType
import com.edde746.plezy.backend.MediaServerHttpException
import com.edde746.plezy.backend.TranscodeQualityPreset
import com.edde746.plezy.format.formatDurationTextual
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.LibraryPage
import com.edde746.plezy.model.MediaHub
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.MediaVersion
import com.edde746.plezy.model.MediaRole
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.playback.session.PlayRequest
import com.edde746.plezy.presentation.browse.CardOptions
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.presentation.player.PlayerStates
import com.edde746.plezy.servers.DeletionNotifier
import com.edde746.plezy.servers.FakeOfflineWatchDownloads
import com.edde746.plezy.servers.FakeWatchClients
import com.edde746.plezy.servers.ToggleOfflineMode
import com.edde746.plezy.servers.WatchActions
import com.edde746.plezy.servers.WatchStateNotifier
import com.edde746.plezy.servers.WatchStateStore
import kotlinx.coroutines.CompletableDeferred
import com.edde746.plezy.app.WatchlistSource
import com.edde746.plezy.catalog.CatalogSourceId
import com.edde746.plezy.catalog.matching.LibraryWatchlistCandidates
import com.edde746.plezy.data.testData
import com.edde746.plezy.jellyfin.FakeResponse
import com.edde746.plezy.jellyfin.JellyfinApiCache
import com.edde746.plezy.jellyfin.JellyfinCacheResolver
import com.edde746.plezy.jellyfin.JellyfinClient
import com.edde746.plezy.jellyfin.JellyfinDeviceIdentity
import com.edde746.plezy.jellyfin.JellyfinTestServer
import com.edde746.plezy.model.MediaBrowserDialect
import com.edde746.plezy.presentation.trackers.DetailWatchlistStore
import io.ktor.client.request.HttpRequestData
import kotlinx.coroutines.async
import com.edde746.plezy.downloads.DownloadFeedback
import com.edde746.plezy.model.MediaRatingSource
import com.edde746.plezy.presentation.downloads.DownloadButtonIcon
import com.edde746.plezy.presentation.downloads.DownloadButtonSpec
import com.edde746.plezy.playback.queue.PlayQueueLaunch
import com.edde746.plezy.playback.queue.PlayQueueResult
import com.edde746.plezy.strings.T
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration
import com.edde746.plezy.plex.jsonResponse
import com.edde746.plezy.plex.testPlexClient
import com.edde746.plezy.servers.DeletionEvent
import com.edde746.plezy.servers.DeletionOrigin
import com.edde746.plezy.servers.ObservedRow
import com.edde746.plezy.servers.RemovalNotifier
import com.edde746.plezy.servers.RemovedFrom
import com.edde746.plezy.servers.watchActions
import kotlin.time.Duration.Companion.minutes

class MediaDetailStoreTest {
    private val serverId = ServerId("jf")

    private class Backend : FakeMediaBackend("jf", BackendKind.JELLYFIN) {
        var detail: suspend (String, ((MediaItem) -> Unit)?) -> ItemWithOnDeck = { _, _ -> ItemWithOnDeck(null, null) }
        var extrasOf: suspend (String) -> List<MediaItem> = { emptyList() }
        var relatedOf: suspend (String) -> List<MediaHub> = { emptyList() }
        override suspend fun fetchItemWithOnDeck(id: String, backgroundRefresh: Boolean, onItemReady: ((MediaItem) -> Unit)?) = detail(id, onItemReady)
        override suspend fun fetchExtras(id: String) = extrasOf(id)
        override suspend fun fetchRelatedHubs(id: String, count: Int) = relatedOf(id)

        init {
            // A refetch after a watch change finds nothing new unless a test scripts it.
            items = { null }
        }
    }

    private val backend = Backend()
    private var communityRatings: ((MediaItem, com.edde746.plezy.backend.MediaBackend) -> Flow<List<MediaRatingSource>>)? = null
    private var scoringTrackers = false
    private var downloads: DetailDownloads? = null
    private var previewTracks: (suspend (MediaItem, com.edde746.plezy.backend.MediaBackend, Boolean) -> TrackStatusUi?)? = null
    private var savedVersion: (suspend (MediaItem) -> Int?)? = null
    private var currentQuality: (suspend () -> TranscodeQualityPreset)? = null
    private var offlineSource: OfflineDetailSource? = null
    private val notifier = WatchStateNotifier()
    private val deletions = DeletionNotifier()
    private val removals = RemovalNotifier()

    /** The watch actions of the last store made, as the item menus mark items. */
    private lateinit var actions: WatchActions
    private val plays = mutableListOf<PlayRequest>()
    private val edits = MutableSharedFlow<com.edde746.plezy.presentation.metadata.EditedItem>(extraBufferCapacity = 4)
    private var pruneDistantSeasons = false
    /** The watch marks reach [backend]: false when its server isn't connected for them. */
    private var watchClientBound = true

    /** The downloads the watch marks of an offline detail go to. */
    private val downloaded = FakeOfflineWatchDownloads()

    /** The app is online while an offline detail shows. */
    private var appOnline = false

    /** The global key of the item playing now ([DetailDeps.playingKey]). */
    private val playing = MutableStateFlow<String?>(null)

    /** Waits for the last reports of the playbacks that ended ([DetailDeps.awaitPlaybackReports]). */
    private var awaitPlaybackReports: suspend () -> Unit = {}

    /** The server has a client: false for a Plex server that hasn't answered since the app started. */
    private var connected = true

    /** The client every server resolves to in place of [backend]. */
    private var otherClient: com.edde746.plezy.backend.MediaBackend? = null

    /** The server answers and the profile sees it ([DetailDeps.serverUsable]); a change says so on [serverChanges]. */
    private var serverUsable = true
    private val serverChanges = MutableSharedFlow<Unit>(extraBufferCapacity = 4)

    private fun item(id: String, kind: MediaKind, block: MediaItem.() -> MediaItem = { this }) =
        MediaItem(id = id, backend = BackendKind.JELLYFIN, kind = kind, title = id, serverId = "jf").block()

    private fun episodes(season: MediaItem, count: Int, watched: Int = 0) = (1..count).map { n ->
        item("${season.id}e$n", MediaKind.EPISODE) { copy(index = n, parentIndex = season.index, parentId = season.id, viewCount = if (n <= watched) 1 else 0) }
    }

    private fun TestScope.store(
        id: String,
        tv: Boolean = false,
        seasonId: String? = null,
        offline: Boolean = false,
        episodeId: String? = null,
        options: CardOptions = CardOptions(),
        seed: MediaItem? = null,
        extra: (DetailDeps) -> DetailDeps = { it },
    ): MediaDetailStore {
        val clients = FakeWatchClients().apply { if (watchClientBound) register(backend) }
        // An offline detail's session is offline too, unless a test says otherwise: its watch marks queue for the server.
        val offlineMode = ToggleOfflineMode(offline && !appOnline)
        val deps = DetailDeps(
            client = { otherClient ?: if (connected && it == serverId) backend else null },
            watchActions = watchActions(notifier, clients, offlineMode, downloads = downloaded, profileId = "p1").also { actions = it },
            watchState = WatchStateStore(notifier, backgroundScope),
            watchEvents = notifier.events,
            deletions = deletions.events,
            removals = removals.events,
            play = { plays += it },
            cardOptions = { options },
            tv = tv,
            communityRatings = communityRatings,
            scoringTrackers = { scoringTrackers },
            downloads = downloads,
            previewTracks = previewTracks,
            savedVersion = savedVersion,
            currentQuality = currentQuality,
            offline = offlineSource,
            edited = edits,
            pruneDistantSeasons = pruneDistantSeasons,
            playingKey = playing,
            awaitPlaybackReports = { awaitPlaybackReports() },
            serverUsable = { serverUsable },
            serverChanges = serverChanges,
        )
        val route = Route.MediaDetail(serverId, id, initialSeasonId = seasonId, initialEpisodeId = episodeId, offline = offline)
        return MediaDetailStore(seed?.let(route::seeded) ?: route, extra(deps), backgroundScope)
    }

    private val show = item("show", MediaKind.SHOW)
    private val s1 = item("s1", MediaKind.SEASON) { copy(index = 1, parentId = "show") }
    private val s2 = item("s2", MediaKind.SEASON) { copy(index = 2, parentId = "show") }

    private fun scriptShow(failSeason: String? = null, hold: Map<String, CompletableDeferred<Unit>> = emptyMap(), watched: Int = 0) {
        backend.detail = { _, _ -> ItemWithOnDeck(show, null) }
        backend.children = { listOf(s1, s2) }
        backend.childrenPage = { id, _, _ ->
            hold[id]?.await()
            if (id == failSeason) error("boom")
            val season = if (id == "s1") s1 else s2
            val rows = episodes(season, 3, watched)
            LibraryPage(rows, rows.size, 0)
        }
    }

    @Test
    fun `a failed season switch shows its error not the previous season episodes`() = runTest {
        scriptShow(failSeason = "s2")
        val store = store("show")
        runCurrent()
        assertEquals(listOf("s1e1", "s1e2", "s1e3"), store.state.value.episodes!!.rows.map { it.id })
        store.selectSeason(1)
        runCurrent()
        val episodes = store.state.value.episodes!!
        assertEquals(SectionLoad.ERROR, episodes.load)
        assertTrue(episodes.rows.isEmpty())
    }

    @Test
    fun `a jellyfin show with one season lists its episodes directly and two seasons show tabs`() = runTest {
        scriptShow()
        backend.children = { listOf(s1) }
        val single = store("show")
        runCurrent()
        assertTrue(single.state.value.seasons.isEmpty())
        assertEquals(listOf("s1e1", "s1e2", "s1e3"), single.state.value.episodes!!.rows.map { it.id })

        backend.children = { listOf(s1, s2) }
        val two = store("show")
        runCurrent()
        assertEquals(2, two.state.value.seasons.size)
    }

    @Test
    fun `a jellyfin item drops its edition title`() = runTest {
        backend.detail = { _, _ -> ItemWithOnDeck(item("movie", MediaKind.MOVIE) { copy(editionTitle = "Director's Cut") }, null) }
        val store = store("movie")
        runCurrent()
        assertEquals(null, store.state.value.hero!!.edition)
    }

    @Test
    fun `returning to a season whose load is still running shows its episodes when it lands`() = runTest {
        val gate = CompletableDeferred<Unit>()
        scriptShow(hold = mapOf("s2" to gate))
        val store = store("show")
        runCurrent()
        store.selectSeason(1)
        runCurrent()
        assertEquals(SectionLoad.LOADING, store.state.value.episodes!!.load)
        store.selectSeason(0)
        store.selectSeason(1)
        gate.complete(Unit)
        runCurrent()
        assertEquals(listOf("s2e1", "s2e2", "s2e3"), store.state.value.episodes!!.rows.map { it.id })
    }

    @Test
    fun `a shows episodes stay pending until its first list lands and not for a season chosen later`() = runTest {
        val first = CompletableDeferred<Unit>()
        val later = CompletableDeferred<Unit>()
        scriptShow(hold = mapOf("s1" to first, "s2" to later))
        val store = store("show")
        runCurrent()
        assertEquals(2, store.state.value.seasons.size)
        assertTrue(store.state.value.episodesPending)
        first.complete(Unit)
        runCurrent()
        assertFalse(store.state.value.episodesPending)
        store.selectSeason(1)
        runCurrent()
        assertEquals(SectionLoad.LOADING, store.state.value.episodes!!.load)
        assertFalse(store.state.value.episodesPending)
    }

    @Test
    fun `a requested season opens first`() = runTest {
        scriptShow()
        val store = store("show", seasonId = "s2")
        runCurrent()
        assertEquals(1, store.state.value.selectedSeason)
        assertEquals("s2e1", store.state.value.episodes!!.rows.first().id)
    }

    @Test
    fun `without an on deck episode the first unwatched one is played and labelled`() = runTest {
        scriptShow(watched = 1)
        val store = store("show")
        runCurrent()
        assertEquals("S1 E2", store.state.value.actions.playLabel)
        assertTrue(store.state.value.episodes!!.rows.single { it.onDeck }.id == "s1e2")
        store.play()
        assertEquals("s1e2", (plays.single() as PlayRequest.Item).itemId)
    }

    @Test
    fun `a shows play plays its next episode as the shows play and an episode plays on its own`() = runTest {
        scriptShow(watched = 1)
        val store = store("show", tv = true)
        runCurrent()
        store.play()
        store.playEpisode("s1e3")
        store.focusEpisode("s1e3")
        store.play()
        assertEquals(listOf("s1e2" to true, "s1e3" to false, "s1e3" to false), plays.map { (it as PlayRequest.Item).let { r -> r.itemId to r.showPlay } })
    }

    @Test
    fun `movie with several versions offers the split and plays the picked one`() = runTest {
        val movie = item("m", MediaKind.MOVIE) {
            copy(mediaVersions = listOf(MediaVersion("a", videoResolution = "1080"), MediaVersion("b", videoResolution = "4k")))
        }
        backend.detail = { _, _ -> ItemWithOnDeck(movie, null) }
        val store = store("m")
        runCurrent()
        assertEquals(2, store.state.value.actions.versions.size)
        assertNull(store.state.value.actions.playLabel)
        store.playVersion(1)
        val request = plays.single() as PlayRequest.Item
        assertEquals(1, request.mediaIndex)
        assertEquals("b", request.mediaSourceId)
        assertTrue(request.strictMediaSelection)
    }

    @Test
    fun `the saved version is the current one and a quality plays it`() = runTest {
        val movie = item("m", MediaKind.MOVIE) {
            copy(mediaVersions = listOf(MediaVersion("a", videoResolution = "1080"), MediaVersion("b", videoResolution = "4k")))
        }
        backend.detail = { _, _ -> ItemWithOnDeck(movie, null) }
        backend.capabilities = backend.capabilities.copy(videoTranscoding = true)
        savedVersion = { 1 }
        val store = store("m")
        runCurrent()

        val actions = store.state.value.actions
        assertEquals(1, actions.version)
        assertEquals(TranscodeQualityPreset.displayOrder.size, actions.qualities.size)
        store.playQuality(2)
        val request = plays.single() as PlayRequest.Item
        assertEquals(1, request.mediaIndex)
        assertEquals("b", request.mediaSourceId)
        assertEquals(TranscodeQualityPreset.displayOrder[2], request.qualityPreset)
        assertTrue(request.strictMediaSelection)
    }

    @Test
    fun `without a saved version the first is current and no transcoding lists no quality`() = runTest {
        val movie = item("m", MediaKind.MOVIE) { copy(mediaVersions = listOf(MediaVersion("a"), MediaVersion("b"))) }
        backend.detail = { _, _ -> ItemWithOnDeck(movie, null) }
        backend.capabilities = backend.capabilities.copy(videoTranscoding = false)
        val store = store("m")
        runCurrent()

        assertEquals(0, store.state.value.actions.version)
        assertTrue(store.state.value.actions.qualities.isEmpty())
    }

    @Test
    fun `single version movie keeps the plain play button`() = runTest {
        backend.detail = { _, _ -> ItemWithOnDeck(item("m", MediaKind.MOVIE) { copy(mediaVersions = listOf(MediaVersion("a"))) }, null) }
        val store = store("m")
        runCurrent()
        assertTrue(store.state.value.actions.versions.isEmpty())
    }

    @Test
    fun `a single version movie on a transcoding server lists its qualities with the current one`() = runTest {
        backend.detail = { _, _ -> ItemWithOnDeck(item("m", MediaKind.MOVIE) { copy(mediaVersions = listOf(MediaVersion("a"))) }, null) }
        backend.capabilities = backend.capabilities.copy(videoTranscoding = true)
        currentQuality = { TranscodeQualityPreset.displayOrder[3] }
        val store = store("m")
        runCurrent()

        val actions = store.state.value.actions
        assertTrue(actions.versions.isEmpty())
        val expected = PlayerStates.qualities(null, TranscodeQualityPreset.displayOrder[3])
        assertEquals(expected.map { it.label }, actions.qualities, "the list every version and quality choice shows")
        assertEquals(expected.indexOfFirst { it.selected }, actions.quality)
        assertEquals(3, actions.quality)
        store.playQuality(1)
        val request = plays.single() as PlayRequest.Item
        assertEquals(0, request.mediaIndex)
        assertEquals(TranscodeQualityPreset.displayOrder[1], request.qualityPreset)
    }

    @Test
    fun `the quality list hides presets the source fits under and plays the row picked`() = runTest {
        val small = MediaVersion("a", height = 480, bitrate = 1200)
        backend.detail = { _, _ -> ItemWithOnDeck(item("m", MediaKind.MOVIE) { copy(mediaVersions = listOf(small)) }, null) }
        backend.capabilities = backend.capabilities.copy(videoTranscoding = true)
        val store = store("m")
        runCurrent()

        val offered = PlayerStates.offeredQualities(1200, TranscodeQualityPreset.ORIGINAL)
        assertEquals(offered.map { it.label }, store.state.value.actions.qualities)
        assertTrue(offered.size < TranscodeQualityPreset.displayOrder.size)
        store.playQuality(1)
        assertEquals(offered[1].preset, (plays.single() as PlayRequest.Item).qualityPreset)
    }

    @Test
    fun `play from start starts at zero and play resumes`() = runTest {
        backend.detail = { _, _ -> ItemWithOnDeck(item("m", MediaKind.MOVIE) { copy(viewOffsetMs = 60_000, durationMs = 600_000) }, null) }
        val store = store("m")
        runCurrent()
        assertTrue(store.state.value.actions.resume)
        store.play()
        store.playFromStart()
        assertEquals(listOf(null, Duration.ZERO), plays.map { (it as PlayRequest.Item).startPosition })
    }

    @Test
    fun `the item paints before the on deck lookup settles`() = runTest {
        val gate = CompletableDeferred<Unit>()
        backend.detail = { _, ready ->
            ready?.invoke(show)
            gate.await()
            ItemWithOnDeck(show, null)
        }
        backend.children = { emptyList() }
        backend.playableDescendants = { emptyList() }
        val store = store("show")
        runCurrent()
        assertEquals(SectionLoad.CONTENT, store.state.value.load)
        assertTrue(!store.state.value.ready)
    }

    @Test
    fun `a failed fetch without a seed shows the error and Retry fetches again`() = runTest {
        backend.detail = { _, _ -> error("gone") }
        val store = store("m")
        runCurrent()
        assertEquals(SectionLoad.ERROR, store.state.value.load)
        assertTrue(store.state.value.canRetry)
        backend.detail = { _, _ -> ItemWithOnDeck(item("m", MediaKind.MOVIE) { copy(title = "Fetched") }, null) }
        store.retry()
        runCurrent()
        assertEquals(SectionLoad.CONTENT, store.state.value.load)
        assertEquals("Fetched", store.state.value.hero?.title)
        assertFalse(store.state.value.canRetry)
    }

    @Test
    fun `a failed fetch with a seed shows the seed and loads its seasons and episodes`() = runTest {
        scriptShow()
        backend.detail = { _, _ -> error("gone") }
        val store = store("show", seed = show.copy(title = "From the card"))
        runCurrent()
        val state = store.state.value
        assertEquals(SectionLoad.CONTENT, state.load)
        assertEquals("From the card", state.hero?.title)
        assertEquals(listOf("s1", "s2"), state.seasons.map { it.id })
        assertEquals(listOf("s1e1", "s1e2", "s1e3"), state.episodes!!.rows.map { it.id })
        assertTrue(state.ready)
    }

    @Test
    fun `a failed fetch without a seed says why`() = runTest {
        val failures = listOf(
            MediaServerHttpException(MediaServerHttpErrorType.CONNECTION_ERROR) to T.messages.detailLoadFailed(error = T.errors.reasonUnreachable),
            MediaServerHttpException(MediaServerHttpErrorType.UNKNOWN, statusCode = 401) to T.messages.detailLoadFailed(error = T.errors.reasonSignInExpired),
            MediaServerHttpException(MediaServerHttpErrorType.UNKNOWN, statusCode = 404) to T.messages.mediaUnavailable,
        )
        for ((failure, text) in failures) {
            backend.detail = { _, _ -> throw failure }
            val store = store("m")
            runCurrent()
            assertEquals(SectionLoad.ERROR, store.state.value.load)
            assertEquals(text, store.state.value.loadError)
            assertTrue(store.state.value.canRetry)
            store.close()
        }
    }

    @Test
    fun `a server that isnt connected is named as the reason`() = runTest {
        val store = store("m", extra = { DetailDeps({ null }, it.watchActions, it.watchState, it.watchEvents, it.deletions, it.play, it.cardOptions, false) })
        runCurrent()
        assertEquals(SectionLoad.ERROR, store.state.value.load)
        assertEquals(T.messages.detailLoadFailed(error = T.errors.reasonNotConnected), store.state.value.loadError)
        assertTrue(store.state.value.canRetry)
    }

    @Test
    fun `a failed fetch with a seed says the details are missing and Retry loads them`() = runTest {
        backend.detail = { _, _ -> throw MediaServerHttpException(MediaServerHttpErrorType.CONNECTION_ERROR) }
        backend.extrasOf = { listOf(item("trailer", MediaKind.CLIP)) }
        val store = store("m", seed = item("m", MediaKind.MOVIE) { copy(title = "From the card") })
        runCurrent()
        assertEquals("From the card", store.state.value.hero?.title)
        assertEquals(T.messages.detailIncomplete(error = T.errors.reasonUnreachable), store.state.value.loadError)
        assertTrue(store.state.value.canRetry)
        assertTrue(store.state.value.ready)

        backend.detail = { _, _ -> throw MediaServerHttpException(MediaServerHttpErrorType.UNKNOWN, statusCode = 401) }
        store.retry()
        runCurrent()
        assertEquals(T.messages.detailIncomplete(error = T.errors.reasonSignInExpired), store.state.value.loadError)
        assertEquals("From the card", store.state.value.hero?.title)

        backend.detail = { _, _ -> ItemWithOnDeck(item("m", MediaKind.MOVIE) { copy(title = "Fetched") }, null) }
        store.retry()
        runCurrent()
        assertEquals("Fetched", store.state.value.hero?.title)
        assertNull(store.state.value.loadError)
        assertFalse(store.state.value.canRetry)
        assertEquals(1, store.state.value.extras.size)
    }

    @Test
    fun `the loaded item waits past the seed for the screens own read`() = runTest {
        val held = CompletableDeferred<Unit>()
        backend.detail = { _, _ ->
            held.await()
            ItemWithOnDeck(item("m", MediaKind.MOVIE) { copy(title = "Fetched") }, null)
        }
        val store = store("m", seed = item("m", MediaKind.MOVIE) { copy(title = "From the card") })
        val loaded = async { store.loadedItem() }
        runCurrent()
        assertFalse(loaded.isCompleted)

        held.complete(Unit)
        runCurrent()
        assertEquals("Fetched", loaded.await()?.title)
    }

    @Test
    fun `the loaded item of a failed read waits for the Retry that brings it`() = runTest {
        backend.detail = { _, _ -> error("gone") }
        val store = store("m")
        val loaded = async { store.loadedItem() }
        runCurrent()
        assertEquals(SectionLoad.ERROR, store.state.value.load)
        assertFalse(loaded.isCompleted)

        backend.detail = { _, _ -> ItemWithOnDeck(item("m", MediaKind.MOVIE) { copy(title = "Fetched") }, null) }
        store.retry()
        runCurrent()
        assertEquals("Fetched", loaded.await()?.title)
    }

    @Test
    fun `an item that cant load has no loaded item`() = runTest {
        offlineSource = object : OfflineDetailSource {
            override suspend fun metadata(serverId: ServerId, itemId: String) = null
            override fun seasons(show: MediaItem) = emptyList<MediaItem>()
            override fun episodes(show: MediaItem) = emptyList<MediaItem>()
            override suspend fun onDeck(show: MediaItem) = null
            override fun artwork(serverId: ServerId, path: String?) = null
            override suspend fun downloadedVersion(item: MediaItem) = null
        }
        val store = store("m", offline = true)
        runCurrent()

        assertNull(store.loadedItem())
    }

    /** The watchlist button the app keeps beside [page], reading the item's ids through [client]. */
    private fun TestScope.watchlistBeside(page: MediaDetailStore, client: com.edde746.plezy.backend.MediaBackend): DetailWatchlistStore {
        val source = WatchlistSource(CatalogSourceId.TRAKT)
        return DetailWatchlistStore(page::loadedItem, LibraryWatchlistCandidates { listOf(source) }, flowOf(listOf(source)), client, backgroundScope, reserved = true)
    }

    @Test
    fun `a seeded plex page and its watchlist button read the item once with its guids its files unchecked and its refresh after the answer`() = runTest {
        val held = CompletableDeferred<Unit>()
        val reads = mutableListOf<HttpRequestData>()
        val plex = testPlexClient({ request ->
            if (request.url.encodedPath == "/library/metadata/m") {
                reads += request
                held.await()
                jsonResponse("""{"MediaContainer":{"Metadata":[{"ratingKey":"m","type":"movie","title":"Movie","Guid":[{"id":"imdb://tt1"}]}]}}""")
            } else {
                jsonResponse("""{"MediaContainer":{}}""")
            }
        }, scope = backgroundScope)
        otherClient = plex
        val button = watchlistBeside(store("m", seed = item("m", MediaKind.MOVIE)), plex)
        runCurrent()
        held.complete(Unit)
        runCurrent()

        assertEquals(1, reads.size)
        assertEquals("1", reads.single().url.parameters["includeGuids"])
        assertNull(reads.single().url.parameters["checkFiles"])
        assertEquals("1", reads.single().url.parameters["asyncRefreshLocalMediaAgent"])
        assertEquals(false, button.state.value?.onWatchlist)
    }

    @Test
    fun `a seeded jellyfin or emby page and its watchlist button read the item once`() = runTest {
        val data = testData()
        try {
            val itemPath = Regex("(/Users/[^/]+)?/Items/m")
            for (dialect in listOf(MediaBrowserDialect.JELLYFIN, MediaBrowserDialect.EMBY)) {
                val held = CompletableDeferred<Unit>()
                val server = JellyfinTestServer { request ->
                    when {
                        itemPath.matches(request.path) -> {
                            held.await()
                            FakeResponse(body = """{"Id":"m","Type":"Movie","Name":"Movie","ProviderIds":{"Imdb":"tt1"}}""")
                        }
                        request.path.endsWith("/Ancestors") -> FakeResponse(404)
                        else -> FakeResponse(body = """{"Items":[],"TotalRecordCount":0}""")
                    }
                }
                val client = JellyfinClient(
                    connection = server.connection(dialect),
                    http = server.http,
                    identity = JellyfinDeviceIdentity("Plezy", "Test", "1", "dev-1"),
                    cache = JellyfinApiCache(server.store, JellyfinCacheResolver(server.store, { emptyList() }, { emptyList() })),
                    scope = backgroundScope,
                    favorites = data.liveTvFavorites,
                )
                otherClient = client
                val button = watchlistBeside(store("m", seed = item("m", MediaKind.MOVIE)), client)
                runCurrent()
                held.complete(Unit)
                runCurrent()

                assertEquals(1, server.requests.count { itemPath.matches(it.path) }, "$dialect")
                assertEquals(false, button.state.value?.onWatchlist, "$dialect")
            }
        } finally {
            data.close()
        }
    }

    @Test
    fun `marking watched when the server isnt connected says so`() = runTest {
        backend.detail = { _, _ -> ItemWithOnDeck(item("m", MediaKind.MOVIE), null) }
        watchClientBound = false
        val store = store("m")
        runCurrent()
        store.toggleWatched()
        runCurrent()
        assertEquals(T.messages.errorLoading(error = T.errors.reasonUnreachable), store.state.value.message)
    }

    @Test
    fun `a fetch that finds nothing shows the seed`() = runTest {
        backend.detail = { _, _ -> ItemWithOnDeck(null, null) }
        val store = store("m", seed = item("m", MediaKind.MOVIE) { copy(title = "From the card") })
        runCurrent()
        assertEquals(SectionLoad.CONTENT, store.state.value.load)
        assertEquals("From the card", store.state.value.hero?.title)
    }

    @Test
    fun `a seed of another item is not shown`() = runTest {
        backend.detail = { _, _ -> error("gone") }
        val store = store("m", seed = item("other", MediaKind.MOVIE))
        runCurrent()
        assertEquals(SectionLoad.ERROR, store.state.value.load)
    }

    @Test
    fun `an episode marked watched from its menu shows watched`() = runTest {
        scriptShow()
        backend.markWatchedHandler = {}
        val store = store("show")
        runCurrent()
        backend.detail = { _, _ -> ItemWithOnDeck(show, null) }
        actions.setWatched(store.episodeItem("s1e1")!!, true)
        runCurrent()
        assertTrue(store.state.value.episodes!!.rows.first().watched)
    }

    @Test
    fun `an episode row carries its own ratings without falling back to the show`() = runTest {
        val ratedShow = show.copy(ratings = listOf(MediaRatingSource("imdb", 8.8)))
        val eps = listOf(
            item("s1e1", MediaKind.EPISODE) {
                copy(
                    index = 1,
                    parentIndex = 1,
                    parentId = s1.id,
                    rating = 9.9,
                    ratings = listOf(MediaRatingSource("imdb", 9.9), MediaRatingSource("tmdb", 9.6)),
                    userRating = 9.0,
                )
            },
            item("s1e2", MediaKind.EPISODE) {
                copy(index = 2, parentIndex = 1, parentId = s1.id, rating = 8.2)
            },
            item("s1e3", MediaKind.EPISODE) {
                copy(index = 3, parentIndex = 1, parentId = s1.id)
            },
        )
        backend.detail = { _, _ -> ItemWithOnDeck(ratedShow, null) }
        backend.children = { listOf(s1) }
        backend.childrenPage = { _, _, _ -> LibraryPage(eps, eps.size, 0) }
        val store = store("show")
        runCurrent()

        val rows = store.state.value.episodes!!.rows
        assertEquals(listOf(MediaRatingSource("imdb", 9.9), MediaRatingSource("tmdb", 9.6)), rows[0].ratings)
        assertTrue(rows[0].metadata.any { it.contains("★ 4.5") })
        assertEquals(listOf(MediaRatingSource("", 8.2)), rows[1].ratings)
        assertEquals(emptyList(), rows[2].ratings)
    }

    @Test
    fun `a newer season mark overrides an older episode mark across a season round trip`() = runTest {
        scriptShow()
        val store = store("show")
        runCurrent()
        val (first) = episodes(s1, 3)
        notifier.notifyWatched(first, isNowWatched = false)
        runCurrent()
        assertFalse(store.state.value.episodes!!.rows.first().watched)

        notifier.notifyWatched(s1)
        runCurrent()
        assertTrue(store.state.value.episodes!!.rows.all { it.watched }, "the season's mark is newer than the episode's")
        store.selectSeason(1)
        runCurrent()
        store.selectSeason(0)
        runCurrent()
        assertTrue(store.state.value.episodes!!.rows.all { it.watched })
    }

    @Test
    fun `an episode changed elsewhere is fetched again and patched in place`() = runTest {
        scriptShow()
        val store = store("show")
        runCurrent()
        val second = episodes(s1, 3)[1]
        backend.items = { id -> if (id == second.id) second.copy(title = "Renamed") else null }
        notifier.notifyWatched(second)
        runCurrent()
        assertEquals("2. Renamed", store.state.value.episodes!!.rows[1].title)

        val third = episodes(s1, 3)[2]
        backend.items = { id -> if (id == third.id) third.copy(title = "Edited") else null }
        edits.emit(com.edde746.plezy.presentation.metadata.EditedItem(serverId, third.id))
        runCurrent()
        assertEquals("3. Edited", store.state.value.episodes!!.rows[2].title)
    }

    @Test
    fun `an edit of the item itself fetches it again`() = runTest {
        scriptShow()
        val store = store("show")
        runCurrent()
        assertEquals("show", store.state.value.hero!!.title)
        backend.detail = { _, _ -> ItemWithOnDeck(show.copy(title = "Edited show"), null) }
        edits.emit(com.edde746.plezy.presentation.metadata.EditedItem(serverId, "show"))
        runCurrent()
        assertEquals("Edited show", store.state.value.hero!!.title)
    }

    @Test
    fun `a low end tv keeps only the selected season and its neighbours`() = runTest {
        val seasons = (1..4).map { n -> item("s$n", MediaKind.SEASON) { copy(index = n, parentId = "show") } }
        val fetches = mutableMapOf<String, Int>()
        backend.detail = { _, _ -> ItemWithOnDeck(show, null) }
        backend.children = { seasons }
        backend.childrenPage = { id, _, _ ->
            fetches[id] = (fetches[id] ?: 0) + 1
            val rows = episodes(seasons.first { it.id == id }, 2)
            LibraryPage(rows, rows.size, 0)
        }
        pruneDistantSeasons = true
        val store = store("show", tv = true)
        runCurrent()
        store.selectSeason(3)
        advanceTimeBy(151)
        store.selectSeason(0)
        advanceTimeBy(151)
        assertEquals(2, fetches["s1"], "season 1 fell out of the window and loads again")
    }

    @Test
    fun `on tv the seasons focus only passes load nothing`() = runTest {
        val seasons = (1..8).map { n -> item("s$n", MediaKind.SEASON) { copy(index = n, parentId = "show") } }
        val fetched = mutableListOf<String>()
        backend.detail = { _, _ -> ItemWithOnDeck(show, null) }
        backend.children = { seasons }
        backend.childrenPage = { id, _, _ ->
            fetched += id
            val rows = episodes(seasons.first { it.id == id }, 2)
            LibraryPage(rows, rows.size, 0)
        }
        val store = store("show", tv = true)
        runCurrent()
        fetched.clear()
        for (index in 1..6) {
            store.selectSeason(index)
            advanceTimeBy(100)
        }
        assertEquals(6, store.state.value.selectedSeason)
        assertEquals(emptyList(), fetched)
        assertTrue(store.state.value.ready, "the page stays while the season's episodes load")
        advanceTimeBy(100)
        assertEquals(setOf("s6", "s7", "s8"), fetched.toSet(), "the season it rests on and its neighbours")
        assertEquals(listOf("s7e1", "s7e2"), store.state.value.episodes!!.rows.map { it.id })
    }

    @Test
    fun `the trailer shows when extras hold one`() = runTest {
        val trailer = item("t", MediaKind.CLIP) { copy(raw = kotlinx.serialization.json.buildJsonObject { put("ExtraType", kotlinx.serialization.json.JsonPrimitive("Trailer")) }) }
        backend.detail = { _, _ -> ItemWithOnDeck(item("m", MediaKind.MOVIE), null) }
        backend.extrasOf = { listOf(trailer) }
        val store = store("m")
        runCurrent()
        assertTrue(store.state.value.actions.trailer)
        store.playTrailer()
        assertEquals("t", (plays.single() as PlayRequest.Item).itemId)
    }
    @Test
    fun `community scores join the items own`() = runTest {
        backend.detail = { _, _ -> ItemWithOnDeck(item("m", MediaKind.MOVIE) { copy(ratings = listOf(MediaRatingSource("imdb", 7.8))) }, null) }
        communityRatings = { _, _ -> flowOf(listOf(MediaRatingSource("trakt", 8.1))) }
        val store = store("m")
        runCurrent()
        assertEquals(listOf("imdb", "trakt"), store.state.value.hero!!.ratings.map { it.source })
    }

    @Test
    fun `a movie keeps its ratings line before any score while trackers that score are connected`() = runTest {
        backend.detail = { _, _ -> ItemWithOnDeck(item("m", MediaKind.MOVIE), null) }
        val scores = MutableSharedFlow<List<MediaRatingSource>>()
        communityRatings = { _, _ -> scores }
        scoringTrackers = true
        val store = store("m")
        runCurrent()
        assertEquals(emptyList(), store.state.value.hero!!.ratings)
        assertTrue(store.state.value.hero!!.ratingsLine, "the line is there before the scores")
        scores.emit(listOf(MediaRatingSource("trakt", 8.1)))
        runCurrent()
        assertTrue(store.state.value.hero!!.ratingsLine)
        assertEquals(listOf("trakt"), store.state.value.hero!!.ratings.map { it.source })

        scoringTrackers = false
        val without = store("m")
        runCurrent()
        assertFalse(without.state.value.hero!!.ratingsLine, "no line without trackers that score")
    }

    @Test
    fun `the download button follows its download and hides offline`() = runTest {
        val specs = MutableStateFlow(DownloadButtonSpec(DownloadButtonIcon.entries.first(), "Download"))
        downloads = object : DetailDownloads {
            override fun spec(item: MediaItem) = specs
            override val changes = flowOf(Unit)
            override fun episodeStatus(episode: MediaItem): EpisodeDownloadUi? = null
            override suspend fun press(item: MediaItem, client: com.edde746.plezy.backend.MediaBackend, fallbackVersions: List<MediaVersion>?) =
                DownloadFeedback("Download queued", isError = false)
        }
        backend.detail = { _, _ -> ItemWithOnDeck(item("m", MediaKind.MOVIE), null) }
        val store = store("m")
        runCurrent()
        assertEquals("Download", store.state.value.download?.tooltip)
        specs.value = specs.value.copy(tooltip = "Queued")
        runCurrent()
        assertEquals("Queued", store.state.value.download?.tooltip)
    }

    @Test
    fun `track status is probed at once and for a focused episode once it rests`() = runTest {
        scriptShow(watched = 1)
        val probed = mutableListOf<String>()
        previewTracks = { item, _, fetched ->
            probed += "${item.id} $fetched"
            TrackStatusUi(listOf("1080p"), item.id, null, "Off", null)
        }
        val store = store("show", tv = true)
        runCurrent()
        assertEquals("s1e2", store.state.value.tracks?.audio)
        assertFalse(store.state.value.tracksLoading)
        store.focusEpisode("s1e3")
        assertEquals("S1 E3", store.state.value.actions.playLabel)
        assertEquals("s1e3", store.state.value.hero!!.episodeTitle)
        assertTrue(store.state.value.tracksLoading)
        advanceTimeBy(349)
        assertNull(store.state.value.tracks)
        advanceTimeBy(2)
        assertEquals("s1e3", store.state.value.tracks?.audio)
        store.focusEpisode(null)
        assertEquals("s1e2", store.state.value.tracks?.audio)
        assertEquals(listOf("s1e2 false", "s1e3 false"), probed)
    }

    @Test
    fun `a focus move keeps the episode rows shown`() = runTest {
        scriptShow()
        val store = store("show", tv = true)
        runCurrent()
        val rows = store.state.value.episodes!!.rows
        store.focusEpisode("s1e3")
        assertEquals("s1e3", store.state.value.hero!!.episodeTitle)
        assertSame(rows, store.state.value.episodes!!.rows)
        store.focusEpisode(null)
        assertSame(rows, store.state.value.episodes!!.rows)
    }

    @Test
    fun `the track status keeps its room until the probe answers`() = runTest {
        backend.detail = { _, _ -> ItemWithOnDeck(item("m", MediaKind.MOVIE), null) }
        val answer = CompletableDeferred<TrackStatusUi?>()
        previewTracks = { _, _, _ -> answer.await() }
        val store = store("m")
        runCurrent()
        assertNull(store.state.value.tracks)
        assertTrue(store.state.value.tracksLoading)
        answer.complete(TrackStatusUi(listOf("1080p"), "English", null, "Off", null))
        runCurrent()
        assertEquals("English", store.state.value.tracks?.audio)
        assertFalse(store.state.value.tracksLoading)
    }

    @Test
    fun `a probe that finds nothing gives the track status room back to the facts quality`() = runTest {
        backend.detail = { _, _ -> ItemWithOnDeck(item("m", MediaKind.MOVIE) { copy(mediaVersions = listOf(MediaVersion("a", videoResolution = "1080"))) }, null) }
        previewTracks = { _, _, _ -> null }
        val store = store("m")
        runCurrent()
        assertNull(store.state.value.tracks)
        assertFalse(store.state.value.tracksLoading)
        assertEquals(listOf("1080p"), store.state.value.hero!!.qualityLabels)
    }

    @Test
    fun `the card shows while the item loads and its tracks wait for the fetched item`() = runTest {
        val gate = CompletableDeferred<Unit>()
        backend.detail = { _, _ ->
            gate.await()
            ItemWithOnDeck(item("m", MediaKind.MOVIE) { copy(title = "Fetched") }, null)
        }
        val probed = mutableListOf<String?>()
        previewTracks = { item, _, fetched ->
            probed += "${item.title} $fetched"
            TrackStatusUi(emptyList(), "English", null, "Off", null)
        }
        val store = store("m", seed = item("m", MediaKind.MOVIE) { copy(title = "From the card") })
        runCurrent()
        assertEquals(SectionLoad.CONTENT, store.state.value.load)
        assertEquals("From the card", store.state.value.hero?.title)
        assertFalse(store.state.value.actionsReady)
        assertFalse(store.state.value.ready)
        assertTrue(store.state.value.tracksLoading)
        assertEquals(emptyList(), probed)
        gate.complete(Unit)
        runCurrent()
        assertEquals("Fetched", store.state.value.hero?.title)
        assertTrue(store.state.value.actionsReady)
        assertEquals(listOf<String?>("Fetched true"), probed)
        assertEquals("English", store.state.value.tracks?.audio)
    }

    @Test
    fun `an item shown as it lands is probed once its fetch settles without asking for it again`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val movie = item("m", MediaKind.MOVIE)
        backend.detail = { _, ready ->
            ready?.invoke(movie)
            gate.await()
            ItemWithOnDeck(movie, null)
        }
        val probed = mutableListOf<Boolean>()
        previewTracks = { _, _, fetched ->
            probed += fetched
            TrackStatusUi(emptyList(), "English", null, "Off", null)
        }
        val store = store("m")
        runCurrent()
        assertEquals("m", store.state.value.hero?.title)
        assertTrue(store.state.value.tracksLoading)
        assertEquals(emptyList(), probed)
        gate.complete(Unit)
        runCurrent()
        assertEquals(listOf(true), probed)
        assertEquals("English", store.state.value.tracks?.audio)
    }

    @Test
    fun `a seed shown after a failed fetch is probed with a fetch of its own`() = runTest {
        backend.detail = { _, _ -> error("gone") }
        val probed = mutableListOf<Boolean>()
        previewTracks = { _, _, fetched ->
            probed += fetched
            null
        }
        val store = store("m", seed = item("m", MediaKind.MOVIE))
        runCurrent()
        assertEquals("m", store.state.value.hero?.title)
        assertEquals(listOf(false), probed)
    }

    @Test
    fun `the item and the tv page wait for its download button to come in with it`() = runTest {
        val specs = MutableSharedFlow<DownloadButtonSpec>()
        downloads = object : DetailDownloads {
            override fun spec(item: MediaItem) = specs
            override val changes = flowOf(Unit)
            override fun episodeStatus(episode: MediaItem): EpisodeDownloadUi? = null
            override suspend fun press(item: MediaItem, client: com.edde746.plezy.backend.MediaBackend, fallbackVersions: List<MediaVersion>?) = null
        }
        backend.detail = { _, _ -> ItemWithOnDeck(item("m", MediaKind.MOVIE), null) }
        val store = store("m", seed = item("m", MediaKind.MOVIE))
        runCurrent()
        assertFalse(store.state.value.actionsReady)
        assertFalse(store.state.value.ready)
        specs.emit(DownloadButtonSpec(DownloadButtonIcon.entries.first(), "Download"))
        runCurrent()
        assertEquals("Download", store.state.value.download?.tooltip)
        assertTrue(store.state.value.ready)
        assertTrue(store.state.value.actionsReady)
    }

    @Test
    fun `a movies action row is ready with its extras while its related titles still load`() = runTest {
        backend.detail = { _, _ -> ItemWithOnDeck(item("m", MediaKind.MOVIE), null) }
        val trailer = item("trailer", MediaKind.CLIP) { copy(raw = kotlinx.serialization.json.JsonObject(mapOf("ExtraType" to kotlinx.serialization.json.JsonPrimitive("Trailer")))) }
        backend.extrasOf = { listOf(trailer) }
        val related = CompletableDeferred<List<MediaHub>>()
        backend.relatedOf = { related.await() }
        val store = store("m", tv = true)
        runCurrent()
        assertTrue(store.state.value.actionsReady)
        assertTrue(store.state.value.actions.trailer)
        assertFalse(store.state.value.ready)
        related.complete(listOf(MediaHub("similar", "More Like This", "mixed", listOf(item("other", MediaKind.MOVIE)))))
        runCurrent()
        assertTrue(store.state.value.ready)
        assertEquals(listOf("similar"), store.state.value.related.map { it.id })
    }

    @Test
    fun `a show is ready with its episodes and extras while its related titles still load`() = runTest {
        scriptShow()
        val extras = CompletableDeferred<List<MediaItem>>()
        backend.extrasOf = { extras.await() }
        val related = CompletableDeferred<List<MediaHub>>()
        backend.relatedOf = { related.await() }
        val store = store("show", tv = true)
        runCurrent()
        assertFalse(store.state.value.ready)
        extras.complete(emptyList())
        runCurrent()
        assertTrue(store.state.value.ready)
        assertTrue(store.state.value.relatedPending)
        related.complete(listOf(MediaHub("similar", "More Like This", "mixed", listOf(item("other", MediaKind.SHOW)))))
        runCurrent()
        assertFalse(store.state.value.relatedPending)
        assertEquals(listOf("similar"), store.state.value.related.map { it.id })
    }

    @Test
    fun `a shows action row waits for its extras and for what Play plays but not for its episodes when the server names it`() = runTest {
        val held = CompletableDeferred<Unit>()
        scriptShow(hold = mapOf("s1" to held))
        val extras = CompletableDeferred<List<MediaItem>>()
        backend.extrasOf = { extras.await() }
        val store = store("show", tv = true)
        runCurrent()
        assertFalse(store.state.value.actionsReady)
        extras.complete(emptyList())
        runCurrent()
        // No on-deck episode from the server: Play's target comes from the episodes.
        assertFalse(store.state.value.actionsReady)
        held.complete(Unit)
        runCurrent()
        assertTrue(store.state.value.actionsReady)
        assertEquals("S1 E1", store.state.value.actions.playLabel)

        val again = CompletableDeferred<Unit>()
        scriptShow(hold = mapOf("s1" to again))
        backend.detail = { _, _ -> ItemWithOnDeck(show, episodes(s1, 3)[1]) }
        val onDeck = store("show", tv = true)
        runCurrent()
        assertTrue(onDeck.state.value.actionsReady)
        assertFalse(onDeck.state.value.ready)
        assertEquals("S1 E2", onDeck.state.value.actions.playLabel)
        again.complete(Unit)
    }

    @Test
    fun `a shows action row stays as a season chosen later loads`() = runTest {
        val later = CompletableDeferred<Unit>()
        scriptShow(hold = mapOf("s2" to later), watched = 3)
        val store = store("show")
        runCurrent()
        assertTrue(store.state.value.actionsReady)
        // Every episode watched: Play has no episode of its own to name, so only its episodes settled showed the row.
        store.selectSeason(1)
        runCurrent()
        assertEquals(SectionLoad.LOADING, store.state.value.episodes?.load)
        assertTrue(store.state.value.actionsReady)
        later.complete(Unit)
    }

    @Test
    fun `the selected seasons own extras follow the shows and show with its episodes`() = runTest {
        scriptShow()
        val gagReel = CompletableDeferred<List<MediaItem>>()
        backend.extrasOf = { id ->
            when (id) {
                "show" -> listOf(item("trailer", MediaKind.CLIP))
                "s2" -> gagReel.await()
                else -> emptyList()
            }
        }
        val store = store("show")
        runCurrent()
        assertEquals(listOf("trailer"), store.state.value.extras.map { it.title })

        store.selectSeason(1)
        runCurrent()
        assertEquals(SectionLoad.LOADING, store.state.value.episodes?.load)
        gagReel.complete(listOf(item("gag reel", MediaKind.CLIP)))
        runCurrent()
        assertEquals(listOf("s2e1", "s2e2", "s2e3"), store.state.value.episodes!!.rows.map { it.id })
        assertEquals(listOf("trailer", "gag reel"), store.state.value.extras.map { it.title })
        store.playExtra(store.state.value.extras[1].id)
        assertEquals(listOf("gag reel"), plays.map { (it as PlayRequest.Item).itemId })

        store.selectSeason(0)
        runCurrent()
        assertEquals(listOf("trailer"), store.state.value.extras.map { it.title })
    }

    @Test
    fun `show play with no episode at hand shows its loading dialog at once and plays the first episode once fetched`() = runTest {
        scriptShow(watched = 3)
        val store = store("show")
        runCurrent()
        assertTrue(store.state.value.actionsReady)
        val held = CompletableDeferred<Unit>()
        val pages = backend.childrenPage
        backend.childrenPage = { id, start, size ->
            held.await()
            pages(id, start, size)
        }
        store.play()
        assertEquals(T.common.play, store.state.value.launching)
        store.play()
        runCurrent()
        assertEquals(emptyList(), plays)
        held.complete(Unit)
        runCurrent()
        assertNull(store.state.value.launching)
        assertEquals(listOf("s1e1"), plays.map { (it as PlayRequest.Item).itemId })
    }

    @Test
    fun `show play that finds no episode says so and cancel plays nothing`() = runTest {
        scriptShow(watched = 3)
        val store = store("show")
        runCurrent()
        backend.childrenPage = { _, _, _ -> LibraryPage(emptyList(), 0, 0) }
        store.play()
        runCurrent()
        assertNull(store.state.value.launching)
        assertEquals(T.messages.noEpisodesFound, store.state.value.message)

        val held = CompletableDeferred<LibraryPage<MediaItem>>()
        backend.childrenPage = { _, _, _ -> held.await() }
        store.play()
        assertEquals(T.common.play, store.state.value.launching)
        store.cancelLaunch()
        held.complete(LibraryPage(episodes(s1, 1), 1, 0))
        runCurrent()
        assertNull(store.state.value.launching)
        assertEquals(emptyList(), plays)
    }

    @Test
    fun `a movie card asks for its extras while the item loads and shows them once it has`() = runTest {
        val gate = CompletableDeferred<Unit>()
        backend.detail = { _, _ ->
            gate.await()
            ItemWithOnDeck(item("m", MediaKind.MOVIE), null)
        }
        var asked = false
        backend.extrasOf = {
            asked = true
            listOf(item("trailer", MediaKind.CLIP))
        }
        val store = store("m", seed = item("m", MediaKind.MOVIE))
        runCurrent()
        assertTrue(asked)
        assertEquals(emptyList(), store.state.value.extras)
        gate.complete(Unit)
        runCurrent()
        assertEquals(1, store.state.value.extras.size)
    }

    @Test
    fun `a movie cards related titles reach the page while the item loads and it shows them once ready`() = runTest {
        val gate = CompletableDeferred<Unit>()
        backend.detail = { _, _ ->
            gate.await()
            ItemWithOnDeck(item("m", MediaKind.MOVIE), null)
        }
        backend.relatedOf = { listOf(MediaHub("similar", "More Like This", "mixed", listOf(item("other", MediaKind.MOVIE)))) }
        val store = store("m", seed = item("m", MediaKind.MOVIE))
        runCurrent()
        assertEquals(listOf("similar"), store.state.value.related.map { it.id })
        assertFalse(store.state.value.ready)
        gate.complete(Unit)
        runCurrent()
        assertEquals(listOf("similar"), store.state.value.related.map { it.id })
        assertTrue(store.state.value.ready)
    }

    @Test
    fun `a failed fetch drops the related titles that came in while it ran`() = runTest {
        val gate = CompletableDeferred<Unit>()
        backend.detail = { _, _ ->
            gate.await()
            error("offline")
        }
        backend.relatedOf = { listOf(MediaHub("similar", "More Like This", "mixed", listOf(item("other", MediaKind.MOVIE)))) }
        val store = store("m", seed = item("m", MediaKind.MOVIE))
        runCurrent()
        assertEquals(1, store.state.value.related.size)
        gate.complete(Unit)
        runCurrent()
        assertEquals(emptyList(), store.state.value.related)
        assertTrue(store.state.value.ready)
    }

    @Test
    fun `the facts leave the quality to the track status while it is probed and once it shows`() = runTest {
        backend.detail = { _, _ -> ItemWithOnDeck(item("m", MediaKind.MOVIE) { copy(mediaVersions = listOf(MediaVersion("a", videoResolution = "1080"))) }, null) }
        val gate = CompletableDeferred<Unit>()
        previewTracks = { item, _, _ ->
            gate.await()
            TrackStatusUi(listOf("1080p"), item.id, null, "Off", null)
        }
        val store = store("m")
        runCurrent()
        assertTrue(store.state.value.tracksLoading)
        assertEquals(emptyList(), store.state.value.hero!!.qualityLabels)
        gate.complete(Unit)
        runCurrent()
        assertEquals(listOf("1080p"), store.state.value.tracks?.video)
        assertEquals(emptyList(), store.state.value.hero!!.qualityLabels)
    }

    @Test
    fun `a focused episode without a summary shows the shows but a spoiler none`() = runTest {
        scriptShow()
        backend.detail = { _, _ -> ItemWithOnDeck(show.copy(summary = "Show summary"), null) }
        val plain = store("show", tv = true)
        runCurrent()
        plain.focusEpisode("s1e1")
        assertEquals("Show summary", plain.state.value.hero!!.summary)
        val store = store("show", tv = true, extra = { DetailDeps(it.client, it.watchActions, it.watchState, it.watchEvents, it.deletions, it.play, { CardOptions(hideSpoilers = true) }, true) })
        runCurrent()
        store.focusEpisode("s1e1")
        assertNull(store.state.value.hero!!.summary)
    }

    @Test
    fun `with spoilers hidden only an unwatched episode thumbnail blurs`() = runTest {
        scriptShow(watched = 1)
        val hidden = store("show", options = CardOptions(hideSpoilers = true))
        runCurrent()
        assertEquals(listOf(false, true, true), hidden.state.value.episodes!!.rows.map { it.blurThumb })
        val shown = store("show")
        runCurrent()
        assertEquals(listOf(false, false, false), shown.state.value.episodes!!.rows.map { it.blurThumb })
    }

    @Test
    fun `an offline show lists its downloaded seasons and episodes without the server`() = runTest {
        val downloaded = episodes(s1, 2) + episodes(s2, 1)
        offlineSource = object : OfflineDetailSource {
            override suspend fun metadata(serverId: ServerId, itemId: String) = show
            override fun seasons(show: MediaItem) = listOf(s1, s2)
            override fun episodes(show: MediaItem) = downloaded.reversed()
            override suspend fun onDeck(show: MediaItem) = downloaded[2]
            override fun artwork(serverId: ServerId, path: String?) = path?.let { "/files/$it" }
            override suspend fun downloadedVersion(item: MediaItem) = DownloadedVersion(mediaIndex = 1, mediaSourceId = "b").takeIf { item.id == "s2e1" }
        }
        val store = store("show", offline = true)
        runCurrent()
        val state = store.state.value
        assertEquals(1, state.selectedSeason)
        assertEquals(listOf("s2e1"), state.episodes!!.rows.map { it.id })
        assertTrue(!state.actions.more && state.download == null)
        store.selectSeason(0)
        runCurrent()
        assertEquals(listOf("s1e1", "s1e2"), store.state.value.episodes!!.rows.map { it.id })
        store.play()
        assertTrue((plays.single() as PlayRequest.Item).offline)
        assertTrue(backend.calls.none { it.startsWith("fetch") })
    }

    @Test
    fun `Play on a downloaded title plays before its server has ever answered`() = runTest {
        connected = false
        val movie = item("movie", MediaKind.MOVIE)
        val downloaded = episodes(s1, 2)
        offlineSource = object : OfflineDetailSource {
            override suspend fun metadata(serverId: ServerId, itemId: String) = if (itemId == "movie") movie else show
            override fun seasons(show: MediaItem) = listOf(s1)
            override fun episodes(show: MediaItem) = downloaded
            override suspend fun onDeck(show: MediaItem) = downloaded[1]
            override fun artwork(serverId: ServerId, path: String?) = null
            override suspend fun downloadedVersion(item: MediaItem) = null
        }
        val films = store("movie", offline = true)
        val shows = store("show", offline = true)
        runCurrent()
        films.play()
        films.playFromStart()
        shows.play()
        val requests = plays.map { it as PlayRequest.Item }
        assertEquals(listOf("movie", "movie", "s1e2"), requests.map { it.itemId })
        assertEquals(listOf(null, Duration.ZERO, null), requests.map { it.startPosition })
        assertTrue(requests.all { it.offline })
    }

    @Test
    fun `an offline episode row has its menu and marks that one episode watched`() = runTest {
        val downloaded = episodes(s1, 2)
        offlineSource = object : OfflineDetailSource {
            override suspend fun metadata(serverId: ServerId, itemId: String) = show
            override fun seasons(show: MediaItem) = listOf(s1)
            override fun episodes(show: MediaItem) = downloaded
            override suspend fun onDeck(show: MediaItem) = null
            override fun artwork(serverId: ServerId, path: String?) = null
            override suspend fun downloadedVersion(item: MediaItem) = null
        }
        val store = store("show", offline = true)
        runCurrent()
        actions.setWatched(store.episodeItem("s1e2")!!, true)
        runCurrent()
        assertEquals(listOf(false, true), store.state.value.episodes!!.rows.map { it.watched })
        assertTrue(backend.calls.none { it.startsWith("mark") })
    }

    @Test
    fun `a downloaded show marks its downloaded episodes alone and its button and counts follow`() = runTest {
        appOnline = true
        for (watched in listOf(true, false)) {
            fun known() = downloaded.metadataByKey.values.toList()
            for (episode in episodes(s1, 2, watched = if (watched) 0 else 2)) {
                downloaded.metadataByKey[episode.globalKey] = episode.copy(grandparentId = "show")
            }
            // As the downloads' controller does: the counts are the downloaded episodes', which follow the marks.
            backgroundScope.launch {
                notifier.events.collect { event ->
                    downloaded.metadataByKey[event.globalKey]?.let { downloaded.metadataByKey[event.globalKey] = it.withWatchedFlag(event.isNowWatched == true) }
                }
            }
            fun counted(item: MediaItem) = item.copy(leafCount = known().size, viewedLeafCount = known().count { it.isWatched })
            offlineSource = object : OfflineDetailSource {
                override suspend fun metadata(serverId: ServerId, itemId: String) = counted(show)
                override fun seasons(show: MediaItem) = listOf(counted(s1), s2)
                override fun episodes(show: MediaItem) = known()
                override suspend fun onDeck(show: MediaItem) = known().firstOrNull { !it.isWatched }
                override fun artwork(serverId: ServerId, path: String?) = null
                override suspend fun downloadedVersion(item: MediaItem) = null
            }
            val sent = mutableListOf<String>()
            backend.items = { id -> known().firstOrNull { it.id == id } }
            backend.markWatchedHandler = { sent += "${it.id} watched" }
            backend.markUnwatchedHandler = { sent += "${it.id} unwatched" }
            val store = store("show", offline = true)
            runCurrent()
            assertEquals(!watched, store.state.value.actions.watched)

            store.toggleWatched()
            runCurrent()

            assertEquals(listOf("s1e1", "s1e2").map { "$it ${if (watched) "watched" else "unwatched"}" }, sent)
            assertEquals(watched, store.state.value.actions.watched)
            assertEquals(watched, store.state.value.seasons.first().watched)
            assertEquals(if (watched) T.messages.markedAsWatched else T.messages.markedAsUnwatched, store.state.value.message)
            store.close()
        }
    }

    /** An offline show with every image kind; [stored] are the paths whose files are on disk, at `/files<path>`. */
    private fun TestScope.offlineArtworkShow(stored: Set<String>): MediaDetailStore {
        val artShow = show.copy(thumbPath = "/show/poster", clearLogoPath = "/show/logo", backdropPaths = listOf("/show/backdrop"), artPath = "/show/art")
        val seasons = listOf(s1.copy(thumbPath = "/s1/poster"), s2.copy(thumbPath = "/s2/poster"))
        val downloaded = episodes(seasons[0], 2).map { it.copy(thumbPath = "/${it.id}/thumb") }
        offlineSource = object : OfflineDetailSource {
            override suspend fun metadata(serverId: ServerId, itemId: String) = artShow
            override fun seasons(show: MediaItem) = seasons
            override fun episodes(show: MediaItem) = downloaded
            override suspend fun onDeck(show: MediaItem) = null
            override fun artwork(serverId: ServerId, path: String?) = path?.takeIf { it in stored }?.let { "/files$it" }
            override suspend fun downloadedVersion(item: MediaItem) = null
        }
        return store("show", offline = true).also { runCurrent() }
    }

    @Test
    fun `an offline detail draws its hero logo season posters and episode thumbs from the downloaded files`() = runTest {
        val state = offlineArtworkShow(setOf("/show/poster", "/show/logo", "/show/backdrop", "/show/art", "/s1/poster", "/s2/poster", "/s1e1/thumb", "/s1e2/thumb")).state.value
        assertEquals(listOf("/files/show/backdrop", "/files/show/art"), state.hero!!.backdrops.map { it.path })
        assertEquals("/files/show/logo", state.hero!!.logo?.path)
        assertEquals("/files/show/poster", state.hero!!.poster?.path)
        assertEquals(listOf("/files/s1/poster", "/files/s2/poster"), state.seasons.map { it.poster?.path })
        assertEquals(listOf("/files/s1e1/thumb", "/files/s1e2/thumb"), state.episodes!!.rows.map { it.thumb?.path })
        assertTrue(backend.calls.none { it.startsWith("fetch") })
    }

    @Test
    fun `an offline image whose file is missing draws the placeholder and the backdrop falls back to the stored art`() = runTest {
        val state = offlineArtworkShow(setOf("/show/art", "/s2/poster", "/s1e2/thumb")).state.value
        assertEquals(listOf("/files/show/art"), state.hero!!.backdrops.map { it.path })
        assertNull(state.hero!!.logo)
        assertNull(state.hero!!.poster)
        assertEquals(listOf(null, "/files/s2/poster"), state.seasons.map { it.poster?.path })
        assertEquals(listOf(null, "/files/s1e2/thumb"), state.episodes!!.rows.map { it.thumb?.path })
    }

    @Test
    fun `cast members without a name are skipped and the rest open their own screens`() = runTest {
        val roles = listOf(MediaRole("a", "Ann"), MediaRole("b", " "), MediaRole("c", ""), MediaRole("d", "Dee"))
        backend.detail = { _, _ -> ItemWithOnDeck(item("m", MediaKind.MOVIE) { copy(roles = roles) }, null) }
        val store = store("m")
        runCurrent()
        assertEquals(listOf("Ann", "Dee"), store.state.value.cast.map { it.name })
        assertEquals("d", store.personRoute(store.state.value.cast[1].credit!!)?.personId)
    }

    @Test
    fun `each director with an id opens their titles and one without stays plain`() = runTest {
        val directors = listOf(MediaRole("7", "Ann", thumbPath = "/ann"), MediaRole(null, "Bo"), MediaRole("9", "Cy"))
        backend.detail = { _, _ -> ItemWithOnDeck(item("m", MediaKind.MOVIE) { copy(directors = directors) }, null) }
        val store = store("m")
        runCurrent()
        val row = store.state.value.info.single { it.label == T.discover.directors }
        assertEquals(listOf("Ann", "Bo", "Cy").joinToString(T.detail.listSeparator), row.value)
        assertEquals(listOf("Ann", "Bo", "Cy"), row.links.map { it.text })
        assertEquals(listOf(Route.Person(serverId, "7", "Ann", "/ann"), null, Route.Person(serverId, "9", "Cy")), row.links.map { store.personRoute(it.credit) })
    }

    @Test
    fun `an actor who also directs opens from each credit with its own line`() = runTest {
        backend.detail = { _, _ ->
            ItemWithOnDeck(item("m", MediaKind.MOVIE) { copy(roles = listOf(MediaRole("7", "Ann", "Hero")), directors = listOf(MediaRole("7", "Ann"))) }, null)
        }
        val store = store("m")
        runCurrent()
        assertEquals("Hero", store.personRoute(store.state.value.cast.single().credit!!)?.characterName)
        assertNull(store.personRoute(store.state.value.info.single().links.single().credit)?.characterName)
    }

    @Test
    fun `an actor in two roles opens each with that role and a blank id opens nothing`() = runTest {
        val roles = listOf(MediaRole("7", "Ann", "Hero"), MediaRole("7", "Ann", "Twin"), MediaRole(" ", "Bo", "Guard"))
        backend.detail = { _, _ -> ItemWithOnDeck(item("m", MediaKind.MOVIE) { copy(roles = roles) }, null) }
        val store = store("m")
        runCurrent()
        assertEquals(listOf("Hero", "Twin", null), store.state.value.cast.map { store.personRoute(it.credit!!)?.characterName })
    }

    @Test
    fun `directors without ids are plain text`() = runTest {
        backend.detail = { _, _ -> ItemWithOnDeck(item("m", MediaKind.MOVIE) { copy(directors = listOf(MediaRole(null, "Ann"))) }, null) }
        val store = store("m")
        runCurrent()
        val row = store.state.value.info.single { it.label == T.discover.director }
        assertEquals("Ann", row.value)
        assertEquals(emptyList(), row.links)
    }

    @Test
    fun `offline only what the downloads can play is offered`() = runTest {
        val movie = item("movie", MediaKind.MOVIE) { copy(mediaVersions = listOf(MediaVersion("a", videoResolution = "1080"), MediaVersion("b", videoResolution = "4k"))) }
        offlineSource = object : OfflineDetailSource {
            override suspend fun metadata(serverId: ServerId, itemId: String) = if (itemId == "movie") movie else show
            override fun seasons(show: MediaItem) = emptyList<MediaItem>()
            override fun episodes(show: MediaItem) = emptyList<MediaItem>()
            override suspend fun onDeck(show: MediaItem) = null
            override fun artwork(serverId: ServerId, path: String?) = null
            override suspend fun downloadedVersion(item: MediaItem) = null
        }
        val shuffles = { deps: DetailDeps ->
            DetailDeps(
                deps.client, deps.watchActions, deps.watchState, deps.watchEvents, deps.deletions, deps.play, deps.cardOptions, deps.tv,
                shuffle = { error("not shuffled in this test") },
                offline = deps.offline,
            )
        }
        val shows = store("show", offline = true, extra = shuffles)
        val films = store("movie", offline = true, extra = shuffles)
        runCurrent()
        assertFalse(shows.state.value.actions.shuffle)
        assertEquals(emptyList(), films.state.value.actions.versions)
    }

    @Test
    fun `offline a menu plays the download and the cast leads nowhere while the server is down`() = runTest {
        val movie = item("movie", MediaKind.MOVIE) { copy(roles = listOf(MediaRole("a", "Ann"))) }
        offlineSource = object : OfflineDetailSource {
            override suspend fun metadata(serverId: ServerId, itemId: String) = movie
            override fun seasons(show: MediaItem) = emptyList<MediaItem>()
            override fun episodes(show: MediaItem) = emptyList<MediaItem>()
            override suspend fun onDeck(show: MediaItem) = null
            override fun artwork(serverId: ServerId, path: String?) = null
            override suspend fun downloadedVersion(item: MediaItem) = null
        }
        val down = store("movie", offline = true, extra = { deps ->
            DetailDeps({ null }, deps.watchActions, deps.watchState, deps.watchEvents, deps.deletions, deps.play, deps.cardOptions, deps.tv, offline = deps.offline)
        })
        val up = store("movie", offline = true)
        runCurrent()
        assertTrue(down.menuPlace().offline)
        assertEquals(listOf("Ann"), down.state.value.cast.map { it.name })
        assertNull(down.personRoute(MediaRole("a", "Ann")))
        assertEquals("a", up.personRoute(MediaRole("a", "Ann"))?.personId)
    }

    @Test
    fun `the cast and the director lead nowhere while their server is registered but unusable and lead again once it is back`() = runTest {
        val movie = item("movie", MediaKind.MOVIE) { copy(roles = listOf(MediaRole("a", "Ann")), directors = listOf(MediaRole("7", "Bo"))) }
        backend.detail = { _, _ -> ItemWithOnDeck(movie, null) }
        offlineSource = object : OfflineDetailSource {
            override suspend fun metadata(serverId: ServerId, itemId: String) = movie
            override fun seasons(show: MediaItem) = emptyList<MediaItem>()
            override fun episodes(show: MediaItem) = emptyList<MediaItem>()
            override suspend fun onDeck(show: MediaItem) = null
            override fun artwork(serverId: ServerId, path: String?) = null
            override suspend fun downloadedVersion(item: MediaItem) = null
        }
        serverUsable = false
        // A download, and a title of a server that is offline or hidden from the profile.
        for (store in listOf(store("movie", offline = true), store("movie"))) {
            runCurrent()
            assertEquals(listOf("Ann"), store.state.value.cast.map { it.name })
            assertNull(store.state.value.cast.single().credit, "a plain card")
            assertEquals(listOf("Bo"), store.state.value.info.map { it.value })
            assertEquals(emptyList(), store.state.value.info.single().links, "a plain name")
            assertNull(store.personRoute(MediaRole("a", "Ann")))
        }

        val down = store("movie", offline = true)
        runCurrent()
        serverUsable = true
        serverChanges.emit(Unit)
        runCurrent()

        assertEquals("a", down.state.value.cast.single().credit?.let(down::personRoute)?.personId, "the open page links again")
        assertEquals("7", down.state.value.info.single().links.singleOrNull()?.credit?.let(down::personRoute)?.personId)
    }

    @Test
    fun `offline the director leads nowhere while the server is down`() = runTest {
        val movie = item("movie", MediaKind.MOVIE) { copy(directors = listOf(MediaRole("7", "Ann"))) }
        offlineSource = object : OfflineDetailSource {
            override suspend fun metadata(serverId: ServerId, itemId: String) = movie
            override fun seasons(show: MediaItem) = emptyList<MediaItem>()
            override fun episodes(show: MediaItem) = emptyList<MediaItem>()
            override suspend fun onDeck(show: MediaItem) = null
            override fun artwork(serverId: ServerId, path: String?) = null
            override suspend fun downloadedVersion(item: MediaItem) = null
        }
        val down = store("movie", offline = true, extra = { deps ->
            DetailDeps({ null }, deps.watchActions, deps.watchState, deps.watchEvents, deps.deletions, deps.play, deps.cardOptions, deps.tv, offline = deps.offline)
        })
        val up = store("movie", offline = true)
        runCurrent()
        assertEquals(emptyList(), down.state.value.info.single().links)
        assertEquals("7", up.personRoute(up.state.value.info.single().links.single().credit)?.personId)
    }

    @Test
    fun `shuffle shows its loading title until the queue settles and reports an empty queue`() = runTest {
        scriptShow()
        val gate = CompletableDeferred<Unit>()
        val shuffled = mutableListOf<String>()
        val store = store("show", extra = { deps ->
            DetailDeps(
                deps.client, deps.watchActions, deps.watchState, deps.watchEvents, deps.deletions, deps.play, deps.cardOptions, deps.tv,
                shuffle = { item ->
                    shuffled += item.id
                    PlayQueueLaunch("Shuffle", backgroundScope) {
                        gate.await()
                        PlayQueueResult.Empty
                    }
                },
            )
        })
        runCurrent()
        assertTrue(store.state.value.actions.shuffle)
        store.shuffle()
        runCurrent()
        assertEquals("Shuffle", store.state.value.launching)
        gate.complete(Unit)
        runCurrent()
        assertNull(store.state.value.launching)
        assertEquals(listOf("show"), shuffled)
        assertEquals(T.messages.failedToCreatePlayQueueNoItems, store.state.value.message)
    }

    @Test
    fun `a related title being deleted leaves its row and comes back when refused`() = runTest {
        val other = item("other", MediaKind.MOVIE)
        backend.detail = { _, _ -> ItemWithOnDeck(item("m", MediaKind.MOVIE), null) }
        backend.relatedOf = { listOf(MediaHub("similar", "More Like This", "mixed", listOf(other, item("kept", MediaKind.MOVIE)))) }
        val store = store("m")
        runCurrent()
        val gate = CompletableDeferred<Boolean>()
        backgroundScope.launch { removals.remove(other, RemovedFrom.Server) { gate.await() } }
        runCurrent()
        assertEquals(listOf("kept"), store.state.value.related.single().items.map { it.title })
        gate.complete(false)
        runCurrent()
        assertEquals(listOf("other", "kept"), store.state.value.related.single().items.map { it.title })
    }

    @Test
    fun `a related title shows the watch state marked anywhere`() = runTest {
        val other = item("other", MediaKind.MOVIE)
        backend.detail = { _, _ -> ItemWithOnDeck(item("m", MediaKind.MOVIE), null) }
        backend.relatedOf = { listOf(MediaHub("similar", "More Like This", "mixed", listOf(other))) }
        val store = store("m")
        runCurrent()
        notifier.notifyWatched(other)
        runCurrent()
        assertEquals(true, store.state.value.related.single().items.single().watched)
    }

    @Test
    fun `an episode row keeps its mark once another screen read the episode again`() = runTest {
        scriptShow()
        lateinit var known: WatchStateStore
        val store = store("show", extra = { deps -> deps.also { known = it.watchState } })
        runCurrent()
        val episode = store.episodeItem("s1e1")!!
        notifier.notifyWatched(episode, serverAcknowledged = true)
        runCurrent()
        known.recordObservations(listOf(ObservedRow(episode.copy(viewCount = 1), null)), known.observationWatermark, known.observationEpoch)
        runCurrent()
        assertTrue(store.state.value.episodes!!.rows.first().watched)
    }

    @Test
    fun `episodes on their way while one is watched land with its mark`() = runTest {
        val gate = CompletableDeferred<Unit>()
        scriptShow(hold = mapOf("s1" to gate))
        lateinit var known: WatchStateStore
        val store = store("show", extra = { deps -> deps.also { known = it.watchState } })
        runCurrent()
        val episode = episodes(s1, 3, 0).first()
        notifier.notifyWatched(episode, serverAcknowledged = true)
        runCurrent()
        known.recordObservations(listOf(ObservedRow(episode.copy(viewCount = 1), null)), known.observationWatermark, known.observationEpoch)
        gate.complete(Unit)
        runCurrent()
        assertTrue(store.state.value.episodes!!.rows.first().watched)
    }

    @Test
    fun `a Retry on its way while the item is played lands with the progress`() = runTest {
        val film = item("m", MediaKind.MOVIE) { copy(durationMs = 100_000) }
        backend.detail = { _, _ -> throw MediaServerHttpException(MediaServerHttpErrorType.CONNECTION_ERROR) }
        lateinit var known: WatchStateStore
        val store = store("m", seed = film, extra = { deps -> deps.also { known = it.watchState } })
        runCurrent()
        val gate = CompletableDeferred<Unit>()
        backend.detail = { _, _ -> gate.await(); ItemWithOnDeck(film, null) }
        store.retry()
        runCurrent()
        // The refresh the progress asks for fails; the Retry sent before it is what lands.
        backend.detail = { _, _ -> error("down") }
        notifier.notifyProgress(film, viewOffset = 25_000, isNowWatched = false, serverAcknowledged = true)
        runCurrent()
        known.recordObservations(listOf(ObservedRow(film, null)), known.observationWatermark, known.observationEpoch)
        gate.complete(Unit)
        runCurrent()
        assertNull(store.state.value.loadError)
        assertEquals(25_000, store.menuItem()?.viewOffsetMs)
    }

    @Test
    fun `the held item keeps what was played of it when its own refresh fails and another screen read it`() = runTest {
        backend.detail = { _, _ -> ItemWithOnDeck(item("m", MediaKind.MOVIE) { copy(durationMs = 100_000) }, null) }
        lateinit var known: WatchStateStore
        val store = store("m", extra = { deps -> deps.also { known = it.watchState } })
        runCurrent()
        val film = store.menuItem()!!
        backend.detail = { _, _ -> error("down") }
        notifier.notifyProgress(film, viewOffset = 25_000, isNowWatched = false, serverAcknowledged = true)
        runCurrent()
        known.recordObservations(listOf(ObservedRow(film, null)), known.observationWatermark, known.observationEpoch)
        runCurrent()
        assertEquals(25_000, store.menuItem()?.viewOffsetMs)
    }

    /** The ids of the episode rows shown. */
    private fun rows(store: MediaDetailStore) = store.state.value.episodes!!.rows.map { it.id }

    @Test
    fun `an episode being deleted leaves its row on the shows page and comes back when refused`() = runTest {
        scriptShow()
        val store = store("show")
        runCurrent()
        val shown = rows(store)
        val episode = store.episodeItem(shown.first())!!
        val gate = CompletableDeferred<Boolean>()
        backgroundScope.launch { removals.remove(episode, RemovedFrom.Server) { gate.await() } }
        runCurrent()
        assertFalse(store.state.value.gone)
        assertEquals(shown.drop(1), rows(store))
        gate.complete(false)
        runCurrent()
        assertEquals(shown, rows(store))
    }

    @Test
    fun `an episode or season the server deleted leaves the shows page open without it`() = runTest {
        scriptShow()
        val store = store("show")
        runCurrent()
        val shown = rows(store)
        val push = { gone: MediaItem -> deletions.notify(DeletionEvent(gone.id, serverId, gone.parentChain, gone.kind, origin = DeletionOrigin.SERVER_PUSH)) }
        push(store.episodeItem(shown.first())!!)
        runCurrent()
        assertFalse(store.state.value.gone)
        assertEquals(shown.drop(1), rows(store))

        backend.children = { listOf(s2) }
        push(s1)
        runCurrent()
        assertFalse(store.state.value.gone)
        assertEquals(listOf("s2e1", "s2e2", "s2e3"), rows(store))
    }

    @Test
    fun `a show being deleted leaves an episodes page and comes back when refused`() = runTest {
        val episode = item("e", MediaKind.EPISODE) { copy(parentId = "s1", grandparentId = "show") }
        backend.detail = { _, _ -> ItemWithOnDeck(episode, null) }
        val store = store("e")
        runCurrent()
        val gate = CompletableDeferred<Boolean>()
        backgroundScope.launch { removals.remove(item("show", MediaKind.SHOW), RemovedFrom.Server) { gate.await() } }
        runCurrent()
        assertFalse(store.state.value.gone)
        gate.complete(false)
        runCurrent()
        assertFalse(store.state.value.gone)
        deletions.notifyDeletedItem(item("show", MediaKind.SHOW))
        runCurrent()
        assertTrue(store.state.value.gone)
    }

    @Test
    fun `deleting downloads keeps an offline show to the ones left without asking the server`() = runTest {
        var downloaded = episodes(s1, 2) + episodes(s2, 2)
        offlineSource = object : OfflineDetailSource {
            override suspend fun metadata(serverId: ServerId, itemId: String) = show
            override fun seasons(show: MediaItem) = listOf(s1, s2).filter { season -> downloaded.any { it.parentId == season.id } }
            override fun episodes(show: MediaItem) = downloaded
            override suspend fun onDeck(show: MediaItem) = downloaded.firstOrNull()
            override fun artwork(serverId: ServerId, path: String?) = null
            override suspend fun downloadedVersion(item: MediaItem) = null
        }
        val store = store("show", offline = true)
        runCurrent()
        fun delete(id: String) {
            val episode = store.episodeItem(id)!!
            downloaded = downloaded.filterNot { it.id == id }
            deletions.notifyDeletedItem(episode, isDownloadOnly = true)
            runCurrent()
        }
        delete("s1e1")
        assertEquals(listOf("s1e2"), rows(store))
        assertEquals(2, store.state.value.seasons.size)
        delete("s1e2")
        assertEquals(listOf("s2e1", "s2e2"), rows(store))
        assertFalse(store.state.value.gone)
        assertTrue(backend.calls.none { it.startsWith("fetch") })
    }

    @Test
    fun `a season opened while the server is away can be retried once it is back`() = runTest {
        scriptShow()
        var connected = true
        val store = store("show", extra = {
            DetailDeps({ backend.takeIf { connected } }, it.watchActions, it.watchState, it.watchEvents, it.deletions, it.play, it.cardOptions, false)
        })
        runCurrent()
        connected = false
        store.selectSeason(1)
        runCurrent()
        assertEquals(SectionLoad.ERROR, store.state.value.episodes!!.load)
        connected = true
        store.retryEpisodes()
        runCurrent()
        assertEquals(listOf("s2e1", "s2e2", "s2e3"), rows(store))
    }

    @Test
    fun `deleting a season before the open one keeps the open one`() = runTest {
        scriptShow()
        val s3 = item("s3", MediaKind.SEASON) { copy(index = 3, parentId = "show") }
        backend.children = { listOf(s1, s2, s3) }
        val store = store("show", seasonId = "s2")
        runCurrent()
        backend.children = { listOf(s2, s3) }
        deletions.notifyDeletedItem(s1)
        runCurrent()
        assertEquals("s2", store.state.value.seasons[store.state.value.selectedSeason].id)
        assertEquals(listOf("s2e1", "s2e2", "s2e3"), rows(store))
    }

    @Test
    fun `a title another app deleted leaves the related rows and the shows counts are read again`() = runTest {
        scriptShow()
        backend.relatedOf = { listOf(MediaHub("more", "More", "movie", listOf(item("r1", MediaKind.MOVIE), item("r2", MediaKind.MOVIE)))) }
        val store = store("show")
        runCurrent()
        // What a server's push says: an id, no kind and no parents.
        val push = { id: String -> deletions.notify(DeletionEvent(id, serverId, emptyList(), MediaKind.UNKNOWN, origin = DeletionOrigin.SERVER_PUSH)) }
        push("r1")
        runCurrent()
        assertEquals(listOf("r2"), store.state.value.related.single().items.map { it.title })
        val before = store.state.value.hero
        val detail = backend.detail
        backend.detail = { id, ready -> detail(id, ready).let { it.copy(item = it.item!!.copy(title = "Read again")) } }
        push(rows(store).first())
        runCurrent()
        assertTrue(before != store.state.value.hero, "the show's own details are read again")
    }

    @Test
    fun `deleting the last episode or the only season leaves the empty list`() = runTest {
        scriptShow()
        backend.children = { listOf(s1) }
        val store = store("show")
        runCurrent()
        for (id in rows(store)) {
            deletions.notifyDeletedItem(store.episodeItem(id)!!)
            runCurrent()
        }
        assertFalse(store.state.value.gone)
        assertEquals(SectionLoad.EMPTY, store.state.value.episodes!!.load)

        backend.children = { emptyList() }
        deletions.notifyDeletedItem(s1)
        runCurrent()
        assertFalse(store.state.value.gone)
        assertEquals(SectionLoad.EMPTY, store.state.value.episodes!!.load)
    }

    @Test
    fun `a refused deletion of the only season brings its episodes back`() = runTest {
        scriptShow()
        backend.children = { listOf(s1) }
        val store = store("show")
        runCurrent()
        val gate = CompletableDeferred<Boolean>()
        backgroundScope.launch { removals.remove(s1, RemovedFrom.Server) { gate.await() } }
        runCurrent()
        assertEquals(SectionLoad.EMPTY, store.state.value.episodes!!.load)
        gate.complete(false)
        runCurrent()
        assertEquals(listOf("s1e1", "s1e2", "s1e3"), rows(store))
        assertEquals(SectionLoad.CONTENT, store.state.value.episodes!!.load)
    }

    @Test
    fun `a title deleted while its page is covered leaves when the page shows again`() = runTest {
        backend.detail = { _, _ -> ItemWithOnDeck(item("m", MediaKind.MOVIE), null) }
        val store = store("m")
        runCurrent()
        assertFalse(store.state.value.gone)
        // Nothing collects the store while another screen covers the page.
        deletions.notifyDeletedItem(item("m", MediaKind.MOVIE))
        runCurrent()
        assertTrue(store.state.value.gone)
    }

    /** s1 holds [count] episodes, served [AppendPager.PAGE_SIZE] at a time; s2 three. */
    private fun scriptPagedShow(count: Int, requests: MutableList<Int>) {
        scriptShow()
        val long = episodes(s1, count)
        backend.childrenPage = { id, start, size ->
            if (id == "s1") {
                val from = start ?: 0
                requests.add(from)
                LibraryPage(long.drop(from).take(size ?: long.size), long.size, from)
            } else {
                LibraryPage(episodes(s2, 3), 3, 0)
            }
        }
    }

    @Test
    fun `a deep linked episode is paged to and then focused`() = runTest {
        val requests = mutableListOf<Int>()
        scriptPagedShow(450, requests)
        val store = store("show", seasonId = "s1", episodeId = "s1e420")
        runCurrent()
        assertEquals(listOf(0, 200, 400), requests)
        assertEquals(450, store.state.value.episodes!!.rows.size)
        assertEquals(DetailInitialFocus(episodeId = "s1e420"), store.state.value.initialFocus)
    }

    @Test
    fun `a deep linked episode is paged to past a reload under way`() = runTest {
        val requests = mutableListOf<Int>()
        scriptPagedShow(650, requests)
        val pages = backend.childrenPage
        val third = CompletableDeferred<Unit>()
        val again = CompletableDeferred<Unit>()
        backend.childrenPage = { id, start, size ->
            val held = if (start == 400) third else if (start == 0 && 400 in requests) again else null
            pages(id, start, size).also { held?.await() }
        }
        val store = store("show", seasonId = "s1", episodeId = "s1e620")
        runCurrent()
        // A deletion reads the loaded rows again while the next page is on its way.
        deletions.notify(DeletionEvent("s1e1", serverId, emptyList(), MediaKind.UNKNOWN, origin = DeletionOrigin.SERVER_PUSH))
        runCurrent()
        third.complete(Unit)
        again.complete(Unit)
        runCurrent()
        assertEquals("s1e620", store.state.value.initialFocus?.episodeId)
    }

    @Test
    fun `a related title and a trailer another app deleted are in neither the View all nor Trailer`() = runTest {
        scriptShow()
        backend.extrasOf = { listOf(item("trailer", MediaKind.CLIP) { copy(backend = BackendKind.PLEX, subtype = "trailer") }) }
        backend.relatedOf = { listOf(MediaHub("more", "More", "movie", listOf(item("r1", MediaKind.MOVIE), item("r2", MediaKind.MOVIE)), serverId = "jf")) }
        val store = store("show")
        runCurrent()
        assertTrue(store.state.value.actions.trailer)
        for (id in listOf("r1", "trailer")) deletions.notify(DeletionEvent(id, serverId, emptyList(), MediaKind.UNKNOWN, origin = DeletionOrigin.SERVER_PUSH))
        runCurrent()
        assertFalse(store.state.value.actions.trailer)
        assertEquals(listOf("r2"), store.relatedHub(store.state.value.related.single().id)?.items?.map { it.id })
    }

    @Test
    fun `a deep linked episode that never shows falls back to its season tab`() = runTest {
        val requests = mutableListOf<Int>()
        scriptPagedShow(250, requests)
        val store = store("show", seasonId = "s1", episodeId = "gone")
        runCurrent()
        assertEquals(listOf(0, 200), requests)
        assertEquals(DetailInitialFocus(seasonIndex = 0), store.state.value.initialFocus)
        assertNull(store(id = "show").also { runCurrent() }.state.value.initialFocus)
    }

    @Test
    fun `season chips show a check once watched and the watched share while partly watched`() = runTest {
        scriptShow(watched = 1)
        val partly = s1.copy(leafCount = 3, viewedLeafCount = 1)
        val done = s2.copy(leafCount = 2, viewedLeafCount = 2)
        val unstarted = item("s3", MediaKind.SEASON) { copy(index = 3, parentId = "show", leafCount = 2, viewedLeafCount = 0) }
        val uncounted = item("s4", MediaKind.SEASON) { copy(index = 4, parentId = "show") }
        backend.children = { listOf(partly, done, unstarted, uncounted) }
        val shown = store("show")
        runCurrent()
        assertTrue(shown.state.value.episodes!!.rows.first().watched)
        assertEquals(listOf(false, true, false, false), shown.state.value.seasons.map { it.watched })
        assertEquals(listOf(1.0 / 3, null, null, null), shown.state.value.seasons.map { it.progress })
        val hidden = store("show", options = CardOptions(showWatchedIndicators = false))
        runCurrent()
        assertTrue(hidden.state.value.episodes!!.rows.none { it.watched })
        assertTrue(hidden.state.value.seasons.none { it.watched || it.progress != null }, "${hidden.state.value.seasons}")
    }

    @Test
    fun `an episode marked watched or unwatched moves its season chip`() = runTest {
        scriptShow()
        var serverSeasons = listOf(s1.copy(leafCount = 3, viewedLeafCount = 0), s2)
        backend.children = { serverSeasons }
        val store = store("show")
        runCurrent()
        assertNull(store.state.value.seasons.first().progress)
        val (first, second, third) = episodes(s1, 3)

        serverSeasons = listOf(s1.copy(leafCount = 3, viewedLeafCount = 1), s2)
        notifier.notifyWatched(first)
        runCurrent()
        assertEquals(1.0 / 3, store.state.value.seasons.first().progress)

        serverSeasons = listOf(s1.copy(leafCount = 3, viewedLeafCount = 3), s2)
        notifier.notifyWatched(second)
        notifier.notifyWatched(third)
        runCurrent()
        assertTrue(store.state.value.seasons.first().watched)
        assertNull(store.state.value.seasons.first().progress)

        serverSeasons = listOf(s1.copy(leafCount = 3, viewedLeafCount = 2), s2)
        notifier.notifyWatched(third, isNowWatched = false)
        runCurrent()
        assertFalse(store.state.value.seasons.first().watched)
        assertEquals(2.0 / 3, store.state.value.seasons.first().progress)
        assertEquals(0, store.state.value.selectedSeason)
    }

    @Test
    fun `episode rows follow their downloads`() = runTest {
        scriptShow()
        val ticks = MutableStateFlow(0)
        val statuses = HashMap<String, EpisodeDownloadUi>()
        downloads = object : DetailDownloads {
            override fun spec(item: MediaItem) = flowOf(DownloadButtonSpec(DownloadButtonIcon.entries.first(), null))
            override val changes = ticks
            override fun episodeStatus(episode: MediaItem) = statuses[episode.id]
            override suspend fun press(item: MediaItem, client: com.edde746.plezy.backend.MediaBackend, fallbackVersions: List<MediaVersion>?) = null
        }
        val store = store("show")
        runCurrent()
        assertTrue(store.state.value.episodes!!.rows.all { it.download == null })
        statuses["s1e2"] = EpisodeDownloadUi(DownloadedMediaStatus.DOWNLOADING, 0.4f, queueing = false)
        ticks.value = 1
        runCurrent()
        assertEquals(0.4f, store.state.value.episodes!!.rows[1].download?.progress)
        assertNull(store.state.value.episodes!!.rows[0].download)
    }

    @Test
    fun `a downloaded episode shows its resume progress`() = runTest {
        val halfway = episodes(s1, 1).single().copy(durationMs = 40 * 60_000, viewOffsetMs = 20 * 60_000)
        offlineSource = object : OfflineDetailSource {
            override suspend fun metadata(serverId: ServerId, itemId: String) = show
            override fun seasons(show: MediaItem) = listOf(s1)
            override fun episodes(show: MediaItem) = listOf(halfway)
            override suspend fun onDeck(show: MediaItem) = null
            override fun artwork(serverId: ServerId, path: String?) = null
            override suspend fun downloadedVersion(item: MediaItem) = null
        }
        val store = store("show", offline = true)
        runCurrent()
        assertEquals(0.5, store.state.value.episodes!!.rows.single().progress)
    }

    @Test
    fun `a route naming a season opens its show with that season selected`() = runTest {
        scriptShow()
        val fetched = mutableListOf<String>()
        backend.detail = { id, ready ->
            fetched += id
            val found = if (id == "s2") s2 else show
            ready?.invoke(found)
            ItemWithOnDeck(found, null)
        }
        val store = store("s2", seed = s2)
        runCurrent()
        val state = store.state.value
        assertEquals(MediaKind.SHOW, state.kind)
        assertEquals("show", state.hero!!.title)
        assertEquals(1, state.selectedSeason)
        assertEquals(listOf("s2e1", "s2e2", "s2e3"), state.episodes!!.rows.map { it.id })
        assertEquals(listOf("s2", "show"), fetched)
        assertEquals("show", store.seriesId())
    }

    @Test
    fun `an episode naming only its season opens the show at that season and episode`() = runTest {
        scriptShow()
        backend.detail = { id, _ -> ItemWithOnDeck(if (id == "s2") s2 else show, null) }
        val store = store("s2", episodeId = "s2e2")
        runCurrent()
        val state = store.state.value
        assertEquals(MediaKind.SHOW, state.kind)
        assertEquals(1, state.selectedSeason)
        assertEquals("s2e2", state.initialFocus?.episodeId)
    }

    @Test
    fun `a downloaded season opens its downloaded show at that season`() = runTest {
        val rows = episodes(s1, 1) + episodes(s2, 2)
        offlineSource = object : OfflineDetailSource {
            override suspend fun metadata(serverId: ServerId, itemId: String) = if (itemId == "s2") s2 else show
            override fun seasons(show: MediaItem) = listOf(s1, s2)
            override fun episodes(show: MediaItem) = rows
            override suspend fun onDeck(show: MediaItem) = null
            override fun artwork(serverId: ServerId, path: String?) = null
            override suspend fun downloadedVersion(item: MediaItem) = null
        }
        val store = store("s2", offline = true)
        runCurrent()
        val state = store.state.value
        assertEquals(MediaKind.SHOW, state.kind)
        assertEquals(1, state.selectedSeason)
        assertEquals(listOf("s2e1", "s2e2"), state.episodes!!.rows.map { it.id })
    }

    @Test
    fun `a jellyfin show of one season lists its episodes without season tabs`() = runTest {
        backend.detail = { _, _ -> ItemWithOnDeck(show, null) }
        backend.children = { listOf(s1) }
        backend.childrenPage = { _, _, _ ->
            val rows = episodes(s1, 2)
            LibraryPage(rows, rows.size, 0)
        }
        val single = store("show")
        runCurrent()
        assertTrue(single.state.value.seasons.isEmpty())
        assertEquals(listOf("s1e1", "s1e2"), single.state.value.episodes!!.rows.map { it.id })

        scriptShow()
        val two = store("show")
        runCurrent()
        assertEquals(2, two.state.value.seasons.size)
    }

    @Test
    fun `on tv the seasons beside the selected one load their first page and elsewhere only the selected one does`() = runTest {
        val s3 = item("s3", MediaKind.SEASON) { copy(index = 3, parentId = "show") }
        val requested = mutableListOf<String>()
        backend.detail = { _, _ -> ItemWithOnDeck(show, null) }
        backend.children = { listOf(s1, s2, s3) }
        backend.childrenPage = { id, _, _ ->
            requested += id
            val rows = episodes(listOf(s1, s2, s3).single { it.id == id }, 2)
            LibraryPage(rows, rows.size, 0)
        }
        store("show", seasonId = "s2", tv = true)
        runCurrent()
        assertEquals(setOf("s1", "s2", "s3"), requested.toSet())

        requested.clear()
        store("show", seasonId = "s2")
        runCurrent()
        assertEquals(listOf("s2"), requested)
    }

    @Test
    fun `the hero drops the ratings region and shows an edition only for plex`() = runTest {
        val movie = item("m", MediaKind.MOVIE) { copy(contentRating = "us/PG-13", durationMs = 5_400_000, year = 1999, editionTitle = "Director's Cut") }
        backend.detail = { _, _ -> ItemWithOnDeck(movie, null) }
        val jellyfin = store("m")
        runCurrent()
        val hero = jellyfin.state.value.hero!!
        assertEquals(listOf("1999", "PG-13", formatDurationTextual(5_400_000L)), hero.metadata)
        assertNull(hero.edition)

        backend.detail = { _, _ -> ItemWithOnDeck(movie.copy(backend = BackendKind.PLEX), null) }
        val plex = store("m")
        runCurrent()
        assertEquals("Director's Cut", plex.state.value.hero!!.edition)
    }

    @Test
    fun `a season mark fetches the show and its seasons again and keeps the selected season`() = runTest {
        scriptShow()
        var detailFetches = 0
        var seasonFetches = 0
        backend.detail = { _, _ ->
            detailFetches++
            ItemWithOnDeck(if (detailFetches > 1) show.copy(title = "Fresh") else show, null)
        }
        backend.children = {
            seasonFetches++
            listOf(s1, s2)
        }
        val store = store("show", seasonId = "s2")
        runCurrent()

        notifier.notifyWatched(s1)
        runCurrent()
        assertEquals(2, detailFetches)
        assertEquals(2, seasonFetches)
        assertEquals("Fresh", store.state.value.hero!!.title)
        assertEquals(1, store.state.value.selectedSeason)
    }

    @Test
    fun `a season marked watched elsewhere clears its episodes progress`() = runTest {
        backend.detail = { _, _ -> ItemWithOnDeck(show, null) }
        backend.children = { listOf(s1, s2) }
        backend.childrenPage = { id, _, _ ->
            val season = if (id == "s1") s1 else s2
            val rows = episodes(season, 2).map { it.copy(durationMs = 40 * 60_000, viewOffsetMs = 10 * 60_000) }
            LibraryPage(rows, rows.size, 0)
        }
        val store = store("show")
        runCurrent()
        assertEquals(0.25, store.state.value.episodes!!.rows.first().progress)

        notifier.notifyWatched(s1)
        runCurrent()
        val rows = store.state.value.episodes!!.rows
        assertTrue(rows.all { it.watched && (it.progress ?: 0.0) == 0.0 }, "$rows")
    }

    @Test
    fun `a movie the server marked watched when its playback stopped shows watched not resume`() = runTest {
        // The server turns a short item watched wherever it stops; the playback's last report said 44 s of 60.
        val movie = item("m", MediaKind.MOVIE) { copy(durationMs = 60_000) }
        var server = movie
        var reads = 0
        backend.detail = { _, _ ->
            reads++
            ItemWithOnDeck(server, null)
        }
        val store = store("m")
        runCurrent()

        playing.value = movie.globalKey
        notifier.notifyProgress(movie, viewOffset = 30_000, isNowWatched = false, serverAcknowledged = true)
        runCurrent()
        assertTrue(store.state.value.actions.resume)
        assertEquals(1, reads, "nothing is read again while it plays")

        playing.value = null
        server = movie.copy(viewCount = 1)
        notifier.notifyProgress(movie, viewOffset = 44_000, isNowWatched = false, serverAcknowledged = true)
        runCurrent()
        assertEquals(2, reads)
        assertFalse(store.state.value.actions.resume)
        assertTrue(store.state.value.actions.watched)
    }

    @Test
    fun `back from playing an episode its rows and seasons show what the server holds`() = runTest {
        val (first, second, third) = episodes(s1, 3).map { it.copy(durationMs = 90_000) }
        var serverRows = listOf(first.copy(viewCount = 1), second, third.copy(viewCount = 1))
        val season1 = s1.copy(leafCount = 3, viewedLeafCount = 2)
        var serverSeasons = listOf(season1, s2.copy(leafCount = 2, viewedLeafCount = 0))
        var reads = 0
        backend.detail = { _, _ -> ItemWithOnDeck(show, null) }
        backend.children = { serverSeasons }
        backend.childrenPage = { id, _, _ ->
            val rows = if (id == "s1") serverRows.also { reads++ } else episodes(s2, 2)
            LibraryPage(rows, rows.size, 0)
        }
        val store = store("show")
        runCurrent()

        playing.value = third.globalKey
        notifier.notifyProgress(third, viewOffset = 20_000, isNowWatched = false, serverAcknowledged = true)
        runCurrent()
        assertEquals(1, reads, "nothing is read again while the episode plays")

        // The server kept Episode 3 watched (it is short); Episode 2 and Season 2 changed elsewhere meanwhile.
        serverRows = listOf(serverRows[0], second.copy(viewOffsetMs = 45_000), serverRows[2])
        serverSeasons = listOf(season1, s2.copy(leafCount = 2, viewedLeafCount = 2))
        playing.value = null
        notifier.notifyProgress(third, viewOffset = 20_000, isNowWatched = false, serverAcknowledged = true)
        runCurrent()
        val rows = store.state.value.episodes!!.rows
        assertTrue(rows[2].watched && rows[2].progress == null, "$rows")
        assertEquals(0.5, rows[1].progress)
        assertTrue(store.state.value.seasons[1].watched)
        assertEquals(0, store.state.value.selectedSeason)
    }

    @Test
    fun `a show whose episode turned watched as it played offers the next one once the playback ends`() = runTest {
        val (first, second) = episodes(s1, 3)
        // The server's on-deck episode: the one playing until its playback ends.
        var serverOnDeck = first
        backend.detail = { _, _ -> ItemWithOnDeck(show, serverOnDeck) }
        backend.children = { listOf(s1, s2) }
        backend.childrenPage = { id, _, _ ->
            val rows = episodes(if (id == "s1") s1 else s2, 3)
            LibraryPage(rows, rows.size, 0)
        }
        val store = store("show")
        runCurrent()
        assertEquals("S1 E1", store.state.value.actions.playLabel)

        // It crosses into watched as it plays; its last report, once watched, brings no event.
        playing.value = first.globalKey
        notifier.notifyWatched(first)
        runCurrent()
        assertEquals("S1 E1", store.state.value.actions.playLabel, "the server still had it on deck")

        serverOnDeck = second
        playing.value = null
        runCurrent()
        assertEquals("S1 E2", store.state.value.actions.playLabel)
        assertTrue(store.state.value.episodes!!.rows.single { it.onDeck }.id == "s1e2")
    }

    @Test
    fun `a show reads its next episode only once the ended playbacks last reports are in`() = runTest {
        val (first, second) = episodes(s1, 3)
        var serverOnDeck = first
        var reads = 0
        backend.detail = { _, _ ->
            reads++
            ItemWithOnDeck(show, serverOnDeck)
        }
        backend.children = { listOf(s1, s2) }
        backend.childrenPage = { id, _, _ ->
            val rows = episodes(if (id == "s1") s1 else s2, 3)
            LibraryPage(rows, rows.size, 0)
        }
        val store = store("show")
        runCurrent()
        playing.value = first.globalKey
        notifier.notifyWatched(first)
        runCurrent()
        val readsWhilePlaying = reads

        // The player closed; its stopped report (which has the server move on) is still on its way.
        val reportsIn = CompletableDeferred<Unit>()
        awaitPlaybackReports = { reportsIn.await() }
        playing.value = null
        runCurrent()
        assertEquals(readsWhilePlaying, reads, "nothing is read before the server took the playback's end")

        serverOnDeck = second
        reportsIn.complete(Unit)
        runCurrent()
        assertEquals("S1 E2", store.state.value.actions.playLabel)
    }

    @Test
    fun `an older refresh landing after a newer one leaves the newer next episode`() = runTest {
        val (first, second, third) = episodes(s1, 3)
        val answers = ArrayDeque<CompletableDeferred<ItemWithOnDeck>>()
        backend.detail = { _, _ -> answers.removeFirstOrNull()?.await() ?: ItemWithOnDeck(show, first) }
        backend.children = { listOf(s1, s2) }
        backend.childrenPage = { id, _, _ ->
            val rows = episodes(if (id == "s1") s1 else s2, 3)
            LibraryPage(rows, rows.size, 0)
        }
        val store = store("show")
        runCurrent()
        assertEquals("S1 E1", store.state.value.actions.playLabel)

        val older = CompletableDeferred<ItemWithOnDeck>()
        val newer = CompletableDeferred<ItemWithOnDeck>()
        answers += older
        answers += newer
        notifier.notifyWatched(first)
        runCurrent()
        notifier.notifyWatched(second)
        runCurrent()
        newer.complete(ItemWithOnDeck(show, third))
        runCurrent()
        older.complete(ItemWithOnDeck(show, second))
        runCurrent()
        assertEquals("S1 E3", store.state.value.actions.playLabel)
    }

    @Test
    fun `a mark made just before leaving the screen still reaches the server and every screen`() = runTest {
        backend.detail = { _, _ -> ItemWithOnDeck(item("m", MediaKind.MOVIE), null) }
        val answer = CompletableDeferred<Unit>()
        backend.markWatchedHandler = { answer.await() }
        val events = mutableListOf<com.edde746.plezy.servers.WatchStateEvent>()
        backgroundScope.launch { notifier.events.collect { events += it } }
        val store = store("m")
        runCurrent()
        store.toggleWatched()
        runCurrent()
        store.close()
        answer.complete(Unit)
        runCurrent()
        assertTrue(events.any { it.itemId == "m" && it.serverAcknowledged && it.changeType == com.edde746.plezy.servers.WatchStateChangeType.WATCHED }, "$events")
    }

    @Test
    fun `a download pressed just before leaving the screen still goes ahead`() = runTest {
        val answer = CompletableDeferred<Unit>()
        var queued = false
        downloads = object : DetailDownloads {
            override fun spec(item: MediaItem) = flowOf(DownloadButtonSpec(DownloadButtonIcon.entries.first(), null))
            override val changes = flowOf(Unit)
            override fun episodeStatus(episode: MediaItem): EpisodeDownloadUi? = null
            override suspend fun press(item: MediaItem, client: com.edde746.plezy.backend.MediaBackend, fallbackVersions: List<MediaVersion>?): DownloadFeedback? {
                answer.await()
                queued = true
                return null
            }
        }
        backend.detail = { _, _ -> ItemWithOnDeck(item("m", MediaKind.MOVIE), null) }
        val store = store("m")
        runCurrent()
        store.pressDownload()
        runCurrent()
        store.close()
        answer.complete(Unit)
        runCurrent()
        assertTrue(queued)
    }

    @Test
    fun `a plex show asks for its seasons and its library prefs together and failed prefs still list the seasons`() = runTest {
        val prefsGate = CompletableDeferred<Unit>()
        val asked = mutableListOf<String>()
        otherClient = testPlexClient({ request ->
            val path = request.url.encodedPath
            asked += path
            when (path) {
                "/library/metadata/show" -> jsonResponse(
                    """{"MediaContainer":{"Metadata":[{"ratingKey":"show","key":"/library/metadata/show/children","type":"show","title":"Show",
                      "librarySectionID":4,"librarySectionTitle":"TV","childCount":2}]}}""",
                )
                "/library/metadata/show/children" -> jsonResponse(
                    """{"MediaContainer":{"size":2,"Metadata":[{"ratingKey":"s1","type":"season","title":"Season 1","index":1,"parentRatingKey":"show"},
                      {"ratingKey":"s2","type":"season","title":"Season 2","index":2,"parentRatingKey":"show"}]}}""",
                )
                "/library/sections/4/prefs" -> {
                    prefsGate.await()
                    jsonResponse("{}", status = 500)
                }
                else -> jsonResponse("""{"MediaContainer":{}}""")
            }
        })
        val store = store("show")
        runCurrent()
        assertTrue("/library/metadata/show/children" in asked, "$asked")
        assertTrue("/library/sections/4/prefs" in asked, "$asked")
        assertTrue(store.state.value.seasons.isEmpty(), "the seasons wait for the prefs")

        prefsGate.complete(Unit)
        advanceTimeBy(1.minutes)
        runCurrent()
        assertEquals(2, store.state.value.seasons.size)
        val season = store.seasonItem("s1")!!
        assertEquals("server-1", season.serverId)
        assertEquals("Test Server", season.serverName)
        assertEquals("4", season.libraryId)
        assertEquals("TV", season.libraryTitle)
    }

    @Test
    fun `seasons that fail to load say so and a retry loads them`() = runTest {
        scriptShow()
        var fail = true
        backend.children = { if (fail) error("down") else listOf(s1, s2) }
        val store = store("show")
        runCurrent()
        assertEquals(SectionLoad.ERROR, store.state.value.seasonsLoad)
        assertTrue(store.state.value.seasons.isEmpty())

        fail = false
        store.retrySeasons()
        runCurrent()
        assertEquals(SectionLoad.CONTENT, store.state.value.seasonsLoad)
        assertEquals(2, store.state.value.seasons.size)
        assertEquals(listOf("s1e1", "s1e2", "s1e3"), store.state.value.episodes!!.rows.map { it.id })
    }
}
