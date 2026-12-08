package com.edde746.plezy.presentation.settings

import com.edde746.plezy.data.settings.DeviceSettingsRepository
import com.edde746.plezy.strings.T
import kotlinx.coroutines.CoroutineScope

/**
 * Settings → About: "Version {version}" and the description above the groups ([SettingsPageUiState.header]:
 * the version line, then the description, then where the secrets lie unencrypted when [unprotectedSecrets] names a
 * file), then Open Source Licenses and the privacy policy. The policy's row shows its address too, for a device with no
 * browser to open it in (a TV).
 */
internal class AboutPage(
    settings: DeviceSettingsRepository,
    private val version: String,
    private val unprotectedSecrets: String?,
    parentScope: CoroutineScope,
) : RowPageStore(settings, parentScope, { T.about.title }) {
    init {
        start(emptyList())
    }

    override fun header(): String = listOfNotNull(
        T.about.versionLabel(version),
        T.about.appDescription,
        unprotectedSecrets?.let { T.about.secretsInFile(it) },
    ).joinToString("\n")

    override fun build(rows: Rows): List<SettingsGroup> = listOf(
        SettingsGroup(
            "licenses",
            null,
            listOf(
                rows.page(LICENSES, T.about.openSourceLicenses, T.about.viewLicensesDescription, SettingIcon.ARTICLE, SettingsPageId.LICENSES),
                rows.link(PRIVACY_POLICY, T.about.privacyPolicy, PRIVACY_POLICY_URL.removePrefix("https://"), SettingIcon.LOCK, LinkTrailing.EXTERNAL) {
                    emit(SettingsEvent.OpenUrl(PRIVACY_POLICY_URL))
                },
            ),
        ),
    )

    companion object {
        const val LICENSES = "licenses"
        const val PRIVACY_POLICY = "privacy_policy"
        const val PRIVACY_POLICY_URL = "https://plezy.app/privacy"
    }
}
