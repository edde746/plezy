package com.edde746.plezy.model

import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.roundToInt

/** Jellyfin uses a zero-based page for fixed layouts and a fraction of 10,000,000 ticks for EPUB. */
enum class BookFormat {
    CBZ, EPUB, PDF;

    fun page(offset: Long, count: Int): Int =
        (if (this == EPUB) (offset.coerceIn(0, 1000) * count / 1000.0).roundToInt() else offset.coerceIn(0, count.toLong()).toInt())
            .coerceIn(0, count - 1)

    fun offset(index: Int, count: Int): Long =
        if (this == EPUB) (index * 1000.0 / count).roundToInt().coerceIn(0, 999).toLong() else index.toLong()
}

/** Only the extension is used. Neither server filenames nor archive paths become local paths. */
val MediaItem.bookFormat: BookFormat?
    get() {
        if (kind != MediaKind.BOOK) return null
        val extension = (raw?.get("Path") as? JsonPrimitive)?.content?.substringAfterLast('.', "")
            ?.takeIf { it.isNotBlank() } ?: (raw?.get("Container") as? JsonPrimitive)?.content
        return BookFormat.entries.firstOrNull { it.name.equals(extension, ignoreCase = true) }
    }

internal val MediaItem.isBookFolder: Boolean get() = kind == MediaKind.FOLDER && subtype == "bookFolder"

internal fun bookShelfId(parent: String) = "library.$parent.shelf"
