package com.edde746.plezy.desktop

import com.edde746.plezy.desktop.linux.LinuxNotifications
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout.ADDRESS
import java.lang.foreign.ValueLayout.JAVA_INT
import java.nio.charset.StandardCharsets.UTF_16LE

/**
 * Tells the user [title] and [text] without a window of the app's, for when it can't open one: a message box on
 * Windows, which waits until it is closed; a notification of the desktop's on Linux, where a session without Wayland
 * has no other way every desktop shares.
 */
internal fun systemMessage(title: String, text: String) {
    if (!System.getProperty("os.name").startsWith("Windows")) return LinuxNotifications.show(title, text)
    Arena.ofConfined().use { a ->
        SymbolLookup.libraryLookup("user32", a)
            .bind("MessageBoxW", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, JAVA_INT))
            .int(MemorySegment.NULL, a.allocateFrom(text, UTF_16LE), a.allocateFrom(title, UTF_16LE), MB_ICONERROR)
    }
}

private const val MB_ICONERROR = 0x10
