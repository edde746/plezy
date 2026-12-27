package com.edde746.plezy.presentation.downloads

import com.edde746.plezy.backend.DownloadArtworkSpec
import com.edde746.plezy.backend.DownloadResolution
import com.edde746.plezy.backend.FakeMediaBackend
import com.edde746.plezy.data.downloads.DownloadedMediaStatus
import com.edde746.plezy.data.downloads.SyncRuleTarget
import com.edde746.plezy.data.settings.DeviceSettingsRepository
import com.edde746.plezy.data.testData
import com.edde746.plezy.downloads.ControllerHarness
import com.edde746.plezy.downloads.DmsHarness
import com.edde746.plezy.downloads.DownloadFeedback
import com.edde746.plezy.downloads.DownloadProgress
import com.edde746.plezy.downloads.DownloadsController
import com.edde746.plezy.downloads.FakeBackgroundWorkProbe
import com.edde746.plezy.downloads.FakeNativeDownloader
import com.edde746.plezy.downloads.SupplementaryBackend
import com.edde746.plezy.downloads.diagnostics
import com.edde746.plezy.downloads.testMediaItem
import com.edde746.plezy.downloads.until
import com.edde746.plezy.model.CollectionMembership
import com.edde746.plezy.model.LibraryPage
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.servers.Connectivity
import com.edde746.plezy.servers.ConnectivityLink
import com.edde746.plezy.settings.AppSettings
import com.edde746.plezy.strings.T
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

class DetailDownloadTest {
    private var harness: ControllerHarness? = null

    @AfterTest
    fun close() {
        harness?.close()
    }

    /**
     * A harness whose queue drain is held: it runs on another thread and would move a queued download on to downloading
     * (through the unscripted offline client seed registers for the server) while the assertions read what the press
     * queued.
     */
    private suspend fun queueingHarness(): ControllerHarness {
        val dms = DmsHarness.create()
        val downloader = FakeNativeDownloader()
        return ControllerHarness(dms, downloader, managerOf = { servers ->
            dms.manager(clientResolver = { id, _ -> servers.client(id) }, downloader = downloader, queueProcessorOverride = {})
        }).also { harness = it; it.controller.ensureInitialized() }
    }

    private fun TestScope.detailOf(
        c: DownloadsController,
        dialogs: DownloadDialogs = DownloadDialogs(),
        settings: DeviceSettingsRepository = testData().deviceSettings,
    ): DetailDownload {
        val warning = BackgroundDownloadWarning(diagnostics(FakeBackgroundWorkProbe()), settings, {}, { true }, backgroundScope)
        return DetailDownload(c, DownloadActions(c, dialogs, warning, settings), dialogs, warning, SmartDeletion(c))
    }

    /** Seeds the show's episodes `e1`, `e2`… at [statuses]. */
    private suspend fun ControllerHarness.seedShow(vararg statuses: DownloadedMediaStatus): List<MediaItem> {
        val episodes = statuses.indices.map { testMediaItem("e${it + 1}", MediaKind.EPISODE, "srv", parentId = "season", grandparentId = "show") }
        seed(
            downloads = episodes.zip(statuses).associate { (episode, status) -> episode.globalKey to DownloadProgress(episode.globalKey, status) },
            metadata = episodes.associateBy { it.globalKey },
        )
        return episodes
    }

    private val show = testMediaItem("show", MediaKind.SHOW, "srv", title = "Show")

    @Test
    fun deletingAnEpisodeOrASeasonNamesItAndNotItsShowAlone() = runTest {
        val h = queueingHarness()
        val season = testMediaItem("season", MediaKind.SEASON, "srv", title = "Season 1", parentId = "show", parentTitle = "Show", index = 1)
        val episode = testMediaItem("e2", MediaKind.EPISODE, "srv", title = "Second", parentId = "season", parentIndex = 1, grandparentId = "show", grandparentTitle = "Show", index = 2)
        val dialogs = DownloadDialogs()
        for ((item, name) in listOf(episode to "Show · S1 E2 · Second", season to "Show · Season 1")) {
            val asked = async { detailOf(h.controller, dialogs).perform(item, DownloadMenuEntry.DELETE_DOWNLOAD, client = null) }
            assertEquals(T.downloads.deleteConfirm(title = name), dialogs.dialog.filterIsInstance<DownloadDialog.Confirm>().first().message)
            dialogs.cancel()
            assertNull(asked.await())
        }
    }

