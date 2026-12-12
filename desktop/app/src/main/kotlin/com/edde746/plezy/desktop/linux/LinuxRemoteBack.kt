package com.edde746.plezy.desktop.linux

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.nativeKeyCode
import java.awt.KeyboardFocusManager
import java.awt.event.KeyEvent

/** The X and xkb keycode of the kernel's KEY_BACK (158, plus 8): the XF86Back key of remotes, air mice and keyboards. */
private const val BACK_RAW_CODE = 166L

/**
 * A Linux key event is a remote's Back: AWT names no key for it, on X11 and Wayland alike, so it comes with no key code
 * ([KeyEvent.VK_UNDEFINED]), only its raw keycode.
 */
internal fun isRemoteBack(keyCode: Int, rawCode: Long): Boolean = keyCode == KeyEvent.VK_UNDEFINED && rawCode == BACK_RAW_CODE

/**
 * Gives a remote's Back ([isRemoteBack]) Compose's Back key code before the app's windows see it, so it goes back on every
 * screen and in the player, as a game controller's B does (`DesktopGamepad`). The raw keycode is a private field of the
 * event, which the app's JVM flags open (`java.awt.event`).
 */
internal fun installRemoteBack() {
    val rawCode = KeyEvent::class.java.getDeclaredField("rawCode").apply { isAccessible = true }
    KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher { event ->
        if (isRemoteBack(event.keyCode, rawCode.getLong(event))) event.keyCode = Key.Back.nativeKeyCode
        false
    }
}
