package com.edde746.plezy.presentation.detail

import com.edde746.plezy.backend.FakeMediaBackend
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.CalendarDate
import com.edde746.plezy.model.LibraryPage
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.MediaPersonDetails
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.presentation.browse.CardOptions
import com.edde746.plezy.presentation.metadata.EditedItem
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.servers.DeletionEvent
import com.edde746.plezy.servers.DeletionNotifier
import com.edde746.plezy.servers.DeletionOrigin
import com.edde746.plezy.servers.ObservedRow
import com.edde746.plezy.servers.RemovalNotifier
import com.edde746.plezy.servers.RemovedFrom
import com.edde746.plezy.servers.WatchStateNotifier
import com.edde746.plezy.servers.WatchStateStore
import com.edde746.plezy.strings.T
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

class PersonStoreTest {
    private val server = ServerId("srv")
    private var titles = (1..250).map { MediaItem(id = "t$it", backend = BackendKind.PLEX, kind = MediaKind.MOVIE, title = "Title $it") }
    private var failing = false
    private val marks = WatchStateNotifier()
    private val removals = RemovalNotifier()
    private val deletions = DeletionNotifier()
    private val edits = MutableSharedFlow<EditedItem>()

    /** Each requested page as start and size. */
    private val requests = mutableListOf<Pair<Int?, Int?>>()

    private val backend = FakeMediaBackend("srv").apply {
        personDetails = { MediaPersonDetails.EMPTY }
        personMediaPage = { personId, start, size ->
            check(personId == "p1")
            requests += start to size
            if (failing) error("offline")
            val from = start ?: 0
            LibraryPage(titles.drop(from).take(size ?: titles.size), titles.size, from)
        }
    }

    private fun TestScope.store() = PersonStore(
        Route.Person(server, "p1", "Actor"),
        { backend },
        { CardOptions() },
        { CalendarDate(2026, 1, 1) },
        backgroundScope,
        WatchStateStore(marks, backgroundScope),
        removals.events,
        edits,
        deletions.events,
    )

    @Test
    fun `the filmography loads its first page and leaves a blank card for each title still to load`() = runTest {
        val store = store()
        runCurrent()
        val state = store.state.value
        assertEquals(listOf<Pair<Int?, Int?>>(0 to 200), requests)
        assertEquals(SectionLoad.CONTENT, state.grid.load)
        assertEquals(200, state.grid.items.size)
        assertEquals(250, state.grid.total)
        assertEquals("250 titles", state.titleCount)
    }

    @Test
    fun `reaching a blank card loads the next page and a loaded card loads nothing`() = runTest {
        val store = store()
        runCurrent()
        store.ensureLoaded(150)
        runCurrent()
        assertEquals(1, requests.size)
        store.ensureLoaded(210)
        runCurrent()
        assertEquals(listOf<Pair<Int?, Int?>>(0 to 200, 200 to 200), requests)
        assertEquals(250, store.state.value.grid.items.size)
        store.ensureLoaded(249)
        runCurrent()
        assertEquals(2, requests.size)
    }

    @Test
    fun `a title opens its detail seeded with the title`() = runTest {
        val store = store()
        runCurrent()
        val route = store.routeFor(store.state.value.grid.items.first().id) as Route.MediaDetail
        assertEquals(Route.MediaDetail(server, "t1"), route)
        assertEquals("Title 1", route.seed?.title)
    }

    /** What a server's push says of a title deleted in another app: an id, no kind and no parents. */
    private fun pushDeleted(id: String) =
        deletions.notify(DeletionEvent(id, server, emptyList(), MediaKind.UNKNOWN, origin = DeletionOrigin.SERVER_PUSH))

    @Test
    fun `a title another app deleted leaves and the next page follows without a gap`() = runTest {
        val store = store()
        runCurrent()
        titles = titles.drop(1)
        pushDeleted("t1")
        runCurrent()
        assertEquals(249, store.state.value.grid.total)
        store.ensureLoaded(store.state.value.grid.items.size)
        runCurrent()
        assertEquals((2..250).map { "Title $it" }, store.state.value.grid.items.map { it.title })
    }

    @Test
    fun `every loaded title being deleted leaves the rest to load`() = runTest {
        titles = titles.map { if (it.id.drop(1).toInt() <= 200) it.copy(grandparentId = "show") else it }
        val store = store()
        runCurrent()
        val show = MediaItem(id = "show", backend = BackendKind.PLEX, kind = MediaKind.SHOW, serverId = "srv")
        backgroundScope.launch { removals.remove(show, RemovedFrom.Server) { awaitCancellation() } }
        runCurrent()
        assertEquals(SectionLoad.CONTENT, store.state.value.grid.load)
        store.ensureLoaded(0)
        runCurrent()
        assertEquals((201..250).map { "Title $it" }, store.state.value.grid.items.map { it.title })
    }

