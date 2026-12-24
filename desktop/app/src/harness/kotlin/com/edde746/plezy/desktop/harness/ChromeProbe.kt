package com.edde746.plezy.desktop.harness

import com.edde746.plezy.desktop.AppWindow
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout.ADDRESS
import java.lang.foreign.ValueLayout.JAVA_BYTE
import java.lang.foreign.ValueLayout.JAVA_INT
import java.lang.invoke.MethodHandle

/**
 * What the report reads back from the OS about the app's window: whether its system chrome is dark (the title bar
 * compose-dcomp darkens), and the process's handle counts on Windows (the libmpv handle leak check).
 */
internal object ChromeProbe {
    private val windows = System.getProperty("os.name").startsWith("Windows")

    /** Whether [window]'s chrome is dark: DWM's frame on Windows; null under Wayland, which has nothing to read back. */
    fun hasDarkChrome(window: AppWindow): Boolean? = if (windows) Win32Probe.darkFrame(window.hwnd) else null

    /** Kernel, GDI and USER handle counts on Windows; empty elsewhere. */
    fun processHandleCounts(): Map<String, Int> = if (windows) Win32Probe.handleCounts() else emptyMap()
}

/** The dialog a window owns (Windows), for the report. */
internal object Win32Dialogs {
    private const val GW_ENABLEDPOPUP = 6
    private val user32 = SymbolLookup.libraryLookup("user32", Arena.global())
    private val getWindow = user32.handle("GetWindow", FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT))
    private val getWindowTextW = user32.handle("GetWindowTextW", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT))
    private val getClassNameW = user32.handle("GetClassNameW", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT))
    private val getWindowRect = user32.handle("GetWindowRect", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS))

    /** The enabled popup [owner] owns (a modal dialog over it): its title, class and frame; null while it has none. */
    fun popup(owner: Long): Map<String, Any?>? = Arena.ofConfined().use { a ->
        val ownerWindow = MemorySegment.ofAddress(owner)
        val popup = getWindow.invokeWithArguments(ownerWindow, GW_ENABLEDPOPUP) as MemorySegment
        if (popup.address() == 0L || popup.address() == owner) return null
        val text = a.allocate(512)
        fun read(call: MethodHandle): String {
            val n = call.invokeWithArguments(popup, text, 256) as Int
            return String(text.asSlice(0, 2L * n).toArray(JAVA_BYTE), Charsets.UTF_16LE)
        }
        val title = read(getWindowTextW)
        val className = read(getClassNameW)
        val rect = a.allocate(16)
        getWindowRect.invokeWithArguments(popup, rect)
        val (left, top, right, bottom) = (0..3).map { rect.get(JAVA_INT, 4L * it) }
        linkedMapOf("title" to title, "class" to className, "frame" to listOf(left, top, right - left, bottom - top))
    }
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
