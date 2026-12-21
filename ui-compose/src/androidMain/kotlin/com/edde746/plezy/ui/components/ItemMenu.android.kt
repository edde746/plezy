package com.edde746.plezy.ui.components

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.key

/** Alternate Android TV remote menu keycodes beyond standard `KEYCODE_MENU`. */
internal fun AndroidKeyEvent.isAndroidTvMenuKey(): Boolean = when (keyCode) {
    AndroidKeyEvent.KEYCODE_MEDIA_TOP_MENU,
    AndroidKeyEvent.KEYCODE_TV_CONTENTS_MENU,
    AndroidKeyEvent.KEYCODE_TV_MEDIA_CONTEXT_MENU,
    -> true
    else -> false
}

internal actual val KeyEvent.isContextMenuKey: Boolean
    get() = key == Key.Menu || key == Key.ButtonX || key == Key.ButtonY || nativeKeyEvent.isAndroidTvMenuKey()
