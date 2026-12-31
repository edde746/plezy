package com.edde746.plezy.downloads

import com.edde746.plezy.app.DownloadsOfflineCollection
import com.edde746.plezy.backend.FakeMediaBackend
import com.edde746.plezy.data.downloads.DownloadedMediaStatus
import com.edde746.plezy.data.downloads.DownloadedMediaStatus.COMPLETED
import com.edde746.plezy.data.downloads.DownloadedMediaStatus.DOWNLOADING
import com.edde746.plezy.data.downloads.DownloadedMediaStatus.PAUSED
import com.edde746.plezy.data.downloads.DownloadedMediaStatus.QUEUED
import com.edde746.plezy.data.downloads.SyncRuleFilter
import com.edde746.plezy.data.downloads.SyncRuleTarget
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.CollectionMembership
import com.edde746.plezy.model.LibraryPage
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.model.SpecialsOrdering
import com.edde746.plezy.servers.FakeWatchClients
import com.edde746.plezy.servers.OfflineWatchProvider
import com.edde746.plezy.servers.RecordingBackend
import com.edde746.plezy.servers.ToggleOfflineMode
import com.edde746.plezy.servers.WatchStateChangeType
import com.edde746.plezy.servers.WatchStateEvent
import com.edde746.plezy.servers.WatchStateNotifier
import com.edde746.plezy.servers.offlineWatchSync
import com.edde746.plezy.servers.watchActions
import com.edde746.plezy.settings.AppSettings
import com.edde746.plezy.strings.T
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DownloadsControllerTest {
    private var harness: ControllerHarness? = null

    @AfterTest
    fun close() {
        harness?.close()
    }

    private suspend fun harness(downloader: NativeDownloader? = FakeNativeDownloader()) = ControllerHarness.create(downloader).also { harness = it }

    private val srv = ServerId("srv")

    private fun progress(key: String, status: DownloadedMediaStatus, percent: Int = 0, bytes: Long = 0, total: Long = 0, at: Long? = null) =
        DownloadProgress(key, status, progress = percent, downloadedBytes = bytes, totalBytes = total, downloadedAt = at)

    private fun movie(id: String) = testMediaItem(id, MediaKind.MOVIE, "srv", title = id)

    private fun episode(id: String, show: String, season: String, seasonIndex: Int = 1, viewCount: Int? = null) =
        testMediaItem(id, MediaKind.EPISODE, "srv", grandparentId = show, parentId = season, parentIndex = seasonIndex).copy(viewCount = viewCount)

    private fun DownloadsController.changeCount() = changes.value

    /** A download 40 % done whose server went away: its task `t1` waits for the server. A requeued one stays queued. */
    private suspend fun waitingHarness(): Pair<ControllerHarness, FakeNativeDownloader> {
        val downloader = FakeNativeDownloader()
        val dms = DmsHarness.create()
        val h = ControllerHarness(dms, downloader, managerOf = { dms.manager(downloader = downloader, queueProcessorOverride = {}) }).also { harness = it }
        h.controller.ensureInitialized()
        h.seed(mapOf("srv:m" to progress("srv:m", DOWNLOADING, percent = 40, bytes = 400, total = 1000)), mapOf("srv:m" to movie("m")))
        h.dms.library.updateBgTaskId("srv:m", "t1")
        val task = downloadTask("t1", "srv:m")
        downloader.holds(task, status = TaskStatus.ENQUEUED)
        h.dms.report(downloader, TaskStatusUpdate(task, TaskStatus.ENQUEUED, waitingForServer = true))
        return h to downloader
    }

    @Test
    fun aPartDoneDownloadWhoseServerIsAwayReadsQueuedAndRetriesOnRequest() = runTest {
        val (h, downloader) = waitingHarness()
        suspend fun reads(status: DownloadedMediaStatus, waiting: Boolean) = until {
            h.controller.downloads["srv:m"]?.let { it.status == status && it.waitingForServer == waiting && it.progress == 40 } == true
        }
        reads(QUEUED, waiting = true)
        h.controller.loadPersistedDownloads()
        reads(QUEUED, waiting = true)

        h.controller.retryDownload("srv:m", FakeMediaBackend("srv"))

        assertTrue("retryUnreachable" in downloader.calls)
        assertEquals(emptyList(), downloader.cancelledIds, "what arrived stays")
        h.dms.report(downloader, TaskProgressUpdate(downloadTask("t1", "srv:m"), 0.4, 1000, 100, 400))
        reads(DOWNLOADING, waiting = false)
    }

    @Test
    fun aDownloadWaitingForItsServerPausesAndCancels() = runTest {
        val (h, downloader) = waitingHarness()
        until { h.controller.downloads["srv:m"]?.waitingForServer == true }
        downloader.pauseHandler = { true }

        h.controller.pauseDownload("srv:m")

        until { h.controller.downloads["srv:m"]?.status == PAUSED }
        assertFalse(h.controller.downloads.getValue("srv:m").waitingForServer)
        assertEquals("t1", h.dms.library.getBgTaskId("srv:m"), "resuming continues its task")

        h.controller.cancelDownload("srv:m")
        assertTrue(h.controller.downloads.isEmpty())
        assertTrue("t1" in downloader.cancelledIds)
    }

    @Test
    fun aDownloadWaitingForItsServerFailsWhenTheDeviceFillsUpAndStartsOverOnRetry() = runTest {
        val (h, downloader) = waitingHarness()
        until { h.controller.downloads["srv:m"]?.waitingForServer == true }
        h.dms.data.insertDownload("srv", "other", status = DOWNLOADING)
        h.dms.library.updateBgTaskId("srv:other", "t2")

        h.dms.report(downloader, TaskStatusUpdate(downloadTask("t2", "srv:other"), TaskStatus.FAILED, TaskException.FileSystem(StorageFloor.REFUSAL)))
        h.controller.loadPersistedDownloads()

        val failed = h.controller.downloads.getValue("srv:m")
        assertEquals(DownloadedMediaStatus.FAILED, failed.status)
        assertFalse(failed.waitingForServer)
        h.controller.retryDownload("srv:m", FakeMediaBackend("srv"))
        assertEquals(QUEUED.code, h.dms.library.getDownloadedMedia("srv:m")?.status)
        assertFalse("retryUnreachable" in downloader.calls)
    }

    // Initial state

    @Test
    fun startsWithEmptyDownloadsMetadataAndNoSyncRules() = runTest {
        val c = harness().controller
        assertTrue(c.downloads.isEmpty())
        assertTrue(c.metadata.isEmpty())
        assertTrue(c.syncRules.isEmpty())
        assertTrue(c.downloadedShows.isEmpty())
        assertTrue(c.downloadedMovies.isEmpty())
        assertNull(c.getMetadata("srv:none"))
        assertNull(c.getProgress("srv:none"))
        assertFalse(c.isQueueing("srv:none"))
        assertFalse(c.hasSyncRule("srv:none"))
        assertNull(c.getSyncRule("srv:none"))
    }

    @Test
    fun aProfileSwitchClearsVisibleOwnershipAndRulesBeforeStartingTheReload() = runTest {
        val h = harness()
        h.dms.data.insertDownload("srv", "owned-a", status = COMPLETED)
        h.dms.library.addDownloadOwner("test-profile", "srv:owned-a")
        h.controller.createSyncRule(srv, "show-a", SyncRuleTarget.SHOW, 1)
        h.load()

        // On the controller's thread, where the app switches: the reload the switch starts waits until this block ends.
        withContext(h.dms.main) {
            val before = h.controller.changeCount()
            h.controller.setActiveProfileId("profile-b")

            assertTrue(h.controller.downloads.isEmpty())
            assertTrue(h.controller.syncRules.isEmpty())
            assertEquals(before + 1, h.controller.changeCount())
        }
        h.idle()
    }

    // Sync rule CRUD

    @Test
    fun createSyncRuleStoresTheRuleAndNotifiesOnce() = runTest {
        val c = harness().controller
        val before = c.changeCount()
        c.createSyncRule(srv, "10", SyncRuleTarget.SHOW, 5, includeSpecials = false)
        val key = c.syncRuleKeyFor(srv, "10")

        val rule = assertNotNull(c.getSyncRule(key))
        assertEquals("test-profile", rule.profileId)
        assertEquals(SyncRuleTarget.SHOW, rule.target)
        assertEquals(5, rule.episodeCount)
        assertTrue(rule.enabled)
        assertEquals(SyncRuleFilter.UNWATCHED, rule.downloadFilter)
        assertFalse(rule.includeSpecials)
        assertEquals(false, harness!!.dms.data.syncRules.rule(key)?.includeSpecials)
        assertEquals(before + 1, c.changeCount())
    }

    @Test
    fun updatingARulesCountFilterAndEnabledFlagPersistsAndNotifies() = runTest {
        val h = harness()
        val c = h.controller
        c.createSyncRule(srv, "10", SyncRuleTarget.SHOW, 5)
        c.createSyncRule(srv, "11", SyncRuleTarget.COLLECTION, 0)
        val show = c.syncRuleKeyFor(srv, "10")
        val list = c.syncRuleKeyFor(srv, "11")
        val before = c.changeCount()

        c.updateSyncRuleOptions(show, episodeCount = 12)
        assertEquals(12, c.getSyncRule(show)!!.episodeCount)
        assertEquals(12, h.dms.data.syncRules.rule(show)!!.episodeCount)
        assertEquals(before + 1, c.changeCount())

        c.updateSyncRuleOptions(list, downloadFilter = SyncRuleFilter.ALL)
        assertEquals(SyncRuleFilter.ALL, c.getSyncRule(list)!!.downloadFilter)

        c.updateSyncRuleOptions(show, enabled = false)
        assertFalse(c.getSyncRule(show)!!.enabled)
        assertFalse(h.dms.data.syncRules.rule(show)!!.enabled)
        c.updateSyncRuleOptions(show, enabled = true)
        assertTrue(c.getSyncRule(show)!!.enabled)
    }

    @Test
    fun deleteSyncRuleRemovesTheRuleButKeepsItsDownloads() = runTest {
        val h = harness()
        val c = h.controller
        c.createSyncRule(srv, "10", SyncRuleTarget.SHOW, 5)
        val playlist = c.createSyncRule(srv, "playlist", SyncRuleTarget.PLAYLIST, 0)
        h.dms.data.insertDownload("srv", "episode", type = "episode", status = COMPLETED)
        h.dms.library.addDownloadOwner("test-profile", "srv:episode")
        h.dms.data.syncRules.linkDownload(playlist, "srv:episode")
        val before = c.changeCount()

        c.deleteSyncRule(playlist.globalKey)

        assertFalse(c.hasSyncRule(playlist.globalKey))
        assertTrue(c.hasSyncRule(c.syncRuleKeyFor(srv, "10")))
        assertNull(h.dms.data.syncRules.rule(playlist.globalKey))
        assertNotNull(h.dms.library.getDownloadedMedia("srv:episode"))
        assertNotNull(h.dms.library.getDownloadOwner("test-profile", "srv:episode"))
        assertEquals(before + 1, c.changeCount())
    }

    @Test
    fun addingToAListWithARuleRunsThatRuleNow() = runTest {
        val h = harness()
        val fetched = mutableListOf<String>()
        h.servers.register(
            object : FakeMediaBackend("srv", BackendKind.JELLYFIN) {
                init {
                    items = { null }
                }

                override suspend fun fetchPlaylistPage(id: String, start: Int?, size: Int?): LibraryPage<MediaItem> {
                    fetched += id
                    return LibraryPage(emptyList(), 0, start ?: 0)
                }
            },
        )
        h.controller.createSyncRule(srv, "pl-1", SyncRuleTarget.PLAYLIST, 0)

        h.controller.onAddedToList(srv, "pl-2")
        assertEquals(emptyList(), fetched)

        h.controller.onAddedToList(srv, "pl-1")
        assertEquals(listOf("pl-1"), fetched)
    }

    @Test
    fun deleteSyncRuleReleasesTargetMetadataOnlyWhenNoDownloadHoldsIt() = runTest {
        val h = harness()
        val c = h.controller
        c.createSyncRule(srv, "20", SyncRuleTarget.COLLECTION, 0, targetMetadata = testMediaItem("20", MediaKind.COLLECTION, "srv"))
        assertNotNull(c.getMetadata("srv:20"))
        c.deleteSyncRule(c.syncRuleKeyFor(srv, "20"))
        assertNull(c.getMetadata("srv:20"))

        h.seed(downloads = mapOf("srv:30" to progress("srv:30", QUEUED)))
        c.createSyncRule(srv, "30", SyncRuleTarget.SHOW, 5, targetMetadata = testMediaItem("30", MediaKind.SHOW, "srv"))
        c.deleteSyncRule(c.syncRuleKeyFor(srv, "30"))
        assertNotNull(c.getMetadata("srv:30"))
    }

    @Test
    fun watchEventsTargetActiveProfileParentSyncRules() = runTest {
        val c = harness().controller
        val keys = c.syncRuleKeysForWatchEvent(
            WatchStateEvent(
                itemId = "episode-1",
                serverId = ServerId("jf-machine"),
                changeType = WatchStateChangeType.WATCHED,
                parentChain = listOf("season-1", "show-1"),
                cacheServerId = "jf-machine/user-a",
                isNowWatched = true,
            ),
        )
        assertEquals(setOf("test-profile|jf-machine:episode-1", "test-profile|jf-machine:season-1", "test-profile|jf-machine:show-1"), keys)
    }

    @Test
    fun theLoadReadsPreExistingSyncRules() = runTest {
        val dms = DmsHarness.create()
        dms.data.syncRules.upsert("test-profile", srv, "99", SyncRuleTarget.SHOW, 7)
        val h = ControllerHarness(dms).also { harness = it }
        h.controller.ensureInitialized()
        assertEquals(7, h.controller.getSyncRule("test-profile|srv:99")?.episodeCount)
    }

    @Test
    fun ruleOptionValidationRejectsOptionsAKindDoesNotUse() = runTest {
        val c = harness().controller
        val list = c.createSyncRule(srv, "l", SyncRuleTarget.PLAYLIST, 0)
        val season = c.createSyncRule(srv, "s", SyncRuleTarget.SEASON, 0)
        kotlin.test.assertFails { DownloadsController.validateSyncRuleOptions(list, episodeCount = 3) }
        kotlin.test.assertFails { DownloadsController.validateSyncRuleOptions(season, downloadFilter = SyncRuleFilter.ALL) }
        kotlin.test.assertFails { DownloadsController.validateSyncRuleOptions(season, episodeCount = -1) }
        DownloadsController.validateSyncRuleOptions(list, downloadFilter = SyncRuleFilter.ALL)
        DownloadsController.validateSyncRuleOptions(season, episodeCount = 0)
    }

    // Ownership and queueing

    @Test
    fun queueDownloadIsANoOpWhenDownloadsAreUnsupported() = runTest {
        val h = harness(downloader = null)
        val client = FakeMediaBackend("srv")
        assertEquals(0, h.controller.queueDownload(movie("m"), client))
        assertTrue(client.calls.isEmpty())
        assertEquals(0, h.permission.asks)
    }

    @Test
    fun gettersExposeOnlyActiveProfileOwnedRows() = runTest {
        val h = harness()
        val c = h.controller
        h.seed(
            downloads = mapOf("srv:mine" to progress("srv:mine", COMPLETED), "srv:theirs" to progress("srv:theirs", COMPLETED)),
            metadata = mapOf("srv:mine" to movie("mine"), "srv:theirs" to movie("theirs")),
            owned = setOf("srv:mine"),
        )
        assertEquals(setOf("srv:mine"), c.downloads.keys)
        assertEquals(listOf("mine"), c.downloadedMovies.map { it.id })
        assertNull(c.getProgress("srv:theirs"))
        assertNull(c.getVideoFilePath("srv:theirs"))
    }

    @Test
    fun queueDownloadClaimsAnExistingPhysicalDownloadInsteadOfDuplicatingIt() = runTest {
        val h = harness()
        val downloader = h.downloader as FakeNativeDownloader
        h.dms.data.insertDownload("srv", "m", status = COMPLETED)
        h.dms.library.addDownloadOwner("other-profile", "srv:m")
        h.load()
        // The claim refreshes the server's collection membership in the background.
        val client = CollectionsBackend(emptyList())

        assertEquals(1, h.controller.queueDownload(movie("m"), client))

        assertTrue("srv:m" in h.controller.downloads)
        assertNotNull(h.dms.library.getDownloadOwner("test-profile", "srv:m"))
        assertTrue(downloader.calls.none { it.startsWith("enqueue") })
    }

    @Test
    fun queueDownloadLeavesPausedDownloadsPausedInsteadOfRequeueingThem() = runTest {
        val h = harness()
        h.dms.data.insertDownload("srv", "m", status = DownloadedMediaStatus.PAUSED)
        h.dms.library.addDownloadOwner("test-profile", "srv:m")
        h.load()
        assertEquals(0, h.controller.queueDownload(movie("m"), FakeMediaBackend("srv").apply { items = { null } }))
        assertEquals(DownloadedMediaStatus.PAUSED, h.controller.downloads["srv:m"]?.status)
    }

    @Test
    fun containerQueueOwnershipRemainsClaimedUntilExpansionFinishes() = runTest {
        val h = harness()
        val gate = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val client = FakeMediaBackend("srv").apply {
            playableDescendants = { started.complete(Unit); gate.await(); emptyList() }
        }
        val album = testMediaItem("album", MediaKind.ALBUM, "srv")
        val first = async { h.controller.queueDownload(album, client) }
        started.await()

        assertTrue(h.controller.isQueueing("srv:album"))
        assertEquals(0, h.controller.queueDownload(album, client))
        gate.complete(Unit)
        assertEquals(0, first.await())
        assertFalse(h.controller.isQueueing("srv:album"))
        assertEquals(1, client.calls.count { it.startsWith("fetchPlayableDescendants") })
    }

    @Test
    fun aProfileSwitchInvalidatesContainerExpansionBeforeItCanClaimTheNewProfile() = runTest {
        val h = harness()
        val gate = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val client = FakeMediaBackend("srv").apply {
            playableDescendants = { started.complete(Unit); gate.await(); listOf(testMediaItem("t1", MediaKind.TRACK, "srv", parentId = "album")) }
        }
        val queued = async { h.controller.queueDownload(testMediaItem("album", MediaKind.ALBUM, "srv"), client) }
        started.await()
        h.controller.setActiveProfileId("profile-b")
        gate.complete(Unit)

        assertEquals(0, queued.await())
        assertNull(h.dms.library.getDownloadOwner("profile-b", "srv:t1"))
        assertFalse(h.controller.isQueueing("srv:album"))
        h.idle()
    }

    @Test
    fun queueDownloadAsksForTheNotificationPermissionOncePerCallWhileHoldingTheClaim() = runTest {
        val h = harness()
        val gate = CompletableDeferred<Unit>()
        h.permission.gate = gate
        val client = FakeMediaBackend("srv").apply { playableDescendants = { emptyList() } }
        val album = testMediaItem("album", MediaKind.ALBUM, "srv")
        val first = async { h.controller.queueDownload(album, client) }
        while (h.permission.asks == 0) yield()

        assertEquals(0, h.controller.queueDownload(album, client))
        assertEquals(1, h.permission.asks)
        gate.complete(Unit)
        first.await()
        assertEquals(1, h.permission.asks)
    }

    @Test
    fun queueingIsBlockedOnCellularWhenWifiOnlyIsOn() = runTest {
        val h = harness()
        h.dms.data.deviceSettings.set(AppSettings.downloadOnWifiOnly, true)
        h.connectivity = com.edde746.plezy.servers.Connectivity.of(com.edde746.plezy.servers.ConnectivityLink.MOBILE)
        kotlin.test.assertFailsWith<CellularDownloadBlockedException> { h.controller.queueDownload(movie("m"), FakeMediaBackend("srv")) }
        assertFalse(h.controller.isQueueing("srv:m"))
    }

    @Test
    fun aFailedSeasonExpansionRollsBackItsStashedMetadata() = runTest {
        val h = harness()
        val client = FakeMediaBackend("srv").apply { playableDescendants = { throw IllegalStateException("boom") } }
        val season = testMediaItem("season", MediaKind.SEASON, "srv")
        kotlin.test.assertFails { h.controller.queueDownload(season, client) }
        assertNull(h.controller.getMetadata("srv:season"))

        // The season's stored row, loaded for a downloaded episode.
        val previous = season.copy(title = "Kept")
        h.seed(downloads = mapOf("srv:e1" to progress("srv:e1", COMPLETED)), metadata = mapOf("srv:e1" to episode("e1", "show", "season"), "srv:season" to previous))
        kotlin.test.assertFails { h.controller.queueDownload(season, client) }
        assertEquals("Kept", h.controller.getMetadata("srv:season")?.title)
    }

    // Deletion and ownership release

    @Test
    fun deleteAndCancelAreNoOpsForUnownedRows() = runTest {
        val h = harness()
        h.dms.data.insertDownload("srv", "m", status = COMPLETED)
        h.dms.library.addDownloadOwner("other-profile", "srv:m")
        h.load()
        h.controller.deleteDownload("srv:m")
        h.controller.cancelDownload("srv:m")
        assertNotNull(h.dms.library.getDownloadedMedia("srv:m"))
        assertNotNull(h.dms.library.getDownloadOwner("other-profile", "srv:m"))
    }

    @Test
    fun deleteDownloadRemovesOnlyThisProfilesOwnershipWhenAnotherOwnerRemains() = runTest {
        val h = harness()
        h.dms.profile("test-profile")
        h.dms.profile("other-profile")
        h.seed(downloads = mapOf("srv:m" to progress("srv:m", COMPLETED)), metadata = mapOf("srv:m" to movie("m")))
        h.dms.library.addDownloadOwner("other-profile", "srv:m")
        val events = mutableListOf<String>()
        val job = h.dms.scope.async { h.deletionNotifier.events.collect { events += it.globalKey } }
        yield()

        h.controller.deleteDownload("srv:m")

        assertNotNull(h.dms.library.getDownloadedMedia("srv:m"))
        assertNull(h.dms.library.getDownloadOwner("test-profile", "srv:m"))
        assertNotNull(h.dms.library.getDownloadOwner("other-profile", "srv:m"))
        assertTrue("srv:m" !in h.controller.downloads)
        job.cancel()
    }

    @Test
    fun cancelDownloadRemovesDownloadMetadataAndArtwork() = runTest {
        val h = harness()
        h.seed(downloads = mapOf("srv:m" to progress("srv:m", DOWNLOADING).copy(thumbPath = "/thumb")), metadata = mapOf("srv:m" to movie("m")))
        assertEquals("/thumb", h.controller.getArtworkPath("srv:m"))
        h.controller.cancelDownload("srv:m")
        assertTrue("srv:m" !in h.controller.downloads)
        assertNull(h.controller.getMetadata("srv:m"))
        assertNull(h.controller.getArtworkPath("srv:m"))
    }

    @Test
    fun aCancelWhoseFilesCannotBeDeletedLeavesNoDeletionProgress() = runTest {
        val h = ControllerHarness.withUndeletableMovie(movie("m"), DOWNLOADING).also { harness = it }
        val progress = EventLog(h.dms.scope, h.manager.deletionProgressStream)

        val failure = withContext(h.dms.main) { runCatching { h.controller.cancelDownload("srv:m") } }.exceptionOrNull()
        assertTrue(failure is IllegalStateException, "the refused document fails the cancel: $failure")
        // The controller hears the deletion's progress on the main thread, after the cancel returned.
        withContext(h.dms.main) {}

        assertTrue(progress.events.isNotEmpty(), "the deletion reported progress")
        assertNull(h.controller.deletionProgress.value["srv:m"])
        assertNotNull(h.dms.library.getDownloadedMedia("srv:m"), "the download stays for a retry")
    }

    @Test
    fun cancelDownloadIsANoOpWhenTheDownloadIsAbsent() = runTest {
        val c = harness().controller
        val before = c.changeCount()
        c.cancelDownload("srv:none")
        assertEquals(before, c.changeCount())
    }

    @Test
    fun deletingAShowWhoseMetadataIsMissingRemovesItsOwnedEpisodes() = runTest {
        val h = harness()
        for (id in listOf("e1", "e2")) {
            h.dms.data.insertDownload("srv", id, type = "episode", status = COMPLETED, parentRatingKey = "season", grandparentRatingKey = "show")
            h.dms.library.addDownloadOwner("test-profile", "srv:$id")
        }
        h.load()

        h.controller.deleteDownload("srv:show")

        assertNull(h.dms.library.getDownloadedMedia("srv:e1"))
        assertNull(h.dms.library.getDownloadedMedia("srv:e2"))
        assertTrue(h.controller.downloads.isEmpty())
    }

    // Aggregates and grouping

    @Test
    fun aggregateProgressCoversOnlyQueuedLeavesAndStaysBelowFullUntilAllComplete() = runTest {
        val h = harness()
        val c = h.controller
        h.seed(
            downloads = mapOf("srv:e1" to progress("srv:e1", COMPLETED), "srv:e2" to progress("srv:e2", DOWNLOADING, percent = 99)),
            metadata = mapOf("srv:e1" to episode("e1", "show", "season"), "srv:e2" to episode("e2", "show", "season")),
        )
        val show = assertNotNull(c.getProgress("srv:show"))
        assertEquals(DOWNLOADING, show.status)
        assertEquals(99, show.progress)
        assertEquals("1/2 episodes", show.currentFile)

        c.onProgressUpdate(progress("srv:e2", COMPLETED))
        assertEquals(COMPLETED, c.getAggregateProgressForSeason(srv, "season")?.status)
        assertEquals(100, c.getAggregateProgressForSeason(srv, "season")?.progress)

        c.onProgressUpdate(progress("srv:e2", DownloadedMediaStatus.FAILED))
        assertEquals(DownloadedMediaStatus.PARTIAL, c.getProgress("srv:show")?.status)

        c.onProgressUpdate(progress("srv:e2", DownloadedMediaStatus.PAUSED))
        assertEquals(DownloadedMediaStatus.PAUSED, c.getProgress("srv:show")?.status)
        c.onProgressUpdate(progress("srv:e1", DownloadedMediaStatus.PAUSED))
        assertEquals(DownloadedMediaStatus.PAUSED, c.getProgress("srv:show")?.status)
    }

    @Test
    fun albumAggregatesDownloadedAlbumsAndTrackOrderComeFromTrackDownloads() = runTest {
        val h = harness()
        val c = h.controller
        fun track(id: String, disc: Int, number: Int) =
            testMediaItem(id, MediaKind.TRACK, "srv", parentId = "album", parentTitle = "Album", grandparentId = "artist", parentIndex = disc, index = number)
        h.seed(
            downloads = mapOf("srv:t1" to progress("srv:t1", COMPLETED), "srv:t2" to progress("srv:t2", COMPLETED), "srv:t3" to progress("srv:t3", QUEUED)),
            metadata = mapOf("srv:t1" to track("t1", 2, 1), "srv:t2" to track("t2", 1, 2), "srv:t3" to track("t3", 1, 1)),
        )
        assertEquals(QUEUED, c.getAggregateProgressForAlbum(srv, "album")?.status)
        assertEquals("2/3 tracks", c.getAggregateProgressForArtist(srv, "artist")?.currentFile)
        assertEquals(listOf("album"), c.downloadedAlbums.map { it.id })
        assertEquals(listOf("t2", "t1"), c.getDownloadedTracksForAlbum("srv:album").map { it.id })
    }

    @Test
    fun downloadedSeasonsGroupEpisodesAndDeriveCountsAndLibrary() = runTest {
        val h = harness()
        val c = h.controller
        val show = testMediaItem("show", MediaKind.SHOW, "srv").copy(libraryId = "lib", libraryTitle = "Shows")
        h.seed(
            downloads = listOf("e1", "e2", "e3").associate { "srv:$it" to progress("srv:$it", COMPLETED) },
            metadata = mapOf(
                "srv:show" to show,
                "srv:e1" to episode("e1", "show", "s2", seasonIndex = 2),
                "srv:e2" to episode("e2", "show", "s1", seasonIndex = 1, viewCount = 1),
                "srv:e3" to episode("e3", "show", "s1", seasonIndex = 1),
            ),
            owned = setOf("srv:e1", "srv:e2", "srv:e3"),
        )
        val seasons = c.downloadedSeasonsForShow("srv:show")
        assertEquals(listOf("s1", "s2"), seasons.map { it.id })
        assertEquals(2, seasons[0].leafCount)
        assertEquals(1, seasons[0].viewedLeafCount)
        assertEquals("lib", seasons[0].libraryId)
        val shows = c.downloadedShows
        assertEquals(3, shows.single().leafCount)
        assertEquals("Shows", shows.single().libraryTitle)
    }

    @Test
    fun downloadSortExtrasAggregateContainersOverTheirDownloadedLeaves() = runTest {
        val h = harness()
        val c = h.controller
        h.seed(
            downloads = mapOf("srv:e1" to progress("srv:e1", COMPLETED, total = 100, at = 5), "srv:e2" to progress("srv:e2", COMPLETED, total = 50, at = 9)),
            metadata = mapOf("srv:e1" to episode("e1", "show", "season"), "srv:e2" to episode("e2", "show", "season")),
        )
        val extras = c.downloadSortExtras(listOf(testMediaItem("show", MediaKind.SHOW, "srv")))
        assertEquals(9L, extras["srv:show"]?.downloadedAt)
        assertEquals(150L, extras["srv:show"]?.totalBytes)
        assertEquals(100L, extras["srv:e1"]?.totalBytes)
    }

    // Progress events

    @Test
    fun downloadedAtIsStampedOnCompletionCarriedThroughAndFreshOnReDownload() = runTest {
        val h = harness()
        val c = h.controller
        h.seed(downloads = mapOf("srv:m" to progress("srv:m", DOWNLOADING)))
        h.now = 1_000
        c.onProgressUpdate(progress("srv:m", COMPLETED))
        assertEquals(1_000L, c.downloads["srv:m"]?.downloadedAt)
        h.now = 2_000
        c.onProgressUpdate(progress("srv:m", COMPLETED, percent = 100))
        assertEquals(1_000L, c.downloads["srv:m"]?.downloadedAt)
        c.onProgressUpdate(progress("srv:m", QUEUED))
        c.onProgressUpdate(progress("srv:m", COMPLETED))
        assertEquals(2_000L, c.downloads["srv:m"]?.downloadedAt)
    }

    @Test
    fun terminalStatusOnlyEventsPreserveBytesButARetryResetsProgress() = runTest {
        val h = harness()
        val c = h.controller
        h.seed(downloads = mapOf("srv:m" to progress("srv:m", DOWNLOADING, percent = 40, bytes = 400, total = 1000)))
        c.onProgressUpdate(progress("srv:m", DownloadedMediaStatus.FAILED))
        assertEquals(400L, c.downloads["srv:m"]?.downloadedBytes)
        assertEquals(40, c.downloads["srv:m"]?.progress)
        c.onProgressUpdate(progress("srv:m", QUEUED))
        assertEquals(0L, c.downloads["srv:m"]?.downloadedBytes)
    }

    @Test
    fun theActivitySnapshotCountsInFlightWorkAndEveryDownloadedByte() = runTest {
        val h = harness()
        val c = h.controller
        h.seed(
            downloads = mapOf(
                "srv:a" to progress("srv:a", DOWNLOADING, percent = 30, bytes = 300),
                "srv:b" to progress("srv:b", COMPLETED, percent = 100, bytes = 1000),
                "srv:c" to progress("srv:c", DownloadedMediaStatus.FAILED, bytes = 5),
            ),
            owned = emptySet(),
        )
        val snapshot = c.downloadActivitySnapshot()
        assertEquals(1, snapshot.activeTasks)
        assertEquals(1, snapshot.completedTasks)
        assertEquals(1, snapshot.failedTasks)
        assertEquals(1305L, snapshot.downloadedBytes)
        assertEquals(130, snapshot.progressUnits)
        assertNull(snapshot.networkAvailable)
    }

    @Test
    fun activitySnapshotsRecordOfflineSourceTransitions() = runTest {
        val c = harness().controller
        val offline = kotlinx.coroutines.flow.MutableStateFlow(false)
        // Hands on each value the controller has taken.
        val taken = kotlinx.coroutines.channels.Channel<Boolean>(kotlinx.coroutines.channels.Channel.UNLIMITED)
        c.setOfflineSource(object : com.edde746.plezy.servers.OfflineModeSource {
            override val isOffline = object : kotlinx.coroutines.flow.StateFlow<Boolean> by offline {
                override suspend fun collect(collector: kotlinx.coroutines.flow.FlowCollector<Boolean>): Nothing =
                    offline.collect { collector.emit(it); taken.send(it) }
            }
        })
        val first = c.downloadActivitySnapshot()
        assertEquals(true, first.networkAvailable)
        offline.value = true
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            kotlinx.coroutines.withTimeout(5_000) { while (!taken.receive()) Unit }
        }
        val second = c.downloadActivitySnapshot()
        assertEquals(false, second.networkAvailable)
        assertTrue(second.networkStateGeneration > first.networkStateGeneration)
    }

    // Auto-delete

    @Test
    fun autoDeleteKeepsResumableItemsAndProtectsOnlyTheActiveKey() = runTest {
        val h = harness()
        val watched = { id: String -> movie(id).copy(viewCount = 1) }
        h.seed(
            downloads = listOf("a", "b", "resume").associate { "srv:$it" to progress("srv:$it", COMPLETED) },
            metadata = mapOf("srv:a" to watched("a"), "srv:b" to watched("b"), "srv:resume" to watched("resume").copy(viewOffsetMs = 60_000, durationMs = 600_000)),
        )

        val deleted = h.controller.autoDeleteWatchedDownloads(activeGlobalKey = "srv:a")

        assertEquals(listOf("b"), deleted)
        assertEquals(setOf("srv:a", "srv:resume"), h.controller.downloads.keys)
    }

    // Retry

    @Test
    fun aRetryOfAnUnownedOrNonFailedDownloadDoesNothing() = runTest {
        val h = harness()
        h.seed(
            downloads = mapOf("srv:ok" to progress("srv:ok", COMPLETED), "srv:other" to progress("srv:other", DownloadedMediaStatus.FAILED)),
            owned = setOf("srv:ok"),
        )
        val client = FakeMediaBackend("srv")
        h.controller.retryDownloads(listOf("srv:ok", "srv:other", "srv:missing")) { client }
        assertTrue(client.calls.isEmpty())
    }

    @Test
    fun retryDownloadsCountsTheFailedDownloadsWhoseServerHasNoClient() = runTest {
        val h = harness()
        h.seed(downloads = listOf("srv:a", "srv:b", "up:c").associateWith { progress(it, DownloadedMediaStatus.FAILED) })

        val result = h.controller.retryDownloads(listOf("srv:a", "srv:b", "up:c")) { key -> FakeMediaBackend("up").takeIf { key.startsWith("up:") } }

        assertEquals(2, result.unreachable)
    }

    // Collections

    private open class CollectionsBackend(var memberships: List<CollectionMembership>) : FakeMediaBackend("srv") {
        var failure: Exception? = null
        val lookups = mutableListOf<Set<String>>()

        init {
            items = { id -> memberships.firstOrNull { it.collection.id == id }?.collection }
        }

        override suspend fun fetchCollectionMemberships(itemIds: Set<String>): List<CollectionMembership> {
            lookups += itemIds
            failure?.let { throw it }
            return memberships
        }

        override suspend fun stampLibrary(item: MediaItem): MediaItem = item

        override fun resolveDownloadArtwork(item: MediaItem) = emptyList<com.edde746.plezy.backend.DownloadArtworkSpec>()
    }

    /** A signed-in server with the collection `dune`; what is queued stays queued. */
    private suspend fun collectionsHarness(): Pair<ControllerHarness, CollectionsBackend> {
        val downloader = FakeNativeDownloader()
        val dms = DmsHarness.create()
        val h = ControllerHarness(dms, downloader, managerOf = { servers ->
            dms.manager(clientResolver = { id, _ -> servers.client(id) }, downloader = downloader, queueProcessorOverride = {})
        }).also { harness = it }
        h.controller.ensureInitialized()
        val client = CollectionsBackend(listOf(CollectionMembership(testMediaItem("dune", MediaKind.COLLECTION, "srv", title = "dune"), listOf("dune-1", "dune-2"))))
        h.servers.register(client)
        return h to client
    }

    private suspend fun ControllerHarness.seedMovies(ids: List<String>) = seed(
        downloads = ids.associate { "srv:$it" to progress("srv:$it", COMPLETED) },
        metadata = ids.associate { "srv:$it" to movie(it) },
    )

    private suspend fun ControllerHarness.sync() = controller.syncDownloadCollections(listOf(srv))

    @Test
    fun aRefreshFoldsACollectionsDownloadedMoviesAndStoresTheMembership() = runTest {
        val (h, client) = collectionsHarness()
        h.seedMovies(listOf("dune-1", "dune-2", "other"))

        h.sync()

        assertEquals(setOf("dune-1", "dune-2", "other"), client.lookups.single())
        assertEquals(listOf("dune", "other"), h.controller.groupDownloadsByCollection(h.controller.downloadedMovies).map { it.id }.sorted())
        assertEquals(listOf("dune-1", "dune-2"), h.controller.downloadedCollectionItems("srv:dune").map { it.id })
        val stored = h.dms.data.downloadCollections.collections("test-profile").single()
        assertEquals("dune", stored.collectionId)
        assertEquals(listOf("dune-1", "dune-2"), stored.memberIds)
    }

    @Test
    fun rulesAndCollectionsWaitUntilTheServersAreTheProfilesOwn() = runTest {
        val (h, lastProfiles) = collectionsHarness()
        h.seedMovies(listOf("dune-1", "dune-2"))
        val listed = mutableListOf<String>()
        class Listed(val user: String) : CollectionsBackend(emptyList()) {
            override suspend fun fetchPlaylistPage(id: String, start: Int?, size: Int?): LibraryPage<MediaItem> {
                listed += user
                return LibraryPage(emptyList(), 0, 0)
            }
        }
        h.controller.createSyncRule(srv, "playlist-1", SyncRuleTarget.PLAYLIST, 0)
        h.servers.register(Listed("last"))
        h.servers.own.binding = CompletableDeferred()

        val passes = listOf(
            launch(Dispatchers.Unconfined) { h.sync() },
            launch(Dispatchers.Unconfined) { h.controller.executeSyncRules(force = true) },
        )
        val own = Listed("own")
        h.servers.register(own)
        h.servers.own.binding?.complete(Unit)
        passes.joinAll()

        assertEquals(emptyList(), lastProfiles.lookups)
        assertEquals(1, own.lookups.size)
        assertEquals(listOf("own"), listed.distinct())
    }

    @Test
    fun aFreshRefreshIsSkippedUntilATitleItDidNotCoverIsDownloaded() = runTest {
        val (h, client) = collectionsHarness()
        h.seedMovies(listOf("dune-1", "dune-2"))
        h.sync()
        h.sync()
        assertEquals(1, client.lookups.size)

        h.seedMovies(listOf("dune-3"))
        h.sync()

        assertEquals(2, client.lookups.size)
        assertTrue("dune-3" in client.lookups.last())
    }

    @Test
    fun aFolderMarksItsFilmsAndTheDownloadedEpisodesOfItsShows() = runTest {
        val (h, _) = collectionsHarness()
        val film = movie("dune-1")
        val episodes = listOf(0, 1, 0).mapIndexed { i, views ->
            testMediaItem("e${i + 1}", MediaKind.EPISODE, "srv", parentId = "season", grandparentId = "dune-2").copy(viewCount = views)
        }
        h.seed(
            downloads = (episodes + film).associate { it.globalKey to progress(it.globalKey, COMPLETED) },
            metadata = (episodes + film).associateBy { it.globalKey },
        )
        h.sync()
        val server = RecordingBackend("srv", BackendKind.PLEX)
        val clients = FakeWatchClients().apply { register(server) }
        val items = DownloadOfflineWatchItems(h.dms.library) { h.controller }
        val actions = watchActions(h.watchNotifier, clients, downloads = items, profileId = "test-profile")
        val folder = testMediaItem("dune", MediaKind.COLLECTION, "srv")

        val marked = setDownloadsFolderWatched(h.controller, actions, folder, watched = true)
        assertEquals(listOf("dune-1", "e1", "e3"), server.watched, "neither the show nor what is watched already")
        assertEquals(DownloadFeedback(T.messages.markedAsWatched, isError = false), marked)
        until { h.controller.downloadedCollectionItems(folder.globalKey).all { it.isWatched } }

        clients.register(server, online = false)
        val queued = setDownloadsFolderWatched(h.controller, actions, folder, watched = false)
        assertEquals(emptyList(), server.unwatched)
        assertEquals(DownloadFeedback(T.messages.markedAsUnwatchedOffline, isError = false), queued)
        until { h.controller.downloadedCollectionItems(folder.globalKey).none { it.isWatched || it.isPartiallyWatched } }
    }

    @Test
    fun aFolderDeletionConfirmedAfterAnotherProfileTookOverDeletesNothing() = runTest {
        val (h, _) = collectionsHarness()
        h.seedMovies(listOf("dune-1", "dune-2"))
        h.sync()
        val folder = DownloadsOfflineCollection(h.controller, watchActions(WatchStateNotifier()), isCurrent = { false })
        assertFailsWith<CancellationException> { folder.delete(testMediaItem("dune", MediaKind.COLLECTION, "srv")) }

        assertEquals(2, h.dms.library.getDownloadOwnerKeysForProfile("test-profile").size)
    }

    @Test
    fun aListQueuedAtOnceRefreshesItsCollectionsOnce() = runTest {
        val (h, client) = collectionsHarness()
        val movies = listOf("dune-1", "dune-2", "other").map(::movie)
        client.items = { id -> movies.firstOrNull { it.id == id } }

        assertEquals(3, h.controller.queueListDownload(movies, client))
        h.idle()

        assertEquals(listOf(setOf("dune-1", "dune-2", "other")), client.lookups)
    }

    @Test
    fun aListCutShortByAProfileSwitchLooksUpNoCollectionsForTheNextProfile() = runTest {
        val (h, client) = collectionsHarness()
        val theirs = movie("dune-3")
        h.seed(mapOf("srv:dune-3" to progress("srv:dune-3", COMPLETED)), mapOf("srv:dune-3" to theirs), owned = emptySet())
        val movies = listOf("dune-1", "dune-2").map(::movie)
        client.items = { id ->
            // The second item is still being fetched as the other profile takes over and its downloads load.
            if (id == "dune-2") {
                h.controller.setActiveProfileId(ControllerHarness.OTHER_PROFILE)
                until { "srv:dune-3" in h.controller.downloads }
            }
            movies.firstOrNull { it.id == id }
        }

        assertEquals(1, h.controller.queueListDownload(movies, client))
        h.idle()

        assertEquals(emptyList(), client.lookups)
        assertTrue(h.dms.data.downloadCollections.collections(ControllerHarness.OTHER_PROFILE).isEmpty())
    }

    @Test
    fun deletingAShowCountsItsEpisodes() = runTest {
        val h = harness()
        val episodes = (1..3).map { testMediaItem("e$it", MediaKind.EPISODE, "srv", grandparentId = "show", grandparentTitle = "Show", parentId = "season") }
        h.seed(downloads = episodes.associate { it.globalKey to progress(it.globalKey, COMPLETED) }, metadata = episodes.associateBy { it.globalKey })
        val shown = mutableListOf<DeletionProgress>()
        val watch = launch(Dispatchers.Unconfined) { h.controller.deletionProgress.collect { all -> all["srv:show"]?.let { shown += it } } }

        h.controller.deleteDownload("srv:show")
        watch.cancel()

        assertEquals(listOf(0 to 3, 1 to 3, 2 to 3), shown.map { it.currentItem to it.totalItems })
        assertTrue(h.controller.deletionProgress.value.isEmpty())
    }

    @Test
    fun aFailedRefreshKeepsTheStoredMembership() = runTest {
        val (h, client) = collectionsHarness()
        h.seedMovies(listOf("dune-1", "dune-2"))
        h.sync()
        h.seedMovies(listOf("dune-3"))
        client.failure = IllegalStateException("server went away")
        h.sync()

        assertEquals(listOf("dune-1", "dune-2"), h.controller.downloadedCollectionItems("srv:dune").map { it.id })
        assertEquals(listOf("dune-1", "dune-2"), h.dms.data.downloadCollections.collections("test-profile").single().memberIds)
        client.failure = null
        h.sync()
        assertEquals(3, client.lookups.size)
    }

    @Test
    fun deletingAFolderDeletesEveryDownloadedTitleInIt() = runTest {
        val (h, _) = collectionsHarness()
        h.seedMovies(listOf("dune-1", "dune-2", "other"))
        h.sync()

        h.controller.deleteCollectionDownloads("srv:dune")

        assertEquals(listOf("other"), h.controller.downloadedMovies.map { it.id })
    }

    // Offline watch adapter

    @Test
    fun theOfflineWatchViewListsOwnedDownloadsAndDeletesOnlyCompletedLeaves() = runTest {
        val h = harness()
        h.dms.data.insertDownload("srv", "e1", type = "episode", status = COMPLETED, parentRatingKey = "season", grandparentRatingKey = "show", clientScopeId = "scope")
        h.dms.data.insertDownload("srv", "e2", type = "episode", status = COMPLETED)
        h.dms.profile("test-profile")
        h.dms.profile("other-profile")
        h.dms.library.addDownloadOwner("test-profile", "srv:e1")
        h.dms.library.addDownloadOwner("other-profile", "srv:e2")
        val items = DownloadOfflineWatchItems(h.dms.library) { h.controller }

        val owned = items.ownedDownloads("test-profile")
        assertEquals(listOf("e1"), owned.map { it.itemId })
        assertEquals(MediaKind.EPISODE, owned.single().kind)
        assertEquals("season", owned.single().parentId)
        assertEquals("scope", items.downloadedClientScopeId(null, "srv:e1"))
        items.deleteWatchedDownload("srv:show", "test-profile")
        assertEquals(setOf("srv:e1", "srv:e2"), h.dms.library.getAllDownloads().map { it.global_key }.toSet())
    }

    @Test
    fun theOfflineWatchViewNamesTheProfilesCompletedEpisodesOfAShowOrSeason() = runTest {
        val h = harness()
        suspend fun insert(id: String, season: String, status: DownloadedMediaStatus = COMPLETED, type: String = "episode", serverId: String = "srv", owner: String = "test-profile") {
            h.dms.data.insertDownload(serverId, id, type = type, status = status, parentRatingKey = season, grandparentRatingKey = "show")
            h.dms.library.addDownloadOwner(owner, "$serverId:$id")
        }
        h.dms.profile("test-profile")
        h.dms.profile("other-profile")
        insert("e1", "season-1")
        insert("e2", "season-2")
        insert("e3", "season-1", status = DownloadedMediaStatus.QUEUED)
        insert("e4", "season-1", owner = "other-profile")
        insert("t1", "season-1", type = "track")
        insert("e5", "season-1", serverId = "other")
        val items = DownloadOfflineWatchItems(h.dms.library) { h.controller }

        assertEquals(listOf("e1", "e2"), items.downloadedEpisodes("test-profile", srv, "show"))
        assertEquals(listOf("e1"), items.downloadedEpisodes("test-profile", srv, "season-1"))
        assertEquals(emptyList(), items.downloadedEpisodes("test-profile", srv, "e1"))
    }

    @Test
    fun aDownloadGoesOnlyOnceTheActiveProfileWatchedIt() = runTest {
        val h = harness()
        h.seed(mapOf("srv:m" to progress("srv:m", COMPLETED)), mapOf("srv:m" to movie("m")))

        h.controller.deleteWatchedDownload("srv:m", ControllerHarness.OTHER_PROFILE)
        assertNotNull(h.dms.library.getDownloadOwner("test-profile", "srv:m"))

        h.controller.deleteWatchedDownload("srv:m", "test-profile")
        assertNull(h.dms.library.getDownloadOwner("test-profile", "srv:m"))
    }

    @Test
    fun aSharedDownloadIsReachedAsEachOwnersOwnUser() = runTest {
        val h = harness()
        h.dms.data.insertDownload("srv", "m1", type = "movie", status = COMPLETED, clientScopeId = "srv/user-a")
        h.dms.profile("profile-a")
        h.dms.profile("profile-b")
        h.dms.library.addDownloadOwner("profile-a", "srv:m1", "jellyfin", "srv/user-a")
        h.dms.library.addDownloadOwner("profile-b", "srv:m1", "jellyfin", "srv/user-b")
        val items = DownloadOfflineWatchItems(h.dms.library) { h.controller }

        assertEquals("srv/user-b", items.downloadedClientScopeId("profile-b", "srv:m1"))
        assertEquals("srv/user-a", items.downloadedClientScopeId("profile-a", "srv:m1"))
        // A profile that owns no copy of it is no user of it.
        h.dms.profile("profile-c")
        assertNull(items.downloadedClientScopeId("profile-c", "srv:m1"))
    }

    @Test
    fun `marking a downloaded episode watched offline removes it and names it`() = runTest {
        val h = harness()
        h.seed(
            downloads = mapOf("srv:e1" to DownloadProgress("srv:e1", COMPLETED, progress = 100)),
            metadata = mapOf("srv:e1" to testMediaItem(id = "e1", kind = MediaKind.EPISODE, serverId = "srv", title = "Pilot", grandparentId = "show")),
        )
        val messages = FlowRecorder(h.controller.autoRemovedMessages, backgroundScope)
        val items = DownloadOfflineWatchItems(h.dms.library) { h.controller }
        val notifier = WatchStateNotifier()
        val sync = offlineWatchSync(notifier, offlineMode = ToggleOfflineMode(offline = true), downloads = items)
        sync.setActiveProfileId("test-profile")
        val provider = OfflineWatchProvider(sync, items, notifier, backgroundScope, { SpecialsOrdering.SPECIALS_LAST }, { true })

        provider.markAsWatched(srv, "e1")

        assertEquals(listOf(T.messages.autoRemovedWatchedDownload(title = "Pilot")), messages.take(1))
        assertNull(h.dms.library.getDownloadedMedia("srv:e1"))
    }

    @Test
    fun theOfflineWatchViewReadsTheProfilesCompletedEpisodesFromTheController() = runTest {
        val h = harness()
        val episode = testMediaItem(id = "e1", kind = MediaKind.EPISODE, serverId = "srv", title = "Pilot", grandparentId = "show")
        val queued = testMediaItem(id = "e2", kind = MediaKind.EPISODE, serverId = "srv", title = "Second", grandparentId = "show")
        h.seed(
            downloads = mapOf(
                "srv:e1" to DownloadProgress("srv:e1", COMPLETED, progress = 100),
                "srv:e2" to DownloadProgress("srv:e2", DownloadedMediaStatus.QUEUED),
            ),
            metadata = mapOf("srv:e1" to episode, "srv:e2" to queued),
        )
        val items = DownloadOfflineWatchItems(h.dms.library) { h.controller }

        assertEquals(listOf("e1"), items.downloadedEpisodesForShow("srv:show").map { it.id })
        assertEquals("Pilot", items.metadata("srv:e1")?.title)
    }

    @Test
    fun `right after a profile switch the new profiles downloads are waited for`() = runTest {
        val h = harness()
        h.seed(mapOf("srv:m" to progress("srv:m", COMPLETED)), mapOf("srv:m" to movie("m")), owned = emptySet())
        h.dms.library.addDownloadOwner("profile-b", "srv:m")
        val items = DownloadOfflineWatchItems(h.dms.library) { h.controller }
        val downloaded = withContext(h.dms.main) {
            h.controller.setActiveProfileId("profile-b")
            items.isDownloaded("srv:m")
        }
        assertTrue(downloaded)
    }

    @Test
    fun `a show or season is downloaded once one of its episodes is and a queued title is not`() = runTest {
        val h = harness()
        h.seed(
            downloads = mapOf(
                "srv:e1" to DownloadProgress("srv:e1", COMPLETED, progress = 100),
                "srv:e2" to DownloadProgress("srv:e2", DownloadedMediaStatus.QUEUED),
                "srv:m" to DownloadProgress("srv:m", DownloadedMediaStatus.QUEUED),
            ),
            metadata = mapOf(
                "srv:e1" to episode("e1", show = "show", season = "season"),
                "srv:e2" to episode("e2", show = "show-2", season = "season-2"),
                "srv:show-2" to testMediaItem(id = "show-2", kind = MediaKind.SHOW, serverId = "srv", title = "Queued"),
                "srv:m" to movie("m"),
            ),
        )
        val items = DownloadOfflineWatchItems(h.dms.library) { h.controller }

        for (id in listOf("e1", "season", "show")) assertTrue(items.isDownloaded("srv:$id"), id)
        for (id in listOf("e2", "season-2", "show-2", "m", "other")) assertFalse(items.isDownloaded("srv:$id"), id)
    }
}
