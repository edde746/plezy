package com.edde746.plezy.ui.detail

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.presentation.theme.Appearance
import com.edde746.plezy.presentation.theme.AppearanceSettings
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.adaptive.AdaptiveLayout
import com.edde746.plezy.ui.components.OverlayHostBox
import dev.edde746.focus.FocusVisibility
import dev.edde746.focus.LocalFocusVisibility
import dev.edde746.focus.rememberFocusMemory
import com.edde746.plezy.ui.probe.LayoutProbe
import com.edde746.plezy.ui.probe.LocalLayoutProbe
import com.edde746.plezy.ui.theme.LocalAppearance
import com.edde746.plezy.ui.theme.PlezyTheme
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Play's split capsule ([PlaySplitButton]) on a phone, a TV and a desktop: the chevron's end rounds as much as Play's
 * start, half the capsule's drawn height, though the chevron is narrower than it is tall.
 */
@OptIn(ExperimentalTestApi::class)
class PlaySplitButtonTest {
    @Test
    fun theChevronsEndRoundsAsMuchAsPlaysStart() {
        for (formFactor in listOf(FormFactor.HANDHELD, FormFactor.TV, FormFactor.DESKTOP)) {
            val (play, chevron) = ends(formFactor)
            assertTrue(abs(play - chevron) <= 2, "$formFactor: Play's start touches its edge over $play px, the chevron's end over $chevron px")
        }
    }

    /**
     * How many pixel rows of the capsule's fill reach its very start (Play) and its very end (the chevron): a corner of
     * half the height touches the edge only around the middle row, a smaller one along a straight run between them.
     */
    private fun ends(formFactor: FormFactor): Pair<Int, Int> {
        val placed = mutableMapOf<String, Rect>()
        val probe = object : LayoutProbe {
            override fun place(name: String, bounds: Rect?) {
                if (bounds != null) placed[name] = bounds
            }
        }
        var pixels: PixelMap? = null
        runComposeUiTest {
            setContent {
                val fixture = remember { DetailFixture.movie(tv = formFactor == FormFactor.TV) }
                val owner = remember {
                    object : NavigationEventDispatcherOwner {
                        override val navigationEventDispatcher = NavigationEventDispatcher()
                    }
                }
                CompositionLocalProvider(
                    // Twice the pixels per dp, so a corner's shape spans enough rows to tell apart.
                    LocalDensity provides Density(2f),
                    LocalNavigationEventDispatcherOwner provides owner,
                    LocalAppearance provides Appearance.of(AppearanceSettings(), formFactor, supporterUnlocked = false),
                    LocalLayoutProbe provides probe,
                ) {
                    PlezyTheme {
                        Box(Modifier.size(DpSize(400.dp, 120.dp))) {
                            AdaptiveLayout(formFactor) {
                                OverlayHostBox {
                                    Box(Modifier.padding(24.dp)) {
                                        val state by fixture.store.state.collectAsState()
                                        PlaySplitButton(state.actions, fixture.store, rememberFocusMemory())
                                    }
                                }
                            }
                        }
                    }
                }
            }
            waitForIdle()
            pixels = onRoot().captureToImage().toPixelMap()
        }
        val image = pixels!!
        val play = placed.getValue("detail.play")
        val chevron = placed.getValue("detail.versions")
        val top = play.top.toInt()
        val bottom = play.bottom.toInt()
        val middle = (top + bottom) / 2
        // The page beside Play, and Play's fill just inside its top edge, clear of its label.
        val page = image[play.left.toInt() - 8, middle]
        val fill = image[((play.left + play.right) / 2).toInt(), top + 3]
        val half = fill.distanceTo(page) / 2
        fun filled(x: Int, y: Int) = image[x, y].distanceTo(page) > half
        fun rowsAt(x: Int) = (top until bottom).count { filled(x, it) }
        // The fill's first and last columns along the middle row.
        val first = (play.left.toInt() until play.right.toInt()).first { filled(it, middle) }
        val last = (chevron.right.toInt() - 1 downTo chevron.left.toInt()).first { filled(it, middle) }
        return rowsAt(first) to rowsAt(last)
    }

