package com.edde746.plezy.downloads

import com.edde746.plezy.data.downloads.DownloadLibraryRepository
import com.edde746.plezy.data.downloads.DownloadedMediaStatus
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.servers.DownloadedWatchItem
import com.edde746.plezy.servers.OfflineWatchDownloads

/**
 * Offline watch state's view of the downloads: rows and owners from the library, metadata from [controller], which is
 * read at each call: the app builds the controller after the offline watch services this view is given to.
 */
class DownloadOfflineWatchItems internal constructor(
    private val library: DownloadLibraryRepository,
    private val controller: () -> DownloadsController,
) : OfflineWatchDownloads {
    // The row's own scope is its metadata's producer, never an owner's: a profile reaches the server only as the user it
    // owns the download as, and without an owner row or scope as no user. Without profiles the row's is the only one.
    override suspend fun downloadedClientScopeId(profileId: String?, globalKey: String): String? =
        if (profileId == null) library.getDownloadedMedia(globalKey)?.client_scope_id else library.getDownloadOwner(profileId, globalKey)?.client_scope_id

    override suspend fun ownedDownloads(profileId: String): List<DownloadedWatchItem> {
        library.adoptLegacyDownloadsForProfile(profileId)
        val owned = library.getDownloadOwnerKeysForProfile(profileId)
        return library.getAllDownloads().filter { it.global_key in owned }.mapNotNull { row ->
            val serverId = ServerId.tryParse(row.server_id) ?: return@mapNotNull null
            DownloadedWatchItem(serverId, row.rating_key, MediaKind.fromString(row.type), row.parent_rating_key)
        }
    }

    override suspend fun downloadedEpisodesForShow(showGlobalKey: String): List<MediaItem> = controller().getDownloadedEpisodesForShow(showGlobalKey)

    override suspend fun isDownloaded(globalKey: String): Boolean {
        val downloads = controller()
        downloads.awaitLoaded()
        return downloads.leafKeys(globalKey, DownloadedMediaStatus.COMPLETED).isNotEmpty()
    }

    override suspend fun downloadedEpisodes(profileId: String?, serverId: ServerId, containerId: String): List<String> {
        val owned = profileId?.let {
            library.adoptLegacyDownloadsForProfile(it)
            library.getDownloadOwnerKeysForProfile(it)
        }
        return (library.getEpisodesByShow(containerId, serverId.value) + library.getEpisodesBySeason(containerId, serverId.value))
            .filter { it.type == MediaKind.EPISODE.id && it.status == DownloadedMediaStatus.COMPLETED.code && (owned == null || it.global_key in owned) }
            .map { it.rating_key }
    }

    override suspend fun metadata(globalKey: String): MediaItem? = controller().getMetadata(globalKey)

    override suspend fun deleteWatchedDownload(globalKey: String, profileId: String?) = controller().deleteWatchedDownload(globalKey, profileId)
}
