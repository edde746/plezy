package com.edde746.plezy.ui.libraries

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.MediaLibrary
import com.edde746.plezy.presentation.libraries.HeldLibraries
import com.edde746.plezy.presentation.libraries.libraryListEntries
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.adaptive.AdaptiveLayout
import com.edde746.plezy.ui.backOwner
import com.edde746.plezy.ui.components.OverlayHostBox
import com.edde746.plezy.ui.theme.PlezyTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The library switcher a hold on the phone bar's Libraries item opens: a pick shows its library, Back and a tap outside nothing. */
@OptIn(ExperimentalTestApi::class)
class HeldLibrariesSheetTest {
    private val dispatcher = NavigationEventDispatcher()
    private val back = DirectNavigationEventInput().also { dispatcher.addInput(it) }
    private var held by mutableStateOf<HeldLibraries?>(null)
    private val picked = mutableListOf<String>()

    private fun ComposeUiTest.sheet(libraries: List<MediaLibrary>, shown: MediaLibrary) {
        held = HeldLibraries(libraryListEntries(libraries, groupByServer = true), shown.globalKey)
        setContent {
            CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides backOwner(dispatcher)) {
                PlezyTheme {
                    Box(Modifier.size(411.dp, 891.dp)) {
                        AdaptiveLayout(FormFactor.HANDHELD) {
                            OverlayHostBox {
                                HeldLibrariesSheet(held, onLibrary = { picked += it }, onDismiss = { held = null })
                            }
                        }
                    }
                }
            }
        }
    }

    private fun ComposeUiTest.entry(title: String) = onNode(hasClickAction() and hasText(title))

    @Test
    fun theLibrariesListUnderTheirServersWithTheShownOneCheckedAndAPickShowsIt() = runComposeUiTest {
        sheet(listOf(MOVIES, SHOWS, FILMS), shown = SHOWS)
        onNodeWithText(T.libraries.selectLibrary).assertExists()
        onNodeWithText("Home").assertExists()
        onNodeWithText("Away").assertExists()
        entry("Shows").assertIsSelected()
        entry("Movies").assert(!isSelected())
        entry("Films").assert(!isSelected())

        entry("Films").performClick()
        runOnIdle {
            assertEquals(listOf(FILMS.globalKey), picked)
            assertNull(held, "the pick left the switcher open")
        }
    }

    @Test
    fun backClosesItAndChangesNothing() = runComposeUiTest {
        sheet(listOf(MOVIES, SHOWS), shown = MOVIES)
        entry("Shows").assertExists()
        runOnIdle { back.backCompleted() }
        runOnIdle {
            assertNull(held)
            assertEquals(emptyList(), picked)
        }
        onNodeWithText("Shows").assertDoesNotExist()
    }

    @Test
    fun aTapOutsideClosesItAndChangesNothing() = runComposeUiTest {
        sheet(listOf(MOVIES, SHOWS), shown = MOVIES)
        onRoot().performTouchInput { click(Offset(centerX, 40f)) }
        runOnIdle {
            assertNull(held)
            assertEquals(emptyList(), picked)
        }
    }

    @Test
    fun oneLibraryIsItsOneEntry() = runComposeUiTest {
        sheet(listOf(MOVIES), shown = MOVIES)
        entry("Movies").assertIsSelected()
        assertEquals(1, onAllNodesWithText("Movies").fetchSemanticsNodes().size)
        onNodeWithText("Home").assertDoesNotExist()
    }

    private companion object {
        val MOVIES = MediaLibrary(id = "1", backend = BackendKind.JELLYFIN, title = "Movies", kind = MediaKind.MOVIE, serverId = "s1", serverName = "Home")
        val SHOWS = MediaLibrary(id = "2", backend = BackendKind.JELLYFIN, title = "Shows", kind = MediaKind.SHOW, serverId = "s1", serverName = "Home")
        val FILMS = MediaLibrary(id = "3", backend = BackendKind.PLEX, title = "Films", kind = MediaKind.MOVIE, serverId = "s2", serverName = "Away")
    }
}
