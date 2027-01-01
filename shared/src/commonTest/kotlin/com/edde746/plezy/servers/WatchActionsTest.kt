package com.edde746.plezy.servers

import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.backend.ServerUnavailableException
import com.edde746.plezy.backend.localizedErrorReason
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.SpecialsOrdering
import com.edde746.plezy.strings.T
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

class WatchActionsTest {
    private val data = offlineWatchData()
    private val clients = FakeWatchClients()
    private val notifier = WatchStateNotifier()
    private val trackers = RecordingTrackers()
    private val offlineMode = ToggleOfflineMode()

    private val movie = MediaItem(id = "42", backend = BackendKind.PLEX, kind = MediaKind.MOVIE, serverId = "srv", libraryId = "1")

    @AfterTest
    fun close() = data.close()

    private fun TestScope.actions() = watchActions(notifier, clients, offlineMode, trackers, data.offlineWatch)

    private fun TestScope.collectEvents(): List<WatchStateEvent> {
        val events = mutableListOf<WatchStateEvent>()
        backgroundScope.launch { notifier.events.collect { events += it } }
        runCurrent()
        return events
    }

    @Test
    fun anOfflineMarkIsQueuedNotSent() = runTest {
        val actions = actions()
        val client = RecordingBackend("srv", BackendKind.PLEX)
        clients.register(client)
        offlineMode.isOffline.value = true

        assertEquals(WatchMarkOutcome.QUEUED_OFFLINE, actions.setWatched(movie, watched = true))

        assertTrue(client.watched.isEmpty())
        assertEquals(OfflineWatchActionType.WATCHED, data.offlineWatch.latest("srv:42")?.type)
    }

    @Test
    fun anOnlineMarkGoesToTheServerThenOneAcknowledgedEventAndTheTrackers() = runTest {
        val actions = actions()
        val client = RecordingBackend("srv", BackendKind.PLEX)
        clients.register(client)
        val events = collectEvents()

        assertEquals(WatchMarkOutcome.MARKED, actions.setWatched(movie, watched = false))
        runCurrent()

        assertEquals(listOf("42"), client.unwatched)
        val event = events.single()
        assertEquals(WatchStateChangeType.UNWATCHED, event.changeType)
        assertTrue(event.serverAcknowledged)
        assertEquals("srv", event.cacheServerId)
        assertEquals("1", event.librarySectionId)
        assertEquals(listOf("42" to false), trackers.marks)
        assertTrue(data.queuedWatchRows.isEmpty())
    }

    @Test
    fun theTrackersReadAMarkBeforeTheServerRecordsItAndHearOfItAfter() = runTest {
        val client = RecordingBackend("srv", BackendKind.PLEX)
        clients.register(client)
        val seen = mutableListOf<String>()
        val marks = object : TrackerWatchMarks {
            override suspend fun mark(item: MediaItem, client: MediaBackend, watched: Boolean) = error("prepared instead")

            override suspend fun prepare(item: MediaItem, client: MediaBackend, watched: Boolean): suspend () -> Unit {
                seen += "read, server ${(client as RecordingBackend).watched}"
                return { seen += "told, server ${client.watched}" }
            }
        }
        val actions = watchActions(notifier, clients, offlineMode, marks, data.offlineWatch)

        actions.setWatched(movie, watched = true)
        runCurrent()
        assertEquals(listOf("read, server []", "told, server [42]"), seen)

        client.markWatchedHandler = { error("down") }
        assertFailsWith<IllegalStateException> { actions.setWatched(movie, watched = true) }
        runCurrent()
        assertEquals("read, server [42]", seen.last(), "a mark the server refused reaches no tracker")
    }

    @Test
    fun aMarkWithoutAServerOrClientIsSkipped() = runTest {
        val actions = actions()

        assertEquals(WatchMarkOutcome.SKIPPED, actions.setWatched(movie, watched = true))
        offlineMode.isOffline.value = true
        assertEquals(WatchMarkOutcome.SKIPPED, actions.setWatched(movie.copy(serverId = null), watched = true))
    }

    @Test
    fun copiesAreMarkedBeforeAnyEventAndAFailedCopyStaysAsItWas() = runTest {
        val actions = actions()
        val client = RecordingBackend("srv", BackendKind.PLEX)
        val other = RecordingBackend("other", BackendKind.JELLYFIN)
        val broken = RecordingBackend("broken", BackendKind.EMBY)
        broken.markWatchedHandler = { error("down") }
        listOf(client, other, broken).forEach(clients::register)
        // Each event with the copies the other server had marked when it went out.
        val events = mutableListOf<Pair<String, List<String>>>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { notifier.events.collect { events += it.globalKey to other.watched.toList() } }
        runCurrent()
        val copies = listOf(movie, movie.copy(id = "7", serverId = "other"), movie.copy(id = "9", serverId = "broken"), movie.copy(serverId = "gone"))

        assertEquals(WatchMarkOutcome.MARKED, actions.setWatched(movie, watched = true, copies = copies))
        runCurrent()

        assertEquals(listOf("42"), client.watched)
        assertEquals(listOf("srv:42" to listOf("7"), "other:7" to listOf("7")), events)
        assertEquals(listOf("42" to true), trackers.marks)
    }

