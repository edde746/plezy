package com.edde746.plezy.presentation.detail

import com.edde746.plezy.backend.FakeMediaBackend
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.LibraryPage
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.playback.queue.PlayQueueLaunch
import com.edde746.plezy.playback.queue.PlayQueueResult
import com.edde746.plezy.presentation.browse.CardOptions
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.downloads.DownloadFeedback
import com.edde746.plezy.servers.WatchStateNotifier
import com.edde746.plezy.servers.WatchStateStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CollectionStoreTest {
    private val changes = MutableSharedFlow<Any?>(extraBufferCapacity = 1)
    private val launches = mutableListOf<Pair<String, Boolean>>()
    private var members = (1..3).map { movie("m$it", 2000 + it) }
    private val gates = mutableMapOf<Int, CompletableDeferred<Unit>>()

    private fun movie(id: String, year: Int) = MediaItem(id = id, backend = BackendKind.PLEX, kind = MediaKind.MOVIE, title = id, year = year)

    private var failing = false
    private var connected = true

    /** The collection itself can't be read, though its items can. */
    private var recordFails = false
    private val marks = WatchStateNotifier()

    private inner class Backend : FakeMediaBackend("srv") {
        override suspend fun fetchCollectionPage(collectionId: String, start: Int?, size: Int?, libraryId: String?, libraryTitle: String?): LibraryPage<MediaItem> {
            gates[start ?: 0]?.await()
            if (failing) error("offline")
            val from = start ?: 0
            val page = members.drop(from).take(2)
            return LibraryPage(page, members.size, from)
        }
    }

    private fun TestScope.store(): CollectionStore {
        val backend = Backend().apply {
            items = {
                check(!recordFails) { "down" }
                MediaItem(id = it, backend = BackendKind.PLEX, kind = MediaKind.COLLECTION, title = "Box", childCount = 3)
            }
        }
        return CollectionStore(
            Route.CollectionDetail(ServerId("srv"), "c"),
            { backend.takeIf { connected } },
            { CardOptions() },
            { collection, shuffle ->
                launches += collection.id to shuffle
                PlayQueueLaunch("Shuffle", backgroundScope) { PlayQueueResult.Success }
            },
            changes,
            backgroundScope,
            watchState = WatchStateStore(marks, backgroundScope),
        )
    }

    @Test
    fun `the year span waits for every page`() = runTest {
        gates[2] = CompletableDeferred()
        val store = store()
        runCurrent()
        store.ensureLoaded(2)
        runCurrent()
        assertEquals("3 items", store.state.value.metaLine)
        gates.getValue(2).complete(Unit)
        runCurrent()
        assertEquals("3 items  ·  2001–2003", store.state.value.metaLine)
    }

    @Test
    fun `a collection whose items fail to load gives no count until Retry reads them`() = runTest {
        failing = true
        val store = store()
        runCurrent()
        assertEquals(SectionLoad.ERROR, store.state.value.grid.load)
        assertNull(store.state.value.metaLine)

        failing = false
        store.retry()
        runCurrent()
        assertEquals("3 items", store.state.value.metaLine)
    }

    @Test
    fun `a blank card asked for while a page loads is loaded after it`() = runTest {
        members = (1..9).map { movie("m$it", 2000 + it) }
        val page = CompletableDeferred<Unit>()
        gates[2] = page
        val store = store()
        runCurrent()
        store.ensureLoaded(2)
        runCurrent()
        store.ensureLoaded(6)
        runCurrent()
        page.complete(Unit)
        runCurrent()
        assertEquals(8, store.state.value.grid.items.size)
    }

    @Test
    fun `shuffle plays the collection through the queue launcher`() = runTest {
        val store = store()
        runCurrent()
        store.shuffle()
        runCurrent()
        assertEquals(listOf("c" to true), launches)
        assertNull(store.state.value.launching)
    }

    @Test
    fun `an artist and an album open their music screens`() = runTest {
        members = listOf(
            MediaItem(id = "ar", backend = BackendKind.JELLYFIN, kind = MediaKind.ARTIST, title = "Artist"),
            MediaItem(id = "al", backend = BackendKind.JELLYFIN, kind = MediaKind.ALBUM, title = "Album"),
        )
        val store = store()
        runCurrent()
        assertEquals(
            listOf(Route.MusicArtist("srv", "ar"), Route.MusicAlbum("srv", "al")),
            store.state.value.grid.items.map { store.routeFor(it.id) },
        )
    }

    @Test
    fun `a collections change loads the grid again`() = runTest {
        val store = store()
        runCurrent()
        members = members.drop(1)
        changes.tryEmit(Unit)
        runCurrent()
        assertEquals(2, store.state.value.grid.total)
        assertTrue(store.state.value.grid.items.none { it.id.endsWith("m1") })
    }

    @Test
    fun `a collections change keeps every item loaded so far`() = runTest {
        members = (1..6).map { movie("m$it", 2000 + it) }
        val store = store()
        runCurrent()
        store.ensureLoaded(2)
        runCurrent()
        assertEquals(4, store.state.value.grid.items.size)
        members = members.drop(1)
        changes.tryEmit(Unit)
        runCurrent()
        assertEquals(listOf("m2", "m3", "m4", "m5"), store.state.value.grid.items.map { it.title })
        assertEquals(5, store.state.value.grid.total)
    }

    @Test
    fun `the next page asked for while the collection loads again comes after it`() = runTest {
        members = (1..8).map { movie("m$it", 2000 + it) }
        val store = store()
        runCurrent()
        store.ensureLoaded(2)
        runCurrent()
        val reload = CompletableDeferred<Unit>()
        gates[0] = reload
        members = members.drop(1)
        changes.tryEmit(Unit)
        runCurrent()
        store.ensureLoaded(4)
        runCurrent()
        reload.complete(Unit)
        runCurrent()
        assertEquals((2..7).map { "m$it" }, store.state.value.grid.items.map { it.title })
        assertEquals(7, store.state.value.grid.total)
    }

    @Test
    fun `a page on its way as the collection changes is read again`() = runTest {
        members = (1..6).map { movie("m$it", 2000 + it) }
        val store = store()
        runCurrent()
        val page = CompletableDeferred<Unit>()
        gates[2] = page
        store.ensureLoaded(2)
        runCurrent()
        members = members.drop(1)
        changes.tryEmit(Unit)
        runCurrent()
        page.complete(Unit)
        runCurrent()
        assertEquals((2..5).map { "m$it" }, store.state.value.grid.items.map { it.title })
    }

    @Test
    fun `a failed reload after a collections change keeps the grid as it was`() = runTest {
        val store = store()
        runCurrent()
        failing = true
        changes.tryEmit(Unit)
        runCurrent()
        assertEquals(SectionLoad.CONTENT, store.state.value.grid.load)
        assertEquals(2, store.state.value.grid.items.size)
        assertNull(store.state.value.grid.error)
    }

    @Test
    fun `a collection opened while its server was away loads once it is back`() = runTest {
        connected = false
        val store = store()
        runCurrent()
        assertEquals(SectionLoad.ERROR, store.state.value.grid.load)
        connected = true
        store.retry()
        runCurrent()
        assertEquals(listOf("m1", "m2"), store.state.value.grid.items.map { it.title })
    }

    @Test
    fun `a collection that could not be read says so until Retry brings it`() = runTest {
        recordFails = true
        val store = store()
        runCurrent()
        assertEquals(SectionLoad.ERROR, store.state.value.grid.load)
        assertTrue(!store.state.value.grid.error.isNullOrEmpty())
        recordFails = false
        store.retry()
        runCurrent()
        assertEquals("Box", store.state.value.title)
        assertEquals(listOf("m1", "m2"), store.state.value.grid.items.map { it.title })
        assertTrue(store.state.value.canPlay)
    }

    @Test
    fun `an item marked watched elsewhere shows it on its card`() = runTest {
        val store = store()
        runCurrent()
        marks.notifyWatched(members[0].copy(serverId = "srv"), true)
        runCurrent()
        assertEquals(listOf(true, false), store.state.value.grid.items.map { it.watched })
    }

    @Test
    fun `the page settles with its first page and stays settled through a reload`() = runTest {
        gates[0] = CompletableDeferred()
        val store = store()
        runCurrent()
        assertEquals("Box", store.state.value.title)
        assertFalse(store.state.value.settled)
        gates.getValue(0).complete(Unit)
        runCurrent()
        assertTrue(store.state.value.settled)
        gates[0] = CompletableDeferred()
        changes.tryEmit(Unit)
        runCurrent()
        // The grid stays as it was while the changed collection loads again.
        assertEquals(SectionLoad.CONTENT, store.state.value.grid.load)
        assertTrue(store.state.value.settled)
    }

    private inner class Folder : OfflineCollectionSource {
        val downloads = MutableSharedFlow<Any?>(extraBufferCapacity = 1)
        var titles = listOf(movie("d1", 2001), movie("d2", 2002))
        val marks = mutableListOf<Boolean>()

        /** Holds each mark, and a deletion, until it completes. */
        var markGate: CompletableDeferred<Unit>? = null
        var deleted = 0
        var failDelete = false
        override val changes = downloads
        override suspend fun metadata(serverId: ServerId, collectionId: String) =
            MediaItem(id = collectionId, backend = BackendKind.PLEX, kind = MediaKind.COLLECTION, title = "Box", thumbPath = "/thumb")
        override fun items(folder: MediaItem) = titles
        override fun artwork(serverId: ServerId, path: String?) = path?.let { "file:///art$it" }
        override suspend fun setWatched(folder: MediaItem, watched: Boolean): DownloadFeedback {
            markGate?.await()
            marks += watched
            titles = titles.map { it.copy(viewCount = if (watched) 1 else 0) }
            return DownloadFeedback(if (watched) "watched" else "unwatched", isError = false)
        }
        override suspend fun delete(folder: MediaItem): DownloadFeedback {
            markGate?.await()
            deleted++
            return DownloadFeedback("deleted", isError = failDelete)
        }
    }

    private fun TestScope.folderStore(folder: Folder) = CollectionStore(
        Route.CollectionDetail(ServerId("srv"), "c", offline = true),
        { null },
        { CardOptions() },
        { _, _ -> error("no play offline") },
        changes,
        backgroundScope,
        offline = folder,
    )

    @Test
    fun `a downloads folder lists its downloaded titles with local artwork`() = runTest {
        val store = folderStore(Folder())
        runCurrent()
        val state = store.state.value
        assertEquals("Box", state.title)
        assertEquals(listOf("d1", "d2"), state.grid.items.map { it.title })
        assertEquals("file:///art/thumb", state.poster?.path)
        assertEquals(false, state.canPlay)
        assertEquals(OfflineCollectionUi(allWatched = false), state.offline)
        assertEquals(Route.MediaDetail(ServerId("srv"), "d1", offline = true), store.routeFor(state.grid.items.first().id))
        assertNull(store.item(state.grid.items.first().id))
    }

    @Test
    fun `a downloads folder marks every title watched then unwatched`() = runTest {
        val folder = Folder()
        val store = folderStore(folder)
        runCurrent()
        store.toggleWatched()
        runCurrent()
        assertEquals(listOf(true), folder.marks)
        assertEquals(true, store.state.value.offline?.allWatched)
        store.toggleWatched()
        runCurrent()
        assertEquals(listOf(true, false), folder.marks)
    }

    @Test
    fun `a mark made just before leaving a downloads folder still goes ahead`() = runTest {
        val folder = Folder()
        val gate = CompletableDeferred<Unit>()
        folder.markGate = gate
        val store = folderStore(folder)
        runCurrent()
        store.toggleWatched()
        runCurrent()
        store.close()
        gate.complete(Unit)
        runCurrent()
        assertEquals(listOf(true), folder.marks)
    }

    @Test
    fun `a deletion under way as a downloads folder is left still goes ahead`() = runTest {
        val folder = Folder()
        val gate = CompletableDeferred<Unit>()
        folder.markGate = gate
        val store = folderStore(folder)
        runCurrent()
        store.deleteDownloads()
        store.confirmDelete(true)
        runCurrent()
        store.close()
        gate.complete(Unit)
        runCurrent()
        assertEquals(1, folder.deleted)
    }

    @Test
    fun `deleting a downloads folder asks then leaves`() = runTest {
        val folder = Folder()
        val store = folderStore(folder)
        runCurrent()
        store.deleteDownloads()
        assertTrue(store.state.value.offline!!.confirmingDelete)
        store.confirmDelete(false)
        runCurrent()
        assertEquals(0, folder.deleted)
        assertFalse(store.state.value.gone)
        store.deleteDownloads()
        store.confirmDelete(true)
        runCurrent()
        assertEquals(1, folder.deleted)
        assertEquals("deleted", store.state.value.message)
        assertTrue(store.state.value.gone)
    }

    @Test
    fun `a downloads folder reads its titles again as downloads change`() = runTest {
        val folder = Folder()
        val store = folderStore(folder)
        runCurrent()
        folder.titles = folder.titles.take(1)
        folder.downloads.emit(Unit)
        runCurrent()
        assertEquals(listOf("d1"), store.state.value.grid.items.map { it.title })
    }
}
