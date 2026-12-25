package com.edde746.plezy.servers

import com.edde746.plezy.backend.MediaServerHttpErrorType
import com.edde746.plezy.backend.MediaServerHttpException
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.model.buildGlobalKey
import com.edde746.plezy.model.WatchedRule
import com.edde746.plezy.strings.T
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

class OfflineWatchSyncServiceTest {
    private val data = offlineWatchData()
    private val queue = data.offlineWatch
    private val downloads = FakeOfflineWatchDownloads()
    private val clients = FakeWatchClients()
    private val notifier = WatchStateNotifier()
    private val trackers = RecordingTrackers()
    private val offlineMode = ToggleOfflineMode()
    private val ownServers = FakeOwnServers()
    private var cachedThresholdPercent: Int? = null

    /** The connections bound to a profile; one not here is bound to every user its rows name. */
    private val bound = mutableMapOf<String, Set<String>>()

    private val srv = ServerId("srv")
    private val jf = ServerId("jf-machine")
    private val plex = ServerId("plex-machine")
    private val emby = ServerId("emby-machine")

    @AfterTest
    fun close() = data.close()

    private fun TestScope.service(
        minSyncInterval: Duration = Duration.ZERO,
        forceSyncOnResume: Boolean = false,
        trackers: ProfileTrackerWatchMarks = this@OfflineWatchSyncServiceTest.trackers,
    ) = offlineWatchSync(
        notifier, clients, offlineMode, trackers, queue, downloads, { cachedThresholdPercent }, minSyncInterval, forceSyncOnResume, ownServers,
        boundConnections = { profileId -> bound[profileId] ?: queue.pendingActions(profileId).mapNotNullTo(mutableSetOf()) { it.clientScopeId } },
    )

    private fun jellyfinUser(userId: String) = RecordingBackend("jf-machine", BackendKind.JELLYFIN, scopeId = "jf-machine/$userId")

    private fun embyUser(userId: String) = RecordingBackend("emby-machine", BackendKind.EMBY, scopeId = "emby-machine/$userId")

    private fun plexProfileClient(profileId: String) =
        RecordingBackend("plex-machine", BackendKind.PLEX, scopeId = PlexProfileScopeId.of(plex, profileId).value)

    /** The requests a pull made of this server for the state of its films. */
    private val RecordingBackend.pulls: Int get() = calls.count { it.startsWith("fetchItems:") }

    private fun movie(id: String, serverId: String = "srv") = MediaItem(id = id, backend = BackendKind.JELLYFIN, kind = MediaKind.MOVIE, serverId = serverId)

    // Initial state.

    @Test
    fun aFreshlyConstructedServiceHasNoPendingCount() = runTest {
        val svc = service()

        assertEquals(0, svc.getPendingSyncCount())
        assertNull(svc.getLocalWatchStatus("srv:nonexistent"))
    }

    @Test
    fun theWatchedRuleFallsBackToNinetyPercentWithoutAClientOrAStoredSetting() = runTest {
        assertEquals(WatchedRule.Plex(thresholdPercent = 90), service().watchedRule(ServerId("unknown-server"), "42"))
    }

    @Test
    fun theWatchedRuleIsTheMediaBrowserClientsElseTheStoredPlexThreshold() = runTest {
        val svc = service()
        cachedThresholdPercent = 80
        assertEquals(WatchedRule.Plex(thresholdPercent = 80), svc.watchedRule(plex, "42"), "no client: the stored setting")

        clients.register(plexProfileClient("p1").apply { rule = WatchedRule.Plex(thresholdPercent = 50) })
        assertEquals(WatchedRule.Plex(thresholdPercent = 80), svc.watchedRule(plex, "42"), "prefs not loaded: the stored setting still")

        val emby = WatchedRule.MediaBrowser(minResumePct = 2, maxResumePct = 95, minResumeDurationSeconds = 120)
        clients.register(jellyfinUser("user-a").apply { rule = emby })
        assertEquals(emby, svc.watchedRule(jf, "42"))
    }

    @Test
    fun aShortMediaBrowserItemPastMinResumePctQueuesAsWatched() = runTest {
        val svc = service()
        svc.setActiveProfileId("p1")
        clients.register(jellyfinUser("user-a"))

        svc.queueProgressUpdate(jf, "short", viewOffsetMs = 45_000, durationMs = 90_000)
        svc.queueProgressUpdate(jf, "long", viewOffsetMs = 450_000, durationMs = 900_000)

        assertTrue(queue.latest("jf-machine:short")!!.shouldMarkWatched, "under five minutes the server marks it played")
        assertFalse(queue.latest("jf-machine:long")!!.shouldMarkWatched)
    }

    // Queueing marks.

    @Test
    fun queueMarkWatchedPersistsAWatchedActionAndBumpsPendingCount() = runTest {
        val svc = service()

        svc.queueMarkWatched(srv, "42")

        assertEquals(1, svc.getPendingSyncCount())
        val action = queue.latest("srv:42")!!
        assertEquals(OfflineWatchActionType.WATCHED, action.type)
        assertEquals(srv, action.serverId)
        assertEquals("42", action.itemId)
    }

    @Test
    fun queueMarkUnwatchedPersistsAnUnwatchedAction() = runTest {
        service().queueMarkUnwatched(srv, "42")

        assertEquals(OfflineWatchActionType.UNWATCHED, queue.latest("srv:42")?.type)
    }

    // Replay.

    @Test
    fun serverUnavailableKeepsQueuedActionWithoutConsumingAttempts() = runTest {
        val svc = service()
        svc.setActiveProfileId("p1")
        svc.queueMarkWatched(srv, "42")

        svc.syncPendingItems()

        val action = queue.latest("srv:42")!!
        assertEquals(0, action.syncAttempts)
        assertNull(action.lastError)
    }

    @Test
    fun maxAttemptActionIsRetainedForExplicitCleanupInsteadOfDeleted() = runTest {
        val svc = service()
        svc.setActiveProfileId("p1")
        val client = RecordingBackend("srv", BackendKind.PLEX)
        clients.register(client)
        svc.queueMarkWatched(srv, "42")
        repeat(OfflineWatchSyncService.MAX_SYNC_ATTEMPTS) {
            val action = queue.latest("srv:42")!!
            queue.recordFailedAttemptIfUnchanged(action.rowId, action.updatedAt, "server error")
        }

        svc.syncPendingItems()

        val retained = queue.latest("srv:42")!!
        assertEquals(OfflineWatchSyncService.MAX_SYNC_ATTEMPTS, retained.syncAttempts)
        assertEquals("server error", retained.lastError)
        assertTrue(client.watched.isEmpty())
        assertEquals(1, svc.unsyncedCount.value, "the user sees it and can retry or discard it")
    }

    @Test
    fun aTimeoutSpendsNoAttemptAndHoldsTheServersOtherActionsForTheNextPass() = runTest {
        val svc = service()
        svc.setActiveProfileId("p1")
        val client = RecordingBackend("srv", BackendKind.PLEX)
        var calls = 0
        client.markWatchedHandler = {
            calls++
            throw MediaServerHttpException(MediaServerHttpErrorType.CONNECTION_TIMEOUT, "timed out")
        }
        clients.register(client)
        svc.queueMarkWatched(srv, "42")
        svc.queueMarkWatched(srv, "43")

        repeat(OfflineWatchSyncService.MAX_SYNC_ATTEMPTS + 1) { svc.syncPendingItems() }

        assertEquals(0, queue.latest("srv:42")!!.syncAttempts)
        assertEquals(0, queue.latest("srv:43")!!.syncAttempts)
        assertEquals(OfflineWatchSyncService.MAX_SYNC_ATTEMPTS + 1, calls, "one request a pass while the server doesn't answer")
        assertEquals(0, svc.unsyncedCount.value)
    }

    @Test
    fun aWriteTheServerKeepsRefusingBecomesUnsyncedAfterItsAttempts() = runTest {
        val svc = service()
        svc.setActiveProfileId("p1")
        val client = RecordingBackend("srv", BackendKind.PLEX)
        client.markWatchedHandler = { throw MediaServerHttpException(MediaServerHttpErrorType.UNKNOWN, "not found", statusCode = 404) }
        clients.register(client)
        svc.queueMarkWatched(srv, "42")

        repeat(OfflineWatchSyncService.MAX_SYNC_ATTEMPTS - 1) { svc.syncPendingItems() }
        assertEquals(0, svc.unsyncedCount.value)
        svc.syncPendingItems()

        assertEquals(1, svc.unsyncedCount.value)
    }

    @Test
    fun retryReplaysUnsyncedActionsOnceAndSaysWhyOneStillFailed() = runTest {
        val svc = service()
        svc.setActiveProfileId("p1")
        val client = RecordingBackend("srv", BackendKind.PLEX)
        clients.register(client)
        svc.queueMarkWatched(srv, "42")
        useUpAttempts("srv:42")
        client.markWatchedHandler = { throw MediaServerHttpException(MediaServerHttpErrorType.UNKNOWN, "not found", statusCode = 404) }

        assertEquals(T.errors.reasonNotFound, svc.retryUnsynced())
        assertEquals(1, svc.unsyncedCount.value)

        client.markWatchedHandler = { client.watched += it.id }
        assertNull(svc.retryUnsynced())
        assertEquals(listOf("42"), client.watched)
        assertNull(queue.latest("srv:42"))
        assertEquals(0, svc.unsyncedCount.value)
    }

    @Test
    fun retryWhileTheServerIsAwaySaysItCouldNotBeReached() = runTest {
        val svc = service()
        svc.setActiveProfileId("p1")
        svc.queueMarkWatched(srv, "42")
        useUpAttempts("srv:42")

        assertEquals(T.errors.reasonUnreachable, svc.retryUnsynced())
        assertEquals(1, svc.unsyncedCount.value)
    }

