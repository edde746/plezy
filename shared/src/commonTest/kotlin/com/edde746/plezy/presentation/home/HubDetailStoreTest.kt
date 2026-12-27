package com.edde746.plezy.presentation.home

import com.edde746.plezy.backend.FakeMediaBackend
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.LibraryPage
import com.edde746.plezy.model.MediaHub
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.MediaSort
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.presentation.browse.CardOptions
import com.edde746.plezy.presentation.browse.SortMenu
import com.edde746.plezy.presentation.metadata.EditedItem
import com.edde746.plezy.servers.DeletionEvent
import com.edde746.plezy.servers.DeletionNotifier
import com.edde746.plezy.servers.DeletionOrigin
import com.edde746.plezy.servers.ObservedRow
import com.edde746.plezy.servers.RemovalNotifier
import com.edde746.plezy.servers.RemovedFrom
import com.edde746.plezy.servers.WatchStateChangeType
import com.edde746.plezy.servers.WatchStateEvent
import com.edde746.plezy.servers.WatchStateNotifier
import com.edde746.plezy.servers.WatchStateStore
import com.edde746.plezy.strings.T
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.launch

private fun item(index: Int, backend: BackendKind, libraryId: String? = null) = MediaItem(
    id = "item_$index",
    backend = backend,
    kind = MediaKind.MOVIE,
    title = "Item $index",
    libraryId = libraryId,
    serverId = "server_1",
)

/** A server holding [items] for every hub, recording each page asked for; its pages leave [hidden] rows out. */
private class HubServer(var all: List<MediaItem>, backend: BackendKind, private val hidden: Set<MediaItem> = emptySet()) :
    FakeMediaBackend("server_1", backend) {
    val starts = mutableListOf<Int?>()
    val sizes = mutableListOf<Int?>()
    var sortOptions: List<MediaSort> = emptyList()
    var sortRequests = 0
    var failAt: Int? = null
    var onPage: (start: Int) -> Unit = {}
    var gate: CompletableDeferred<Unit>? = null

    override suspend fun fetchMoreHubItemsPage(hubId: String, start: Int?, size: Int?): LibraryPage<MediaItem> {
        starts += start
        sizes += size
        val from = start ?: 0
        gate?.await()
        check(from != failAt) { "500" }
        val rows = all.drop(from).take(size ?: all.size)
        return LibraryPage(rows - hidden, all.size, from, rowCount = rows.size).also { onPage(from) }
    }

    override suspend fun fetchSortOptions(libraryId: String, libraryType: String?): List<MediaSort> {
        sortRequests++
        return sortOptions
    }
}

private fun TestScope.storeScope() = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))

private fun TestScope.store(hub: MediaHub, server: HubServer?, loadItems: (suspend () -> List<MediaItem>)? = null) =
    HubDetailStore(hub, { server }, loadItems, { CardOptions() }, storeScope())

class HubDetailStoreTest {
    @Test
    fun aJellyfinHubAdvancesByTheRawPageAfterDroppingOtherLibraries() = runTest {
        val items = List(205) { item(it, BackendKind.JELLYFIN, libraryId = if (it % 2 == 0) "7" else "8") }
        val server = HubServer(items, BackendKind.JELLYFIN)

        val store = store(MediaHub("home.continue", "Recent", "movie", items.take(5), size = items.size, more = true, libraryId = "7", serverId = "server_1"), server)

        assertEquals(listOf<Int?>(0, 200), server.starts)
        val titles = store.state.value.items.map { it.title }
        assertTrue("Item 204" in titles)
        assertFalse("Item 203" in titles)
        assertFalse(store.state.value.loading)
        assertFalse(store.state.value.pageFailed)
    }

