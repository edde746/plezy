package com.edde746.plezy.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.presentation.theme.Palette
import com.edde746.plezy.settings.GlassLightDirection
import com.edde746.plezy.settings.ThemeMode
import com.edde746.plezy.ui.adaptive.AdaptiveLayout
import com.edde746.plezy.ui.components.PlezyToggleSurface
import com.edde746.plezy.ui.components.RowSwitch
import dev.edde746.focus.FocusVisibility
import dev.edde746.focus.LocalFocusVisibility
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Modern skin specs, poster glass intensity bounds, and focused switch contrast across Classic and modern skins. */
@OptIn(ExperimentalTestApi::class)
class AppSkinTest {
    @Test
    fun skinSpecMapsModernSkinsAndKeepsClassicRadiusForAllOtherModes() {
        assertEquals(AppSkinSpec.Classic, AppSkinSpec.of(null))
        assertTrue(AppSkinSpec.Classic.isClassic)
        assertEquals(12.dp, AppSkinSpec.Classic.cardRadius)

        val expectedModern = mapOf(
            ThemeMode.SOLARIS to AppSkinSpec.Solaris,
            ThemeMode.AMBIENT_CHROMA to AppSkinSpec.AmbientChroma,
            ThemeMode.CINEMA_NOIR to AppSkinSpec.CinemaNoir,
            ThemeMode.NEON_HORIZON to AppSkinSpec.NeonHorizon,
            ThemeMode.LIQUID_GLASS to AppSkinSpec.LiquidGlass,
        )
        for (mode in ThemeMode.entries) {
            val spec = AppSkinSpec.of(mode)
            val modern = expectedModern[mode]
            if (modern != null) {
                assertEquals(modern, spec, mode.name)
                assertFalse(spec.isClassic, mode.name)
            } else {
                assertEquals(AppSkinSpec.Classic, spec, mode.name)
                assertTrue(spec.isClassic, mode.name)
            }
        }
    }

    @Test
    fun posterGlassOverlayHonoursZeroAndUpperBoundsAndReducedEffects() = runComposeUiTest {
        setContent {
            PlezyTheme {
                Row {
                    Box(Modifier.size(64.dp, 96.dp).background(Color.Black).testTag(PLAIN))
                    Box(
                        Modifier
                            .size(64.dp, 96.dp)
                            .background(Color.Black)
                            .posterGlassOverlay(
                                enabled = true,
                                opacityPercent = 0,
                                cornerRadius = 8.dp,
                                skin = AppSkinSpec.LiquidGlass,
                            )
                            .testTag(ZERO),
                    )
                    Box(
                        Modifier
                            .size(64.dp, 96.dp)
                            .background(Color.Black)
                            .posterGlassOverlay(
                                enabled = true,
                                opacityPercent = 60,
                                cornerRadius = 8.dp,
                                skin = AppSkinSpec.LiquidGlass,
                                reducedEffects = true,
                            )
                            .testTag(REDUCED),
                    )
                    Box(
                        Modifier
                            .size(64.dp, 96.dp)
                            .background(Color.Black)
                            .posterGlassOverlay(
                                enabled = true,
                                opacityPercent = 100,
                                cornerRadius = 8.dp,
                                skin = AppSkinSpec.LiquidGlass,
                                lightDirection = GlassLightDirection.TOP_LEFT,
                            )
                            .testTag(FULL),
                    )
                }
            }
        }
        waitForIdle()
        val plain = onNodeWithTag(PLAIN).captureToImage().toPixelMap()
        val zero = onNodeWithTag(ZERO).captureToImage().toPixelMap()
        val reduced = onNodeWithTag(REDUCED).captureToImage().toPixelMap()
        val full = onNodeWithTag(FULL).captureToImage().toPixelMap()

        assertEquals(0, differingPixels(plain, zero), "0% opacity draws nothing")
        assertEquals(0, differingPixels(plain, reduced), "reduced effects skips glass overlay")
        assertTrue(differingPixels(plain, full) > 0, "100% opacity clamps safely and draws visible sheen")
    }

