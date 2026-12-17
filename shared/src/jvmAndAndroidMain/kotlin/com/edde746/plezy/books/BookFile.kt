package com.edde746.plezy.books

import java.io.RandomAccessFile
import java.util.zip.Inflater
import kotlinx.io.files.Path

internal actual fun readBookAt(path: Path, start: Int, size: Int) = RandomAccessFile(path.toString(), "r").use { file ->
    file.seek(start.toLong())
    ByteArray(size).also { file.readFully(it) }
}

internal actual fun inflateEntry(packed: ByteArray, into: ByteArray) {
    val inflater = Inflater(true)
    try {
        inflater.setInput(packed)
        var filled = 0
        while (filled < into.size) {
            val n = inflater.inflate(into, filled, into.size - filled)
            require(n > 0)
            filled += n
        }
        require(inflater.inflate(ByteArray(1)) == 0 && inflater.finished() && inflater.remaining == 0)
    } finally {
        inflater.end()
    }
}
