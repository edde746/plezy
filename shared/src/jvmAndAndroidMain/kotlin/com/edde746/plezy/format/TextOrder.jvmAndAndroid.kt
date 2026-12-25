package com.edde746.plezy.format

import java.text.Collator
import java.text.Normalizer
import java.util.Locale

internal actual fun localeOrder(locale: String): Comparator<String> {
    val collator = Collator.getInstance(Locale.forLanguageTag(locale))
    return Comparator { a, b -> collator.compare(a, b) }
}

internal actual fun localeContains(text: String, needle: String, locale: String): Boolean =
    localeFolded(needle, locale) in localeFolded(text, locale)

// Lower case first, in the language's rules (Turkish İ is i), then the accents come off as combining marks.
internal actual fun localeFolded(text: String, locale: String): String =
    Normalizer.normalize(text.lowercase(Locale.forLanguageTag(locale)), Normalizer.Form.NFD).replace(COMBINING_MARKS, "")

private val COMBINING_MARKS = Regex("""\p{M}+""")
