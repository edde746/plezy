package com.edde746.plezy.presentation.player

import com.edde746.plezy.log.Log
import java.io.File
import java.io.IOException

/** Linux's resident set (`VmRSS` of `/proc/self/status`, in kB) in bytes; null where it can't be read. */
internal fun procResidentBytes(): Long? = try {
    File("/proc/self/status").useLines { lines -> lines.firstOrNull { it.startsWith("VmRSS:") } }
        ?.removePrefix("VmRSS:")?.trim()?.substringBefore(' ')?.toLongOrNull()?.times(1024)
} catch (e: IOException) {
    Log.d("memory", e) { "could not read the process's memory" }
    null
}
