package com.edde746.plezy.desktop.windows

import com.edde746.plezy.desktop.SystemAccessibility
import com.edde746.plezy.desktop.bind
import com.edde746.plezy.desktop.int
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout.ADDRESS
import java.lang.foreign.ValueLayout.JAVA_INT

/**
 * Windows's accessibility settings ([SystemAccessibility]): Settings → Accessibility → Visual effects → Animation
 * effects (`SPI_GETCLIENTAREAANIMATION`), whether a screen reader runs (`SPI_GETSCREENREADER`, which Narrator, NVDA
 * and JAWS set while they run) and Text size (`TextScaleFactor` under the user's `Software\Microsoft\Accessibility`,
 * a percentage from 100 to 225, absent at 100: the value `UISettings.TextScaleFactor` reports).
 */
internal object WindowsAccessibility {
    fun read(): SystemAccessibility = SystemAccessibility(
        reducedMotion = !flag(SPI_GETCLIENTAREAANIMATION),
        screenReader = flag(SPI_GETSCREENREADER),
        textScale = (WindowsRegistry.dword(WindowsRegistry.Root.CURRENT_USER, "Software\\Microsoft\\Accessibility", "TextScaleFactor") ?: 100L) / 100f,
    )

    /** The `BOOL` [action] of `SystemParametersInfoW` reads. */
    private fun flag(action: Int): Boolean = Arena.ofConfined().use { a ->
        val value = a.allocate(JAVA_INT)
        check(Api.systemParametersInfoW.int(action, 0, value, 0) != 0) { "SystemParametersInfoW($action) failed" }
        value.get(JAVA_INT, 0) != 0
    }

    private const val SPI_GETSCREENREADER = 0x0046
    private const val SPI_GETCLIENTAREAANIMATION = 0x1042

    /** user32's functions, bound on first use. */
    private object Api {
        private val user32 = SymbolLookup.libraryLookup("user32", Arena.global())

        val systemParametersInfoW = user32.bind("SystemParametersInfoW", FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS, JAVA_INT))
    }
}
