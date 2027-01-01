package com.edde746.plezy.playback.queue

import com.edde746.plezy.jellyfin.JellyfinClient
import com.edde746.plezy.log.Log
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.LocalPlayQueue
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.model.SpecialsOrdering
import com.edde746.plezy.model.buildGlobalKey
import com.edde746.plezy.model.formatQueueItemSubtitle
import com.edde746.plezy.model.nextEpisodeSkippingSameFile
import com.edde746.plezy.model.previousEpisodeSkippingSameFile
import com.edde746.plezy.model.sortEpisodesByWatchOrder
import com.edde746.plezy.playback.session.QueueEntry
import com.edde746.plezy.plex.PlexClient
import com.edde746.plezy.plex.createShowPlayQueue
import com.edde746.plezy.servers.OnlineServers
import com.edde746.plezy.servers.PlaybackQueueState
import com.edde746.plezy.servers.PlaybackStateStore
import com.edde746.plezy.servers.QueueNavigationStatus
import kotlinx.coroutines.CancellationException

private const val TAG = "EpisodeQueue"

/**
 * The items before and after the playing one. [nextStatus] tells a confirmed end of the queue
 * ([QueueNavigationStatus.BOUNDARY]) from a lookup that failed and may be retried ([QueueNavigationStatus.FAILED]).
 */
data class AdjacentEpisodes(
    val next: MediaItem? = null,
    val previous: MediaItem? = null,
    val nextStatus: QueueNavigationStatus,
) {
    companion object {
        /** No queue applies: a standalone movie, live TV. */
        val UNAVAILABLE = AdjacentEpisodes(nextStatus = QueueNavigationStatus.UNAVAILABLE)

        /** The queue could not be built or read. */
        val FAILED = AdjacentEpisodes(nextStatus = QueueNavigationStatus.FAILED)
    }
}

/** How far into an item Previous restarts it instead of going to the item before. */
const val RESTART_BEFORE_PREVIOUS_SECONDS = 3.0

/** Previous at [positionSeconds] restarts the playing item (a movie too) rather than playing the item before it. */
fun shouldRestartBeforePreviousItem(positionSeconds: Double): Boolean = positionSeconds > RESTART_BEFORE_PREVIOUS_SECONDS

/**
 * The player's queue around the playing item, over the session-wide [playbackState]: what plays next and before, the
 * queue's entries for the queue sheet, and keeping the queue in step with what plays.
 *
 * A queue the item already belongs to (a playlist's, a collection's, a shuffled show's, one built here before) is
 * kept. Otherwise a Plex episode gets the show's server queue ([ensurePlexShowQueue]); failing that, with Specials last
 * on Plex, and for Jellyfin and Emby episodes, the series' episodes from
 * [com.edde746.plezy.backend.MediaBackend.fetchClientSideEpisodeQueue] become a local queue anchored at the episode, or
 * starting at it where the server's own client starts its queue there ([JellyfinClient.seriesQueueStartsAtEpisode]).
 * Series lists are cached for the last [SERIES_CACHE_CAPACITY] series, until the next player opens.
 */
