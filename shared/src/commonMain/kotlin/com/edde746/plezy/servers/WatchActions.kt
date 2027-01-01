package com.edde746.plezy.servers

import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.backend.ServerUnavailableException
import com.edde746.plezy.log.Log
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.ServerId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

enum class WatchMarkOutcome {
    /** Queued for the next sync, all or some of it; the offline queue emitted the event. */
    QUEUED_OFFLINE,

    /** Marked on the server; the event emitted and the trackers told. */
    MARKED,

    /** Nothing to do: no server id, or no client bound for it. */
    SKIPPED,
}

/**
 * The user's watched and unwatched marks: offline ones go to the offline queue, online ones to the server, then the
 * single watch-state event and the trackers. Screens call this, never [MediaBackend.markWatched] directly; messages
 * and refreshes stay with the caller.
 */
class WatchActions(
    private val clients: WatchClients,
    private val offlineMode: OfflineModeSource,
    private val offlineWatch: OfflineWatchProvider,
    private val notifier: WatchStateNotifier,
    private val trackers: TrackerWatchMarks,
    private val scope: CoroutineScope,
) {
    /**
     * Marks [item] watched or unwatched, with its [copies]: the same title in another library or on another server,
     * which a Continue Watching row merged into one and so stands for. Every copy is marked before any event goes out,
     * so a refetch the first event starts can't find a copy still unmarked; the trackers hear of the title once. Each
     * mark shows before its server answers and goes again if that fails; a copy whose server has no client, or whose
     * mark fails, stays as it is. A show or season is marked whole; for what Downloads shows of it, [setDownloadsWatched].
     */
    suspend fun setWatched(item: MediaItem, watched: Boolean, copies: List<MediaItem> = emptyList()): WatchMarkOutcome {
        val serverId = ServerId.tryParse(item.serverId)
        val others = copies.filter { it.globalKey != item.globalKey }
        if (offlineMode.isOffline.value && serverId != null) {
            val owned = (listOf(item) + others).mapNotNull { copy -> ServerId.tryParse(copy.serverId)?.let { Triple(it, copy.id, offlineWatch.owner(it)) } }
            for ((copyServerId, id, owner) in owned) {
                if (watched) offlineWatch.markAsWatched(copyServerId, id, owner) else offlineWatch.markAsUnwatched(copyServerId, id, owner)
            }
            return WatchMarkOutcome.QUEUED_OFFLINE
        }
        if (serverId == null) return WatchMarkOutcome.SKIPPED
        val client = clients.client(serverId) ?: return WatchMarkOutcome.SKIPPED
        val targets = listOf(item to client) + others.mapNotNull { copy ->
            ServerId.tryParse(copy.serverId)?.let(clients::client)?.let { copy to it }
        }
        // The marks show at once; each server's answer settles its mark or takes it back.
        val shown = targets.map { (copy, copyClient) -> notifier.notifyPendingWatched(copy, watched, copyClient.cacheServerId) }
        val marked = BooleanArray(targets.size)
        val tellTrackers: suspend () -> Unit
        try {
            tellTrackers = trackers.prepare(item, client, watched)
            mark(client, item, watched)
            marked[0] = true
            for (i in 1 until targets.size) {
                val (copy, copyClient) = targets[i]
                try {
                    mark(copyClient, copy, watched)
                    marked[i] = true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, e) { "Marking the copy ${copy.globalKey} failed; it stays as it was" }
                }
            }
        } finally {
            for ((i, target) in targets.withIndex()) {
                val patchId = shown[i] ?: continue
                val (copy, copyClient) = target
                if (marked[i]) {
                    notifier.notifyWatched(copy, isNowWatched = watched, cacheServerId = copyClient.cacheServerId, serverAcknowledged = true, patchId = patchId)
                } else {
                    notifier.revert(patchId)
                }
            }
        }
        scope.launch { tellTrackers() }
        return WatchMarkOutcome.MARKED
    }

    /**
     * Marks [items] of Downloads: a show or season there is its downloaded episodes, so those alone are marked. Sent at
     * once while their servers answer, whatever the app's offline state; queued otherwise.
     */
    suspend fun setDownloadsWatched(items: List<MediaItem>, watched: Boolean): WatchMarkOutcome =
        if (offlineWatch.markDownloads(items, watched)) WatchMarkOutcome.MARKED else WatchMarkOutcome.QUEUED_OFFLINE

    private suspend fun mark(client: MediaBackend, item: MediaItem, watched: Boolean) {
        if (watched) client.markWatched(item) else client.markUnwatched(item)
    }

    /** Removes [item] from Continue Watching, watch state untouched. Throws [ServerUnavailableException] when no client is bound for its server. */
    suspend fun removeFromContinueWatching(item: MediaItem) {
        val client = ServerId.tryParse(item.serverId)?.let(clients::client) ?: throw ServerUnavailableException(item.serverId)
        client.removeFromContinueWatching(item)
        notifier.notifyRemovedFromContinueWatching(item)
    }
}

private const val TAG = "WatchActions"

/**
 * Settles a watched crossing the server never saw as one (offline replay, a player app, a same-file sibling): a
 * backend that doesn't mark on a stopped report gets the explicit [MediaBackend.markWatched] and an acknowledged
 * event; one that does gets no call and an unacknowledged event, since a report's success doesn't prove the mark.
 */
suspend fun MediaBackend.markWatchedFromPlaybackStop(item: MediaItem, notifier: WatchStateNotifier) {
    val explicitMark = !marksWatchedOnPlaybackStopped
    if (explicitMark) markWatched(item)
    notifier.notifyWatched(item, isNowWatched = true, cacheServerId = cacheServerId, serverAcknowledged = explicitMark)
}

/**
 * The local watched event for a crossing a live reporting session already gave the server (a report below the
 * threshold, then one past it), with no server call: an explicit mark on top records the watch twice, a second Trakt
 * scrobble on Jellyfin, a second play and inflated view count on Plex. Unacknowledged; keep the
 * returned id to promote it after a later explicit mark.
 */
fun MediaBackend.notifyWatchedFromPlaybackSession(item: MediaItem, notifier: WatchStateNotifier): WatchPatchId? =
    notifier.notifyWatched(item, isNowWatched = true, cacheServerId = cacheServerId, serverAcknowledged = false)
