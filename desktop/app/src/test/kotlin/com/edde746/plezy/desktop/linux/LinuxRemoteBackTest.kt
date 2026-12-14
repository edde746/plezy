package com.edde746.plezy.desktop.linux

import java.awt.event.KeyEvent
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LinuxRemoteBackTest {
    @Test
    fun `the kernels Back key without a key code is Back`() {
        assertTrue(isRemoteBack(KeyEvent.VK_UNDEFINED, 166))
    }

    @Test
    fun `other unnamed keys and the keys AWT names are not Back`() {
        assertFalse(isRemoteBack(KeyEvent.VK_UNDEFINED, 167), "XF86Forward")
        assertFalse(isRemoteBack(KeyEvent.VK_UNDEFINED, 0), "a typed key")
        assertFalse(isRemoteBack(KeyEvent.VK_ESCAPE, 9))
        assertFalse(isRemoteBack(KeyEvent.VK_BACK_SPACE, 22))
    }
}
