package com.edde746.plezy.presentation.player

import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale

internal actual fun localizedDecimal(value: Double, minFractionDigits: Int, maxFractionDigits: Int, locale: String): String =
    NumberFormat.getNumberInstance(Locale.forLanguageTag(locale)).apply {
        minimumFractionDigits = minFractionDigits
        maximumFractionDigits = maxFractionDigits
        roundingMode = RoundingMode.HALF_UP
    }.format(value)
