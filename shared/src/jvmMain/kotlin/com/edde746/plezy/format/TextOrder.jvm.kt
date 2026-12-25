package com.edde746.plezy.format

import java.text.Collator
import java.util.Locale

/**
 * The JDK's collators pass over spaces and hyphens until everything else is equal ("Stargate" before "Star Trek"),
 * which no other platform does: the letters are compared word by word, then the whole text with its accents and case.
 */
internal actual fun localeOrder(locale: String): Comparator<String> {
    val whole = Collator.getInstance(Locale.forLanguageTag(locale))
    val letters = (whole.clone() as Collator).apply { strength = Collator.PRIMARY }
    return Comparator { a, b ->
        val left = a.split(' ')
        val right = b.split(' ')
        val difference = left.zip(right).firstNotNullOfOrNull { (l, r) -> letters.compare(l, r).takeIf { it != 0 } }
        difference ?: left.size.compareTo(right.size).takeIf { it != 0 } ?: whole.compare(a, b)
    }
}