    @Test
    fun discardDropsOnlyUnsyncedActionsAndLetsTheServersStateShowAgain() = runTest {
        val svc = service()
        svc.setActiveProfileId("p1")
        val promotions = mutableListOf<WatchPatchPromotion>()
        backgroundScope.launch { notifier.promotions.collect { promotions += it } }
        runCurrent()
        val unsynced = svc.queueMarkWatched(srv, "42")
        useUpAttempts("srv:42")
        svc.queueMarkWatched(srv, "43")

        svc.discardUnsynced("p1")
        runCurrent()

        assertNull(queue.latest("srv:42"))
        assertEquals(0, queue.latest("srv:43")!!.syncAttempts)
        assertEquals(listOf(WatchPatchPromotion(WatchPatchId.offlineAction("p1", unsynced.rowId, unsynced.revision))), promotions)
        assertEquals(0, svc.unsyncedCount.value)
    }

    private suspend fun useUpAttempts(globalKey: String) = repeat(OfflineWatchSyncService.MAX_SYNC_ATTEMPTS) {
        val action = queue.latest(globalKey)!!
        queue.recordFailedAttemptIfUnchanged(action.rowId, action.updatedAt, "refused")
    }

    @Test
    fun partialPlexOfflineProgressReplaysAsOfflineStoppedProgress() = runTest {
        val svc = service()
        svc.setActiveProfileId("p1")
        val client = RecordingBackend("srv", BackendKind.PLEX)
        clients.register(client)
        svc.queueProgressUpdate(srv, "42", viewOffsetMs = 50_000, durationMs = 100_000)
        val queued = queue.latest("srv:42")!!

        svc.syncPendingItems()

        assertEquals(listOf(50_000L), client.started.map { it.positionMs })
        assertEquals(listOf(50_000L), client.stopped.map { it.positionMs })
        val report = client.stopped.single().report!!
        assertTrue(report.isOfflineReplay)
        assertEquals(queued.updatedAt, report.recordedAt?.toEpochMilliseconds())
        assertTrue(client.watched.isEmpty())
        assertEquals(0, svc.getPendingSyncCount())
    }

    @Test
    fun unknownDurationOfflineProgressStillReplaysStoppedPosition() = runTest {
        val svc = service()
        svc.setActiveProfileId("p1")
        val client = RecordingBackend("srv", BackendKind.PLEX)
        clients.register(client)
        svc.queueProgressUpdate(srv, "42", viewOffsetMs = 50_000, durationMs = null)

        svc.syncPendingItems()

        assertEquals(listOf(RecordingBackend.Report("42", 50_000, null)), client.started)
        assertEquals(50_000L, client.stopped.single().positionMs)
        assertNull(client.stopped.single().durationMs)
        assertTrue(client.watched.isEmpty())
        assertEquals(0, svc.getPendingSyncCount())
    }

    private val everyBackend = listOf(BackendKind.PLEX, BackendKind.JELLYFIN, BackendKind.EMBY)

    private fun RecordingBackend.writes(): List<String> =
        watched.map { "watched $it" } + playStates.map { "${it.itemId} at ${it.positionMs}" } + stopped.map { "${it.itemId} at ${it.positionMs}" }

    /** A session or a report at the end beside the mark would count a second play. */
    @Test
    fun aFinishedOfflinePlaybackIsOneMarkAtItsTimeOnEveryBackend() = runTest {
        for (backend in everyBackend) {
            val svc = service()
            svc.setActiveProfileId("p1")
            val client = RecordingBackend("srv-${backend.id}", backend)
            clients.register(client)
            svc.queueProgressUpdate(client.serverId, "42", viewOffsetMs = 500_000, durationMs = 1_000_000)
            svc.queueProgressUpdate(client.serverId, "42", viewOffsetMs = 950_000, durationMs = 1_000_000)
            val queued = queue.latest("${client.serverId}:42")!!
            trackers.marks.clear()

            svc.syncPendingItems()

            assertEquals(listOf("watched 42"), client.writes(), backend.id)
            assertTrue(client.started.isEmpty(), backend.id)
            assertEquals(listOf<Instant?>(Instant.fromEpochMilliseconds(queued.updatedAt)), client.watchedAt, backend.id)
            assertEquals(listOf("42" to true), trackers.marks, backend.id)
            assertEquals(0, svc.getPendingSyncCount(), backend.id)
        }
    }

    @Test
    fun eachFinishedPlaybackCountsAndOneThatFinishesTwiceCountsOnce() = runTest {
        for (backend in everyBackend) {
            val svc = service()
            svc.setActiveProfileId("p1")
            val client = RecordingBackend("srv-${backend.id}", backend)
            clients.register(client)
            suspend fun play(item: String, vararg positions: Int) {
                var recorded = false
                for (position in positions) {
                    recorded = svc.queueProgressUpdate(client.serverId, item, position * 10_000L, 1_000_000, watchRecorded = recorded) || recorded
                }
            }
            play("twice", 50, 95, 96)
            play("twice", 10, 97)
            play("back", 95, 40, 98)

            svc.syncPendingItems()

            assertEquals(listOf("watched back", "watched twice", "watched twice"), client.writes().sorted(), backend.id)
        }
    }

    /** The server stamps the finished playback as played now, later than the position queued after it. */
    @Test
    fun aPositionAfterAFinishedPlaybackOrAMarkReachesTheServerAfterIt() = runTest {
        for (backend in everyBackend) {
            val svc = service()
            svc.setActiveProfileId("p1")
            val client = RecordingBackend("srv-${backend.id}", backend)
            clients.register(client)
            val played = mutableSetOf<String>()
            client.markWatchedHandler = {
                played += it.id
                client.watched += it.id
            }
            client.items = { id ->
                MediaItem(
                    id = id, backend = backend, kind = MediaKind.MOVIE, serverId = client.serverId.value, viewCount = if (id in played) 1 else 0,
                    lastViewedAt = if (id in played) 4_000_000_000 else null,
                )
            }
            svc.queueProgressUpdate(client.serverId, "finished", viewOffsetMs = 950_000, durationMs = 1_000_000)
            svc.queueProgressUpdate(client.serverId, "finished", viewOffsetMs = 400_000, durationMs = 1_000_000, watchRecorded = true)
            svc.queueMarkWatched(client.serverId, "marked")
            svc.queueProgressUpdate(client.serverId, "marked", viewOffsetMs = 300_000, durationMs = 1_000_000)

            assertEquals(true, svc.getLocalWatchStatus("${client.serverId}:finished"), "watched, partly played again")
            svc.syncPendingItems()

            assertEquals(listOf("watched finished", "watched marked", "finished at 400000", "marked at 300000"), client.writes(), backend.id)
            assertTrue(client.playStates.all { it.played }, backend.id)
            assertEquals(0, svc.getPendingSyncCount(), backend.id)
        }
    }

    @Test
    fun anActionTheServerRefusesHoldsBackTheLaterOnesOfItsItemAlone() = runTest {
        val svc = service()
        svc.setActiveProfileId("p1")
        val client = RecordingBackend("srv", BackendKind.PLEX)
        client.markWatchedHandler = {
            if (it.id == "42") throw MediaServerHttpException(MediaServerHttpErrorType.UNKNOWN, "refused", statusCode = 500)
            client.watched += it.id
        }
        clients.register(client)
        svc.queueProgressUpdate(srv, "42", viewOffsetMs = 95_000, durationMs = 100_000)
        svc.queueProgressUpdate(srv, "42", viewOffsetMs = 20_000, durationMs = 100_000, watchRecorded = true)
        svc.queueProgressUpdate(srv, "43", viewOffsetMs = 95_000, durationMs = 100_000)

        repeat(OfflineWatchSyncService.MAX_SYNC_ATTEMPTS + 1) { svc.syncPendingItems() }
        assertEquals(listOf("watched 43"), client.writes(), "a finish that lands later would clear the position")
        assertEquals(1, svc.unsyncedCount.value)

        client.markWatchedHandler = { client.watched += it.id }
        assertNull(svc.retryUnsynced())
        svc.syncPendingItems()
        assertEquals(listOf("watched 43", "watched 42", "42 at 20000"), client.writes())
    }

    /** Plex stamps a replay as played now, as it does a play on another device. */
    @Test
    fun aPositionAPassAfterItsFinishIsWrittenUnlessPlayedElsewhereSinceThen() = runTest {
        for (backend in everyBackend) for (playedElsewhere in listOf(false, true)) {
            val svc = service()
            svc.setActiveProfileId("p1")
            val client = RecordingBackend("srv-${backend.id}-$playedElsewhere", backend)
            clients.register(client)
            var lastViewedAt: Long? = null
            client.markWatchedHandler = {
                client.watched += it.id
                lastViewedAt = queue.latest("${client.serverId}:42")!!.updatedAt / 1000 + 5
            }
            client.serverItems = { throw MediaServerHttpException(MediaServerHttpErrorType.UNKNOWN, "busy", statusCode = 500) }
            svc.queueProgressUpdate(client.serverId, "42", viewOffsetMs = 950_000, durationMs = 1_000_000)
            svc.queueProgressUpdate(client.serverId, "42", viewOffsetMs = 400_000, durationMs = 1_000_000, watchRecorded = true)

            svc.syncPendingItems()
            assertEquals(listOf("watched 42"), client.writes(), backend.id)

            if (playedElsewhere) lastViewedAt = lastViewedAt!! + 3600
            client.serverItems = { MediaItem(id = it, backend = backend, kind = MediaKind.MOVIE, serverId = client.serverId.value, viewCount = 1, lastViewedAt = lastViewedAt) }
            svc.syncPendingItems()
            assertEquals(if (playedElsewhere) listOf("watched 42") else listOf("watched 42", "42 at 400000"), client.writes(), backend.id)
            assertEquals(0, svc.getPendingSyncCount(), backend.id)
        }
    }

