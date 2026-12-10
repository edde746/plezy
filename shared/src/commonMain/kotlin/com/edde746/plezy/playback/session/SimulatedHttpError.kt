package com.edde746.plezy.playback.session

import com.edde746.plezy.log.Log
import dev.edde746.mpv.engine.EngineError
import dev.edde746.mpv.engine.EngineErrorKind

/**
 * A development build's simulated server failure (the player's debug page, [PlayerSession.simulateHttpError]): the
 * warning FFmpeg logs for a real one and the error the player then reports, `HTTP <status>`.
 */
object SimulatedHttpError {
    fun of(status: Int): EngineError {
        Log.w("ffmpeg") { "https: HTTP error $status Simulated" }
        return EngineError("HTTP $status", status, EngineErrorKind.OPEN)
    }

    /** The failure a real response with [status] names; null for a status no rule singles out. */
    fun cause(status: Int): FailureCause? = when (status) {
        500, 509 -> FailureCause.SERVER_HTTP_LIMIT
        404 -> FailureCause.SERVER_HTTP_404
        503 -> FailureCause.SERVER_HTTP_503
        else -> null
    }
}
