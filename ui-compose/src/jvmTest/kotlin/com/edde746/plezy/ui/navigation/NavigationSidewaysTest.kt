package com.edde746.plezy.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.presentation.navigation.TopLevelDestination
import com.edde746.plezy.presentation.probeName
import com.edde746.plezy.ui.adaptive.AdaptiveLayout
import com.edde746.plezy.ui.components.PlezyButton
import com.edde746.plezy.ui.probe.FocusedProbe
import com.edde746.plezy.ui.probe.LocalLayoutProbe
import com.edde746.plezy.ui.probe.layoutProbe
import com.edde746.plezy.ui.theme.PlezyTheme
import dev.edde746.focus.arrowKeyFocus
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The rail and the TV column lie beside the screen: Up and Down past the screen's last control stay on it, also where it
 * reaches the window's edge, past the navigation's margin, and Left goes into the navigation.
 */
@OptIn(ExperimentalTestApi::class)
class NavigationSidewaysTest {
    private val probe = FocusedProbe()

    @Test
    fun upFromTheFootOfTheWindowStaysInTheScreenBesideTheTvColumn() = runComposeUiTest {
        shell(FormFactor.TV, Alignment.BottomStart)
        press(Key.DirectionUp, "screen.content")
        press(Key.DirectionLeft, SELECTED)
    }

    @Test
    fun downFromTheTopOfTheWindowStaysInTheScreenBesideTheTvColumn() = runComposeUiTest {
        shell(FormFactor.TV, Alignment.TopStart)
        press(Key.DirectionDown, "screen.content")
        press(Key.DirectionLeft, SELECTED)
    }

    /** Down still reaches the mini-player under the screen, whose foot is the window's. */
    @Test
    fun upFromTheMiniPlayerGoesToTheScreenBesideTheRail() = runComposeUiTest {
        shell(FormFactor.DESKTOP, Alignment.TopStart, miniPlayer = true)
        press(Key.DirectionDown, "mini")
        press(Key.DirectionUp, "screen.content")
        press(Key.DirectionLeft, SELECTED)
    }

    /** A screen whose one control sits [at] an edge, focused. */
    private fun ComposeUiTest.shell(formFactor: FormFactor, at: Alignment, miniPlayer: Boolean = false) {
        setContent {
            CompositionLocalProvider(LocalLayoutProbe provides probe) {
                PlezyTheme {
                    Box(Modifier.size(960.dp, 540.dp)) {
                        AdaptiveLayout(formFactor, Modifier.arrowKeyFocus()) {
                            NavigationScaffold(
                                destinations = TopLevelDestination.entries,
                                selected = TopLevelDestination.LIBRARIES,
                                onSelect = {},
                                showNavigation = true,
                                bottomAccessory = { if (miniPlayer) PlezyButton("Mini", {}, Modifier.layoutProbe("mini")) },
                            ) {
                                Box(Modifier.fillMaxSize()) {
                                    PlezyButton(CONTENT, {}, Modifier.align(at).padding(start = 48.dp).layoutProbe("screen.content"))
                                }
                            }
                        }
                    }
                }
            }
        }
        onNodeWithText(CONTENT).requestFocus()
        waitForIdle()
    }

    private fun ComposeUiTest.press(key: Key, lands: String) {
        onRoot().performKeyInput { pressKey(key) }
        waitForIdle()
        assertEquals(lands, probe.focused, "after $key")
    }

    private companion object {
        const val CONTENT = "Content"
        val SELECTED = "nav.${TopLevelDestination.LIBRARIES.probeName}"
    }
}
