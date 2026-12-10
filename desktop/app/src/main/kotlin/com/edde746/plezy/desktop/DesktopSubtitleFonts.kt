package com.edde746.plezy.desktop

import com.edde746.plezy.data.createPrivateDirectories
import com.edde746.plezy.data.desktopCacheDirectory
import com.edde746.plezy.log.Log
import com.edde746.plezy.playback.BUNDLED_SUBTITLE_FONT
import dev.edde746.mpv.engine.FontFaces
import dev.edde746.mpv.engine.ImportedSubtitleFonts
import dev.edde746.mpv.engine.SubtitleFonts
import dev.edde746.mpv.engine.jvm.SubtitleFontFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import java.io.IOException
import java.nio.file.Path

/**
 * The subtitles' fonts on Windows and Linux: the system's families as Skia's font manager lists them, through
 * DirectWrite on Windows and fontconfig on Linux, the same sources libass finds a family in there, but for those whose
 * regular face libass can't draw as text ([FontFaces.drawable]: an emoji font); and the fonts the viewer imported, kept
 * in [directory], which each engine gets with the app's own in mpv's fonts directory ([mpvDirectory]).
 */
internal class DesktopSubtitleFonts(val directory: Path) : SubtitleFonts {
    override val imported = ImportedSubtitleFonts(directory.toString())

    /**
     * mpv's fonts directory (`sub-fonts-dir`, [dev.edde746.mpv.engine.jvm.MpvEngineOptions.subtitleFontsDirectory]):
     * `subtitle-fonts` in the app's cache directory, which only this user may open, made to hold the fonts the app ships
     * (resources under `subtitle-fonts/`: Go Noto Current, every living script but Hangul, CJK ideographs included, and
     * its Hangul companion under the same family name, [BUNDLED_SUBTITLE_FONT]) and copies of the imported ones
     * ([SubtitleFontFiles]), as each engine starts. The system's own fonts libass finds by their family. Null, with a
     * warning, when they can't be written: subtitles then fall back to the system's fonts.
     */
    fun mpvDirectory(): Path? = try {
        val fonts = APP_FONTS.associateWith { name ->
            DesktopSubtitleFonts::class.java.getResource("/subtitle-fonts/$name") ?: throw IOException("the app has no $name")
        }
        SubtitleFontFiles.write(createPrivateDirectories(desktopCacheDirectory().resolve("subtitle-fonts")), fonts, directory)
    } catch (e: IOException) {
        Log.w(TAG, e) { "subtitle fonts not set up: subtitles use the system's fonts" }
        null
    }

    override suspend fun systemFamilies(): List<String> = withContext(Dispatchers.IO) {
        val fonts = FontMgr.default
        (0 until fonts.familiesCount).map(fonts::getFamilyName)
            .filter { it.isNotBlank() && !it.startsWith(".") && it != BUNDLED_SUBTITLE_FONT }
            .distinct()
            .filter { family -> fonts.matchFamilyStyle(family, FontStyle.NORMAL)?.let { FontFaces.drawable(it.tableTags.toSet()) } == true }
            .sortedWith(String.CASE_INSENSITIVE_ORDER)
    }

    private companion object {
        const val TAG = "SubtitleFonts"
        val APP_FONTS = listOf("go-noto-current-regular.ttf", "go-noto-kurrent-hangul.ttf")
    }
}
