package com.edde746.plezy.presentation.settings

import com.edde746.plezy.data.settings.DeviceSettingsRepository
import com.edde746.plezy.presentation.navigation.NavigationTabs
import com.edde746.plezy.settings.AppLocale
import com.edde746.plezy.settings.AppSettings
import com.edde746.plezy.settings.StartupSection
import com.edde746.plezy.strings.InterfaceLocale
import com.edde746.plezy.strings.T
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow

/**
 * Settings → General: the interface language, the startup section, the profile prompt (with more than
 * one profile), Force TV mode (Android and desktop systems) and fullscreen at launch (desktop systems).
 */
internal class GeneralPage(
    settings: DeviceSettingsRepository,
    private val session: SettingsSession,
    private val facts: StateFlow<SettingsFacts>,
    parentScope: CoroutineScope,
) : RowPageStore(settings, parentScope, { T.settings.general }) {
    private var profileCount = 0

    init {
        follow(session.profiles) { profileCount = it.size }
        follow(InterfaceLocale.tag) {}
        follow(InterfaceLocale.chosen) {}
        start(
            listOf(AppSettings.appLocale, AppSettings.startupSection, AppSettings.requireProfileSelectionOnOpen, AppSettings.forceTvMode, AppSettings.startInFullscreen),
        )
    }

    override fun build(rows: Rows): List<SettingsGroup> {
        val facts = facts.value
        return listOfNotNull(
            SettingsGroup("language", T.settings.languageAndRegion, listOf(languageRow(rows))),
            SettingsGroup(
                "startup",
                T.settings.startup,
                listOfNotNull(
                    rows.choice(
                        STARTUP_SECTION,
                        AppSettings.startupSection,
                        T.settings.startupSection,
                        choices(StartupSection.entries, { NavigationTabs.startupOf(it).label }),
                        SettingIcon.HOME,
                    ),
                    if (profileCount > 1) {
                        rows.toggle(
                            REQUIRE_PROFILE_SELECTION,
                            AppSettings.requireProfileSelectionOnOpen,
                            T.settings.requireProfileSelectionOnOpen,
                            T.settings.requireProfileSelectionOnOpenDescription,
                            SettingIcon.PERSON,
                        )
                    } else {
                        null
                    },
                    if (facts.android || facts.desktopOs) {
                        rows.toggle(FORCE_TV_MODE, AppSettings.forceTvMode, T.settings.forceTvMode, T.settings.forceTvModeDescription, SettingIcon.TV)
                    } else {
                        null
                    },
                ),
            ),
            if (facts.desktopOs) {
                SettingsGroup(
                    "window",
                    T.settings.window,
                    listOf(rows.toggle(START_IN_FULLSCREEN, AppSettings.startInFullscreen, T.settings.startInFullscreen, T.settings.startInFullscreenDescription, SettingIcon.FULLSCREEN)),
                )
            } else {
                null
            },
        )
    }

    /**
     * The interface language: System (the device's languages, the language they give under it), then every language
     * named in itself; the chosen one is marked, System while none is. A pick switches the interface at once.
     */
    private fun languageRow(rows: Rows): SettingChoiceRow {
        val system = AppLocale.forTag(InterfaceLocale.systemLanguage())
        val systemChoice = Choice<AppLocale?>(null, SYSTEM_LANGUAGE, T.settings.systemLanguage, LANGUAGE_CHOICES.first { it.first == system }.second)
        return rows.choice(
            LANGUAGE,
            T.settings.language,
            listOf(systemChoice) + LANGUAGE_CHOICES.map { (locale, name) -> Choice<AppLocale?>(locale, locale.storedName, name) },
            InterfaceLocale.chosen.value?.let(AppLocale::forTag),
            SettingIcon.LANGUAGE,
        ) { picked ->
            InterfaceLocale.setChosen(picked?.tag)
            write(AppSettings.appLocale, picked?.storedName)
        }
    }

    companion object {
        const val LANGUAGE = "language"
        const val SYSTEM_LANGUAGE = "system"
        const val STARTUP_SECTION = "startup_section"
        const val REQUIRE_PROFILE_SELECTION = "require_profile_selection_on_open"
        const val FORCE_TV_MODE = "force_tv_mode"
        const val START_IN_FULLSCREEN = "start_in_fullscreen"
    }
}
