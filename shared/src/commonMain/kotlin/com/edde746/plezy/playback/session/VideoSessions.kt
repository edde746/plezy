package com.edde746.plezy.playback.session

import com.edde746.plezy.log.Log
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.joinAll

/** The video sessions that ended and still have last reports to send ([retire]). Call on the main thread. */
class VideoSessions {
    private val retirements = LinkedHashSet<Deferred<Unit>>()

    /** A session ended: [awaitRetirements] waits for its [retirement] until it completes, however it does. */
    fun retire(retirement: Deferred<Unit>) {
        retirements += retirement
        retirement.invokeOnCompletion { failure ->
            retirements -= retirement
            if (failure != null) Log.w(TAG, failure) { "a video session's retirement failed" }
        }
    }

    /** Waits for the sessions that ended: every pending retirement, however it ends. */
    suspend fun awaitRetirements() {
        retirements.toList().joinAll()
    }

    private companion object {
        const val TAG = "video-sessions"
    }
}
