package com.edde746.plezy.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalPlatformWindowInsets
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.ui.KeyboardInsets
import com.edde746.plezy.ui.adaptive.AdaptiveLayout
import com.edde746.plezy.ui.theme.PlezyTheme
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class, InternalComposeUiApi::class)
class SearchFieldTest {
    /**
     * A phone in landscape (840 × 400 dp) with the keyboard up takes the compact field, 48 dp tall, so the results keep
     * the room above the keyboard; with the keyboard down, or on a phone held upright, however little room the keyboard
     * leaves there, the field is its full 56 dp.
     */
    @Test
    fun theFieldIsCompactWhileTheKeyboardIsUpInAShortWindow() {
        val landscape = Size(840f, 400f)
        val upright = Size(411f, 731f)
        for ((window, keyboard, tall) in listOf(Triple(landscape, 200, 48f), Triple(landscape, 0, 56f), Triple(upright, 350, 56f), Triple(upright, 0, 56f))) runSkikoComposeUiTest(window, Density(1f)) {
            setContent {
                CompositionLocalProvider(LocalPlatformWindowInsets provides KeyboardInsets { keyboard }) {
                    PlezyTheme {
                        // The app's space, above the keyboard.
                        Box(Modifier.fillMaxSize().padding(bottom = keyboard.dp)) {
                            AdaptiveLayout(FormFactor.HANDHELD) {
                                SearchField("Two", "Search", onText = {}, onSubmit = { false }, probe = "field", clearProbe = "clear", fieldModifier = Modifier.testTag("field"))
                            }
                        }
                    }
                }
            }
            val shown = with(density) { onNodeWithTag("field").fetchSemanticsNode().boundsInRoot.height.toDp() }
            assertEquals(tall, shown.value, 0.5f, "a $window window, the keyboard $keyboard high: the field is $shown tall")
        }
    }
}