class EpisodeQueue(
    private val playbackState: PlaybackStateStore,
    private val servers: OnlineServers,
) {
    /** Series' episodes by the series' global key. */
    private val seriesEpisodes = LinkedHashMap<String, List<MediaItem>>()
    private var primedKey: String? = null

    /** Whether the queue plays shuffled. */
    val shuffled: Boolean get() = playbackState.isShuffleActive

    /**
     * Makes sure a Plex episode plays in its show's server queue: an active queue holding [item] is kept with its
     * cursor moved to it; a stale one is cleared and Plex's queue for the episode created, the one Plex Web plays (from
     * the episode on, nothing before it), with 50-item windows. With [SpecialsOrdering.SPECIALS_LAST] no server queue is
     * made: Plex orders that queue by air date, a Special between the episodes it aired between, so [loadAdjacent]'s
     * local series queue keeps the Specials last. Other items, other backends and failures leave it to that local queue
     * too. Not for downloads played offline or live TV.
     */
    suspend fun ensurePlexShowQueue(item: MediaItem) {
        if (item.kind != MediaKind.EPISODE || item.backend != BackendKind.PLEX) return
        val showKey = item.grandparentId ?: return
        if (playbackState.isItemInActiveQueue(item)) {
            playbackState.setCurrentItem(item)
            return
        }
        if (playbackState.isQueueActive) playbackState.clearShuffle()
        val client = ServerId.tryParse(item.serverId)?.let(servers::client) as? PlexClient ?: return
        if (client.environment.specialsOrdering() == SpecialsOrdering.SPECIALS_LAST) return
        val queue = client.createShowPlayQueue(
            showRatingKey = showKey,
            startingEpisodeKey = item.id,
            librarySectionId = item.libraryId,
            librarySectionTitle = item.libraryTitle,
        )
        if (queue == null || queue.items.isNullOrEmpty()) {
            Log.w(TAG) { "No usable play queue for show $showKey; next and previous use the series' episodes" }
            return
        }
        playbackState.setPlayQueueWindowFetcher(client.playQueueWindows(item.libraryId, item.libraryTitle))
        playbackState.setPlaybackFromPlayQueue(queue, showKey)
    }

    /**
     * The items before and after [item] in the queue, building the series queue when none holds it. [playedPartId], the
     * part playing when known, skips the other episodes of a multi-episode file. [showPlay]: [item] plays as its show's
     * Play (its next episode), not on its own. Never throws: a failure is [AdjacentEpisodes.FAILED].
     */
    suspend fun loadAdjacent(item: MediaItem, playedPartId: String? = null, showPlay: Boolean = false): AdjacentEpisodes = try {
        when (ensureQueueHolds(item, showPlay)) {
            QueueHold.UNAVAILABLE -> AdjacentEpisodes.UNAVAILABLE
            QueueHold.FAILED -> AdjacentEpisodes.FAILED
            QueueHold.ACTIVE -> if (!playbackState.isQueueActive) {
                AdjacentEpisodes.FAILED
            } else {
                val next = playbackState.getNextEpisode(item.id, playedPartId)
                val previous = playbackState.getPreviousEpisode(item.id, playedPartId)
                AdjacentEpisodes(next.item, previous.item, next.status.orFailed())
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, e) { "Could not load adjacent items" }
        AdjacentEpisodes.FAILED
    }

    /**
     * The player opened [item]: the queue's cursor moves to it when the queue holds it; otherwise the queue is cleared
     * (continue watching, an episode opened directly), so next and previous don't walk a queue the item isn't in. The
     * series are read anew: one may have an episode more by now.
     */
    fun onPlayerOpened(item: MediaItem) {
        seriesEpisodes.clear()
        if (playbackState.isItemInActiveQueue(item)) playbackState.setCurrentItem(item) else playbackState.clearShuffle()
    }

    /** Whether [loadAdjacent] may find something before or after [item]: an episode, or an item the queue holds. */
    fun mayHaveAdjacent(item: MediaItem): Boolean = item.kind == MediaKind.EPISODE || playbackState.isItemInActiveQueue(item)

    /**
     * Whether [item]'s show has episodes besides it, for an episode with nothing before or after it in its queue: a queue
     * that starts at the episode played has neither at the show's last one. From the series' list where the queue was
     * built from it, else asked of the server; true when it can't say.
     */
    suspend fun showHasOthers(item: MediaItem): Boolean {
        val serverId = ServerId.tryParse(item.serverId)
        val seriesId = item.grandparentId
        if (serverId == null || seriesId == null) return false
        cachedSeries(buildGlobalKey(serverId, seriesId))?.let { return it.size > 1 }
        return try {
            val client = servers.client(serverId) ?: return true
            val page = client.fetchPlayableDescendantsPage(seriesId, start = 0, size = 2)
            page.totalCount != 1 || page.items.singleOrNull()?.id != item.id
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, e) { "Could not tell whether the show has other episodes" }
            true
        }
    }

    /**
     * Whether the show may have an episode before [item] that its queue, with none before it, leaves out: the queue is the
     * show's own, in order, and [item] isn't first among its episodes, where already read. Not Plex's queue by air date,
     * which holds the whole show. Asks no server.
     */
    fun mayHaveEarlier(item: MediaItem): Boolean {
        val serverId = ServerId.tryParse(item.serverId) ?: return false
        val seriesId = item.grandparentId ?: return false
        if (item.kind != MediaKind.EPISODE || playbackState.isShuffleActive || playbackState.shuffleContextKey != seriesId) return false
        if ((servers.client(serverId) as? PlexClient)?.environment?.specialsOrdering() == SpecialsOrdering.AIR_DATE) return false
        return cachedSeries(buildGlobalKey(serverId, seriesId))?.let { it.firstOrNull()?.id != item.id } ?: true
    }

    /**
     * The episode before [item] in its show's order ([playedPartId] as in [loadAdjacent]); null with none, or when the
     * show's episodes can't be read.
     */
    suspend fun earlierEpisode(item: MediaItem, playedPartId: String? = null): MediaItem? {
        val serverId = ServerId.tryParse(item.serverId) ?: return null
        val seriesId = item.grandparentId ?: return null
        val episodes = seriesOf(serverId, seriesId) ?: return null
        val index = episodes.indexOfFirst { it.id == item.id }
        return if (index < 0) null else previousEpisodeSkippingSameFile(episodes, index, playedPartId)
    }

    /** The player moved on to [item] (next, previous, a queue entry): the queue's cursor follows when it holds it. */
    fun onItemChanged(item: MediaItem) = playbackState.setCurrentItem(item)

    /**
     * The queue's entries for the queue sheet ([com.edde746.plezy.playback.session.SessionInfo.queue]): each one's
     * title, its series and code (`Show · S1E2`) or year, its thumbnail by [imageUrl] when it has one, the playing one
     * marked, and an unwatched episode marked as a spoiler when [hideSpoilers]. Keys are the queue's entry ids. Each
     * entry comes with its item, so a pick plays what the sheet showed even after the queue's state moved on.
     */
    fun entries(hideSpoilers: Boolean, imageUrl: (MediaItem) -> String?): List<Pair<QueueEntry, MediaItem>> {
        val state = playbackState.state.value
        return state.loadedItems.mapIndexedNotNull { index, item ->
            val id = state.entryId(index) ?: return@mapIndexedNotNull null
            QueueEntry(
                key = id.toString(),
                title = item.title.orEmpty(),
                subtitle = formatQueueItemSubtitle(item),
                imageUrl = item.thumbPath?.let { imageUrl(item) },
                current = id == state.currentPlayQueueItemId,
                spoiler = hideSpoilers && item.shouldHideSpoiler,
            ) to item
        }
    }

    /** Leaves the queue: standalone playback from here. */
    fun clear() = playbackState.clearShuffle()

    /**
     * Fetches [next]'s metadata once per item while the current one plays, so the server's answer is cached when the
     * next item opens. Best effort: a failure costs nothing.
     */
    suspend fun primeNext(next: MediaItem) {
        if (primedKey == next.globalKey) return
        val client = ServerId.tryParse(next.serverId)?.let(servers::client) ?: return
        primedKey = next.globalKey
        try {
            client.fetchItem(next.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG) { "Next item metadata prime failed: ${e.message}" }
        }
    }

    private enum class QueueHold { ACTIVE, UNAVAILABLE, FAILED }

    /**
     * Keeps a queue holding [item] or, for an episode, publishes its series' episodes anchored at it, or from it on
     * where the server's own client queues them so ([showPlay] as in [loadAdjacent]). A clone of the cursor's item (a
     * version or quality switch reloads a copy) keeps the queue too. A playlist's or collection's queue is never replaced
     * by a series queue.
     */
    private suspend fun ensureQueueHolds(item: MediaItem, showPlay: Boolean): QueueHold {
        if (playbackState.isItemInActiveQueue(item)) {
            playbackState.setCurrentItem(item)
            return QueueHold.ACTIVE
        }
        if (playbackState.isQueueActive && playbackState.currentQueueItem?.globalKey == item.globalKey) return QueueHold.ACTIVE
        val serverId = ServerId.tryParse(item.serverId)
        val seriesId = item.grandparentId
        if (serverId == null || item.kind != MediaKind.EPISODE || seriesId == null) {
            return if (playbackState.isQueueActive) QueueHold.FAILED else QueueHold.UNAVAILABLE
        }
        val activeKey = playbackState.shuffleContextKey
        if (playbackState.isQueueActive && activeKey != null && activeKey != seriesId) return QueueHold.FAILED
        val client = servers.client(serverId) ?: return QueueHold.FAILED
        val episodes = seriesOf(serverId, seriesId) ?: return QueueHold.FAILED
        val anchor = episodes.indexOfFirst { it.id == item.id }
        if (anchor < 0) return QueueHold.FAILED
        val fromEpisode = (client as? JellyfinClient)?.seriesQueueStartsAtEpisode(showPlay) == true
        val queue = if (fromEpisode) LocalPlayQueue(episodes.drop(anchor), 0) else LocalPlayQueue(episodes, anchor)
        playbackState.setPlaybackFromLocalQueue(queue, contextKey = seriesId)
        return QueueHold.ACTIVE
    }

    /** The series' episodes in playback order, read once until the next player opens; null when they can't be read. */
    private suspend fun seriesOf(serverId: ServerId, seriesId: String): List<MediaItem>? {
        val seriesKey = buildGlobalKey(serverId, seriesId)
        cachedSeries(seriesKey)?.let { return it }
        val fetched = try {
            servers.client(serverId)?.fetchClientSideEpisodeQueue(seriesId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, e) { "Could not fetch the series' episodes" }
            null
        }
        if (fetched.isNullOrEmpty()) return null
        cacheSeries(seriesKey, fetched)
        return fetched
    }

    private fun cachedSeries(seriesKey: String): List<MediaItem>? = seriesEpisodes.remove(seriesKey)?.also { seriesEpisodes[seriesKey] = it }

    private fun cacheSeries(seriesKey: String, episodes: List<MediaItem>) {
        seriesEpisodes.remove(seriesKey)
        seriesEpisodes[seriesKey] = episodes
        while (seriesEpisodes.size > SERIES_CACHE_CAPACITY) seriesEpisodes.remove(seriesEpisodes.keys.first())
    }

    /** A lookup with no queue to read after one was set up is a failure to retry, not a missing queue. */
    private fun QueueNavigationStatus.orFailed() = if (this == QueueNavigationStatus.UNAVAILABLE) QueueNavigationStatus.FAILED else this

    /** The queue id of the loaded entry at [index]: a client-side queue's synthetic id, else the server's. */
    private fun PlaybackQueueState.entryId(index: Int): Int? = syntheticIds.getOrNull(index) ?: loadedItems[index].playQueueItemId

    companion object {
        /** How many series' episode lists stay cached: enough for a few shows watched side by side. */
        const val SERIES_CACHE_CAPACITY = 5

        /**
         * Next and previous among [downloadedEpisodes], the downloads of [item]'s show, in watch order ([ordering] places
         * the specials), skipping the other episodes of the playing file.
         */
        fun offlineAdjacent(item: MediaItem, downloadedEpisodes: List<MediaItem>, ordering: SpecialsOrdering): AdjacentEpisodes {
            if (item.kind != MediaKind.EPISODE || item.seriesGlobalKey == null) return AdjacentEpisodes.UNAVAILABLE
            if (downloadedEpisodes.isEmpty()) return AdjacentEpisodes.FAILED
            val sorted = sortEpisodesByWatchOrder(downloadedEpisodes, ordering)
            val index = sorted.indexOfFirst { it.id == item.id }
            if (index == -1) return AdjacentEpisodes.FAILED
            val next = nextEpisodeSkippingSameFile(sorted, index)
            val previous = previousEpisodeSkippingSameFile(sorted, index)
            return AdjacentEpisodes(next, previous, next.status())
        }

        private fun MediaItem?.status() = if (this == null) QueueNavigationStatus.BOUNDARY else QueueNavigationStatus.FOUND
    }
}