    @Test
    fun aDeletionConfirmedAfterAnotherProfileTookOverLeavesThatProfilesDownload() = runTest {
        val h = queueingHarness()
        val movie = testMediaItem("m", MediaKind.MOVIE, "srv")
        h.seed(mapOf(movie.globalKey to DownloadProgress(movie.globalKey, DownloadedMediaStatus.COMPLETED)), mapOf(movie.globalKey to movie))
        h.dms.library.addDownloadOwner(ControllerHarness.OTHER_PROFILE, movie.globalKey)
        val dialogs = DownloadDialogs()
        val deleting = async { runCatching { detailOf(h.controller, dialogs).perform(movie, DownloadMenuEntry.DELETE_DOWNLOAD, client = null) } }
        dialogs.dialog.filterIsInstance<DownloadDialog.Confirm>().first()

        h.controller.setActiveProfileId(ControllerHarness.OTHER_PROFILE)
        until { movie.globalKey in h.controller.downloads }
        dialogs.confirm()

        assertTrue(deleting.await().isFailure)
        for (profileId in listOf("test-profile", ControllerHarness.OTHER_PROFILE)) assertNotNull(h.dms.library.getDownloadOwner(profileId, movie.globalKey))
    }

    @Test
    fun aFailedShowRetriesItsFailedEpisodesAlone() = runTest {
        val h = queueingHarness()
        val c = h.controller
        h.seedShow(DownloadedMediaStatus.FAILED, DownloadedMediaStatus.FAILED)
        assertEquals(DownloadedMediaStatus.FAILED, c.getProgress(show.globalKey)?.status)
        // Nothing is scripted: a retry that lists the show's episodes throws.
        val client = FakeMediaBackend("srv")

        val feedback = detailOf(c).press(show, client)

        assertEquals(DownloadFeedback(T.downloads.episodesQueued(2), isError = false), feedback)
        until { c.downloads.values.all { it.status == DownloadedMediaStatus.QUEUED } }
        assertEquals(setOf("srv:e1", "srv:e2"), c.downloads.keys)
        assertEquals(emptyList(), client.calls)
    }

    @Test
    fun aFailedMovieBlockedOnCellularKeepsItsDownload() = runTest {
        val h = queueingHarness()
        val movie = testMediaItem("m", MediaKind.MOVIE, "srv")
        h.seed(mapOf(movie.globalKey to DownloadProgress(movie.globalKey, DownloadedMediaStatus.FAILED)), mapOf(movie.globalKey to movie))
        h.dms.data.deviceSettings.set(AppSettings.downloadOnWifiOnly, true)
        h.connectivity = Connectivity.of(ConnectivityLink.MOBILE)

        val feedback = detailOf(h.controller).press(movie, FakeMediaBackend("srv").apply { items = { movie } })

        assertEquals(DownloadFeedback(T.settings.cellularDownloadBlocked, isError = true), feedback)
        assertEquals(DownloadedMediaStatus.FAILED, h.controller.getProgress(movie.globalKey)?.status)
    }

    @Test
    fun aFailedShowBlockedOnCellularStaysFailed() = runTest {
        val h = queueingHarness()
        h.seedShow(DownloadedMediaStatus.FAILED, DownloadedMediaStatus.FAILED)
        h.dms.data.deviceSettings.set(AppSettings.downloadOnWifiOnly, true)
        h.connectivity = Connectivity.of(ConnectivityLink.MOBILE)

        val feedback = detailOf(h.controller).press(show, FakeMediaBackend("srv"))
        h.dms.idle()

        assertEquals(DownloadFeedback(T.settings.cellularDownloadBlocked, isError = true), feedback)
        assertEquals(listOf(DownloadedMediaStatus.FAILED.code, DownloadedMediaStatus.FAILED.code), h.dms.library.getAllDownloads().map { it.status })
    }

