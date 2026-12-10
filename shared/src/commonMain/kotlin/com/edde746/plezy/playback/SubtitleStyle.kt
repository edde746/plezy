package com.edde746.plezy.playback

import com.edde746.plezy.data.settings.DeviceSettings
import com.edde746.plezy.data.settings.SubtitleAppearance
import com.edde746.plezy.settings.AppSettings
import dev.edde746.mpv.engine.SubtitleStyle
import dev.edde746.mpv.engine.SystemCaptionStyle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * [appearance], this device's subtitle styling settings, as the engine's [SubtitleStyle]; a stored colour that isn't
 * hex reads as its setting's default. Plain-text subtitles are drawn in the viewer's font or the app's own
 * ([BUNDLED_SUBTITLE_FONT]), and `sub-pos` is the setting's (0–150; [SubtitleStyle.lift] 1 to −0.5). While the settings
 * keep their default look ([SubtitleAppearance.defaultLook]), each part [system] sets takes its place
 * ([SubtitleStyle.drawnAs]): the size, scaled from the default, the text and background colours, the edge and the font.
 */
fun SubtitleStyle.Companion.of(appearance: SubtitleAppearance, system: SystemCaptionStyle? = null): SubtitleStyle {
    val opacity = appearance.backgroundOpacity.coerceIn(0, 100)
    val alpha = (opacity * 255 / 100).toString(16).uppercase().padStart(2, '0')
    val background = color(appearance.backgroundColor, AppSettings.subtitleBackgroundColor.default)
    val own = SubtitleStyle(
        fontSize = appearance.fontSize.toDouble(),
        color = color(appearance.textColor, AppSettings.subtitleTextColor.default),
        outlineSize = appearance.borderSize.toDouble(),
        outlineColor = color(appearance.borderColor, AppSettings.subtitleBorderColor.default),
        borderStyle = if (opacity > 0) BACKGROUND_BOX else OUTLINE,
        backColor = "#$alpha${background.takeLast(6)}",
        shadowOffset = 0.0,
        bold = appearance.bold,
        lift = 1.0 - appearance.position.coerceIn(0, 150) / 100.0,
        assOverride = appearance.assOverride.name.lowercase(),
        italic = appearance.italic,
        useMargins = appearance.useMargins,
        font = appearance.font ?: BUNDLED_SUBTITLE_FONT,
    )
    return if (system != null && appearance.defaultLook) own.drawnAs(system) else own
}

/**
 * The style of [settings] ([of]), again whenever they or the system's captions or caption style change
 * ([SystemMediaAccessibility]): the system's style applies while its captions are on, the switch Android and Apple's own
 * players follow it by. The playback session hands it to the engine as it starts and again on every change
 * ([dev.edde746.mpv.engine.PlayerEngine.setSubtitleStyle]), so a change shows at once, on the file playing too.
 */
fun SubtitleStyle.Companion.follow(settings: Flow<DeviceSettings>): Flow<SubtitleStyle> =
    combine(settings, SystemMediaAccessibility.preferences, SystemMediaAccessibility.captionStyle) { device, media, system ->
        of(device.subtitles, system.takeIf { media.captions })
    }.distinctUntilChanged()
