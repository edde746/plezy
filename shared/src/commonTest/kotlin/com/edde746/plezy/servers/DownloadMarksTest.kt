package com.edde746.plezy.servers

import com.edde746.plezy.backend.MediaServerHttpErrorType
import com.edde746.plezy.backend.MediaServerHttpException
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.model.SpecialsOrdering
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** Marks made in Downloads, where a show or season is its downloaded episodes: two of `show`'s, `e1` and `e2`. */
class DownloadMarksTest {
    private val databases = mutableListOf<AutoCloseable>()

    @AfterTest
    fun close() = databases.forEach { it.close() }

    private inner class Harness(scope: TestScope, backend: BackendKind, watched: Boolean) {
        val srv = ServerId("srv")
        val data = offlineWatchData().also { databases += it }
        val server = RecordingBackend("srv", backend, scopeId = if (backend == BackendKind.JELLYFIN) "srv/user" else null)
        val clients = FakeWatchClients().apply { register(server) }
        val notifier = WatchStateNotifier()
        val trackers = RecordingTrackers()
        val downloads = FakeOfflineWatchDownloads()
        val offlineMode = ToggleOfflineMode()
        val ownServers = FakeOwnServers()
        val sync = scope.offlineWatchSync(notifier, clients, offlineMode, trackers, data.offlineWatch, downloads, ownServers = ownServers)
        val actions = WatchActions(
            clients, offlineMode, OfflineWatchProvider(sync, downloads, notifier, scope.backgroundScope, { SpecialsOrdering.SPECIALS_LAST }, { false }),
            notifier, trackers, scope.backgroundScope,
        )
        val show = MediaItem("show", backend, MediaKind.SHOW, serverId = "srv", leafCount = 2)
        val events = mutableListOf<WatchStateEvent>()

        init {
            sync.setActiveProfileId("p1")
            for (id in listOf("e1", "e2")) {
                val episode = MediaItem(id, backend, MediaKind.EPISODE, serverId = "srv", parentId = "s1", grandparentId = "show", viewCount = if (watched) 0 else 1)
                downloads.metadataByKey[episode.globalKey] = episode
            }
            scope.backgroundScope.launch { notifier.events.collect { events += it } }
            scope.runCurrent()
        }

        fun taken(watched: Boolean) = if (watched) server.watched else server.unwatched
        val queued get() = data.queuedWatchRows.map { it.rating_key }
    }

    private fun everyMark(block: suspend TestScope.(Harness, watched: Boolean) -> Unit) = runTest {
        for (backend in listOf(BackendKind.PLEX, BackendKind.JELLYFIN)) {
            for (watched in listOf(true, false)) block(Harness(this, backend, watched), watched)
        }
    }

    @Test
    fun onlineADownloadedShowMarksItsDownloadedEpisodesOnTheServerAtOnce() = everyMark { h, watched ->
        assertEquals(WatchMarkOutcome.MARKED, h.actions.setDownloadsWatched(listOf(h.show), watched))
        runCurrent()

        assertEquals(listOf("e1", "e2"), h.taken(watched))
        assertEquals(emptyList(), h.taken(!watched))
        assertEquals(listOf("e1" to watched, "e2" to watched), h.trackers.marks)
        assertEquals(emptyList(), h.queued)
        // Shown as they are queued, and again once the server has them: a screen that reads the server then reads them.
        assertEquals(listOf("e1" to false, "e2" to false, "e1" to true, "e2" to true), h.events.map { it.itemId to it.serverAcknowledged })
        assertTrue(h.events.all { it.isNowWatched == watched })
    }

    @Test
    fun offlineTheEpisodesMarksWaitAndGoOnceTheServerIsBack() = everyMark { h, watched ->
        h.clients.register(h.server, online = false)

        assertEquals(WatchMarkOutcome.QUEUED_OFFLINE, h.actions.setDownloadsWatched(listOf(h.show), watched))
        assertEquals(emptyList(), h.taken(watched))
        assertEquals(listOf("e1", "e2"), h.queued)

        h.clients.register(h.server)
        h.sync.syncPendingItems()
        assertEquals(listOf("e1", "e2"), h.taken(watched))
        assertEquals(emptyList(), h.queued)
    }

    @Test
    fun aSeasonMarksItsOwnDownloadedEpisodesThatTheMarkChanges() = everyMark { h, watched ->
        val other = h.downloads.metadataByKey.getValue("srv:e1").copy(id = "e3", parentId = "s2")
        h.downloads.metadataByKey[other.globalKey] = other
        h.downloads.metadataByKey["srv:e2"] = h.downloads.metadataByKey.getValue("srv:e2").withWatchedFlag(watched)

        h.actions.setDownloadsWatched(listOf(h.show.copy(id = "s1", kind = MediaKind.SEASON)), watched)

        assertEquals(listOf("e1"), h.taken(watched))
    }

    @Test
    fun outsideDownloadsAShowIsMarkedWholeOnlineAndOffline() = everyMark { h, watched ->
        h.actions.setWatched(h.show, watched)
        assertEquals(listOf("show"), h.taken(watched))

        h.offlineMode.isOffline.value = true
        assertEquals(WatchMarkOutcome.QUEUED_OFFLINE, h.actions.setWatched(h.show, watched))
        h.sync.syncPendingItems()
        assertEquals(listOf("show", "show"), h.taken(watched))
    }