    @Test
    fun jellyfinRecentlyAddedFetchesEachPageOnlyAsTheUserReachesTheEnd() = runTest {
        val items = List(450) { item(it, BackendKind.JELLYFIN) }
        val server = HubServer(items, BackendKind.JELLYFIN)
        val store = store(MediaHub("home.recent", "Recently Added", "mixed", items.take(20), size = items.size, more = true, serverId = "server_1"), server)
        assertEquals(listOf<Int?>(0), server.starts)
        assertEquals(listOf<Int?>(200), server.sizes)

        store.nearEnd()
        assertEquals(listOf<Int?>(0, 200), server.starts)
        store.nearEnd()
        store.nearEnd()

        assertEquals(listOf<Int?>(0, 200, 400), server.starts)
        assertEquals(listOf<Int?>(200, 200, 200), server.sizes)
        assertEquals("Item 449", store.state.value.items.last().title)
    }

    @Test
    fun aPageThatLandsKeepsTheCardsMadeBeforeIt() = runTest {
        val items = List(450) { item(it, BackendKind.JELLYFIN) }
        val server = HubServer(items, BackendKind.JELLYFIN)
        val store = store(MediaHub("home.recent", "Recently Added", "mixed", items.take(20), size = items.size, more = true, serverId = "server_1"), server)
        val first = store.state.value.cards

        store.nearEnd()

        assertEquals(400, store.state.value.cards.size)
        first.forEachIndexed { index, card -> assertSame(card, store.state.value.cards[index]) }
    }

    @Test
    fun aPlexHubAsksForEachPageOnceCountingTheRowsItLeavesOut() = runTest {
        val items = List(205) { item(it, BackendKind.PLEX) }
        val server = HubServer(items, BackendKind.PLEX, hidden = items.slice(3..4).toSet())

        val store = store(MediaHub("/hubs/home/recentlyAdded", "Recently Added", "movie", items.take(5), size = items.size, more = true, serverId = "server_1"), server)
        assertEquals(listOf<Int?>(0), server.starts, "a hub can hold a whole library: the next page waits for the user")
        store.nearEnd()

        assertEquals(listOf<Int?>(0, 200), server.starts)
        assertEquals(items - items.slice(3..4).toSet(), store.state.value.items)
        assertEquals(203, store.state.value.cards.size)
    }

    @Test
    fun aSortPickedInAPlexHubReadsTheRestAndOrdersAllOfIt() = runTest {
        val items = List(450) { item(it, BackendKind.PLEX).copy(year = 2000 - it) }
        val server = HubServer(items, BackendKind.PLEX)
        val store = store(MediaHub("hub", "Hub", "movie", items.take(5), size = items.size, more = true, serverId = "server_1"), server)

        store.setSort(store.state.value.sortMenu.sorts.first { it.key == "year" }, descending = false)

        assertEquals(listOf<Int?>(0, 200, 400), server.starts)
        assertEquals(items.reversed(), store.state.value.items)
    }

    @Test
    fun aSortPickedWhileAPageIsOnItsWayStillReadsTheRest() = runTest {
        val items = List(450) { item(it, BackendKind.PLEX).copy(year = 2000 - it) }
        val server = HubServer(items, BackendKind.PLEX)
        val store = store(MediaHub("hub", "Hub", "movie", items.take(5), size = items.size, more = true, serverId = "server_1"), server)
        val gate = CompletableDeferred<Unit>()
        server.gate = gate
        store.nearEnd()
        store.setSort(store.state.value.sortMenu.sorts.first { it.key == "year" }, descending = false)

        gate.complete(Unit)

        assertEquals(listOf<Int?>(0, 200, 400), server.starts)
        assertEquals(items.reversed(), store.state.value.items)
    }

    @Test
    fun aDeletionWhileASortReadsTheRestLeavesItReadingOn() = runTest {
        val items = List(450) { item(it, BackendKind.PLEX).copy(year = 2000 - it) }
        val server = HubServer(items, BackendKind.PLEX)
        val deletions = DeletionNotifier()
        val store = HubDetailStore(
            MediaHub("hub", "Hub", "movie", items.take(5), size = items.size, more = true, serverId = "server_1"),
            { server }, null, { CardOptions() }, storeScope(), deletions = deletions.events,
        )
        val gate = CompletableDeferred<Unit>()
        server.gate = gate
        store.setSort(store.state.value.sortMenu.sorts.first { it.key == "year" }, descending = false)
        server.all = items.drop(1)
        deletions.notifyDeletedItem(items[0])
        runCurrent()

        gate.complete(Unit)

        assertEquals(items.drop(1).reversed(), store.state.value.items)
    }

