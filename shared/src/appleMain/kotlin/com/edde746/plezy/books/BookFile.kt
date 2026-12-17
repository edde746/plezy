package com.edde746.plezy.books

import com.edde746.plezy.trackers.ids.inflateBytes
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import kotlinx.io.readByteArray
import kotlin.random.Random

internal actual fun temporaryBook() = Path(SystemTemporaryDirectory, "plezy-${Random.nextLong().toULong()}.book")

internal actual fun readBookAt(path: Path, start: Int, size: Int) = SystemFileSystem.source(path).buffered().use {
    it.skip(start.toLong())
    it.readByteArray(size)
}

internal actual fun inflateEntry(packed: ByteArray, into: ByteArray) = inflateBytes(packed, into, -15)
