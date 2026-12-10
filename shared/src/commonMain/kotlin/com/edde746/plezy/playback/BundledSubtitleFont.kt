package com.edde746.plezy.playback

/**
 * The family of the subtitle fonts every app ships (Go Noto Current, every living script but Hangul, and its Hangul
 * companion under the same family name; Android's from mpv-engine-android's AAR): plain-text subtitles' font unless the
 * viewer picks another ([dev.edde746.mpv.engine.SubtitleStyle.font], [of]), and libass's fallback for a character the
 * font a subtitle asks for lacks (mpv's `sub-fallback-font`), so a Latin font picked for the subtitles still shows
 * Chinese, Japanese and Korean. Font pickers leave it out of the system's families.
 */
const val BUNDLED_SUBTITLE_FONT = "Go Noto Current-Regular"
