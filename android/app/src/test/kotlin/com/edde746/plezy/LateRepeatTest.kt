package com.edde746.plezy

import android.view.KeyEvent
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A held key's repeats that queued behind slow frames are dropped; the press, the release and timely repeats pass. */
class LateRepeatTest {
    @Test
    fun aRepeatThatWaitedPastTheLimitIsDropped() {
        assertTrue(isLateRepeat(KeyEvent.ACTION_DOWN, repeatCount = 12, eventTime = 1_000, now = 1_000 + LATE_REPEAT_MS + 1))
    }

    @Test
    fun aTimelyRepeatPasses() {
        assertFalse(isLateRepeat(KeyEvent.ACTION_DOWN, repeatCount = 12, eventTime = 1_000, now = 1_000 + LATE_REPEAT_MS))
    }

    @Test
    fun thePressAndTheReleasePassHoweverLate() {
        assertFalse(isLateRepeat(KeyEvent.ACTION_DOWN, repeatCount = 0, eventTime = 1_000, now = 5_000))
        assertFalse(isLateRepeat(KeyEvent.ACTION_UP, repeatCount = 0, eventTime = 1_000, now = 5_000))
    }
}
