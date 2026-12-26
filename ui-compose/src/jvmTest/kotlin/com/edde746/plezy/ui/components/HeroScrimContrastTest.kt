package com.edde746.plezy.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import com.edde746.plezy.presentation.theme.AppTheme
import com.edde746.plezy.presentation.theme.Palette
import com.edde746.plezy.settings.ThemeMode
import com.edde746.plezy.ui.theme.PlezyColorSet
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * A narrow detail page's picture, dimmed towards the page ([heroScrimStops]), keeps what is drawn over it readable on a
 * white, a black and a mid-grey picture in every built-in theme: the title (the theme's text colour) from its top down
 * and the muted lines under it ≥4.5:1, the status bar's icons and the bar's buttons (the theme's text colour) ≥3:1.
 */
class HeroScrimContrastTest {
    @Test
    fun whatLiesOverTheNarrowPagesPictureReadsInEveryTheme() {
        // A phone's page in portrait (411 dp wide, a 24 dp status bar over its top): where the bars end, the title
        // starts, the lines under it start, and the picture's foot.
        val barFoot = 24f + 68f
        val titleTop = 24f + 411f * 0.62f - 140f
        val textTop = titleTop + 140f + 14f
        val height = textTop + 34f
        for (mode in ThemeMode.entries.filter { it != ThemeMode.SYSTEM && it != ThemeMode.CUSTOM }) {
            val colors = PlezyColorSet(assertNotNull(AppTheme.resolve(mode, null, unlocked = true, tv = false).palette, "$mode"))
            val stops = heroScrimStops(colors.background, barFoot / height, titleTop / height)
            for ((name, picture) in listOf("white" to Color.White, "black" to Color.Black, "grey" to Color(0xFF808080))) {
                for (i in 0..200) {
                    val at = i / 200f
                    val y = at * height
                    val under = scrimAt(stops, at).compositeOver(picture)
                    when {
                        y <= barFoot -> assertReads(colors.text, under, 3.0, "$mode, $name picture: the bars at $y dp")
                        y >= textTop -> assertReads(colors.textMuted, under, 4.5, "$mode, $name picture: a muted line at $y dp")
                        y >= titleTop -> assertReads(colors.text, under, 4.5, "$mode, $name picture: the title at $y dp")
                    }
                }
            }
        }
    }

    /** The scrim's colour at [at] of the picture's height. */
    private fun scrimAt(stops: Array<Pair<Float, Color>>, at: Float): Color {
        val after = stops.indexOfFirst { it.first >= at }.coerceAtLeast(1)
        val (a, from) = stops[after - 1]
        val (b, to) = stops[after]
        return if (b <= a) to else lerp(from, to, ((at - a) / (b - a)).coerceIn(0f, 1f))
    }

    private fun assertReads(text: Color, fill: Color, minimum: Double, what: String) {
        val ratio = Palette.contrastRatio(text.compositeOver(fill).argb, fill.argb)
        assertTrue(ratio >= minimum, "$what: $ratio:1")
    }

    private val Color.argb: Long get() = toArgb().toLong() and 0xFFFFFFFF
}
