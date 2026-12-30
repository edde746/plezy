package com.edde746.plezy.presentation.player

import com.edde746.plezy.log.Log
import java.io.File
import java.io.IOException
import java.io.InputStream

/** Linux's resident set (`VmRSS` of `/proc/self/status`, in kB) in bytes; null where it can't be read. */
internal fun procResidentBytes(): Long? = try {
    File("/proc/self/status").inputStream().use(::residentBytes)
} catch (e: IOException) {
    Log.d("memory", e) { "could not read the process's memory" }
    null
}

/** `VmRSS` of [status], read in small pieces: a line reader's buffers take 28 KB, and the memory watchdog reads it all through a playback. */
internal fun residentBytes(status: InputStream): Long? {
    val piece = ByteArray(1024)
    val text = StringBuilder()
    while (true) {
        val length = status.read(piece)
        if (length < 0) return null
        text.append(piece.decodeToString(0, length))
        val line = text.indexOf(RESIDENT)
        val end = if (line < 0) -1 else text.indexOf("\n", line + RESIDENT.length)
        if (end >= 0) return text.substring(line + RESIDENT.length, end).trim().substringBefore(' ').toLongOrNull()?.times(1024)
    }
}

private const val RESIDENT = "\nVmRSS:"
