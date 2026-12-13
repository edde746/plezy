package com.edde746.plezy.settings

import kotlinx.serialization.Serializable

@Serializable
enum class FrameRateMatching {
    CONTENT,
    DOUBLE,
    TRIPLE,
    CUSTOM;

    /** A preferred display rate in Hz. Content matching uses the platform's existing cadence policy. */
    internal fun target(frameRate: Double?, customRate: Double?): Double? = when (this) {
        CONTENT -> null
        DOUBLE -> frameRate?.times(2)
        TRIPLE -> frameRate?.times(3)
        CUSTOM -> customRate?.takeIf { it in CUSTOM_RANGE }
    }?.takeIf { it.isFinite() }

    companion object {
        internal val PRESETS = listOf(
            23.976, 24.0, 25.0, 29.97, 30.0, 47.952, 48.0, 50.0, 59.0, 59.94, 60.0,
            71.928, 72.0, 75.0, 89.91, 90.0, 95.904, 96.0, 100.0, 119.88, 120.0,
        )
        internal val CUSTOM_RANGE = PRESETS.first()..PRESETS.last()
    }
}
