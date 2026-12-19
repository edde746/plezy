package com.edde746.plezy

import android.content.Context
import com.edde746.plezy.data.settings.DeviceSettings
import com.edde746.plezy.playback.mpv.MpvLog
import com.edde746.plezy.playback.mpv.MpvStartup
import dev.edde746.mpv.engine.AudioChannels
import dev.edde746.mpv.engine.AudioState
import dev.edde746.mpv.engine.MpvUserConfig
import dev.edde746.mpv.engine.PlayerEngine
import dev.edde746.mpv.engine.PlayerEngineListener
import dev.edde746.mpv.engine.android.AndroidEngineOptions
import dev.edde746.mpv.engine.android.AndroidSubtitleFonts
import dev.edde746.mpv.engine.android.HdrToSdr
import dev.edde746.mpv.engine.android.MpvEngineEvents
import dev.edde746.mpv.engine.android.MpvPlayerEngine

/**
 * The library's mpv engine ([mpv]) as Plezy plays with it: built from the playback's [settings], and recording what
 * plays in [PlaybackDiagnostics] for the next launch's exit report: the playback from its load's start, so a crash
 * while mpv opens the file names it, the audio state it applied and its state as it changes. [extraOptions] and
 * [events] are a debug launch's.
 */
class PlezyMpvEngine private constructor(
    val mpv: MpvPlayerEngine,
    private val diagnostics: PlaybackDiagnostics,
) : PlayerEngine by mpv {
    constructor(
        context: Context,
        settings: DeviceSettings,
        tv: Boolean,
        subtitleFonts: AndroidSubtitleFonts?,
        extraOptions: Map<String, String>,
        events: MpvEngineEvents,
    ) : this(context, PlaybackDiagnostics(context, PlaybackDiagnostics.PLAYER_MPV), settings, tv, subtitleFonts, extraOptions, events)

    private constructor(
        context: Context,
        diagnostics: PlaybackDiagnostics,
        settings: DeviceSettings,
        tv: Boolean,
        subtitleFonts: AndroidSubtitleFonts?,
        extraOptions: Map<String, String>,
        events: MpvEngineEvents,
    ) : this(MpvPlayerEngine(context, engineOptions(settings, tv, subtitleFonts, extraOptions, diagnosed(events, diagnostics))), diagnostics)

    override fun setListener(listener: PlayerEngineListener?) {
        mpv.setListener(
            listener?.let {
                PlayerEngineListener { state ->
                    diagnostics.update(state)
                    it.onState(state)
                }
            },
        )
    }

    override fun release() {
        mpv.release()
        diagnostics.released()
    }

    internal companion object {
        private const val SUB_SCALE_WITH_WINDOW = "sub-scale-with-window"

        /**
         * Startup mpv options layered after the engine's defaults and [userConfig]. On Android TV, mpv-engine-android's
         * portrait-phone workaround (`sub-scale-with-window=no`) shrinks plain-text subtitles in letterboxed widescreen
         * videos relative to 16:9; restore mpv's default `yes` (matching tvOS and desktop) unless the user's mpv.conf
         * sets `sub-scale-with-window` itself or [extraOptions] overrides it.
         */
        internal fun startupExtraOptions(
            tv: Boolean,
            userConfig: MpvUserConfig,
            extraOptions: Map<String, String>,
        ): Map<String, String> =
            if (tv && userConfig.appWrites(SUB_SCALE_WITH_WINDOW)) {
                mapOf(SUB_SCALE_WITH_WINDOW to "yes") + extraOptions
            } else {
                extraOptions
            }

        /**
         * [events], and into [diagnostics] the playback as its load starts ([MpvEngineEvents.onLoad], before mpv opens
         * the file) and the audio state the engine applied.
         */
        internal fun diagnosed(events: MpvEngineEvents, diagnostics: PlaybackDiagnostics): MpvEngineEvents = object : MpvEngineEvents by events {
            override fun onLoad() {
                diagnostics.opened()
                events.onLoad()
            }

            override fun onAudioState(state: AudioState) {
                diagnostics.audio(normalization = state.normalization, downmix = state.channels == AudioChannels.STEREO)
                events.onAudioState(state)
            }
        }

        private fun engineOptions(
            settings: DeviceSettings,
            tv: Boolean,
            subtitleFonts: AndroidSubtitleFonts?,
            extraOptions: Map<String, String>,
            events: MpvEngineEvents,
        ): AndroidEngineOptions {
            val resolvedUserConfig = MpvStartup.userConfig(settings)
            return AndroidEngineOptions {
                this.extraOptions = startupExtraOptions(tv, resolvedUserConfig, extraOptions)
                this.tv = tv
                this.subtitleFonts = subtitleFonts
                osdRenderScale = settings.subtitleRenderResolution.androidRenderScale
                hdrOutput = settings.hdr
                dolbyVisionOutput = !settings.disableDolbyVision
                dolbyVisionConversion = settings.dvConversionMode.engine
                hdrToSdr = HdrToSdr.entries.first { it.mpv == settings.hdrSdrConversion.wire }
                volumeMax = MpvStartup.volumeMax(settings)
                logLevel = MpvStartup.logLevel(settings.debugLogging)
                userConfig = resolvedUserConfig
                log = MpvLog.engine
                this.events = events
            }
        }
    }
}