    @Test
    fun aPlexSectionHubSortsByItsOwnFieldsAndHidesTheOnesItCannotHonour() = runTest {
        fun played(id: String, title: String, plays: Int) =
            MediaItem(id = id, backend = BackendKind.PLEX, kind = MediaKind.MOVIE, title = title, viewCount = plays, serverId = "server_1")
        val items = listOf(played("a", "Alpha", 1), played("b", "Bravo", 3), played("c", "Charlie", 2))
        val server = HubServer(items, BackendKind.PLEX)
        server.sortOptions = listOf(
            MediaSort("titleSort", "Title", "titleSort:desc", "asc"),
            MediaSort("viewCount", "Plays", "viewCount:desc", "desc"),
            MediaSort("mediaHeight", "Resolution", "mediaHeight:desc", "desc"),
        )
        val store = store(MediaHub("/hubs/sections/1/recentlyAdded", "Hub", "movie", items, size = items.size, serverId = "server_1"), server)

        assertEquals(listOf("Title", "Plays"), store.state.value.sortMenu.sorts.map { it.title })
        store.setSort(store.state.value.sortMenu.sorts[1], descending = true)
        assertEquals(listOf("Bravo", "Charlie", "Alpha"), store.state.value.items.map { it.title })
        assertEquals(listOf("Bravo", "Charlie", "Alpha"), store.state.value.cards.map { it.title })

        store.setSort(null, descending = false)
        assertEquals(listOf("Alpha", "Bravo", "Charlie"), store.state.value.items.map { it.title })
    }

    @Test
    fun everySupportedSortKeyOrdersByItsOwnFieldAndAnyOtherByTitle() = runTest {
        val base = listOf("Zulu", "Yankee", "Xray").mapIndexed { i, title ->
            MediaItem(id = "x$i", backend = BackendKind.PLEX, kind = MediaKind.MOVIE, title = title, serverId = "server_1")
        }
        // Each key ranks x0 < x1 < x2 by its own field, against the titles' order.
        val rank: Map<String, (MediaItem, Int) -> MediaItem> = mapOf(
            "titleSort" to { item, n -> item.copy(titleSort = "a$n") },
            "title" to { item, n -> item.copy(title = "abc"[n].toString()) },
            "addedAt" to { item, n -> item.copy(addedAt = n.toLong()) },
            "year" to { item, n -> item.copy(year = 2000 + n) },
            "originallyAvailableAt" to { item, n -> if (n == 0) item.copy(year = 1999) else item.copy(originallyAvailableAt = "200$n-01-01") },
            "rating" to { item, n -> item.copy(rating = n.toDouble()) },
            "userRating" to { item, n -> item.copy(userRating = n.toDouble()) },
            "contentRating" to { item, n -> item.copy(contentRating = listOf("G", "PG", "R")[n]) },
            "duration" to { item, n -> item.copy(durationMs = n * 60_000L) },
            "viewOffset" to { item, n -> item.copy(viewOffsetMs = n * 1_000L) },
            "viewCount" to { item, n -> item.copy(viewCount = n) },
            "lastViewedAt" to { item, n -> item.copy(lastViewedAt = n.toLong()) },
            "unviewedLeafCount" to { item, n -> item.copy(kind = MediaKind.SHOW, leafCount = 10, viewedLeafCount = 10 - n) },
        )
        for ((key, apply) in rank) {
            val ranked = base.mapIndexed { n, item -> apply(item, n) }
            val store = store(MediaHub("home.recent", "Recent", "movie", listOf(ranked[2], ranked[0], ranked[1]), size = 3, serverId = "server_1"), null)
            store.setSort(MediaSort(key, key), descending = false)
            assertEquals(listOf("x0", "x1", "x2"), store.state.value.items.map { it.id }, key)
            store.setSort(MediaSort(key, key), descending = true)
            assertEquals(listOf("x2", "x1", "x0"), store.state.value.items.map { it.id }, "$key descending")
        }
        val store = store(MediaHub("home.recent", "Recent", "movie", base, size = 3, serverId = "server_1"), null)
        store.setSort(MediaSort("mediaHeight", "Resolution"), descending = false)
        assertEquals(listOf("Xray", "Yankee", "Zulu"), store.state.value.items.map { it.title })
    }

