package com.edde746.plezy.ui.player

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.lifecycle.compose.LifecycleStartEffect
import com.edde746.plezy.format.clockTime
import com.edde746.plezy.presentation.player.TimelineState
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.components.use24HourClock
import com.edde746.plezy.ui.probe.layoutProbe
import com.edde746.plezy.ui.theme.PlezyColors
import com.edde746.plezy.ui.theme.contentDirection
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** The wall clock [PlayerClock] reads. */
internal val LocalWallClock = staticCompositionLocalOf<Clock> { Clock.System }

/**
 * The TV's time of day over the time the video ends ("20:58", "Ends at 21:43"), in the top bar's trailing corner, on
 * the title's and the episode line's lines. A [video] keeps the second line's height while it has no end time (it
 * still opens, its length is unknown, nothing remains), so the time of day stays on the title's line; live has none.
 * Harness names: `player.clock`, `player.endsAt`.
 */
@Composable
internal fun PlayerClock(timeline: StateFlow<TimelineState>, video: Boolean, modifier: Modifier = Modifier) {
    val typography = MaterialTheme.typography
    // The timeline changes with every report of the position, its end time hardly ever.
    var endsAt by remember(timeline) { mutableStateOf(timeline.value.endsAt) }
    LaunchedEffect(timeline) { timeline.collect { endsAt = it.endsAt } }
    Column(modifier, horizontalAlignment = Alignment.End) {
        ClockLine(timeOfDay(), typography.titleMedium, "player.clock")
        if (video) ClockLine(endsAt, typography.bodyMedium, "player.endsAt")
    }
}

/** One of [PlayerClock]'s lines: whole, on one line, its digits as wide as each other. */
@Composable
private fun ClockLine(text: String, style: TextStyle, probe: String) {
    Text(
        text,
        style = style.copy(fontFeatureSettings = "tnum").contentDirection(),
        color = PlezyColors.OnVideo,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier.layoutProbe(probe, reportsFocus = false),
    )
}

/**
 * The time of day on the platform's 12/24-hour clock, in its time zone, read as this comes on screen, as each minute
 * turns and as the app comes back in view: a delay stands still while the device sleeps, so it starts anew then.
 */
@Composable
private fun timeOfDay(): String {
    val clock = LocalWallClock.current
    val clock24 = use24HourClock()
    val scope = rememberCoroutineScope()
    var minute by remember(clock) { mutableLongStateOf(clock.now().toEpochMilliseconds() / MINUTE_MILLIS) }
    // By the lifecycle's own events: a stop and start without a frame between them recomposes nothing.
    LifecycleStartEffect(clock) {
        val ticking = scope.launch {
            while (true) {
                val millis = clock.now().toEpochMilliseconds()
                minute = millis / MINUTE_MILLIS
                delay((MINUTE_MILLIS - millis % MINUTE_MILLIS).milliseconds)
            }
        }
        onStopOrDispose { ticking.cancel() }
    }
    return remember(minute, clock24, T.locale) { clockTime(minute * 60, clock24) }
}

private const val MINUTE_MILLIS = 60_000L