    /** The server comes back while the playback goes on, with a rule that counts an earlier position than offline's. */
    @Test
    fun aPlaybackCountedWhileItGoesOnCountsNoSecondTimeAsItEnds() = runTest {
        for (backend in everyBackend) for (duringTheMark in listOf(false, true)) {
            val svc = service()
            svc.setActiveProfileId("p1")
            val server = ServerId("srv-${backend.id}-$duringTheMark")
            val playback = svc.owner(server)
            svc.queueProgressUpdate(server, "clip", viewOffsetMs = 102_000, durationMs = 120_000, owner = playback)
            val client = RecordingBackend(server.value, backend)
            client.rule = if (backend.usesMediaBrowserApi) WatchedRule.MediaBrowser.JELLYFIN else WatchedRule.Plex(thresholdPercent = 80)
            clients.register(client)
            if (duringTheMark) {
                client.markWatchedHandler = {
                    client.watched += it.id
                    svc.queueProgressUpdate(server, "clip", viewOffsetMs = 118_000, durationMs = 120_000, owner = playback)
                }
            }
            svc.syncPendingItems()

            svc.queueProgressUpdate(server, "clip", viewOffsetMs = 104_000, durationMs = 120_000, owner = playback)
            svc.queueProgressUpdate(server, "clip", viewOffsetMs = 120_000, durationMs = 120_000, owner = playback)
            svc.syncPendingItems()
            assertEquals(listOf("watched clip"), client.writes(), server.value)

            svc.queueProgressUpdate(server, "clip", viewOffsetMs = 120_000, durationMs = 120_000)
            svc.syncPendingItems()
            assertEquals(listOf("watched clip", "watched clip"), client.writes(), "another playback")
        }
    }

    /** A download from before scopes queues without one until its server's client is there. */
    @Test
    fun aPlaybackCountedInOneScopeCountsNoSecondTimeInTheNext() = runTest {
        val svc = service()
        svc.setActiveProfileId("p1")
        val client = plexProfileClient("p1")
        client.rule = WatchedRule.Plex(thresholdPercent = 80)
        for (duringTheMark in listOf(true, false)) {
            clients.unregister(client)
            client.watched.clear()
            val playback = svc.owner(plex)
            val finish: suspend () -> Unit = {
                svc.queueProgressUpdate(plex, "clip", viewOffsetMs = 118_000, durationMs = 120_000, owner = playback)
            }
            svc.queueProgressUpdate(plex, "clip", viewOffsetMs = 102_000, durationMs = 120_000, owner = playback)
            clients.register(client)
            client.markWatchedHandler = {
                client.watched += it.id
                if (duringTheMark) finish()
            }
            if (!duringTheMark) finish()
            svc.syncPendingItems()
            svc.syncPendingItems()

            assertEquals(listOf("watched clip"), client.writes(), "during the mark: $duringTheMark")
            assertEquals(0, svc.getPendingSyncCount())
        }
    }

    @Test
    fun aPlaybackBegunWhileTheLastOnesPositionIsCountedCountsToo() = runTest {
        for (backend in everyBackend) {
            val svc = service()
            svc.setActiveProfileId("p1")
            val server = ServerId("srv-${backend.id}")
            svc.queueProgressUpdate(server, "clip", viewOffsetMs = 102_000, durationMs = 120_000)
            val client = RecordingBackend(server.value, backend)
            client.rule = if (backend.usesMediaBrowserApi) WatchedRule.MediaBrowser.JELLYFIN else WatchedRule.Plex(thresholdPercent = 80)
            clients.register(client)
            client.markWatchedHandler = {
                client.watched += it.id
                if (client.watched.size == 1) svc.queueProgressUpdate(server, "clip", viewOffsetMs = 118_000, durationMs = 120_000)
            }
            svc.syncPendingItems()
            svc.syncPendingItems()

            assertEquals(listOf("watched clip", "watched clip"), client.writes(), backend.id)
        }
    }

    /** Offline 90 % counts; a server's own rule counts any position of a short clip, or an earlier one. */
    @Test
    fun aPositionAfterItsPlaybackWasCountedCountsNothingWhateverTheServersRule() = runTest {
        for (backend in everyBackend) {
            val svc = service()
            svc.setActiveProfileId("p1")
            val server = ServerId("srv-${backend.id}")
            svc.queueProgressUpdate(server, "clip", viewOffsetMs = 114_000, durationMs = 120_000)
            svc.queueProgressUpdate(server, "clip", viewOffsetMs = 102_000, durationMs = 120_000, watchRecorded = true)
            svc.queueProgressUpdate(server, "left", viewOffsetMs = 102_000, durationMs = 120_000)
            val client = RecordingBackend(server.value, backend)
            client.rule = if (backend.usesMediaBrowserApi) WatchedRule.MediaBrowser.JELLYFIN else WatchedRule.Plex(thresholdPercent = 80)
            clients.register(client)

            svc.syncPendingItems()

            assertEquals(listOf("watched clip", "watched left"), client.writes(), backend.id)
            assertEquals(0, svc.getPendingSyncCount(), backend.id)
        }
    }

    @Test
    fun aPlaybacksProgressStaysItsOwnProfiles() = runTest {
        val svc = service()
        svc.setActiveProfileId("p1")
        clients.register(jellyfinUser("user-a"))
        val owner = svc.owner(jf)
        svc.setActiveProfileId("p2")
        clients.register(jellyfinUser("user-b"))
        svc.queueProgressUpdate(jf, "42", viewOffsetMs = 10_000, durationMs = 1_000_000)

        svc.queueProgressUpdate(jf, "42", viewOffsetMs = 990_000, durationMs = 1_000_000, owner = owner)
        svc.queueProgressUpdate(jf, "42", viewOffsetMs = 990_000, durationMs = 1_000_000, watchRecorded = true, owner = owner)

        assertEquals(listOf(990_000L to "jf-machine/user-a"), queue.pendingActions("p1").map { it.viewOffsetMs to it.clientScopeId })
        assertEquals(listOf(10_000L to "jf-machine/user-b"), queue.pendingActions("p2").map { it.viewOffsetMs to it.clientScopeId })
    }

    @Test
    fun aSharedDownloadsProgressIsQueuedAndReplayedAsItsOwnersUser() = runTest {
        val svc = service()
        val key = buildGlobalKey(jf, "42")
        // Made by user-a; the other profile owns it as user-b.
        downloads.clientScopes[key] = "jf-machine/user-a"
        downloads.ownerScopes["p2" to key] = "jf-machine/user-b"
        // A row an earlier release queued under the maker's user.
        queue.upsertProgress("p2", jf, "jf-machine/user-a", "42", 990_000, 1_000_000, shouldMarkWatched = true)
        bound["p2"] = setOf("jf-machine/user-b")
        svc.setActiveProfileId("p2")
        // Played offline, no client bound.
        svc.queueProgressUpdate(jf, "42", viewOffsetMs = 500_000, durationMs = 1_000_000)

        assertEquals("jf-machine/user-b", queue.pendingActions("p2").single { it.viewOffsetMs == 500_000L }.clientScopeId)
        // The maker's client is still there as the server comes back.
        val userA = jellyfinUser("user-a")
        clients.register(userA)
        svc.syncPendingItems()
        assertEquals(emptyList(), userA.writes(), "the maker's account hears nothing of it")
    }

    @Test
    fun withItsShareRemovedAProfilesRowsReplayOnlyAsItsOwnUser() = runTest {
        val svc = service()
        // The other profile's copy went; the maker's record remains.
        downloads.clientScopes[buildGlobalKey(jf, "42")] = "jf-machine/user-a"
        downloads.notOwned += "p2" to buildGlobalKey(jf, "42")
        queue.upsertProgress("p2", jf, "jf-machine/user-a", "42", 990_000, 1_000_000, shouldMarkWatched = true)
        queue.upsertProgress("p2", jf, "jf-machine/user-b", "43", 990_000, 1_000_000, shouldMarkWatched = true)
        bound["p2"] = setOf("jf-machine/user-b")
        svc.setActiveProfileId("p2")
        val userA = jellyfinUser("user-a")
        val userB = jellyfinUser("user-b")
        clients.register(userA)
        clients.register(userB)

        svc.syncPendingItems()

        assertEquals(emptyList(), userA.writes())
        assertEquals(listOf("watched 43"), userB.writes())
    }

    @Test
    fun aDownloadBothProfilesDeletedReachesOnlyAUserBoundToTheRowsProfile() = runTest {
        val svc = service()
        // No record of the download is left; an earlier release queued the profile's play as the other profile's user.
        queue.upsertProgress("p2", jf, "jf-machine/user-a", "42", 990_000, 1_000_000, shouldMarkWatched = true)
        queue.insertMark("p2", jf, "jf-machine/user-b", "42", OfflineWatchActionType.WATCHED)
        bound["p2"] = setOf("jf-machine/user-b")
        svc.setActiveProfileId("p2")
        val userA = jellyfinUser("user-a")
        val userB = jellyfinUser("user-b")
        clients.register(userA)
        clients.register(userB)

        svc.syncPendingItems()

        assertEquals(emptyList(), userA.writes())
        assertEquals(listOf("watched 42"), userB.writes())
        assertEquals(listOf("jf-machine/user-a"), queue.pendingActions("p2").map { it.clientScopeId })
    }

    /** Playbacks from before scopes reach the same Plex user as the ones after. */
    @Test
    fun aRefusedPlexActionWithoutAScopeHoldsBackTheItemsLaterScopedOne() = runTest {
        val svc = service()
        svc.setActiveProfileId("p1")
        val client = plexProfileClient("p1")
        client.markWatchedHandler = { throw MediaServerHttpException(MediaServerHttpErrorType.UNKNOWN, "refused", statusCode = 500) }
        queue.upsertProgress("p1", plex, null, "42", 950_000, 1_000_000, shouldMarkWatched = true)
        clients.register(client)
        svc.queueProgressUpdate(plex, "42", viewOffsetMs = 400_000, durationMs = 1_000_000)

        repeat(OfflineWatchSyncService.MAX_SYNC_ATTEMPTS + 1) { svc.syncPendingItems() }
        assertEquals(emptyList(), client.writes())
    }

    @Test
    fun aLaterPlaybackLeavesTheFinishedOnesQueued() = runTest {
        val svc = service()
        svc.queueProgressUpdate(srv, "42", viewOffsetMs = 95_000, durationMs = 100_000)
        svc.queueProgressUpdate(srv, "42", viewOffsetMs = 20_000, durationMs = 100_000)
        for (acknowledged in listOf(false, true)) {
            notifier.notifyWatched(movie("42"), serverAcknowledged = acknowledged)
            runCurrent()
            assertEquals(listOf(true), queue.actionsForKeys(setOf("srv:42"), profileId = null).values.single().map { it.shouldMarkWatched })
        }
        notifier.notifyWatched(movie("42"), isNowWatched = false, serverAcknowledged = true)
        runCurrent()
        assertNull(queue.latest("srv:42"), "it would mark the item watched again")
    }

