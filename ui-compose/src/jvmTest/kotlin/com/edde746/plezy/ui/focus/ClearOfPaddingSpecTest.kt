package com.edde746.plezy.ui.focus

import androidx.compose.foundation.gestures.BringIntoViewSpec
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A focused element in a row lands where the platform brings it (Android TV's pivot) while that is clear of the row's
 * padding; one the platform would leave in the padding stops at the padding's edge.
 */
class ClearOfPaddingSpecTest {
    /** Android TV's pivot: the element's leading edge to 30 % of the row. */
    private val pivot = object : BringIntoViewSpec {
        override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = offset - 0.3f * containerSize
    }

    /** Elsewhere: an element wholly in view stays, one past an edge comes just inside it. */
    private val nearest = object : BringIntoViewSpec {
        override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = when {
            offset < 0f -> offset
            offset + size > containerSize -> offset + size - containerSize
            else -> 0f
        }
    }

    @Test
    fun `a pivot clear of the padding stays where the platform puts it`() {
        assertEquals(500f - 300f, ClearOfPaddingSpec(pivot, before = 120f, after = 48f).calculateScrollDistance(offset = 500f, size = 100f, containerSize = 1000f))
    }

    @Test
    fun `an element the platform leaves in the padding stops at its edge`() {
        val spec = ClearOfPaddingSpec(nearest, before = 120f, after = 48f)
        assertEquals(-130f, spec.calculateScrollDistance(offset = -10f, size = 100f, containerSize = 1000f), "past the start")
        assertEquals(-60f, spec.calculateScrollDistance(offset = 60f, size = 100f, containerSize = 1000f), "within the start padding")
        assertEquals(48f, spec.calculateScrollDistance(offset = 900f, size = 100f, containerSize = 1000f), "within the end padding")
        assertEquals(0f, spec.calculateScrollDistance(offset = 400f, size = 100f, containerSize = 1000f), "clear of both")
    }
}
