package com.edde746.plezy.presentation.player

import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The timeline's played part moves on between reports only while there is a bar to move along. */
class PlayheadMotionTest {
    @Test
    fun `a playing video moves on only once its duration is known`() = playerTest {
        playing(position = 30.0, duration = 0.0)
        assertNull(timeline.motion, "the duration unknown")

        playing(position = 31.0, duration = 600.0)
        assertNotNull(timeline.motion, "the duration known")
    }
}
