package com.edde746.plezy.data

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.create
import platform.posix.memcpy

/** [bytes] as `Data`, copied in one go: Swift reads a Kotlin array a call per byte. */
@OptIn(BetaInteropApi::class, ExperimentalForeignApi::class)
fun dataOf(bytes: ByteArray): NSData =
    if (bytes.isEmpty()) NSData() else bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = bytes.size.toULong()) }

/** [data]'s bytes, copied in one go. */
@OptIn(ExperimentalForeignApi::class)
fun bytesOf(data: NSData): ByteArray {
    val length = data.length
    require(length <= Int.MAX_VALUE.toULong()) { "$length bytes don't fit a ByteArray" }
    val bytes = ByteArray(length.toInt())
    if (bytes.isNotEmpty()) bytes.usePinned { memcpy(it.addressOf(0), data.bytes, length) }
    return bytes
}
