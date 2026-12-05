package com.edde746.plezy.ui.image

import androidx.compose.ui.graphics.ImageBitmap
import coil3.Bitmap
import coil3.size.Size
import coil3.transform.Transformation
import kotlin.math.roundToInt

/**
 * Blurs an image past recognition, so an episode's still gives nothing away ([blurred] over a grid [CELLS] across):
 * only colours and their rough layout are left. It runs on the decoded pixels, so it works the same on every Android
 * version (a Compose blur draws nothing different before Android 12) and on the desktop. Coil runs it off the main
 * thread, once per image and size, and keeps what it gives in its memory cache, so a list scrolls past it at no cost.
 */
internal object StillBlur : Transformation() {
    override val cacheKey = "stillBlur"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap = blurred(input.toComposeBitmap(), CELLS).toCoilBitmap()
}

/**
 * A screen's ambient backdrop blurred ([blurred] over a grid [BACKDROP_BLUR] across), as small as the grid: drawn over
 * the backdrop's bounds, the screen's filtering spreads it smoothly. Load it at 1/[BACKDROP_SCALE] of the bounds.
 */
internal object BackdropBlur : Transformation() {
    override val cacheKey = "backdropBlur"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap = blurred(input.toComposeBitmap(), BACKDROP_BLUR).toCoilBitmap()
}

/**
 * An ambient backdrop's blur: cells across the artwork ([blurred]), a Gaussian of about 3 % of the width, which keeps
 * the picture's shapes and leaves no edge to compete with the cards over it.
 */
internal const val BACKDROP_BLUR = 48

/** An ambient backdrop's resolution: a quarter of its bounds, which its blur and fades don't need more than. */
internal const val BACKDROP_SCALE = 4

/**
 * [image] blurred, as a small grid [columns] across (the image's aspect kept): each cell is the average of the pixels
 * under it, and the grid is box-blurred [PASSES] times, close to a Gaussian of 1.4 cells. Drawn at the image's size,
 * the screen's filtering spreads it smoothly.
 */
internal fun blurred(image: ImageBitmap, columns: Int): ImageBitmap {
    val width = image.width
    val height = image.height
    val rows = (columns * height.toFloat() / width).roundToInt().coerceAtLeast(1)
    val cellCount = columns * rows
    // The sums of each cell's channels and its pixel count, read in horizontal strips to cut native readPixels calls.
    val sumA = LongArray(cellCount)
    val sumR = LongArray(cellCount)
    val sumG = LongArray(cellCount)
    val sumB = LongArray(cellCount)
    val counts = IntArray(cellCount)
    val stripRows = minOf(height, STRIP_ROWS)
    val buffer = IntArray(width * stripRows)
    val colMap = IntArray(width) { x -> x * columns / width }
    var y = 0
    while (y < height) {
        val chunk = minOf(stripRows, height - y)
        image.readPixels(buffer, startY = y, height = chunk)
        for (dy in 0 until chunk) {
            val cellRow = (y + dy) * rows / height * columns
            val rowOffset = dy * width
            for (x in 0 until width) {
                val cell = cellRow + colMap[x]
                val pixel = buffer[rowOffset + x]
                sumA[cell] += (pixel ushr 24).toLong()
                sumR[cell] += (pixel shr 16 and 0xFF).toLong()
                sumG[cell] += (pixel shr 8 and 0xFF).toLong()
                sumB[cell] += (pixel and 0xFF).toLong()
                counts[cell]++
            }
        }
        y += chunk
    }
    val alpha = FloatArray(cellCount) { sumA[it].toFloat() / counts[it].coerceAtLeast(1) }
    val red = FloatArray(cellCount) { sumR[it].toFloat() / counts[it].coerceAtLeast(1) }
    val green = FloatArray(cellCount) { sumG[it].toFloat() / counts[it].coerceAtLeast(1) }
    val blue = FloatArray(cellCount) { sumB[it].toFloat() / counts[it].coerceAtLeast(1) }
    val scratch = FloatArray(maxOf(columns, rows))
    repeat(PASSES) {
        boxBlurHorizontal(alpha, columns, rows, scratch)
        boxBlurVertical(alpha, columns, rows, scratch)
        boxBlurHorizontal(red, columns, rows, scratch)
        boxBlurVertical(red, columns, rows, scratch)
        boxBlurHorizontal(green, columns, rows, scratch)
        boxBlurVertical(green, columns, rows, scratch)
        boxBlurHorizontal(blue, columns, rows, scratch)
        boxBlurVertical(blue, columns, rows, scratch)
    }
    val pixels = IntArray(cellCount) { cell ->
        val a = alpha[cell].roundToInt().coerceIn(0, 255)
        val r = red[cell].roundToInt().coerceIn(0, 255)
        val g = green[cell].roundToInt().coerceIn(0, 255)
        val b = blue[cell].roundToInt().coerceIn(0, 255)
        (a shl 24) or (r shl 16) or (g shl 8) or b
    }
    return argbImageBitmap(pixels, columns, rows)
}

/** One pass of a 3-wide box blur along the rows of [values] ([columns] × [rows]); edges repeat. */
private fun boxBlurHorizontal(values: FloatArray, columns: Int, rows: Int, line: FloatArray) {
    val last = columns - 1
    for (r in 0 until rows) {
        val base = r * columns
        for (c in 0 until columns) line[c] = values[base + c]
        for (c in 0 until columns) {
            val prev = if (c > 0) line[c - 1] else line[0]
            val next = if (c < last) line[c + 1] else line[last]
            values[base + c] = (prev + line[c] + next) / 3f
        }
    }
}

/** One pass of a 3-wide box blur along the columns of [values] ([columns] × [rows]); edges repeat. */
private fun boxBlurVertical(values: FloatArray, columns: Int, rows: Int, line: FloatArray) {
    val last = rows - 1
    for (c in 0 until columns) {
        for (r in 0 until rows) line[r] = values[r * columns + c]
        for (r in 0 until rows) {
            val prev = if (r > 0) line[r - 1] else line[0]
            val next = if (r < last) line[r + 1] else line[last]
            values[r * columns + c] = (prev + line[r] + next) / 3f
        }
    }
}

/** Rows read per native `readPixels` call in [blurred]. */
private const val STRIP_ROWS = 32

/** The grid's cells across: a 16:9 still is 24 × 14 of them. */
private const val CELLS = 24

/** The box blur's passes over the grid: three come close to a Gaussian of 1.4 cells. */
private const val PASSES = 3
