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
 * A narrow detail page's picture, dimmed towards the page ([heroScrimStops]) on a phone in portrait (411 dp wide, a
 * 24 dp status bar over its top), on a white, a black and a mid-grey picture in every built-in theme: the status bar's
 * icons (the theme's text colour) ≥3:1; a name's first line ≥3:1; the lines under the title or a logo ≥4.5:1, muted
 * ones too; and the picture stays the picture (under 0.1 of the page's colour) from the status bar's fade to the title's:
 * a third of it under a logo; above a name, all there is of it.
 */
class HeroScrimContrastTest {
    private val statusBar = 24f
    private val titleTop = statusBar + 411f * 0.62f - 140f
    private val height = titleTop + 140f + 14f + 34f

    @Test
    fun aNamesPageReadsInEveryThemeAndKeepsItsPicture() = check(logo = false, titleFoot = titleTop + 36f)

    @Test
    fun aLogosPageReadsInEveryThemeAndKeepsItsPicture() = check(logo = true, titleFoot = titleTop + 140f + 14f)

    @Test
    fun aPictureEndingAboveTheTitlesFootStillFadesInOrder() {
        // A short window: the picture ends before the line under the logo's box.
        for (logo in listOf(true, false)) {
            val stops = heroScrimStops(Color.Black, 178f, 24f, 40f, 58f, 202f, logo)
            assertTrue(stops.all { it.first in 0f..1f }, "logo $logo: a stop out of the picture: ${stops.toList()}")
            assertTrue(stops.toList().zipWithNext().all { (a, b) -> a.first <= b.first }, "logo $logo: out of order: ${stops.toList()}")
        }
    }

    private fun check(logo: Boolean, titleFoot: Float) {
        for (mode in ThemeMode.entries.filter { it != ThemeMode.SYSTEM && it != ThemeMode.CUSTOM }) {
            val colors = PlezyColorSet(assertNotNull(AppTheme.resolve(mode, null, unlocked = true, tv = false).palette, "$mode"))
            val stops = heroScrimStops(colors.background, height, statusBar, statusBar + 16f, titleTop, titleFoot, logo)
            val clear = (0..400).count { scrimAt(stops, it / 400f).alpha < 0.1f } / 401f
            if (logo) assertTrue(clear >= 1 / 3f, "$mode, logo: ${"%.2f".format(clear)} of the picture is the picture")
            val middle = (statusBar + 16f)..(titleTop - (titleFoot - titleTop))
            if (!logo) assertTrue((0..100).all { scrimAt(stops, (middle.start + (middle.endInclusive - middle.start) * it / 100f) / height).alpha < 0.1f }, "$mode: dimmed above the name")
            for ((name, picture) in listOf("white" to Color.White, "black" to Color.Black, "grey" to Color(0xFF808080))) {
                for (i in 0..400) {
                    val y = i / 400f * height
                    val under = scrimAt(stops, y / height).compositeOver(picture)
                    val what = "$mode, logo $logo, $name picture, at $y dp"
                    when {
                        y <= statusBar -> assertReads(colors.text, under, 3.0, "$what: the status bar")
                        y >= titleFoot -> assertReads(colors.textMuted, under, 4.5, "$what: a muted line")
                        !logo && y >= titleTop -> assertReads(colors.text, under, 3.0, "$what: the name")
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
