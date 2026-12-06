package com.edde746.plezy.servers

import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.log.Log
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.strings.T
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

enum class WatchMarkOutcome {
    /** Queued for the next sync; the offline queue emitted the event. */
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
     * so a refetch the first event starts can't find a copy still unmarked; the trackers hear of the title once. A
     * copy whose server has no client, or whose mark fails, stays as it is. [offline] overrides the app's offline state
     * (downloaded-content screens).
     */
    suspend fun setWatched(item: MediaItem, watched: Boolean, offline: Boolean? = null, copies: List<MediaItem> = emptyList()): WatchMarkOutcome {
        val serverId = ServerId.tryParse(item.serverId)
        val others = copies.filter { it.globalKey != item.globalKey }
        if ((offline ?: offlineMode.isOffline.value) && serverId != null) {
            for (copy in listOf(item) + others) {
                val copyServerId = ServerId.tryParse(copy.serverId) ?: continue
                if (watched) offlineWatch.markAsWatched(copyServerId, copy.id) else offlineWatch.markAsUnwatched(copyServerId, copy.id)
            }
            return WatchMarkOutcome.QUEUED_OFFLINE
        }
        if (serverId == null) return WatchMarkOutcome.SKIPPED
        val client = clients.client(serverId) ?: return WatchMarkOutcome.SKIPPED
        mark(client, item, watched)
        val marked = listOf(item to client) + others.mapNotNull { copy ->
            val copyClient = ServerId.tryParse(copy.serverId)?.let(clients::client) ?: return@mapNotNull null
            try {
                mark(copyClient, copy, watched)
                copy to copyClient
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, e) { "Marking the copy ${copy.globalKey} failed; it stays as it was" }
                null
            }
        }
        for ((copy, copyClient) in marked) {
            notifier.notifyWatched(copy, isNowWatched = watched, cacheServerId = copyClient.cacheServerId, serverAcknowledged = true)
        }
        scope.launch { trackers.mark(item, client, watched) }
        return WatchMarkOutcome.MARKED
    }

    private suspend fun mark(client: MediaBackend, item: MediaItem, watched: Boolean) {
        if (watched) client.markWatched(item) else client.markUnwatched(item)
    }

    /** Removes [item] from Continue Watching, watch state untouched. Throws when no client is bound for its server. */
    suspend fun removeFromContinueWatching(item: MediaItem) {
        val client = ServerId.tryParse(item.serverId)?.let(clients::client) ?: throw IllegalStateException(T.errors.noClientAvailable)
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
