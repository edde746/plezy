package com.edde746.plezy.presentation.player

import com.edde746.plezy.input.PlayerCommand
import java.util.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

/** The clock time a video ends at, on a device that moves to another time zone while it plays. */
class EndsAtTimeZoneTest {
    @Test
    fun `the end time follows a new time zone within a minute`() = playerTest {
        val before = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            playing(position = 100.0, duration = 600.0)
            assertEquals("20:08", timeline.finishClock)

            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"))
            clock.now += 60_000
            advance(60.seconds)
            position(160.0)
            dispatch(PlayerCommand.ShowControls)
            assertEquals("05:08", timeline.finishClock)
        } finally {
            TimeZone.setDefault(before)
        }
    }
}
