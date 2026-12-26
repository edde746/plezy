package com.edde746.plezy.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.edde746.plezy.presentation.theme.AppTheme
import com.edde746.plezy.presentation.theme.Palette
import com.edde746.plezy.settings.ThemeMode
import com.edde746.plezy.ui.theme.PlezyColorSet
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * A narrow detail page's picture, dimmed towards the page ([heroScrimStops]), the headline where [NarrowHero] puts it,
 * on a white, a black and a mid-grey picture in every built-in theme: the status bar's icons (the theme's text colour)
 * ≥3:1; a name's first line ≥3:1; the lines under the title or a logo ≥4.5:1, muted ones too. On a phone in portrait
 * (411 dp wide, a 24 dp status bar over its top) from the status bar down to the title one soft curve, never steeper
 * than [STEEPEST] a dp and its slope never turning faster than [SOFTEST] a dp², so no part of it shows as an edge,
 * behind the name neither; in a short window with large text (320 × 250 dp, the name's line 54 dp; or with no status
 * bar, its line 44 dp; or a line taller than the room above the name) the text still reads.
 */
class HeroScrimContrastTest {
    private val phone = NarrowHero(411.dp, 840.dp, 24.dp, 68.dp, hasPicture = true)

    @Test
    fun aNamesPageReadsInEveryThemeWithNoEdge() = check(phone, 24f, logo = false, phone.head.value, titleFoot = phone.head.value + 36f)

    @Test
    fun aLogosPageReadsInEveryThemeWithNoEdge() =
        check(phone, 24f, logo = true, (phone.slotFoot - phone.logoHeight).value, titleFoot = phone.slotFoot.value + 14f)

    @Test
    fun aNameInAShortWindowWithLargeTextReadsInEveryTheme() {
        val short = NarrowHero(320.dp, 250.dp, 24.dp, 68.dp, hasPicture = true)
        check(short, 24f, logo = false, short.head.value, titleFoot = short.head.value + 54f, soft = false)
        val window = NarrowHero(320.dp, 250.dp, 0.dp, 68.dp, hasPicture = true)
        check(window, 0f, logo = false, window.head.value, titleFoot = window.head.value + 44f, soft = false)
        // A line taller than the room above the name (the largest text): the low itself stays darker.
        check(short, 24f, logo = false, short.head.value, titleFoot = short.head.value + 90f, soft = false)
    }

    /** Back and the cast button over the picture's top, where its fade is [HERO_LOW] at the least: their icon ≥3:1. */
    @Test
    fun theButtonsOverThePicturesTopReadInEveryTheme() {
        for (mode in ThemeMode.entries.filter { it != ThemeMode.SYSTEM && it != ThemeMode.CUSTOM }) {
            val colors = PlezyColorSet(assertNotNull(AppTheme.resolve(mode, null, unlocked = true, tv = false).palette, "$mode"))
            for ((name, picture) in listOf("white" to Color.White, "black" to Color.Black, "grey" to Color(0xFF808080))) {
                val circle = colors.heroButton.compositeOver(colors.background.copy(alpha = HERO_LOW).compositeOver(picture))
                assertReads(colors.text, circle, 3.0, "$mode, $name picture: Back's icon on its circle")
            }
        }
    }

    @Test
    fun aPictureEndingAboveTheTitlesFootStillFadesInOrder() {
        // A short window: the picture ends before the line under the logo's box.
        for (logo in listOf(true, false)) {
            val stops = heroScrimStops(Color.Black, 178f, 24f, 58f, 202f, logo)
            assertTrue(stops.all { it.first in 0f..1f }, "logo $logo: a stop out of the picture: ${stops.toList()}")
            assertTrue(stops.toList().zipWithNext().all { (a, b) -> a.first <= b.first }, "logo $logo: out of order: ${stops.toList()}")
        }
    }

    private fun check(place: NarrowHero, statusBar: Float, logo: Boolean, titleTop: Float, titleFoot: Float, soft: Boolean = true) {
        val height = place.picture.value
        for (mode in ThemeMode.entries.filter { it != ThemeMode.SYSTEM && it != ThemeMode.CUSTOM }) {
            val colors = PlezyColorSet(assertNotNull(AppTheme.resolve(mode, null, unlocked = true, tv = false).palette, "$mode"))
            val stops = heroScrimStops(colors.background, height, statusBar, titleTop, titleFoot, logo)
            // The alpha every 4 dp from the status bar's foot to the title's (wider than its 8-bit steps): how fast its
            // slope changes.
            val alphas = (statusBar.toInt()..titleFoot.toInt() step 4).map { scrimAt(stops, it / height).alpha }
            val slopes = alphas.zipWithNext { a, b -> (b - a) / 4 }
            val steepest = slopes.maxOf { kotlin.math.abs(it) }
            if (soft) assertTrue(steepest <= STEEPEST, "$mode, logo $logo: the curve rises ${steepest} a dp at ${statusBar + 4 * slopes.indexOfFirst { kotlin.math.abs(it) == steepest }} dp")
            val turns = alphas.zipWithNext { a, b -> b - a }.zipWithNext { a, b -> kotlin.math.abs(b - a) / 16 }
            if (soft) assertTrue(turns.max() <= SOFTEST, "$mode, logo $logo: the curve turns ${turns.max()} a dp² at ${statusBar + 4 * turns.indexOf(turns.max())} dp")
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

    private companion object {
        /** How fast the curve's slope may change, a dp². */
        const val SOFTEST = 0.0025f

        /** How steep the curve may be, a dp. */
        const val STEEPEST = 0.012f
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
