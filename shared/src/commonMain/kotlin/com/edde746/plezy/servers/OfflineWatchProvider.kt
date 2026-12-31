package com.edde746.plezy.servers

import com.edde746.plezy.log.Log
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.model.SpecialsOrdering
import com.edde746.plezy.model.buildGlobalKey
import com.edde746.plezy.model.sortEpisodesByWatchOrder
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Offline "On Deck" and the manual marks made while offline. */
class OfflineWatchProvider(
    private val syncService: OfflineWatchSyncService,
    private val downloads: OfflineWatchDownloads,
    private val notifier: WatchStateNotifier,
    private val scope: CoroutineScope,
    /** The user's Specials placement, read per call. */
    private val specialsOrdering: () -> SpecialsOrdering,
    /** The "remove watched downloads" setting, read per mark. */
    private val autoRemoveWatchedDownloads: () -> Boolean,
) {
    /**
     * The show's next downloaded episode in watch order (Specials per [specialsOrdering]): the first not watched, by
     * its queued local action, else its downloaded metadata; every one watched → the first, to rewatch. Null without
     * downloads.
     */
    suspend fun getNextUnwatchedEpisode(showGlobalKey: String): MediaItem? {
        val episodes = sortEpisodesByWatchOrder(downloads.downloadedEpisodesForShow(showGlobalKey), specialsOrdering())
        if (episodes.isEmpty()) return null
        val local = syncService.getLocalWatchStatusesBatched(episodes.mapTo(mutableSetOf()) { it.globalKey })
        return episodes.firstOrNull { episode ->
            !(local[episode.globalKey] ?: downloads.metadata(episode.globalKey)?.isWatched ?: false)
        } ?: episodes.first()
    }

    /** Whose a mark made now is: a mark of several copies takes each one's before it queues the first. */
    fun owner(serverId: ServerId): OfflineWatchSyncService.ProgressOwner = syncService.owner(serverId)

    /** Queues a watched mark and emits its event; removes the download when the setting says so. */
    suspend fun markAsWatched(serverId: ServerId, itemId: String, owner: OfflineWatchSyncService.ProgressOwner = owner(serverId)) {
        val queued = queueMark(serverId, itemId, watched = true, owner)
        if (autoRemoveWatchedDownloads()) scope.launch { autoRemove(buildGlobalKey(serverId, itemId), queued.profileId) }
    }

    suspend fun markAsUnwatched(serverId: ServerId, itemId: String, owner: OfflineWatchSyncService.ProgressOwner = owner(serverId)) {
        queueMark(serverId, itemId, watched = false, owner)
    }

    /**
     * Marks downloads watched or unwatched: a show or season of [items] stands for its downloaded episodes the mark
     * changes. Every mark is queued as the profile's that makes it, then sent while its server answers; whether the servers
     * took them all, what they didn't waits in the queue. Another profile taking over first marks nothing. Watched
     * downloads are removed, when the setting says so, by the downloads' own pass over them.
     */
    suspend fun markDownloads(items: List<MediaItem>, watched: Boolean): Boolean {
        val owners = items.mapNotNull { ServerId.tryParse(it.serverId) }.distinct().associateWith(::owner)
        val targets = items.flatMap { item ->
            val serverId = ServerId.tryParse(item.serverId) ?: return@flatMap emptyList()
            if (!item.isShow && !item.isSeason) return@flatMap listOf(serverId to item.id)
            downloads.downloadedEpisodes(owners.getValue(serverId).profileId, serverId, item.id)
                .filter { downloads.metadata(buildGlobalKey(serverId, it))?.isChangedBy(watched) != false }
                .map { serverId to it }
        }
        // The episodes' state was read from the active profile's downloads.
        if (!owners.values.all(syncService::isActive)) throw CancellationException("Another profile took over")
        return syncService.send(targets.map { (serverId, itemId) -> queueMark(serverId, itemId, watched, owners.getValue(serverId)) })
    }

    private suspend fun queueMark(serverId: ServerId, itemId: String, watched: Boolean, owner: OfflineWatchSyncService.ProgressOwner): QueuedOfflineWatchAction {
        val queued = if (watched) syncService.queueMarkWatched(serverId, itemId, owner) else syncService.queueMarkUnwatched(serverId, itemId, owner)
        emit(serverId, itemId, watched, queued)
        return queued
    }

    /** Through the downloaded metadata when there is one (with its parents), else a minimal event with none. */
    private suspend fun emit(serverId: ServerId, itemId: String, watched: Boolean, queued: QueuedOfflineWatchAction) {
        val patchId = WatchPatchId.offlineAction(queued.profileId, queued.rowId, queued.revision)
        val metadata = downloads.metadata(buildGlobalKey(serverId, itemId))
        if (metadata != null) {
            notifier.notifyWatched(metadata, isNowWatched = watched, cacheServerId = queued.clientScopeId, patchId = patchId)
            return
        }
        notifier.notify(
            WatchStateEvent(
                itemId = itemId,
                serverId = serverId,
                changeType = if (watched) WatchStateChangeType.WATCHED else WatchStateChangeType.UNWATCHED,
                parentChain = emptyList(),
                cacheServerId = queued.clientScopeId,
                isNowWatched = watched,
                patchId = patchId,
            ),
        )
    }

    private suspend fun autoRemove(globalKey: String, profileId: String?) {
        try {
            downloads.deleteWatchedDownload(globalKey, profileId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, e) { "failed to auto-delete locally watched download $globalKey" }
        }
    }

    private companion object {
        const val TAG = "OfflineWatchProvider"
    }
}

/** Whether a watched (else an unwatched) mark changes this title. */
internal fun MediaItem.isChangedBy(watched: Boolean): Boolean = if (watched) !isWatched else isWatched || isPartiallyWatched || hasActiveProgress