    @Test
    fun onTvTheFocusedHalfGrowsWithTheWholeCapsule() {
        for (half in Half.entries) {
            val shot = tvCapsule(half)
            val play = shot.top(shot.play.right.toInt() - 6)
            val chevron = shot.top(shot.chevron.left.toInt() + 6)
            assertTrue(abs(play - chevron) <= 1, "$half focused: Play's fill starts at row $play beside the join, the chevron's at row $chevron")
        }
    }

    @Test
    fun onTvTheCapsuleGrowsWhicheverHalfIsFocused() {
        for (half in Half.entries) {
            val shot = tvCapsule(half)
            val laidOut = shot.play.top.toInt()
            val drawn = shot.top(shot.chevron.left.toInt() - 6)
            assertTrue(drawn <= laidOut - 2, "$half focused: the capsule's fill starts at row $drawn beside the join, laid out from row $laidOut")
        }
    }

    @Test
    fun onTvNoHairlineSplitsAFocusedCapsule() {
        for (half in Half.entries) {
            val shot = tvCapsule(half)
            val join = shot.chevron.left.toInt()
            for (x in join - 4..join + 8) {
                val off = shot.image[x, shot.middle].distanceTo(shot.image[x, shot.upper])
                assertTrue(off <= 0.05f, "$half focused: column $x differs by $off between the middle row and the upper one")
            }
        }
    }

    private enum class Half { PLAY, CHEVRON }

    private inner class Shot(val image: PixelMap, val play: Rect, val chevron: Rect) {
        val middle = ((play.top + play.bottom) / 2).toInt()
        val upper = (play.top + play.height * 0.15f).toInt()
        private val page = image[4, 4]
        private val threshold = minOf(
            image[((play.left + play.right) / 2).toInt(), play.top.toInt() + 3].distanceTo(page),
            image[((chevron.left + chevron.right) / 2).toInt(), chevron.top.toInt() + 3].distanceTo(page),
        ) / 2

        fun top(x: Int): Int = (0 until image.height).first { image[x, it].distanceTo(page) > threshold }
    }

    private fun tvCapsule(half: Half): Shot {
        val placed = mutableMapOf<String, Rect>()
        val probe = object : LayoutProbe {
            override fun place(name: String, bounds: Rect?) {
                if (bounds != null) placed[name] = bounds
            }
        }
        val play = FocusRequester()
        var pixels: PixelMap? = null
        runComposeUiTest {
            setContent {
                val fixture = remember { DetailFixture.movie(tv = true) }
                val owner = remember {
                    object : NavigationEventDispatcherOwner {
                        override val navigationEventDispatcher = NavigationEventDispatcher()
                    }
                }
                CompositionLocalProvider(
                    LocalDensity provides Density(2f),
                    LocalNavigationEventDispatcherOwner provides owner,
                    LocalAppearance provides Appearance.of(AppearanceSettings(), FormFactor.TV, supporterUnlocked = false),
                    LocalLayoutProbe provides probe,
                    LocalFocusVisibility provides FocusVisibility(true),
                ) {
                    PlezyTheme {
                        Box(Modifier.size(DpSize(400.dp, 120.dp))) {
                            AdaptiveLayout(FormFactor.TV) {
                                OverlayHostBox {
                                    Box(Modifier.padding(24.dp)) {
                                        val state by fixture.store.state.collectAsState()
                                        PlaySplitButton(state.actions, fixture.store, rememberFocusMemory(), play)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            runOnIdle { play.requestFocus() }
            if (half == Half.CHEVRON) onNode(hasContentDescription(T.mediaMenu.playVersion)).requestFocus()
            mainClock.advanceTimeBy(1_000)
            waitForIdle()
            pixels = onRoot().captureToImage().toPixelMap()
        }
        return Shot(pixels!!, placed.getValue("detail.play"), placed.getValue("detail.versions"))
    }

    private fun Color.distanceTo(other: Color): Float = abs(red - other.red) + abs(green - other.green) + abs(blue - other.blue)
}
