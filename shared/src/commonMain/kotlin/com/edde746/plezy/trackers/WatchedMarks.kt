package com.edde746.plezy.trackers

import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.model.MediaItem

/**
 * A watched or unwatched mark the user made by hand (or an offline replay, a player app's completion),
 * after the media server recorded it, or, with [onServer], another device did: a movie, an episode, a season or a show of
 * [backend]'s.
 *
 * @param episodes the episodes of a season or show the mark is about, when they were read before the server recorded it:
 *   those not watched yet. `null`: not known, so a season or show marked watched leaves history services alone.
 */
internal data class WatchedMark(
    val item: MediaItem,
    val backend: MediaBackend,
    val watched: Boolean,
    val episodes: List<MediaItem>? = null,
    val onServer: Boolean = false,
)

/** Where a video is: milliseconds; [durationMillis] is 0 while unknown. */
data class TrackedPosition(val positionMillis: Long, val durationMillis: Long)

/**
 * A video's life in one producer of playbacks (the player, a player app's hand-off), as the tracker coordinator
 * follows it. Called on the main thread in this order: started, then any number of playing changes and positions,
 * then stopped. Implementations return at once and never throw, so an observer can never disturb playback.
 */
interface TrackedPlayback {
    /**
     * [item] (a movie or an episode of [backend]'s) opened at [at] (the server's resume offset and the duration),
     * [playing] or paused. It counts as watched where [MediaBackend.watchedRule] says. A [live] item
     * is never reported.
     */
    fun onVideoStarted(item: MediaItem, backend: MediaBackend, at: TrackedPosition, playing: Boolean, live: Boolean)

    /** Playback started or stopped moving (paused, backgrounded, resumed). */
    fun onPlayingChanged(playing: Boolean, at: TrackedPosition)

    /** The position moved by at least a second, or jumped (a seek). */
    fun onPosition(at: TrackedPosition)

    /**
     * The video was left: the player closed, reloaded in place or rolled back its start, the next item is about to
     * start, or the video reached its end (then [at] is its duration).
     */
    fun onVideoStopped(at: TrackedPosition)
}
