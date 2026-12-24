package com.edde746.plezy.desktop.windows

import com.edde746.plezy.desktop.bind
import com.edde746.plezy.desktop.int
import com.edde746.plezy.desktop.AppWindow
import dev.composedcomp.WindowPlacementMode
import dev.composedcomp.WindowPlacementSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout.ADDRESS
import java.lang.foreign.ValueLayout.JAVA_BYTE
import java.lang.foreign.ValueLayout.JAVA_INT
import java.lang.invoke.MethodHandle
import java.lang.invoke.MethodHandles
import java.lang.invoke.MethodType
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.time.Duration.Companion.milliseconds

/** A Win32 `RECT`. */
internal data class PlacementRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top

    fun offset(dx: Int, dy: Int) = PlacementRect(left + dx, top + dy, right + dx, bottom + dy)
}

/** A monitor's whole area and its work area (without the taskbar), in screen coordinates. */
internal data class PlacementMonitor(val bounds: PlacementRect, val work: PlacementRect)

/**
 * Win32's `WINDOWPLACEMENT`: the show state ([showCmd]), the minimized and maximized positions and the restored rect
 * ([normal], in the workspace coordinates of its monitor: screen coordinates less the work area's offset), stored as
 * its 44 bytes ([encode]), as the earlier releases stored it.
 */
internal data class WindowPlacement(
    val flags: Int,
    val showCmd: Int,
    val minX: Int,
    val minY: Int,
    val maxX: Int,
    val maxY: Int,
    val normal: PlacementRect,
) {
    /** The window shows maximized: maximized, or minimized from maximized (it restores to maximized). */
    val maximized: Boolean get() = showCmd == SW_SHOWMAXIMIZED || flags and WPF_RESTORETOMAXIMIZED != 0

    /**
     * The window opens as this placement left it: at its restored rect, maximized when it was. A rect on a monitor that
     * is gone (a laptop undocked, a TV off) keeps its size at the window's default position (compose-dcomp's restore), so
     * it never opens off screen.
     */
    fun snapshot() = WindowPlacementSnapshot(
        normal.left,
        normal.top,
        normal.width,
        normal.height,
        if (maximized) WindowPlacementMode.Maximized else WindowPlacementMode.Normal,
    )

    fun encode(): ByteArray = ByteBuffer.allocate(SIZE).order(ByteOrder.LITTLE_ENDIAN).apply {
        putInt(SIZE)
        putInt(flags)
        putInt(showCmd)
        putInt(minX)
        putInt(minY)
        putInt(maxX)
        putInt(maxY)
        putInt(normal.left)
        putInt(normal.top)
        putInt(normal.right)
        putInt(normal.bottom)
    }.array()

    companion object {
        /** `sizeof(WINDOWPLACEMENT)`. */
        const val SIZE = 44
        const val SW_SHOWMAXIMIZED = 3
        const val WPF_RESTORETOMAXIMIZED = 2

        /**
         * The placement in [bytes]; null unless they are a whole one with a restored rect of some size (a window can't
         * open at no size: compose-dcomp refuses such a placement, and the start with it).
         */
        fun decode(bytes: ByteArray): WindowPlacement? {
            if (bytes.size != SIZE) return null
            val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            b.getInt()
            return WindowPlacement(
                flags = b.getInt(),
                showCmd = b.getInt(),
                minX = b.getInt(),
                minY = b.getInt(),
                maxX = b.getInt(),
                maxY = b.getInt(),
                normal = PlacementRect(b.getInt(), b.getInt(), b.getInt(), b.getInt()),
            ).takeIf { it.normal.width > 0 && it.normal.height > 0 }
        }

        /**
         * [placement] of a window Aero Snap arranged (`IsWindowArranged`): Windows keeps the rect from before the snap
         * as the restored one, so the window's rect on screen ([windowRect]) takes its place, moved into the workspace
         * coordinates of its [monitor]. There is no way to snap a window again: the next start shows a window of its
         * own on that rect.
         */
        fun arranged(placement: WindowPlacement, windowRect: PlacementRect, monitor: PlacementMonitor): WindowPlacement =
            placement.copy(normal = windowRect.offset(monitor.bounds.left - monitor.work.left, monitor.bounds.top - monitor.work.top))
    }
}

