package com.edde746.plezy.playback

import com.edde746.plezy.log.Log
import dev.edde746.mpv.engine.AmbientLightingShader
import dev.edde746.mpv.engine.PlayerEngine
import dev.edde746.mpv.engine.ShaderFiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Ambient lighting: the bars beside a picture that doesn't fill the screen show a blurred, dimmed glow of the picture
 * instead of black. mpv draws it: its shader ([AmbientLightingShader]) runs last, after the user shaders, while mpv
 * scales the picture to the whole output (`keepaspect=no`) for the shader to place it back at its own aspect
 * ([PlayerEngine.setAmbientLighting]). Only mpv runs it (its GPU outputs, and libplacebo on Apple's display layer).
 *
 * The player store holds one per player where the device runs shaders and calls it as the viewer acts:
 * - [toggle] from the options' switch; it turns the shader off and the picture back to Fit while it turns on;
 * - [onFirstFrame] at each file's first frame: the stored setting ([saved], which the store keeps up to date) comes
 *   back at the first one only, so a change of fit or zoom that turned it off in this player stays;
 * - [suspend] when the fit or the zoom changes (the picture no longer letterboxed as the shader draws it): off, the
 *   stored setting as it is;
 * - [offForShader] when a shader preset other than Off starts: off, and stored off;
 * - [enterPictureInPicture] and [exitPictureInPicture] around picture in picture, which shows no bars.
 * [persist] stores the viewer's choice (`ambient_lighting`). [scope] writes the shader's file. Call it on the main
 * thread.
 */
class AmbientLightingController(
    private val engine: PlayerEngine,
    private val shaderFiles: ShaderFiles,
    private val persist: (Boolean) -> Unit,
    private val scope: CoroutineScope,
) {
    /** The stored setting (`ambient_lighting`), as the store last heard it. */
    var saved: Boolean = false

    /** It is on in this player. */
    var enabled: Boolean = false
        private set

    private var restoreArmed = true
    private var beforePictureInPicture = false
    private var job: Job? = null

    /** Turns it off, or on; stores the choice. True when it turned on: the shader goes off and the fit back to Fit. */
    fun toggle(): Boolean {
        set(!enabled)
        persist(enabled)
        return enabled
    }

    /** The first frame of a file: the stored setting at the first one. True when it turned on, as [toggle]. */
    fun onFirstFrame(): Boolean {
        if (!restoreArmed) return false
        restoreArmed = false
        if (!saved || enabled) return false
        set(true)
        return true
    }

    /** The fit or the zoom changed: off for this player, the stored setting kept. */
    fun suspend() = set(false)

    /** A shader preset other than Off started: off, and stored off. */
    fun offForShader() {
        if (!enabled) return
        set(false)
        persist(false)
    }

    fun enterPictureInPicture() {
        beforePictureInPicture = enabled
        set(false)
    }

    /** Back from picture in picture: on again if it was on before. True when it turned on, as [toggle]. */
    fun exitPictureInPicture(): Boolean {
        if (!beforePictureInPicture) return false
        beforePictureInPicture = false
        set(true)
        return true
    }

    private fun set(on: Boolean) {
        if (on == enabled) return
        enabled = on
        job?.cancel()
        if (!on) {
            engine.setAmbientLighting(null)
            return
        }
        job = scope.launch {
            val shader = try {
                shaderFiles.ambientLighting()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, e) { "Couldn't write the ambient lighting shader" }
                enabled = false
                return@launch
            }
            engine.setAmbientLighting(shader)
        }
    }

    private companion object {
        const val TAG = "AmbientLighting"
    }
}
