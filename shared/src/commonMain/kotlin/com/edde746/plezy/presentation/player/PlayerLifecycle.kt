package com.edde746.plezy.presentation.player

import com.edde746.plezy.crash.Breadcrumb
import com.edde746.plezy.crash.CrashCapture
import com.edde746.plezy.input.PlayerCommand
import com.edde746.plezy.log.Log
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.playback.output.PlaybackOutput
import com.edde746.plezy.playback.session.PlayerSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * What the app leaving the foreground does to the video, by device ([of]): [pauses] it (phones, tablets, TVs, cars; a
 * desktop window plays on behind others), [tv] closes a video past its credits instead, holds its OS media controls
 * while away and keeps it paused on a return after longer than [PlayerLifecycle.SUSPEND_GRACE], and [suspends] (an
 * Android TV, whose decoders other apps share) gives the engine's decoders back after that grace.
 */
data class BackgroundPolicy(val pauses: Boolean, val tv: Boolean, val suspends: Boolean) {
    companion object {
        fun of(formFactor: FormFactor, appleTv: Boolean, automotive: Boolean): BackgroundPolicy = BackgroundPolicy(
            pauses = formFactor != FormFactor.DESKTOP || automotive,
            tv = formFactor == FormFactor.TV,
            suspends = formFactor == FormFactor.TV && !appleTv,
        )
    }
}

/**
 * One playback following the app as it leaves the foreground and comes back ([foreground]), a transition at a time,
 * in order:
 *
 * - Leaving (or opening with the app already away), where the [policy] pauses, unless the video stays in sight
 *   ([videoStaysInSight]: picture in picture or an external screen shows it): on a TV, an on-demand video past
 *   its credits ([PlayerSession.finishesIfClosed]) closes
 *   instead ([close], as Back closes it: it counts as watched, and the screen under the player is there on return).
 *   Otherwise a video that plays, or is about to, pauses, remembered until it plays again on the way back (a car's
 *   pause and stop both arrive; the first one's playing counts); the OS media controls go until then ([MediaControls.suspend]).
 *   Nothing starts the video by itself meanwhile ([holdsPlayback]): the session's playback gate pauses any start but,
 *   off a TV, one asked for from outside the app ([onAsked]). On an
 *   Android TV an on-demand video still in the background after [SUSPEND_GRACE] gives the engine's decoders back and
 *   ends its server session ([PlayerSession.suspendInBackground]), the display back in its own mode; while a reload or
 *   the first frame is on its way, it waits another grace. A video left playing because an external screen showed it
 *   gets the same decision again once that screen no longer does ([PlayerStore.videoOnExternalScreen]).
 * - Back: the grace ends, a suspended video opens again where it was ([PlayerSession.restoreAfterBackground]), the
 *   controls come back as they are now, and a video that played before plays again ([PlayerStore.resumeAfterBackground]:
 *   back by rewind-on-resume first). On a TV away longer than [SUSPEND_GRACE], on demand or live, it stays paused where
 *   it was; a room that plays on still catches it up.
 *
 * Main thread.
 */
