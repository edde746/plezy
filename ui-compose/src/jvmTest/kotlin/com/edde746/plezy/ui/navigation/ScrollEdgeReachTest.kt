package com.edde746.plezy.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
 * A shown scroll edge reaches under the rail beside it to the window's start edge, but not over a split screen's list
 * when it starts beside that, either way round.
 */
@OptIn(ExperimentalTestApi::class)
class ScrollEdgeReachTest {
    @Test
    fun aPanesScrollEdgeLeavesTheListBesideItAlone() = runComposeUiTest {
        show(LayoutDirection.Ltr, listWidth = 100)
        assertEquals("red", colourAt(150, 10), "the list's top row beside the pane")
        assertEquals("none", colourAt(250, 10), "the pane's own scroll edge")
    }

    @Test
    fun aPanesScrollEdgeLeavesTheListBesideItAloneRightToLeft() = runComposeUiTest {
        show(LayoutDirection.Rtl, listWidth = 100)
        assertEquals("red", colourAt(250, 10), "the list's top row beside the pane")
        assertEquals("none", colourAt(150, 10), "the pane's own scroll edge")
    }

    @Test
    fun aScrollEdgeBesideTheRailReachesUnderIt() = runComposeUiTest {
        show(LayoutDirection.Ltr, listWidth = 0)
        assertEquals("none", colourAt(40, 10), "under the rail")
    }

    @Test
    fun aScrollEdgeBesideTheRailReachesUnderItRightToLeft() = runComposeUiTest {
        show(LayoutDirection.Rtl, listWidth = 0)
        assertEquals("none", colourAt(360, 10), "under the rail")
    }

    /** A 400 dp window: an 80 dp red rail, a red list [listWidth] wide, then a pane whose 40 dp top has a shown edge. */
    private fun ComposeUiTest.show(direction: LayoutDirection, listWidth: Int) {
        setContent {
            PlezyTheme {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    Row(Modifier.size(400.dp, 300.dp)) {
                        Box(Modifier.width(80.dp).fillMaxHeight().background(Color.Red))
                        CompositionLocalProvider(LocalSideNavigation provides SideNavigation(80.dp, 80.dp) { false }) {
                            if (listWidth > 0) Box(Modifier.width(listWidth.dp).fillMaxHeight().background(Color.Red))
                            Box(Modifier.width(220.dp).height(40.dp).scrollEdge { true })
                        }
                    }
                }
            }
        }
        waitForIdle()
        mainClock.advanceTimeBy(500)
    }
}
