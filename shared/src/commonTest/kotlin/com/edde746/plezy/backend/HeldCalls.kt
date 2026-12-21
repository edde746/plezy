package com.edde746.plezy.backend

import com.edde746.plezy.data.livetv.FavoriteChannel
import com.edde746.plezy.livetv.LiveTimelineState
import com.edde746.plezy.livetv.LiveTvPlaybackSession
import com.edde746.plezy.livetv.LiveTvSupport
import com.edde746.plezy.livetv.MediaSubscriptionCreateRequest
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.ExternalIds
import com.edde746.plezy.model.LibraryQuery
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.MediaPlaylist
import com.edde746.plezy.model.MediaSourceInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * Calls a client's members from a caller the test holds, the client's calls on the test scheduler. A client runs its
 * own calls: each member leaves its caller at once for the client's context, and asks its server nothing while its
 * caller runs (the test's server tells [asked] of every request). A member with nothing to ask or keep (a constant
 * answer, an unconditional refusal) runs where it is called and is not listed.
 */
internal class HeldCalls(private val scope: TestScope) {
    val caller = HeldCaller()
    private var askedOnCaller = false

    fun asked() {
        if (caller.running) askedOnCaller = true
    }

    /** Calls [member] to its end, whatever it makes of its answers. */
    fun call(name: String, member: suspend () -> Any?) {
        val call = scope.backgroundScope.launch(caller) {
            try {
                member()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Only where the member ran matters here.
            }
        }
        caller.run()
        assertFalse(call.isCompleted, "$name ran on its caller's thread")
        var turns = 0
        while (!call.isCompleted && turns++ < 200) {
            scope.runCurrent()
            caller.run()
        }
        assertTrue(call.isCompleted, "$name ended")
        assertFalse(askedOnCaller, "$name asked on its caller's thread")
    }

    /** The [MediaBackend] members every client has something to ask for. */
    fun callBackend(client: MediaBackend) {
        val item = MediaItem(id = "1", backend = client.backend, kind = MediaKind.MOVIE)
        val playlist = MediaPlaylist(id = "1", backend = client.backend, title = "List", playlistType = "video")
        val hubId = if (client.backend == BackendKind.PLEX) "/hubs/1" else "library.1.recent"
        val source = MediaSourceInfo(videoUrl = "", audioTracks = emptyList(), subtitleTracks = emptyList(), chapters = emptyList(), partId = 7)
        call("checkHealth") { client.checkHealth() }
        call("getMachineIdentifier") { client.getMachineIdentifier() }
        call("fetchLibraries") { client.fetchLibraries() }
        call("fetchLibraryPagedContent") { client.fetchLibraryPagedContent("1", LibraryQuery()) }
        call("fetchLibraryFiltersWithValues") { client.fetchLibraryFiltersWithValues("1") }
        call("fetchLibraryGenres") { client.fetchLibraryGenres("1", MediaKind.MOVIE) }
        call("refreshLibraryMetadata") { client.refreshLibraryMetadata("1") }
        call("scanLibrary") { client.scanLibrary("1") }
        call("fetchLibraryFolders") { client.fetchLibraryFolders("1") }
        call("fetchFolderChildren") { client.fetchFolderChildren(item.copy(backendFolderKey = "/library/sections/1/folder?parent=2")) }
        call("fetchItem") { client.fetchItem("1") }
        call("fetchItemWithOnDeck") { client.fetchItemWithOnDeck("1") }
        call("fetchExtras") { client.fetchExtras("1") }
        call("fetchRelatedHubs") { client.fetchRelatedHubs("1") }
        call("fetchPersonMediaPage") { client.fetchPersonMediaPage("1") }
        call("fetchPersonDetails") { client.fetchPersonDetails("1") }
        call("fetchExternalIds") { client.fetchExternalIds("1") }
        call("fetchExternalIds of several items") { client.fetchExternalIds(listOf("1", "2")) }
        call("findByExternalIds") { client.findByExternalIds(ExternalIds(imdb = "tt1"), MediaKind.MOVIE, titles = listOf("Title")) }
        call("fetchChildren") { client.fetchChildren("1") }
        call("fetchChildrenPage") { client.fetchChildrenPage("1") }
        call("fetchPlayableDescendantsPage") { client.fetchPlayableDescendantsPage("1") }
        call("fetchPlayableDescendants") { client.fetchPlayableDescendants("1") }
        call("fetchClientSideEpisodeQueue") { client.fetchClientSideEpisodeQueue("1") }
        call("fetchContinueWatching") { client.fetchContinueWatching() }
        call("fetchGlobalHubs") { client.fetchGlobalHubs() }
        call("fetchLibraryHubs") { client.fetchLibraryHubs("1", "Movies") }
        call("fetchMoreHubItems") { client.fetchMoreHubItems(hubId) }
        call("fetchMoreHubItemsPage") { client.fetchMoreHubItemsPage(hubId) }
        call("searchItems") { client.searchItems("title") }
        call("searchPeople") { client.searchPeople("name") }
        call("markWatched") { client.markWatched(item) }
        call("markUnwatched") { client.markUnwatched(item) }
        call("removeFromContinueWatching") { client.removeFromContinueWatching(item) }
        call("rate") { client.rate(item, 8.0) }
        call("getPlaybackInitialization") { client.getPlaybackInitialization(PlaybackInitializationOptions(metadata = item, selectedMediaIndex = 0)) }
        call("reportPlaybackStarted") { client.reportPlaybackStarted("1", 1.seconds) }
        call("reportPlaybackProgress") { client.reportPlaybackProgress("1", 1.seconds, 2.seconds) }
        call("reportPlaybackStopped") { client.reportPlaybackStopped("1", 1.seconds) }
        call("fetchPlaybackExtras") { client.fetchPlaybackExtras("1") }
        call("fetchPlaybackExtrasFromCacheOnly") { client.fetchPlaybackExtrasFromCacheOnly("1") }
        call("fetchCachedMediaSourceInfo") { client.fetchCachedMediaSourceInfo("1") }
        call("createScrubPreviewSource") { client.createScrubPreviewSource(item, source) }
        call("resolveExternalPlayback") { client.resolveExternalPlayback(item) }
        call("fetchArtistAlbums") { client.fetchArtistAlbums(item) }
        call("fetchArtistDiscography") { client.fetchArtistDiscography(item) }
        call("fetchAlbumTracks") { client.fetchAlbumTracks("1") }
        call("fetchInstantMix") { client.fetchInstantMix("1") }
        call("fetchLyrics") { client.fetchLyrics(item) }
        call("fetchPlaylistsPage") { client.fetchPlaylistsPage() }
        call("fetchPlaylistMetadata") { client.fetchPlaylistMetadata("1") }
        call("fetchPlaylistPage") { client.fetchPlaylistPage("1") }
        call("createPlaylist") { client.createPlaylist("List", listOf(item)) }
        call("addToPlaylist") { client.addToPlaylist("1", listOf(item)) }
        call("deletePlaylist") { client.deletePlaylist(playlist) }
        call("movePlaylistItem") { client.movePlaylistItem("1", item.copy(playlistItemId = "5"), 0, null) }
        call("removeFromPlaylist") { client.removeFromPlaylist("1", item.copy(playlistItemId = "5")) }
        call("fetchCollectionsPage") { client.fetchCollectionsPage("1") }
        call("fetchCollectionPage") { client.fetchCollectionPage("1") }
        call("fetchCollectionMemberships") { client.fetchCollectionMemberships(setOf("1")) }
        call("createCollection") { client.createCollection("1", "Set", listOf(item)) }
        call("addToCollection") { client.addToCollection("1", listOf(item)) }
        call("removeFromCollection") { client.removeFromCollection("1", item) }
        call("deleteCollection") { client.deleteCollection(item) }
        call("deleteMediaItem") { client.deleteMediaItem(item) }
        call("resolveDownload") { client.resolveDownload(item) }
        call("getFileInfo") { client.getFileInfo(item) }
        call("fetchDeletePermission") { (client as MediaDeletionPermission).fetchDeletePermission(item) }
    }