    @Test
    fun trackersThatFollowedAPlaybackHearNothingOfItsReplay() = runTest {
        for (backend in everyBackend) {
            val svc = service()
            svc.setActiveProfileId("p1")
            val client = RecordingBackend("srv-${backend.id}", backend)
            clients.register(client)
            svc.queueProgressUpdate(client.serverId, "followed", viewOffsetMs = 990_000, durationMs = 1_000_000, trackersTold = true)
            trackers.marks.clear()

            svc.syncPendingItems()

            assertEquals(listOf("watched followed"), client.writes(), backend.id)
            assertEquals(emptyList(), trackers.marks, backend.id)
        }
    }

    @Test
    fun aPushSaysSoOnceItEndedWhenAServerTookSomething() = runTest {
        val svc = service()
        svc.setActiveProfileId("p1")
        val writesAtReplayed = mutableListOf<Int>()
        val client = RecordingBackend("srv", BackendKind.PLEX)
        backgroundScope.launch { svc.replayed.collect { writesAtReplayed += client.watched.size } }
        runCurrent()
        svc.queueMarkWatched(srv, "42")
        svc.queueMarkWatched(srv, "43")
        svc.syncPendingItems()
        runCurrent()
        assertEquals(emptyList(), writesAtReplayed, "the server is away")

        clients.register(client)
        svc.syncPendingItems()
        runCurrent()
        svc.syncPendingItems()
        runCurrent()
        assertEquals(listOf(2), writesAtReplayed)
    }

    @Test
    fun partialMediaBrowserOfflineProgressWritesTheResumePointTheServerKeeps() = runTest {
        val svc = service()
        svc.setActiveProfileId("p1")
        val client = RecordingBackend("srv", BackendKind.EMBY)
        client.rule = WatchedRule.MediaBrowser.EMBY
        client.items = { id -> MediaItem(id = id, backend = BackendKind.EMBY, kind = MediaKind.MOVIE, serverId = "srv", viewCount = if (id == "seen") 1 else 0) }
        clients.register(client)
        svc.queueProgressUpdate(srv, "half", viewOffsetMs = 500_000, durationMs = 1_000_000)
        svc.queueProgressUpdate(srv, "start", viewOffsetMs = 10_000, durationMs = 1_000_000)
        svc.queueProgressUpdate(srv, "seen", viewOffsetMs = 500_000, durationMs = 1_000_000)
        val at = listOf("half", "start", "seen").associateWith { Instant.fromEpochMilliseconds(queue.latest("srv:$it")!!.updatedAt) }

        svc.syncPendingItems()

        assertTrue(client.started.isEmpty() && client.stopped.isEmpty())
        assertEquals(
            setOf(
                RecordingBackend.PlayState("half", 500_000, played = false, at.getValue("half")),
                RecordingBackend.PlayState("start", 0, played = false, at.getValue("start")),
                RecordingBackend.PlayState("seen", 500_000, played = true, at.getValue("seen")),
            ),
            client.playStates.toSet(),
            "under MinResumePct no resume point; an item already played stays played",
        )
        assertTrue(trackers.marks.isEmpty())
    }

    @Test
    fun anOfflinePositionOlderThanAPlayElsewhereIsDroppedACompletedWatchIsNot() = runTest {
        for (backend in listOf(BackendKind.PLEX, BackendKind.JELLYFIN, BackendKind.EMBY)) {
            val svc = service()
            svc.setActiveProfileId("p1")
            val id = "srv-${backend.id}"
            val client = RecordingBackend(id, backend)
            clients.register(client)
            svc.queueProgressUpdate(ServerId(id), "older", viewOffsetMs = 500_000, durationMs = 1_000_000)
            svc.queueProgressUpdate(ServerId(id), "newer", viewOffsetMs = 500_000, durationMs = 1_000_000)
            svc.queueProgressUpdate(ServerId(id), "done", viewOffsetMs = 990_000, durationMs = 1_000_000)
            val recorded = queue.latest("$id:older")!!.updatedAt / 1000
            client.items = { item ->
                val lastViewedAt = if (item == "newer") recorded - 60 else recorded + 60
                MediaItem(id = item, backend = backend, kind = MediaKind.MOVIE, serverId = id, lastViewedAt = lastViewedAt)
            }

            svc.syncPendingItems()

            val written = client.stopped.map { it.itemId } + client.playStates.map { it.itemId } + client.watched
            assertEquals(setOf("newer", "done"), written.toSet(), backend.id)
            assertNull(queue.latest("$id:older"), backend.id)
        }
    }

    /** The cached item can be older than a play on another device. */
    @Test
    fun anOfflinePositionWaitsWhileItsItemCannotBeReadFromTheServer() = runTest {
        for (backend in listOf(BackendKind.PLEX, BackendKind.JELLYFIN, BackendKind.EMBY)) {
            for (status in listOf(null, 503, 404)) {
                val svc = service()
                svc.setActiveProfileId("p1")
                val id = "srv-${backend.id}-$status"
                val client = RecordingBackend(id, backend)
                clients.register(client)
                client.serverItems = {
                    if (status == 404) null else throw MediaServerHttpException(if (status == null) MediaServerHttpErrorType.CONNECTION_TIMEOUT else MediaServerHttpErrorType.UNKNOWN, "no answer", statusCode = status)
                }
                svc.queueProgressUpdate(ServerId(id), "42", viewOffsetMs = 500_000, durationMs = 1_000_000)

                svc.syncPendingItems()

                assertEquals(emptyList(), client.started + client.stopped, id)
                assertEquals(emptyList(), client.playStates, id)
                assertTrue(queue.latest("$id:42") != null, id)
            }
        }
    }

    @Test
    fun aMediaBrowserReplayWhoseWriteFailsStaysQueuedWithAnAttempt() = runTest {
        val svc = service()
        svc.setActiveProfileId("p1")
        val client = RecordingBackend("srv", BackendKind.JELLYFIN)
        client.writePlayStateHandler = { _, _, _, _ -> throw IllegalStateException("refused") }
        clients.register(client)
        svc.queueProgressUpdate(srv, "42", viewOffsetMs = 500_000, durationMs = 1_000_000)

        svc.syncPendingItems()

        val action = queue.latest("srv:42")!!
        assertEquals(1, action.syncAttempts)
        assertTrue(action.lastError!!.contains("refused"))
    }

    @Test
    fun aReplayedActionIsDeletedAndItsOfflinePatchPromoted() = runTest {
        val svc = service()
        svc.setActiveProfileId("p1")
        clients.register(RecordingBackend("srv", BackendKind.PLEX))
        val promotions = mutableListOf<WatchPatchPromotion>()
        backgroundScope.launch { notifier.promotions.collect { promotions += it } }
        runCurrent()
        val queued = svc.queueMarkWatched(srv, "42")

        svc.syncPendingItems()
        runCurrent()

        assertNull(queue.latest("srv:42"))
        assertEquals(listOf(WatchPatchPromotion(WatchPatchId.offlineAction("p1", queued.rowId, queued.revision))), promotions)
    }

    // Profile scoping.

    @Test
    fun defersEntirelyWhenNoProfileIsActive() = runTest {
        val svc = service()
        svc.setActiveProfileId("p1")
        val client = RecordingBackend("srv", BackendKind.PLEX)
        clients.register(client)
        svc.queueMarkWatched(srv, "42")

        svc.setActiveProfileId(null)
        svc.syncPendingItems()

        assertTrue(client.watched.isEmpty())
        assertEquals(1, pendingCount(null))
    }

    @Test
    fun requeuesRemainingActionsWhenTheActiveProfileChangesMidSync() = runTest {
        val svc = service()
        svc.setActiveProfileId("p1")
        val client = jellyfinUser("user-a")
        client.markWatchedHandler = {
            client.watched += it.id
            svc.setActiveProfileId("p2")
        }
        clients.register(client)
        svc.queueMarkWatched(jf, "item-1")
        svc.queueMarkWatched(jf, "item-2")

        svc.syncPendingItems()

        assertEquals(1, client.watched.size)
        assertEquals(listOf("item-1" to true), trackers.marks)
        assertEquals(listOf("item-2"), queue.pendingActions("p1").map { it.itemId }, "the server took the first: again, it would count twice")
    }

    @Test
    fun aReplayInFlightAcrossAProfileSwitchNeverMarksTheNewProfilesTrackers() = runTest {
        // Each profile's trackers record what reaches them.
        val marked = mutableListOf<String>()
        val svc = service(
            trackers = object : ProfileTrackerWatchMarks {
                override fun forProfile(profileId: String) = TrackerWatchMarks { item, _, watched -> marked += "$profileId ${item.id} $watched" }

                override fun forServerChanges(profileId: String): TrackerWatchMarks = throw AssertionError("no pull here")
            },
        )
        svc.setActiveProfileId("profile-a")
        val client = jellyfinUser("user-a")
        val writing = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        client.markWatchedHandler = {
            writing.complete(Unit)
            release.await()
            client.watched += it.id
        }
        clients.register(client)
        svc.queueMarkWatched(jf, "item-1")

        val sync = launch { svc.syncPendingItems() }
        writing.await()
        svc.setActiveProfileId("profile-b")
        release.complete(Unit)
        sync.join()

        assertEquals(0, pendingCount("profile-a"), "the server took it")

        svc.setActiveProfileId("profile-a")
        svc.syncPendingItems()
        assertEquals(listOf("item-1"), client.watched)
        assertEquals(listOf("profile-a item-1 true"), marked)
    }

