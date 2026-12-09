package com.edde746.plezy.playback

import com.edde746.plezy.data.settings.DeviceSettings
import com.edde746.plezy.data.settings.SubtitleAppearance
import com.edde746.plezy.format.isImageSubtitleCodec
import com.edde746.plezy.settings.AppSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.roundToInt

/**
 * How the player draws subtitles, as mpv's `sub-*` values, decided here for every platform from this device's
 * subtitle styling settings and the system's caption style ([of]). The playback session hands it to the engine as it
 * starts and again whenever either changes ([follow], [PlayerEngine.setSubtitleStyle]), so a change shows at once, on
 * the file playing too.
 *
 * Sizes are mpv's scaled pixels (a 720-line picture's pixels, scaled with the picture).
 *
 * @param fontSize `sub-font-size`; it applies to plain-text subtitles (styled ones keep theirs unless [assOverride]
 *   forces it).
 * @param color `sub-color`, `#RRGGBB` or `#AARRGGBB`.
 * @param outlineSize `sub-outline-size`; 0 draws none.
 * @param outlineColor `sub-outline-color`.
 * @param backColor `sub-back-color`, `#AARRGGBB`: the box's colour at the background opacity, or the shadow's.
 * @param box a box goes behind the text (`sub-border-style=background-box`): the background opacity isn't 0.
 * @param shadowOffset `sub-shadow-offset`: how far the shadow falls; 0 draws none (and keeps a box tight).
 * @param bold / [italic] `sub-bold`, `sub-italic`.
 * @param assOverride the setting's `sub-ass-override` (`no`, `yes`, `scale`, `force`, `strip`); [properties] sends
 *   `no` as `yes`.
 * @param subPos `sub-pos` without the player's controls: 100 is the bottom subtitles' own place, 0 the top, up to 150
 *   below it ([position] lifts them over the controls).
 * @param useMargins plain-text subtitles may sit in the bands around the picture (`sub-use-margins=yes`); an engine
 *   also lets them while the picture runs past the surface ([PlayerEngine.setVideoLayout]).
 * @param font `sub-font`: the family plain-text subtitles are drawn in, the viewer's pick or the app's own
 *   ([BUNDLED_SUBTITLE_FONT], which the engines keep as libass's fallback for the characters a font lacks). A
 *   `sub-font` in the user's mpv.conf wins over it, as over every value here.
 */
