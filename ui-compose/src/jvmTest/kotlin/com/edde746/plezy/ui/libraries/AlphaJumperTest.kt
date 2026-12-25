package com.edde746.plezy.ui.libraries

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class AlphaJumperTest {
    /** A jump across a large library lands on the letter's row, either way, without composing the cards on the way. */
    @Test
    fun aFarJumpLandsOnItsRowWithoutComposingTheCardsBetween() = runComposeUiTest {
        val grid = LazyGridState()
        val composed = HashSet<Int>()
        lateinit var scope: CoroutineScope
        setContent {
            scope = rememberCoroutineScope()
            LazyVerticalGrid(GridCells.Fixed(5), Modifier.size(500.dp, 600.dp), grid) {
                items(10_000) { index ->
                    composed += index
                    Box(Modifier.fillMaxWidth().height(100.dp))
                }
            }
        }
        waitForIdle()
        val jumper = AlphaJumper(grid)
        for ((letter, index) in listOf("P" to 7_003, "C" to 502, "D" to 541)) {
            composed.clear()
            runOnIdle { jumper.jump(scope, letter, index) }
            waitForIdle()
            assertEquals(index - index % 5, grid.firstVisibleItemIndex, "the jump to $letter")
            assertEquals(0, grid.firstVisibleItemScrollOffset, "the jump to $letter")
            assertTrue(composed.size < 200, "the jump to $letter composed ${composed.size} cards")
        }
    }
}
