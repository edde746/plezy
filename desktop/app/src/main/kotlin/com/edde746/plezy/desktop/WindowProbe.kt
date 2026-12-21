package com.edde746.plezy.desktop

import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout.ADDRESS
import java.lang.foreign.ValueLayout.JAVA_INT

/**
 * Where a window is, `[x, y, width, height]` in physical pixels, for the test events and the harness's report: from
 * Win32 on Windows; under Wayland a client never learns its window's position or its output, so there the window is its
 * content area at 0, 0 (the compositor draws its decorations) and the monitor is unknown.
 */
internal object WindowProbe {
    private val isWindows = System.getProperty("os.name").startsWith("Windows")

    /** [window]'s outer rect. */
    fun frameRect(window: AppWindow): List<Int> = if (isWindows) Win32Rects.window(window.hwnd) else content(window)

    /**
     * [window]'s content area (what Compose draws) under Wayland, where the report's probes are relative to it; null on
     * Windows.
     */
    fun contentRect(window: AppWindow): List<Int>? = if (isWindows) null else content(window)

    private fun content(window: AppWindow): List<Int> = window.state.sizePx.let { listOf(0, 0, it.width, it.height) }

    /** The monitor under [window] (Windows); null under Wayland. */
    fun monitorRect(window: AppWindow): List<Int>? = if (isWindows) Win32Rects.monitor(window.hwnd) else null
}

/** A window's and its monitor's rects from Win32. */
private object Win32Rects {
    private const val MONITOR_DEFAULTTONEAREST = 2
    private val user32 = SymbolLookup.libraryLookup("user32", Arena.global())
    private val getWindowRect = user32.bind("GetWindowRect", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS))
    private val monitorFromWindow = user32.bind("MonitorFromWindow", FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT))
    private val getMonitorInfoW = user32.bind("GetMonitorInfoW", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS))

    fun window(hwnd: Long): List<Int> = Arena.ofConfined().use { a ->
        val rect = a.allocate(16)
        check(getWindowRect.int(MemorySegment.ofAddress(hwnd), rect) != 0) { "GetWindowRect failed for window $hwnd" }
        rect.rect()
    }

    fun monitor(hwnd: Long): List<Int> = Arena.ofConfined().use { a ->
        val monitor = monitorFromWindow.invokeWithArguments(MemorySegment.ofAddress(hwnd), MONITOR_DEFAULTTONEAREST) as MemorySegment
        val info = a.allocate(40) // MONITORINFO: cbSize, rcMonitor, rcWork, dwFlags
        info.set(JAVA_INT, 0, 40)
        check(getMonitorInfoW.int(monitor, info) != 0) { "GetMonitorInfoW failed for window $hwnd" }
        info.asSlice(4, 16).rect()
    }

    /** A `RECT` as `[x, y, width, height]`. */
    private fun MemorySegment.rect(): List<Int> {
        val (left, top, right, bottom) = (0..3).map { get(JAVA_INT, 4L * it) }
        return listOf(left, top, right - left, bottom - top)
    }
}
