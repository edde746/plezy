package com.edde746.plezy.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.presentation.navigation.TopLevelDestination
import com.edde746.plezy.presentation.probeName
import com.edde746.plezy.presentation.theme.Appearance
import com.edde746.plezy.presentation.theme.AppearanceSettings
import com.edde746.plezy.ui.adaptive.AdaptiveLayout
import com.edde746.plezy.ui.components.OverlayHostBox
import com.edde746.plezy.ui.components.PlezyButton
import com.edde746.plezy.ui.components.SystemBackHandler
import com.edde746.plezy.ui.components.backOnKeyUp
import com.edde746.plezy.ui.icons.PlezyIcons
import com.edde746.plezy.ui.probe.FocusedProbe
import com.edde746.plezy.ui.probe.LayoutProbe
import com.edde746.plezy.ui.probe.LocalLayoutProbe
import com.edde746.plezy.ui.probe.layoutProbe
import com.edde746.plezy.ui.theme.LocalAppearance
import com.edde746.plezy.ui.theme.PlezyTheme
import dev.edde746.focus.LocalScreenFocus
import dev.edde746.focus.RestoreFocus
import dev.edde746.focus.ScreenFocus
import dev.edde746.focus.arrowKeyFocus
import dev.edde746.focus.focusGate
import dev.edde746.focus.rememberFocus
import dev.edde746.focus.rememberFocusMemory
import java.util.concurrent.ConcurrentHashMap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Pinned libraries, expandable TV unpinned libraries, optional Search-at-top ordering, and Back focus restoration
 * after pinned libraries change across both the desktop rail and the TV sidebar.
 */
@OptIn(ExperimentalTestApi::class)
class SidebarPinnedLibrariesTest {
    @Test
    fun searchAtTopMovesSearchAboveHomeOnRailAndTv() {
        for ((formFactor, size) in listOf(FormFactor.DESKTOP to (1280 to 800), FormFactor.TV to (960 to 540))) {
            for (searchAtTop in listOf(false, true)) runComposeUiTest {
                val placed = ConcurrentHashMap<String, Rect>()
                val probe = LayoutProbe { name, bounds -> if (bounds == null) placed.remove(name) else placed[name] = bounds }
                setContent {
                    CompositionLocalProvider(LocalLayoutProbe provides probe) {
                        PlezyTheme {
                            Box(Modifier.size(size.first.dp, size.second.dp)) {
                                AdaptiveLayout(formFactor) {
                                    NavigationScaffold(
                                        destinations = TopLevelDestination.entries,
                                        selected = TopLevelDestination.HOME,
                                        onSelect = {},
                                        showNavigation = true,
                                        searchAtTop = searchAtTop,
                                    ) {
                                        Box(Modifier.fillMaxSize())
                                    }
                                }
                            }
                        }
                    }
                }
                waitForIdle()
                val homeTop = checkNotNull(placed["nav.${TopLevelDestination.HOME.probeName}"]).top
                val searchTop = checkNotNull(placed["nav.${TopLevelDestination.SEARCH.probeName}"]).top
                if (searchAtTop) {
                    assertTrue(searchTop < homeTop, "$formFactor: expected Search above Home when searchAtTop=true")
                } else {
                    assertTrue(homeTop < searchTop, "$formFactor: expected Home above Search when searchAtTop=false")
                }
            }
        }
    }

