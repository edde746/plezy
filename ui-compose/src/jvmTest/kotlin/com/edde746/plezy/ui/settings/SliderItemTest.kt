package com.edde746.plezy.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.presentation.settings.SettingSliderRow
import com.edde746.plezy.ui.adaptive.AdaptiveLayout
import com.edde746.plezy.ui.components.groupShape
import com.edde746.plezy.ui.theme.PlezyTheme
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals

/** A slider row on TV: what the setting does under its title, and Left and Right of the remote moving one step each,
 * none lost to a store that lags behind. */
@OptIn(ExperimentalTestApi::class)
class SliderItemTest {
    @Test
    fun theRemoteMovesTheSliderAStepAtATime() = runComposeUiTest {
        val moved = mutableListOf<Int>()
        val focus = FocusRequester()
        var row by mutableStateOf(SettingSliderRow("brightness", "Brightness", 100.0, 0.0, 100.0, 20, "100%", null, null, caption = "What it does"))
        setContent {
            PlezyTheme {
                AdaptiveLayout(FormFactor.TV) {
                    Box { SliderItem(row, { moved += it.roundToInt() }, groupShape(0, 1), Modifier.focusRequester(focus), "slider") }
                }
            }
        }
        onNodeWithText("What it does").assertExists()
        runOnIdle { focus.requestFocus() }
        fun press(key: Key) {
            onRoot().performKeyInput { pressKey(key) }
            waitForIdle()
        }
        press(Key.DirectionLeft)
        press(Key.DirectionLeft)
        press(Key.DirectionRight)
        press(Key.DirectionLeft)
        assertEquals(listOf(95, 90, 95, 90), moved)

        // The store tells the first move only now, as it does behind a held key: the next step goes on from the last.
        row = row.copy(value = 95.0)
        waitForIdle()
        press(Key.DirectionLeft)
        assertEquals(85, moved.last())

        // Caught up, the slider takes what the store says.
        row = row.copy(value = 85.0)
        waitForIdle()
        row = row.copy(value = 40.0)
        waitForIdle()
        press(Key.DirectionLeft)
        assertEquals(35, moved.last())
    }
}
