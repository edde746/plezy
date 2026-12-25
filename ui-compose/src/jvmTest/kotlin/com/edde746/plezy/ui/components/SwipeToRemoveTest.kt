package com.edde746.plezy.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.edde746.plezy.ui.theme.PlezyTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/** A row swiped away goes as the finger lifts past the middle, not before: swiped back first, it stays. */
@OptIn(ExperimentalTestApi::class)
class SwipeToRemoveTest {
    @Test
    fun aRowGoesOnlyOnceTheFingerLiftsOnTheFarSide() = runComposeUiTest {
        var removed = 0
        setContent {
            PlezyTheme {
                Box(Modifier.size(400.dp, 60.dp)) {
                    SwipeToRemove("row", { removed++ }) { Box(Modifier.size(400.dp, 60.dp).testTag("row")) }
                }
            }
        }
        val row = onNodeWithTag("row")
        row.performTouchInput {
            down(centerRight)
            repeat(9) { moveBy(Offset(-width / 10f, 0f)) }
        }
        waitForIdle()
        assertEquals(0, removed, "removed with the finger still down")
        row.performTouchInput {
            repeat(9) { moveBy(Offset(width / 10f, 0f)) }
            advanceEventTime(500)
            up()
        }
        waitForIdle()
        assertEquals(0, removed, "removed though swiped back")

        row.performTouchInput {
            down(centerRight)
            repeat(9) { moveBy(Offset(-width / 10f, 0f)) }
            up()
        }
        waitForIdle()
        assertEquals(1, removed)
    }
}
