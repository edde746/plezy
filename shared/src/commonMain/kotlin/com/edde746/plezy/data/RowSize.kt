package com.edde746.plezy.data

/**
 * The largest JSON text a row is written with, in UTF-8 bytes (1.5 MiB). Android reads a row through a 2 MB cursor
 * window and can't read a larger one; the margin is for the row's other columns.
 */
internal const val MAX_ROW_BYTES = 1_572_864L

/** The largest JSON text of a row this platform is sure to read back; null where a row's size doesn't matter. */
internal expect val largestReadableRow: Long?

/** The string's length in UTF-8: a surrogate pair's halves take 2 bytes each. */
internal fun String.utf8Size(): Long {
    var bytes = 0L
    for (c in this) {
        bytes += when {
            c.code < 0x80 -> 1
            c.code < 0x800 || c.isSurrogate() -> 2
            else -> 3
        }
    }
    return bytes
}
