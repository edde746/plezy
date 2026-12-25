package com.edde746.plezy.format

import com.edde746.plezy.model.MediaFilterUnit
import com.edde746.plezy.strings.T
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class DurationTextTest {
    @AfterTest
    fun resetLocale() {
        T.locale = "en"
    }

    @Test
    fun `durations read as abbreviated units from weeks down to minutes`() {
        assertEquals("2 h 15 min", formatDurationTextual(135.minutes, "en"))
        assertEquals("2 h", formatDurationTextual(2.hours, "en"))
        assertEquals("1 w 2 d", formatDurationTextual(9.days + 4.hours + 12.minutes, "en"))
        assertEquals("30 s", formatDurationTextual(30.seconds, "en"))
        assertEquals("0 s", formatDurationTextual(0.seconds, "en"))
        assertEquals("-1 h 5 min", formatDurationTextual(-65.minutes, "en"))
        assertEquals("1 h 24 min", formatDurationTextual(5_025_000L, "en"))
    }

    @Test
    fun `a duration filter shows its minutes in the interface language`() {
        assertEquals("min", MediaFilterUnit.DURATION.suffix)
        T.locale = "bg"
        assertEquals("мин", MediaFilterUnit.DURATION.suffix)
        T.locale = "tr"
        assertEquals("dk", MediaFilterUnit.DURATION.suffix)
    }

    @Test
    fun `a duration writes at most its two largest units from the first above zero`() {
        assertEquals("1 w 5 d", formatDurationTextual(12.days + 3.hours + 17.minutes, "en"))
        assertEquals("1 w", formatDurationTextual(7.days + 3.hours, "en"), "a unit at zero ends it: no hours after zero days")
        assertEquals("2 d 3 h", formatDurationTextual(2.days + 3.hours + 17.minutes, "en"))
        assertEquals("1 h 24 min", formatDurationTextual(84.minutes, "en"))
        assertEquals("45 min", formatDurationTextual(45.minutes, "en"))
        assertEquals("30 s", formatDurationTextual(30.seconds, "en"))
        assertEquals("-1 w 5 d", formatDurationTextual(-(12.days + 3.hours), "en"))
    }

    @Test
    fun `durations round to the nearest minute`() {
        assertEquals("2 min", formatDurationTextual(90.seconds, "en"))
        assertEquals("1 min", formatDurationTextual(89.seconds, "en"))
        assertEquals("45 min", formatDurationTextual(45.minutes + 29.seconds, "en"))
        assertEquals("1 h", formatDurationTextual(59.minutes + 45.seconds, "en"))
    }

    @Test
    fun `chinese durations use their scripts units`() {
        val duration = 1.hours + 2.minutes
        assertEquals("1 小时 2 分", formatDurationTextual(duration, "zh"))
        assertEquals("1 小時 2 分鐘", formatDurationTextual(duration, "zh-Hant"))
    }

    @Test
    fun `chinese regions pick their scripts units as the strings do`() {
        val duration = 1.hours + 2.minutes
        assertEquals("1 小時 2 分鐘", formatDurationTextual(duration, "zh-TW"))
        assertEquals("1 小時 2 分鐘", formatDurationTextual(duration, "zh-HK"))
        assertEquals("1 小时 2 分", formatDurationTextual(duration, "zh-CN"))
    }

    @Test
    fun `european portuguese writes the portuguese units`() {
        assertEquals("1 h 5 m", formatDurationTextual(65.minutes, "pt-PT"))
        assertEquals("2 sem 1 d", formatDurationTextual(15.days, "pt-AO"))
    }

    @Test
    fun `other languages write their own units`() {
        assertEquals("1 Std 5 Min", formatDurationTextual(65.minutes, "de"))
        assertEquals("2 нед 1 д", formatDurationTextual(15.days, "ru"))
        assertEquals("1 týd 2 d", formatDurationTextual(9.days, "cs"))
        assertEquals("1 t 5 min", formatDurationTextual(65.minutes, "da"))
    }

    @Test
    fun `cyrillic languages write cyrillic units`() {
        assertEquals("1 ч 24 мин", formatDurationTextual(84.minutes, "bg"))
        assertEquals("1 сағ 24 мин", formatDurationTextual(84.minutes, "kk"))
        assertEquals("1 ч 24 мин", formatDurationTextual(84.minutes, "ru"))
        assertEquals("30 с", formatDurationTextual(30.seconds, "ru"))
    }

    @Test
    fun `turkish hours and seconds differ`() {
        assertEquals("1 sa 5 dk", formatDurationTextual(65.minutes, "tr"))
        assertEquals("30 sn", formatDurationTextual(30.seconds, "tr"))
    }
}
