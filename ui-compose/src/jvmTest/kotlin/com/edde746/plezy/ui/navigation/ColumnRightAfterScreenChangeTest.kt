package com.edde746.plezy.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.presentation.navigation.TopLevelDestination
import com.edde746.plezy.presentation.theme.Appearance
import com.edde746.plezy.presentation.theme.AppearanceSettings
import com.edde746.plezy.ui.adaptive.AdaptiveLayout
import com.edde746.plezy.ui.components.OverlayHostBox
import com.edde746.plezy.ui.components.PlezyButton
import com.edde746.plezy.ui.probe.FocusedProbe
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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * On TV, one Right from the navigation column enters the screen on view when the element focus left the screen from is
 * gone with its screen (another screen showed while focus was in the column), also for a screen that keeps no focus
 * memory of its own.
 */
@OptIn(ExperimentalTestApi::class)
class ColumnRightAfterScreenChangeTest {
    private var screens by mutableStateOf(listOf(PAGE))
    private val probe = FocusedProbe()

    @Test
    fun oneRightFromTheColumnEntersAScreenShownWhileFocusWasThere() = runComposeUiTest {
        app()
        waitForIdle()
        assertEquals("page.row", probe.focused)
        press(Key.DirectionLeft)
        assertTrue(probe.focused?.startsWith("nav.") == true, "Left went to ${probe.focused}")
        screens = listOf(EDITOR)
        waitForIdle()
        assertTrue(probe.focused?.startsWith("nav.") == true, "focus left the column as the screen changed: ${probe.focused}")
        press(Key.DirectionRight)
        assertEquals("editor.line", probe.focused, "one Right from the column")
    }

    private fun ComposeUiTest.press(key: Key) {
        onRoot().performKeyInput { pressKey(key) }
        waitForIdle()
    }

    /** The TV navigation column on Settings beside [screens], the top one on view, each with its focus home and gate. */
    private fun ComposeUiTest.app() = setContent {
        val owner = remember {
            object : NavigationEventDispatcherOwner {
                override val navigationEventDispatcher = NavigationEventDispatcher()
            }
        }
        CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner, LocalLayoutProbe provides probe) {
            PlezyTheme {
                Box(Modifier.size(960.dp, 540.dp)) {
                    AdaptiveLayout(FormFactor.TV, Modifier.arrowKeyFocus()) {
                        CompositionLocalProvider(LocalAppearance provides Appearance.of(AppearanceSettings(), FormFactor.TV, supporterUnlocked = false)) {
                            OverlayHostBox {
                                NavigationScaffold(
                                    destinations = TopLevelDestination.entries,
                                    selected = TopLevelDestination.SETTINGS,
                                    onSelect = {},
                                    showNavigation = true,
                                    atRoot = false,
                                ) {
                                    Box(Modifier.fillMaxSize()) {
                                        for (name in screens) key(name) { Screen(name, onView = { screens.last() == name }) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /** [PAGE]: a row in the screen's focus memory; [EDITOR]: two buttons and no focus memory. */
    @Composable
    private fun Screen(name: String, onView: () -> Boolean) {
        val screen = remember { ScreenFocus(onView) }
        Box(Modifier.fillMaxSize().then(screen.modifier).focusGate(onView)) {
            CompositionLocalProvider(LocalScreenFocus provides screen) {
                if (name == PAGE) {
                    val memory = rememberFocusMemory()
                    PlezyButton("Theme", {}, Modifier.rememberFocus(memory, "row").layoutProbe("page.row"))
                    RestoreFocus(memory, ready = true, fallback = "row")
                } else {
                    Column {
                        PlezyButton("Name", {}, Modifier.layoutProbe("editor.line"))
                        PlezyButton("Save", {}, Modifier.layoutProbe("editor.save"))
                    }
                }
            }
        }
    }

    private companion object {
        const val PAGE = "page"
        const val EDITOR = "editor"
    }
}
