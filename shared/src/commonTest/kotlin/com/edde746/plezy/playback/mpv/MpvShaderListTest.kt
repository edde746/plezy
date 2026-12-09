package com.edde746.plezy.playback.mpv

import kotlin.test.Test
import kotlin.test.assertEquals

/** The app's shaders in `glsl-shaders` change around the ones the user's mpv.conf put there, never over them. */
class MpvShaderListTest {
    /** mpv's list as `change-list` leaves it, starting with the config's shader. */
    private val list = mutableListOf("/conf/FSRCNNX.glsl")
    private val shaders = MpvShaderList { args ->
        val (_, name, op, path) = args
        check(name == "glsl-shaders")
        when (op) {
            "append" -> list.add(path)
            "remove" -> list.remove(path)
            else -> error("only the app's own entries change: $args")
        }
    }

    @Test
    fun aPresetChangeKeepsTheConfigsShadersAhead() {
        shaders.set(listOf("/app/a.glsl", "/app/b.glsl"))
        assertEquals(listOf("/conf/FSRCNNX.glsl", "/app/a.glsl", "/app/b.glsl"), list)
        shaders.set(listOf("/app/c.glsl"))
        assertEquals(listOf("/conf/FSRCNNX.glsl", "/app/c.glsl"), list)
        shaders.set(emptyList())
        assertEquals(listOf("/conf/FSRCNNX.glsl"), list)
    }
}
