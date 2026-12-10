package com.edde746.plezy.desktop

import java.awt.Component
import java.awt.Rectangle
import java.awt.Window
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout.ADDRESS
import java.lang.foreign.ValueLayout.JAVA_INT
import javax.swing.JFrame
import kotlin.math.roundToInt

/**
 * Where a window is, `[x, y, width, height]` in physical pixels, for the test events and the harness's report: from
 * Win32 on Windows (AWT's coordinates are scaled there), from AWT times its scale on Linux. Reaching a window's HWND
 * takes `--add-exports` of `java.desktop/sun.awt` and `sun.awt.windows` (the app's JVM flags).
 */
internal object WindowProbe {
    private val isWindows = System.getProperty("os.name").startsWith("Windows")

    /**
     * [window]'s outer rect. On Linux a [fullscreen] window has no decorations (KWin drops them) while AWT keeps the
     * windowed insets, so the frame is the content area then.
     */
    fun frameRect(window: JFrame, fullscreen: Boolean): List<Int> = when {
        isWindows -> Win32Rects.window(hwnd(window))
        fullscreen -> contentRect(window) ?: physical(window, window.bounds)
        else -> physical(window, window.bounds)
    }

    /**
     * [window]'s content area (what Compose draws, inside the frame's decorations) in screen pixels on Linux (the
     * report's probes are relative to it); null on Windows, whose AWT coordinates are scaled, and for a window not
     * showing. Under Wayland a client never learns its window's position: the origin is 0, 0 there.
     */
    fun contentRect(window: JFrame): List<Int>? {
        if (isWindows || !window.isShowing) return null
        val pane = window.contentPane
        val origin = pane.locationOnScreen
        return physical(window, Rectangle(origin.x, origin.y, pane.width, pane.height))
    }

    /** The monitor under [window]. */
    fun monitorRect(window: JFrame): List<Int> =
        if (isWindows) Win32Rects.monitor(hwnd(window)) else physical(window, window.graphicsConfiguration.bounds)

    /** [window]'s HWND (Windows). */
    fun hwnd(window: Window): Long {
        val accessor = Class.forName("sun.awt.AWTAccessor").getMethod("getComponentAccessor").invoke(null)
        val peer = Class.forName("sun.awt.AWTAccessor\$ComponentAccessor").getMethod("getPeer", Component::class.java).invoke(accessor, window)
        return Class.forName("sun.awt.windows.WComponentPeer").getMethod("getHWnd").invoke(checkNotNull(peer) { "the window has no native window" }) as Long
    }

    /** AWT's units in physical pixels: times AWT's own scale. */
    private fun physical(window: Window, r: Rectangle): List<Int> {
        val s = window.graphicsConfiguration.defaultTransform.scaleX
        return listOf((r.x * s).roundToInt(), (r.y * s).roundToInt(), (r.width * s).roundToInt(), (r.height * s).roundToInt())
    }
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