    @Test
    fun `a mark stays on its card once another screen read the title again`() = runTest {
        val known = WatchStateStore(marks, backgroundScope)
        val store = PersonStore(Route.Person(server, "p1", "Actor"), { backend }, { CardOptions() }, { CalendarDate(2026, 1, 1) }, backgroundScope, known)
        runCurrent()
        val title = titles[0].copy(serverId = "srv")
        marks.notifyWatched(title, true, serverAcknowledged = true)
        runCurrent()
        known.recordObservations(listOf(ObservedRow(title.copy(viewCount = 1), null)), known.observationWatermark, known.observationEpoch)
        runCurrent()
        assertEquals(true, store.state.value.grid.items.first().watched)
    }

    @Test
    fun `no titles show the empty grid`() = runTest {
        titles = emptyList()
        val store = store()
        runCurrent()
        assertEquals(SectionLoad.EMPTY, store.state.value.grid.load)
        assertEquals("0 titles", store.state.value.titleCount)
    }

    @Test
    fun `a failed first page shows its error and Retry loads it`() = runTest {
        failing = true
        val store = store()
        runCurrent()
        assertEquals(SectionLoad.ERROR, store.state.value.grid.load)
        assertEquals(T.messages.errorLoading(error = T.errors.reasonUnexpected), store.state.value.grid.error)
        assertNull(store.state.value.titleCount)
        failing = false
        store.retry()
        runCurrent()
        assertEquals(SectionLoad.CONTENT, store.state.value.grid.load)
        assertEquals(200, store.state.value.grid.items.size)
    }

    @Test
    fun `a blank card far down loads every page up to it`() = runTest {
        titles = (1..900).map { MediaItem(id = "t$it", backend = BackendKind.PLEX, kind = MediaKind.MOVIE, title = "Title $it") }
        val store = store()
        runCurrent()
        // Two of the cards a fling stopped at, one after the other.
        store.ensureLoaded(610)
        store.ensureLoaded(650)
        runCurrent()
        assertEquals(800, store.state.value.grid.items.size)
    }

    @Test
    fun `a failed later page shows Retry keeps the loaded cards and Retry loads it`() = runTest {
        val store = store()
        runCurrent()
        failing = true
        store.ensureLoaded(200)
        runCurrent()
        val failed = store.state.value.grid
        assertEquals(SectionLoad.CONTENT, failed.load)
        assertEquals(200, failed.items.size)
        assertEquals(T.messages.errorLoading(error = T.errors.reasonUnexpected), failed.moreError)
        // A blank card showing again asks nothing: Retry does.
        store.ensureLoaded(200)
        runCurrent()
        assertEquals(2, requests.size)
        failing = false
        store.retry()
        runCurrent()
        assertNull(store.state.value.grid.moreError)
        assertEquals(250, store.state.value.grid.items.size)
    }

    @Test
    fun `the page settles once both the details and the first page are in`() = runTest {
        val details = CompletableDeferred<MediaPersonDetails>()
        val firstPage = CompletableDeferred<Unit>()
        backend.personDetails = { details.await() }
        val pages = backend.personMediaPage
        backend.personMediaPage = { id, start, size ->
            firstPage.await()
            pages(id, start, size)
        }
        val store = store()
        runCurrent()
        assertFalse(store.state.value.settled)
        firstPage.complete(Unit)
        runCurrent()
        assertFalse(store.state.value.settled, "the titles alone")
        details.complete(MediaPersonDetails(biography = "Bio"))
        runCurrent()
        assertTrue(store.state.value.settled)
        assertEquals("Bio", store.state.value.biography)
    }

    @Test
    fun `failed details and a failed first page settle the page`() = runTest {
        failing = true
        backend.personDetails = { error("offline") }
        val store = store()
        runCurrent()
        assertTrue(store.state.value.settled)
        assertEquals(SectionLoad.ERROR, store.state.value.grid.load)
    }

    @Test
    fun `a title being deleted leaves the grid and comes back when refused`() = runTest {
        titles = titles.take(3)
        val store = store()
        runCurrent()
        val gate = CompletableDeferred<Boolean>()
        backgroundScope.launch { removals.remove(titles[0].copy(serverId = "srv"), RemovedFrom.Server) { gate.await() } }
        runCurrent()
        assertEquals(listOf("Title 2", "Title 3"), store.state.value.grid.items.map { it.title })
        assertEquals(2, store.state.value.grid.total)
        gate.complete(false)
        runCurrent()
        assertEquals(listOf("Title 1", "Title 2", "Title 3"), store.state.value.grid.items.map { it.title })
    }

    @Test
    fun `a title marked watched or edited elsewhere shows it on its card`() = runTest {
        titles = titles.take(2)
        val store = store()
        runCurrent()
        marks.notifyWatched(titles[0].copy(serverId = "srv"), true)
        runCurrent()
        assertEquals(listOf(true, false), store.state.value.grid.items.map { it.watched })

        backend.items = { titles[1].copy(title = "Renamed") }
        edits.emit(EditedItem(server, "t2"))
        runCurrent()
        assertEquals(listOf("Title 1", "Renamed"), store.state.value.grid.items.map { it.title })
    }
}
