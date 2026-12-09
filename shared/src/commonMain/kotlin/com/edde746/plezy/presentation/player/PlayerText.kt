package com.edde746.plezy.presentation.player

import com.edde746.plezy.format.formatTimecode
import com.edde746.plezy.strings.T
import kotlin.math.abs

/** The player's number and time formatting, in the language `T` is set to. */
internal object PlayerText {
    /** [value] with [minFractionDigits] to [maxFractionDigits] decimals, in the current language's notation. */
    fun decimal(value: Double, minFractionDigits: Int = 0, maxFractionDigits: Int = 2): String =
        localizedDecimal(value, minFractionDigits, maxFractionDigits, T.locale)

    /** "Normal" at 1×, otherwise "1.5×". */
    fun speed(speed: Double): String =
        if (abs(speed - 1.0) < SPEED_EPSILON) T.player.speed.normal else T.player.speed.value(decimal(speed))

    /**
     * "0.3 s later", "1.25 s earlier", "0.0 s": which way a delay moves its track, in words, so it reads without knowing
     * what a sign means.
     */
    fun delay(seconds: Double): String {
        val magnitude = T.player.format.seconds(decimal(abs(seconds), 1, 2))
        return when {
            seconds >= DELAY_THRESHOLD -> T.player.format.later(magnitude)
            seconds <= -DELAY_THRESHOLD -> T.player.format.earlier(magnitude)
            else -> magnitude
        }
    }

    /**
     * "+1:20", "−0:30": a scrub preview's distance from where it started; "+0:00" within a second of it, which shows
     * only from a whole second ([offsetShown]). Timecodes count whole seconds.
     */
    fun offset(seconds: Double): String =
        if (offsetShown(seconds) && seconds < 0) T.player.format.negative(formatTimecode(-seconds)) else T.player.format.positive(formatTimecode(abs(seconds)))

    /**
     * Whether a scrub's offset of [seconds] shows: from a whole second. Within it the views keep its place unseen: a
     * bare "0:00" beside the preview's time would read as a second time, and the bubble keeps its width.
     */
    fun offsetShown(seconds: Double): Boolean = abs(seconds) >= 1.0

    /** "−49:29": the time left. */
    fun remaining(seconds: Double): String = T.player.remaining(formatTimecode(seconds))

    /** "80%". */
    fun volume(percent: Int): String = T.player.volume.level(decimal(percent.toDouble(), 0, 0))

    const val SPEED_EPSILON = 1e-6

    /** The least change of speed the speed toast tells: smaller ones are a rounding, not a new speed. */
    const val SPEED_TOAST_EPSILON = 0.005

    /** The least delay told as earlier or later: half a millisecond, below the two decimals shown. */
    private const val DELAY_THRESHOLD = 0.0005
}
