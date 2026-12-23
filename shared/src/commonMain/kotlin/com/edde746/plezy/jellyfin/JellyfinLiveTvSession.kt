package com.edde746.plezy.jellyfin

import com.edde746.plezy.backend.MediaServerTimeouts
import com.edde746.plezy.backend.TranscodeQualityPreset
import com.edde746.plezy.livetv.CaptureBuffer
import com.edde746.plezy.livetv.LiveProgramInfo
import com.edde746.plezy.livetv.LiveTimelineState
import com.edde746.plezy.livetv.LiveTimelineUpdate
import com.edde746.plezy.livetv.LiveTvBackgroundPolicy
import com.edde746.plezy.livetv.LiveTvPlaybackSession
import com.edde746.plezy.log.Log
import com.edde746.plezy.model.MediaSubtitleTrack
import com.edde746.plezy.plex.generateSessionIdentifier
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A tuned MediaBrowser channel: the one URL its negotiation settled on (direct play, direct stream or HLS transcode)
 * and `/Sessions/Playing*` heartbeats. No program, no time-shift, no server-side subtitle choice (there is no rebuild
 * of the URL to carry one). A TV app stops it in the background.
 */
internal class JellyfinLiveTvPlaybackSession(
    private val support: JellyfinLiveTvSupport,
    private val playback: JellyfinPlayback,
    private val channelKey: String,
    private val quality: TranscodeQualityPreset,
    private val resolution: LiveStreamResolution,
    /**
     * The early close of [resolution]'s live stream id: this session's own, once [recover] let the stream go, or the one
     * of the session it replaced, when the server opened the same id again. One that failed is sent again at the end.
     */
    private var earlyClose: Deferred<Boolean>? = null,
) : LiveTvPlaybackSession {
    private val tracker = JellyfinLiveSessionTracker(
        playback,
        playSessionId = resolution.playSessionId ?: generateSessionIdentifier(),
        mediaSourceId = resolution.mediaSourceId,
        liveStreamId = resolution.liveStreamId,
        playMethod = resolution.playMethod,
        closeStream = { awaitClose(support.closeLiveStreamLater(it)) },
    )

    override val program: LiveProgramInfo get() = LiveProgramInfo.NONE
    override val backgroundPolicy: LiveTvBackgroundPolicy get() = LiveTvBackgroundPolicy.STOP_AND_EXIT
    override val captureBuffer: CaptureBuffer? get() = null
    override val subtitleTracks: List<MediaSubtitleTrack> get() = emptyList()

    override suspend fun streamUrlAt(offsetSeconds: Long?, subtitleTrack: MediaSubtitleTrack?): String? =
        if (offsetSeconds == null && subtitleTrack == null) resolution.url else null

    /** Heartbeats are best effort and learn nothing: always null. */
    override suspend fun reportTimeline(state: LiveTimelineState, positionMs: Long, durationMs: Long): LiveTimelineUpdate? = support.core.onRequests {
        tracker.report(channelKey, state, positionMs.milliseconds, durationMs.milliseconds)
        if (state == LiveTimelineState.STOPPED) awaitClose(settleEarlyClose())
        null
    }

    override suspend fun discard() = support.core.onRequests {
        support.release(resolution)
        awaitClose(settleEarlyClose())
    }

    private fun settleEarlyClose(): Job? {
        val close = earlyClose ?: return null
        earlyClose = null
        return resolution.liveStreamId?.let { support.closeAgainIfFailed(it, close) }
    }

    /** The end of a session waits for its last [close], since the app may be quitting; not for a server that doesn't answer. */
    private suspend fun awaitClose(close: Job?) {
        withTimeoutOrNull(CLOSE_WAIT) { close?.join() }
    }

    /**
     * A transcode returns itself: reopening its HLS URL makes the server rebuild the job for the same play session. A
     * direct session asked to drop [directStream] renegotiates a forced transcode. The server may open that under the
     * same live stream id, and counts openings per id: this session's stream is closed first, and only once, so its
     * reports no longer name it (a stop report that does closes it too). A server that doesn't answer the close in
     * [CLOSE_WAIT] is asked for the transcode anyway. [directStreamAudio] has no lever beyond the transcode.
     */
    override suspend fun recover(directStream: Boolean, directStreamAudio: Boolean): LiveTvPlaybackSession? {
        if (resolution.playMethod == JellyfinLiveTvSupport.TRANSCODE || directStream) return this
        return support.onRequestsReleasingUntaken {
            val liveStreamId = resolution.liveStreamId
            // A recovery tried again (the tracker names no stream any more) closes only what the last one failed to.
            val closeNow = tracker.liveStreamId != null || earlyClose?.let { it.isCompleted && !it.await() } == true
            tracker.liveStreamId = null
            if (closeNow) earlyClose = liveStreamId?.let(support::closeLiveStreamLater)
            val close = earlyClose
            val answered = close == null || withTimeoutOrNull(CLOSE_WAIT) { close.await() } != null
            val replacement = try {
                val timeLimit = if (answered) MediaServerTimeouts.TUNE else MediaServerTimeouts.TUNE - CLOSE_WAIT
                support.resolveStream(channelKey, quality, forceTranscode = true, timeLimit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, e) { "Live TV transcode renegotiation failed" }
                null
            } ?: return@onRequestsReleasingUntaken null
            if (replacement.liveStreamId != liveStreamId) settleEarlyClose()
            // Null when this session was stopped meanwhile: the stop settled it.
            val unsettled = earlyClose
            earlyClose = null
            JellyfinLiveTvPlaybackSession(support, playback, channelKey, quality, replacement, unsettled)
        }
    }

    private companion object {
        const val TAG = "JellyfinLiveTvSession"

        /** How much of [MediaServerTimeouts.TUNE] a recovery spends waiting for the close, and the most the end of a session does. */
        val CLOSE_WAIT = 10.seconds
    }
}

