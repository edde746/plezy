package com.edde746.plezy.presentation.settings

import com.edde746.plezy.playback.TestFonts
import com.edde746.plezy.playback.testFontsDirectory
import com.edde746.plezy.settings.AppSettings
import com.edde746.plezy.strings.T
import dev.edde746.mpv.engine.ImportedSubtitleFonts
import dev.edde746.mpv.engine.SubtitleFonts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import com.edde746.plezy.presentation.settings.SubtitleFontPage as Font
import com.edde746.plezy.presentation.settings.SubtitleStylingPage as Styling

/** The system's [system] families; fonts imported into a folder of the test's own, or none ([importing] false: a TV). */
private class FakeSubtitleFonts(var system: List<String>, override val imported: ImportedSubtitleFonts?) : SubtitleFonts {
    override suspend fun systemFamilies() = system
}

class SubtitleFontPageTest {
    private fun fonts(system: List<String> = listOf("Arial", "Georgia"), importing: Boolean = true) =
        FakeSubtitleFonts(system, if (importing) ImportedSubtitleFonts(testFontsDirectory()) else null)

    private suspend fun TestScope.fontPage(fonts: FakeSubtitleFonts): Pair<SettingsFixture, SettingsFixture.Page> {
        val fixture = settingsFixture(SettingsPlatform(subtitleFonts = fonts))
        return fixture to fixture.page(SettingsPageId.SUBTITLE_FONT).also { settle(it) }
    }

    /**
     * Runs the page until it is quiet: the imported fonts read and write their files on `Dispatchers.IO` (mpv-engine's
     * [ImportedSubtitleFonts] takes no test dispatcher), so the page settles in real time, a few milliseconds.
     */
    private suspend fun TestScope.settle(page: SettingsFixture.Page) {
        var last: Any? = null
        var quiet = 0
        repeat(5_000) {
            runCurrent()
            val now = Triple(page.state, page.events.size, page.messages.size)
            if (now == last) {
                if (++quiet == QUIET_POLLS) return
            } else {
                quiet = 0
                last = now
            }
            withContext(Dispatchers.Default) { delay(1) }
        }
    }

    private fun SettingsFixture.Page.selected() = state.groups.flatMap { it.rows }.filterIsInstance<SettingOptionRow>().filter { it.selected }.map { it.id }

    @Test
    fun theDefaultComesFirstThenTheImportedFontsWithAddThenTheSystemsFamilies() = runTest {
        val (_, page) = fontPage(fonts())
        assertEquals(listOf("default", "imported", "system"), page.state.groups.map { it.id })
        assertEquals(listOf(Font.DEFAULT, Font.ADD, Font.SYSTEM + "Arial", Font.SYSTEM + "Georgia"), page.ids)
        assertEquals(listOf(Font.DEFAULT), page.selected(), "the app's own font while none is stored")
        assertEquals(T.subtitlingStyling.fontFootnote, page.state.groups.first().footer)
        page.store.activate(Font.ADD)
        assertEquals(SettingsEvent.OpenFontFile, page.events.last())
    }

    @Test
    fun aPickIsStoredAndDefaultClearsIt() = runTest {
        val (fixture, page) = fontPage(fonts())
        page.store.activate(Font.SYSTEM + "Georgia")
        settle(page)
        assertEquals("Georgia", fixture.data.deviceSettings.value(AppSettings.subtitleFont))
        assertEquals(listOf(Font.SYSTEM + "Georgia"), page.selected())
        page.store.activate(Font.DEFAULT)
        settle(page)
        assertNull(fixture.data.deviceSettings.value(AppSettings.subtitleFont))
        assertEquals(listOf(Font.DEFAULT), page.selected())
    }

    @Test
    fun anImportedFontIsListedOnceByFamilyAndChosen() = runTest {
        val (fixture, page) = fontPage(fonts())
        page.store.imported(TestFonts.font("Inter"))
        settle(page)
        page.store.imported(TestFonts.font("Inter", "Inter Bold"))
        settle(page)
        assertEquals("Inter", fixture.data.deviceSettings.value(AppSettings.subtitleFont))
        val row = page.rowOf<SettingOptionRow>(Font.IMPORTED + "Inter")
        assertEquals("Inter Bold, Inter Regular", row.subtitle)
        assertEquals(T.subtitlingStyling.removeFont("Inter"), row.removeLabel)
        assertEquals(listOf(Font.IMPORTED + "Inter", Font.ADD), page.state.groups.single { it.id == "imported" }.rows.map { it.id })
        assertEquals(listOf(Font.IMPORTED + "Inter"), page.selected())
        assertEquals(null, page.rowOf<SettingOptionRow>(Font.SYSTEM + "Arial").removeLabel, "a system font can't be deleted")
    }

    @Test
    fun aFileThatIsntAFontIsRefusedAndTheChoiceStays() = runTest {
        val (fixture, page) = fontPage(fonts())
        page.store.activate(Font.SYSTEM + "Arial")
        settle(page)
        page.store.imported("{\"settings\": 1}".encodeToByteArray())
        settle(page)
        assertEquals(SettingsEvent.Message(T.subtitlingStyling.notAFont, error = true), page.messages.last())
        assertEquals("Arial", fixture.data.deviceSettings.value(AppSettings.subtitleFont))
        page.store.imported(null)
        settle(page)
        assertEquals(1, page.messages.size, "a cancelled picker says nothing")
    }

