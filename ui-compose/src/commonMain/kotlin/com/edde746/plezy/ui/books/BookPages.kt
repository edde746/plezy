package com.edde746.plezy.ui.books

import androidx.compose.ui.graphics.ImageBitmap
import coil3.BitmapImage
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import com.edde746.plezy.presentation.books.BookReaderStore
import com.edde746.plezy.ui.image.toComposeBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

internal interface PdfPages : AutoCloseable {
    val count: Int
    fun render(index: Int, pixels: Int): ImageBitmap
}

internal expect fun openPdf(path: String): PdfPages

internal const val PREVIEW_PIXELS = 240

/** Reader-local, accessed on the UI thread. Scrolling the picker must never displace a prepared swipe. */
internal class BookPageCache {
    private class Entry(val pixels: Int, val bitmap: ImageBitmap) {
        val bytes = bitmap.width.toLong() * bitmap.height * 4
    }

    private val pages = LinkedHashMap<Int, Entry>(4, .75f, true)
    private val previews = LinkedHashMap<Int, Entry>(16, .75f, true)

    fun get(index: Int, pixels: Int): ImageBitmap? =
        pages[index]?.takeIf { it.pixels >= pixels }?.bitmap ?: previews[index]?.takeIf { it.pixels >= pixels }?.bitmap

    /** A soft copy for the first frame after a jump, replaced when the full page arrives. */
    fun preview(index: Int): ImageBitmap? = previews[index]?.bitmap

    fun put(index: Int, pixels: Int, bitmap: ImageBitmap) {
        val thumbnail = pixels == PREVIEW_PIXELS
        val entries = if (thumbnail) previews else pages
        val budget = if (thumbnail) 4L shl 20 else 20L shl 20
        val limit = if (thumbnail) 48 else 12
        val entry = Entry(pixels, bitmap)
        if (entry.bytes > budget) return
        entries[index] = entry
        while (entries.size > limit || entries.values.sumOf { it.bytes } > budget) {
            entries.remove(entries.keys.first())
        }
    }

    fun clear() {
        pages.clear()
        previews.clear()
    }
}

/** Kept only for this reader. The pager itself holds visible pages and their immediate neighbours. */
internal class BookPages(private val store: BookReaderStore, private val context: PlatformContext) {
    val cache = BookPageCache()
    private val work = Semaphore(3)
    private var pdf: PdfPages? = null
    private var closed = false

    suspend fun open(path: String) {
        try {
            withContext(Dispatchers.IO) {
                val opened = openPdf(path)
                synchronized(this@BookPages) {
                    if (closed) opened.close() else pdf = opened
                }
            }
            store.pdfOpened(pdf?.count ?: 0)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            store.pdfOpened(0)
        }
    }

    suspend fun load(index: Int, pixels: Int, image: String? = null): ImageBitmap? {
        if (image == null) cache.get(index, pixels)?.let { return it }
        return try {
            val result = work.withPermit {
                val document = pdf
                if (document != null) {
                    withContext(Dispatchers.IO) { document.render(index, pixels) }
                } else {
                    val bytes = (if (image == null) store.image(index) else store.illustration(image)) ?: return null
                    // No book data in the shared poster cache, including across profile switches.
                    val request = ImageRequest.Builder(context).data(bytes).size(pixels, pixels)
                        .diskCachePolicy(CachePolicy.DISABLED).memoryCachePolicy(CachePolicy.DISABLED).build()
                    val decoded = SingletonImageLoader.get(context).execute(request) as? SuccessResult
                    (decoded?.image as? BitmapImage)?.bitmap?.toComposeBitmap()
                }
            }
            if (!closed && result != null && image == null) {
                result.prepareToDraw()
                cache.put(index, pixels, result)
            }
            result
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    fun close() {
        cache.clear()
        val document = synchronized(this) {
            closed = true
            pdf.also { pdf = null }
        }
        document?.close()
    }
}