    @Test
    fun continueWatchingLoadsItsWholeListOnceWithTheDefaultSorts() = runTest {
        val preview = List(20) { item(it, BackendKind.PLEX) }
        var loads = 0
        val store = store(HomeStore.continueWatchingHub(preview, more = true), null) {
            loads++
            List(30) { item(it, BackendKind.PLEX) }
        }

        assertEquals(1, loads)
        assertEquals(30, store.state.value.items.size)
        assertEquals(listOf("titleSort", "year", "addedAt", "rating"), store.state.value.sortMenu.sorts.map { it.key })
    }

    @Test
    fun aRecentlyAddedViewAllShowsDateAddedNewestFirstAsItsOwnOrder() = runTest {
        val items = List(3) { item(it, BackendKind.JELLYFIN) }
        val server = HubServer(items, BackendKind.JELLYFIN)
        val store = store(MediaHub("home.recent", "Recent", "movie", items, size = 3, serverId = "server_1"), server)
        val menu = store.state.value.sortMenu

        assertEquals(null, menu.sort, "nothing picked: the server's order")
        assertEquals("addedAt" to true, menu.shown?.key to menu.shownDescending)
        assertEquals(listOf(T.libraries.descending, T.hubDetail.dateAdded), menu.rows.filter { it.selected }.map { it.label })

        store.pickSort(menu.rows.indexOfFirst { it.name == SortMenu.ASCENDING })
        assertEquals("addedAt" to false, store.state.value.sortMenu.sort?.key to store.state.value.sortMenu.descending)
    }

    @Test
    fun aHubsOwnOrderIsTheOneItsKeyOrIdentifierNames() {
        fun order(id: String, identifier: String? = null) = HubDetailStore.ownOrder(MediaHub(id, "Hub", "movie", emptyList(), identifier = identifier))
        assertEquals("addedAt" to true, order("/hubs/home/recentlyAdded?type=1&sectionID=1"))
        assertEquals("addedAt" to true, order("/hubs/sections/1", identifier = "movie.recentlyadded"))
        assertEquals("addedAt" to true, order("library.7.latestalbums"))
        assertEquals("rating" to true, order("/library/sections/1/all?type=1&sort=rating:desc"))
        assertEquals("titleSort" to false, order("/library/sections/1/all?sort=titleSort"))
        assertEquals(null, order("home.continue"), "Continue Watching keeps an order of its own")
        assertEquals(null, order("/hubs/promoted", identifier = "home.ondeck"))
    }

    @Test
    fun aHubWithoutMoreShowsItsPreviewAndFetchesNothing() = runTest {
        val items = List(3) { item(it, BackendKind.JELLYFIN) }
        val server = HubServer(items, BackendKind.JELLYFIN)

        val store = store(MediaHub("home.recent", "Recent", "movie", items, size = 3, serverId = "server_1"), server)

        assertTrue(server.starts.isEmpty())
        assertEquals(0, server.sortRequests)
        assertEquals(3, store.state.value.items.size)
        assertFalse(store.state.value.loading)
    }

    @Test
    fun continueWatchingDropsARemovedItemAndLoadsItsListAgain() = runTest {
        val items = List(3) { item(it, BackendKind.PLEX) }
        var loads = 0
        var remaining = items
        val events = MutableSharedFlow<WatchStateEvent>(extraBufferCapacity = 4)
        val store = HubDetailStore(
            MediaHub("continueWatching", "Continue Watching", "mixed", items, size = 3),
            client = { null },
            loadItems = { loads++; remaining },
            cardOptions = { CardOptions() },
            parentScope = storeScope(),
            watchStates = events,
        )
        remaining = items.drop(1)
        events.emit(WatchStateEvent("item_0", ServerId("server_1"), WatchStateChangeType.REMOVED_FROM_CONTINUE_WATCHING, emptyList()))
        assertEquals(1, loads)
        assertEquals(listOf("Item 1", "Item 2"), store.state.value.items.map { it.title })

        events.emit(WatchStateEvent("item_9", ServerId("server_1"), WatchStateChangeType.REMOVED_FROM_CONTINUE_WATCHING, emptyList()))
        assertEquals(1, loads, "an item the list doesn't hold changes nothing")
    }

