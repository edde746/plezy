package com.edde746.plezy.exoplayer

/**
 * Decides when the loudness normalization effect may be attached to the audio session.
 *
 * The effect is attached only to a live AudioTrack that plays decoded PCM through the mixer
 * (not tunneled, not offloaded), keyed to that track's channel count. It is never attached to a
 * session that has no such track yet.
 *
 * Attaching earlier is what put audio behind video when playback started with normalization
 * already on: the player's session id exists before its first AudioTrack, so the effect was
 * created on an empty session (with a guessed stereo layout) and the AudioTrack was then built
 * into an existing effect chain. Turning normalization off and on during playback attached the
 * effect to the running PCM track instead, and that path stays in sync. Gating every attach on
 * a live PCM track makes startup take the same path as the toggle.
 */
internal object AudioNormalizationAttachPolicy {

  /** Used when a PCM track reports no channel mask. */
  const val DEFAULT_CHANNELS = 2

  /**
   * The output channel count to attach the effect with, or null when the effect must stay
   * detached (normalization off, no AudioTrack yet, or an output the effect cannot process).
   */
  fun attachChannels(enabled: Boolean, output: Output?): Int? {
    if (!enabled || output == null) return null
    if (output.tunneling || output.offload || !isPcmEncoding(output.encoding)) return null
    return Integer.bitCount(output.channelConfig).takeIf { it > 0 } ?: DEFAULT_CHANNELS
  }

  /** The parts of the current AudioTrack's configuration the decision depends on. */
  data class Output(val encoding: Int, val channelConfig: Int, val tunneling: Boolean, val offload: Boolean)
}
