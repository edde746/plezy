package com.edde746.plezy.presentation.detail

import com.edde746.plezy.model.LibraryPage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlinx.coroutines.test.runTest

class AppendPagerTest {
    @Test
    fun anEntryAnOverlappingPageRepeatsIsKeptOnce() = runTest {
        val entries = listOf("a", "b", "c", "d")
        // The second page starts one entry early, as when an entry was added before it while paging.
        val pager = AppendPager<String>({ it }, { start -> LibraryPage(entries.drop(maxOf(0, start - 1)).take(2), entries.size, start) }, {})

        pager.loadFirst()
        while (pager.loadMore()) Unit

        assertEquals(listOf("a", "b", "c", "d"), pager.items)
        assertFalse(pager.hasMore)
    }

    @Test
    fun aServerThatAnswersEveryPageFromTheStartEndsTheList() = runTest {
        val pager = AppendPager<String>({ it }, { start -> LibraryPage(listOf("a", "b"), 5, start) }, {})

        pager.loadFirst()
        while (pager.loadMore()) Unit

        assertEquals(listOf("a", "b"), pager.items)
        assertFalse(pager.hasMore)
    }
}