    @Test
    fun aShowsMissingEpisodesAreRefusedOnCellularBeforeAnyQuestion() = runTest {
        val h = queueingHarness()
        h.seedShow(DownloadedMediaStatus.COMPLETED, DownloadedMediaStatus.FAILED)
        h.dms.data.deviceSettings.set(AppSettings.downloadOnWifiOnly, true)
        h.connectivity = Connectivity.of(ConnectivityLink.MOBILE)
        val client = FakeMediaBackend("srv")

        assertEquals(DownloadFeedback(T.settings.cellularDownloadBlocked, isError = true), detailOf(h.controller).press(show, client))
        assertEquals(emptyList(), client.calls)
    }

    @Test
    fun aShowsMissingEpisodesLeaveOutTheSpecialsTheLastDownloadLeftOut() = runTest {
        val h = queueingHarness()
        h.seedShow(DownloadedMediaStatus.COMPLETED, DownloadedMediaStatus.FAILED)
        val episodes = listOf("e1" to 1, "e2" to 1, "s1" to 0).map { (id, season) ->
            testMediaItem(id, MediaKind.EPISODE, "srv", parentId = "season-$season", parentIndex = season, grandparentId = "show", index = 1)
        }
        val seasons = listOf(0, 1).map { testMediaItem("season-$it", MediaKind.SEASON, "srv", parentId = "show", index = it) }
        val client = object : FakeMediaBackend("srv") {
            override suspend fun stampLibrary(item: MediaItem): MediaItem = item

            override fun resolveDownloadArtwork(item: MediaItem): List<DownloadArtworkSpec> = emptyList()

            override suspend fun fetchCollectionMemberships(itemIds: Set<String>) = emptyList<CollectionMembership>()
        }.apply {
            items = { id -> episodes.firstOrNull { it.id == id } ?: show }
            children = { seasons }
            childrenPage = { id, _, _ -> episodes.filter { it.parentId == id }.let { LibraryPage(it, it.size) } }
            playableDescendants = { id -> episodes.filter { id == "show" || it.parentId == id } }
        }
        val settings = testData().deviceSettings
        settings.set(AppSettings.downloadIncludeSpecials, false)

        val feedback = detailOf(h.controller, settings = settings).press(show, client)

        assertEquals(DownloadFeedback(T.downloads.episodesQueued(1), isError = false), feedback)
        assertEquals(setOf("srv:e1", "srv:e2"), h.controller.downloads.keys)
    }

    @Test
    fun aPausedShowOffersToResumeItsPausedEpisodes() = runTest {
        val h = queueingHarness()
        val c = h.controller
        h.seedShow(DownloadedMediaStatus.COMPLETED, DownloadedMediaStatus.PAUSED, DownloadedMediaStatus.PAUSED)
        assertEquals(DownloadButtonIcon.PAUSED, downloadButtonSpec(c, show).icon)
        val dialogs = DownloadDialogs()

        val feedback = async { detailOf(c, dialogs).press(show, FakeMediaBackend("srv")) }
        dialogs.pick(T.downloads.resumeDownload)

        assertEquals(DownloadFeedback(T.downloads.downloadResumed, isError = false), feedback.await())
        until { c.downloads.values.none { it.status == DownloadedMediaStatus.PAUSED } }
        assertEquals(DownloadedMediaStatus.COMPLETED, c.getProgress("srv:e1")?.status)
    }

    @Test
    fun aPausedShowOffersToDeleteIt() = runTest {
        val h = queueingHarness()
        val c = h.controller
        h.seedShow(DownloadedMediaStatus.COMPLETED, DownloadedMediaStatus.PAUSED)
        val dialogs = DownloadDialogs()

        val feedback = async { detailOf(c, dialogs).press(show, FakeMediaBackend("srv")) }
        dialogs.pick(T.downloads.deleteDownload)
        dialogs.dialog.first { it is DownloadDialog.Confirm }
        dialogs.confirm()

        assertEquals(DownloadFeedback(T.downloads.downloadDeleted, isError = false), feedback.await())
        assertEquals(emptyMap(), c.downloads)
    }

