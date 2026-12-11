package com.edde746.plezy.desktop

import dev.edde746.mpv.engine.jvm.MpvNatives
import java.nio.file.Path

/**
 * The libmpv of this process ([MpvNatives]), by Plezy's names: the directory is the `plezy.mpv.dir` system property
 * (Gradle's run task and the harness point it at the extracted mpv-build artifact, `build/mpv/<arch>/`), else the
 * `PLEZY_MPV_DIR` environment variable, else `mpv/` in the packaged app's resources, which mpv-engine-desktop looks in by
 * itself. On Linux the `plezy.mpv.preload` directory's shared objects load first (the Ubuntu libraries libmpv links,
 * which other distributions name otherwise; the Flatpak ships them on its library path and needs none).
 */
internal object MpvLibrary {
    const val DIR_PROPERTY = "plezy.mpv.dir"
    const val DIR_ENV = "PLEZY_MPV_DIR"
    const val PRELOAD_PROPERTY = "plezy.mpv.preload"

    /** Selects the directory for the process; every engine and music player calls it first. The same again does nothing. */
    fun select() {
        val preload = System.getProperty(PRELOAD_PROPERTY)?.let(Path::of)
        val directory = (System.getProperty(DIR_PROPERTY) ?: System.getenv(DIR_ENV))?.let(Path::of)
            ?: System.getProperty("compose.application.resources.dir")?.takeIf { preload != null }?.let { Path.of(it, "mpv") }
            ?: return
        MpvNatives.select(directory, preload)
    }
}
