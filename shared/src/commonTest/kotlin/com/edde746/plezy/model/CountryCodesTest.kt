package com.edde746.plezy.model

import com.edde746.plezy.strings.T
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CountryCodesTest {
    @BeforeTest
    fun english() {
        T.locale = "en"
    }

    @AfterTest
    fun restore() {
        T.locale = "en"
    }

    @Test
    fun coversEveryAlpha2CodeWithShortNames() {
        assertEquals(249, COUNTRY_NAMES.size)
        assertEquals("United Kingdom", CountryCodes.getCountryName("GB"))
    }

    @Test
    fun countryNamesNormalizeTheCodeAndRejectOtherLengths() {
        assertEquals("United States", CountryCodes.getCountryName(" us "))
        assertNull(CountryCodes.getCountryName("USA"))
        assertNull(CountryCodes.getCountryName("SU"))
    }

    @Test
    fun displayNamesFallBackToTheNormalizedCode() {
        assertEquals("Japan", CountryCodes.getDisplayName("jp"))
        assertEquals("SU", CountryCodes.getDisplayName(" su"))
    }

    @Test
    fun displayNamesFollowTheInterfaceLanguage() {
        T.locale = "fr"
        assertEquals("Royaume-Uni", CountryCodes.getDisplayName("gb"))
        T.locale = "de"
        assertEquals("Vereinigte Staaten", CountryCodes.getDisplayName("US"))
        assertEquals("SU", CountryCodes.getDisplayName("su"))
    }

    @Test
    fun codesResolveFromOfficialShortAndColloquialNames() {
        assertEquals("US", CountryCodes.getCountryCode("United States of America"))
        assertEquals("US", CountryCodes.getCountryCode("america"))
        assertEquals("GB", CountryCodes.getCountryCode(" United Kingdom "))
        assertEquals("DE", CountryCodes.getCountryCode("de"))
        assertEquals("NL", CountryCodes.getCountryCode("Netherlands"))
        assertEquals("TR", CountryCodes.getCountryCode("Turkey"))
        assertNull(CountryCodes.getCountryCode("  "))
        assertNull(CountryCodes.getCountryCode("Atlantis"))
    }

    @Test
    fun normalizeCodeKeepsWhatItCannotResolve() {
        assertEquals("FR", CountryCodes.normalizeCode("France"))
        assertEquals("FR", CountryCodes.normalizeCode("fr"))
        assertEquals("SU", CountryCodes.normalizeCode(" su"))
        assertEquals("Czechoslovakia", CountryCodes.normalizeCode(" Czechoslovakia "))
        assertEquals("Czechoslovakia", CountryCodes.getDisplayName("Czechoslovakia"))
    }
}