    @Test
    fun legacyActionsAreAdoptedOnlyWhenExactlyOneProfileExists() = runTest {
        val svc = service()
        queue.insertMark(null, srv, null, "1", OfflineWatchActionType.WATCHED)

        svc.setActiveProfileId("p1", availableProfileCount = 2)
        assertEquals(0, svc.getPendingSyncCount())

        svc.setActiveProfileId("p2", availableProfileCount = 1)
        runCurrent()
        assertEquals(1, svc.getPendingSyncCount())
        assertEquals("p2", queue.latest("srv:1")?.profileId)
    }

    // Progress queueing.

    @Test
    fun persistsAProgressRowWithShouldMarkWatchedFalseBelowThreshold() = runTest {
        service().queueProgressUpdate(srv, "42", viewOffsetMs = 50, durationMs = 100)

        val action = queue.latest("srv:42")!!
        assertEquals(OfflineWatchActionType.PROGRESS, action.type)
        assertEquals(50L, action.viewOffsetMs)
        assertEquals(100L, action.durationMs)
        assertFalse(action.shouldMarkWatched)
    }

    @Test
    fun persistsUnknownDurationProgressWithoutMarkingWatched() = runTest {
        service().queueProgressUpdate(srv, "42", viewOffsetMs = 50, durationMs = null)

        val action = queue.latest("srv:42")!!
        assertEquals(50L, action.viewOffsetMs)
        assertNull(action.durationMs)
        assertFalse(action.shouldMarkWatched)
    }

    @Test
    fun persistsShouldMarkWatchedTrueAtOrAboveTheDefaultThreshold() = runTest {
        service().queueProgressUpdate(srv, "42", viewOffsetMs = 95, durationMs = 100)

        assertTrue(queue.latest("srv:42")!!.shouldMarkWatched)
    }

    // Queued progress superseded by a watch-state write.

    @Test
    fun aWatchedEventDropsTheQueuedProgressRowForThatItem() = runTest {
        val svc = service()
        svc.queueProgressUpdate(srv, "42", viewOffsetMs = 50_000, durationMs = 100_000)
        assertEquals(1, svc.getPendingSyncCount())

        notifier.notifyWatched(movie("42"))
        runCurrent()

        assertEquals(0, svc.getPendingSyncCount())
        assertNull(queue.latest("srv:42"))
    }

    @Test
    fun anUnwatchedEventDropsItToo() = runTest {
        val svc = service()
        svc.queueProgressUpdate(srv, "42", viewOffsetMs = 50_000, durationMs = 100_000)

        notifier.notifyWatched(movie("42"), isNowWatched = false)
        runCurrent()

        assertEquals(0, svc.getPendingSyncCount())
    }

    @Test
    fun otherItemsAreLeftAlone() = runTest {
        val svc = service()
        svc.queueProgressUpdate(srv, "42", viewOffsetMs = 50_000, durationMs = 100_000)
        svc.queueProgressUpdate(srv, "43", viewOffsetMs = 50_000, durationMs = 100_000)
        svc.queueMarkWatched(srv, "44")

        notifier.notifyWatched(movie("42"), serverAcknowledged = true)
        runCurrent()

        assertNull(queue.latest("srv:42"))
        assertEquals(OfflineWatchActionType.PROGRESS, queue.latest("srv:43")?.type)
        assertEquals(OfflineWatchActionType.WATCHED, queue.latest("srv:44")?.type)
    }

    @Test
    fun anAcknowledgedOnlineMarkDropsAnOlderQueuedOppositeMark() = runTest {
        val svc = service()
        svc.queueMarkUnwatched(srv, "42")

        notifier.notifyWatched(movie("42"), serverAcknowledged = true)
        runCurrent()

        assertNull(queue.latest("srv:42"), "replaying the older unwatched mark would undo the online one")
    }

    @Test
    fun anActionQueuedAfterAnAcknowledgedOnlineMarkStays() = runTest {
        val svc = service()
        notifier.notifyWatched(movie("42"), serverAcknowledged = true)
        runCurrent()

        svc.queueMarkUnwatched(srv, "42")
        runCurrent()

        assertEquals(OfflineWatchActionType.UNWATCHED, queue.latest("srv:42")?.type)
    }

    @Test
    fun progressRecordedAfterTheMarkSurvivesThatIsARewatch() = runTest {
        val svc = service()
        notifier.notifyWatched(movie("42"))
        runCurrent()

        svc.queueProgressUpdate(srv, "42", viewOffsetMs = 5000, durationMs = 100_000)

        assertEquals(5000L, queue.latest("srv:42")?.viewOffsetMs)
    }

    @Test
    fun aPositionQueuedAfterAnOfflineMarkStaysWhenTheMarkIsAnnounced() = runTest {
        val svc = service()
        svc.queueProgressUpdate(srv, "42", viewOffsetMs = 9000, durationMs = 100_000)
        val mark = svc.queueMarkWatched(srv, "42")
        svc.queueProgressUpdate(srv, "42", viewOffsetMs = 5000, durationMs = 100_000)

        notifier.notifyWatched(movie("42"), patchId = WatchPatchId.offlineAction(null, mark.rowId, mark.revision))
        runCurrent()
        assertEquals(listOf(5000L, null), queue.actionsForKeys(setOf("srv:42"), profileId = null).getValue("srv:42").map { it.viewOffsetMs })
    }

    /** An online mark can answer after the profile changed. */
    @Test
    fun aMarkThatAnswersAfterAProfileSwitchLeavesTheNewProfilesActions() = runTest {
        val svc = service()
        svc.setActiveProfileId("p1")
        clients.register(jellyfinUser("user-a"))
        svc.queueProgressUpdate(jf, "42", viewOffsetMs = 990_000, durationMs = 1_000_000)
        svc.setActiveProfileId("p2")
        clients.register(jellyfinUser("user-b"))
        svc.queueProgressUpdate(jf, "42", viewOffsetMs = 990_000, durationMs = 1_000_000)
        svc.queueProgressUpdate(jf, "42", viewOffsetMs = 300_000, durationMs = 1_000_000)

        notifier.notifyWatched(movie("42", "jf-machine"), isNowWatched = false, cacheServerId = "jf-machine/user-a", serverAcknowledged = true)
        runCurrent()

        assertEquals(emptyList(), queue.pendingActions("p1"), "one would mark the item watched again")
        assertEquals(listOf<Long?>(990_000, 300_000), queue.pendingActions("p2").map { it.viewOffsetMs })
    }

    @Test
    fun aSupersededRowNeverReachesTheServerOnTheNextSync() = runTest {
        val svc = service()
        svc.setActiveProfileId("p1")
        val client = RecordingBackend("srv", BackendKind.JELLYFIN)
        clients.register(client)
        svc.queueProgressUpdate(srv, "42", viewOffsetMs = 50_000, durationMs = 100_000)

        notifier.notifyWatched(movie("42"))
        runCurrent()
        svc.syncPendingItems()

        assertTrue(client.stopped.isEmpty())
        assertTrue(client.started.isEmpty())
    }

    // Local status queries.

    @Test
    fun localWatchStatusFollowsTheQueuedAction() = runTest {
        val svc = service()
        assertNull(svc.getLocalWatchStatus("srv:none"))

        svc.queueMarkWatched(srv, "1")
        svc.queueMarkUnwatched(srv, "2")
        assertEquals(true, svc.getLocalWatchStatus("srv:1"))
        assertEquals(false, svc.getLocalWatchStatus("srv:2"))
    }

    @Test
    fun returnsWatchedStatusOnlyForExplicitActionsOrThresholdCrossingProgress() = runTest {
        val svc = service()

        svc.queueProgressUpdate(srv, "1", viewOffsetMs = 50, durationMs = 100)
        assertNull(svc.getLocalWatchStatus("srv:1"), "below the threshold is resume-only")

        svc.queueProgressUpdate(srv, "2", viewOffsetMs = 99, durationMs = 100)
        assertEquals(true, svc.getLocalWatchStatus("srv:2"))
    }

    @Test
    fun countsEveryQueuedAction() = runTest {
        val svc = service()

        svc.queueMarkWatched(srv, "1")
        svc.queueMarkUnwatched(srv, "2")
        svc.queueProgressUpdate(srv, "3", viewOffsetMs = 50, durationMs = 100)

        assertEquals(3, svc.getPendingSyncCount())
    }

    @Test
    fun batchedStatusesCoverEveryRequestedKey() = runTest {
        val svc = service()
        assertTrue(svc.getLocalWatchStatusesBatched(emptySet()).isEmpty())

        svc.queueMarkWatched(srv, "1")
        svc.queueMarkUnwatched(srv, "2")
        svc.queueProgressUpdate(srv, "3", viewOffsetMs = 99, durationMs = 100)

        assertEquals(
            mapOf("srv:1" to true, "srv:2" to false, "srv:3" to true, "srv:missing" to null),
            svc.getLocalWatchStatusesBatched(setOf("srv:1", "srv:2", "srv:3", "srv:missing")),
        )
    }

    @Test
    fun filtersBatchedLocalStatusesByActiveJellyfinScope() = runTest {
        val svc = service()
        clients.register(jellyfinUser("user-b"))
        downloads.clientScopes["jf-machine:item-1"] = "jf-machine/user-a"
        queue.insertMark(null, jf, "jf-machine/user-a", "item-1", OfflineWatchActionType.UNWATCHED)
        queue.insertMark(null, jf, "jf-machine/user-b", "item-1", OfflineWatchActionType.WATCHED)

        assertEquals(true, svc.getLocalWatchStatusesBatched(setOf("jf-machine:item-1"))["jf-machine:item-1"])
    }

    @Test
    fun localWatchActionsAreIsolatedByActiveProfile() = runTest {
        val svc = service()

        svc.setActiveProfileId("profile-a")
        svc.queueMarkWatched(plex, "item-1")
        assertEquals(true, svc.getLocalWatchStatus("plex-machine:item-1"))
        assertEquals(1, svc.getPendingSyncCount())

        svc.setActiveProfileId("profile-b")
        assertNull(svc.getLocalWatchStatus("plex-machine:item-1"))
        assertEquals(0, svc.getPendingSyncCount())
        svc.queueMarkUnwatched(plex, "item-1")
        assertEquals(false, svc.getLocalWatchStatus("plex-machine:item-1"))
        assertEquals(1, svc.getPendingSyncCount())

        svc.setActiveProfileId("profile-a")
        assertEquals(true, svc.getLocalWatchStatus("plex-machine:item-1"))
        assertEquals(1, svc.getPendingSyncCount())
    }