    @Test
    fun rowSwitchKeepsContrastOnFocusedClassicDarkCustomThemeAndModernSkin() = runComposeUiTest {
        // Dark custom palette with a dark accent whose onAccent is white (0xFFFFFFFF): on Classic TV focus fills
        // use light text with dark background content, so RowSwitch must use LocalContentColor rather than OnPrimary.
        val darkAccentCustom = Palette(
            bg = 0xFF0A0A0A,
            surface = 0xFF141414,
            outline = 0x1FFFFFFF,
            text = 0xFFEDEDED,
            textMuted = 0xB3EDEDED,
            accent = 0xFF1F4E79,
        )
        assertEquals(0xFFFFFFFF, darkAccentCustom.onAccent)

        lateinit var classicFocus: FocusRequester
        lateinit var modernFocus: FocusRequester
        setContent {
            CompositionLocalProvider(LocalFocusVisibility provides FocusVisibility(true)) {
                AdaptiveLayout(FormFactor.TV) {
                    Row {
                        CompositionLocalProvider(LocalAppSkin provides AppSkinSpec.Classic) {
                            PlezyTheme(darkAccentCustom) {
                                classicFocus = remember { FocusRequester() }
                                PlezyToggleSurface(
                                    checked = true,
                                    onCheckedChange = {},
                                    modifier = Modifier.focusRequester(classicFocus).testTag(CLASSIC_SWITCH),
                                ) {
                                    Box(Modifier.padding(8.dp)) {
                                        RowSwitch(checked = true)
                                    }
                                }
                            }
                        }
                        CompositionLocalProvider(LocalAppSkin provides AppSkinSpec.Solaris) {
                            PlezyTheme(Palette.SOLARIS) {
                                modernFocus = remember { FocusRequester() }
                                PlezyToggleSurface(
                                    checked = true,
                                    onCheckedChange = {},
                                    modifier = Modifier.focusRequester(modernFocus).testTag(MODERN_SWITCH),
                                ) {
                                    Box(Modifier.padding(8.dp)) {
                                        RowSwitch(checked = true)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        waitForIdle()
        runOnIdle { classicFocus.requestFocus() }
        waitForIdle()
        val classicPixels = onNodeWithTag(CLASSIC_SWITCH).captureToImage().toPixelMap()
        assertTrue(brightPixelCount(classicPixels) > 200, "focused Classic custom toggle surface must paint bright focus fill")
        assertTrue(darkPixelCount(classicPixels) > 100, "focused Classic custom switch must draw dark thumb/border, not white-on-white")

        runOnIdle { modernFocus.requestFocus() }
        waitForIdle()
        val modernPixels = onNodeWithTag(MODERN_SWITCH).captureToImage().toPixelMap()
        assertTrue(brightPixelCount(modernPixels) > 200, "focused modern skin toggle surface must paint accent focus fill")
        assertTrue(darkPixelCount(modernPixels) > 100, "focused modern skin switch must draw high-contrast dark thumb/border")
    }

    private fun differingPixels(a: PixelMap, b: PixelMap): Int =
        (0 until a.width).sumOf { x -> (0 until a.height).count { y -> a[x, y] != b[x, y] } }

    private fun brightPixelCount(map: PixelMap): Int =
        (0 until map.width).sumOf { x -> (0 until map.height).count { y -> map[x, y].luminance() > 0.45f } }

    private fun darkPixelCount(map: PixelMap): Int =
        (0 until map.width).sumOf { x -> (0 until map.height).count { y -> map[x, y].luminance() < 0.25f } }

    private companion object {
        const val PLAIN = "plain"
        const val ZERO = "zero"
        const val REDUCED = "reduced"
        const val FULL = "full"
        const val CLASSIC_SWITCH = "classicSwitch"
        const val MODERN_SWITCH = "modernSwitch"
    }
}
