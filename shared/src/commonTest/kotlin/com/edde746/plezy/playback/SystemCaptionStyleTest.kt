package com.edde746.plezy.playback

import com.edde746.plezy.data.settings.DeviceSettings
import com.edde746.plezy.data.settings.SubtitleAppearance
import com.edde746.plezy.settings.SubAssOverride
import dev.edde746.mpv.engine.CaptionEdge
import dev.edde746.mpv.engine.SubtitleFrame
import dev.edde746.mpv.engine.SubtitleStyle
import dev.edde746.mpv.engine.SystemCaptionStyle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The system's caption style as the subtitles' default look ([SubtitleStyle.of], [SubtitleStyle.follow]). */
class SystemCaptionStyleTest {
    private val default = SubtitleAppearance.DEFAULT
    private val yellowOnBlack = SystemCaptionStyle(
        textScale = 1.5,
        textColor = 0xFFFFFF00.toInt(),
        backgroundColor = 0xFF000000.toInt(),
        edge = CaptionEdge.NONE,
        font = "Noto Serif",
    )

    private fun properties(appearance: SubtitleAppearance, system: SystemCaptionStyle?) =
        SubtitleStyle.of(appearance, system).properties()

    @AfterTest
    fun reset() {
        SystemMediaAccessibility.report(captions = false, audioDescriptions = false)
        SystemMediaAccessibility.reportCaptionStyle(null)
    }

    @Test
    fun theSystemStyleReplacesTheDefaultLook() {
        val style = properties(default, yellowOnBlack)
        assertEquals("57", style["sub-font-size"], "the default 38 at 1.5 times")
        assertEquals("#FFFFFF00", style["sub-color"])
        assertEquals("#FF000000", style["sub-back-color"])
        assertEquals("background-box", style["sub-border-style"])
        assertEquals("0", style["sub-outline-size"], "no edge")
        assertEquals("Noto Serif", style["sub-font"])
    }

    @Test
    fun aLookSetInTheAppKeepsTheAppsSettings() {
        for (customised in listOf(default.copy(fontSize = 50), default.copy(textColor = "#00FF00"), default.copy(backgroundOpacity = 40), default.copy(font = "Georgia"), default.copy(bold = true))) {
            assertEquals(properties(customised, null), properties(customised, yellowOnBlack), "$customised")
        }
    }

    @Test
    fun placementSettingsAreNotPartOfTheLook() {
        val placed = default.copy(position = 80, assOverride = SubAssOverride.FORCE, useMargins = false)
        val style = SubtitleStyle.of(placed, yellowOnBlack)
        assertEquals("#FFFFFF00", style.color)
        assertEquals(80.0, style.position(0.0, SubtitleFrame.SCREEN, "subrip"))
        assertEquals("force", style.assOverride)
        assertEquals(false, style.useMargins)
    }

    @Test
    fun partsTheSystemLeavesUnsetStayTheApps() {
        val style = properties(default, SystemCaptionStyle(textColor = 0x80FFFFFF.toInt()))
        assertEquals("#80FFFFFF", style["sub-color"], "the text at half opacity")
        assertEquals("38", style["sub-font-size"])
        assertEquals("3", style["sub-outline-size"])
        assertEquals("#000000", style["sub-outline-color"])
        assertEquals("outline-and-shadow", style["sub-border-style"])
        assertEquals("Go Noto Current-Regular", style["sub-font"])
        val clear = properties(default, SystemCaptionStyle(backgroundColor = 0x00FF0000))
        assertEquals("outline-and-shadow", clear["sub-border-style"], "a background of alpha 0 draws none")
        assertEquals("9.5", properties(default, SystemCaptionStyle(textScale = 0.25))["sub-font-size"])
    }

    @Test
    fun theEdgeIsAnOutlineAShadowOrNone() {
        val red = 0xFFFF0000.toInt()
        val outline = properties(default, SystemCaptionStyle(edge = CaptionEdge.OUTLINE, edgeColor = red))
        assertEquals("3", outline["sub-outline-size"])
        assertEquals("#FFFF0000", outline["sub-outline-color"])
        assertEquals("0", outline["sub-shadow-offset"])
        val shadow = properties(default, SystemCaptionStyle(edge = CaptionEdge.SHADOW, edgeColor = red))
        assertEquals("0", shadow["sub-outline-size"])
        assertEquals("2", shadow["sub-shadow-offset"])
        assertEquals("#FFFF0000", shadow["sub-back-color"], "the shadow's colour")
        assertEquals("outline-and-shadow", shadow["sub-border-style"])
        val boxed = properties(default, SystemCaptionStyle(edge = CaptionEdge.SHADOW, backgroundColor = 0xFF0000FF.toInt()))
        assertEquals("#FF0000FF", boxed["sub-back-color"], "the box keeps mpv's one back colour")
        assertEquals("0", boxed["sub-shadow-offset"])
        assertEquals("0", properties(default, SystemCaptionStyle(edge = CaptionEdge.NONE))["sub-outline-size"])
    }

    @Test
    fun aPlaybackFollowsTheSystemStyleWhileItsCaptionsAreOn() = runTest {
        val settings = MutableStateFlow(DeviceSettings.DEFAULT)
        val styles = SubtitleStyle.follow(settings)
        SystemMediaAccessibility.reportCaptionStyle(yellowOnBlack)
        assertEquals(SubtitleStyle.of(default), styles.first(), "captions off")
        SystemMediaAccessibility.report(captions = true, audioDescriptions = false)
        assertEquals("#FFFFFF00", styles.first().color)
        SystemMediaAccessibility.reportCaptionStyle(yellowOnBlack.copy(textColor = 0xFF00FFFF.toInt()))
        assertEquals("#FF00FFFF", styles.first().color, "a changed system style")
        settings.value = DeviceSettings.DEFAULT.copy(subtitles = default.copy(fontSize = 44))
        assertEquals(SubtitleStyle.of(default.copy(fontSize = 44)), styles.first(), "a look set in the app")
    }
}