internal class PlayerLifecycle(
    private val store: PlayerStore,
    private val session: PlayerSession,
    private val controls: MediaControls?,
    private val output: PlaybackOutput?,
    private val policy: BackgroundPolicy,
    private val videoStaysInSight: () -> Boolean,
    private val close: () -> Unit,
    foreground: StateFlow<Boolean>,
    private val scope: CoroutineScope,
    /** The wall clock, which counts on while the device sleeps; [delay] and the monotonic clock may not. */
    private val clock: Clock,
    /** A linked cast sender started the video with the app away. */
    startedBySender: Boolean = false,
) {
    /** Away with the video out of sight: whatever starts it is paused again at once, unless someone asked for it. */
    val holdsPlayback: Boolean
        get() = awaySince != null && !asked && !store.inPictureInPicture.value && !store.videoOnExternalScreen.value

    /** In the background since the leaving's decision ([onBackground]), until back. */
    private var left = false

    /** When the leaving paused the video, the first one's until back; null while it isn't away. */
    private var awaySince: Instant? = null
    private var wasPlaying = false

    /** Someone asked for it to play while away ([onAsked]). */
    private var asked = startedBySender && !policy.tv
    private var grace: Job? = null
    private var suspended = false

    init {
        controls?.onAsked = ::onAsked
        scope.launch {
            foreground.collect { inFront -> if (inFront) onForeground() else onBackground() }
        }
        scope.launch {
            store.videoOnExternalScreen.drop(1).collect { shows -> if (!shows && left && awaySince == null) onBackground() }
        }
    }

    private fun onBackground() {
        left = true
        if (!policy.pauses) return
        if (videoStaysInSight()) return breadcrumb("hidden", "skipped, the video stays in sight")
        if (policy.tv && !session.info.value.live && session.finishesIfClosed()) {
            breadcrumb("hidden", "closed past the credits")
            return close()
        }
        awaySince = awaySince ?: clock.now()
        if (asked) return breadcrumb("hidden", "skipped, a linked sender plays it here")
        wasPlaying = store.pauseForBackground() || wasPlaying
        controls?.suspend()
        if (policy.suspends && !session.info.value.live && !suspended) armGrace()
        breadcrumb("hidden", if (grace != null) "paused, suspend armed" else "paused")
    }

    /**
     * Someone asks for [command] on purpose from outside the app: a linked cast sender, or the OS media controls where
     * they are up. Away, off a TV, one that plays goes through until a pause or the return, which leaves the video as
     * it was last asked for.
     */
    fun onAsked(command: PlayerCommand) {
        if (awaySince == null || policy.tv) return
        val ui = store.state.value
        val info = session.info.value
        asked = when (command) {
            PlayerCommand.Play -> true
            PlayerCommand.Pause -> false
            PlayerCommand.TogglePause -> ui.paused
            PlayerCommand.NextEpisode if ui.episodes?.next == true || info.live && info.nextEpisode != null -> true
            // Past the first seconds Previous only goes back to the start, as it may where the episode before is still to be
            // looked up: that one then opens held, and plays on the return.
            PlayerCommand.PreviousEpisode if !info.mayHaveEarlier && ui.episodes?.let { it.previous && !it.previousRestarts } == true || info.live && info.hasPreviousEpisode -> true
            else -> return
        }
        wasPlaying = false
    }

    private fun armGrace() {
        grace?.cancel()
        grace = scope.launch {
            delay(SUSPEND_GRACE)
            grace = null
            if (!session.suspendInBackground()) return@launch armGrace()
            suspended = true
            output?.suspend()
            breadcrumb("hidden", "suspended")
        }
    }

    private suspend fun onForeground() {
        grace?.cancel()
        grace = null
        left = false
        asked = false
        val since = awaySince ?: return
        awaySince = null
        val staysPaused = policy.tv && clock.now() - since > SUSPEND_GRACE
        if (suspended) {
            suspended = false
            breadcrumb("resumed", "restoring the suspended video")
            session.restoreAfterBackground()
        }
        controls?.resume()
        val resume = wasPlaying && !staysPaused
        wasPlaying = false
        store.resumeAfterBackground(play = resume && session.info.value.failure == null)
        breadcrumb("resumed", if (resume) "playing again" else "complete")
    }

    private fun breadcrumb(state: String, action: String) {
        Log.d(TAG) { "player lifecycle $state: $action" }
        CrashCapture.breadcrumb(Breadcrumb("player.lifecycle", "Player lifecycle $state", mapOf("action" to action)))
    }

    internal companion object {
        private const val TAG = "PlayerLifecycle"

        /**
         * How long a paused video may sit in the background: past it an Android TV gives its decoders back, and a TV
         * doesn't play it again by itself.
         */
        val SUSPEND_GRACE: Duration = 30.seconds
    }
}