    @Test
    fun deletingASyncedShowFromItsPageMayKeepItsRule() = runTest {
        val h = queueingHarness()
        val c = h.controller
        h.seedShow(DownloadedMediaStatus.COMPLETED)
        val rule = c.createSyncRule(ServerId("srv"), "show", SyncRuleTarget.SHOW, 5)
        val dialogs = DownloadDialogs()

        val feedback = async { detailOf(c, dialogs).press(show, FakeMediaBackend("srv")) }
        dialogs.pick(T.downloads.deleteDownload)
        dialogs.dialog.first { it is DownloadDialog.Confirm }
        dialogs.setToggle(false)
        dialogs.confirm()

        assertEquals(DownloadFeedback(T.downloads.downloadDeleted, isError = false), feedback.await())
        assertEquals(emptyMap(), c.downloads)
        assertEquals(rule.globalKey, c.getSyncRule(rule.globalKey)?.globalKey)
    }

    /** Picks the row labelled [label] of the next options asked for. */
    private suspend fun DownloadDialogs.pick(label: String) {
        val options = dialog.first { it is DownloadDialog.Options } as DownloadDialog.Options
        choose(options.options.indexOfFirst { it.label == label })
    }

    @Test
    fun aPartlyFailedShowFetchesTheRest() = runTest {
        val h = queueingHarness()
        val c = h.controller
        val downloaded = h.seedShow(DownloadedMediaStatus.COMPLETED, DownloadedMediaStatus.FAILED)
        val episodes = downloaded + testMediaItem("e3", MediaKind.EPISODE, "srv", parentId = "season", grandparentId = "show")
        assertEquals(DownloadButtonIcon.PARTIAL, downloadButtonSpec(c, show).icon)
        val season = testMediaItem("season", MediaKind.SEASON, "srv", parentId = "show")
        val client = object : SupplementaryBackend(show, { DownloadResolution("https://example.test/e.mkv") }) {
            // The queued episodes' collections are looked up behind the press.
            override suspend fun fetchCollectionMemberships(itemIds: Set<String>) = emptyList<CollectionMembership>()
        }.apply {
            children = { id -> if (id == "show") listOf(season) else episodes }
            childrenPage = { _, _, _ -> LibraryPage(episodes, totalCount = episodes.size) }
            playableDescendants = { episodes }
            items = { id -> (episodes + season + show).firstOrNull { it.id == id } }
        }

        val feedback = detailOf(c).press(show, client)

        assertEquals(DownloadFeedback(T.downloads.episodesQueued(2), isError = false), feedback)
        assertEquals(DownloadedMediaStatus.COMPLETED, c.getProgress("srv:e1")?.status)
        until { listOf("srv:e2", "srv:e3").all { c.getProgress(it)?.status == DownloadedMediaStatus.QUEUED } }
    }

    @Test
    fun aPartlyDownloadedAlbumQueuesItsMissingTracksAgain() = runTest {
        val h = queueingHarness()
        val c = h.controller
        val tracks = listOf("t1", "t2").map { testMediaItem(it, MediaKind.TRACK, "srv", parentId = "album", grandparentId = "artist") }
        h.seed(
            downloads = mapOf(
                "srv:t1" to DownloadProgress("srv:t1", DownloadedMediaStatus.COMPLETED, progress = 100),
                "srv:t2" to DownloadProgress("srv:t2", DownloadedMediaStatus.FAILED),
            ),
            metadata = tracks.associateBy { it.globalKey },
        )
        val album = testMediaItem("album", MediaKind.ALBUM, "srv")
        assertEquals(DownloadedMediaStatus.PARTIAL, c.getProgress(album.globalKey)?.status)
        // The album's tracks are fetched again; the one the profile has completed is skipped, the failed one queues.
        val client = SupplementaryBackend(tracks[1], { DownloadResolution("https://example.test/t2.flac") }).apply {
            playableDescendants = { tracks }
            items = { id -> tracks.firstOrNull { it.id == id } }
        }
        val settings = testData().deviceSettings
        val warning = BackgroundDownloadWarning(diagnostics(FakeBackgroundWorkProbe()), settings, {}, { true }, backgroundScope)
        val dialogs = DownloadDialogs()
        val detail = DetailDownload(c, DownloadActions(c, dialogs, warning, settings), dialogs, warning, SmartDeletion(c))

        val feedback = assertNotNull(detail.press(album, client))

        assertEquals(T.downloads.downloadQueued, feedback.message, "one track queued")
        assertEquals(DownloadedMediaStatus.COMPLETED, c.getProgress("srv:t1")?.status)
        assertEquals(DownloadedMediaStatus.QUEUED, c.getProgress("srv:t2")?.status)
    }

