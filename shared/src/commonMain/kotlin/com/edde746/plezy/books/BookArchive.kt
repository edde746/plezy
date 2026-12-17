package com.edde746.plezy.books

import com.edde746.plezy.model.BookFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

internal const val MAX_BOOK_BYTES = 512 * 1024 * 1024
private const val INDEX_LIMIT = 4 * 1024 * 1024
private const val ENTRY_LIMIT = 24 * 1024 * 1024
private const val TAIL = 128 * 1024

internal class BookDownloadDenied : Exception()
internal class BookRange(val bytes: ByteArray, val total: Int)

internal interface BookBytes {
    /** Null start requests a suffix. A server without range support returns null for that probe. */
    suspend fun range(start: Int?, size: Int): BookRange?
    suspend fun download(path: Path, progress: (Float) -> Unit): Int
}

internal expect fun temporaryBook(): Path
internal expect fun readBookAt(path: Path, start: Int, size: Int): ByteArray
internal expect fun inflateEntry(packed: ByteArray, into: ByteArray)

/** One open book. Only a PDF or a server without ranges needs a private file. */
internal class BookDocument(private val source: BookBytes) {
    private var file: Path? = null
    var archive: BookArchive? = null
        private set
    var epub: Epub? = null
        private set
    var pages: List<String> = emptyList()
        private set
    val localPath get() = file?.toString()

    suspend fun open(format: BookFormat, progress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val suffix = if (format != BookFormat.PDF) source.range(null, TAIL) else null
        val index = if (suffix == null) {
            val path = temporaryBook().also { file = it }
            val total = source.download(path, progress)
            if (format == BookFormat.PDF) return@withContext
            val length = minOf(total, TAIL)
            BookArchive.open(BookRange(readBookAt(path, total - length, length), total)) { start, size ->
                readBookAt(path, start, size)
            }
        } else {
            BookArchive.open(suffix) { start, size ->
                val part = requireNotNull(source.range(start, size))
                require(part.total == suffix.total)
                part.bytes
            }
        }
        archive = index
        if (format == BookFormat.EPUB) {
            val book = Epub.open(index)
            epub = book
            pages = book.chapters
        } else {
            pages = index.names.filter { it.isBookImage() }.sortedWith(::naturalCompare)
        }
        require(pages.isNotEmpty())
    }

    fun close() {
        file?.let { runCatching { SystemFileSystem.delete(it, mustExist = false) } }
        file = null
    }
}

internal fun String.isBookImage() = substringAfterLast('.', "").lowercase() in setOf("jpg", "jpeg", "png", "webp", "gif")

// Compare digit runs without parsing (or overflowing) a volume's arbitrary-length page numbers.
private fun naturalCompare(a: String, b: String): Int {
    var i = 0
    var j = 0
    while (i < a.length && j < b.length) {
        if (a[i] in '0'..'9' && b[j] in '0'..'9') {
            val ai = i
            val bj = j
            while (i < a.length && a[i] in '0'..'9') i++
            while (j < b.length && b[j] in '0'..'9') j++
            val x = a.substring(ai, i).trimStart('0')
            val y = b.substring(bj, j).trimStart('0')
            if (x.length != y.length) return x.length.compareTo(y.length)
            if (x != y) return x.compareTo(y)
        } else {
            val diff = a[i++].lowercaseChar().compareTo(b[j++].lowercaseChar())
            if (diff != 0) return diff
        }
    }
    return (a.length - i).compareTo(b.length - j)
}

/**
 * Read-only, single-disk ZIP. Keep just the central directory and read a single local entry on demand.
 * No filesystem extraction, ZIP64, encryption or unbounded inflation. Offset order gives the next header
 * so the common case (including data descriptors) takes just one request per page.
 */