    // Plex profile scopes.

    @Test
    fun queuesAndReplaysThroughTheExactActivePlexProfileScope() = runTest {
        val svc = service()
        svc.setActiveProfileId("profile-a")
        val clientA = plexProfileClient("profile-a")
        clients.register(clientA)

        val queued = svc.queueMarkWatched(plex, "item-1")
        assertEquals(clientA.cacheServerId, queued.clientScopeId)
        assertEquals(clientA.cacheServerId, data.queuedWatchRows.single().client_scope_id)

        svc.syncPendingItems()

        assertEquals(listOf("item-1"), clientA.watched)
        assertEquals(0, svc.getPendingSyncCount())
    }

    @Test
    fun doesNotReplayAQueuedPlexOwnerActionThroughAForeignActiveProfile() = runTest {
        val svc = service()
        svc.setActiveProfileId("profile-a")
        val clientB = plexProfileClient("profile-b")
        clients.register(clientB)
        queue.insertMark("profile-a", plex, PlexProfileScopeId.of(plex, "profile-a").value, "item-1", OfflineWatchActionType.WATCHED)

        svc.syncPendingItems()

        assertTrue(clientB.watched.isEmpty())
        assertEquals(1, svc.getPendingSyncCount())
    }

    @Test
    fun aDownloadedPlexProfileScopeIsRewrittenToTheActiveProfile() = runTest {
        val svc = service()
        svc.setActiveProfileId("profile-b")
        downloads.clientScopes["plex-machine:item-1"] = PlexProfileScopeId.of(plex, "profile-a").value

        val queued = svc.queueMarkWatched(plex, "item-1")

        assertEquals(PlexProfileScopeId.of(plex, "profile-b").value, queued.clientScopeId)
    }

    // Jellyfin user scopes.

    @Test
    fun emptyActiveScopeFallsBackToTheDownloadedScopeDuringClientPreBind() = runTest {
        val svc = service()
        downloads.clientScopes["jf-machine:item-1"] = "jf-machine/user-a"
        clients.register(RecordingBackend("jf-machine", BackendKind.JELLYFIN, scopeId = ""))

        val queued = svc.queueMarkWatched(jf, "item-1")

        assertEquals("jf-machine/user-a", queued.clientScopeId)
        assertEquals("jf-machine/user-a", data.queuedWatchRows.single().client_scope_id)
    }

    @Test
    fun queuesWithDownloadedJellyfinSourceScopeWhenNoActiveClientIsRegistered() = runTest {
        val svc = service()
        downloads.clientScopes["jf-machine:item-1"] = "jf-machine/user-a"

        svc.queueMarkWatched(jf, "item-1")

        assertEquals("jf-machine/user-a", data.queuedWatchRows.single().client_scope_id)
    }

    @Test
    fun localStatusUsesActiveScopeOverDownloadedSourceScope() = runTest {
        val svc = service()
        clients.register(jellyfinUser("user-b"))
        downloads.clientScopes["jf-machine:item-1"] = "jf-machine/user-a"
        queue.upsertProgress(null, jf, "jf-machine/user-a", "item-1", viewOffsetMs = 5000, durationMs = 100_000, shouldMarkWatched = false)
        queue.upsertProgress(null, jf, "jf-machine/user-b", "item-1", viewOffsetMs = 90_000, durationMs = 100_000, shouldMarkWatched = true)

        assertEquals(true, svc.getLocalWatchStatus("jf-machine:item-1"))
        assertNull(svc.getLocalWatchStatus("jf-machine:item-1", clientScopeId = "jf-machine/user-a"))
    }

    @Test
    fun queuesWithActiveJellyfinUserInsteadOfDownloadedSourceScope() = runTest {
        val svc = service()
        downloads.clientScopes["jf-machine:item-1"] = "jf-machine/user-a"
        clients.register(jellyfinUser("user-b"))

        val queued = svc.queueMarkWatched(jf, "item-1")

        assertEquals("jf-machine/user-b", queued.clientScopeId)
        assertEquals("jf-machine/user-b", data.queuedWatchRows.single().client_scope_id)
    }

    @Test
    fun replaysThroughTheQueuedJellyfinUserAfterActiveUserChanges() = runTest {
        val svc = service()
        svc.setActiveProfileId("p1")
        val userA = jellyfinUser("user-a")
        val userB = jellyfinUser("user-b")
        clients.register(userA)
        svc.queueMarkWatched(jf, "item-1")
        assertEquals("jf-machine/user-a", data.queuedWatchRows.single().client_scope_id)

        clients.register(userB, online = false)
        svc.syncPendingItems()

        assertEquals(0, svc.getPendingSyncCount())
        assertEquals(listOf("item-1"), userA.watched)
        assertTrue(userB.calls.isEmpty())
    }

    @Test
    fun legacyJellyfinRowsWithoutClientScopeIdAreNotSyncedThroughTheActiveServerClient() = runTest {
        val svc = service()
        svc.setActiveProfileId("p1")
        val client = jellyfinUser("user-b")
        clients.register(client)
        queue.insertMark("p1", jf, null, "item-1", OfflineWatchActionType.WATCHED)

        svc.syncPendingItems()

        assertEquals(1, svc.getPendingSyncCount())
        assertTrue(client.calls.isEmpty())
    }

    @Test
    fun legacyJellyfinRowsWithoutClientScopeIdDoNotBorrowDownloadedSourceScopeDuringReplay() = runTest {
        val svc = service()
        svc.setActiveProfileId("p1")
        val userA = jellyfinUser("user-a")
        val userB = jellyfinUser("user-b")
        downloads.clientScopes["jf-machine:item-1"] = "jf-machine/user-a"
        queue.insertMark("p1", jf, null, "item-1", OfflineWatchActionType.WATCHED)
        clients.register(userA)
        clients.register(userB)

        svc.syncPendingItems()

        assertEquals(1, svc.getPendingSyncCount())
        assertTrue(userA.calls.isEmpty())
        assertTrue(userB.calls.isEmpty())
    }

    // Pull.

    @Test
    fun watchStatePullUsesActiveScopeForSharedMovieDownloads() = runTest {
        val svc = service()
        val userA = jellyfinUser("user-a")
        val userB = jellyfinUser("user-b")
        userB.items = { id -> MediaItem(id = id, backend = BackendKind.JELLYFIN, kind = MediaKind.MOVIE, serverId = "jf-machine", viewCount = 1) }
        (userB.cache as FakeBackendCache).metadata["jf-machine/user-b|item-1"] = movie("item-1", "jf-machine")
        val events = mutableListOf<WatchStateEvent>()
        backgroundScope.launch { notifier.events.collect { events += it } }
        runCurrent()
        downloads.own("profile-b", DownloadedWatchItem(jf, "item-1", MediaKind.MOVIE, parentId = null))
        svc.setActiveProfileId("profile-b")
        clients.register(userA)
        clients.register(userB)

        svc.syncWatchStatesFromServer()
        runCurrent()

        assertTrue(userA.calls.isEmpty())
        assertEquals(listOf("fetchItems:[item-1]"), userB.calls)
        assertEquals("jf-machine/user-b", events.single().cacheServerId)
        assertTrue(events.single().serverAcknowledged)
        assertEquals(listOf("item-1" to true), trackers.serverChanges)
        assertEquals(emptyList(), trackers.marks, "the device it was watched on told the history trackers")
    }

    @Test
    fun watchStatePullUsesActiveScopeForSharedEpisodeSeasonBatches() = runTest {
        val svc = service()
        val userA = jellyfinUser("user-a")
        val userB = jellyfinUser("user-b")
        userB.children = { listOf(MediaItem(id = "ep-1", backend = BackendKind.JELLYFIN, kind = MediaKind.EPISODE, serverId = "jf-machine", viewCount = 1)) }
        downloads.own("profile-b", DownloadedWatchItem(jf, "ep-1", MediaKind.EPISODE, parentId = "season-1"))
        svc.setActiveProfileId("profile-b")
        clients.register(userA)
        clients.register(userB)

        svc.syncWatchStatesFromServer()

        assertTrue(userA.calls.isEmpty())
        assertTrue("fetchChildren:season-1" in userB.calls)
        assertEquals(listOf("jf-machine/user-b|ep-1|true"), (userB.cache as FakeBackendCache).applied)
    }

    /** The downloaded `movie-1` and `ep-1`, watched in the cache and unwatched on their server. */
    private suspend fun TestScope.pullUnwatched(
        svc: OfflineWatchSyncService,
        duringFetch: suspend (String) -> Unit = {},
        afterPull: () -> Unit = {},
        mark: suspend () -> Unit = {},
    ): Pair<RecordingBackend, List<WatchStateEvent>> {
        fun item(id: String, kind: MediaKind, viewCount: Int) = MediaItem(id = id, backend = BackendKind.JELLYFIN, kind = kind, serverId = "jf-machine", viewCount = viewCount)
        val client = jellyfinUser("user-b")
        client.items = { id ->
            duringFetch(id)
            item(id, MediaKind.MOVIE, viewCount = 0)
        }
        client.children = {
            duringFetch("ep-1")
            listOf(item("ep-1", MediaKind.EPISODE, viewCount = 0))
        }
        val cache = client.cache as FakeBackendCache
        cache.metadata["jf-machine/user-b|movie-1"] = item("movie-1", MediaKind.MOVIE, viewCount = 1)
        cache.metadata["jf-machine/user-b|ep-1"] = item("ep-1", MediaKind.EPISODE, viewCount = 1)
        downloads.own("profile-b", DownloadedWatchItem(jf, "movie-1", MediaKind.MOVIE, parentId = null))
        downloads.own("profile-b", DownloadedWatchItem(jf, "ep-1", MediaKind.EPISODE, parentId = "season-1"))
        svc.setActiveProfileId("profile-b")
        clients.register(client)
        val events = mutableListOf<WatchStateEvent>()
        backgroundScope.launch { notifier.events.collect { events += it } }
        runCurrent()
        mark()
        events.clear()

        svc.syncWatchStatesFromServer()
        afterPull()
        runCurrent()
        return client to events
    }

