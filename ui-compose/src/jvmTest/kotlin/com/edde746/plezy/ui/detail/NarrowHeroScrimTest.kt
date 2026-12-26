package com.edde746.plezy.ui.detail

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import coil3.SingletonImageLoader
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.presentation.theme.Appearance
import com.edde746.plezy.presentation.theme.AppearanceSettings
import com.edde746.plezy.ui.BROKEN_ART
import com.edde746.plezy.ui.RED_ART
import com.edde746.plezy.ui.adaptive.AdaptiveLayout
import com.edde746.plezy.ui.backOwner
import com.edde746.plezy.ui.colourImages
import com.edde746.plezy.ui.components.OverlayHostBox
import com.edde746.plezy.ui.theme.LocalAppearance
import com.edde746.plezy.ui.theme.PlezyTheme
import kotlin.math.roundToInt
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A phone's detail whose logo doesn't load shows its name where the logo was, over the picture dimmed as for a name: the
 * picture beside the name is dimmed, not left as it is under a logo. Without any art the name starts under Back's row.
 */
@OptIn(ExperimentalTestApi::class)
class NarrowHeroScrimTest {
    @AfterTest
    fun resetImages() {
        SingletonImageLoader.reset()
    }

    @Test
    fun aNameStandingInForABrokenLogoIsDimmedBehind() = runComposeUiTest {
        colourImages(mutableListOf())
        val fixture = DetailFixture(DetailFixture.item("movie", MediaKind.MOVIE, "Arrival") { copy(artPath = RED_ART, clearLogoPath = BROKEN_ART) }, tv = false)
        detail(fixture)
        val title = onAllNodesWithText("Arrival").onFirst().getBoundsInRoot()
        val pixels = onRoot().captureToImage().toPixelMap()
        val y = with(density) { ((title.top + title.bottom) / 2).toPx().roundToInt() }
        val red = pixels[with(density) { 4.dp.toPx().roundToInt() }, y].red
        assertTrue(red < 0.6f, "the red picture beside the name keeps $red of its red")
    }

    /** Without a picture the name starts just under Back's row, as on an iPhone, not where a picture's foot would be. */
    @Test
    fun aPageWithoutArtStartsItsNameUnderBack() = runComposeUiTest {
        colourImages(mutableListOf())
        detail(DetailFixture(DetailFixture.item("movie", MediaKind.MOVIE, "Arrival"), tv = false))
        val title = onAllNodesWithText("Arrival").onFirst().getBoundsInRoot()
        assertTrue(title.top in 68.dp..100.dp, "the name's top at ${title.top}")
    }

    private fun ComposeUiTest.detail(fixture: DetailFixture) {
        setContent {
            val owner = remember { backOwner() }
            CompositionLocalProvider(
                LocalNavigationEventDispatcherOwner provides owner,
                LocalAppearance provides Appearance.of(AppearanceSettings(), FormFactor.HANDHELD, supporterUnlocked = false),
            ) {
                PlezyTheme {
                    Box(Modifier.size(411.dp, 900.dp)) {
                        AdaptiveLayout(FormFactor.HANDHELD) {
                            OverlayHostBox {
                                val state by fixture.store.state.collectAsState()
                                DetailContent(state, fixture.intents)
                            }
                        }
                    }
                }
            }
        }
        waitForIdle()
    }
}