/**
 * Orders one live session's `/Sessions/Playing*` reports: the first heartbeat starts the session, later ones report
 * progress, a stop ends it for good. A same-state heartbeat while the start is in flight is dropped; a stop waits for
 * the start in flight and drops queued progress. A stop before any start went through names no stream, since Jellyfin
 * would leave that open: it is closed on its own ([closeStream]). Failures are logged and dropped; a failed start is retried by the
 * next heartbeat.
 */
internal class JellyfinLiveSessionTracker(
    private val playback: JellyfinPlayback,
    private val playSessionId: String,
    private val mediaSourceId: String?,
    /** Null once the stream was closed on its own: no report names it from then on. */
    var liveStreamId: String?,
    private val playMethod: String?,
    private val closeStream: suspend (String) -> Unit,
) {
    private val mutex = Mutex()
    private var startState: LiveTimelineState? = null
    private var started = false
    private var stopRequested = false

    suspend fun report(itemId: String, state: LiveTimelineState, position: Duration, duration: Duration) {
        try {
            send(itemId, state, position, duration)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, e) { "Jellyfin live progress report failed" }
        }
    }

    private suspend fun send(itemId: String, state: LiveTimelineState, position: Duration, duration: Duration) {
        if (state == LiveTimelineState.STOPPED) {
            if (stopRequested) return
            stopRequested = true
            mutex.withLock {
                val unplayed = liveStreamId.takeUnless { started }
                try {
                    playback.reportPlaybackStopped(itemId, position, duration, playSessionId, liveStreamId.takeIf { started }, mediaSourceId)
                } finally {
                    unplayed?.let { closeStream(it) }
                }
            }
            return
        }
        if (stopRequested) return
        val pendingStart = startState
        if (pendingStart == null) {
            startState = state
            mutex.withLock {
                try {
                    playback.reportPlaybackStarted(itemId, position, duration, state == LiveTimelineState.PAUSED, playSessionId, playMethod, liveStreamId, mediaSourceId)
                } catch (e: Exception) {
                    startState = null
                    throw e
                }
                started = true
            }
            return
        }
        if (!started && pendingStart == state) return
        mutex.withLock {
            if (stopRequested || !started) return
            playback.reportPlaybackProgress(
                itemId, position, duration, isPaused = state == LiveTimelineState.PAUSED,
                playSessionId = playSessionId, playMethod = playMethod, liveStreamId = liveStreamId, mediaSourceId = mediaSourceId,
            )
        }
    }

    private companion object {
        const val TAG = "JellyfinLiveSession"
    }
}
