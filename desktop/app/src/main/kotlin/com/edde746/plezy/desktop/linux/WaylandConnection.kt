package com.edde746.plezy.desktop.linux

import com.edde746.plezy.desktop.bind
import com.edde746.plezy.desktop.int
import com.edde746.plezy.log.Log
import dev.edde746.mpv.engine.jvm.WaylandSession
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout

private const val TAG = "WaylandConnection"

/**
 * AWT's connection to the Wayland compositor under JetBrains Runtime's WLToolkit ([WaylandSession.active]). Once it
 * has failed (the compositor closed it, as when the session ends, or ended it over a protocol error) every request a
 * window makes (minimizing, hiding, disposing it) throws an `AWTError`, the window is already off the screen, and the
 * toolkit itself closes each window and ends the process (`WLToolkit.shutDownAfterServerError`).
 */
internal object WaylandConnection {
    /**
     * libwayland's `wl_display_get_error` on the toolkit's `wl_display`; null when it can't be reached (a runtime without
     * the toolkit's `WLDisplay`, libwayland-client or the function missing, no display yet), said once.
     */
    private val error: (() -> Int)? by lazy {
        try {
            val type = Class.forName("sun.awt.wl.WLDisplay")
            val pointer = type.getMethod("getDisplayPtr").invoke(type.getMethod("getInstance").invoke(null)) as Long
            if (pointer == 0L) {
                Log.w(TAG) { "the toolkit has no wl_display: its connection's state is unknown" }
                return@lazy null
            }
            val display = MemorySegment.ofAddress(pointer)
            val getError = SymbolLookup.libraryLookup("libwayland-client.so.0", Arena.global())
                .bind("wl_display_get_error", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS))
            return@lazy { getError.int(display) }
        } catch (e: ReflectiveOperationException) {
            Log.w(TAG, e) { "the toolkit's wl_display can't be read: its connection's state is unknown" }
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, e) { "libwayland-client can't be loaded: the connection's state is unknown" }
        } catch (e: NoSuchElementException) {
            Log.w(TAG, e) { "libwayland-client has no wl_display_get_error: the connection's state is unknown" }
        } catch (e: IllegalCallerException) {
            Log.w(TAG, e) { "native access is off: the connection's state is unknown" }
        }
        null
    }

    /**
     * The connection has failed: libwayland holds its error (`wl_display_get_error`). False off WLToolkit, and while
     * its state can't be read (the window is then treated as before, as connected). Any thread.
     */
    val lost: Boolean get() = WaylandSession.active && error?.invoke()?.let { it != 0 } == true
}
