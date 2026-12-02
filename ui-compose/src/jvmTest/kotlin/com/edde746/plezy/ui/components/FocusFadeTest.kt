package com.edde746.plezy.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.ui.adaptive.AdaptiveLayout
import com.edde746.plezy.ui.focus.FocusVisibility
import com.edde746.plezy.ui.focus.LocalFocusVisibility
import com.edde746.plezy.ui.theme.PlezyTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/**
 * A control's content changes colour on the same curve as its fill: halfway through a focus change it is between its
 * resting and focused colours, never already at its new one over the old fill (a white icon on a still-white disc).
 */
@OptIn(ExperimentalTestApi::class)
class FocusFadeTest {
    @Test
    fun theContentFadesWithTheFillWhenFocusArrives() = runComposeUiTest {
        var content = Color.Unspecified
        lateinit var requester: FocusRequester
        setContent {
            PlezyTheme {
                CompositionLocalProvider(LocalFocusVisibility provides FocusVisibility(true)) {
                    AdaptiveLayout(FormFactor.TV) {
                        requester = remember { FocusRequester() }
                        PlezySurface({}, Modifier.size(48.dp).focusRequester(requester)) {
                            val color = LocalContentColor.current
                            SideEffect { content = color }
                            Box(Modifier.size(8.dp))
                        }
                    }
                }
            }
        }
        waitForIdle()
        val rest = content
        mainClock.autoAdvance = false
        runOnIdle { requester.requestFocus() }
        mainClock.advanceTimeBy(64)
        val midway = content
        mainClock.autoAdvance = true
        waitForIdle()
        val focused = content
        assertNotEquals(rest, focused, "focus changes the content colour")
        assertNotEquals(focused, midway, "midway the content is not yet at its focused colour")
        assertNotEquals(rest, midway, "midway the content has left its resting colour")
        assertEquals(focused, content)
    }
}
