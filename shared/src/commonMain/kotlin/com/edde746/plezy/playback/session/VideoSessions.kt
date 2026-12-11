package com.edde746.plezy.playback.session

import com.edde746.plezy.log.Log
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll

/**
 * The video playback of the app, one at a time: the session playing registers its [register] owner as it starts, and
 * what must stop video from outside the player (an automation's stop, a sign-out, the app quitting) goes through here.
 * A session that ends hands its retirement ([unregister]: its last reports and the engine's release) over, and every
 * stop waits for those too, failures included, which reach the caller and then are dropped.
 *
 * Registration belongs to an owner: a replaced session's late unregister leaves its successor registered. Music
 * playback stops before video starts through [com.edde746.plezy.music.PlaybackCoordinator.claimVideo]. Call on the
 * main thread.
 */
class VideoSessions {
    private var owner: Any? = null
    private var shutdown: (suspend () -> Unit)? = null
    private val retirements = LinkedHashSet<Deferred<Unit>>()

    /**
     * [owner] plays video from now on: [shutdown] stops it and waits for its last reports. Replaces any registration.
     */
    fun register(owner: Any, shutdown: suspend () -> Unit) {
        this.owner = owner
        this.shutdown = shutdown
    }

    /**
     * [owner] ended: its registration goes unless another owner registered since. [retirement] (its last reports, the
     * engine's release) is waited for by every stop until it completes, however it does.
     */
    fun unregister(owner: Any, retirement: Deferred<Unit>? = null) {
        if (this.owner === owner) {
            this.owner = null
            shutdown = null
        }
        if (retirement == null || !retirements.add(retirement)) return
        retirement.invokeOnCompletion { failure ->
            retirements -= retirement
            if (failure != null) Log.w(TAG, failure) { "a video session's retirement failed" }
        }
    }

    /** Stops the video and waits for its native stop, last report and every pending retirement. */
    suspend fun shutdownVideo() = coroutineScope {
        val waits = retirements.toList() + listOfNotNull(shutdown?.let { stop -> async { stop() } })
        waits.awaitAll()
        Unit
    }

    /** Waits for the sessions that ended: every pending retirement, however it ends. */
    suspend fun awaitRetirements() {
        retirements.toList().joinAll()
    }

    private companion object {
        const val TAG = "video-sessions"
    }
}
