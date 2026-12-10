package com.edde746.plezy.playback.mpv

import com.edde746.plezy.data.settings.DeviceSettings
import dev.edde746.mpv.engine.MpvUserConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import dev.edde746.mpv.engine.MpvState

/**
 * What a video engine's mpv takes from this device's settings as it starts, one table for every engine. The engine
 * sets [properties] and the stored audio output ([preferredAudioDevice]) once mpv runs, before the user's mpv.conf
 * ([userConfig]), so a line there wins; then [volumeMax] and the opening [volume], which the app keeps.
 */
object MpvStartup {
    /**
     * The user's mpv.conf ([DeviceSettings.mpvConfigText]) for an engine: mpv reads it after the engine's own options,
     * and its lines win over the app's later writes ([MpvUserConfig]). `hdr-enabled` and `hdr-tone-mapping` lines are
     * left out, with a warning: they are the player's HDR settings, not mpv options.
     */
    fun userConfig(settings: DeviceSettings): MpvUserConfig = MpvUserConfig.of(settings.mpvConfigText, APP_SETTINGS, MpvLog.engine)

    /**
     * The user's mpv.conf as text, for an engine that takes the text (the desktop's): [userConfig]'s, whose skipped
     * lines are blank (each logged once, here). Workaround until the desktop engine takes an [MpvUserConfig]: it reads
     * the library's `include=memory://` option.
     */
    fun userConfigText(settings: DeviceSettings): String =
        userConfig(settings).options.toMap()["include"]?.removePrefix("memory://").orEmpty()

    /** The names of the user's mpv.conf that are the player's own settings, each with why its line is skipped. */
    val APP_SETTINGS: Map<String, String> = listOf("hdr-enabled", "hdr-tone-mapping").associateWith {
        "it is the player's HDR setting, not an mpv option: set it in the player's HDR settings"
    }

    /**
     * The settings' properties, in their order: `msg-level` ([msgLevel]) and, on a [desktop], `screenshot-directory`,
     * the user's Pictures.
     */
    fun properties(settings: DeviceSettings, desktop: Boolean): List<Pair<String, String>> = buildList {
        add("msg-level" to msgLevel(settings.debugLogging))
        if (desktop) add("screenshot-directory" to SCREENSHOT_DIRECTORY)
    }

    /** `msg-level`: everything at debug with debug logging on (FFmpeg's video decoders only from warnings), else errors. */
    fun msgLevel(debugLogging: Boolean): String = if (debugLogging) "all=debug,ffmpeg/video=warn" else "all=error"

    /** The level the engine asks mpv's log messages at (`mpv_request_log_messages`): verbose with debug logging on. */
    fun logLevel(debugLogging: Boolean): String = if (debugLogging) "v" else "warn"

    /** Where mpv's `screenshot` command saves on the desktops: the user's Pictures. */
    const val SCREENSHOT_DIRECTORY = "~/Pictures"

    /**
     * The stored audio output ([DeviceSettings.audioOutputDevice]) when mpv's `audio-device-list` ([deviceList], its
     * JSON) has an entry of that name; null for `auto` and for a device not there now (unplugged: the system's choice
     * plays).
     */
    fun preferredAudioDevice(settings: DeviceSettings, deviceList: String?): String? =
        storedAudioDevice(settings)?.takeIf { it in audioDeviceNames(deviceList) }

    /** The stored audio output ([DeviceSettings.audioOutputDevice]); null for `auto`, the system's choice. */
    fun storedAudioDevice(settings: DeviceSettings): String? = settings.audioOutputDevice.takeIf { it.isNotEmpty() && it != AUTO }

    /** mpv's `volume-max`: the `max_volume` setting. */
    fun volumeMax(settings: DeviceSettings): Double = settings.maxVolume.toDouble()

    /** The volume the player opens at: the last one the viewer chose, within [volumeMax]. */
    fun volume(settings: DeviceSettings): Double = settings.volume.coerceIn(0.0, volumeMax(settings))

    /**
     * The `name`s of mpv's `audio-device-list` JSON; none for no list or text that isn't one. Workaround until
     * mpv-engine-core makes its audio device list parser public.
     */
    private fun audioDeviceNames(deviceList: String?): Set<String> {
        val devices = deviceList?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() } as? JsonArray ?: return emptySet()
        return devices.mapNotNullTo(mutableSetOf()) { ((it as? JsonObject)?.get("name") as? JsonPrimitive)?.takeIf { name -> name.isString }?.content }
    }

    private const val AUTO = "auto"
}
