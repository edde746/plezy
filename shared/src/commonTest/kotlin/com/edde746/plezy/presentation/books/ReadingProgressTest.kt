package com.edde746.plezy.presentation.books

import com.edde746.plezy.model.BookFormat
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ReadingProgressTest {
    @Test
    fun spreadLabelCoversTheSamePairWhenResumingOnTheSecondPage() {
        val page = BookReaderState(format = BookFormat.CBZ, page = 1, count = 9, spread = true)
        assertEquals(page.copy(page = 0).position, page.position)
        assertEquals(page.copy(page = 8, spread = false).position, page.copy(page = 8).position)
    }

    @Test
    fun progressIsCoalescedAndFlushSavesTheLastTurn() = runTest {
        val saved = mutableListOf<Long>()
        val writer = ReadingProgress(this, Mutex(), { saved += it }, {})
        writer.flush()
        runCurrent()
        assertTrue(saved.isEmpty())
        writer.movedTo(1)
        advanceTimeBy(500)
        writer.movedTo(2)
        advanceTimeBy(500)
        assertTrue(saved.isEmpty())
        advanceTimeBy(300)
        writer.movedTo(3)
        writer.flush()
        runCurrent()
        assertEquals(listOf(2L, 3L), saved)
    }

    @Test
    fun failedWriteCannotReplaceANewerQueuedTurn() = runTest {
        val saved = mutableListOf<Long>()
        val errors = mutableListOf<Boolean>()
        val writer = ReadingProgress(this, Mutex(), { page ->
            saved += page
            if (page == 1L) {
                kotlinx.coroutines.delay(1000)
                error("Network unavailable")
            }
        }, { errors += it })
        writer.movedTo(1)
        writer.flush()
        runCurrent()
        writer.movedTo(2)
        writer.flush()
        advanceTimeBy(1100)
        writer.flush()
        runCurrent()
        assertEquals(listOf(1L, 2L), saved)
        assertEquals(listOf(false), errors)
    }

    @Test
    fun lastFailedTurnCanBeRetriedWhenLeaving() = runTest {
        val attempts = mutableListOf<Long>()
        val errors = mutableListOf<Boolean>()
        val writer = ReadingProgress(this, Mutex(), { page ->
            attempts += page
            if (attempts.size == 1) error("Network unavailable")
        }, { errors += it })
        writer.movedTo(7)
        advanceTimeBy(800)
        writer.flush()
        runCurrent()
        assertEquals(listOf(7L, 7L), attempts)
        assertEquals(listOf(true, false), errors)
    }

    @Test
    fun fixedPagesAndFractionalChaptersRestoreAndClamp() {
        assertEquals(500L, BookFormat.EPUB.offset(3, 6))
        assertEquals(3, BookFormat.EPUB.page(500, 6))
        assertEquals(4L, BookFormat.CBZ.offset(4, 33))
        assertEquals(32, BookFormat.PDF.page(100, 33))
        assertEquals(0, BookFormat.CBZ.page(-8, 33))
    }
}
