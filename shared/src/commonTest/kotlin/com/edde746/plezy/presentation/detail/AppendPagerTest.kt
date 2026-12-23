package com.edde746.plezy.presentation.detail

import com.edde746.plezy.model.LibraryPage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class AppendPagerTest {
    @Test
    fun onePageLoadPagesPastRepeatsToTheRowsAfterThem() = runTest {
        var entries = listOf("a", "b", "c", "d", "e", "f")
        val pager = AppendPager<String>({ it }, { start -> LibraryPage(entries.drop(start).take(2), entries.size, start) }, {})
        pager.loadFirst()

        // Two rows land ahead of the loaded ones: the next page is the first one again, the rest follows it.
        entries = listOf("x", "y") + entries
        assertTrue(pager.loadMore())

        assertEquals(listOf("a", "b", "c", "d"), pager.items)
        assertEquals(6, pager.total)
        assertTrue(pager.hasMore)

        assertTrue(pager.loadMore())
        assertEquals(listOf("a", "b", "c", "d", "e", "f"), pager.items)
        assertEquals(pager.items.size, pager.total)
        assertFalse(pager.hasMore)
    }

    @Test
    fun aServerThatAnswersEveryPageFromTheStartEndsAtItsCount() = runTest {
        val pager = AppendPager<String>({ it }, { start -> LibraryPage(listOf("a", "b"), 5, start) }, {})
        pager.loadFirst()

        pager.loadMore()

        assertEquals(listOf("a", "b"), pager.items)
        assertEquals(pager.items.size, pager.total)
        assertFalse(pager.hasMore)
    }

    @Test
    fun aServerRepeatingFullPagesWithoutACountStopsAfterAFew() = runTest {
        var calls = 0
        // A full page reports one more than what was seen: there may be more.
        val pager = AppendPager<String>({ it }, { start -> calls++; LibraryPage(listOf("a", "b"), start + 3, start) }, {})
        pager.loadFirst()

        pager.loadMore()

        assertEquals(listOf("a", "b"), pager.items)
        assertEquals(pager.items.size, pager.total)
        assertFalse(pager.hasMore)
        assertEquals(4, calls)
    }

    @Test
    fun rowsWithoutAKeyAreKeptEachTime() = runTest {
        val entries = listOf("a", "a", "b")
        val pager = AppendPager<String>({ null }, { start -> LibraryPage(entries.drop(start).take(2), entries.size, start) }, {})

        pager.loadFirst()
        pager.loadMore()

        assertEquals(listOf("a", "a", "b"), pager.items)
        assertEquals(3, pager.total)
    }

    @Test
    fun aServerRepeatingFullPagesOfLeftOutRowsWithoutACountStopsAfterAFew() = runTest {
        var calls = 0
        val pager = AppendPager<String>({ it }, { start ->
            check(++calls < 20) { "still asking" }
            LibraryPage(if (start == 0) listOf("a") else emptyList(), start + 3, start, rowCount = 2)
        }, {})
        pager.loadFirst()

        pager.loadMore()

        assertEquals(listOf("a"), pager.items)
        assertFalse(pager.hasMore)
        assertEquals(4, calls)
    }

    @Test
    fun aCountedListPagesPastEveryLeftOutRow() = runTest {
        val pager = AppendPager<String>({ it }, { start -> LibraryPage(if (start in 2..11) emptyList() else listOf("$start"), 14, start, rowCount = 2) }, {})
        pager.loadFirst()

        pager.loadMore()

        assertEquals(listOf("0", "12"), pager.items)
        assertFalse(pager.hasMore)
    }
}
