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

/** The characters [readInPieces] asks for at a time: 1 MiB of UTF-8 at most, which every platform reads. */
internal const val PIECE_CHARACTERS = 262_144L

/** A text column's value of any size, by `substr(column, start, length)` as [piece] queries it; `start` counts from 1. */
internal fun readInPieces(piece: (start: Long, length: Long) -> String): String = buildString {
    var start = 1L
    while (true) {
        val next = piece(start, PIECE_CHARACTERS)
        if (next.isEmpty()) break
        append(next)
        start += PIECE_CHARACTERS
    }
}
