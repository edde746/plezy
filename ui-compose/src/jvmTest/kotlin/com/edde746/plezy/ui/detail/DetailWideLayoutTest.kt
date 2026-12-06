package com.edde746.plezy.ui.detail

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.presentation.detail.MediaDetailUiState
import com.edde746.plezy.presentation.theme.Appearance
import com.edde746.plezy.presentation.theme.AppearanceSettings
import com.edde746.plezy.ui.adaptive.AdaptiveLayout
import com.edde746.plezy.ui.components.OverlayHostBox
import com.edde746.plezy.ui.probe.LayoutProbe
import com.edde746.plezy.ui.probe.LocalLayoutProbe
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.theme.LocalAppearance
import com.edde746.plezy.ui.theme.PlezyTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The detail on wide windows. A show's: the details' column takes the width the episodes leave, so the space between
 * it and the episodes stays the same, and its overview stays as wide while the page is narrower than where the text may
 * grow. A movie's: the rows run to the window's end while the text stays at most 720 dp wide. A show's episodes come in
 * whole once its first ones have, on narrow windows with what follows them. Drawn at a density of 0.4 so the widest
 * window fits the test's. The widths themselves are [WideColumnsTest]'s.
 */
@OptIn(ExperimentalTestApi::class)
class DetailWideLayoutTest {
    private val placed = mutableMapOf<String, Rect>()
    private val probe = LayoutProbe { name, bounds -> if (bounds == null) placed.remove(name) else placed[name] = bounds }

    @Test
    fun theDetailsColumnTakesTheWidthTheEpisodesLeaveOnAWideWindow() = runComposeUiTest {
        var width by mutableStateOf(1500.dp)
        detail(DetailFixture.show(tv = false)) { width }
        val narrower = measure()

        width = 1950.dp
        waitForIdle()
        val wider = measure()

        // Two pixels either way: at this density each of the layout's roundings can move an edge by a pixel (2.5 dp).
        assertEquals(narrower.space, wider.space, 2 / DENSITY, "the space between the details and the episodes")
        assertEquals(narrower.overview, wider.overview, 2 / DENSITY, "the overview's width")
    }

    @Test
    fun aMoviesRowsRunToTheWindowsEndWhileItsTextStaysNarrow() = runComposeUiTest {
        var width by mutableStateOf(1500.dp)
        detail(DetailFixture.movie(tv = false)) { width }
        val narrower = rows(width)

        width = 2400.dp
        waitForIdle()
        val wider = rows(width)

        for ((name, gap) in narrower) {
            assertEquals(gap, wider.getValue(name), 2 / DENSITY, "the space between $name and the window's end")
        }
        for (name in listOf("detail.overview", "detail.info")) {
            val text = checkNotNull(placed[name]) { "no $name in $placed" }.width / DENSITY
            assertTrue(text <= 720 + 2 / DENSITY, "$name is $text dp wide")
        }
    }

    /**
     * Until a show's first episodes are in, neither its season chips nor its episode rows show, nor on narrow windows
     * the cast that follows them: they come in together, so nothing under the episodes moves as they land.
     */
    @Test
    fun aShowsEpisodesComeInWholeWithWhatFollowsThemOnceItsFirstOnesHave() = runComposeUiTest {
        var width by mutableStateOf(411.dp)
        var pending by mutableStateOf(true)
        detail(DetailFixture.show(tv = false), height = 3000.dp, adjust = { it.copy(episodesPending = pending) }) { width }
        for (window in listOf(411.dp, 1500.dp)) {
            width = window
            pending = true
            waitForIdle()
            val narrow = window < WideLayoutWidth
            assertEquals(0, onAllNodesWithText("Season 1").fetchSemanticsNodes().size, "season chips while pending at $window")
            assertEquals(0, onAllNodesWithText("1. Episode 1").fetchSemanticsNodes().size, "episode rows while pending at $window")
            if (narrow) assertEquals(0, onAllNodesWithText(T.discover.cast).fetchSemanticsNodes().size, "the cast while pending at $window")

            pending = false
            waitForIdle()
            assertTrue(onAllNodesWithText("Season 1").fetchSemanticsNodes().isNotEmpty(), "no season chips at $window")
            assertTrue(onAllNodesWithText("1. Episode 1").fetchSemanticsNodes().isNotEmpty(), "no episode rows at $window")
            if (narrow) assertTrue(onAllNodesWithText(T.discover.cast).fetchSemanticsNodes().isNotEmpty(), "no cast at $window")
        }
    }

    /** In dp: the space between each of the movie's rows' ends and the window's end ([width]). */
    private fun rows(width: Dp): Map<String, Float> = listOf("detail.cast", "detail.extras").associateWith { name ->
        width.value - checkNotNull(placed[name]) { "no $name in $placed" }.right / DENSITY
    }

    /** In dp: the cast shelf's end, the episodes' start and the overview's width. */
    private data class Columns(val castEnd: Float, val episodesStart: Float, val overview: Float) {
        val space get() = episodesStart - castEnd
    }

    private fun measure(): Columns {
        val cast = checkNotNull(placed["detail.cast"]) { "no cast shelf in $placed" }
        val episodes = checkNotNull(placed["detail.episodes"]) { "no episodes in $placed" }
        val overview = checkNotNull(placed["detail.overview"]) { "no overview in $placed" }
        return Columns(cast.right / DENSITY, episodes.left / DENSITY, overview.width / DENSITY)
    }

    private fun ComposeUiTest.detail(
        fixture: DetailFixture,
        height: Dp = 1000.dp,
        adjust: (MediaDetailUiState) -> MediaDetailUiState = { it },
        width: () -> Dp,
    ) {
        setContent {
            val owner = remember {
                object : NavigationEventDispatcherOwner {
                    override val navigationEventDispatcher = NavigationEventDispatcher()
                }
            }
            CompositionLocalProvider(
                LocalNavigationEventDispatcherOwner provides owner,
                LocalAppearance provides Appearance.of(AppearanceSettings(), FormFactor.HANDHELD, supporterUnlocked = false),
                LocalLayoutProbe provides probe,
                LocalDensity provides Density(DENSITY),
            ) {
                PlezyTheme {
                    Box(Modifier.requiredSize(width(), height)) {
                        AdaptiveLayout(FormFactor.HANDHELD) {
                            OverlayHostBox {
                                val state by fixture.store.state.collectAsState()
                                DetailContent(adjust(state), fixture.intents)
                            }
                        }
                    }
                }
            }
        }
        waitForIdle()
    }

    private companion object {
        const val DENSITY = 0.4f
    }
}
