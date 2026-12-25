package com.edde746.plezy.servers

import com.edde746.plezy.model.MediaItem

/**
 * A watch-state overlay patch: a watched flag to force ([isWatched] null: leave it) and a resume offset to set
 * ([hasViewOffsetMs]; the offset itself may be null).
 */
data class WatchStateSnapshot(val isWatched: Boolean? = null, val hasViewOffsetMs: Boolean = false, val viewOffsetMs: Long? = null) {
    val isEmpty: Boolean get() = isWatched == null && !hasViewOffsetMs

    /**
     * [item] with this patch applied; a container's leaf counts follow the watched flag. [item] itself when it says so
     * already, so what was made of it can be kept.
     */
    fun apply(item: MediaItem): MediaItem {
        var updated = item
        if (isWatched != null) updated = updated.withWatchedFlag(isWatched)
        if (hasViewOffsetMs) updated = updated.copy(viewOffsetMs = viewOffsetMs)
        val same = updated.viewCount == item.viewCount && updated.viewedLeafCount == item.viewedLeafCount && updated.viewOffsetMs == item.viewOffsetMs
        return if (same) item else updated
    }

    companion object {
        private val WATCHED = WatchStateSnapshot(isWatched = true, hasViewOffsetMs = true, viewOffsetMs = 0)
        private val UNWATCHED = WatchStateSnapshot(isWatched = false, hasViewOffsetMs = true, viewOffsetMs = 0)
        private val NONE = WatchStateSnapshot()

        /**
         * The patch an event makes. Marks clear the resume offset; progress past the threshold is a watched mark, below
         * it only moves the offset. A Continue Watching removal patches nothing.
         */
        fun fromEvent(event: WatchStateEvent): WatchStateSnapshot = when (event.changeType) {
            WatchStateChangeType.WATCHED -> WATCHED
            WatchStateChangeType.UNWATCHED -> UNWATCHED
            WatchStateChangeType.PROGRESS_UPDATE ->
                if (event.isNowWatched == true) WATCHED else WatchStateSnapshot(hasViewOffsetMs = event.viewOffset != null, viewOffsetMs = event.viewOffset)
            WatchStateChangeType.REMOVED_FROM_CONTINUE_WATCHING -> NONE
        }

        /**
         * The patch an item's queued offline actions make: the newest action decides, as [fromEvent] reads events. A
         * position leaves the watched flag as the actions before it made it: a finished item, partly played again.
         */
        fun fromActions(actions: Iterable<OfflineWatchAction>): WatchStateSnapshot {
            val newestFirst = actions.sortedByDescending { it.updatedAt }
            val latest = newestFirst.firstOrNull() ?: return NONE
            val watched = newestFirst.firstNotNullOfOrNull { action ->
                when (action.type) {
                    OfflineWatchActionType.WATCHED -> true
                    OfflineWatchActionType.UNWATCHED -> false
                    OfflineWatchActionType.PROGRESS -> if (action.shouldMarkWatched) true else null
                }
            }
            if (latest.type != OfflineWatchActionType.PROGRESS || latest.shouldMarkWatched) return if (watched == true) WATCHED else UNWATCHED
            return WatchStateSnapshot(watched, hasViewOffsetMs = latest.viewOffsetMs != null, viewOffsetMs = latest.viewOffsetMs)
        }
    }
}
