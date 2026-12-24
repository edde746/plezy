package com.edde746.plezy.presentation.settings

import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.settings.AppSettings
import com.edde746.plezy.strings.T
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import com.edde746.plezy.presentation.settings.SubtitleStylingPage.Companion as Styling

@OptIn(ExperimentalCoroutinesApi::class)
class SubtitleStylingPageTest {
    private fun TestScope.fixture(hdrSubtitleBrightness: Boolean) = settingsFixture(
        SettingsPlatform(
            os = "Android",
            formFactor = FormFactor.HANDHELD,
            features = DeviceFeatures(hdr = false, audioPassthrough = false, hdrSubtitleBrightness = hdrSubtitleBrightness),
        ),
    )

    /** The slider shows what plays, 100% until moved, and stores whole percent from 0 to 100. */
    @Test
    fun hdrSubtitleBrightnessStoresPercentAndStaysInItsRange() = runTest {
        val fixture = fixture(hdrSubtitleBrightness = true)
        val page = fixture.page(SettingsPageId.SUBTITLE_STYLING)
        runCurrent()
        val row = page.rowOf<SettingSliderRow>(Styling.HDR_BRIGHTNESS)
        assertEquals("100%", row.valueLabel)
        assertEquals(T.subtitlingStyling.hdrBrightnessDescription, row.caption)
        assertEquals(5.0, (row.max - row.min) / row.steps, "a remote's step")

        for ((moved, stored) in listOf(54.999 to 55, -5.0 to 0, 120.0 to 100, 20.0 to 20)) {
            page.store.setSlider(Styling.HDR_BRIGHTNESS, moved)
            runCurrent()
            assertEquals(stored, fixture.data.deviceSettings.value(AppSettings.hdrSubtitleBrightness))
        }
        assertEquals("20%", page.rowOf<SettingSliderRow>(Styling.HDR_BRIGHTNESS).valueLabel)
        fixture.checkFailures()
    }

    @Test
    fun hdrSubtitleBrightnessShowsOnlyWhereTheDeviceDimsThem() = runTest {
        val page = fixture(hdrSubtitleBrightness = false).page(SettingsPageId.SUBTITLE_STYLING)
        runCurrent()
        assertFalse(page.has(Styling.HDR_BRIGHTNESS))
    }
}
