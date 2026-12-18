package com.edde746.plezy.presentation.detail

import com.edde746.plezy.model.LibraryPage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlinx.coroutines.test.runTest

class AppendPagerTest {
    @Test
    fun aPageOfRepeatsAfterRowsCameInAheadPagesOnToTheRest() = runTest {
        var entries = listOf("a", "b", "c", "d")
        val pager = AppendPager<String>({ it }, { start -> LibraryPage(entries.drop(start).take(2), entries.size, start) }, {})
        pager.loadFirst()

        // Two rows land ahead of the loaded ones: the next page is the first one again, the rest follows it.
        entries = listOf("x", "y") + entries
        while (pager.loadMore()) Unit

        assertEquals(listOf("a", "b", "c", "d"), pager.items)
        assertFalse(pager.hasMore)
    }

    @Test
    fun aServerThatAnswersEveryPageFromTheStartEndsAtItsCount() = runTest {
        var calls = 0
        val pager = AppendPager<String>({ it }, { start -> calls++; LibraryPage(listOf("a", "b"), 5, start) }, {})

        pager.loadFirst()
        while (pager.loadMore()) Unit

        assertEquals(listOf("a", "b"), pager.items)
        assertEquals(3, calls)
        assertFalse(pager.hasMore)
    }

    @Test
    fun rowsWithoutAKeyAreKeptEachTime() = runTest {
        val entries = listOf("a", "a", "b")
        val pager = AppendPager<String>({ null }, { start -> LibraryPage(entries.drop(start).take(2), entries.size, start) }, {})

        pager.loadFirst()
        while (pager.loadMore()) Unit

        assertEquals(listOf("a", "a", "b"), pager.items)
    }
}