    @Test
    fun theHubSettlesOnceItsFirstLoadEndsAndStaysSettledThroughALaterLoad() = runTest {
        val items = List(3) { item(it, BackendKind.PLEX) }
        var gate = CompletableDeferred<Unit>()
        val events = MutableSharedFlow<WatchStateEvent>(extraBufferCapacity = 4)
        val store = HubDetailStore(
            MediaHub("continueWatching", "Continue Watching", "mixed", items, size = 3, more = true),
            client = { null },
            loadItems = { gate.await(); items.drop(1) },
            cardOptions = { CardOptions() },
            parentScope = storeScope(),
            watchStates = events,
        )
        assertFalse(store.state.value.settled, "the preview while the hub loads")
        gate.complete(Unit)
        assertTrue(store.state.value.settled)

        gate = CompletableDeferred()
        events.emit(WatchStateEvent("item_1", ServerId("server_1"), WatchStateChangeType.REMOVED_FROM_CONTINUE_WATCHING, emptyList()))
        assertTrue(store.state.value.loading)
        assertTrue(store.state.value.settled, "a later load keeps the page")
        gate.complete(Unit)
    }

    @Test
    fun aFailedFirstLoadSettlesTheHub() = runTest {
        val items = List(3) { item(it, BackendKind.PLEX) }
        val store = store(HomeStore.continueWatchingHub(items, more = true), null) { error("offline") }

        assertTrue(store.state.value.settled)
        assertNotNull(store.state.value.error)
    }

    @Test
    fun anEditedItemIsFetchedAgainAndSwappedIn() = runTest {
        val items = List(2) { item(it, BackendKind.PLEX) }
        val server = HubServer(items, BackendKind.PLEX)
        server.items = { id -> items.first { it.id == id }.copy(title = "Edited") }
        val edits = MutableSharedFlow<EditedItem>(extraBufferCapacity = 4)
        val store = HubDetailStore(MediaHub("home.recent", "Recent", "movie", items, size = 2, serverId = "server_1"), { server }, null, { CardOptions() }, storeScope(), edited = edits)

        edits.emit(EditedItem(ServerId("server_1"), "item_1"))

        assertEquals(listOf("Item 0", "Edited"), store.state.value.items.map { it.title })
    }

    @Test
    fun anItemMarkedWatchedOrUnwatchedIsFetchedAgainAndSwappedIn() = runTest {
        val items = List(2) { item(it, BackendKind.PLEX) }
        val server = HubServer(items, BackendKind.PLEX)
        server.items = { id -> items.first { it.id == id }.copy(title = "Fetched") }
        val events = MutableSharedFlow<WatchStateEvent>(extraBufferCapacity = 4)
        val store = HubDetailStore(MediaHub("home.recent", "Recent", "movie", items, size = 2, serverId = "server_1"), { server }, null, { CardOptions() }, storeScope(), watchStates = events)

        events.emit(WatchStateEvent("item_1", ServerId("server_1"), WatchStateChangeType.WATCHED, emptyList()))

        assertEquals(listOf("Item 0", "Fetched"), store.state.value.items.map { it.title })
    }

    @Test
    fun anEpisodeMarkedWatchedFetchesItsShowAgain() = runTest {
        val items = List(2) { item(it, BackendKind.PLEX) }
        val server = HubServer(items, BackendKind.PLEX)
        server.items = { id -> items.first { it.id == id }.copy(title = "Fetched") }
        val events = MutableSharedFlow<WatchStateEvent>(extraBufferCapacity = 4)
        val store = HubDetailStore(MediaHub("home.recent", "Recent", "show", items, size = 2, serverId = "server_1"), { server }, null, { CardOptions() }, storeScope(), watchStates = events)

        events.emit(WatchStateEvent("episode_9", ServerId("server_1"), WatchStateChangeType.WATCHED, listOf("season_3", "item_1")))
        events.emit(WatchStateEvent("episode_9", ServerId("server_2"), WatchStateChangeType.WATCHED, listOf("season_3", "item_0")))

        assertEquals(listOf("Item 0", "Fetched"), store.state.value.items.map { it.title })
    }

