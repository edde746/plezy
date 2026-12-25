package com.edde746.plezy.strings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Which language the interface is in, and the observable behind `T.locale`. The platform reports the system's
 * languages as it starts ([com.edde746.plezy.app.SystemInputs.report]) and again when they change
 * ([setSystemLanguages]); the device's Language setting (`app_locale`), once one is picked, overrides them
 * ([setChosen]). Either way the formats follow the system's region ([tag]). The UI redraws itself when [tag] changes
 * and lays out right to left when [isRightToLeft] says so. Main thread only.
 */
object InterfaceLocale {
    private var system: List<String> = emptyList()
    private val picked = MutableStateFlow<String?>(null)

    /**
     * `T.locale` as the UI should see it: a new value means every string changed. Everything that sets the strings'
     * language goes through [show], so this is always `T.locale`. A language without a region gets the system's
     * ([withSystemRegion]), so dates and numbers keep the system's formats.
     */
    private val shown = MutableStateFlow(T.locale)
    val tag: StateFlow<String> = shown.asStateFlow()

    /** Sets the strings' language ([T.locale]) and [tag] to [tag]. */
    fun show(tag: String) {
        T.locale = tag
        shown.value = tag
    }

    /** The picked interface language ([setChosen]), or null for the system's. */
    val chosen: StateFlow<String?> = picked.asStateFlow()

    /**
     * The system's own setting of this app's language, where the system has one the app can write (Android 13+): set by
     * the platform as its process starts. Each pick ([setChosen]) is written there too, so the system's settings show it,
     * and a language picked there is the chosen one ([followSystemSetting]).
     */
    var systemSetting: SystemLanguageSetting? = null

    /**
     * The languages this build has strings for (`shared/i18n/<tag>.i18n.json`), English first: those the Language
     * setting offers.
     */
    val available: List<String> get() = Locales.available

    /**
     * The system's preferred languages as BCP 47 tags, most preferred first. With no chosen language, the interface
     * uses the first of them that has strings ([Locales.hasStrings]: English, any region, or a language of
     * [Locales.available]); if none does, English strings under the first tag's number formats. Nynorsk (`nn`) and
     * plain Norwegian (`no`) count as Bokmål, the Norwegian there are strings for.
     */
    fun setSystemLanguages(tags: List<String>) {
        val languages = tags.map { it.replace(OTHER_NORWEGIAN, "nb") }
        if (languages == system) return
        system = languages
        apply()
    }

    /** The picked interface language, or null for the system's; written to [systemSetting] where there is one. */
    fun setChosen(tag: String?) {
        systemSetting?.let { if (it.tag != tag) it.tag = tag }
        if (tag == picked.value) return
        picked.value = tag
        apply()
    }

    /** The language set in the system's settings ([systemSetting]), which may have changed there, is the chosen one. */
    fun followSystemSetting() {
        systemSetting?.let { setChosen(it.tag) }
    }

    /** The language the system's languages give the interface: `T.locale` while none is chosen. */
    fun systemLanguage(): String =
        withSystemRegion(system.firstOrNull { Locales.hasStrings(it) } ?: system.firstOrNull() ?: Locales.available[0])

    /** Whether the strings shown for [tag] (default: the current language) are in a right-to-left language. */
    fun isRightToLeft(tag: String = T.locale): Boolean {
        val shown = Locales.resolve(tag)
        return shown.substringBefore('-').lowercase() in RIGHT_TO_LEFT
    }

    /**
     * [tag] as the locale text is drawn in, for the glyphs: Chinese without a region gets its script's
     * (`zh-Hans-CN`, `zh-Hant-TW`), so the fonts the system falls back to draw the Chinese forms of Han characters
     * rather than the Japanese ones (Windows' DirectWrite picks a Japanese font for a bare `zh`).
     */
    fun glyphTag(tag: String = T.locale): String {
        val subtags = tag.trim().replace('_', '-').split('-')
        val region = subtags.drop(1).any { it.length == 2 || (it.length == 3 && it.all(Char::isDigit)) }
        if (!subtags[0].equals("zh", ignoreCase = true) || region) return tag
        return if (Locales.resolve(tag) == "zh-Hant") "zh-Hant-TW" else "zh-Hans-CN"
    }

    /**
     * [text] as an Apple menu entry's title: in title case where the strings shown are English ("Normalize loudness" →
     * "Normalize Loudness", short articles, conjunctions and prepositions lowercase inside), else unchanged, since title
     * case is an English rule and other languages keep their own casing. The shared strings are in sentence case.
     */
    fun menuTitle(text: String): String {
        if (Locales.resolve(T.locale).substringBefore('-') != Locales.available[0]) return text
        val words = text.split(' ')
        return words.mapIndexed { index, word ->
            val inner = index != 0 && index != words.lastIndex
            if (inner && word in MINOR_WORDS) word
            else word.split('-').joinToString("-") { part -> part.replaceFirstChar { it.titlecase() } }
        }.joinToString(" ")
    }

    private fun apply() {
        show(picked.value?.let(::withSystemRegion) ?: systemLanguage())
    }

    /**
     * [tag] with the region of the system's first language that names one, where [tag] is a language (and script)
     * alone: English picked on a British system formats dates as British English does (`en-GB`), German in Switzerland
     * as Swiss German. Left as it is where the region would change the strings shown (Brazilian Portuguese in Portugal,
     * Simplified Chinese in Taiwan).
     */
    private fun withSystemRegion(tag: String): String {
        val subtags = tag.split('-')
        if (subtags.size > 2 || (subtags.size == 2 && subtags[1].length != 4)) return tag
        val region = system.firstNotNullOfOrNull(::regionOf) ?: return tag
        val regional = "$tag-$region"
        return if (Locales.resolve(regional) == Locales.resolve(tag)) regional else tag
    }

    /** The region subtag of BCP 47 [tag] (`GB` in `en-GB`, `419` in `es-419`, `TW` in `zh-Hant-TW`), or null. */
    private fun regionOf(tag: String): String? = tag.trim().replace('_', '-').split('-').drop(1)
        .takeWhile { it.length > 1 }
        .firstOrNull { (it.length == 2 && it.all(Char::isLetter)) || (it.length == 3 && it.all(Char::isDigit)) }
        ?.uppercase()

    // None of the languages this build shows is written right to left; these are for when one is added.
    private val RIGHT_TO_LEFT = setOf("ar", "fa", "he", "ur", "ps", "sd", "ug", "yi", "dv")

    private val OTHER_NORWEGIAN = Regex("^(nn|no)(?=[-_]|$)", RegexOption.IGNORE_CASE)

    // Words an English title keeps lowercase between its first and last words.
    private val MINOR_WORDS = setOf("a", "an", "and", "as", "at", "but", "by", "for", "from", "in", "into", "nor", "of", "on", "or", "the", "to", "via", "vs", "with")
}

/** A per-app language the system keeps for the app and shows in its own settings ([InterfaceLocale.systemSetting]). */
interface SystemLanguageSetting {
    /** The language set there as a BCP 47 tag, or null for the system's languages. */
    var tag: String?
}