data class SubtitleStyle(
    val fontSize: Int,
    val color: String,
    val outlineSize: Int,
    val outlineColor: String,
    val backColor: String,
    val box: Boolean,
    val shadowOffset: Int,
    val bold: Boolean,
    val italic: Boolean,
    val assOverride: String,
    val subPos: Int,
    val useMargins: Boolean,
    val font: String,
) {
    /**
     * The mpv properties of this style, as `name` to value; `sub-pos` is [position]'s and `sub-use-margins` the
     * engine's ([useMargins]). `sub-ass-video-aspect-override` gives styled subtitles the picture's aspect when the
     * player overrides it.
     *
     * An [assOverride] of `no` goes to mpv as `yes`: mpv ignores `sub-pos` for styled and image subtitles under `no`,
     * so their bottom lines would stay under the player's controls. `yes` applies only the `--sub-ass-*` overrides,
     * which the app leaves at mpv's defaults, so the file's styling is drawn as under `no`; libass then moves only its
     * bottom lines without a position of their own, and signs, top lines and positioned events stay where the file
     * puts them. [position] keeps them at the file's own place while the controls are hidden, as `no` did.
     */
    fun properties(): Map<String, String> = linkedMapOf(
        "sub-font" to font,
        "sub-font-size" to fontSize.toString(),
        "sub-color" to color,
        "sub-outline-size" to outlineSize.toString(),
        "sub-outline-color" to outlineColor,
        "sub-bold" to yesNo(bold),
        "sub-italic" to yesNo(italic),
        "sub-back-color" to backColor,
        "sub-border-style" to if (box) BACKGROUND_BOX else OUTLINE,
        "sub-shadow-offset" to shadowOffset.toString(),
        "sub-ass-override" to if (assOverride == NO_OVERRIDE) "yes" else assOverride,
        "sub-ass-video-aspect-override" to "1",
    )

    /**
     * mpv's `sub-pos` for the subtitle mpv shows in [codec] (`current-tracks/sub/codec`; null for none): [subPos] or,
     * while the player's controls cover [controlsLift] of the surface's height from the bottom
     * (`PlayerEngine.setSubtitleLift`), at least above the part of them over [frame], the frame mpv places the
     * subtitles in ([SubtitleFrame.lift]). Every point under 100 lifts them by 1 % of the frame's height. Under an
     * [assOverride] of `no` the setting's own place applies to plain-text subtitles only: styled (ASS/SSA) and image
     * subtitles stay at the file's place (100) until the controls lift them.
     */
    fun position(controlsLift: Double, frame: SubtitleFrame, codec: String?): Double {
        val own = if (assOverride == NO_OVERRIDE && drawnAsTheFileStylesIt(codec)) 100.0 else subPos.toDouble()
        val clear = frame.lift(controlsLift)
        if (clear <= 0.0) return own
        return minOf(own, 100.0 * (1.0 - clear.coerceAtMost(1.0)))
    }

    companion object {
        const val OUTLINE = "outline-and-shadow"
        const val BACKGROUND_BOX = "background-box"

        /**
         * [appearance] as mpv values; a stored colour that isn't hex reads as its setting's default. While the
         * settings keep their default look ([SubtitleAppearance.defaultLook]), each part [system] sets takes its
         * place: the size, scaled from the default, the text and background colours, the edge and the font.
         */
        fun of(appearance: SubtitleAppearance, system: SystemCaptionStyle? = null): SubtitleStyle {
            val opacity = appearance.backgroundOpacity.coerceIn(0, 100)
            val alpha = (opacity * 255 / 100).toString(16).uppercase().padStart(2, '0')
            val background = color(appearance.backgroundColor, AppSettings.subtitleBackgroundColor.default)
            val own = SubtitleStyle(
                fontSize = appearance.fontSize,
                color = color(appearance.textColor, AppSettings.subtitleTextColor.default),
                outlineSize = appearance.borderSize,
                outlineColor = color(appearance.borderColor, AppSettings.subtitleBorderColor.default),
                backColor = "#$alpha${background.takeLast(6)}",
                box = opacity > 0,
                shadowOffset = 0,
                bold = appearance.bold,
                italic = appearance.italic,
                assOverride = appearance.assOverride.name.lowercase(),
                subPos = appearance.position.coerceIn(0, 150),
                useMargins = appearance.useMargins,
                font = appearance.font ?: BUNDLED_SUBTITLE_FONT,
            )
            return if (system != null && appearance.defaultLook) own.drawnAs(system) else own
        }

        /**
         * The style of [settings] ([of]), again whenever they or the system's captions or caption style change
         * ([SystemMediaAccessibility]): the system's style applies while its captions are on, the switch Android
         * and Apple's own players follow it by.
         */
        fun follow(settings: Flow<DeviceSettings>): Flow<SubtitleStyle> =
            combine(settings, SystemMediaAccessibility.preferences, SystemMediaAccessibility.captionStyle) { device, media, system ->
                of(device.subtitles, system.takeIf { media.captions })
            }.distinctUntilChanged()

        /**
         * This style with [system]'s parts. A background of alpha 0 draws none. An outline keeps this style's size; a
         * shadow falls [SHADOW_OFFSET] in the edge colour, without an outline, and only without a box, whose colour
         * mpv's one back colour then is.
         */
        private fun SubtitleStyle.drawnAs(system: SystemCaptionStyle): SubtitleStyle {
            val background = system.backgroundColor
            val box = if (background == null) box else background ushr 24 != 0
            val backColor = if (background == null) backColor else argb(background)
            val edgeColor = system.edgeColor?.let(::argb) ?: outlineColor
            val shadow = system.edge == CaptionEdge.SHADOW && !box
            return copy(
                fontSize = (fontSize * system.textScale).roundToInt().coerceAtLeast(1),
                color = system.textColor?.let(::argb) ?: color,
                outlineSize = if (system.edge == null || system.edge == CaptionEdge.OUTLINE) outlineSize else 0,
                outlineColor = edgeColor,
                backColor = if (shadow) edgeColor else backColor,
                box = box,
                shadowOffset = if (shadow) SHADOW_OFFSET else 0,
                font = system.font ?: font,
            )
        }

        /** An ARGB colour as mpv's `#AARRGGBB`. */
        private fun argb(value: Int) = "#" + value.toUInt().toString(16).uppercase().padStart(8, '0')

        private const val SHADOW_OFFSET = 2

        /** The subtitle styling settings' defaults. */
        val DEFAULT: SubtitleStyle get() = of(SubtitleAppearance.DEFAULT)

        /**
         * [value] as mpv's colour: `#RRGGBB` or `#AARRGGBB`, the `#` optional, in upper case; [fallback] for anything
         * else, which mpv would refuse.
         */
        fun color(value: String, fallback: String): String {
            val hex = value.removePrefix("#").uppercase()
            return if (HEX_COLOR.matches(hex)) "#$hex" else fallback.uppercase()
        }

        private val HEX_COLOR = Regex("^[0-9A-F]{6}([0-9A-F]{2})?$")

        private const val NO_OVERRIDE = "no"

        /**
         * mpv draws a subtitle in [codec] as the file has it, ASS/SSA or an image, rather than converting it to
         * plain text styled by the settings.
         */
        private fun drawnAsTheFileStylesIt(codec: String?): Boolean =
            codec?.lowercase().let { it == "ass" || it == "ssa" } || isImageSubtitleCodec(codec)

        private fun yesNo(value: Boolean) = if (value) "yes" else "no"
    }
}
