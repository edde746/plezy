package com.edde746.plezy.presentation.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.DurationUnit

/**
 * Apple TV's continuous fast forward and rewind ([com.edde746.plezy.input.PlayerCommand.Scan]): a long press of the
 * remote's left or right, or another remote's fast forward or rewind, starts it at the first rate; while it runs a
 * press the same way takes the next rate and the other way the one before, and past the last or before the first it
 * ends, as the system player's does. Its rates are the system player's for its labels ([RATES]: 8× the playback is
 * labelled 1, 24× 2, 48× 3, 96× 4).
 *
 * The video stands paused while it runs, and every [Scrubber.SEEK_INTERVAL] [step] seeks it on by the rate's worth of
 * that interval, to the keyframe there, as a drag seeks along: mpv plays no faster than a few times and never backwards,
 * and a run of keyframes is how the system player's own scan looks. Reaching the start or the end ends it there
 * ([finished]); the store ends it too ([stop]) on Play, Pause, Select and Back, or any other seek.
 */
internal class RateScan(
    private val scope: CoroutineScope,
    private val step: (seconds: Double) -> Unit,
    private val finished: () -> Unit,
) {
    /** Where the scan has the video, in seconds; null when none runs. */
    var at: Double? = null
        private set

    var forward = true
        private set

    /** The rate's index in [RATES]. */
    var level = 0
        private set

    val active: Boolean get() = at != null

    private var job: Job? = null

    /** Starts a scan [forward] from [from] within [duration], at the first rate. */
    fun start(forward: Boolean, from: Double, duration: Double) {
        this.forward = forward
        level = 0
        at = from.coerceIn(0.0, duration)
        job = scope.launch { run(duration) }
    }

    /**
     * A press while the scan runs: the next rate the same way, the rate before the other way. False when that stepped
     * past either end of the rates: the scan is over, and the caller ends it ([stop]).
     */
    fun press(forward: Boolean): Boolean {
        level += if (forward == this.forward) 1 else -1
        return level in RATES.indices
    }

    private suspend fun run(duration: Double) {
        val seconds = Scrubber.SEEK_INTERVAL.toDouble(DurationUnit.SECONDS)
        while (true) {
            delay(Scrubber.SEEK_INTERVAL)
            val from = at ?: return
            val next = (from + (if (forward) 1 else -1) * RATES[level] * seconds).coerceIn(0.0, duration)
            at = next
            step(next)
            if (next <= 0.0 || next >= duration) {
                job = null
                return finished()
            }
        }
    }

    /** Ends the scan; where it had the video, null when none ran. */
    fun stop(): Double? {
        val last = at
        job?.cancel()
        job = null
        at = null
        level = 0
        return last
    }

    /** The label the system player shows beside the scan's arrow: none at the first rate, then 2, 3 and 4. */
    val label: String? get() = if (level == 0) null else (level + 1).toString()

    companion object {
        /** The system player's scan rates, for its labels 1 to 4. */
        val RATES = listOf(8.0, 24.0, 48.0, 96.0)
    }
}
