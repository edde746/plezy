package com.edde746.plezy.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.presentation.navigation.NavigationTabs
import com.edde746.plezy.presentation.navigation.TopLevelDestination
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.adaptive.AdaptiveLayout
import com.edde746.plezy.ui.components.OverlayHostBox
import com.edde746.plezy.ui.theme.PlezyTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Holding the phone bar's Libraries item: its hold, never a pick; a tap picks at once; no other item and no rail holds. */
@OptIn(ExperimentalTestApi::class)
class LibrariesHoldTest {
    private var holds = 0
    private val picked = mutableListOf<TopLevelDestination>()

    private fun ComposeUiTest.bar(width: Dp = 411.dp) = setContent {
        PlezyTheme {
            Box(Modifier.size(width, 891.dp)) {
                AdaptiveLayout(FormFactor.HANDHELD) {
                    OverlayHostBox {
                        NavigationScaffold(
                            NavigationTabs.visible(offline = false, hasExplore = false, hasLiveTv = false, downloads = true),
                            TopLevelDestination.HOME,
                            onSelect = { picked += it },
                            showNavigation = true,
                            onLibrariesHold = { holds++ },
                        ) { Box(Modifier.fillMaxSize()) }
                    }
                }
            }
        }
    }

    private fun ComposeUiTest.item(destination: TopLevelDestination): SemanticsNodeInteraction =
        onNode(hasClickAction() and hasText(destination.label))

    @Test
    fun aHeldLibrariesItemHoldsAndIsNotPicked() = runComposeUiTest {
        bar()
        item(TopLevelDestination.LIBRARIES).performTouchInput { longClick() }
        runOnIdle {
            assertEquals(1, holds)
            assertEquals(emptyList(), picked, "the held press's release picked Libraries too")
        }
    }

    @Test
    fun aTapOnLibrariesPicksItAtOnceAndHoldsNothing() = runComposeUiTest {
        bar()
        mainClock.autoAdvance = false
        item(TopLevelDestination.LIBRARIES).performTouchInput { click() }
        mainClock.advanceTimeByFrame()
        assertEquals(listOf(TopLevelDestination.LIBRARIES), picked, "the tap waited")
        mainClock.advanceTimeBy(1_000)
        assertEquals(0, holds)
    }

    @Test
    fun holdingAnotherItemHoldsNothing() = runComposeUiTest {
        bar()
        for (destination in listOf(TopLevelDestination.HOME, TopLevelDestination.DOWNLOADS, TopLevelDestination.SEARCH)) {
            item(destination).performTouchInput { longClick() }
            assertNull(item(destination).fetchSemanticsNode().config.getOrNull(SemanticsActions.OnLongClick), "${destination.label} offers a hold")
        }
        runOnIdle { assertEquals(0, holds) }
    }

    @Test
    fun screenReadersOfferTheHoldAsSelectLibrary() = runComposeUiTest {
        bar()
        val action = item(TopLevelDestination.LIBRARIES).fetchSemanticsNode().config.getOrNull(SemanticsActions.OnLongClick)
        assertEquals(T.libraries.selectLibrary, action?.label)
        item(TopLevelDestination.LIBRARIES).performSemanticsAction(SemanticsActions.OnLongClick)
        runOnIdle {
            assertEquals(1, holds)
            assertEquals(emptyList(), picked)
        }
    }

    @Test
    fun theRailsLibrariesItemHoldsNothing() = runComposeUiTest {
        bar(width = 900.dp)
        item(TopLevelDestination.LIBRARIES).performTouchInput { longClick() }
        assertNull(item(TopLevelDestination.LIBRARIES).fetchSemanticsNode().config.getOrNull(SemanticsActions.OnLongClick))
        runOnIdle { assertEquals(0, holds) }
    }
}
