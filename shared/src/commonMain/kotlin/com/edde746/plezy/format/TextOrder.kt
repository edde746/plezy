package com.edde746.plezy.format

/**
 * Text in the order readers of [locale] expect, by the platform's collation (JDK/ICU `Collator`, `NSString`), case
 * aside: "Čeština" among the C's and "Ölrausch" among the O's in German, where code points put both after "Zorro".
 */
internal expect fun localeOrder(locale: String): Comparator<String>

/** Whether [text] holds [needle] as readers of [locale] search: case and accents aside, "francais" finds "Français". */
internal expect fun localeContains(text: String, needle: String, locale: String): Boolean

/** [text] without what [localeContains] sets aside, so that a plain search in it finds the same. */
internal expect fun localeFolded(text: String, locale: String): String
