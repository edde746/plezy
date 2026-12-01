package io.github.openmediaclient.plezy.shared

import io.github.openmediaclient.plezy.shared.DisplayModeSelector.ModeInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class DisplayModeSelectorTest {

  // A typical 4K TV: panel-native modes plus lower-resolution HDMI modes.
  private val uhd60 = ModeInfo(1, 3840, 2160, 60f)
  private val uhd50 = ModeInfo(2, 3840, 2160, 50f)
  private val uhd24 = ModeInfo(3, 3840, 2160, 23.976f)
  private val fhd60 = ModeInfo(4, 1920, 1080, 60f)
  private val fhd50 = ModeInfo(5, 1920, 1080, 50f)
  private val fhd24 = ModeInfo(6, 1920, 1080, 23.976f)
  private val hd60 = ModeInfo(7, 1280, 720, 60f)
  private val sd60 = ModeInfo(8, 720, 480, 60f)
  private val allModes = listOf(uhd60, uhd50, uhd24, fhd60, fhd50, fhd24, hd60, sd60)

  // A variable-refresh phone panel: one resolution, several rates, and no
  // 23.976 mode. Only 120 Hz is an integer multiple of NTSC-fractional 24p.
  private val phone60 = ModeInfo(10, 1080, 2400, 60f)
  private val phone90 = ModeInfo(11, 1080, 2400, 90f)
  private val phone120 = ModeInfo(12, 1080, 2400, 120f)

  private fun select(
    fps: Float,
    current: ModeInfo = uhd60,
    modes: List<ModeInfo> = allModes,
    videoWidth: Int = 0,
    videoHeight: Int = 0,
    matchResolution: Boolean = false
  ) = DisplayModeSelector.findBestMode(fps, current, modes, videoWidth, videoHeight, matchResolution)

  // --- Resolution matching ---

  @Test
  fun resolutionMatchingPicksNativeResolutionAndRate() {
    val selection = select(23.976f, videoWidth = 1920, videoHeight = 1080, matchResolution = true)
    assertEquals(fhd24, selection?.mode)
  }

  @Test
  fun resolutionOnlyRequestKeepsCurrentRefreshRate() {
    val selection = select(0f, videoWidth = 1920, videoHeight = 1080, matchResolution = true)
    assertEquals(fhd60, selection?.mode)
  }

  @Test
  fun resolutionMatchingNeverDownscalesTheVideo() {
    // 1080p-class anamorphic content is wider than 720p even though shorter:
    // the smallest containing mode is 1080p, not 720p.
    val selection = select(0f, videoWidth = 1920, videoHeight = 800, matchResolution = true)
    assertEquals(fhd60, selection?.mode)
  }

  @Test
  fun resolutionWinsOverCadenceWhenNativeResolutionHasNoMatchingRate() {
    // No 720p24 mode exists; the 720p video still lands on 720p (TV upscales)
    // instead of widening back out to a 24 Hz mode at another resolution.
    val selection = select(23.976f, videoWidth = 1280, videoHeight = 720, matchResolution = true)
    assertEquals(hd60, selection?.mode)
  }

  @Test
  fun panelNativeContentStaysAtPanelResolution() {
    val selection = select(23.976f, videoWidth = 3840, videoHeight = 2160, matchResolution = true)
    assertEquals(uhd24, selection?.mode)
  }

  @Test
  fun panelNativeResolutionOnlyRequestNeedsNoSwitch() {
    val selection = select(0f, videoWidth = 3840, videoHeight = 2160, matchResolution = true)
    assertEquals(uhd60, selection?.mode) // caller sees modeId == current and skips
  }

  @Test
  fun sourceLargerThanPanelFallsBackToCadencePolicy() {
    val selection = select(23.976f, videoWidth = 7680, videoHeight = 4320, matchResolution = true)
    assertEquals(uhd24, selection?.mode) // Tier-1 refresh-only switch
  }

  @Test
  fun sourceLargerThanPanelWithoutFpsHasNoTarget() {
    assertNull(select(0f, videoWidth = 7680, videoHeight = 4320, matchResolution = true))
  }

  @Test
  fun resolutionMatchingWithoutDimensionsBehavesLikeCadenceOnly() {
    val selection = select(23.976f, matchResolution = true)
    assertEquals(uhd24, selection?.mode)
  }

  @Test
  fun resolutionOnlyPrefersRateClosestToCurrent() {
    // From a 50 Hz current mode, a resolution-only switch keeps 50 Hz.
    val selection = select(0f, current = uhd50, videoWidth = 1920, videoHeight = 1080, matchResolution = true)
    assertEquals(fhd50, selection?.mode)
  }

  // --- Cadence-only policy (matchResolution off): pre-existing behaviour ---

  @Test
  fun cadenceMatchingStaysAtCurrentResolution() {
    val selection = select(23.976f, videoWidth = 1920, videoHeight = 1080)
    assertEquals(uhd24, selection?.mode)
  }

  @Test
  fun cadenceTierTwoAllowsResolutionChangeButNeverBelowVideo() {
    // Panel has no 4K@24; only 1080p@24 remains for 1080p content.
    val modes = listOf(uhd60, uhd50, fhd60, fhd24, hd60)
    val selection = select(23.976f, modes = modes, videoWidth = 1920, videoHeight = 1080)
    assertEquals(fhd24, selection?.mode)
  }

  @Test
  fun cadenceTierTwoRequiresKnownDimensions() {
    val modes = listOf(uhd60, uhd50, fhd60, fhd24, hd60)
    assertNull(select(23.976f, modes = modes))
  }

  @Test
  fun invalidFpsWithoutResolutionRequestHasNoTarget() {
    assertNull(select(0f, videoWidth = 1920, videoHeight = 1080))
  }

  @Test
  fun multipleRateCountsAsCadenceMatch() {
    // 30 fps on a 60 Hz mode is a clean 2x pulldown; current 60 Hz mode wins.
    val selection = select(29.97f, current = uhd60, modes = listOf(uhd60, uhd50))
    assertNotNull(selection)
    assertEquals(uhd60, selection?.mode)
  }

  @Test
  fun halfRateContentTakesItsDoubledRateOverItsOwn() {
    // 25 and 29.97/30 fps show 2:2 at 50/60 Hz; the panel's 25/30 Hz modes
    // are a last resort (#3090). Precision still leads, so 29.97 fps takes
    // 59.94 over 60 as 59.94 fps content does, and the lowest multiple wins
    // over 100/120 Hz.
    val uhd25 = ModeInfo(60, 3840, 2160, 25f)
    val uhd2997 = ModeInfo(61, 3840, 2160, 29.97f)
    val uhd30 = ModeInfo(62, 3840, 2160, 30f)
    val uhd5994 = ModeInfo(63, 3840, 2160, 59.94f)
    val uhd100 = ModeInfo(64, 3840, 2160, 100f)
    val uhd120 = ModeInfo(65, 3840, 2160, 120f)
    val panel = allModes + listOf(uhd25, uhd2997, uhd30, uhd5994, uhd100, uhd120)
    assertEquals(uhd50, select(25f, modes = panel)?.mode)
    assertEquals(uhd5994, select(29.97f, modes = panel)?.mode)
    // Already at the doubled rate: nothing to renegotiate.
    assertEquals(uhd60, select(30f, modes = panel)?.mode)
  }

  @Test
  fun halfRateContentFallsBackToItsOwnRateWithoutADoubledMode() {
    // 60 Hz never settles 25 fps into a short cadence; 25 Hz still beats it.
    val uhd25 = ModeInfo(60, 3840, 2160, 25f)
    assertEquals(uhd25, select(25f, modes = listOf(uhd60, uhd25, uhd24))?.mode)
  }

  @Test
  fun offNominalHalfRateContentStillTakesItsDoubledRate() {
    // The tolerance scales with the multiple as for any content: 25.06 fps
    // is 2:2 at 50 Hz like 25 fps.
    val uhd25 = ModeInfo(60, 3840, 2160, 25f)
    assertEquals(uhd50, select(25.06f, modes = listOf(uhd60, uhd50, uhd25))?.mode)
  }

  @Test
  fun theNearerExactRateBeatsTheActiveOneWithinTolerance() {
    // 60.000004 is within RATE_TOLERANCE of 59.94, so both are "exact" for
    // 59.94 fps content; being the active mode must not keep the one that
    // drops a frame every ~17 s. Measured on Google TV, Shield and an Amlogic
    // box after 6fcac5243 applied the multiples tie-break to the exact tier.
    val uhd60000004 = ModeInfo(50, 3840, 2160, 60.000004f)
    val uhd5994 = ModeInfo(51, 3840, 2160, 59.94f)
    val panel = listOf(uhd60000004, uhd5994, uhd50, uhd24)
    assertEquals(uhd5994, select(59.94f, current = uhd60000004, modes = panel)?.mode)
    assertEquals(uhd60000004, select(60f, current = uhd5994, modes = panel)?.mode)
    // Already on the nearer rate: nothing to trade.
    assertEquals(uhd5994, select(59.94f, current = uhd5994, modes = panel)?.mode)
  }

  // --- Ranking among integer multiples ---

  // A 120 Hz TV panel exposing a 48 Hz mode and no 23.976 one (#2255).
  private val tv60 = ModeInfo(30, 1920, 1080, 60f)
  private val tv48 = ModeInfo(31, 1920, 1080, 48f)
  private val tv120 = ModeInfo(32, 1920, 1080, 120f)
  private val tv24 = ModeInfo(33, 1920, 1080, 23.976f)
  private val tv11988 = ModeInfo(34, 1920, 1080, 119.88f)

  @Test
  fun theHighestMultipleWinsWhenNoExactRateExists() {
    // 48 is nearer to 2 x 23.976 than 120 is to 5x, but on a 120 Hz panel a
    // 48 Hz mode is 2.5 refreshes per frame; 120 Hz is a whole 5:5.
    val selection = select(23.976f, current = tv60, modes = listOf(tv60, tv48, tv120))
    assertEquals(tv120, selection?.mode)
  }

  @Test
  fun aCurrentCleanMultipleIsNotTradedForAnother() {
    // Already at 120 Hz: 48 Hz's smaller error is not worth renegotiating
    // the panel for the same cadence class.
    val selection = select(23.976f, current = tv120, modes = listOf(tv60, tv48, tv120))
    assertEquals(tv120, selection?.mode)
    val stay = select(29.97f, current = tv60, modes = listOf(tv60, tv120))
    assertEquals(tv60, stay?.mode)
  }

  @Test
  fun halfRateContentRanksPrecisionThenTheActiveMode() {
    // 4:4 at 120 Hz is as clean as 2:2 at 60: no renegotiation down.
    assertEquals(tv120, select(30f, current = tv120, modes = listOf(tv60, tv120))?.mode)
    // 60 Hz repeats a 29.97 fps frame every ~17 s; 119.88 Hz is an exact 4:4.
    assertEquals(tv11988, select(29.97f, current = tv24, modes = listOf(tv24, tv60, tv11988))?.mode)
  }

  @Test
  fun anExactRateStillBeatsTheHighestMultiple() {
    val selection = select(23.976f, current = tv60, modes = listOf(tv60, tv48, tv120, tv24))
    assertEquals(tv24, selection?.mode)
  }

  @Test
  fun theSmallerErrorSeparatesTheSameMultiple() {
    val selection = select(23.976f, current = tv60, modes = listOf(tv60, tv120, tv11988))
    assertEquals(tv11988, selection?.mode)
  }

  @Test
  fun resolutionMatchingRanksMultiplesTheSameWay() {
    val selection = select(
      23.976f,
      current = tv60,
      modes = listOf(tv60, tv48, tv120, uhd60, uhd50),
      videoWidth = 1920,
      videoHeight = 1080,
      matchResolution = true
    )
    assertEquals(tv120, selection?.mode)
    val stay = select(
      23.976f,
      current = tv120,
      modes = listOf(tv60, tv48, tv120),
      videoWidth = 1920,
      videoHeight = 1080,
      matchResolution = true
    )
    assertEquals(tv120, stay?.mode)
  }

  @Test
  fun cadenceTierTwoRanksMultiplesTheSameWay() {
    // No 1080p multiple at all; both 4K multiples contain the video and
    // share the resolution distance, so the higher rate wins.
    val uhd48 = ModeInfo(35, 3840, 2160, 48f)
    val uhd120 = ModeInfo(36, 3840, 2160, 120f)
    val selection = select(23.976f, current = tv60, modes = listOf(tv60, uhd48, uhd120), videoWidth = 1920, videoHeight = 1080)
    assertEquals(uhd120, selection?.mode)
  }

  // --- Fractional cadence ---

  @Test
  fun shortestCadenceWinsWhenNoRateIsAnIntegerMultiple() {
    // Neither rate divides 23.976, but 60 Hz repeats every 2 frames (3:2)
    // where 90 Hz needs 4 (the measured 4,4,4,3).
    val selection = select(23.976f, current = phone90, modes = listOf(phone60, phone90))
    assertEquals(phone60, selection?.mode)
  }

  @Test
  fun integerMultipleBeatsFractionalCadence() {
    // 120 Hz is 5x 23.976 — an even 5:5 — and outranks 60 Hz's 3:2.
    val selection = select(23.976f, current = phone90, modes = listOf(phone60, phone90, phone120))
    assertEquals(phone120, selection?.mode)
  }

  @Test
  fun noSwitchWhenTheCurrentModeAlreadyHasTheShortestCadence() {
    assertNull(select(23.976f, current = phone60, modes = listOf(phone60, phone90)))
  }

  @Test
  fun noSwitchWhenEveryRateNeedsALongCadence() {
    // 25 fps repeats only every 5 frames on both rates: too long to chase.
    assertNull(select(25f, current = phone90, modes = listOf(phone60, phone90)))
  }

  @Test
  fun resolutionMatchPrefersTheShortestCadenceWithinTheResolution() {
    // The resolution path must apply the same cadence policy instead of
    // keeping the rate closest to the current one (90 Hz).
    val selection = select(
      23.976f,
      current = phone90,
      modes = listOf(phone60, phone90),
      videoWidth = 1080,
      videoHeight = 2400,
      matchResolution = true
    )
    assertEquals(phone60, selection?.mode)
  }

  @Test
  fun aNearNativeRateBeatsAPulldownWhenTheRateMissesTheTolerance() {
    // 1000/42 fps (#2302) is 0.166 Hz off 23.976, too far for a rate match.
    // 23.976 Hz still holds every frame one vsync; 60 Hz is a permanent 3:2.
    val ip1800 = listOf(
      ModeInfo(1166, 3840, 2160, 60.000004f),
      ModeInfo(1172, 3840, 2160, 23.976f),
      ModeInfo(1173, 1920, 1080, 60.000004f),
      ModeInfo(1174, 1920, 1080, 59.94f),
      ModeInfo(1179, 1920, 1080, 24.000002f),
      ModeInfo(1180, 1920, 1080, 23.976f)
    )
    val selection = select(
      1000f / 42f,
      current = ModeInfo(948, 3840, 2160, 50f),
      modes = ip1800,
      videoWidth = 1912,
      videoHeight = 792,
      matchResolution = true
    )
    assertEquals(1180, selection?.mode?.modeId)
  }

  @Test
  fun aCadenceOfTheSameLengthKeepsTheCurrentMode() {
    // Both rates present 23.976 fps as a 3:2; 59.94's drift is slightly lower,
    // which is not worth an HDMI renegotiation.
    val hz5994 = ModeInfo(20, 1920, 1080, 59.94f)
    val hz60 = ModeInfo(21, 1920, 1080, 60.000004f)
    val selection = select(
      23.976f,
      current = hz60,
      modes = listOf(hz5994, hz60),
      videoWidth = 1920,
      videoHeight = 1080,
      matchResolution = true
    )
    assertEquals(hz60, selection?.mode)
  }

  @Test
  fun aPanelWithoutA24pClassModeIsNotRenegotiatedTo50Or30() {
    // A 4K stick whose panel exposes 60/50/30 Hz classes and nothing lower:
    // 60 Hz already presents 23.976 as a 3:2; 50 never repeats and 30 is a
    // longer 5:4, so no tier may trade the current mode for either.
    val uhd5994 = ModeInfo(40, 3840, 2160, 59.94f)
    val uhd30 = ModeInfo(41, 3840, 2160, 30f)
    val uhd2997 = ModeInfo(42, 3840, 2160, 29.97f)
    val fhd5994 = ModeInfo(43, 1920, 1080, 59.94f)
    val stick = listOf(uhd60, uhd5994, uhd50, uhd30, uhd2997, fhd60, fhd5994, fhd50)
    assertNull(select(23.976f, current = uhd60, modes = stick))
    assertNull(select(23.976f, current = uhd60, modes = stick, videoWidth = 1920, videoHeight = 1080))
    assertNull(select(23.976f, current = uhd60, modes = stick, videoWidth = 3840, videoHeight = 2160))
  }

  // --- matchRefreshRate ---

  @Test
  fun refreshRateMatchClassifiesExactMultipleAndMiss() {
    assertEquals(0, DisplayModeSelector.matchRefreshRate(23.976f, 23.976f)?.priority)
    assertEquals(1, DisplayModeSelector.matchRefreshRate(59.94f, 29.97f)?.priority)
    // 5x 23.976 is 119.88: a 120 Hz panel's ideal 5:5 for NTSC-fractional 24p.
    assertEquals(1, DisplayModeSelector.matchRefreshRate(120f, 23.976f)?.priority)
    assertNull(DisplayModeSelector.matchRefreshRate(60f, 23.976f))
    assertNull(DisplayModeSelector.matchRefreshRate(60f, 0f))
    assertNull(DisplayModeSelector.matchRefreshRate(0f, 24f))
  }
}
