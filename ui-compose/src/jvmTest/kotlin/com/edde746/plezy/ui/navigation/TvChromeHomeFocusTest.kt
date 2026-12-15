package com.edde746.plezy.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.onNodeWithText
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
import dev.edde746.focus.LocalScreenFocus
import dev.edde746.focus.RestoreFocus
import dev.edde746.focus.ScreenFocus
import dev.edde746.focus.arrowKeyFocus
import dev.edde746.focus.focusGate
import dev.edde746.focus.rememberFocus
import dev.edde746.focus.rememberFocusMemory
import com.edde746.plezy.ui.theme.LocalAppearance
import com.edde746.plezy.ui.theme.PlezyTheme
import kotlin.test.Test

/**
 * On TV, Home opens with focus on its first item, beside the navigation column, while the column changes under it as
 * the app starts (the highlight settling): the column never takes it. Right from the column goes back to the item focus
 * left the screen from, not to the screen's first.
 */
@OptIn(ExperimentalTestApi::class)
class TvChromeHomeFocusTest {
    private var ready by mutableStateOf(false)
    private var highlighted by mutableStateOf<TopLevelDestination?>(null)

    @Test
    fun homeOpensWithFocusOnItsFirstItemWhileTheColumnChanges() = runComposeUiTest {
        app()
        highlighted = TopLevelDestination.HOME
        waitForIdle()
        ready = true
        waitForIdle()
        onNodeWithText(FIRST).assertIsFocused()

        for (destination in listOf(TopLevelDestination.LIBRARIES, null, TopLevelDestination.HOME)) {
            highlighted = destination
            waitForIdle()
            onNodeWithText(FIRST).assertIsFocused()
        }
    }

    @Test
    fun rightFromTheColumnGoesBackToTheItemFocusLeftFrom() = runComposeUiTest {
        ready = true
        highlighted = TopLevelDestination.HOME
        app()
        waitForIdle()
        onNodeWithText(FIRST).assertIsFocused()
        onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        onNodeWithText(SECOND).assertIsFocused()

        onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
        onNodeWithText(SECOND).assertIsNotFocused()
        onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        waitForIdle()
        onNodeWithText(SECOND).assertIsFocused()
    }

    /** The TV navigation column beside Home, whose items come once it is [ready]. */
    private fun ComposeUiTest.app() = setContent {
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
                                    selected = highlighted,
                                    onSelect = {},
                                    showNavigation = true,
                                    atRoot = true,
                                ) {
                                    val screen = remember { ScreenFocus { true } }
                                    Box(Modifier.fillMaxSize().then(screen.modifier).focusGate { true }) {
                                        CompositionLocalProvider(LocalScreenFocus provides screen) {
                                            val memory = rememberFocusMemory()
                                            if (ready) {
                                                Column {
                                                    PlezyButton(FIRST, {}, Modifier.rememberFocus(memory, FIRST))
                                                    PlezyButton(SECOND, {}, Modifier.rememberFocus(memory, SECOND))
                                                }
                                            }
                                            RestoreFocus(memory, ready = ready, fallback = FIRST)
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

    private companion object {
        const val FIRST = "Resume Movie"
        const val SECOND = "Maestro Show"
    }
}
