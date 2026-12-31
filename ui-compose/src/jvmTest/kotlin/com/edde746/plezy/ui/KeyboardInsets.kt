package com.edde746.plezy.ui

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.platform.PlatformInsets
import androidx.compose.ui.platform.PlatformWindowInsets

/**
 * A window's insets with the on-screen keyboard [keyboard] px high over its foot, as it is now, and there the system's
 * navigation bar [navigationBar] px high and a display cutout [cutout] px high.
 */
@OptIn(InternalComposeUiApi::class)
internal class KeyboardInsets(navigationBar: Int = 0, cutout: Int = 0, keyboard: () -> Int) : PlatformWindowInsets {
    override val ime = object : PlatformInsets {
        override val left = 0
        override val top = 0
        override val right = 0
        override val bottom get() = keyboard()
    }
    override val systemBars = PlatformInsets(bottom = navigationBar)
    override val displayCutout = PlatformInsets(bottom = cutout)
}