    @Test
    fun retryingACancelledDownloadWhoseFilesCannotBeDeletedSaysSoAndKeepsIt() = runTest {
        val movie = testMediaItem("m", MediaKind.MOVIE, "srv", title = "Kept Movie")
        val h = ControllerHarness.withUndeletableMovie(movie, DownloadedMediaStatus.CANCELLED).also { harness = it }
        val c = h.controller
        val settings = testData().deviceSettings
        val warning = BackgroundDownloadWarning(diagnostics(FakeBackgroundWorkProbe()), settings, {}, { true }, backgroundScope)
        val dialogs = DownloadDialogs()
        val detail = DetailDownload(c, DownloadActions(c, dialogs, warning, settings), dialogs, warning, SmartDeletion(c))

        val client = FakeMediaBackend("srv").apply { items = { movie } }
        val feedback = async { detail.press(movie, client) }
        dialogs.dialog.first { it is DownloadDialog.Confirm }
        dialogs.confirm()

        assertEquals(DownloadFeedback(T.mediaMenu.mediaFailedToDelete, isError = true), feedback.await())
        assertNotNull(h.dms.library.getDownloadedMedia(movie.globalKey))
    }

    @Test
    fun aCancelledDownloadsQuestionAbandonedToAnotherProfileDeletesNothing() = runTest {
        val movie = testMediaItem("m", MediaKind.MOVIE, "srv", title = "Movie")
        val h = ControllerHarness.withUndeletableMovie(movie, DownloadedMediaStatus.CANCELLED).also { harness = it }
        val c = h.controller
        val settings = testData().deviceSettings
        val warning = BackgroundDownloadWarning(diagnostics(FakeBackgroundWorkProbe()), settings, {}, { true }, backgroundScope)
        val dialogs = DownloadDialogs()
        val detail = DetailDownload(c, DownloadActions(c, dialogs, warning, settings), dialogs, warning, SmartDeletion(c))

        val feedback = async { detail.press(movie, FakeMediaBackend("srv").apply { items = { movie } }) }
        dialogs.dialog.first { it is DownloadDialog.Confirm }
        dialogs.abandon()
        feedback.join()

        assertTrue(feedback.isCancelled, "the flow ends without an answer")
        assertNull(dialogs.dialog.value)
        assertEquals(DownloadedMediaStatus.CANCELLED, c.getProgress("srv:m")?.status)
    }

    @Test
    fun aDownloadWhoseVersionsAreStillLookedUpAsAnotherProfileTakesOverAsksAndQueuesNothing() = runTest {
        val h = ControllerHarness.create().also { harness = it }
        val c = h.controller
        val movie = testMediaItem("m", MediaKind.MOVIE, "srv", title = "Movie")
        val lookupStarted = CompletableDeferred<Unit>()
        val server = CompletableDeferred<Unit>()
        val client = FakeMediaBackend("srv").apply {
            items = {
                lookupStarted.complete(Unit)
                server.await()
                movie
            }
        }
        val settings = testData().deviceSettings
        val warning = BackgroundDownloadWarning(diagnostics(FakeBackgroundWorkProbe()), settings, {}, { true }, backgroundScope)
        val dialogs = DownloadDialogs()
        val feedback = async { DownloadActions(c, dialogs, warning, settings).queueDownloadWithFeedback(movie, client) }
        lookupStarted.await()

        dialogs.abandon()
        server.complete(Unit)
        feedback.join()

        assertTrue(feedback.isCancelled)
        assertNull(dialogs.dialog.value)
        assertNull(c.getProgress("srv:m"))
    }

