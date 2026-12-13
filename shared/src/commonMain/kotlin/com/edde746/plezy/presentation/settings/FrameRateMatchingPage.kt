package com.edde746.plezy.presentation.settings

import com.edde746.plezy.data.settings.DeviceSettingsRepository
import com.edde746.plezy.settings.AppSettings
import com.edde746.plezy.settings.FrameRateMatching
import com.edde746.plezy.strings.T
import kotlinx.coroutines.CoroutineScope

internal class FrameRateMatchingPage(
    settings: DeviceSettingsRepository,
    private val facts: SettingsFacts,
    parentScope: CoroutineScope,
) : RowPageStore(settings, parentScope, { T.settings.frameRateMatching }) {
    init {
        start(listOf(AppSettings.matchContentFrameRate, AppSettings.matchRefreshRate, AppSettings.frameRateMatching, AppSettings.customRefreshRate))
    }

    override fun header(): String? = T.settings.frameRateMatchingAppleTv.takeIf { facts.appleTv }

    override fun build(rows: Rows): List<SettingsGroup> {
        val selected = value(AppSettings.frameRateMatching)
        val enable = when {
            facts.android -> rows.toggle(
                AppSettings.matchContentFrameRate.key, AppSettings.matchContentFrameRate,
                T.settings.frameRateMatchingEnabled, null, SettingIcon.DISPLAY,
            )
            facts.windows || facts.macos -> rows.toggle(
                AppSettings.matchRefreshRate.key, AppSettings.matchRefreshRate,
                T.settings.frameRateMatchingEnabled, T.settings.matchRefreshRateDescription, SettingIcon.DISPLAY,
            )
            else -> null
        }
        val modes = FrameRateMatching.entries.map { mode ->
            rows.option(mode.name.lowercase(), label(mode), null, selected = mode == selected) {
                write(AppSettings.frameRateMatching, mode)
            }
        }
        val custom = if (selected == FrameRateMatching.CUSTOM) {
            rows.presetSlider(AppSettings.customRefreshRate.key, AppSettings.customRefreshRate, T.settings.frameRateMatchingCustomHz, FrameRateMatching.PRESETS)
        } else {
            null
        }
        return listOf(
            SettingsGroup("enabled", null, listOfNotNull(enable)),
            SettingsGroup("mode", T.settings.frameRateMatchingMode, modes),
            SettingsGroup("custom", null, listOfNotNull(custom)),
        )
    }

    private fun label(mode: FrameRateMatching): String = when (mode) {
        FrameRateMatching.CONTENT -> T.settings.matchContentFrameRate
        FrameRateMatching.DOUBLE -> T.settings.frameRateMatchingDouble
        FrameRateMatching.TRIPLE -> T.settings.frameRateMatchingTriple
        FrameRateMatching.CUSTOM -> T.settings.frameRateMatchingCustom
    }
}
