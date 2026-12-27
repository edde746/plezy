package com.edde746.plezy

import android.view.KeyEvent
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A held D-pad arrow's repeats that queued behind slow frames are dropped; the press, the release, timely repeats and
 * every other key pass.
 */
class LateRepeatTest {
    private val late = 1_000 + LATE_REPEAT_MS + 1

    @Test
    fun anArrowsRepeatThatWaitedPastTheLimitIsDropped() {
        for (arrow in listOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT)) {
            assertTrue(isLateRepeat(arrow, KeyEvent.ACTION_DOWN, repeatCount = 12, eventTime = 1_000, now = late))
        }
    }

    @Test
    fun aTimelyRepeatPasses() {
        assertFalse(isLateRepeat(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.ACTION_DOWN, repeatCount = 12, eventTime = 1_000, now = 1_000 + LATE_REPEAT_MS))
    }

    @Test
    fun thePressAndTheReleasePassHoweverLate() {
        assertFalse(isLateRepeat(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.ACTION_DOWN, repeatCount = 0, eventTime = 1_000, now = 5_000))
        assertFalse(isLateRepeat(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.ACTION_UP, repeatCount = 0, eventTime = 1_000, now = 5_000))
    }

    @Test
    fun otherKeysLateRepeatsPass() {
        for (key in listOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_DEL)) {
            assertFalse(isLateRepeat(key, KeyEvent.ACTION_DOWN, repeatCount = 1, eventTime = 1_000, now = late))
        }
    }
}
