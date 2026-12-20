package com.edde746.plezy.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import com.edde746.plezy.presentation.theme.AppTheme
import com.edde746.plezy.presentation.theme.Palette
import com.edde746.plezy.settings.ThemeMode
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Secondary text reads at least 4.5:1 wherever it is drawn in every built-in theme: the theme's muted colour and the
 * muted level of the content colour (also a played queue row's title and a past airing's), on the background, the
 * surface (cards, sheets) and the raised fills (grouped rows, chips, menus, guide cells), and on TV on a focused control's fill;
 * and a text field's outline stands out at least 3:1 from the background and the surface.
 */
class MutedTextContrastTest {
    @Test
    fun secondaryTextReadsOnEveryFillInEveryBuiltInTheme() {
        for (mode in ThemeMode.entries.filter { it != ThemeMode.SYSTEM && it != ThemeMode.CUSTOM }) {
            val isModernSkin = !AppSkinSpec.of(mode).isClassic
            for (tv in listOf(false, true)) {
                val colors = PlezyColorSet(
                    assertNotNull(AppTheme.resolve(mode, null, unlocked = true, tv = tv).palette, "$mode"),
                    isModernSkin = isModernSkin,
                )
                val fills = mapOf(
                    "background" to colors.background,
                    "surface" to colors.surface,
                    "raised fill" to colors.surfaceHigh,
                    "highest fill" to colors.surfaceHighest,
                )
                for ((name, fill) in fills) {
                    assertReads(colors.textMuted, fill, "$mode: the muted colour on the $name")
                    assertReads(colors.muted(colors.text), fill, "$mode: muted content on the $name")
                }
                val focused = colors.focusFill(tv)
                assertReads(colors.muted(colors.onFocusFill(tv)), focused, "$mode: muted content on a focused control (tv $tv, modernSkin $isModernSkin)")
            }
        }
    }

    @Test
    fun textFieldOutlinesStandOutFromTheBackgroundAndSurfaceInEveryBuiltInTheme() {
        for (mode in ThemeMode.entries.filter { it != ThemeMode.SYSTEM && it != ThemeMode.CUSTOM }) {
            val colors = PlezyColorSet(assertNotNull(AppTheme.resolve(mode, null, unlocked = true, tv = false).palette, "$mode"))
            assertReads(colors.fieldBorder, colors.background, "$mode: a field's outline on the background", 3.0)
            assertReads(colors.fieldBorder, colors.surface, "$mode: a field's outline on the surface", 3.0)
        }
    }

    private fun assertReads(text: Color, fill: Color, what: String, minimum: Double = 4.5) {
        val ratio = Palette.contrastRatio(text.compositeOver(fill).argb, fill.argb)
        assertTrue(ratio >= minimum, "$what: $ratio:1")
    }

    private val Color.argb: Long get() = toArgb().toLong() and 0xFFFFFFFF
}
