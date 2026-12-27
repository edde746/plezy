package com.edde746.plezy.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Dragging a row of a reorderable list (Addons, Home's rows, the language lists) past rows of other heights. */
@OptIn(ExperimentalTestApi::class)
class ReorderTest {
    /**
     * A 200 px row dragged well past four 40 px rows (160 px in all) drops last, where it is drawn, not one place down
     * for each of its own heights.
     */
    @Test
    fun aTallRowDraggedPastShortOnesDropsWhereItIsDrawn() = runSkikoComposeUiTest(size = Size(400f, 800f), density = Density(1f)) {
        val heights = listOf(200, 40, 40, 40, 40)
        val moves = mutableListOf<Pair<String, Int>>()
        setContent {
            val list = rememberLazyListState()
            val reorder = rememberReorderState(list, 0.dp)
            LazyColumn(state = list) {
                itemsIndexed(heights, key = { index, _ -> "row$index" }) { index, height ->
                    Box(Modifier.fillMaxWidth().height(height.dp).reorderItem(reorder, "row$index", index).testTag("row$index")) {
                        Box(Modifier.size(24.dp).testTag("handle$index").reorderHandle(reorder, "row$index", index, heights.size) { key, to -> moves += key to to })
                    }
                }
            }
        }
        onNodeWithTag("handle0").performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(0f, 40f)) }
        }
        val drawn = onNodeWithTag("row0").getBoundsInRoot().top
        onNodeWithTag("handle0").performTouchInput { up() }
        assertEquals(listOf("row0" to heights.lastIndex), moves, "dropped with the row drawn $drawn down")
    }

    /**
     * A row held past the end of its list, 10 rows of 40 px in view of 60, brings the later rows in, stays under the
     * pointer though its own place is long out of view, and drops last; more rows come in at the end meanwhile, as a
     * playlist's next page does. Held past the start, the last one goes first.
     */
    @Test
    fun holdingARowPastAnEdgeScrollsTheListToItsEnd() = runSkikoComposeUiTest(size = Size(400f, 400f), density = Density(1f)) {
        val rows = mutableStateListOf<String>()
        repeat(60) { rows += "row$it" }
        val moves = mutableListOf<Pair<String, Int>>()
        lateinit var list: LazyListState
        setContent {
            list = rememberLazyListState()
            val reorder = rememberReorderState(list, 0.dp)
            LazyColumn(state = list) {
                itemsIndexed(rows, key = { _, row -> row }) { index, row ->
                    Box(Modifier.fillMaxWidth().height(40.dp).reorderItem(reorder, row, index).testTag(row)) {
                        Box(Modifier.size(24.dp).testTag("$row handle").reorderHandle(reorder, row, index, rows.size) { key, to -> moves += key to to })
                    }
                }
            }
        }
        onNodeWithTag("row1 handle").performTouchInput { down(center) }
        mainClock.autoAdvance = false
        onRoot().performTouchInput { repeat(4) { moveBy(Offset(0f, 87f)) } }
        mainClock.advanceTimeBy(1_000)
        val scrolled = list.firstVisibleItemIndex
        assertTrue(scrolled > 5, "after a second the list shows $scrolled first")
        assertEquals(370.dp, onNodeWithTag("row1").getUnclippedBoundsInRoot().top)
        rows += "row60"
        mainClock.autoAdvance = true
        waitForIdle()
        assertFalse(list.canScrollForward)
        assertEquals(370.dp, onNodeWithTag("row1").getUnclippedBoundsInRoot().top)
        onRoot().performTouchInput { up() }
        assertEquals(listOf("row1" to 60), moves)

        moves.clear()
        onNodeWithTag("row60 handle").performTouchInput { down(center) }
        onRoot().performTouchInput { repeat(4) { moveBy(Offset(0f, -100f)) } }
        waitForIdle()
        assertFalse(list.canScrollBackward)
        onRoot().performTouchInput { up() }
        assertEquals(listOf("row60" to 0), moves)
    }

    /** A row dropped far down its list: the rows it passed stay where the drag drew them. */
    @Test
    fun droppingARowAfterTheListScrolledMovesNoOtherRow() = runSkikoComposeUiTest(size = Size(400f, 400f), density = Density(1f)) {
        val rows = mutableStateListOf<String>()
        repeat(60) { rows += "row$it" }
        setContent {
            val list = rememberLazyListState()
            val reorder = rememberReorderState(list, 0.dp)
            LazyColumn(state = list) {
                itemsIndexed(rows, key = { _, row -> row }) { index, row ->
                    Box(Modifier.fillMaxWidth().height(40.dp).reorderItem(reorder, row, index).testTag(row)) {
                        Box(
                            Modifier.size(24.dp).testTag("$row handle")
                                .reorderHandle(reorder, row, index, rows.size) { key, to -> rows.add(to, rows.removeAt(rows.indexOf(key))) },
                        )
                    }
                }
            }
        }
        onNodeWithTag("row1 handle").performTouchInput { down(center) }
        mainClock.autoAdvance = false
        onRoot().performTouchInput { repeat(4) { moveBy(Offset(0f, 87f)) } }
        mainClock.advanceTimeBy(500)
        onRoot().performTouchInput { moveBy(Offset(0f, -80f)) }
        mainClock.autoAdvance = true
        waitForIdle()
        fun drawn() = (2..59).mapNotNull { row ->
            val top = onAllNodesWithTag("row$row").fetchSemanticsNodes().firstOrNull()?.boundsInRoot?.takeIf { it.height == 40f }?.top
            top?.let { row to it }
        }
        val held = drawn()
        assertTrue(held.size > 5 && held.first().first > 5, "the list shows $held")
        onRoot().performTouchInput { up() }
        waitForIdle()
        assertEquals(held, drawn())
    }

    /** The queue goes on under the finger: the dragged row gets another index, or goes, and none stays lifted. */
    @Test
    fun aRowThatMovesUnderTheFingerEndsItsDrag() = runSkikoComposeUiTest(size = Size(400f, 400f), density = Density(1f)) {
        val rows = mutableStateListOf("row0", "row1", "row2", "row3")
        val moves = mutableListOf<Pair<String, Int>>()
        lateinit var reorder: ReorderState
        setContent {
            val list = rememberLazyListState()
            reorder = rememberReorderState(list, 0.dp)
            LazyColumn(state = list) {
                itemsIndexed(rows, key = { _, row -> row }) { index, row ->
                    Box(Modifier.fillMaxWidth().height(40.dp).reorderItem(reorder, row, index).testTag(row)) {
                        Box(Modifier.size(24.dp).testTag("$row handle").reorderHandle(reorder, row, index, rows.size) { key, to -> moves += key to to })
                    }
                }
            }
        }
        onNodeWithTag("row2 handle").performTouchInput {
            down(center)
            repeat(2) { moveBy(Offset(0f, 20f)) }
        }
        assertEquals("row2", reorder.dragging)
        rows.removeAt(0)
        waitForIdle()
        assertEquals(null, reorder.dragging)
        onRoot().performTouchInput { up() }
        assertEquals(emptyList(), moves)
        assertEquals(40.dp, onNodeWithTag("row2").getUnclippedBoundsInRoot().top)
    }
}
