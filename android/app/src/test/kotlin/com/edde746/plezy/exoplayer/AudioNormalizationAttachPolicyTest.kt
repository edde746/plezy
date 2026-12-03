package com.edde746.plezy.exoplayer

import android.media.AudioFormat
import com.edde746.plezy.exoplayer.AudioNormalizationAttachPolicy.Output
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AudioNormalizationAttachPolicyTest {

  private fun pcm(
    channelConfig: Int = AudioFormat.CHANNEL_OUT_STEREO,
    encoding: Int = AudioFormat.ENCODING_PCM_16BIT
  ): Output = Output(encoding = encoding, channelConfig = channelConfig, tunneling = false, offload = false)

  @Test
  fun startupWithoutAudioTrackStaysDetached() {
    // The session id exists before the first AudioTrack; attaching then is
    // what desynced playback that started with normalization on.
    assertNull(AudioNormalizationAttachPolicy.attachChannels(enabled = true, output = null))
  }

  @Test
  fun disabledNeverAttaches() {
    assertNull(AudioNormalizationAttachPolicy.attachChannels(enabled = false, output = pcm()))
  }

  @Test
  fun liveDecodedPcmTrackAttachesWithItsChannelCount() {
    assertEquals(2, AudioNormalizationAttachPolicy.attachChannels(true, pcm()))
    val surround = pcm(channelConfig = AudioFormat.CHANNEL_OUT_5POINT1, encoding = AudioFormat.ENCODING_PCM_FLOAT)
    assertEquals(6, AudioNormalizationAttachPolicy.attachChannels(true, surround))
    val surround71 = pcm(channelConfig = AudioFormat.CHANNEL_OUT_7POINT1_SURROUND)
    assertEquals(8, AudioNormalizationAttachPolicy.attachChannels(true, surround71))
  }

  @Test
  fun pcmWithoutChannelMaskFallsBackToStereo() {
    val noMask = pcm(channelConfig = 0)
    assertEquals(AudioNormalizationAttachPolicy.DEFAULT_CHANNELS, AudioNormalizationAttachPolicy.attachChannels(true, noMask))
  }

  @Test
  fun bitstreamTunneledAndOffloadedOutputsStayDetached() {
    assertNull(AudioNormalizationAttachPolicy.attachChannels(true, pcm(encoding = AudioFormat.ENCODING_E_AC3)))
    assertNull(AudioNormalizationAttachPolicy.attachChannels(true, pcm().copy(tunneling = true)))
    assertNull(AudioNormalizationAttachPolicy.attachChannels(true, pcm().copy(offload = true)))
  }
}
