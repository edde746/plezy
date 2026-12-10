package com.edde746.plezy.playback

/**
 * The player's zoom ([dev.edde746.mpv.engine.VideoLayout.zoom]) as the viewer changes it; this device keeps the fit
 * chosen (`ScopedPlayerPrefs.boxFitMode`), per library or title as its scope says.
 */
object PlayerZoom {
    /** Zooming in or out by key moves the zoom by this. */
    const val STEP = 0.01

    /** The zoom menu's entries. */
    val PRESETS: List<Double> = listOf(0.5, 0.75, 0.9, 1.0, 1.1, 1.2, 1.3, 1.4, 1.5, 1.75, 2.0)
}
