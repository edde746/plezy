package com.edde746.plezy.presentation.settings

import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.presentation.navigation.NavigationTabs
import com.edde746.plezy.presentation.settings.GeneralPage.Companion as General
import com.edde746.plezy.profiles.LocalProfile
import com.edde746.plezy.settings.AppSettings
import com.edde746.plezy.settings.StartupSection
import com.edde746.plezy.strings.InterfaceLocale
import com.edde746.plezy.strings.T
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Settings → General. */
class GeneralPageTest {
    @AfterTest
    fun restoreLocale() {
        InterfaceLocale.setChosen(null)
        InterfaceLocale.setSystemLanguages(listOf("en"))
    }

    /** A language picked is stored, and the page it was picked on (its title too) is in it at once. */
    @Test
    fun choosingALanguageStoresItAndThePageShowsInIt() = runTest {
        val fixture = settingsFixture()
        val page = fixture.page(SettingsPageId.GENERAL)
        runCurrent()
        val german = page.rowOf<SettingChoiceRow>(General.LANGUAGE).options.first { it.id == "de" }
        val english = page.store.state.value.title

        page.store.choose(General.LANGUAGE, german.id)
        runCurrent()
        assertEquals("de", fixture.data.deviceSettings.value(AppSettings.appLocale))
        assertEquals(german.label, page.rowOf<SettingChoiceRow>(General.LANGUAGE).valueLabel)
        assertEquals(T.settings.general, page.store.state.value.title, "the page's title stayed \"$english\"")
        assertTrue(T.settings.general != english, "German titles the page \"$english\" too")
    }

    @Test
    fun systemComesFirstThenEveryLanguageInItsOwnNameAndSystemIsMarkedWhileNoneWasChosen() = runTest {
        val page = settingsFixture().page(SettingsPageId.GENERAL)
        runCurrent()
        val row = page.rowOf<SettingChoiceRow>(General.LANGUAGE)
        assertEquals(
            listOf(
                T.settings.systemLanguage, "English", "Azərbaycanca", "Български", "Čeština", "Dansk", "Deutsch", "Español", "Français", "Magyar", "Italiano", "日本語",
                "Қазақша", "한국어", "Norsk bokmål", "Nederlands", "Polski", "Português (Brasil)", "Português (Portugal)", "Русский", "Svenska",
                "Türkçe", "Oʻzbekcha", "简体中文", "繁體中文",
            ),
            row.options.map { it.label },
        )
        assertEquals("zhHant", row.options.last().id)
        val system = row.options.first()
        assertEquals("English", system.subtitle, "the language the device's languages give")
        assertEquals(listOf(General.SYSTEM_LANGUAGE), row.options.filter { it.selected }.map { it.id })
        assertEquals(T.settings.systemLanguage, row.valueLabel)
    }

    /** English picked on a British device keeps British formats; System again clears the choice. */
    @Test
    fun pickingTheLanguageShownKeepsTheRegionAndSystemClearsTheChoice() = runTest {
        InterfaceLocale.setSystemLanguages(listOf("en-GB"))
        val fixture = settingsFixture()
        val page = fixture.page(SettingsPageId.GENERAL)
        runCurrent()

        page.store.choose(General.LANGUAGE, "en")
        runCurrent()
        assertEquals("en", fixture.data.deviceSettings.value(AppSettings.appLocale))
        assertEquals("en-GB", InterfaceLocale.tag.value)
        assertEquals(listOf("English"), page.rowOf<SettingChoiceRow>(General.LANGUAGE).options.filter { it.selected }.map { it.label })

        page.store.choose(General.LANGUAGE, "de")
        runCurrent()
        assertEquals("de-GB", InterfaceLocale.tag.value)
        page.store.choose(General.LANGUAGE, General.SYSTEM_LANGUAGE)
        runCurrent()
        assertNull(fixture.data.deviceSettings.value(AppSettings.appLocale))
        assertEquals("en-GB", InterfaceLocale.tag.value)
        assertEquals(listOf(General.SYSTEM_LANGUAGE), page.rowOf<SettingChoiceRow>(General.LANGUAGE).options.filter { it.selected }.map { it.id })
    }

    @Test
    fun aDeviceInARegionThatWritesEuropeanPortugueseShowsPortugalsPortugueseUnderSystem() = runTest {
        InterfaceLocale.setSystemLanguages(listOf("pt-AO"))
        val page = settingsFixture().page(SettingsPageId.GENERAL)
        runCurrent()
        val row = page.rowOf<SettingChoiceRow>(General.LANGUAGE)
        assertEquals("Português (Portugal)", row.options.first().subtitle)
        assertEquals(listOf(General.SYSTEM_LANGUAGE), row.options.filter { it.selected }.map { it.id })
    }

    @Test
    fun showsLanguageAndStartupAndHidesTheProfilePromptForOneProfile() = runTest {
        val session = FakeSettingsSession().apply { profiles.value = listOf(LocalProfile("p1", "Me", createdAt = 0)) }
        val page = settingsFixture(session = session).page(SettingsPageId.GENERAL)
        runCurrent()
        assertEquals(T.settings.language, page.row(General.LANGUAGE).title)
        assertEquals(T.settings.startupSection, page.row(General.STARTUP_SECTION).title)
        assertFalse(page.has(General.REQUIRE_PROFILE_SELECTION))
        // A desktop OS: the window group applies.
        assertTrue(page.has(General.START_IN_FULLSCREEN))
        assertTrue(page.has(General.FORCE_TV_MODE))

        session.profiles.value = session.profiles.value + LocalProfile("p2", "You", createdAt = 0)
        runCurrent()
        assertTrue(page.has(General.REQUIRE_PROFILE_SELECTION))
    }

    @Test
    fun phonesHaveNoWindowGroupAndAppleHasNoForceTv() = runTest {
        val android = settingsFixture(SettingsPlatform(os = "Android", formFactor = FormFactor.HANDHELD)).page(SettingsPageId.GENERAL)
        runCurrent()
        assertFalse(android.has(General.START_IN_FULLSCREEN))
        assertTrue(android.has(General.FORCE_TV_MODE))
        val iphone = settingsFixture(SettingsPlatform(os = "iOS", formFactor = FormFactor.HANDHELD, hasFileDialogs = false)).page(SettingsPageId.GENERAL)
        runCurrent()
        assertFalse(iphone.has(General.FORCE_TV_MODE))
    }

    @Test
    fun changesTheStoredStartupSection() = runTest {
        val fixture = settingsFixture()
        fixture.recordWrites(AppSettings.startupSection.key)
        val page = fixture.page(SettingsPageId.GENERAL)
        runCurrent()
        val libraries = NavigationTabs.startupOf(StartupSection.LIBRARIES).label
        assertTrue(libraries in page.rowOf<SettingChoiceRow>(General.STARTUP_SECTION).options.map { it.label })

        page.store.choose(General.STARTUP_SECTION, StartupSection.LIBRARIES.name)
        runCurrent()
        assertEquals(StartupSection.LIBRARIES, fixture.data.deviceSettings.value(AppSettings.startupSection))
        assertEquals(listOf("\"libraries\""), fixture.writes(AppSettings.startupSection.key))
        assertEquals(libraries, page.rowOf<SettingChoiceRow>(General.STARTUP_SECTION).valueLabel)
    }
}
