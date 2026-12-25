package com.edde746.plezy.model

import kotlin.math.ceil

/**
 * When a server counts a played video as watched: each server family's own rule, so the app marks an item watched
 * (locally and on the trackers) exactly where its server does. The one decision every path shares (online progress,
 * player-app returns, offline queueing). An unknown or zero duration never counts.
 */
sealed interface WatchedRule {
    fun isWatched(positionMs: Long, durationMs: Long): Boolean

    /**
     * The lowest whole percentage of the duration from which the rule counts every position as watched, for a service
     * that takes one number, for a video of [durationMs] (0 when unknown). [isWatched] can count a position below it
     * (credits, the last second, a short video), never one above.
     */
    fun watchedPercent(durationMs: Long): Int

    /**
     * Plex: `LibraryVideoPlayedThreshold` ([thresholdPercent], reached inclusively) and `LibraryVideoPlayedAtBehaviour`
     * ([playedAt]), with the item's own credits markers ([credits]). Where [playedAt] needs a credits marker the item
     * doesn't have, the threshold applies, as on the server.
     */
    data class Plex(
        val thresholdPercent: Int = 90,
        val playedAt: PlayedAt = PlayedAt.EARLIEST,
        val credits: List<CreditsMarker> = emptyList(),
    ) : WatchedRule {
        override fun watchedPercent(durationMs: Long): Int {
            val marker = when (playedAt) {
                PlayedAt.FINAL_CREDITS -> credits.lastOrNull { it.isFinal }
                PlayedAt.FIRST_CREDITS -> credits.minByOrNull { it.startMs }
                else -> null
            } ?: return thresholdPercent
            // Only the marker counts: where it falls, or the whole video while the duration is unknown.
            if (durationMs <= 0) return 100
            return ceil(marker.startMs * 100.0 / durationMs).toInt().coerceIn(1, 100)
        }

        override fun isWatched(positionMs: Long, durationMs: Long): Boolean {
            if (durationMs <= 0) return false
            val threshold = durationMs * thresholdPercent / 100.0
            val first = credits.minOfOrNull { it.startMs }?.toDouble()
            val final = credits.lastOrNull { it.isFinal }?.startMs?.toDouble()
            val at = when (playedAt) {
                PlayedAt.THRESHOLD -> threshold
                PlayedAt.FINAL_CREDITS -> final ?: threshold
                PlayedAt.FIRST_CREDITS -> first ?: threshold
                PlayedAt.EARLIEST -> minOf(threshold, first ?: threshold)
            }
            return positionMs >= at
        }

        /** `LibraryVideoPlayedAtBehaviour`'s values. */
        enum class PlayedAt(val value: Int) {
            THRESHOLD(0),
            FINAL_CREDITS(1),
            FIRST_CREDITS(2),

            /** The earlier of the threshold and the first credits marker: the server's default. */
            EARLIEST(3),
            ;

            companion object {
                /** [value] as the server stores it; an unknown or missing one is the default. */
                fun of(value: Int?): PlayedAt = entries.firstOrNull { it.value == value } ?: EARLIEST
            }
        }
    }

    /**
     * Jellyfin and Emby: the server's `MinResumePct`, `MaxResumePct` and `MinResumeDurationSeconds`, applied as the
     * server applies them to each playback report. Below [minResumePct] nothing counts; past [maxResumePct] (strictly)
     * or within a second of the end the video is played, and so is one shorter than [minResumeDurationSeconds].
     */
    data class MediaBrowser(val minResumePct: Int, val maxResumePct: Int, val minResumeDurationSeconds: Int) : WatchedRule {
        /** Past [maxResumePct], strictly. */
        override fun watchedPercent(durationMs: Long): Int = maxResumePct + 1

        override fun isWatched(positionMs: Long, durationMs: Long): Boolean {
            if (positionMs <= 0 || durationMs <= 0) return false
            val percent = positionMs * 100.0 / durationMs
            if (percent < minResumePct) return false
            return percent > maxResumePct || positionMs >= durationMs - 1000 || durationMs < minResumeDurationSeconds * 1000L
        }

        /** The resume position the server keeps for a playback left at [positionMs]: none below [minResumePct] or once played. */
        fun resumePositionMs(positionMs: Long, durationMs: Long): Long {
            if (durationMs <= 0) return positionMs
            if (positionMs * 100.0 / durationMs < minResumePct || isWatched(positionMs, durationMs)) return 0
            return positionMs
        }

        companion object {
            /** Jellyfin's defaults (`ServerConfiguration`). */
            val JELLYFIN = MediaBrowser(minResumePct = 5, maxResumePct = 90, minResumeDurationSeconds = 300)

            /** Emby's defaults (each library's `LibraryOptions`). */
            val EMBY = MediaBrowser(minResumePct = 2, maxResumePct = 90, minResumeDurationSeconds = 120)
        }
    }
}

/** A credits marker of a Plex item: where it starts, and whether it is the final one (Plex's `final`). */
data class CreditsMarker(val startMs: Long, val isFinal: Boolean)