    @Test
    fun aHubOpenedWhileItsServerWasAwayLoadsFromTheOneThatCameBack() = runTest {
        val items = List(450) { item(it, BackendKind.JELLYFIN) }
        val hub = MediaHub("home.recent", "Recent", "movie", items.take(2), size = 2, more = true, serverId = "server_1")
        var server: HubServer? = null
        val store = HubDetailStore(hub, { server }, null, { CardOptions() }, storeScope())
        assertNotNull(store.state.value.error)

        server = HubServer(items, BackendKind.JELLYFIN)
        store.retry()
        assertEquals(200, store.state.value.items.size)

        // The server connects again as another client.
        val later = HubServer(items, BackendKind.JELLYFIN)
        server = later
        store.nearEnd()
        assertEquals(400, store.state.value.items.size)
        assertEquals(listOf<Int?>(200), later.starts)
    }

    @Test
    fun aTitleAnotherAppDeletedLeavesAndTheNextPageFollowsWithoutAGap() = runTest {
        val items = List(450) { item(it, BackendKind.JELLYFIN) }
        val server = HubServer(items, BackendKind.JELLYFIN)
        val deletions = DeletionNotifier()
        val hub = MediaHub("home.recent", "Recent", "movie", items.take(2), size = 2, more = true, serverId = "server_1")
        val store = HubDetailStore(hub, { server }, null, { CardOptions() }, storeScope(), deletions = deletions.events)

        server.all = items.drop(1)
        deletions.notify(DeletionEvent("item_0", ServerId("server_1"), emptyList(), MediaKind.UNKNOWN, origin = DeletionOrigin.SERVER_PUSH))
        assertEquals(199, store.state.value.items.size)
        store.nearEnd()
        store.nearEnd()

        assertEquals((1 until 450).map { "Item $it" }, store.state.value.items.map { it.title })
    }

    @Test
    fun aTitleBeingDeletedLeavesAndComesBackWhenRefused() = runTest {
        val items = List(2) { item(it, BackendKind.PLEX) }
        val server = HubServer(items, BackendKind.PLEX)
        val removals = RemovalNotifier()
        val store = HubDetailStore(MediaHub("hub", "Hub", "movie", items, size = 2, serverId = "server_1"), { server }, null, { CardOptions() }, storeScope(), removals = removals.events)
        val answer = CompletableDeferred<Boolean>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { removals.remove(items[0], RemovedFrom.Server) { answer.await() } }
        assertEquals(listOf("Item 1"), store.state.value.items.map { it.title })
        answer.complete(false)
        assertEquals(listOf("Item 0", "Item 1"), store.state.value.items.map { it.title })
    }

    @Test
    fun aDeletionBesideAFailedPageLeavesNoGapOnRetry() = runTest {
        val items = List(450) { item(it, BackendKind.PLEX) }
        val server = HubServer(items, BackendKind.PLEX).apply { failAt = 200 }
        val deletions = DeletionNotifier()
        val hub = MediaHub("hub", "Hub", "movie", items.take(2), size = 2, more = true, serverId = "server_1")
        val store = HubDetailStore(hub, { server }, null, { CardOptions() }, storeScope(), deletions = deletions.events)
        store.nearEnd()
        assertTrue(store.state.value.pageFailed)

        server.failAt = null
        server.all = items.drop(1)
        deletions.notify(DeletionEvent("item_0", ServerId("server_1"), emptyList(), MediaKind.UNKNOWN, origin = DeletionOrigin.SERVER_PUSH))
        store.retryPage()
        store.nearEnd()

        assertEquals((1 until 450).map { "Item $it" }, store.state.value.items.map { it.title })
    }

