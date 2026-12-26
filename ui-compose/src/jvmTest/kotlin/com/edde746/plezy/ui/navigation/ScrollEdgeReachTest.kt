package com.edde746.plezy.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.edde746.plezy.ui.colourAt
import com.edde746.plezy.ui.theme.PlezyTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A shown scroll edge reaches under the rail beside it, also in a window padded at its start (a display cutout), but
 * not over a split screen's list when it starts beside that, either way round.
 */
@OptIn(ExperimentalTestApi::class)
class ScrollEdgeReachTest {
    @Test
    fun aPanesScrollEdgeLeavesTheListBesideItAlone() = runComposeUiTest {
        show(LayoutDirection.Ltr, listWidth = 100)
        assertEquals("red", colourAt(200, 10), "the list's top row beside the pane")
        assertEquals("none", colourAt(300, 10), "the pane's own scroll edge")
    }

    @Test
    fun aPanesScrollEdgeLeavesTheListBesideItAloneRightToLeft() = runComposeUiTest {
        show(LayoutDirection.Rtl, listWidth = 100)
        assertEquals("red", colourAt(270, 10), "the list's top row beside the pane")
        assertEquals("none", colourAt(100, 10), "the pane's own scroll edge")
    }

    @Test
    fun aScrollEdgeBesideTheRailReachesUnderIt() = runComposeUiTest {
        show(LayoutDirection.Ltr, listWidth = 0)
        assertEquals("none", colourAt(70, 10), "under the rail")
        assertEquals("none", colourAt(300, 10), "the screen's own scroll edge")
    }

    @Test
    fun aScrollEdgeBesideTheRailReachesUnderItRightToLeft() = runComposeUiTest {
        show(LayoutDirection.Rtl, listWidth = 0)
        assertEquals("none", colourAt(330, 10), "under the rail")
        assertEquals("none", colourAt(100, 10), "the screen's own scroll edge")
    }

    /**
     * A 432 dp window padded 32 dp at its start: an 80 dp red rail, then the screen's place holding a red list
     * [listWidth] wide and a blue pane whose 40 dp top has a shown scroll edge.
     */
    private fun ComposeUiTest.show(direction: LayoutDirection, listWidth: Int) {
        val side = SideNavigation(80.dp, 80.dp) { false }
        setContent {
            PlezyTheme {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    Box(Modifier.size(432.dp, 300.dp).padding(start = 32.dp)) {
                        Box(Modifier.width(80.dp).fillMaxHeight().background(Color.Red))
                        Row(Modifier.fillMaxSize().padding(start = 80.dp).onPlaced { side.place = it }) {
                            CompositionLocalProvider(LocalSideNavigation provides side) {
                                if (listWidth > 0) Box(Modifier.width(listWidth.dp).fillMaxHeight().background(Color.Red))
                                Box(Modifier.weight(1f).fillMaxHeight().background(Color.Blue)) {
                                    Box(Modifier.fillMaxWidth().height(40.dp).scrollEdge { true })
                                }
                            }
                        }
                    }
                }
            }
        }
        waitForIdle()
        mainClock.advanceTimeBy(500)
    }
}
