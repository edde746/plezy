package com.edde746.plezy.playback.session

import com.edde746.plezy.model.ServerCapabilities

/** What failed a playback, as far as the engine or the session's watchdogs tell ([resolvePlaybackFailureAction]). */
enum class FailureCause {
    /** The audio device stopped taking audio. */
    AUDIO_OUTPUT,

    /**
     * mpv opened the stream but couldn't read its format or start decoding it, before its first frame
     * ([dev.edde746.mpv.engine.OpenFailureLog]).
     */
    STREAM_INIT,

    /** The open made no progress for its deadline ([OpenOutcome]). */
    OPEN_TIMED_OUT,

    /** The engine's error carried HTTP 404. */
    SERVER_HTTP_404,

    /** The engine's error carried HTTP 500 or 509: the server's transcode or bandwidth limit. */
    SERVER_HTTP_LIMIT,

    /** The server answered the open with 503 for the watchdog's whole patience ([Http503Watchdog]). */
    SERVER_HTTP_503,
}

/** What the player does about one playback error ([resolvePlaybackFailureAction]). */
enum class PlaybackFailureAction {
    /** HTTP 403: the server refuses this account or connection. */
    PLAYBACK_NOT_ALLOWED,

    /** HTTP 500 or 509: a bandwidth or transcode limit refused the session. */
    SERVER_LIMIT,

    /** HTTP 404: the server can't read the file behind the item. */
    MEDIA_UNREADABLE,

    /** HTTP 503 through the whole open. */
    SERVER_BUSY,

    /** The file couldn't be read or decoded before its first frame ([FailureCause.STREAM_INIT]). */
    UNPLAYABLE,

    /** The error as it is. */
    FATAL,
}

/**
 * What [cause] and the HTTP statuses latched on this open ([fatalHttpStatuses]: 403, 404, 500, 509 seen in the engine's
 * log) mean for an on-demand file. An audio output failure comes first: nothing about the stream helps a dead output.
 * 403 outranks the rest (until the server lets this account stream, what it says about the file is moot); 500 and 509
 * (Plex's "insufficient bandwidth" for a direct play) are the server's limit; 404 the file unreadable (a transcode that
 * played and then answers 404 lost its server session instead, and the session reopens it without asking here); the 503
 * watchdog's cause the server busy; a stream that never decoded [PlaybackFailureAction.UNPLAYABLE]. Everything else is
 * [PlaybackFailureAction.FATAL].
 */
fun resolvePlaybackFailureAction(cause: FailureCause?, fatalHttpStatuses: Set<Int>): PlaybackFailureAction = when {
    cause == FailureCause.AUDIO_OUTPUT -> PlaybackFailureAction.FATAL
    403 in fatalHttpStatuses -> PlaybackFailureAction.PLAYBACK_NOT_ALLOWED
    cause == FailureCause.SERVER_HTTP_LIMIT || 500 in fatalHttpStatuses || 509 in fatalHttpStatuses -> PlaybackFailureAction.SERVER_LIMIT
    cause == FailureCause.SERVER_HTTP_404 || 404 in fatalHttpStatuses -> PlaybackFailureAction.MEDIA_UNREADABLE
    cause == FailureCause.SERVER_HTTP_503 -> PlaybackFailureAction.SERVER_BUSY
    cause == FailureCause.STREAM_INIT -> PlaybackFailureAction.UNPLAYABLE
    else -> PlaybackFailureAction.FATAL
}

/**
 * Whether a failed open offers to play the item transcoded instead ([PlaybackFailureAction.SERVER_LIMIT] and
 * [PlaybackFailureAction.UNPLAYABLE]): an open that played the file directly ([directPlay]), on a server that
 * transcodes on request ([ServerCapabilities.forcedTranscode], [ServerCapabilities.videoTranscoding]), once per item
 * ([fallbackAlreadyUsed]). The failed request is never retried as it was; the offer asks for a transcode with direct
 * play withheld and no cap of ours, so the server picks what its limit admits and the player can decode.
 */
fun offersTranscode(capabilities: ServerCapabilities?, directPlay: Boolean, fallbackAlreadyUsed: Boolean): Boolean =
    capabilities != null && capabilities.forcedTranscode && capabilities.videoTranscoding && directPlay && !fallbackAlreadyUsed

/** The statuses an open latches from the engine's log for [resolvePlaybackFailureAction]. */
val FATAL_PLAYBACK_HTTP_STATUSES: Set<Int> = setOf(403, 404, 500, 509)
