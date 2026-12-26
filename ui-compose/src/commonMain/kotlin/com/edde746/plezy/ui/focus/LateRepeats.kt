package com.edde746.plezy.ui.focus

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEvent

/**
 * Where a held D-pad arrow's late repeats go: one that waited behind slow frames would move focus on after the key is
 * let go, so the window keeps it from the screen, and hands it only to the key handler of the element holding focus
 * that [takesLateRepeats] (a seek: its steps add up to one seek at the release, so a late step only makes it reach as
 * far as the hold went). Main thread.
 */
object LateRepeats {
    private var taker: ((KeyEvent) -> Boolean)? = null

    /** Hands the late repeat [event] to the taker, if one holds focus; true when it took it. */
    fun take(event: KeyEvent): Boolean = taker?.invoke(event) ?: false

    internal fun hold(take: (KeyEvent) -> Boolean) {
        taker = take
    }

    internal fun release(take: (KeyEvent) -> Boolean) {
        if (taker === take) taker = null
    }
}

/**
 * While focus is within this element, the window's late arrow repeats go to [take] ([LateRepeats]), which handles them as
 * it would on time, or leaves them, dropped.
 */
@Composable
fun Modifier.takesLateRepeats(take: (KeyEvent) -> Boolean): Modifier {
    val current by rememberUpdatedState(take)
    val taker: (KeyEvent) -> Boolean = remember { { current(it) } }
    DisposableEffect(taker) { onDispose { LateRepeats.release(taker) } }
    return onFocusChanged { if (it.hasFocus) LateRepeats.hold(taker) else LateRepeats.release(taker) }
}
