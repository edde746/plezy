package com.edde746.plezy.format

import java.text.Collator
import java.util.Locale

internal actual fun localeOrder(locale: String): Comparator<String> {
    val collator = Collator.getInstance(Locale.forLanguageTag(locale))
    return Comparator { a, b -> collator.compare(a, b) }
}