    @Test
    fun offlineMarksOfMergedCopiesAllStayWithTheProfileThatMadeThem() = runTest {
        val downloads = FakeOfflineWatchDownloads()
        val sync = offlineWatchSync(notifier, clients, queue = data.offlineWatch, downloads = downloads)
        val offline = OfflineWatchProvider(sync, downloads, notifier, backgroundScope, { SpecialsOrdering.SPECIALS_LAST }, { false })
        sync.setActiveProfileId("profile-a")
        // The next profile takes over as the first copy's mark goes out.
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { notifier.events.collect { sync.setActiveProfileId("profile-b") } }

        WatchActions(clients, ToggleOfflineMode(offline = true), offline, notifier, trackers, backgroundScope)
            .setWatched(movie, watched = true, copies = listOf(movie.copy(id = "7", serverId = "other")))

        assertEquals(listOf<Pair<String?, String>>("profile-a" to "srv:42", "profile-a" to "other:7"), data.queuedWatchRows.map { it.profile_id to it.global_key })
    }

    @Test
    fun aMarkShowsBeforeTheServerAnswersAndNothingElseHearsOfItYet() = runTest {
        val actions = actions()
        val store = WatchStateStore(notifier, backgroundScope)
        val client = RecordingBackend("srv", BackendKind.PLEX)
        val answer = CompletableDeferred<Unit>()
        client.markWatchedHandler = { answer.await() }
        clients.register(client)
        val events = collectEvents()

        val marking = async { actions.setWatched(movie, watched = true) }
        runCurrent()

        assertTrue(store.apply(movie).isWatched)
        assertTrue(events.isEmpty())

        answer.complete(Unit)
        assertEquals(WatchMarkOutcome.MARKED, marking.await())
        runCurrent()
        assertTrue(events.single().serverAcknowledged)
        assertTrue(store.apply(movie).isWatched)
    }

    @Test
    fun aFailedMarkTakesItsMarkBackAndThrows() = runTest {
        val actions = actions()
        val store = WatchStateStore(notifier, backgroundScope)
        val client = RecordingBackend("srv", BackendKind.PLEX)
        val other = RecordingBackend("other", BackendKind.JELLYFIN)
        val answer = CompletableDeferred<Unit>()
        client.markWatchedHandler = { answer.await(); error("down") }
        listOf(client, other).forEach(clients::register)
        val copy = movie.copy(id = "7", serverId = "other")
        val events = collectEvents()

        val marking = async { runCatching { actions.setWatched(movie, watched = true, copies = listOf(copy)) } }
        runCurrent()
        assertTrue(store.apply(movie).isWatched)
        assertTrue(store.apply(copy).isWatched)

        answer.complete(Unit)
        assertTrue(marking.await().isFailure)
        runCurrent()
        assertFalse(store.apply(movie).isWatched)
        assertFalse(store.apply(copy).isWatched)
        assertTrue(events.isEmpty())
    }

    @Test
    fun aFailedCopyTakesOnlyItsOwnMarkBack() = runTest {
        val actions = actions()
        val store = WatchStateStore(notifier, backgroundScope)
        val client = RecordingBackend("srv", BackendKind.PLEX)
        val broken = RecordingBackend("broken", BackendKind.EMBY)
        broken.markWatchedHandler = { error("down") }
        listOf(client, broken).forEach(clients::register)
        val copy = movie.copy(id = "9", serverId = "broken")

        assertEquals(WatchMarkOutcome.MARKED, actions.setWatched(movie, watched = true, copies = listOf(copy)))
        runCurrent()

        assertTrue(store.apply(movie).isWatched)
        assertFalse(store.apply(copy).isWatched)
    }

    @Test
    fun removingFromContinueWatchingNeedsAClientAndLeavesWatchStateAlone() = runTest {
        val actions = actions()
        val unavailable = assertFailsWith<ServerUnavailableException> { actions.removeFromContinueWatching(movie) }
        assertEquals(T.errors.reasonUnreachable, localizedErrorReason(unavailable))

        val client = RecordingBackend("srv", BackendKind.PLEX)
        client.removeFromContinueWatchingHandler = {}
        clients.register(client)
        val events = collectEvents()

        actions.removeFromContinueWatching(movie)
        runCurrent()

        assertTrue("removeFromContinueWatching:42" in client.calls)
        assertEquals(WatchStateChangeType.REMOVED_FROM_CONTINUE_WATCHING, events.single().changeType)
    }

    @Test
    fun aStopMarkOnPlexIsAnExplicitAcknowledgedMark() = runTest {
        val client = RecordingBackend("srv", BackendKind.PLEX)
        val events = collectEvents()

        client.markWatchedFromPlaybackStop(movie, notifier)
        runCurrent()

        assertEquals(listOf("42"), client.watched)
        assertTrue(events.single().serverAcknowledged)
    }

    @Test
    fun externalCompletionOnJellyfinMarksWatchedViaTheStopReportNotMarkWatched() = runTest {
        val client = RecordingBackend("srv", BackendKind.JELLYFIN)
        val events = collectEvents()

        client.markWatchedFromPlaybackStop(movie, notifier)
        runCurrent()

        assertTrue(client.watched.isEmpty(), "no explicit watched mark is sent to the server")
        assertEquals(WatchStateChangeType.WATCHED, events.single().changeType)
        assertFalse(events.single().serverAcknowledged)
    }

    @Test
    fun aDeliveredCrossingMarksWatchedLocallyAndNeverIssuesTheExplicitMark() = runTest {
        val client = RecordingBackend("srv", BackendKind.PLEX)
        val events = collectEvents()

        val patchId = client.notifyWatchedFromPlaybackSession(movie, notifier)
        runCurrent()

        assertNotNull(patchId)
        assertTrue(client.calls.isEmpty(), "a delivered crossing issues no server call")
        assertEquals(patchId, events.single().patchId)
        assertFalse(events.single().serverAcknowledged)
    }
}
