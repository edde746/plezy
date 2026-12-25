package com.edde746.plezy.presentation.downloads

import com.edde746.plezy.backend.artworkStorageKey
import com.edde746.plezy.data.downloads.DownloadedMediaStatus.COMPLETED
import com.edde746.plezy.data.downloads.DownloadedMediaStatus.DOWNLOADING
import com.edde746.plezy.data.downloads.DownloadedMediaStatus.FAILED
import com.edde746.plezy.data.downloads.DownloadedMediaStatus.PAUSED
import com.edde746.plezy.data.downloads.SyncRuleTarget
import com.edde746.plezy.data.testData
import com.edde746.plezy.downloads.BackgroundWorkStatus
import com.edde746.plezy.downloads.ControllerHarness
import com.edde746.plezy.downloads.DownloadFeedback
import com.edde746.plezy.downloads.DownloadProgress
import com.edde746.plezy.downloads.FakeBackgroundWorkProbe
import com.edde746.plezy.downloads.diagnostics
import com.edde746.plezy.downloads.testMediaItem
import com.edde746.plezy.downloads.writeFile
import com.edde746.plezy.image.Artwork
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.EpisodePosterMode
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.presentation.browse.CardOptions
import com.edde746.plezy.presentation.layout.CardShape
import com.edde746.plezy.servers.WatchStateNotifier
import com.edde746.plezy.servers.watchActions
import com.edde746.plezy.strings.T
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class DownloadsStoreTest {
    private var harness: ControllerHarness? = null

    @AfterTest
    fun close() {
        harness?.close()
    }

    private fun TestScope.store(h: ControllerHarness, cardOptions: () -> CardOptions = { CardOptions() }): DownloadsStore {
        val data = testData()
        return DownloadsStore(
            controller = h.controller,
            prefs = data.libraryPrefs,
            profileId = null,
            warning = BackgroundDownloadWarning(diagnostics(FakeBackgroundWorkProbe()), data.deviceSettings, {}, { true }, backgroundScope),
            diagnostics = MutableStateFlow(BackgroundWorkStatus()),
            watchActions = watchActions(WatchStateNotifier()),
            offline = MutableStateFlow(false),
            clientFor = { null },
            serverNameOf = { null },
            cardOptions = cardOptions,
            dialogs = DownloadDialogs(),
            deletion = SmartDeletion(h.controller),
            parentScope = backgroundScope,
        )
    }

    @Test
    fun aScreenOpenedAfterDownloadsCompletedListsThemInItsFirstState() = runTest {
        val h = ControllerHarness.create().also { harness = it }
        val movie = testMediaItem("m1", MediaKind.MOVIE, "srv", title = "Maestro Movie")
        h.seed(downloads = mapOf(movie.globalKey to DownloadProgress(movie.globalKey, COMPLETED)), metadata = mapOf(movie.globalKey to movie))

        // Nothing has run on the store's scope yet: this is the state a screen made now draws first.
        val store = store(h)
        val state = store.state.value

        assertEquals(listOf("Maestro Movie"), state.tree.map { it.node.title })
        store.select(DownloadsTab.MOVIES)
        val movies = store.state.value.tab?.content as? DownloadsContent.Grid
        assertEquals(listOf("Maestro Movie"), movies?.items?.map { it.title })
    }

    @Test
    fun anAlbumHeaderShowsTheAlbumsOwnCover() = runTest {
        val h = ControllerHarness.create().also { harness = it }
        val track = testMediaItem("t1", MediaKind.TRACK, "srv", title = "Song", parentId = "album", parentTitle = "Album", grandparentId = "artist")
            .copy(parentThumbPath = "/album/cover", grandparentThumbPath = "/artist/portrait")
        val album = testMediaItem("album", MediaKind.ALBUM, "srv", title = "Album", parentId = "artist", thumbPath = "/album/cover").copy(parentThumbPath = "/artist/portrait")
        h.seed(
            downloads = mapOf(track.globalKey to DownloadProgress(track.globalKey, COMPLETED)),
            metadata = mapOf(track.globalKey to track, album.globalKey to album),
        )
        fun stored(path: String) = h.dms.storage.getArtworkPathFromThumb(ServerId("srv"), artworkStorageKey(path)).also { writeFile(it) }
        stored("/artist/portrait")
        val cover = stored("/album/cover")
        val store = store(h)

        store.select(DownloadsTab.MUSIC)

        val rows = (store.state.value.tab?.content as DownloadsContent.Albums).rows
        assertEquals(cover, rows.filterIsInstance<MusicRow.Album>().single().artworkPath)
    }

    @Test
    fun `switching to Music right after a download completes shows it`() = runTest {
        val h = ControllerHarness.create().also { harness = it }
        val kept = testMediaItem("t1", MediaKind.TRACK, "srv", title = "Kept", parentId = "album-1", parentTitle = "First")
        val arriving = testMediaItem("t2", MediaKind.TRACK, "srv", title = "Arriving", parentId = "album-2", parentTitle = "Second")
        h.seed(
            downloads = mapOf(kept.globalKey to DownloadProgress(kept.globalKey, COMPLETED), arriving.globalKey to DownloadProgress(arriving.globalKey, DOWNLOADING, progress = 50)),
            metadata = mapOf(kept.globalKey to kept, arriving.globalKey to arriving),
        )
        val store = store(h)
        store.select(DownloadsTab.MUSIC)
        store.select(DownloadsTab.MANAGE)

        h.controller.onProgressUpdate(DownloadProgress(arriving.globalKey, COMPLETED, progress = 100))
        store.select(DownloadsTab.MUSIC)

        val albums = store.state.value.tab?.content as? DownloadsContent.Albums
        assertEquals(setOf("Kept", "Arriving"), albums?.rows?.filterIsInstance<MusicRow.Track>()?.map { it.item.title }?.toSet())
    }

    @Test
    fun `an episode card shows its own stored still and labels as the library does and the show poster only under the series mode`() = runTest {
        val h = ControllerHarness.create().also { harness = it }
        val plex = testMediaItem(
            "e1", MediaKind.EPISODE, "plex-srv", title = "Pilot", grandparentId = "show", grandparentTitle = "The Show",
            parentIndex = 1, index = 1, thumbPath = "/e1/thumb",
        )
        val jellyfin = testMediaItem(
            "e2", MediaKind.EPISODE, "jf-srv", BackendKind.JELLYFIN, title = "Second", grandparentId = "show",
            grandparentTitle = "The Show", parentIndex = 1, index = 2, thumbPath = "/e2/thumb",
        )
        val episodes = listOf(plex, jellyfin).map { it.copy(grandparentThumbPath = "/show/poster") }
        h.seed(
            downloads = episodes.associate { it.globalKey to DownloadProgress(it.globalKey, COMPLETED) },
            metadata = episodes.associateBy { it.globalKey },
        )
        // The artwork files a completed download stored: the episode's still and the show's poster.
        fun stored(episode: MediaItem, path: String) =
            h.dms.storage.getArtworkPathFromThumb(ServerId(episode.serverId!!), artworkStorageKey(path)).also { writeFile(it) }
        var options = CardOptions()
        val store = store(h) { options }

        for (episode in episodes) {
            val still = stored(episode, episode.thumbPath!!)
            val poster = stored(episode, "/show/poster")
            options = CardOptions(EpisodePosterMode.EPISODE_THUMBNAIL)
            val card = store.card(episode)
            assertEquals(CardShape.WIDE, card.shape, "${episode.backend}")
            assertEquals(Artwork.fixed(still), card.artwork, "${episode.backend}")
            assertEquals("The Show", card.title, "${episode.backend}")
            assertEquals("S1 E${episode.index} · ${episode.title}", card.caption, "${episode.backend}")
            options = CardOptions(EpisodePosterMode.SERIES_POSTER, showEpisodeNumber = false)
            val posterCard = store.card(episode)
            assertEquals(CardShape.POSTER, posterCard.shape, "${episode.backend}")
            assertEquals(Artwork.fixed(poster), posterCard.artwork, "${episode.backend}")
            assertEquals("S1 · ${episode.title}", posterCard.caption, "${episode.backend}")
        }
    }

    @Test
    fun aRowsActionTakesTheDownloadsAsTheyStandAtThePress() = runTest {
        val h = ControllerHarness.create().also { harness = it }
        val episodes = listOf("e1", "e2").map { testMediaItem(it, MediaKind.EPISODE, "srv", title = it, grandparentId = "show", grandparentTitle = "The Show", parentId = "season") }
        h.seed(
            downloads = mapOf(
                episodes[0].globalKey to DownloadProgress(episodes[0].globalKey, FAILED),
                episodes[1].globalKey to DownloadProgress(episodes[1].globalKey, DOWNLOADING),
            ),
            metadata = episodes.associateBy { it.globalKey },
        )
        val store = store(h)
        // The open menu holds the row as it was when it opened; the second episode fails meanwhile.
        val held = store.state.value.tree.first().node
        h.controller.onProgressUpdate(DownloadProgress(episodes[1].globalKey, FAILED))

        store.perform(held, DownloadRowAction.RETRY_ALL)
        runCurrent()

        assertEquals(DownloadFeedback(T.downloads.serverUnreachableCount(n = 2), isError = true), store.state.value.message)
    }

    @Test
    fun cancelFromAMenuOpenedBeforeTheDownloadFinishedLeavesItDownloaded() = runTest {
        val h = ControllerHarness.create().also { harness = it }
        val movie = testMediaItem("m", MediaKind.MOVIE, "srv", title = "Movie")
        h.seed(downloads = mapOf(movie.globalKey to DownloadProgress(movie.globalKey, DOWNLOADING)), metadata = mapOf(movie.globalKey to movie))
        val store = store(h)
        val held = store.state.value.tree.single().node
        h.controller.onProgressUpdate(DownloadProgress(movie.globalKey, COMPLETED, progress = 100))

        store.perform(held, DownloadRowAction.CANCEL)
        runCurrent()
        h.idle()

        assertEquals(COMPLETED, h.controller.downloads[movie.globalKey]?.status)
        assertNotNull(h.dms.library.getDownloadedMedia(movie.globalKey))
    }

    @Test
    fun aStoreNoScreenShowsBuildsNothingUntilOneReadsIt() = runTest {
        val h = ControllerHarness.create().also { harness = it }
        val movie = testMediaItem("m1", MediaKind.MOVIE, "srv", title = "Movie")
        h.seed(downloads = mapOf(movie.globalKey to DownloadProgress(movie.globalKey, DOWNLOADING)), metadata = mapOf(movie.globalKey to movie))
        val store = store(h)
        val state = store.state
        runCurrent()
        val first = state.value

        h.controller.onProgressUpdate(DownloadProgress(movie.globalKey, DOWNLOADING, progress = 40))
        runCurrent()
        assertSame(first, state.value)

        assertEquals(DOWNLOADING, store.state.value.tree.single().node.effectiveStatus)
        assertEquals(0.4, store.state.value.tree.single().node.progress)
        val collected = launch(Dispatchers.Unconfined) { state.collect {} }
        runCurrent()
        h.controller.onProgressUpdate(DownloadProgress(movie.globalKey, DOWNLOADING, progress = 60))
        runCurrent()
        assertEquals(0.6, state.value.tree.single().node.progress)
        collected.cancel()
    }

    @Test
    fun deletingAShowWithARuleOffersToRemoveTheRuleToo() = runTest {
        val h = ControllerHarness.create().also { harness = it }
        val episode = testMediaItem("e1", MediaKind.EPISODE, "srv", grandparentId = "show", grandparentTitle = "The Show", parentId = "season")
        for (keepsRule in listOf(true, false)) {
            h.seed(downloads = mapOf(episode.globalKey to DownloadProgress(episode.globalKey, COMPLETED)), metadata = mapOf(episode.globalKey to episode))
            val rule = h.controller.createSyncRule(ServerId("srv"), "show", SyncRuleTarget.SHOW, 5)
            val store = store(h)

            store.perform(store.state.value.tree.first().node, DownloadRowAction.DELETE_ALL)
            val asked = store.dialogs.dialog.filterIsInstance<DownloadDialog.Confirm>().first()
            assertEquals(true, asked.switch?.value)
            if (keepsRule) store.dialogs.setToggle(false)
            store.dialogs.confirm()
            h.controller.changes.first { h.controller.downloads.isEmpty() }

            assertEquals(keepsRule, h.controller.getSyncRule(rule.globalKey) != null)
        }
    }

    @Test
    fun aShowGoneWhileItsDeletionIsAskedKeepsItsRule() = runTest {
        val h = ControllerHarness.create().also { harness = it }
        val episode = testMediaItem("e1", MediaKind.EPISODE, "srv", grandparentId = "show", grandparentTitle = "The Show", parentId = "season")
        h.seed(downloads = mapOf(episode.globalKey to DownloadProgress(episode.globalKey, COMPLETED)), metadata = mapOf(episode.globalKey to episode))
        val rule = h.controller.createSyncRule(ServerId("srv"), "show", SyncRuleTarget.SHOW, 5)
        val store = store(h)
        store.perform(store.state.value.tree.first().node, DownloadRowAction.DELETE_ALL)
        store.dialogs.dialog.filterIsInstance<DownloadDialog.Confirm>().first()

        h.controller.deleteDownload(episode.globalKey)
        store.dialogs.confirm()
        runCurrent()
        h.idle()

        assertNotNull(h.controller.getSyncRule(rule.globalKey))
    }

    @Test
    fun retryAndResumeOnADownloadWhoseServerIsUnreachableSaySo() = runTest {
        val h = ControllerHarness.create().also { harness = it }
        val failed = testMediaItem("f1", MediaKind.MOVIE, "srv", title = "Failed Movie")
        val paused = testMediaItem("p1", MediaKind.MOVIE, "srv", title = "Paused Movie")
        h.seed(
            downloads = mapOf(failed.globalKey to DownloadProgress(failed.globalKey, FAILED), paused.globalKey to DownloadProgress(paused.globalKey, PAUSED)),
            metadata = mapOf(failed.globalKey to failed, paused.globalKey to paused),
        )
        val store = store(h)
        val unreachable = T.messages.errorLoading(error = T.errors.reasonUnreachable)

        for ((title, action) in listOf("Failed Movie" to DownloadRowAction.RETRY, "Paused Movie" to DownloadRowAction.RESUME)) {
            store.messageShown()
            store.perform(store.state.value.tree.single { it.node.title == title }.node, action)
            runCurrent()
            assertEquals(DownloadFeedback(unreachable, isError = true), store.state.value.message, title)
        }
    }

    @Test
    fun aDeleteRefusedByStorageSaysSoAndKeepsTheRow() = runTest {
        val movie = testMediaItem("m", MediaKind.MOVIE, "srv", title = "Kept Movie")
        val h = ControllerHarness.withUndeletableMovie(movie, COMPLETED).also { harness = it }
        val store = store(h)

        store.perform(store.state.value.tree.single { it.node.title == "Kept Movie" }.node, DownloadRowAction.DELETE)
        runCurrent()
        store.dialogs.confirm()
        val message = store.state.first { it.message != null }.message

        assertEquals(DownloadFeedback(T.mediaMenu.mediaFailedToDelete, isError = true), message)
        assertNotNull(h.dms.library.getDownloadedMedia(movie.globalKey))
        assertTrue(movie.globalKey in h.controller.downloads)
    }

    @Test
    fun retryFailedSaysHowManyStayedFailedBecauseTheirServerIsUnreachable() = runTest {
        val h = ControllerHarness.create().also { harness = it }
        val keys = listOf("f1", "f2").map { testMediaItem(it, MediaKind.MOVIE, "srv").globalKey }
        h.seed(downloads = keys.associateWith { DownloadProgress(it, FAILED) })
        val store = store(h)

        store.retryFailed()
        runCurrent()

        assertEquals(DownloadFeedback(T.downloads.serverUnreachableCount(n = 2), isError = true), store.state.value.message)
    }
}
