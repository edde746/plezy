package com.edde746.plezy.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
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
import kotlin.test.assertTrue

/** A phone's bar ending in the running profile's item, whose menu holds Settings and what the bar has no place for. */
@OptIn(ExperimentalTestApi::class)
class NavigationProfileTest {
    /** What the bar gave the profile's menu as it last drew it: the destinations it holds, whether it is open. */
    private var menuHeld: List<TopLevelDestination> = emptyList()
    private var menuOpen = false
    private val avatarSizes = mutableListOf<Dp>()

    private val profile = BarProfile(
        name = NAME,
        avatar = { size ->
            avatarSizes += size
            Text("M")
        },
        offline = false,
        menu = { held, open, _ ->
            menuHeld = held
            menuOpen = open
        },
    )

    private fun bar(destinations: List<TopLevelDestination>, selected: () -> TopLevelDestination, labels: Boolean = true): @Composable () -> Unit =
        {
            PlezyTheme {
                Box(Modifier.size(411.dp, 891.dp)) {
                    AdaptiveLayout(FormFactor.HANDHELD) {
                        OverlayHostBox {
                            NavigationScaffold(destinations, selected(), onSelect = {}, showNavigation = true, barLabels = labels, barProfile = profile) {
                                Box(Modifier.fillMaxSize())
                            }
                        }
                    }
                }
            }
        }

    private fun ComposeUiTest.item() = onNode(hasClickAction() and hasContentDescription(T.navigation.profileMenu(NAME)))

    /**
     * With Explore shown the bar is Home, Libraries, Explore, Search and the profile; its pick opens its menu with
     * Downloads and Settings rather than showing a destination, and it shows selected while either of them does.
     */
    @Test
    fun withExploreTheProfilesMenuHoldsDownloadsAndSettings() = runComposeUiTest {
        val destinations = NavigationTabs.visible(offline = false, hasExplore = true, hasLiveTv = false, downloads = true)
        var selected by mutableStateOf(TopLevelDestination.HOME)
        setContent(bar(destinations, { selected }))
        for (shown in listOf(TopLevelDestination.HOME, TopLevelDestination.LIBRARIES, TopLevelDestination.EXPLORE, TopLevelDestination.SEARCH)) {
            assertEquals(1, onAllNodesWithText(shown.label).fetchSemanticsNodes().size, "${shown.label} isn't in the bar")
        }
        assertEquals(0, onAllNodesWithText(TopLevelDestination.DOWNLOADS.label).fetchSemanticsNodes().size, "Downloads is in the bar")
        assertEquals(0, onAllNodesWithText(TopLevelDestination.SETTINGS.label).fetchSemanticsNodes().size, "Settings is in the bar")
        item().assertIsNotSelected()
        assertTrue(!menuOpen)

        item().performClick()
        waitForIdle()
        assertTrue(menuOpen, "the profile's pick doesn't open its menu")
        assertEquals(listOf(TopLevelDestination.DOWNLOADS, TopLevelDestination.SETTINGS), menuHeld)
        assertEquals(TopLevelDestination.HOME, selected, "the profile's pick showed a destination")

        for (shown in listOf(TopLevelDestination.DOWNLOADS, TopLevelDestination.SETTINGS)) {
            selected = shown
            waitForIdle()
            item().assertIsSelected()
        }
        selected = TopLevelDestination.SEARCH
        waitForIdle()
        item().assertIsNotSelected()
    }

    /** Without Explore the bar keeps Downloads; the profile's menu holds Settings alone. */
    @Test
    fun withoutExploreTheProfilesMenuHoldsSettingsAlone() = runComposeUiTest {
        val destinations = NavigationTabs.visible(offline = false, hasExplore = false, hasLiveTv = false, downloads = true)
        setContent(bar(destinations, { TopLevelDestination.HOME }))
        assertEquals(1, onAllNodesWithText(TopLevelDestination.DOWNLOADS.label).fetchSemanticsNodes().size)
        assertEquals(0, onAllNodesWithText(TopLevelDestination.SETTINGS.label).fetchSemanticsNodes().size)
        item().performClick()
        waitForIdle()
        assertEquals(listOf(TopLevelDestination.SETTINGS), menuHeld)
    }

    /**
     * The profile's item draws its avatar icon sized and reads as its name and that it is the profile menu alone, never
     * the avatar's initial nor the name twice, with the bar's labels and without.
     */
    @Test
    fun theProfileReadsAsItsNameAndTheProfileMenu() {
        for (labels in listOf(true, false)) runComposeUiTest {
            avatarSizes.clear()
            setContent(bar(NavigationTabs.visible(offline = false, hasExplore = false, hasLiveTv = false, downloads = true), { TopLevelDestination.HOME }, labels))
            assertEquals(24.dp, avatarSizes.lastOrNull(), "labels $labels: the avatar isn't drawn icon sized")
            assertEquals(0, onAllNodesWithText("M").fetchSemanticsNodes().size, "labels $labels: the avatar's initial is read")
            val node = item().fetchSemanticsNode().config
            assertEquals(listOf(T.navigation.profileMenu(NAME)), node.getOrNull(SemanticsProperties.ContentDescription), "labels $labels")
            assertNull(node.getOrNull(SemanticsProperties.Text), "labels $labels: the profile reads its name twice")
        }
    }

    private companion object {
        const val NAME = "maestro"
    }
}
