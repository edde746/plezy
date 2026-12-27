package com.edde746.plezy.presentation.player

import kotlinx.coroutines.CoroutineScope
import kotlin.math.ceil
import kotlin.math.min
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * Up next as a [PromptButton]. It comes up from a start point the store gives (the credits, or the countdown's length
 * before the end), plain; with auto-play on it counts the profile's last seconds before the end down to the next
 * episode, so the credits play out. Any input while it counts, or while the skip button counts down to the next
 * episode in its place ([interrupt]), cancels the auto-play for the rest of the file: the countdown stops, the plain
 * button stays, and from then on it comes up plain. Dismissing it ([dismiss]) cancels the auto-play too: it hides, and
 * at the end it comes back plain, for the viewer to start the next episode or not. Once played ([finish]) it stays
 * quiet until the position is back before the start point: a seek back, or the next file ([reset]).
 *
 * [onTimer] runs when the show window closes and [onStep] at each wake-up of the countdown's ticker; the store publishes
 * from both.
 */
internal class UpNextPrompt(scope: CoroutineScope, timeSource: TimeSource, onTimer: () -> Unit, onStep: () -> Unit) {
    private val button = PromptButton(scope, timeSource, SHOW_SECONDS.seconds, STEP_MILLIS.milliseconds, onTimer, onStep)
    private var phase = Phase.ARMED

    /** The viewer stopped its countdown or dismissed it in this file: no auto-play of the next episode. */
    private var cancelled = false

    /** It shows again for a next episode that failed to start ([offerAgain]): the end doesn't play it at once. */
    var retrying = false
        private set

    /**
     * Shows again at the end for a next episode that failed to start: counting [countdownSeconds] down to try again,
     * or plain (null) for the viewer to try.
     */
    fun offerAgain(countdownSeconds: Int?) {
        retrying = true
        cancelled = false
        phase = Phase.SHOWN
        button.show(countdownSeconds?.seconds)
    }

    /** It came up, though it may be out of sight ([visible]). */
    val shown: Boolean get() = phase == Phase.SHOWN

    /** It counts down to the next episode. */
    val counting: Boolean get() = shown && button.counting

    /** The countdown's fill, 0 → 1, while [counting]. */
    val progress: Float? get() = button.progress

    /** The countdown's whole seconds left, while [counting]. */
    val secondsLeft: Int? get() = button.secondsLeft

    /** It shows: [shown], while it counts down, in its first seconds or with [controlsVisible]. */
    fun visible(controlsVisible: Boolean): Boolean = shown && button.visible(controlsVisible)

    /**
     * Follows the playback. [start] is where it comes up, null where it shouldn't (no next episode, nothing to start
     * from); [countdownSeconds] how long before the end it counts down, null for not at all (auto-play of the next
     * episode is off).
     * While [held], it waits: the skip button counts down to the next episode instead. Returns true when the next
     * episode should play at once: the file ended during the countdown, or with a countdown of 0.
     */
    fun follow(position: Double, duration: Double, eof: Boolean, start: Double?, countdownSeconds: Int?, held: Boolean): Boolean {
        if (retrying) return false
        if (start == null || duration <= 0) {
            if (shown) arm()
            return false
        }
        val countdown = countdownSeconds?.takeIf { !cancelled && (eof || position >= duration - it) }
        // The countdown's start reached, or auto-play turned on or off, while it shows: it comes up again as it now should.
        if (shown && button.counting != (countdown != null)) arm()
        if (!eof && position < start) {
            arm()
        } else if (phase == Phase.ARMED && !held) {
            phase = Phase.SHOWN
            if (countdown != null && countdown <= 0) return true
            // Started late (a seek into the last seconds): no longer than what is left to play.
            val seconds = countdown?.let { min(it, ceil(duration - position).toInt()).coerceAtLeast(1) }
            button.show(seconds?.seconds)
        } else if (phase == Phase.DONE && cancelled && eof) {
            // Dismissed: the end stops on the plain button, never on nothing.
            phase = Phase.SHOWN
            button.show(null)
        }
        return counting && eof
    }

    /**
     * Keeps the countdown's ticker running exactly while counting and [playing]: the video's own time at [speed], a
     * retry's in real time.
     */
    fun tickWhile(playing: Boolean, speed: Double) = button.tickWhile(playing, if (retrying) 1.0 else speed)

    /**
     * At a wake-up of the countdown's ticker; true when a retry's ran out and the next episode should play now. Before
     * the end only the end itself plays it ([follow]): the countdown never cuts the video short.
     */
    fun step(): Boolean = retrying && button.step()

    /** The viewer did something on the player: no auto-play of the next episode for the rest of the file. */
    fun interrupt() {
        cancelled = true
        button.interrupt()
    }

    /** The viewer dismissed it: hidden, and no auto-play of the next episode for the rest of the file. */
    fun dismiss() {
        cancelled = true
        phase = Phase.DONE
        retrying = false
        button.hide()
    }

    /** The next episode is playing, or the sleep timer stopped the video at its end. */
    fun finish() {
        phase = Phase.DONE
        retrying = false
        button.hide()
    }

    /** A new file: nothing about the last one carries over. */
    fun reset() {
        cancelled = false
        retrying = false
        arm()
    }

    private fun arm() {
        phase = Phase.ARMED
        button.hide()
    }

    private enum class Phase { ARMED, SHOWN, DONE }

    private companion object {
        /** How long the button shows by itself as it comes up plain, or after its countdown stopped. */
        const val SHOW_SECONDS = 8

        /** How often the countdown's fill moves on. */
        const val STEP_MILLIS = 100
    }
}