/**
 * The app window's place on Windows, kept across starts in `HKCU\Software\Plezy` as `WindowPlacement` (a `REG_BINARY`
 * [WindowPlacement]), the value the earlier releases kept. The window opens there ([saved]); from [track] on, a move,
 * a resize, a maximize or a restore saves it 500 ms after the last one, never while the window is fullscreen (minimized
 * from fullscreen too: [AppWindow.isFullscreen]) or hidden; closing saves it at once ([saveOnClose]), the place from
 * before fullscreen if the window is fullscreen then ([fullscreenChanging]). A window Aero Snap arranged saves its rect
 * on screen ([WindowPlacement.arranged]). UI thread only.
 */
internal class WindowsWindowPlacement(private val window: AppWindow) {
    private var beforeFullscreen: WindowPlacement? = null
    private var pending: Job? = null

    /**
     * Saves the place after each move, resize, maximize or restore (Windows's location changes of the window), once
     * they rest. On the UI thread, whose messages bring the changes.
     */
    fun track(scope: CoroutineScope) {
        Win32Placement.onLocationChange(window.hwnd) {
            if (window.isFullscreen || !Win32Placement.isVisible(window.hwnd)) return@onLocationChange
            pending?.cancel()
            pending = scope.launch(Dispatchers.Main) {
                delay(SAVE_DELAY)
                save()
            }
        }
    }

    /** The window is about to enter or leave fullscreen: its place before fullscreen is kept for [saveOnClose]. */
    fun fullscreenChanging(entering: Boolean) {
        pending?.cancel()
        beforeFullscreen = if (entering) query() else null
    }

    fun saveOnClose() {
        pending?.cancel()
        val before = beforeFullscreen
        if (window.isFullscreen && before != null) write(before) else save()
    }

    private fun save() {
        if (!Win32Placement.isVisible(window.hwnd)) return
        query()?.let(::write)
    }

    private fun write(placement: WindowPlacement) {
        if (!WindowsRegistry.setBinary(WindowsRegistry.Root.CURRENT_USER, KEY, VALUE, placement.encode())) {
            System.err.println("plezy: the window's place couldn't be saved")
        }
    }

    /** The window's placement, its rect on screen in place of the restored one while Aero Snap arranges it. */
    private fun query(): WindowPlacement? {
        val handle = window.hwnd
        val placement = Win32Placement.get(handle) ?: return null
        if (!Win32Placement.isArranged(handle)) return placement
        val rect = Win32Placement.windowRect(handle) ?: return placement
        val monitor = Win32Placement.monitorOf(handle) ?: return placement
        return WindowPlacement.arranged(placement, rect, monitor)
    }

    companion object {
        const val KEY = "Software\\Plezy"
        const val VALUE = "WindowPlacement"
        private val SAVE_DELAY = 500.milliseconds

        /** Where the last start left the window ([WindowPlacement.snapshot]); null when nothing was saved. */
        fun saved(): WindowPlacementSnapshot? {
            // An unreadable registry must not stop the start: the window then opens where it would without a saved place.
            val bytes = try {
                WindowsRegistry.binary(WindowsRegistry.Root.CURRENT_USER, KEY, VALUE)
            } catch (e: IllegalStateException) {
                System.err.println("plezy: the window's saved place couldn't be read: ${e.message}")
                null
            }
            return bytes?.let(WindowPlacement::decode)?.snapshot()
        }
    }
}

