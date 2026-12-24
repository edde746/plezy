package com.edde746.plezy.format

import platform.Foundation.NSArgumentDomain
import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarIdentifierBuddhist
import platform.Foundation.NSUserDefaults
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LocalTodayTest {
    /** Thailand's devices count years from the Buddhist era; birth and air dates are Gregorian. */
    @Test
    fun todayIsAGregorianDateOnADeviceWithTheBuddhistCalendar() {
        val defaults = NSUserDefaults.standardUserDefaults
        val arguments = defaults.volatileDomainForName(NSArgumentDomain)
        defaults.setVolatileDomain(arguments + ("AppleLocale" to "th_TH@calendar=buddhist"), NSArgumentDomain)
        try {
            assertEquals(NSCalendarIdentifierBuddhist, NSCalendar.currentCalendar.calendarIdentifier)
            assertTrue(localToday().year in 2025..2200, "the year is ${localToday().year}")
        } finally {
            defaults.setVolatileDomain(arguments, NSArgumentDomain)
        }
    }
}
