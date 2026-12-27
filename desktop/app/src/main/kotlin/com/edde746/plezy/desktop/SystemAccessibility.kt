package com.edde746.plezy.desktop

/**
 * What the OS's accessibility settings ask of the app (read by `WindowsAccessibility` and `LinuxAccessibility`): less
 * motion ([reducedMotion]), a screen reader running ([screenReader]) and text larger than the desktop's scale by
 * [textScale]; and, read with them, whether the desktop's own clock setting is 24-hour ([clock24], null without one).
 */
internal data class SystemAccessibility(
    val reducedMotion: Boolean = false,
    val screenReader: Boolean = false,
    val textScale: Float = 1f,
    val clock24: Boolean? = null,
)
