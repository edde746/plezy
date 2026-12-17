package com.edde746.plezy.ui.books

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File

internal actual fun openPdf(path: String): PdfPages {
    val descriptor = ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY)
    val renderer = try {
        PdfRenderer(descriptor)
    } catch (e: Exception) {
        descriptor.close()
        throw e
    }
    return object : PdfPages {
        override val count = renderer.pageCount

        override fun render(index: Int, pixels: Int) = synchronized(renderer) {
            renderer.openPage(index).use { page ->
                val scale = pixels.toFloat() / maxOf(page.width, page.height).coerceAtLeast(1)
                val width = (page.width * scale).toInt().coerceIn(1, pixels)
                val height = (page.height * scale).toInt().coerceIn(1, pixels)
                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmap.asImageBitmap()
            }
        }

        override fun close() = synchronized(renderer) { renderer.close() }
    }
}
