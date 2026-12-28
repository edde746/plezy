package com.edde746.plezy.desktop

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The box a window that couldn't open shows names only what the platform it runs on needs. */
class WindowFailedMessageTest {
    @Test
    fun linuxNamesWaylandAndWindowsDirect3dEachAlone() {
        val linux = windowFailedMessage(linux = true)
        val windows = windowFailedMessage(linux = false)

        assertTrue("Wayland" in linux, linux)
        assertFalse("Direct3D" in linux, linux)
        assertTrue("Direct3D 12" in windows, windows)
        assertFalse("Wayland" in windows, windows)
    }
}