    @Test
    fun aTitleAddedToTheServerBetweenPagesListsNoneTwice() = runTest {
        for (backend in listOf(BackendKind.JELLYFIN, BackendKind.PLEX)) {
            val items = List(450) { item(it, backend) }
            val server = HubServer(items, backend)
            // Each later page starts one row early: a title came in on top as the page before was read.
            server.onPage = { start -> if (start == 0) server.all = listOf(item(1000, backend)) + items }
            val store = store(MediaHub("home.recent", "Recent", "movie", items.take(2), size = 2, more = true, serverId = "server_1"), server)
            repeat(3) { store.nearEnd() }

            assertEquals((0 until 450).map { "Item $it" }, store.state.value.items.map { it.title }, "$backend")
        }
    }

    @Test
    fun aCardShowsAndKeepsTheProgressMadeSinceTheHubWasRead() = runTest {
        val film = item(0, BackendKind.PLEX).copy(durationMs = 100_000)
        val server = HubServer(listOf(film), BackendKind.PLEX)
        val marks = WatchStateNotifier()
        val known = WatchStateStore(marks, storeScope())
        val hub = MediaHub("hub", "Hub", "movie", listOf(film), size = 1, more = true, serverId = "server_1")
        val store = HubDetailStore(hub, { server }, null, { CardOptions() }, storeScope(), watchState = known)

        marks.notifyProgress(film, viewOffset = 25_000, isNowWatched = false, serverAcknowledged = true)
        assertEquals(0.25, store.state.value.cards.single().progress)
        assertEquals(25_000, store.item(store.state.value.cards.single().id)?.viewOffsetMs)

        // Another screen reads the title: the overlay leaves its say to that answer.
        known.recordObservations(listOf(ObservedRow(film, null)), known.observationWatermark, known.observationEpoch)
        assertEquals(0.25, store.state.value.cards.single().progress)

        // Watched on from another app since.
        server.all = listOf(film.copy(viewOffsetMs = 75_000))
        store.retry()
        assertEquals(0.75, store.state.value.cards.single().progress)
    }

    @Test
    fun aTitleDeletedWhileTheFirstPageLoadsLeavesNoGap() = runTest {
        for (backend in listOf(BackendKind.JELLYFIN, BackendKind.PLEX)) {
            val items = List(450) { item(it, backend) }
            val server = HubServer(items, backend)
            val deletions = DeletionNotifier()
            val landing = CompletableDeferred<Unit>()
            val held = object : FakeMediaBackend("server_1", backend) {
                override suspend fun fetchMoreHubItemsPage(hubId: String, start: Int?, size: Int?) =
                    server.fetchMoreHubItemsPage(hubId, start, size).also { landing.await() }
            }
            val hub = MediaHub("home.recent", "Recent", "movie", items.take(2), size = 2, more = true, serverId = "server_1")
            val store = HubDetailStore(hub, { held }, null, { CardOptions() }, storeScope(), deletions = deletions.events)

            // The page read holds the title; the preview doesn't.
            server.all = items - items[100]
            deletions.notify(DeletionEvent("item_100", ServerId("server_1"), emptyList(), MediaKind.UNKNOWN, origin = DeletionOrigin.SERVER_PUSH))
            landing.complete(Unit)
            repeat(3) { store.nearEnd() }

            assertEquals((items - items[100]).map { it.title }, store.state.value.items.map { it.title }, "$backend")
        }
    }

    @Test
    fun deletingEveryLoadedTitleBringsTheNextPage() = runTest {
        val items = List(250) { item(it, BackendKind.JELLYFIN).copy(grandparentId = if (it < 200) "show" else "other") }
        val server = HubServer(items, BackendKind.JELLYFIN)
        val deletions = DeletionNotifier()
        val hub = MediaHub("home.recent", "Recent", "mixed", items.take(2), size = 2, more = true, serverId = "server_1")
        val store = HubDetailStore(hub, { server }, null, { CardOptions() }, storeScope(), deletions = deletions.events)
        assertEquals(200, store.state.value.items.size)

        server.all = items.drop(200)
        deletions.notify(DeletionEvent("show", ServerId("server_1"), emptyList(), MediaKind.SHOW, origin = DeletionOrigin.SERVER_PUSH))

        assertEquals(items.drop(200), store.state.value.items)
    }
}