    @Test
    fun marksTheServerDidNotAnswerWaitInTheQueue() = everyMark { h, watched ->
        val mark: suspend (MediaItem) -> Unit = { item ->
            if (item.id == "e2") throw MediaServerHttpException(MediaServerHttpErrorType.CONNECTION_TIMEOUT, "timed out")
            h.taken(watched) += item.id
        }
        if (watched) h.server.markWatchedHandler = mark else h.server.markUnwatchedHandler = mark

        assertEquals(WatchMarkOutcome.QUEUED_OFFLINE, h.actions.setDownloadsWatched(listOf(h.show), watched))

        assertEquals(listOf("e1"), h.taken(watched))
        assertEquals(listOf("e2"), h.queued)
    }

    @Test
    fun marksWaitWhileTheProfilesServersStillConnect() = everyMark { h, watched ->
        h.ownServers.binding = CompletableDeferred()

        assertEquals(WatchMarkOutcome.QUEUED_OFFLINE, h.actions.setDownloadsWatched(listOf(h.show), watched))

        assertEquals(emptyList(), h.taken(watched), "the client can be the last profile's")
        assertEquals(listOf("e1", "e2"), h.queued)
    }

    @Test
    fun marksWaitingBehindAPushStayQueuedOnceAnotherProfileTookOver() = everyMark { h, watched ->
        val release = CompletableDeferred<Unit>()
        val mark: suspend (MediaItem) -> Unit = { item -> release.await(); h.taken(watched) += item.id }
        if (watched) h.server.markWatchedHandler = mark else h.server.markUnwatchedHandler = mark
        val movie = MediaItem("m", h.server.backend, MediaKind.MOVIE, serverId = "srv")
        h.data.offlineWatch.insertMark("p2", h.srv, h.server.cacheServerId, "theirs", OfflineWatchActionType.WATCHED)

        val first = async { h.actions.setDownloadsWatched(listOf(movie), watched) }
        runCurrent()
        val second = async { h.actions.setDownloadsWatched(listOf(h.show), watched) }
        runCurrent()
        h.sync.setActiveProfileId("p2")
        h.ownServers.binding = CompletableDeferred()
        release.complete(Unit)

        assertEquals(WatchMarkOutcome.MARKED, first.await())
        assertEquals(WatchMarkOutcome.QUEUED_OFFLINE, second.await())
        assertEquals(listOf("m"), h.taken(watched))
        assertEquals(setOf("theirs", "e1", "e2"), h.queued.toSet())
    }

    @Test
    fun sendingAMarkLeavesALaterPositionOfAnotherDownloadShown() = runTest {
        val h = Harness(this, BackendKind.JELLYFIN, watched = true)
        val store = WatchStateStore(h.notifier, backgroundScope)
        store.setActiveClientScopesByServer(mapOf(h.srv to "srv/user"))
        val rewatched = h.downloads.metadataByKey.getValue("srv:e1")
        h.clients.register(h.server, online = false)
        h.actions.setDownloadsWatched(listOf(rewatched), true)
        h.sync.queueProgressUpdate(h.srv, "e1", viewOffsetMs = 300_000, durationMs = 1_200_000)
        h.notifier.notifyProgress(rewatched, viewOffset = 300_000, isNowWatched = false, cacheServerId = "srv/user")
        h.clients.register(h.server)

        h.actions.setDownloadsWatched(listOf(h.downloads.metadataByKey.getValue("srv:e2")), true)
        runCurrent()

        assertEquals(listOf("e1", "e2"), h.server.watched)
        assertEquals(300_000L, store.apply(rewatched).viewOffsetMs)
    }

    @Test
    fun aMarkTakenBackWhileItIsSentEndsAsTheLaterOne() = runTest {
        val h = Harness(this, BackendKind.JELLYFIN, watched = true)
        val release = CompletableDeferred<Unit>()
        val order = mutableListOf<String>()
        h.server.markWatchedHandler = { release.await(); order += "${it.id} watched" }
        h.server.markUnwatchedHandler = { order += "${it.id} unwatched" }
        val store = WatchStateStore(h.notifier, backgroundScope)
        store.setActiveClientScopesByServer(mapOf(h.srv to "srv/user"))
        val episode = h.downloads.metadataByKey.getValue("srv:e1")

        val first = async { h.actions.setDownloadsWatched(listOf(episode), true) }
        runCurrent()
        assertTrue(store.apply(episode).isWatched, "shown before the server answers")
        val second = async { h.actions.setDownloadsWatched(listOf(episode), false) }
        runCurrent()
        release.complete(Unit)
        assertEquals(listOf(WatchMarkOutcome.MARKED, WatchMarkOutcome.MARKED), listOf(first.await(), second.await()))
        runCurrent()

        assertEquals(listOf("e1 watched", "e1 unwatched"), order)
        assertEquals(false, store.apply(episode).isWatched)
        assertEquals(emptyList(), h.queued)
    }
}
