package com.edde746.plezy.playback.mpv

/**
 * The app's shaders in mpv's `glsl-shaders` on one core ([com.edde746.plezy.playback.PlayerEngine.setShaders]), called
 * on the core's thread with its commands ([command], false when mpv refuses one). A change takes out only the app's
 * own entries, so the shaders the user's mpv.conf lists ([MpvUserConfig]) stay ahead of them. Each path is a
 * `change-list` of its own, so no path needs the list's separator (`;` on Windows, `:` elsewhere) escaped. Ambient
 * lighting's shader goes back to the end after each change ([MpvAmbientLighting.afterShadersRebuilt]).
 */
class MpvShaderList(private val command: (args: List<String>) -> Boolean) {
    /** The paths mpv took, in its list now. */
    private var applied = emptyList<String>()

    /** The app's shaders become [paths], in order. */
    fun set(paths: List<String>) {
        for (path in applied) command(listOf("change-list", "glsl-shaders", "remove", path))
        applied = paths.filter { command(listOf("change-list", "glsl-shaders", "append", it)) }
    }
}