    @Test
    fun aPullLeavesItemsWhoseMarksStillWaitForTheServerAlone() = runTest {
        val (client, events) = pullUnwatched(service()) {
            queue.insertMark("profile-b", jf, "jf-machine/user-b", "movie-1", OfflineWatchActionType.WATCHED)
            queue.insertMark("profile-b", jf, "jf-machine/user-b", "ep-1", OfflineWatchActionType.WATCHED)
        }

        assertEquals(emptyList(), events, "the server's older state is no change")
        assertEquals(emptyList(), trackers.marks + trackers.serverChanges)
        assertEquals(emptyList(), (client.cache as FakeBackendCache).applied)
        assertEquals(2, data.queuedWatchRows.size)
    }

    @Test
    fun aMarkMadeWhileThePullAsksItsServerWins() = runTest {
        val svc = service()

        val (_, events) = pullUnwatched(svc, duringFetch = { id -> svc.queueMarkWatched(jf, id) })

        assertEquals(emptyList(), events)
        assertEquals(emptyList(), trackers.marks + trackers.serverChanges)
        assertEquals(setOf("movie-1", "ep-1"), data.queuedWatchRows.map { it.rating_key }.toSet(), "the marks still wait for the server")
    }

    @Test
    fun aMarkTheServerTookWhileThePullAskedItWins() = runTest {
        val watched = mutableListOf<String>()

        val (_, events) = pullUnwatched(service(), duringFetch = { id ->
            notifier.notifyWatched(movie(id, "jf-machine"), isNowWatched = true, serverAcknowledged = true)
            watched += id
            runCurrent()
        })

        assertEquals(watched, events.map { it.itemId }, "only the marks themselves are announced")
        assertTrue(events.all { it.isNowWatched == true })
    }

    @Test
    fun aProgressQueuedAsAPulledChangeIsAnnouncedStays() = runTest {
        // Before the service, so it queues first.
        backgroundScope.launch {
            notifier.events.collect { if (it.itemId == "movie-1") queue.upsertProgress("profile-b", jf, "jf-machine/user-b", "movie-1", 5_000, 90_000, false) }
        }
        runCurrent()

        pullUnwatched(service())

        assertEquals(listOf("movie-1"), data.queuedWatchRows.map { it.rating_key }, "a pulled change deletes nothing that waits for the server")
    }

    @Test
    fun aPulledChangeSettlesNothingOfAProfileSwitchedToMeanwhile() = runTest {
        val svc = service()
        queue.insertMark("profile-c", jf, "jf-machine/user-b", "movie-1", OfflineWatchActionType.WATCHED)

        pullUnwatched(svc, afterPull = { svc.setActiveProfileId("profile-c") })

        assertEquals(listOf("profile-c"), data.queuedWatchRows.map { it.profile_id })
    }

    @Test
    fun aPullTakesAnotherDevicesMarkWhenNothingWaitsForTheItem() = runTest {
        val (client, events) = pullUnwatched(service()) {
            // Another profile's and another user's marks don't hold this one's pull back.
            queue.insertMark("profile-a", jf, "jf-machine/user-b", "movie-1", OfflineWatchActionType.WATCHED)
            queue.insertMark("profile-b", jf, "jf-machine/user-a", "ep-1", OfflineWatchActionType.WATCHED)
        }

        assertEquals(setOf("movie-1", "ep-1"), events.map { it.itemId }.toSet())
        assertEquals(setOf("movie-1" to false, "ep-1" to false), trackers.serverChanges.toSet())
        assertEquals(setOf("jf-machine/user-b|movie-1|false", "jf-machine/user-b|ep-1|false"), (client.cache as FakeBackendCache).applied.toSet())
    }

    @Test
    fun aPullWithoutACachedPriorRowCachesWithoutAnnouncing() = runTest {
        val svc = service()
        val client = jellyfinUser("user-b")
        client.items = { id -> MediaItem(id = id, backend = BackendKind.JELLYFIN, kind = MediaKind.EPISODE, serverId = "jf-machine", viewCount = 1) }
        val cache = client.cache as FakeBackendCache
        val events = mutableListOf<WatchStateEvent>()
        backgroundScope.launch { notifier.events.collect { events += it } }
        runCurrent()
        downloads.own("profile-b", DownloadedWatchItem(jf, "ep-1", MediaKind.EPISODE, parentId = "season-1"))
        downloads.own("profile-b", DownloadedWatchItem(jf, "ep-2", MediaKind.EPISODE, parentId = "season-2"))
        client.children = { parentId ->
            val id = if (parentId == "season-1") "ep-1" else "ep-2"
            listOf(MediaItem(id = id, backend = BackendKind.JELLYFIN, kind = MediaKind.EPISODE, serverId = "jf-machine", viewCount = 1))
        }
        cache.metadata["jf-machine/user-b|ep-2"] = MediaItem(id = "ep-2", backend = BackendKind.JELLYFIN, kind = MediaKind.EPISODE, serverId = "jf-machine", viewCount = 0)
        svc.setActiveProfileId("profile-b")
        clients.register(client)

        svc.syncWatchStatesFromServer()
        runCurrent()

        assertTrue("fetchItem:ep-1" in client.calls, "no cached row: the fetch writes it")
        assertEquals(listOf("ep-2"), events.map { it.itemId }, "only the transition against a cached prior is announced")
    }

    @Test
    fun watchStatePullIgnoresPhysicalDownloadsNotOwnedByActiveProfile() = runTest {
        val svc = service()
        val userB = jellyfinUser("user-b")
        downloads.own("profile-a", DownloadedWatchItem(jf, "item-1", MediaKind.MOVIE, parentId = null))
        svc.setActiveProfileId("profile-b")
        clients.register(userB)

        svc.syncWatchStatesFromServer()

        assertTrue(userB.calls.isEmpty())
    }

    @Test
    fun watchStatePullStopsWhenTheActiveProfileChangesMidPull() = runTest {
        lateinit var svc: OfflineWatchSyncService
        svc = service()
        val userB = jellyfinUser("user-b")
        userB.items = { id ->
            svc.setActiveProfileId("profile-c")
            MediaItem(id = id, backend = BackendKind.JELLYFIN, kind = MediaKind.MOVIE, serverId = "jf-machine", viewCount = 1)
        }
        val events = mutableListOf<WatchStateEvent>()
        backgroundScope.launch { notifier.events.collect { events += it } }
        runCurrent()
        for (id in listOf("item-1", "item-2")) downloads.own("profile-b", DownloadedWatchItem(jf, id, MediaKind.MOVIE, parentId = null))
        svc.setActiveProfileId("profile-b")
        clients.register(userB)

        svc.syncWatchStatesFromServer()
        runCurrent()

        assertEquals(listOf("fetchItems:[item-1, item-2]"), userB.calls, "the films are asked for together, once")
        assertTrue(events.isEmpty(), "the previous profile must not announce the new user's watch state")
    }

    @Test
    fun serversConnectingAfterAProfileSwitchSyncTheNewProfile() = runTest {
        val svc = service()
        val userA = jellyfinUser("user-a")
        userA.items = { id ->
            MediaItem(id = id, backend = BackendKind.JELLYFIN, kind = MediaKind.MOVIE, serverId = "jf-machine", viewCount = 0)
        }
        for (profileId in listOf("profile-a", "profile-b")) downloads.own(profileId, DownloadedWatchItem(jf, "item-1", MediaKind.MOVIE, parentId = null))
        clients.register(userA)

        svc.setActiveProfileId("profile-a")
        svc.onServersConnected()
        runCurrent()
        assertEquals(1, userA.pulls)

        svc.setActiveProfileId("profile-b")
        svc.onServersConnected()
        runCurrent()
        assertEquals(2, userA.pulls)
    }

    @Test
    fun aPassReachesNoServerBeforeItIsTheProfilesOwn() = runTest {
        val svc = service()
        val userA = jellyfinUser("user-a")
        val userB = jellyfinUser("user-b")
        val pushing = CompletableDeferred<Unit>()
        userA.markWatchedHandler = { pushing.await() }
        for (profileId in listOf("profile-a", "profile-b")) downloads.own(profileId, DownloadedWatchItem(jf, "item-1", MediaKind.MOVIE, parentId = null))
        clients.register(userA)
        svc.setActiveProfileId("profile-a")
        svc.queueMarkWatched(jf, "item-2")
        svc.onServersConnected()
        runCurrent()

        // The next profile binds: its server still answers as the last one's user.
        ownServers.binding = CompletableDeferred()
        svc.setActiveProfileId("profile-b")
        svc.onServersConnected()
        pushing.complete(Unit)
        runCurrent()
        assertEquals(0, userA.pulls)

        clients.unregister(userA)
        clients.register(userB)
        ownServers.binding?.complete(Unit)
        runCurrent()
        assertEquals(0 to 1, userA.pulls to userB.pulls)
    }

    @Test
    fun aPlaybackThatEndsWhileItsProfileBindsAgainStaysItsClientsUsers() = runTest {
        val svc = service()
        svc.setActiveProfileId("p1")
        ownServers.binding = CompletableDeferred()
        // Streamed, not downloaded: only its client names the user.
        val owner = svc.owner(jf, "p1", jellyfinUser("user-a"))
        svc.queueProgressUpdate(jf, "42", viewOffsetMs = 10_000, durationMs = 1_000_000, owner = owner)

        clients.register(jellyfinUser("user-b"))
        ownServers.binding?.complete(Unit)
        svc.queueProgressUpdate(jf, "42", viewOffsetMs = 20_000, durationMs = 1_000_000, owner = owner)

        assertEquals(listOf(20_000L to "jf-machine/user-a"), queue.pendingActions("p1").map { it.viewOffsetMs to it.clientScopeId })
    }

