package com.edde746.plezy.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import com.edde746.plezy.strings.T

/**
 * Android's fonts, for tests that measure a phone's or a TV's text: Compose on a desktop draws the build host's own
 * (Helvetica and Apple SD Gothic Neo on macOS, Segoe UI and Malgun Gothic on Windows, each a different width), so a
 * test tuned on one host fails on another. Roboto (the test resources' `fonts/`) for every language but Korean, whose
 * letters Roboto lacks and would take from the host again: there Android's own Korean font, Noto Sans CJK KR at
 * Medium, cut to ASCII and the 2350 syllables of KS X 1001 (`fonts/NotoSansKR-Medium.otf`). Chinese and Japanese
 * still come from the host.
 */
internal fun androidFont(locale: String = T.locale): FontFamily =
    if (locale == "ko") notoSansKr else roboto

/** [content] with every style of the theme's type scale in [androidFont]. */
@Composable
internal fun AndroidFonts(content: @Composable () -> Unit) {
    val font = androidFont()
    MaterialTheme(typography = MaterialTheme.typography.withFont(font), content = content)
}

private val roboto = FontFamily(
    Font("fonts/Roboto-Medium.ttf", FontWeight.Medium),
    Font("fonts/Roboto-SemiBold.ttf", FontWeight.SemiBold),
)

private val notoSansKr = FontFamily(Font("fonts/NotoSansKR-Medium.otf", FontWeight.Medium))

private fun Typography.withFont(font: FontFamily) = copy(
    displayLarge = displayLarge.copy(fontFamily = font),
    displayMedium = displayMedium.copy(fontFamily = font),
    displaySmall = displaySmall.copy(fontFamily = font),
    headlineLarge = headlineLarge.copy(fontFamily = font),
    headlineMedium = headlineMedium.copy(fontFamily = font),
    headlineSmall = headlineSmall.copy(fontFamily = font),
    titleLarge = titleLarge.copy(fontFamily = font),
    titleMedium = titleMedium.copy(fontFamily = font),
    titleSmall = titleSmall.copy(fontFamily = font),
    bodyLarge = bodyLarge.copy(fontFamily = font),
    bodyMedium = bodyMedium.copy(fontFamily = font),
    bodySmall = bodySmall.copy(fontFamily = font),
    labelLarge = labelLarge.copy(fontFamily = font),
    labelMedium = labelMedium.copy(fontFamily = font),
    labelSmall = labelSmall.copy(fontFamily = font),
)
