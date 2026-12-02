package com.edde746.plezy.desktop

import com.edde746.plezy.playback.BUNDLED_SUBTITLE_FONT
import com.edde746.plezy.playback.FontFaces
import com.edde746.plezy.playback.ImportedSubtitleFonts
import com.edde746.plezy.playback.SubtitleFonts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import java.nio.file.Path

/**
 * The subtitles' fonts on Windows and Linux: the system's families as Skia's font manager lists them, through
 * DirectWrite on Windows and fontconfig on Linux, the same sources libass finds a family in there, but for those whose
 * regular face libass can't draw as text ([FontFaces.drawable]: an emoji font); and the fonts the viewer imported, kept
 * in [directory], which each engine copies into mpv's fonts directory ([com.edde746.plezy.mpv.MpvEngineOptions.importedFonts]).
 */
internal class DesktopSubtitleFonts(val directory: Path) : SubtitleFonts {
    override val imported = ImportedSubtitleFonts(directory.toString())

    override suspend fun systemFamilies(): List<String> = withContext(Dispatchers.IO) {
        val fonts = FontMgr.default
        (0 until fonts.familiesCount).map(fonts::getFamilyName)
            .filter { it.isNotBlank() && !it.startsWith(".") && it != BUNDLED_SUBTITLE_FONT }
            .distinct()
            .filter { family -> fonts.matchFamilyStyle(family, FontStyle.NORMAL)?.let { FontFaces.drawable(it.tableTags.toSet()) } == true }
            .sortedWith(String.CASE_INSENSITIVE_ORDER)
    }
}