    @Test
    fun aListWhoseItemsAreStillFetchedAsAnotherProfileTakesOverQueuesNothing() = runTest {
        val h = ControllerHarness.create().also { harness = it }
        val c = h.controller
        val movie = testMediaItem("m", MediaKind.MOVIE, "srv", title = "Movie")
        val list = testMediaItem("list", MediaKind.COLLECTION, "srv", title = "List")
        val fetching = CompletableDeferred<Unit>()
        val page = CompletableDeferred<Unit>()
        val settings = testData().deviceSettings
        val warning = BackgroundDownloadWarning(diagnostics(FakeBackgroundWorkProbe()), settings, {}, { true }, backgroundScope)
        val dialogs = DownloadDialogs()
        val feedback = async {
            DownloadActions(c, dialogs, warning, settings).fetchAndQueueListDownload(list, SyncRuleTarget.COLLECTION, FakeMediaBackend("srv")) {
                fetching.complete(Unit)
                page.await()
                listOf(movie)
            }
        }
        repeat(2) {
            dialogs.dialog.first { it != null }
            dialogs.choose(it)
        }
        fetching.await()

        dialogs.abandon()
        page.complete(Unit)
        feedback.join()

        assertTrue(feedback.isCancelled)
        assertNull(c.getProgress("srv:m"))
        assertFalse(c.hasSyncRule(c.syncRuleKeyFor(ServerId("srv"), "list")))
    }

    @Test
    fun aShowsDownloadSpinsFromThePickThroughTheVersionLookupAndAFailureRestoresTheButton() = runTest {
        val h = ControllerHarness.create().also { harness = it }
        val c = h.controller
        val show = testMediaItem("show", MediaKind.SHOW, "srv", title = "Show")
        val lookupStarted = CompletableDeferred<Unit>()
        val server = CompletableDeferred<Unit>()
        // The representative episode's lookup waits on a slow server that then fails, and so does the queue.
        val client = FakeMediaBackend("srv").apply {
            children = {
                lookupStarted.complete(Unit)
                server.await()
                throw IllegalStateException("Server unreachable")
            }
            playableDescendants = { throw IllegalStateException("Server unreachable") }
        }
        val settings = testData().deviceSettings
        val warning = BackgroundDownloadWarning(diagnostics(FakeBackgroundWorkProbe()), settings, {}, { true }, backgroundScope)
        val dialogs = DownloadDialogs()
        val detail = DetailDownload(c, DownloadActions(c, dialogs, warning, settings), dialogs, warning, SmartDeletion(c))

        val feedback = async { detail.press(show, client) }
        val options = dialogs.dialog.first { it is DownloadDialog.Options } as DownloadDialog.Options
        dialogs.choose(options.options.indexOfFirst { it.label == T.downloads.allEpisodes })
        lookupStarted.await()

        val pending = downloadButtonSpec(c, show)
        assertEquals(DownloadButtonIcon.SPINNER, pending.icon, "the button spins while the versions are looked up")
        assertFalse(pending.interactive)
        // A second download of the show meanwhile, from its menu or the button, asks nothing and says why.
        assertEquals(T.downloads.alreadyQueueing, detail.perform(show, DownloadMenuEntry.DOWNLOAD, client)?.message)
        assertEquals(T.downloads.alreadyQueueing, detail.press(show, client)?.message)
        assertEquals(null, dialogs.dialog.value)

        server.complete(Unit)
        assertTrue(assertNotNull(feedback.await()).isError, "the failure says so")
        assertEquals(DownloadButtonIcon.DOWNLOAD, downloadButtonSpec(c, show).icon)
    }
}
