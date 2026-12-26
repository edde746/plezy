package com.edde746.plezy.ui.detail

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.Dp
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.MutableState
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.presentation.theme.Appearance
import com.edde746.plezy.presentation.theme.AppearanceSettings
import com.edde746.plezy.ui.adaptive.AdaptiveLayout
import com.edde746.plezy.ui.backOwner
import com.edde746.plezy.ui.components.OverlayHostBox
import com.edde746.plezy.ui.probe.LayoutProbe
import com.edde746.plezy.ui.probe.LocalLayoutProbe
import com.edde746.plezy.ui.theme.LocalAppearance
import com.edde746.plezy.ui.theme.PlezyTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A phone's detail as it scrolls: the bar over its top stays hidden while the title shows and shows the title once it
 * has gone under the back button, laid over the page, the back button staying on it.
 */
@OptIn(ExperimentalTestApi::class)
class DetailTitleBarTest {
    private val placed = mutableMapOf<String, Rect>()
    private val probe = LayoutProbe { name, bounds -> if (bounds == null) placed.remove(name) else placed[name] = bounds }

    @Test
    fun theTitleBarShowsOnceTheTitleHasScrolledUnderBackWithBackOnIt() = runComposeUiTest {
        // Enough episodes for the page to scroll its title well past the bar.
        detail(DetailFixture.show(tv = false, episodes = 12))
        val title = checkNotNull(placed["detail.title"])
        assertNull(placed["detail.titleBar"], "the bar shows over the title")
        assertNotNull(placed["detail.back"])
        assertNotNull(placed["detail.play"])

        onRoot().performTouchInput { swipeUp(startY = bottom - 20f, endY = title.bottom, durationMillis = 1000) }
        waitForIdle()

        val bar = assertNotNull(placed["detail.titleBar"], "no bar once the title has gone")
        val back = assertNotNull(placed["detail.back"], "the back button left the bar")
        assertEquals(0f, bar.top)
        assertTrue(back.top >= bar.top && back.bottom <= bar.bottom, "back $back outside the bar $bar")
    }

    /**
     * A page that scrolls only a little, in windows of many heights: at its end the bar is either gone (the page
     * doesn't scroll its title under it) or whole (the title has gone all of the bar's 40 dp fade under it), never half.
     */
    @Test
    fun aShortPageRestsWithTheBarWholeOrGone() = runComposeUiTest {
        val height = mutableStateOf(600.dp)
        detail(DetailFixture.movie(tv = false, overview = "A linguist works with the military."), height)
        for (h in 600..1200 step 25) {
            height.value = h.dp
            waitForIdle()
            repeat(3) { onRoot().performTouchInput { swipeUp(startY = bottom - 20f, endY = top + 20f, durationMillis = 400) } }
            waitForIdle()
            val title = placed["detail.title"]
            val under = with(density) { (BackButtonSpace - 40.dp).toPx() }
            if (placed["detail.titleBar"] != null && title != null) assertTrue(title.bottom <= under + 1, "at $h dp the page rests with its title at ${title.bottom}, the bar half shown")
            repeat(3) { onRoot().performTouchInput { swipeDown(startY = top + 20f, endY = bottom - 20f, durationMillis = 200) } }
            waitForIdle()
        }
    }

    /**
     * A page given room for its title in a window it just overflows, then in one so short its hero and its end can't
     * show together: at its end no room is left under its last section.
     */
    @Test
    fun theTitlesRoomGoesOnceThePageIsLongerThanIt() = runComposeUiTest {
        // The page overflows this window by a few dp: its title gets most of its room at the foot.
        val height = mutableStateOf(700.dp)
        detail(DetailFixture.movie(tv = false, overview = "A linguist works with the military."), height)
        toEnd()
        height.value = 360.dp
        waitForIdle()
        toEnd()
        val list = checkNotNull(placed["detail.list"])
        val info = checkNotNull(placed["detail.info"]) { "the page's end isn't in view" }
        // The list's own foot padding (twice a phone's 16 dp section spacing) and no more.
        val foot = with(density) { 40.dp.toPx() }
        assertTrue(list.bottom - info.bottom <= foot, "${list.bottom - info.bottom} px under the last section")
    }

    private fun ComposeUiTest.toEnd() {
        repeat(4) { onRoot().performTouchInput { swipeUp(startY = bottom - 20f, endY = top + 20f, durationMillis = 400) } }
        waitForIdle()
    }

    private fun ComposeUiTest.detail(fixture: DetailFixture, height: MutableState<Dp> = mutableStateOf(760.dp)) {
        setContent {
            val owner = remember { backOwner() }
            CompositionLocalProvider(
                LocalNavigationEventDispatcherOwner provides owner,
                LocalAppearance provides Appearance.of(AppearanceSettings(), FormFactor.HANDHELD, supporterUnlocked = false),
                LocalLayoutProbe provides probe,
            ) {
                PlezyTheme {
                    Box(Modifier.size(411.dp, height.value)) {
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
