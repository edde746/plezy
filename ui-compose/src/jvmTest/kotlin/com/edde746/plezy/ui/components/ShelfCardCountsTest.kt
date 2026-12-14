package com.edde746.plezy.ui.components

import com.edde746.plezy.presentation.layout.CardShape
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ShelfCardCountsTest {
    private val counts = ShelfCardCounts()

    @Test
    fun aShapeNoShelfHasShownHasNoCount() {
        counts.record(CardShape.POSTER, width = 1500, count = 8)

        assertNull(counts[CardShape.WIDE])
    }

    @Test
    fun aShelfWithFewerCardsThanFitDoesNotLowerItsShapesCount() {
        counts.record(CardShape.POSTER, width = 1500, count = 8)
        counts.record(CardShape.POSTER, width = 1500, count = 2)
        counts.record(CardShape.POSTER, width = 1500, count = 0)

        assertEquals(8, counts[CardShape.POSTER])
    }

    @Test
    fun aShelfShowingMoreRaisesItsShapesCount() {
        counts.record(CardShape.POSTER, width = 1500, count = 2)
        counts.record(CardShape.POSTER, width = 1500, count = 8)

        assertEquals(8, counts[CardShape.POSTER])
    }

    @Test
    fun anotherWidthStartsTheCountAgain() {
        counts.record(CardShape.POSTER, width = 1500, count = 8)
        counts.record(CardShape.POSTER, width = 900, count = 5)

        assertEquals(5, counts[CardShape.POSTER])
    }

    @Test
    fun eachShapeKeepsItsOwnCount() {
        counts.record(CardShape.POSTER, width = 1500, count = 8)
        counts.record(CardShape.WIDE, width = 1500, count = 5)

        assertEquals(8, counts[CardShape.POSTER])
        assertEquals(5, counts[CardShape.WIDE])
    }
}