    fun callLiveTv(liveTv: LiveTvSupport) {
        val dvr = liveTv.dvr!!
        call("isAvailable") { liveTv.isAvailable() }
        call("fetchChannels") { liveTv.fetchChannels() }
        call("fetchSchedule") { liveTv.fetchSchedule() }
        call("startPlayback") { liveTv.startPlayback("channel", "dvr", TranscodeQualityPreset.ORIGINAL) }
        call("fetchFavoriteChannels") { liveTv.fetchFavoriteChannels() }
        call("setFavoriteChannels") { liveTv.setFavoriteChannels(listOf(FavoriteChannel("server://machine-1/provider-a", "1"))) }
        call("getSubscriptionTemplate") { dvr.getSubscriptionTemplate("guid") }
        call("fetchRecordingRules") { dvr.fetchRecordingRules() }
        call("createRecordingRule") { dvr.createRecordingRule(MediaSubscriptionCreateRequest(parameters = if (liveTv.whatsOn == null) "{}" else "guid=1")) }
        call("updateRecordingRule") { dvr.updateRecordingRule("series:1", emptyMap()) }
        call("deleteRecordingRule") { dvr.deleteRecordingRule("series:1") }
        call("fetchScheduledRecordings") { dvr.fetchScheduledRecordings() }
        call("cancelGrab") { dvr.cancelGrab("1") }
    }

    fun callSession(session: LiveTvPlaybackSession) {
        call("reportTimeline") { session.reportTimeline(LiveTimelineState.PLAYING, 0, 1) }
        call("recover") { session.recover(directStream = false, directStreamAudio = false) }
        call("discard") { session.discard() }
    }

    fun callCache(cache: BackendCache) {
        call("getMetadata") { cache.getMetadata("scope", "1") }
        call("pinForOffline") { cache.pinForOffline("scope", "1") }
        call("deleteForItem") { cache.deleteForItem("scope", "1") }
        call("applyWatchState") { cache.applyWatchState("scope", "1", isWatched = true) }
        call("getAllPinnedMetadata") { cache.getAllPinnedMetadata() }
    }
}
