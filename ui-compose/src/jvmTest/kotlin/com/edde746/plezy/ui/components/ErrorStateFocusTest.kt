package com.edde746.plezy.ui.components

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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.presentation.navigation.TopLevelDestination
import com.edde746.plezy.presentation.theme.Appearance
import com.edde746.plezy.presentation.theme.AppearanceSettings
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.adaptive.AdaptiveLayout
import com.edde746.plezy.ui.backOwner
import com.edde746.plezy.ui.navigation.NavigationScaffold
import com.edde746.plezy.ui.probe.FocusedProbe
import com.edde746.plezy.ui.probe.LocalLayoutProbe
import com.edde746.plezy.ui.theme.LocalAppearance
import com.edde746.plezy.ui.theme.PlezyTheme
import dev.edde746.focus.LocalScreenFocus
import dev.edde746.focus.ScreenFocus
import dev.edde746.focus.arrowKeyFocus
import dev.edde746.focus.focusGate
import dev.edde746.focus.rememberFocus
import dev.edde746.focus.rememberFocusMemory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** An error's Retry takes the focus a remote needs, but not from a field or the navigation the user is on. */
@OptIn(ExperimentalTestApi::class)
class ErrorStateFocusTest {
    private var failed by mutableStateOf(false)
    private var field by mutableStateOf(false)
    private val probe = FocusedProbe()

    @Test
    fun retryTakesFocusWhereNothingHasIt() = runComposeUiTest {
        app()
        fail()
        onNodeWithText(T.common.retry).assertIsFocused()
    }

    @Test
    fun retryTakesFocusAgainWhenItFailsAgain() = runComposeUiTest {
        app()
        fail()
        onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        waitForIdle()
        fail()
        onNodeWithText(T.common.retry).assertIsFocused()
    }

    @Test
    fun aSearchFieldKeepsFocusAsItsSearchFails() = runComposeUiTest {
        field = true
        app()
        onNode(hasSetTextAction()).requestFocus()
        fail()
        onNode(hasSetTextAction()).assertIsFocused()
    }

    @Test
    fun theNavigationKeepsFocusAsTheScreenFails() = runComposeUiTest {
        field = true
        app()
        onNode(hasSetTextAction()).requestFocus()
        onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
        waitForIdle()
        val item = probe.focused
        assertTrue(item?.startsWith("nav.") == true, "Left went to $item")
        fail()
        assertEquals(item, probe.focused)
    }

    private fun ComposeUiTest.fail() {
        failed = true
        waitForIdle()
    }

    /** The TV navigation column on Home and a screen that loads until it [failed], under a search field where [field]. */
    private fun ComposeUiTest.app() {
        setContent {
            val owner = remember { backOwner() }
            CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner, LocalLayoutProbe provides probe) {
                PlezyTheme {
                    Box(Modifier.size(960.dp, 540.dp)) {
                        AdaptiveLayout(FormFactor.TV, Modifier.arrowKeyFocus()) {
                            CompositionLocalProvider(LocalAppearance provides Appearance.of(AppearanceSettings(), FormFactor.TV, supporterUnlocked = false)) {
                                OverlayHostBox {
                                    NavigationScaffold(TopLevelDestination.entries, TopLevelDestination.HOME, onSelect = {}, showNavigation = true) {
                                        val screen = remember { ScreenFocus { true } }
                                        Box(Modifier.fillMaxSize().then(screen.modifier).focusGate { true }) {
                                            CompositionLocalProvider(LocalScreenFocus provides screen) {
                                                val memory = rememberFocusMemory()
                                                Column {
                                                    if (field) SearchField("", "Search", {}, { false }, "field", "clear", fieldModifier = Modifier.rememberFocus(memory, "field"))
                                                    if (failed) ErrorState("It failed", onRetry = { failed = false }) else LoadingState()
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
        }
        waitForIdle()
    }
}
