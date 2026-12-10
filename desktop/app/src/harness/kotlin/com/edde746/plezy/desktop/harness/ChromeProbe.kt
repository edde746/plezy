package com.edde746.plezy.desktop.harness

import com.edde746.plezy.desktop.WindowProbe
import java.awt.Component
import java.awt.Window
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout.ADDRESS
import java.lang.foreign.ValueLayout.JAVA_BYTE
import java.lang.foreign.ValueLayout.JAVA_INT
import java.lang.foreign.ValueLayout.JAVA_LONG

/**
 * What the report reads back from the OS about the app's windows: whether a window's system chrome is dark (as
 * kmp-kit's `DesktopWindow.useChrome` drew it), and the process's handle counts on Windows (the libmpv handle leak
 * check).
 */
internal object ChromeProbe {
    private val windows = System.getProperty("os.name").startsWith("Windows")

    /**
     * Whether [window]'s chrome is dark: DWM's frame on Windows, both X hints KWin and Mutter draw from under X11
     * (`_KDE_NET_WM_COLOR_SCHEME` is Breeze Dark's, `_GTK_THEME_VARIANT` "dark"); null under Wayland, which has
     * nothing to read back.
     */
    fun hasDarkChrome(window: Window): Boolean? = when {
        windows -> Win32Probe.darkFrame(WindowProbe.hwnd(window))
        x11 -> X11Probe.withWindow(window) { display, xWindow ->
            X11Probe.text(display, xWindow, "_KDE_NET_WM_COLOR_SCHEME") == BREEZE_DARK && X11Probe.text(display, xWindow, "_GTK_THEME_VARIANT") == "dark"
        }
        else -> null
    }

    /** Kernel, GDI and USER handle counts on Windows; empty elsewhere. */
    fun processHandleCounts(): Map<String, Int> = if (windows) Win32Probe.handleCounts() else emptyMap()

    private const val BREEZE_DARK = "/usr/share/color-schemes/BreezeDark.colors"

    private val x11 by lazy { java.awt.Toolkit.getDefaultToolkit().javaClass.name == "sun.awt.X11.XToolkit" }
}

private fun SymbolLookup.handle(name: String, descriptor: FunctionDescriptor) =
    Linker.nativeLinker().downcallHandle(find(name).orElseThrow(), descriptor)

private object Win32Probe {
    /** DWMWA_USE_IMMERSIVE_DARK_MODE: 20 since Windows 10 20H1, 19 on the builds before it (1809 to 1909). */
    private val DARK_MODE_ATTRIBUTES = intArrayOf(20, 19)
    private val dwmapi = SymbolLookup.libraryLookup("dwmapi", Arena.global())
    private val user32 = SymbolLookup.libraryLookup("user32", Arena.global())
    private val kernel32 = SymbolLookup.libraryLookup("kernel32", Arena.global())
    private val dwmGetWindowAttribute = dwmapi.handle("DwmGetWindowAttribute", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT))
    private val getCurrentProcess = kernel32.handle("GetCurrentProcess", FunctionDescriptor.of(ADDRESS))
    private val getProcessHandleCount = kernel32.handle("GetProcessHandleCount", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS))
    private val getGuiResources = user32.handle("GetGuiResources", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT))

    fun darkFrame(hwnd: Long): Boolean = Arena.ofConfined().use { a ->
        val value = a.allocate(JAVA_INT)
        check(DARK_MODE_ATTRIBUTES.any { dwmGetWindowAttribute.invokeWithArguments(MemorySegment.ofAddress(hwnd), it, value, 4) as Int == 0 }) {
            "Windows can't say whether window $hwnd's frame is dark (DwmGetWindowAttribute)"
        }
        value.get(JAVA_INT, 0) != 0
    }

    fun handleCounts(): Map<String, Int> = Arena.ofConfined().use { a ->
        val process = getCurrentProcess.invokeWithArguments() as MemorySegment
        val count = a.allocate(JAVA_INT)
        getProcessHandleCount.invokeWithArguments(process, count)
        mapOf(
            "kernel" to count.get(JAVA_INT, 0),
            "gdi" to getGuiResources.invokeWithArguments(process, 0) as Int,
            "user" to getGuiResources.invokeWithArguments(process, 1) as Int,
        )
    }
}

private object X11Probe {
    private const val ANY_PROPERTY_TYPE = 0L
    private val x11 = SymbolLookup.libraryLookup("libX11.so.6", Arena.global())
    private val xInternAtom = x11.handle("XInternAtom", FunctionDescriptor.of(JAVA_LONG, ADDRESS, ADDRESS, JAVA_INT))
    private val xGetWindowProperty = x11.handle(
        "XGetWindowProperty",
        FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_LONG, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
    )
    private val xFree = x11.handle("XFree", FunctionDescriptor.of(JAVA_INT, ADDRESS))

    /** [window]'s X window and AWT's X connection, under AWT's lock (`--add-opens` of `java.desktop/sun.awt.X11`). */
    fun <T> withWindow(window: Window, use: (display: Long, xWindow: Long) -> T): T {
        val accessor = Class.forName("sun.awt.AWTAccessor").getMethod("getComponentAccessor").invoke(null)
        val peer = Class.forName("sun.awt.AWTAccessor\$ComponentAccessor").getMethod("getPeer", Component::class.java).invoke(accessor, window)
        val xWindow = Class.forName("sun.awt.X11.XBaseWindow").getMethod("getWindow").invoke(checkNotNull(peer) { "the window has no native window" }) as Long
        val toolkit = Class.forName("sun.awt.SunToolkit")
        toolkit.getMethod("awtLock").invoke(null)
        try {
            return use(Class.forName("sun.awt.X11.XToolkit").getMethod("getDisplay").invoke(null) as Long, xWindow)
        } finally {
            toolkit.getMethod("awtUnlock").invoke(null)
        }
    }

    /** [window]'s property [name] as text; null when it has none. */
    fun text(display: Long, window: Long, name: String): String? = Arena.ofConfined().use { a ->
        val type = a.allocate(JAVA_LONG)
        val format = a.allocate(JAVA_INT)
        val count = a.allocate(JAVA_LONG)
        val after = a.allocate(JAVA_LONG)
        val data = a.allocate(ADDRESS)
        val connection = MemorySegment.ofAddress(display)
        val atom = xInternAtom.invokeWithArguments(connection, a.allocateFrom(name), 0) as Long
        val status = xGetWindowProperty.invokeWithArguments(connection, window, atom, 0L, 1024L, 0, ANY_PROPERTY_TYPE, type, format, count, after, data) as Int
        check(status == 0) { "could not read the property $name of window $window (XGetWindowProperty: $status)" }
        val bytes = data.get(ADDRESS, 0)
        if (bytes.address() == 0L) return null
        try {
            if (type.get(JAVA_LONG, 0) == 0L) null else String(bytes.reinterpret(count.get(JAVA_LONG, 0)).toArray(JAVA_BYTE))
        } finally {
            xFree.invokeWithArguments(bytes)
        }
    }
}
