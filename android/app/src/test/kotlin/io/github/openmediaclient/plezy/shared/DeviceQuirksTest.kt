package io.github.openmediaclient.plezy.shared

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceQuirksTest {

  private fun unreliable(
    manufacturer: String = "Amazon",
    model: String = "AFTMM",
    fps: Float = 23.976f
  ) = DeviceQuirks.hasUnreliableTunneledPlayback(manufacturer, model, fps)

  @Test
  fun fireTvStick4kJuddersOnFilmRateSoTunnelingIsWithdrawn() {
    assertTrue(unreliable(fps = 23.976f))
    assertTrue(unreliable(fps = 24f))
    assertTrue(unreliable(fps = 25f))
    assertTrue(unreliable(fps = 29.97f))
    assertTrue(unreliable(fps = DeviceQuirks.MAX_UNRELIABLE_TUNNELED_FPS))
  }

  @Test
  fun highFrameRateKeepsTunnelingOnTheSameDevice() {
    // Tunneling exists for this workload and Amazon recommends it here, so the
    // quirk must not reach 4K50/60 content.
    assertFalse(unreliable(fps = 50f))
    assertFalse(unreliable(fps = 59.94f))
    assertFalse(unreliable(fps = 60f))
  }

  @Test
  fun unknownFrameRateLeavesBehaviourUnchanged() {
    assertFalse(unreliable(fps = -1f))
    assertFalse(unreliable(fps = 0f))
  }

  @Test
  fun otherAmazonHardwareIsUnaffected() {
    // Only AFTMM was reported and A/B-tested; siblings keep stock behaviour.
    assertFalse(unreliable(model = "AFTKA"))
    assertFalse(unreliable(model = "AFTMM2"))
    assertFalse(unreliable(model = "AFTSSS"))
    assertFalse(unreliable(model = "KFMAWI"))
  }

  @Test
  fun otherManufacturersAreUnaffected() {
    assertFalse(unreliable(manufacturer = "NVIDIA", model = "SHIELD Android TV"))
    assertFalse(unreliable(manufacturer = "Sony", model = "BRAVIA 4K GB"))
  }

  @Test
  fun buildStringCasingDoesNotDefeatTheMatch() {
    assertTrue(unreliable(manufacturer = "amazon", model = "aftmm"))
  }

  @Test
  fun amlogicGoogleTvBoxesRaiseGraphicsBlackInDolbyVision() {
    // #2926: Xiaomi TV Box S 3rd Gen; the onn boxes report the same vendor string.
    assertTrue(DeviceQuirks.raisesGraphicsBlackInDolbyVision("Amlogic", "Xiaomi"))
    assertTrue(DeviceQuirks.raisesGraphicsBlackInDolbyVision("amlogic", "onn."))
  }

  @Test
  fun amlogicFireTvKeepsTheOpaqueLetterbox() {
    // The Fire TV Cube 3 is Amlogic but needs opaque black like the MediaTek Fire TVs.
    assertFalse(DeviceQuirks.raisesGraphicsBlackInDolbyVision("Amlogic", "Amazon"))
  }

  @Test
  fun otherSocsAndUnreportedVendorsKeepTheOpaqueLetterbox() {
    // MediaTek is where the opaque fill fixed gray bars (#2163); pre-S devices report no vendor.
    assertFalse(DeviceQuirks.raisesGraphicsBlackInDolbyVision("Mediatek", "Google"))
    assertFalse(DeviceQuirks.raisesGraphicsBlackInDolbyVision("NVIDIA", "NVIDIA"))
    assertFalse(DeviceQuirks.raisesGraphicsBlackInDolbyVision("unknown", "Xiaomi"))
    assertFalse(DeviceQuirks.raisesGraphicsBlackInDolbyVision(null, "Xiaomi"))
  }

  @Test
  fun amlogicAndMediatekTvBoxesDelayTheSubtitlePlane() {
    // #2894: SEI Box R 4K Plus (S905X4) and Google TV Streamer (MT8696) report these strings.
    assertTrue(DeviceQuirks.videoPlaneLagsGraphics("Amlogic", isTv = true))
    assertTrue(DeviceQuirks.videoPlaneLagsGraphics("Mediatek", isTv = true))
    assertTrue(DeviceQuirks.videoPlaneLagsGraphics("MediaTek", isTv = true))
  }

  @Test
  fun otherSocsPhonesAndUnreportedVendorsKeepTheSubtitlePlaneOnTheVideoTimestamp() {
    // The Shield (Tegra, API 28) reports no vendor and shows both planes on one refresh.
    assertFalse(DeviceQuirks.videoPlaneLagsGraphics(null, isTv = true))
    assertFalse(DeviceQuirks.videoPlaneLagsGraphics("NVIDIA", isTv = true))
    assertFalse(DeviceQuirks.videoPlaneLagsGraphics("Realtek", isTv = true))
    assertFalse(DeviceQuirks.videoPlaneLagsGraphics("Mediatek", isTv = false))
    assertFalse(DeviceQuirks.videoPlaneLagsGraphics("Amlogic", isTv = false))
  }
}