internal class BookArchive private constructor(
    private val entries: Map<String, Entry>,
    private val read: suspend (Int, Int) -> ByteArray,
) {
    private class Entry(val name: String, val offset: Int, val method: Int, val crc: Int, val packed: Int, val size: Int, var end: Int)
    val names get() = entries.keys

    suspend fun bytes(name: String, limit: Int = ENTRY_LIMIT): ByteArray {
        val entry = requireNotNull(entries[name])
        require(entry.size in 1..limit && entry.packed in 1..ENTRY_LIMIT)
        val length = minOf(entry.end - entry.offset, entry.packed + 30 + 2 * 65535)
        require(length >= 30 + entry.packed)
        val local = read(entry.offset, length)
        require(local.size == length && local.int(0) == 0x04034b50 && local.short(6) and 1 == 0)
        require(local.short(8) == entry.method)
        val start = 30 + local.short(26) + local.short(28)
        require(start + entry.packed <= length)
        require(local.decodeToString(30, 30 + local.short(26)) == name)
        val packed = local.copyOfRange(start, start + entry.packed)
        val content = when (entry.method) {
            0 -> packed.also { require(it.size == entry.size) }
            8 -> ByteArray(entry.size).also { inflateEntry(packed, it) }
            else -> error("Unsupported compression")
        }
        var crc = -1
        for (byte in content) crc = (crc ushr 8) xor crcTable[(crc xor byte.toInt()) and 255]
        require(crc.inv() == entry.crc)
        return content
    }

    companion object {
        private val crcTable = IntArray(256) {
            var n = it
            repeat(8) { n = (n ushr 1) xor if (n and 1 == 1) 0xedb88320.toInt() else 0 }
            n
        }

        suspend fun open(suffix: BookRange, read: suspend (Int, Int) -> ByteArray): BookArchive {
            val tail = suffix.bytes
            val base = suffix.total - tail.size
            require(base >= 0 && suffix.total <= MAX_BOOK_BYTES)
            val end = (tail.size - 22 downTo maxOf(0, tail.size - 65557)).first {
                tail.int(it) == 0x06054b50 && it + 22 + tail.short(it + 20) == tail.size
            }
            val count = tail.short(end + 10)
            val size = tail.int(end + 12)
            val offset = tail.int(end + 16)
            require(tail.int(end + 4) == 0 && count in 1..10000 && tail.short(end + 8) == count)
            require(size in 46..INDEX_LIMIT && offset >= 0 && offset == base + end - size)
            val index = if (offset >= base) tail.copyOfRange(offset - base, end) else read(offset, size)
            require(index.size == size)
            val entries = mutableListOf<Entry>()
            var pos = 0
            repeat(count) {
                require(pos + 46 <= size && index.int(pos) == 0x02014b50)
                require(index.short(pos + 8) and 1 == 0 && index.short(pos + 34) == 0)
                val n = index.short(pos + 28)
                require(n in 1..2048 && pos + 46 + n <= size)
                val name = index.decodeToString(pos + 46, pos + 46 + n)
                require(name.none { it == '\\' || it == ':' || it < ' ' } && !name.startsWith('/'))
                require(name.split('/').none { it == ".." || it == "." })
                val local = index.int(pos + 42)
                require(local in 0 until offset)
                entries += Entry(name, local, index.short(pos + 10), index.int(pos + 16), index.int(pos + 20), index.int(pos + 24), offset)
                pos += 46 + n + index.short(pos + 30) + index.short(pos + 32)
            }
            require(pos == size)
            entries.sortBy { it.offset }
            for (i in 1 until entries.size) {
                val previous = entries[i - 1]
                require(previous.offset < entries[i].offset)
                previous.end = entries[i].offset
            }
            val files = entries.filterNot { it.name.endsWith('/') || it.name.startsWith("__MACOSX/") || it.name.substringAfterLast('/').startsWith('.') }
            val byName = files.associateBy { it.name }
            require(files.size == byName.size)
            // The suffix probe often contains whole EPUB resources or the last pages of a comic.
            return BookArchive(byName) { start, length ->
                if (start >= base) tail.copyOfRange(start - base, start - base + length) else read(start, length)
            }
        }

        private fun ByteArray.short(i: Int) = (this[i].toInt() and 255) or ((this[i + 1].toInt() and 255) shl 8)
        private fun ByteArray.int(i: Int) = short(i) or (short(i + 2) shl 16)
    }
}