    @Test
    fun aRowWithoutAUserWaitsOutTheLastProfilesClient() = runTest {
        val svc = service()
        svc.setActiveProfileId("profile-b")
        svc.queueMarkWatched(srv, "42")
        svc.queueMarkWatched(srv, "43")
        useUpAttempts("srv:43")
        assertEquals(setOf<String?>(null), data.queuedWatchRows.map { it.client_scope_id }.toSet())

        // The profile binds: the last one's client is still the server's.
        val clientA = RecordingBackend("srv", BackendKind.PLEX)
        val clientB = RecordingBackend("srv", BackendKind.PLEX)
        ownServers.binding = CompletableDeferred()
        clients.register(clientA)
        svc.onServersConnected()
        val retry = async { svc.retryUnsynced() }
        runCurrent()
        assertEquals(emptyList(), clientA.watched)

        clients.unregister(clientA)
        clients.register(clientB)
        ownServers.binding?.complete(Unit)
        assertNull(retry.await())
        runCurrent()
        assertEquals(emptyList(), clientA.watched)
        assertEquals(setOf("42", "43"), clientB.watched.toSet())
    }

    @Test
    fun aDiscardOrRetryStillWaitingAsAnotherProfileTakesOverLeavesItsActions() = runTest {
        val svc = service()
        for (profileId in listOf("p2", "p1")) {
            svc.setActiveProfileId(profileId)
            svc.queueMarkWatched(srv, "42")
            useUpAttempts("srv:42")
        }
        svc.queueMarkWatched(srv, "43")
        val pushing = CompletableDeferred<Unit>()
        val client = RecordingBackend("srv", BackendKind.PLEX)
        client.markWatchedHandler = { if (it.id == "43") pushing.await() else client.watched += it.id }
        clients.register(client)
        svc.onServersConnected()
        runCurrent()

        val discard = async { svc.discardUnsynced("p1") }
        val retry = async { svc.retryUnsynced() }
        runCurrent()
        svc.setActiveProfileId("p2")
        pushing.complete(Unit)
        discard.await()
        retry.await()

        assertEquals(emptyList(), client.watched)
        assertEquals(setOf<String?>("p1", "p2"), data.queuedWatchRows.filter { it.rating_key == "42" }.map { it.profile_id }.toSet())
    }

    @Test
    fun aMarkMadeWhileTheProfileBindsIsQueuedAsItsOwnUser() = runTest {
        val svc = service()
        clients.register(jellyfinUser("user-a"))
        downloads.clientScopes["jf-machine:item-1"] = "jf-machine/user-b"
        ownServers.binding = CompletableDeferred()
        svc.setActiveProfileId("profile-b")

        assertEquals("jf-machine/user-b", svc.queueMarkWatched(jf, "item-1").clientScopeId)
        svc.queueProgressUpdate(jf, "item-1", viewOffsetMs = 5_000, durationMs = 90_000)

        assertEquals(listOf<String?>("jf-machine/user-b"), data.queuedWatchRows.map { it.client_scope_id }.distinct())
    }

    @Test
    fun thePullIsThrottledByTheMinimumIntervalUnlessForced() = runTest {
        val svc = service(minSyncInterval = OfflineWatchSyncService.DESKTOP_MIN_SYNC_INTERVAL)
        val client = jellyfinUser("user-a")
        client.items = { id ->
            MediaItem(id = id, backend = BackendKind.JELLYFIN, kind = MediaKind.MOVIE, serverId = "jf-machine")
        }
        downloads.own("p1", DownloadedWatchItem(jf, "item-1", MediaKind.MOVIE, parentId = null))
        clients.register(client)
        svc.setActiveProfileId("p1")

        svc.onServersConnected()
        runCurrent()
        svc.onAppResumed()
        runCurrent()
        assertEquals(1, client.pulls, "a resume within the interval pushes but skips the pull")

        testScheduler.advanceTimeBy(3.minutes)
        svc.onAppResumed()
        runCurrent()
        assertEquals(2, client.pulls)
    }

    @Test
    fun anActionReplaysWhenItsServerConnectsAfterAnotherServer() = runTest {
        val svc = service()
        svc.setActiveProfileId("profile-a")
        val embyClient = embyUser("user-a")
        val jellyfinClient = jellyfinUser("user-a")
        clients.register(jellyfinClient, online = false)
        svc.queueProgressUpdate(jf, "resume-movie", viewOffsetMs = 1_130_000, durationMs = 3_600_000)

        clients.register(embyClient)
        svc.onServersConnected()
        runCurrent()
        assertEquals(1, svc.getPendingSyncCount(), "the first server's sync keeps the other server's action queued")

        clients.register(jellyfinClient)
        svc.onServersConnected()
        runCurrent()
        assertEquals(listOf(1_130_000L), jellyfinClient.playStates.map { it.positionMs })
        assertEquals(0, svc.getPendingSyncCount())
    }

    @Test
    fun aServerConnectingDuringAPassHasItsActionReplayedOnceThePassSettles() = runTest {
        val svc = service()
        svc.setActiveProfileId("profile-a")
        val embyClient = embyUser("user-a")
        val pulling = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        embyClient.items = { id ->
            pulling.complete(Unit)
            release.await()
            MediaItem(id = id, backend = BackendKind.EMBY, kind = MediaKind.MOVIE, serverId = "emby-machine")
        }
        downloads.own("profile-a", DownloadedWatchItem(emby, "emby-movie", MediaKind.MOVIE, parentId = null))
        val jellyfinClient = jellyfinUser("user-a")
        clients.register(jellyfinClient, online = false)
        svc.queueProgressUpdate(jf, "resume-movie", viewOffsetMs = 1_130_000, durationMs = 3_600_000)

        clients.register(embyClient)
        svc.onServersConnected()
        pulling.await()
        clients.register(jellyfinClient)
        svc.onServersConnected()
        runCurrent()

        release.complete(Unit)
        runCurrent()
        assertEquals(listOf(1_130_000L), jellyfinClient.playStates.map { it.positionMs })
        assertEquals(0, svc.getPendingSyncCount())
    }

    @Test
    fun afterTheNetworkReturnsAnActionReplaysWhenItsServerReconnectsSecond() = runTest {
        val svc = service()
        svc.setActiveProfileId("profile-a")
        val embyClient = embyUser("user-a")
        val jellyfinClient = jellyfinUser("user-a")
        clients.register(embyClient)
        clients.register(jellyfinClient)
        svc.onServersConnected()
        runCurrent()

        offlineMode.isOffline.value = true
        clients.register(embyClient, online = false)
        clients.register(jellyfinClient, online = false)
        svc.onServersConnected()
        runCurrent()
        svc.queueProgressUpdate(jf, "resume-movie", viewOffsetMs = 1_130_000, durationMs = 3_600_000)

        clients.register(embyClient)
        offlineMode.isOffline.value = false
        svc.onServersConnected()
        runCurrent()
        assertEquals(1, svc.getPendingSyncCount())

        clients.register(jellyfinClient)
        svc.onServersConnected()
        runCurrent()
        assertEquals(listOf(1_130_000L), jellyfinClient.playStates.map { it.positionMs })
        assertEquals(0, svc.getPendingSyncCount())
    }

    @Test
    fun aServerConnectingAfterTheLastPullIsPulledWithinTheMinimumInterval() = runTest {
        val svc = service(minSyncInterval = OfflineWatchSyncService.DESKTOP_MIN_SYNC_INTERVAL)
        val embyClient = embyUser("user-a")
        val jellyfinClient = jellyfinUser("user-a")
        embyClient.items = { id ->
            MediaItem(id = id, backend = BackendKind.EMBY, kind = MediaKind.MOVIE, serverId = "emby-machine")
        }
        jellyfinClient.items = { id ->
            MediaItem(id = id, backend = BackendKind.JELLYFIN, kind = MediaKind.MOVIE, serverId = "jf-machine")
        }
        downloads.own("profile-a", DownloadedWatchItem(emby, "emby-movie", MediaKind.MOVIE, parentId = null))
        downloads.own("profile-a", DownloadedWatchItem(jf, "jellyfin-movie", MediaKind.MOVIE, parentId = null))
        clients.register(jellyfinClient, online = false)
        clients.register(embyClient)
        svc.setActiveProfileId("profile-a")

        svc.onServersConnected()
        runCurrent()
        assertEquals(1, embyClient.pulls)

        clients.register(jellyfinClient)
        svc.onServersConnected()
        runCurrent()
        assertEquals(1, jellyfinClient.pulls)
    }

    @Test
    fun removesEveryQueuedAction() = runTest {
        val svc = service()
        svc.queueMarkWatched(srv, "1")
        svc.queueMarkUnwatched(srv, "2")
        assertEquals(2, svc.getPendingSyncCount())

        svc.clearAll()

        assertEquals(0, svc.getPendingSyncCount())
    }

    @Test
    fun syncsOnTheOfflineToOnlineEdgeOnly() = runTest {
        offlineMode.isOffline.value = true
        val svc = service()
        svc.setActiveProfileId("profile-a")
        val client = plexProfileClient("profile-a")
        clients.register(client)

        svc.queueMarkWatched(plex, "item-1")
        offlineMode.isOffline.value = false
        runCurrent()
        assertEquals(listOf("item-1"), client.watched)

        svc.queueMarkWatched(plex, "item-2")
        offlineMode.isOffline.value = false
        runCurrent()
        assertEquals(listOf("item-1"), client.watched)
        assertEquals(1, svc.getPendingSyncCount())
    }

    private suspend fun OfflineWatchSyncService.getLocalWatchStatus(globalKey: String, clientScopeId: String? = null): Boolean? =
        getLocalWatchStatusesBatched(setOf(globalKey), clientScopeId?.let { mapOf(globalKey to it) })[globalKey]

    /** The queued actions of [profileId], any profile's for null, that have attempts left. */
    private fun pendingCount(profileId: String?): Int =
        data.queuedWatchRows.count { (profileId == null || it.profile_id == profileId) && it.sync_attempts < OfflineWatchSyncService.MAX_SYNC_ATTEMPTS }

    private fun OfflineWatchSyncService.getPendingSyncCount(): Int =
        pendingCount(activeProfileId?.takeIf { it.isNotEmpty() })
}