    @Test
    fun pinnedLibrariesSitUnderHomeAndSyncPinnedKeysRestoresBackFocus() {
        for ((formFactor, backKey) in listOf(FormFactor.DESKTOP to Key.Escape, FormFactor.TV to Key.Back)) runComposeUiTest {
            val placed = ConcurrentHashMap<String, Rect>()
            var focusedName: String? = null
            val probe = object : LayoutProbe {
                override fun place(name: String, bounds: Rect?) {
                    if (bounds == null) placed.remove(name) else placed[name] = bounds
                }

                override fun focus(name: String, focused: Boolean) {
                    if (focused) focusedName = name else if (focusedName == name) focusedName = null
                }
            }
            var pinnedKeys by mutableStateOf(listOf("srv:movies", "srv:shows"))
            setContent {
                val owner = remember {
                    object : NavigationEventDispatcherOwner {
                        override val navigationEventDispatcher = NavigationEventDispatcher()
                    }
                }
                val pinned = pinnedKeys.map { key ->
                    PinnedLibraryNavItem(
                        globalKey = key,
                        title = if (key == "srv:movies") "Movies" else "Shows",
                        icon = PlezyIcons.VideoLibrary,
                        selected = key == "srv:movies",
                        onClick = {},
                    )
                }
                CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner, LocalLayoutProbe provides probe) {
                    PlezyTheme {
                        Box(Modifier.size(960.dp, 540.dp)) {
                            AdaptiveLayout(formFactor, Modifier.arrowKeyFocus()) {
                                Box(Modifier.fillMaxSize().backOnKeyUp(escapeIsBack = { true }, onEscape = {})) {
                                    SystemBackHandler {}
                                    NavigationScaffold(
                                        destinations = TopLevelDestination.entries,
                                        selected = TopLevelDestination.LIBRARIES,
                                        onSelect = {},
                                        showNavigation = true,
                                        pinnedLibraries = pinned,
                                    ) {
                                        Box(Modifier.fillMaxSize()) {
                                            PlezyButton(
                                                "Content",
                                                onClick = {},
                                                modifier = Modifier.padding(start = 48.dp, top = 120.dp).layoutProbe("screen.content"),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            waitForIdle()
            val homeTop = checkNotNull(placed["nav.home"]).top
            val pinned0Top = checkNotNull(placed["nav.pinned.0"]).top
            val pinned1Top = checkNotNull(placed["nav.pinned.1"]).top
            val librariesTop = checkNotNull(placed["nav.libraries"]).top
            assertTrue(homeTop < pinned0Top && pinned0Top < pinned1Top && pinned1Top < librariesTop, "$formFactor: pinned libraries must sit between Home and Libraries")

            onNodeWithText("Content").requestFocus()
            waitForIdle()
            assertEquals("screen.content", focusedName)

            press(backKey)
            assertEquals("nav.pinned.0", focusedName, "$formFactor: Back should enter the selected pinned library")
            press(Key.DirectionDown)
            assertEquals("nav.pinned.1", focusedName)
            press(Key.DirectionRight)
            assertEquals("screen.content", focusedName)

            press(backKey)
            assertEquals("nav.pinned.1", focusedName, "$formFactor: Back should remember the last focused pinned library")
            press(Key.DirectionRight)
            assertEquals("screen.content", focusedName)

            // Unpin Shows while focus is on the screen: syncPinnedKeys clears the detached key so Back falls back to entry.
            pinnedKeys = listOf("srv:movies")
            waitForIdle()
            press(backKey)
            assertEquals("nav.pinned.0", focusedName, "$formFactor: Back should fall back to the active pinned library after unpinning")
        }
    }

    @Test
    fun tvUnpinnedLibrariesExpandWhileOpenAndPinToggleKeepsFocusInSidebar() = runComposeUiTest {
        val probe = FocusedProbe()
        var pinnedKeys by mutableStateOf(listOf("srv:movies"))
        val allLibraries = listOf("srv:movies" to "Movies", "srv:shows" to "Shows")
        setContent {
            val owner = remember {
                object : NavigationEventDispatcherOwner {
                    override val navigationEventDispatcher = NavigationEventDispatcher()
                }
            }
            val pinned = pinnedKeys.mapNotNull { key ->
                val title = allLibraries.firstOrNull { it.first == key }?.second ?: return@mapNotNull null
                PinnedLibraryNavItem(
                    globalKey = key,
                    title = title,
                    icon = PlezyIcons.VideoLibrary,
                    selected = false,
                    onClick = {},
                    onLongClick = { pinnedKeys = pinnedKeys.filterNot { it == key } },
                )
            }
            val unpinned = allLibraries.filterNot { it.first in pinnedKeys }.map { (key, title) ->
                PinnedLibraryNavItem(
                    globalKey = key,
                    title = title,
                    icon = PlezyIcons.VideoLibrary,
                    selected = false,
                    onClick = {},
                    onLongClick = { pinnedKeys = pinnedKeys + key },
                )
            }
            CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner, LocalLayoutProbe provides probe) {
                PlezyTheme {
                    Box(Modifier.size(960.dp, 540.dp)) {
                        AdaptiveLayout(FormFactor.TV, Modifier.arrowKeyFocus()) {
                            OverlayHostBox {
                                NavigationScaffold(
                                    destinations = TopLevelDestination.entries,
                                    selected = TopLevelDestination.HOME,
                                    onSelect = {},
                                    showNavigation = true,
                                    pinnedLibraries = pinned,
                                    unpinnedLibraries = unpinned,
                                ) {
                                    Box(Modifier.fillMaxSize()) {
                                        PlezyButton("Content", onClick = {}, modifier = Modifier.padding(start = 48.dp, top = 120.dp).layoutProbe("screen.content"))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        onNodeWithText("Content").requestFocus()
        waitForIdle()
        onAllNodesWithText("Shows").assertCountEquals(0)

        press(Key.DirectionLeft)
        assertEquals("nav.home", probe.focused)
        onNodeWithText("Shows").assertIsDisplayed()

        // Unpin Movies from inside the open sidebar: focus moves cleanly to Movies in the unpinned list without collapsing.
        press(Key.DirectionDown)
        assertEquals("nav.pinned.0", probe.focused)
        onRoot().performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.F10) } }
        waitForIdle()
        assertEquals(emptyList(), pinnedKeys)
        assertEquals("nav.library.0", probe.focused, "unpinning Movies should keep focus on Movies under Libraries")
        onNodeWithText("Shows").assertIsDisplayed()

        // Pin Movies back: focus follows it back under Home without collapsing the sidebar.
        onRoot().performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.F10) } }
        waitForIdle()
        assertEquals(listOf("srv:movies"), pinnedKeys)
        assertEquals("nav.pinned.0", probe.focused, "pinning Movies should move focus to Movies under Home")
        onNodeWithText("Shows").assertIsDisplayed()
    }

    @Test
    fun tvReselectingActiveDestinationRestoresScreenFocusOpener() = runComposeUiTest {
        setContent {
            val owner = remember {
                object : NavigationEventDispatcherOwner {
                    override val navigationEventDispatcher = NavigationEventDispatcher()
                }
            }
            CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner) {
                PlezyTheme {
                    Box(Modifier.size(960.dp, 540.dp)) {
                        AdaptiveLayout(FormFactor.TV, Modifier.arrowKeyFocus()) {
                            CompositionLocalProvider(LocalAppearance provides Appearance.of(AppearanceSettings(), FormFactor.TV, supporterUnlocked = false)) {
                                OverlayHostBox {
                                    NavigationScaffold(
                                        destinations = TopLevelDestination.entries,
                                        selected = TopLevelDestination.HOME,
                                        onSelect = {},
                                        showNavigation = true,
                                        atRoot = true,
                                    ) {
                                        val screen = remember { ScreenFocus { true } }
                                        Box(Modifier.fillMaxSize().then(screen.modifier).focusGate { true }) {
                                            CompositionLocalProvider(LocalScreenFocus provides screen) {
                                                val memory = rememberFocusMemory()
                                                Column {
                                                    PlezyButton(FIRST, {}, Modifier.rememberFocus(memory, FIRST))
                                                    PlezyButton(SECOND, {}, Modifier.rememberFocus(memory, SECOND))
                                                }
                                                RestoreFocus(memory, ready = true, fallback = FIRST)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        waitForIdle()
        onNodeWithText(FIRST).assertIsFocused()
        press(Key.DirectionDown)
        onNodeWithText(SECOND).assertIsFocused()

        press(Key.DirectionLeft)
        onNodeWithText(SECOND).assertIsNotFocused()
        press(Key.Enter)
        onNodeWithText(SECOND).assertIsFocused()
    }

    @Test
    fun desktopRailRightClickUnpinsPinnedLibrary() = runComposeUiTest {
        val unpinned = mutableListOf<String>()
        setContent {
            PlezyTheme {
                Box(Modifier.size(1280.dp, 800.dp)) {
                    AdaptiveLayout(FormFactor.DESKTOP) {
                        NavigationScaffold(
                            destinations = TopLevelDestination.entries,
                            selected = TopLevelDestination.HOME,
                            onSelect = {},
                            showNavigation = true,
                            pinnedLibraries = listOf(
                                PinnedLibraryNavItem(
                                    globalKey = "srv:movies",
                                    title = "Movies",
                                    icon = PlezyIcons.VideoLibrary,
                                    selected = false,
                                    onClick = {},
                                    onLongClick = { unpinned += "srv:movies" },
                                ),
                            ),
                        ) {
                            Box(Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
        waitForIdle()
        onNodeWithText("Movies").performMouseInput { rightClick() }
        waitForIdle()
        assertEquals(listOf("srv:movies"), unpinned)
    }

    private fun ComposeUiTest.press(key: Key) {
        onRoot().performKeyInput { pressKey(key) }
        waitForIdle()
    }

    private companion object {
        const val FIRST = "First Card"
        const val SECOND = "Second Card"
    }
}
