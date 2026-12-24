package com.edde746.plezy.presentation.settings

/**
 * What the display, the OS and the audio route do here, as the platform detects them (capabilities are reported to
 * shared code).
 *
 * @param hdr videos can play in HDR.
 * @param audioPassthrough the audio route can take compressed formats undecoded.
 * @param passthroughTarget what passthrough hands the encoded audio to here, which its hint says.
 * @param hdrSubtitleBrightness subtitles over HDR video can be dimmed
 *   ([com.edde746.plezy.app.PlatformPlayback.setHdrSubtitleBrightness]).
 * @param memoryBytes the device's physical memory, which a large Buffer Size is warned against; null where unknown.
 */
data class DeviceFeatures(
    val hdr: Boolean,
    val audioPassthrough: Boolean,
    val passthroughTarget: PassthroughTarget = PassthroughTarget.RECEIVER,
    val memoryBytes: Long? = null,
    val hdrSubtitleBrightness: Boolean = false,
)

/** What audio passthrough sends Dolby and DTS to, undecoded ([DeviceFeatures.passthroughTarget]). */
enum class PassthroughTarget {
    /** A receiver or TV over HDMI or optical, which must decode it (Android, the desktop). */
    RECEIVER,

    /** The system's Dolby decoder (Apple); DTS and TrueHD play as multichannel PCM. */
    SYSTEM_DECODER,

    /** The system's Dolby decoder, and TrueHD Atmos and DTS:X as spatial audio (iOS and tvOS 26 and later). */
    SYSTEM_SPATIAL,
}
