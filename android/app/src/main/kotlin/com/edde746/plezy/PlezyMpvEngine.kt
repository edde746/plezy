package com.edde746.plezy

import android.content.Context
import com.edde746.plezy.data.settings.DeviceSettings
import com.edde746.plezy.playback.mpv.MpvLog
import com.edde746.plezy.playback.mpv.MpvStartup
import dev.edde746.mpv.engine.AudioChannels
import dev.edde746.mpv.engine.Downmix
import dev.edde746.mpv.engine.LoadRequest
import dev.edde746.mpv.engine.PlayerEngine
import dev.edde746.mpv.engine.PlayerEngineListener
import dev.edde746.mpv.engine.android.AndroidEngineOptions
import dev.edde746.mpv.engine.android.AndroidSubtitleFonts
import dev.edde746.mpv.engine.android.HdrToSdr
import dev.edde746.mpv.engine.android.MpvEngineEvents
import dev.edde746.mpv.engine.android.MpvPlayerEngine

/**
 * The library's mpv engine ([mpv]) as Plezy plays with it: built from the playback's [DeviceSettings]
 * ([engineOptions]), and recording what plays in [PlaybackDiagnostics] for the next launch's exit report.
 */
class PlezyMpvEngine(context: Context, val mpv: MpvPlayerEngine) : PlayerEngine by mpv {
    private val diagnostics = PlaybackDiagnostics(context, PlaybackDiagnostics.PLAYER_MPV)
    private var normalization = false
    private var downmix = false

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

    // Workaround until mpv-engine-android reports a file's open: a load request stands for it.
    override fun load(request: LoadRequest): Long {
        diagnostics.opened()
        diagnostics.audio(normalization, downmix)
        return mpv.load(request)
    }

    // Workaround until mpv-engine-android reports the audio state it took: the requested one is recorded.
    override fun setAudioNormalization(enabled: Boolean) {
        normalization = enabled
        diagnostics.audio(normalization, downmix)
        mpv.setAudioNormalization(enabled)
    }

    override fun setAudioChannels(channels: AudioChannels, downmix: Downmix) {
        this.downmix = channels == AudioChannels.STEREO
        diagnostics.audio(normalization, this.downmix)
        mpv.setAudioChannels(channels, downmix)
    }

    override fun release() {
        mpv.release()
        diagnostics.released()
    }

    companion object {
        /** The engine's options from the playback's [settings]; [extraOptions] and [events] are a debug launch's. */
        fun engineOptions(
            settings: DeviceSettings,
            tv: Boolean,
            subtitleFonts: AndroidSubtitleFonts?,
            extraOptions: Map<String, String>,
            events: MpvEngineEvents?,
        ): AndroidEngineOptions = AndroidEngineOptions {
            this.extraOptions = extraOptions
            this.tv = tv
            this.subtitleFonts = subtitleFonts
            osdRenderScale = settings.subtitleRenderResolution.androidRenderScale
            hdrOutput = settings.hdr
            dolbyVisionOutput = !settings.disableDolbyVision
            dolbyVisionConversion = settings.dvConversionMode.engine
            hdrToSdr = HdrToSdr.entries.first { it.mpv == settings.hdrSdrConversion.wire }
            volumeMax = MpvStartup.volumeMax(settings)
            logLevel = MpvStartup.logLevel(settings.debugLogging)
            userConfig = MpvStartup.userConfig(settings)
            log = MpvLog.engine
            this.events = events
        }
    }
}