    @Test
    fun deletingTheChosenFontAsksFirstThenGoesBackToTheDefault() = runTest {
        val (fixture, page) = fontPage(fonts())
        page.store.imported(TestFonts.font("Inter"))
        settle(page)
        page.store.remove(Font.IMPORTED + "Inter")
        val ask = page.events.last() as SettingsEvent.Confirm
        assertEquals(T.subtitlingStyling.removeFontMessage("Inter"), ask.message)
        assertTrue(ask.destructive)
        assertTrue(page.has(Font.IMPORTED + "Inter"), "nothing deleted before the answer")
        page.store.confirm(ask.id)
        settle(page)
        assertFalse(page.has(Font.IMPORTED + "Inter"))
        assertNull(fixture.data.deviceSettings.value(AppSettings.subtitleFont))
    }

    @Test
    fun aSecondConfirmOrAPressOnTheDeletedFontDoesNothing() = runTest {
        val (fixture, page) = fontPage(fonts())
        page.store.imported(TestFonts.font("Inter"))
        settle(page)
        page.store.remove(Font.IMPORTED + "Inter")
        val ask = page.events.last() as SettingsEvent.Confirm
        page.store.confirm(ask.id)
        settle(page)
        val events = page.events.size

        page.store.confirm(ask.id)
        page.store.activate(Font.IMPORTED + "Inter")
        page.store.remove(Font.IMPORTED + "Inter")
        settle(page)

        assertEquals(events, page.events.size)
        assertFalse(page.has(Font.IMPORTED + "Inter"))
        assertNull(fixture.data.deviceSettings.value(AppSettings.subtitleFont))
        fixture.checkFailures()
    }

    @Test
    fun deletingAnotherFontKeepsTheChoice() = runTest {
        val (fixture, page) = fontPage(fonts())
        page.store.imported(TestFonts.font("Inter"))
        settle(page)
        page.store.activate(Font.SYSTEM + "Georgia")
        settle(page)
        page.store.remove(Font.IMPORTED + "Inter")
        page.store.confirm((page.events.last() as SettingsEvent.Confirm).id)
        settle(page)
        assertEquals("Georgia", fixture.data.deviceSettings.value(AppSettings.subtitleFont))
    }

    @Test
    fun aTvListsTheSystemsFontsAloneWithNoAdd() = runTest {
        val (_, page) = fontPage(fonts(importing = false))
        assertEquals(listOf("default", "system"), page.state.groups.map { it.id })
        assertFalse(page.has(Font.ADD))
    }

    @Test
    fun aStoredFamilyNoLongerOnTheDeviceShowsAsMissing() = runTest {
        val fonts = fonts()
        val (fixture, page) = fontPage(fonts)
        page.store.activate(Font.SYSTEM + "Georgia")
        settle(page)
        fonts.system = listOf("Arial")
        page.store.resumed()
        settle(page)
        val missing = page.rowOf<SettingOptionRow>(Font.MISSING)
        assertEquals("Georgia", missing.title)
        assertEquals(T.subtitlingStyling.fontMissing, missing.subtitle)
        assertEquals(listOf(Font.MISSING), page.selected())
        assertEquals("Georgia", fixture.data.deviceSettings.value(AppSettings.subtitleFont))
    }

    @Test
    fun subtitleStylingsFontRowShowsTheChoiceAndOpensTheFontPage() = runTest {
        val fixture = settingsFixture(SettingsPlatform(subtitleFonts = fonts()))
        val page = fixture.page(SettingsPageId.SUBTITLE_STYLING)
        assertEquals(T.subtitlingStyling.fontDefault, page.rowOf<SettingLinkRow>(Styling.FONT).valueLabel)
        fixture.data.deviceSettings.set(AppSettings.subtitleFont, "Georgia")
        runCurrent()
        assertEquals("Georgia", page.rowOf<SettingLinkRow>(Styling.FONT).valueLabel)
        fixture.data.deviceSettings.set(AppSettings.subtitleFont, "Noto Sans Condensed ExtraBold")
        runCurrent()
        val long = page.rowOf<SettingLinkRow>(Styling.FONT)
        assertEquals("Noto Sans Condensed ExtraBold", long.trailingValue)
        assertEquals(null, long.subtitle)
        page.store.activate(Styling.FONT)
        assertEquals(SettingsEvent.Open(SettingsPageId.SUBTITLE_FONT), page.events.last())
    }

    @Test
    fun subtitleStylingHasNoFontRowWhereTheDeviceListsNoFonts() = runTest {
        val page = settingsFixture().page(SettingsPageId.SUBTITLE_STYLING)
        assertFalse(page.has(Styling.FONT))
    }

    private companion object {
        /** Polls in a row, a millisecond apart, with nothing new: the page is quiet. */
        const val QUIET_POLLS = 25
    }
}
