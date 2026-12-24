package com.edde746.plezy.playback.session

import com.edde746.plezy.log.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * How one attempt's open ends, the one thing every startup waiter derives from: [firstFrame], true on its signal
 * and false (never an exception) once the open failed, was [abort]ed or ran out of [deadline].
 *
 * Signals count only from [onFileStarted] (the load of this attempt's file): what comes before is the previous file's.
 * A first frame settles it true, a failure ([onFailed]) false. The deadline counts from the file's start and starts
 * again on each start, the file loaded and every bit of read progress ([onProgress]), so a slow load that keeps moving
 * survives and one that stalls fails: [abort] with "no load progress for Ns", then [onDeadline], after the waiters have
 * settled.
 */
class OpenOutcome(
    private val scope: CoroutineScope,
    private val deadline: Duration? = DEADLINE,
    private val onDeadline: () -> Unit = {},
) {
    private val frame = CompletableDeferred<Boolean>()
    private var started = false
    private var timer: Job? = null

    val firstFrame: Deferred<Boolean> get() = frame

    /** The first frame came, or the open failed or was aborted. */
    val settled: Boolean get() = frame.isCompleted

    fun onFileStarted() {
        if (settled) return
        started = true
        restartDeadline()
    }

    /** The file loaded, or its load moved on. */
    fun onProgress() {
        if (started && !settled) restartDeadline()
    }

    fun onFirstFrame() {
        if (!started) return
        settle(true)
    }

    fun onFailed() {
        if (!started || settled) return
        settle(false)
    }

    /** Settles the open false; once settled, nothing changes it. */
    fun abort(reason: String) {
        if (settled) return
        Log.d(TAG) { "the open was aborted: $reason" }
        settle(false)
    }

    private fun restartDeadline() {
        val deadline = deadline ?: return
        timer?.cancel()
        timer = scope.launch {
            delay(deadline)
            timer = null
            abort("no load progress for ${deadline.inWholeSeconds}s")
            onDeadline()
        }
    }

    private fun settle(rendered: Boolean) {
        frame.complete(rendered)
        timer?.cancel()
        timer = null
    }

    companion object {
        /** How long an open may go without progress. */
        val DEADLINE: Duration = 30.seconds
        private const val TAG = "open"
    }
}
