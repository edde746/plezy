package com.edde746.plezy.presentation.player

import com.edde746.plezy.format.localeOrder
import com.edde746.plezy.input.PlayerCommand
import com.edde746.plezy.lang.LanguageNames
import com.edde746.plezy.lang.LanguageTags
import com.edde746.plezy.strings.Locales

/**
 * The subtitle search's languages: ISO 639-1 codes, as the servers' subtitle providers take them, and the regional
 * variants they tell apart ([VARIANTS]: Brazilian and European Portuguese, Simplified and Traditional Chinese, Latin
 * American Spanish).
 */
internal object SubtitleSearch {
    /**
     * The language a search starts in: the one kept ([PlayerChoices.subtitleSearchLanguage]), else the viewer's
     * language ([locale]) with its variant (`pt-BR` stays `pt-BR`; the interface's plain `pt` is Brazilian, its `zh`
     * Simplified), else English; each read as [code], skipped when it names none. Without [variants], its language.
     */
    fun language(stored: String?, locale: String, variants: Boolean = true): String =
        (code(stored) ?: interfaceCode(locale) ?: ENGLISH).let { if (variants) it else LanguageTags.primary(it) }

    /**
     * [value] as a search language: the variant of [VARIANTS] it names (`pt_BR` and `pob` → `pt-BR`, `pt-AO` → `pt-PT`,
     * `zh-TW` → `zh-Hant`, `zh-CN` → `zh-Hans`; Portuguese and Chinese by region as the interface's languages go), else
     * its ISO 639-1 code (`de-CH` → `de`, `eng` → `en`, plain `pt` → `pt`); null when it names no language that has one.
     */
    fun code(value: String?): String? {
        val tag = LanguageTags.canonical(value) ?: return null
        val primary = LanguageTags.primary(tag)
        if (primary.length != 2 || LanguageTags.terminologic(primary) == null) return null
        if (tag == primary) return primary
        VARIANTS.firstOrNull { tag == it || tag.startsWith("$it-") }?.let { return it }
        return when (primary) {
            "pt" -> if (Locales.resolve(tag) == "pt-PT") "pt-PT" else "pt-BR"
            "zh" -> if (Locales.resolve(tag) == "zh-Hant") "zh-Hant" else "zh-Hans"
            else -> primary
        }
    }

    /** [code] of the interface language [locale], whose plain `pt` shows Brazilian strings and plain `zh` Simplified. */
    private fun interfaceCode(locale: String): String? = when (val code = code(locale)) {
        "pt" -> "pt-BR"
        "zh" -> "zh-Hans"
        else -> code
    }

    /** [code]'s name in [locale] ("French", "Français", "Portuguese (Brazil)"). */
    fun name(code: String, locale: String): String = LanguageNames.displayName(code, locale) ?: code.uppercase()

    /** The language picker: every search language, [selected] ticked, each searching in it; [variants] or not. */
    fun languages(selected: String, locale: String, variants: Boolean = true, command: (String) -> PlayerCommand): List<OptionChoice> {
        val order = localeOrder(locale)
        return (if (variants) codes else codes - VARIANTS)
            .map { it to name(it, locale) }
            .sortedWith { a, b -> order.compare(a.second, b.second) }
            .map { (code, name) -> OptionChoice(name, detail = null, selected = code == selected, command(code)) }
    }

    /** Every ISO 639-1 code, from the ISO 639-2 codes the language preferences store, then the [VARIANTS]. */
    private val codes: List<String> by lazy {
        LanguageTags.preferenceCodes.mapNotNull { LanguageTags.canonical(it)?.takeIf { tag -> tag.length == 2 } }.distinct() + VARIANTS
    }

    /** The regional variants Plex's subtitle search tells apart from their language alone. */
    private val VARIANTS = listOf("pt-BR", "pt-PT", "zh-Hans", "zh-Hant", "es-419")

    private const val ENGLISH = "en"
}
