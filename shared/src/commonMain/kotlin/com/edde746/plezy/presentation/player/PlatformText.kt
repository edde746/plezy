package com.edde746.plezy.presentation.player

/**
 * [value] with [minFractionDigits] to [maxFractionDigits] decimals, rounded half up, in the digits and decimal
 * separator of [locale] (`1.25` in English, `1,25` in German).
 */
internal expect fun localizedDecimal(value: Double, minFractionDigits: Int, maxFractionDigits: Int, locale: String): String
