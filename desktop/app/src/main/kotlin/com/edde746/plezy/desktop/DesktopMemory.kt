package com.edde746.plezy.desktop

import java.io.IOException
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout.ADDRESS
import java.lang.foreign.ValueLayout.JAVA_INT
import java.lang.foreign.ValueLayout.JAVA_LONG
import java.nio.file.Files
import java.nio.file.Path

/** The machine's total memory, which a large Buffer Size is warned against. */
internal object DesktopMemory {
    private val isWindows = System.getProperty("os.name").startsWith("Windows")

    /**
     * The machine's physical memory: `GlobalMemoryStatusEx`'s total on Windows, `MemTotal` of `/proc/meminfo` on Linux;
     * null when it can't be read.
     */
    fun totalBytes(): Long? = if (isWindows) Windows.totalPhysical() else linuxTotal()

    private fun linuxTotal(): Long? = try {
        Files.readAllLines(Path.of("/proc/meminfo")).firstOrNull { it.startsWith("MemTotal:") }
            ?.substringAfter(':')?.trim()?.substringBefore(' ')?.toLongOrNull()?.let { kb -> kb * 1024 }
    } catch (e: IOException) {
        System.err.println("plezy: the machine's memory couldn't be read: $e")
        null
    }

    /** kernel32's `GlobalMemoryStatusEx`, bound on first use. */
    private object Windows {
        private val kernel32 = SymbolLookup.libraryLookup("kernel32", Arena.global())
        private val memoryStatus = kernel32.bind("GlobalMemoryStatusEx", FunctionDescriptor.of(JAVA_INT, ADDRESS))

        /** `MEMORYSTATUSEX`: `dwLength`, `dwMemoryLoad`, then seven `DWORDLONG`s, the first `ullTotalPhys`. */
        private const val STATUS_SIZE = 64
        private const val TOTAL_PHYS_OFFSET = 8L

        fun totalPhysical(): Long? = Arena.ofConfined().use { a ->
            val status = a.allocate(STATUS_SIZE.toLong(), 8).also { it.set(JAVA_INT, 0, STATUS_SIZE) }
            if (memoryStatus.int(status) == 0) null else status.get(JAVA_LONG, TOTAL_PHYS_OFFSET)
        }
    }
}