/** user32's placement and monitor calls, bound on first use. */
private object Win32Placement {
    private val user32 = SymbolLookup.libraryLookup("user32", Arena.global())
    private val getWindowPlacement = user32.bind("GetWindowPlacement", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS))
    private val isWindowVisible = user32.bind("IsWindowVisible", FunctionDescriptor.of(JAVA_INT, ADDRESS))
    private val isIconic = user32.bind("IsIconic", FunctionDescriptor.of(JAVA_INT, ADDRESS))
    private val isZoomed = user32.bind("IsZoomed", FunctionDescriptor.of(JAVA_INT, ADDRESS))
    private val getWindowRect = user32.bind("GetWindowRect", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS))
    private val monitorFromWindow = user32.bind("MonitorFromWindow", FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT))
    private val getMonitorInfoW = user32.bind("GetMonitorInfoW", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS))
    private val setWinEventHook = user32.bind(
        "SetWinEventHook",
        FunctionDescriptor.of(ADDRESS, JAVA_INT, JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT),
    )

    /** Windows 10 1903 and later; exported without a header. */
    private val isWindowArranged: MethodHandle? = user32.find("IsWindowArranged").map {
        Linker.nativeLinker().downcallHandle(it, FunctionDescriptor.of(JAVA_INT, ADDRESS))
    }.orElse(null)

    private const val MONITOR_DEFAULTTONEAREST = 2
    private const val EVENT_OBJECT_LOCATIONCHANGE = 0x800B
    private const val WINEVENT_OUTOFCONTEXT = 0
    private const val OBJID_WINDOW = 0
    private const val CHILDID_SELF = 0

    /**
     * Runs [changed] on each move, resize, minimize, maximize or restore of [hwnd] from now on, on the calling thread,
     * whose message loop delivers them (an out-of-context WinEvent hook on this process's location changes).
     */
    fun onLocationChange(hwnd: Long, changed: () -> Unit) {
        val event = MethodHandles.lookup().findVirtual(
            LocationChanges::class.java,
            "event",
            MethodType.methodType(Void.TYPE, MemorySegment::class.java, Int::class.java, MemorySegment::class.java, Int::class.java, Int::class.java, Int::class.java, Int::class.java),
        ).bindTo(LocationChanges(hwnd, changed))
        val stub = Linker.nativeLinker().upcallStub(
            event,
            FunctionDescriptor.ofVoid(ADDRESS, JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT),
            Arena.global(),
        )
        val pid = ProcessHandle.current().pid().toInt()
        val hook = setWinEventHook.invokeWithArguments(EVENT_OBJECT_LOCATIONCHANGE, EVENT_OBJECT_LOCATIONCHANGE, MemorySegment.NULL, stub, pid, 0, WINEVENT_OUTOFCONTEXT) as MemorySegment
        check(hook.address() != 0L) { "SetWinEventHook failed" }
    }

    /** The hook's callback (WINEVENTPROC): the window's own location changes, not its children's, cursor's or caret's. */
    private class LocationChanges(private val hwnd: Long, private val changed: () -> Unit) {
        @Suppress("unused")
        fun event(hook: MemorySegment, event: Int, window: MemorySegment, idObject: Int, idChild: Int, thread: Int, time: Int) {
            if (window.address() == hwnd && idObject == OBJID_WINDOW && idChild == CHILDID_SELF) changed()
        }
    }
    private const val MONITORINFO_SIZE = 40

    private fun window(hwnd: Long) = MemorySegment.ofAddress(hwnd)

    fun get(hwnd: Long): WindowPlacement? = Arena.ofConfined().use { a ->
        val buffer = a.allocate(WindowPlacement.SIZE.toLong(), 4).also { it.set(JAVA_INT, 0, WindowPlacement.SIZE) }
        if (getWindowPlacement.int(window(hwnd), buffer) == 0) null else WindowPlacement.decode(buffer.toArray(JAVA_BYTE))
    }

    fun isVisible(hwnd: Long): Boolean = isWindowVisible.int(window(hwnd)) != 0

    /** Aero Snap arranged the window, neither minimized nor maximized. */
    fun isArranged(hwnd: Long): Boolean {
        val arranged = isWindowArranged ?: return false
        if (isIconic.int(window(hwnd)) != 0 || isZoomed.int(window(hwnd)) != 0) return false
        return arranged.int(window(hwnd)) != 0
    }

    fun windowRect(hwnd: Long): PlacementRect? = Arena.ofConfined().use { a ->
        val rect = a.allocate(16, 4)
        if (getWindowRect.int(window(hwnd), rect) == 0) null else rect.rect(0)
    }

    fun monitorOf(hwnd: Long): PlacementMonitor? = info(monitorFromWindow.invokeWithArguments(window(hwnd), MONITOR_DEFAULTTONEAREST) as MemorySegment)

    private fun info(monitor: MemorySegment): PlacementMonitor? {
        if (monitor.address() == 0L) return null
        return Arena.ofConfined().use { a ->
            val info = a.allocate(MONITORINFO_SIZE.toLong(), 4).also { it.set(JAVA_INT, 0, MONITORINFO_SIZE) }
            if (getMonitorInfoW.int(monitor, info) == 0) null else PlacementMonitor(info.rect(4), info.rect(20))
        }
    }

    private fun MemorySegment.rect(offset: Long) =
        PlacementRect(get(JAVA_INT, offset), get(JAVA_INT, offset + 4), get(JAVA_INT, offset + 8), get(JAVA_INT, offset + 12))
}
