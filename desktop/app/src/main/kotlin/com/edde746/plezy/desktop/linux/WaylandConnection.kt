package com.edde746.plezy.desktop.linux

import com.edde746.plezy.desktop.bind
import com.edde746.plezy.desktop.int
import dev.edde746.mpv.engine.jvm.WaylandSession
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout

/**
 * AWT's connection to the Wayland compositor under JetBrains Runtime's WLToolkit ([WaylandSession.active]). Once it
 * has failed (the compositor closed it, as when the session ends, or ended it over a protocol error) every request a
 * window makes (minimizing, hiding, disposing it) throws an `AWTError`, the window is already off the screen, and the
 * toolkit itself closes each window and ends the process (`WLToolkit.shutDownAfterServerError`).
 */
internal object WaylandConnection {
    private val getError by lazy {
        SymbolLookup.libraryLookup("libwayland-client.so.0", Arena.global())
            .bind("wl_display_get_error", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS))
    }

    /** The toolkit's `wl_display`. */
    private val display by lazy {
        val type = Class.forName("sun.awt.wl.WLDisplay")
        MemorySegment.ofAddress(type.getMethod("getDisplayPtr").invoke(type.getMethod("getInstance").invoke(null)) as Long)
    }

    /** The connection has failed: libwayland holds its error (`wl_display_get_error`). False off WLToolkit. Any thread. */
    val lost: Boolean get() = WaylandSession.active && getError.int(display) != 0
}
