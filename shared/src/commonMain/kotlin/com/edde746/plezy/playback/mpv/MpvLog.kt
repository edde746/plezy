package com.edde746.plezy.playback.mpv

import com.edde746.plezy.log.Log
import com.edde746.plezy.log.Redactor
import dev.edde746.mpv.engine.EngineLog
import dev.edde746.mpv.engine.EngineLogger

/**
 * mpv's own log lines in the app's log ([Log]: the platform's console, View Logs, uploaded logs), redacted there as
 * every line is: mpv names the URLs it opens, and stream URLs carry keys.
 */
object MpvLog {
    /**
     * The engines' log ([EngineLog]): their lines and mpv's go to the app's log under their tags, redacted by the app's
     * own [Redactor], which also redacts the error text an engine keeps ([dev.edde746.mpv.engine.EngineError.message]).
     */
    val engine: EngineLog = EngineLog(
        logger = { level, tag, message, error -> Log.log(level.app, tag, error) { message } },
        redact = Redactor::redact,
    )

    private val EngineLogger.Level.app: Log.Level
        get() = when (this) {
            EngineLogger.Level.DEBUG -> Log.Level.DEBUG
            EngineLogger.Level.INFO -> Log.Level.INFO
            EngineLogger.Level.WARN -> Log.Level.WARN
            EngineLogger.Level.ERROR -> Log.Level.ERROR
        }

    /**
     * The app's level for one of mpv's, by its `mpv_log_level` name (mpv-android spells `v` out as `verbose`): fatal
     * and error are errors, warn a warning, info and verbose info, debug and trace (and a name mpv adds later) debug.
     */
    fun level(mpvLevel: String): Log.Level = when (mpvLevel.lowercase()) {
        "fatal", "error" -> Log.Level.ERROR
        "warn" -> Log.Level.WARN
        "info", "v", "verbose" -> Log.Level.INFO
        else -> Log.Level.DEBUG
    }

    /** Writes [text], a line of mpv's module [prefix] at [level], as `[prefix] text`. */
    fun write(level: Log.Level, prefix: String, text: String) = Log.log(level, TAG, null) { "[$prefix] ${text.trimEnd()}" }

    private const val TAG = "mpv"
}
