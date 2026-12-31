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
 * - [toggle] from the options' switch. While it is on ([enabled]) the store keeps the shader off and the picture at Fit;
 * - [onSaved] with the stored setting (`ambient_lighting`), as it is read and whenever it changes, and [onFirstFrame] at
 *   each file's first frame: once both have come, in either order, it comes on where the setting has it on. That happens
 *   once in a player, and not after the viewer changed the picture here, so what they chose stays;
 * - [suspend] when the fit or the zoom changes (the picture no longer letterboxed as the shader draws it): off, the
 *   stored setting as it is;
 * - [offForShader] when a shader preset other than Off starts: off, and stored off;
 * - [onPictureInPicture] as the player enters and leaves picture in picture, which shows no bars.
 * [persist] stores the viewer's choice (`ambient_lighting`). [scope] writes the shader's file. Call it on the main
 * thread.
 */
class AmbientLightingController(
    private val engine: PlayerEngine,
    private val shaderFiles: ShaderFiles,
    private val persist: (Boolean) -> Unit,
    private val scope: CoroutineScope,
) {
    /** It is on in this player; in picture in picture it waits ([showing]). */
    var enabled: Boolean = false
        private set

    /** The stored setting; null until it was read. */
    private var saved: Boolean? = null
    private var firstFrameShown = false
    private var restoreArmed = true
    private var pictureInPicture = false

    /** The engine draws it, or its shader is being written for that. */
    private var showing = false
    private var job: Job? = null

    /** Turns it off, or on; stores the choice. */
    fun toggle() {
        restoreArmed = false
        set(!enabled)
        persist(enabled)
    }

    /** The stored setting. */
    fun onSaved(on: Boolean) {
        saved = on
        restore()
    }

    /** The first frame of a file. */
    fun onFirstFrame() {
        firstFrameShown = true
        restore()
    }

    private fun restore() {
        val on = saved ?: return
        if (!restoreArmed || !firstFrameShown) return
        restoreArmed = false
        if (on) set(true)
    }

    /** The fit or the zoom changed: off for this player, the stored setting kept. */
    fun suspend() {
        restoreArmed = false
        set(false)
    }

    /** A shader preset other than Off started: off, and stored off, also where it was off for this player alone. */
    fun offForShader() {
        val storedOn = enabled || saved != false
        restoreArmed = false
        set(false)
        if (storedOn) persist(false)
    }

    fun onPictureInPicture(active: Boolean) {
        pictureInPicture = active
        show()
    }

    private fun set(on: Boolean) {
        enabled = on
        show()
    }

    private fun show() {
        val show = enabled && !pictureInPicture
        if (show == showing) return
        showing = show
        job?.cancel()
        if (!show) {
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
                showing = false
                return@launch
            }
            engine.setAmbientLighting(shader)
        }
    }

    private companion object {
        const val TAG = "AmbientLighting"
    }
}
