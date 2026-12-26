package com.edde746.plezy.ui.player

import android.view.InputDevice
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.ui.input.key.KeyEvent
import com.edde746.plezy.input.InputKey
import com.edde746.plezy.input.KeySource
import com.edde746.plezy.ui.components.isAndroidTvMenuKey

// A full (alphabetic) keyboard is a keyboard; a remote, a D-pad, a gamepad and the system's synthesized keys are not.
internal actual fun KeyEvent.inputSource(): KeySource {
    val device = nativeKeyEvent.device ?: return KeySource.REMOTE
    val keyboard = device.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC && !device.isVirtual &&
        nativeKeyEvent.isFromSource(InputDevice.SOURCE_KEYBOARD) && !nativeKeyEvent.isFromSource(InputDevice.SOURCE_DPAD)
    return if (keyboard) KeySource.KEYBOARD else KeySource.REMOTE
}

internal actual fun KeyEvent.platformInputKey(): InputKey? = when {
    nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_BREAK -> InputKey.MEDIA_PAUSE
    nativeKeyEvent.isAndroidTvMenuKey() -> InputKey.MENU
    else -> null
}
