package com.edde746.plezy.presentation.theme

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/** A colour in hue (0..360), saturation, value and alpha (0..1). */
data class Hsv(val hue: Float, val saturation: Float, val value: Float, val alpha: Float) {
    /** The colour as `0xAARRGGBB`, each channel rounded to 8 bits. */
    fun toArgb(): Long {
        val c = value * saturation
        val h = (hue % 360f) / 60f
        val x = c * (1 - abs(h % 2 - 1))
        val (r, g, b) = when (floor(h).toInt()) {
            0 -> Triple(c, x, 0f)
            1 -> Triple(x, c, 0f)
            2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c)
            4 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val m = value - c
        fun channel(v: Float) = ((v + m) * 255).roundToLong().coerceIn(0, 255)
        return ((alpha * 255).roundToLong().coerceIn(0, 255) shl 24) or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
    }

    /** The colour as `#RRGGBB`, or with [alpha] `#AARRGGBB`, upper case. */
    fun toHex(alpha: Boolean): String = Palette.toHex(toArgb()).let { if (alpha) it else "#" + it.drop(3) }

    companion object {
        fun of(argb: Long): Hsv = of(
            red = ((argb ushr 16) and 0xFF) / 255f,
            green = ((argb ushr 8) and 0xFF) / 255f,
            blue = (argb and 0xFF) / 255f,
            alpha = ((argb ushr 24) and 0xFF) / 255f,
        )

        /** `#RRGGBB` or `#AARRGGBB` (the `#` optional); anything else black. */
        fun ofHex(hex: String): Hsv = of(Palette.parseHex(hex) ?: 0xFF000000)

        /** The colour of channels from 0 to 1. */
        fun of(red: Float, green: Float, blue: Float, alpha: Float): Hsv {
            val maxC = max(red, max(green, blue))
            val minC = min(red, min(green, blue))
            val delta = maxC - minC
            val hue = when {
                delta == 0f -> 0f
                maxC == red -> 60f * (((green - blue) / delta) % 6f)
                maxC == green -> 60f * ((blue - red) / delta + 2f)
                else -> 60f * ((red - green) / delta + 4f)
            }.let { if (it < 0) it + 360f else it }
            return Hsv(hue, if (maxC == 0f) 0f else delta / maxC, maxC, alpha)
        }
    }
}
