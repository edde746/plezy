package com.edde746.plezy.ui.image

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.toArgb
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BlurredTest {
    @Test
    fun aFlatColourStaysThatColourOnAGridOfTheImagesAspect() {
        val red = Color(0xFFC83200)
        val result = blurred(image(192, 108) { canvas, paint -> paint.color = red; canvas.drawRect(Rect(0f, 0f, 192f, 108f), paint) }, 48)

        assertEquals(48, result.width)
        assertEquals(27, result.height)
        assertTrue(pixels(result).all { it == red.toArgb() })
    }

    @Test
    fun aHardEdgeFadesAcrossSeveralCells() {
        val result = blurred(
            image(192, 108) { canvas, paint ->
                paint.color = Color.Black
                canvas.drawRect(Rect(0f, 0f, 96f, 108f), paint)
                paint.color = Color.White
                canvas.drawRect(Rect(96f, 0f, 192f, 108f), paint)
            },
            48,
        )

        val row = pixels(result).take(result.width).map { it and 0xFF }
        assertEquals(row.sorted(), row)
        assertTrue(row.count { it in 1..254 } >= 6, "the edge's grey steps: $row")
        assertEquals(0, row.first())
        assertEquals(255, row.last())
    }

    private fun image(width: Int, height: Int, draw: (Canvas, Paint) -> Unit): ImageBitmap =
        ImageBitmap(width, height).also { draw(Canvas(it), Paint().apply { isAntiAlias = false }) }

    private fun pixels(image: ImageBitmap): IntArray = IntArray(image.width * image.height).also { image.readPixels(it) }
}
