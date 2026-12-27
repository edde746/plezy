package com.edde746.plezy.downloads

import com.edde746.plezy.backend.DownloadArtworkSpec
import com.edde746.plezy.backend.FakeMediaBackend
import com.edde746.plezy.data.downloads.SyncRuleFilter
import com.edde746.plezy.data.downloads.SyncRuleTarget
import com.edde746.plezy.model.CollectionMembership
import com.edde746.plezy.model.LibraryPage
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.MediaVersion
import com.edde746.plezy.model.ServerId
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** A sync rule's picked version, kept by its signature, is found on each item wherever the server lists it. */
class SyncRuleVersionTest {
    private var harness: ControllerHarness? = null

    @AfterTest
    fun close() {
        harness?.close()
    }

    private val original = MediaVersion("original", videoResolution = "4k", videoCodec = "hevc", container = "mkv", bitrate = 60_000)
    private val optimized = MediaVersion("optimized", videoResolution = "1080", videoCodec = "h264", container = "mp4", bitrate = 8_000)

    /** A Plex movie whose versions the server lists as [versions], in that order. */
    private fun movie(id: String, vararg versions: MediaVersion) =
        testMediaItem(id, MediaKind.MOVIE, "srv", title = "Movie $id").copy(mediaVersions = versions.map { it.copy(id = "$id-${it.id}") })

    /** A Plex server whose playlist `playlist-1` holds [members], each fetched in full with its versions. */
    private class PlaylistBackend(val members: List<MediaItem>) : FakeMediaBackend("srv") {
        init {
            items = { id -> members.firstOrNull { it.id == id } }
        }

        override suspend fun fetchPlaylistPage(id: String, start: Int?, size: Int?): LibraryPage<MediaItem> {
            // A playlist page carries no versions; the queue's full fetch brings them.
            val rows = members.map { it.copy(mediaVersions = null) }
            return LibraryPage(rows, rows.size, start ?: 0)
        }

        override suspend fun stampLibrary(item: MediaItem): MediaItem = item

        override fun resolveDownloadArtwork(item: MediaItem) = emptyList<DownloadArtworkSpec>()

        override suspend fun fetchCollectionMemberships(itemIds: Set<String>) = emptyList<CollectionMembership>()
    }

    @Test
    fun aListRuleForEverythingLeavesOutWhatAutoRemovalWouldDeleteAgain() = runTest {
        val watched = movie("a", original).copy(viewCount = 1)
        val unwatched = movie("b", original)
        // Auto-removal leaves music alone.
        val played = testMediaItem("t", MediaKind.TRACK, "srv", title = "Song").copy(viewCount = 3)
        val client = PlaylistBackend(listOf(watched, unwatched, played))
        val dms = DmsHarness.create()
        client.cacheHandle = dms.plexCache
        val downloader = FakeNativeDownloader()
        val h = ControllerHarness(dms, downloader, managerOf = { servers ->
            dms.manager(clientResolver = { id, _ -> servers.client(id) }, downloader = downloader, queueProcessorOverride = {})
        }).also { harness = it }
        h.controller.ensureInitialized()
        h.servers.register(client)
        h.controller.createSyncRule(ServerId("srv"), "playlist-1", SyncRuleTarget.PLAYLIST, 0, downloadFilter = SyncRuleFilter.ALL)
        suspend fun downloaded() = h.dms.library.getAllDownloads().map { it.global_key }.toSet()

        h.autoRemove = true
        h.controller.executeSyncRules(force = true)
        assertEquals(setOf(unwatched.globalKey, played.globalKey), downloaded())

        // Nothing removes watched downloads now: the rule keeps the whole list.
        h.autoRemove = false
        h.controller.executeSyncRules(force = true)
        assertEquals(setOf(watched.globalKey, unwatched.globalKey, played.globalKey), downloaded())
    }

    @Test
    fun aPlexPlaylistRuleDownloadsEachItemsOptimizedVersionWhereverItIsListed() = runTest {
        val first = movie("a", original, optimized)
        val second = movie("b", optimized, original)
        val client = PlaylistBackend(listOf(first, second))
        val dms = DmsHarness.create()
        client.cacheHandle = dms.plexCache
        val downloader = FakeNativeDownloader()
        val h = ControllerHarness(dms, downloader, managerOf = { servers ->
            dms.manager(clientResolver = { id, _ -> servers.client(id) }, downloader = downloader, queueProcessorOverride = {})
        }).also { harness = it }
        h.controller.ensureInitialized()
        h.servers.register(client)
        // The optimized version picked on the playlist's first movie, where it is the second version.
        h.controller.createSyncRule(
            ServerId("srv"), "playlist-1", SyncRuleTarget.PLAYLIST, 0,
            mediaIndex = 1, downloadFilter = SyncRuleFilter.ALL, versionSignature = optimized.signature,
        )

        h.controller.executeSyncRules(force = true)

        val queued = listOf(first, second).map { item -> h.dms.library.getDownloadedMedia(item.globalKey)?.media_source_id }
        assertEquals(listOf("a-optimized", "b-optimized"), queued)
    }
}
