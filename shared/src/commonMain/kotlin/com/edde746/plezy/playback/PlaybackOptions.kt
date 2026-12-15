package com.edde746.plezy.playback

import com.edde746.plezy.data.settings.DeviceSettings
import dev.edde746.mpv.engine.HardwareDecoder
import dev.edde746.mpv.engine.PlaybackOptions

/**
 * The options a file plays with under this device's [settings] on a platform whose hardware decoder is [decoder]
 * ([com.edde746.plezy.app.PlatformPlayback.hardwareDecoder]): the Hardware decoding setting, the Buffer Size setting
 * in MiB (Auto leaves the size to the engine) and the Deinterlacing setting. The playback session reads the
 * settings as each file loads, so a setting changed while a file plays applies from the next file.
 */
fun PlaybackOptions.Companion.of(settings: DeviceSettings, decoder: HardwareDecoder): PlaybackOptions =
    of(settings.hardwareDecoding, settings.cacheSizeMegabytes, decoder, settings.deinterlace.engine)

/**
 * Whether a Buffer Size of [megabytes] is large for a device with [memoryBytes] of memory: what the player holds for it,
 * the size ahead and the part it keeps behind, passes a quarter of the memory.
 */
fun bufferSizeIsLarge(megabytes: Int, memoryBytes: Long): Boolean {
    // The decoder doesn't change the sizes.
    val options = PlaybackOptions.of(false, megabytes, HardwareDecoder.ANDROID)
    return options.demuxerMaxBytes + options.demuxerMaxBackBytes > memoryBytes / 4
}
