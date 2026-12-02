package com.edde746.plezy.mpv

import android.content.Context
import android.graphics.fonts.SystemFonts
import android.os.Build
import android.system.ErrnoException
import android.system.Os
import android.util.Log
import com.edde746.plezy.playback.BUNDLED_SUBTITLE_FONT
import com.edde746.plezy.playback.FontFaces
import com.edde746.plezy.playback.ImportedSubtitleFonts
import com.edde746.plezy.playback.SubtitleFonts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * The subtitle fonts on Android. libass here has no system font provider (mpv-build compiles it without fontconfig): it
 * draws only the fonts in mpv's `sub-fonts-dir` and those a file embeds, and looks a character a font lacks up in
 * `sub-fallback-font`'s family. So mpv gets one directory ([directory]) holding the app's own fonts (Go Noto Current and
 * its Hangul companion, copied out of the APK's `subtitle-fonts` assets, again only when a size differs), links to
 * every imported font ([imported], kept in the app's files' `subtitle_fonts`) and links to the files of the one system
 * family chosen, never every system font: libass maps every file in the directory (16.7 MB for the app's own).
 *
 * The system's families ([systemFamilies]) come from the fonts Android lists (`SystemFonts`, Android 10 and later) or,
 * before, from the files in /system/fonts, each named by its `name` table ([FontFaces]); read once per process.
 *
 * @param importing fonts can be imported here (not on a TV): [imported] is null otherwise, and so none are linked.
 */
class AndroidSubtitleFonts(context: Context, importing: Boolean) : SubtitleFonts {
    private val appContext = context.applicationContext

    override val imported: ImportedSubtitleFonts? =
        if (importing) ImportedSubtitleFonts(File(appContext.filesDir, IMPORTED_FONTS).path) else null

    /** The system's font files by family; read on first use. */
    private val system: Map<String, List<File>> by lazy { readSystemFonts() }

    override suspend fun systemFamilies(): List<String> = withContext(Dispatchers.IO) {
        system.keys.filter { it != BUNDLED_SUBTITLE_FONT }.sortedWith(String.CASE_INSENSITIVE_ORDER)
    }

    /**
     * mpv's `sub-fonts-dir` for subtitles drawn in [family] (`sub-font`): the app's own fonts, the imported ones and the
     * system family's files, nothing else; null (logged) when the app's own can't be copied. Off the main thread.
     */
    fun directory(family: String): File? = synchronized(this) {
        try {
            val dir = File(appContext.cacheDir, FONTS_DIRECTORY).apply { mkdirs() }
            val bundled = copyBundled(dir)
            val links = linkTargets(family)
            for (entry in dir.listFiles().orEmpty()) {
                if (entry.name !in bundled) entry.delete()
            }
            for ((name, target) in links) {
                try {
                    Os.symlink(target.path, File(dir, name).path)
                } catch (e: ErrnoException) {
                    Log.w(TAG, "Couldn't link the subtitle font $target", e)
                }
            }
            dir
        } catch (e: IOException) {
            Log.w(TAG, "Subtitle font setup failed", e)
            null
        }
    }

    /** The app's own fonts copied into [dir]: their names. */
    private fun copyBundled(dir: File): Set<String> {
        val assets = appContext.assets
        val fonts = assets.list(BUNDLED_ASSETS).orEmpty().filter { it.endsWith(".ttf") }
        for (name in fonts) {
            val target = File(dir, name)
            assets.open("$BUNDLED_ASSETS/$name").use { input ->
                // An asset stream's available() is its whole uncompressed length.
                if (target.length() != input.available().toLong()) {
                    val partial = File(dir, "$name.partial")
                    partial.outputStream().use { input.copyTo(it) }
                    if (!partial.renameTo(target)) throw IOException("can't move $partial to $target")
                }
            }
        }
        return fonts.toSet()
    }

    /** The links the directory holds for [family]: link name to the file it points at. */
    private fun linkTargets(family: String): Map<String, File> = buildMap {
        val importedDir = imported?.let { File(it.directory) }
        for (file in importedDir?.listFiles().orEmpty()) {
            if (file.name.endsWith(".ttf") || file.name.endsWith(".otf")) put("imported-${file.name}", file)
        }
        if (family != BUNDLED_SUBTITLE_FONT) {
            system[family].orEmpty().forEachIndexed { i, file -> put("system-$i-${file.name}", file) }
        }
    }

    private fun readSystemFonts(): Map<String, List<File>> {
        val files = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            SystemFonts.getAvailableFonts().mapNotNull { it.file }.distinct()
        } else {
            File(SYSTEM_FONTS).listFiles { file -> file.extension.lowercase() in FONT_EXTENSIONS }.orEmpty().toList()
        }
        val families = HashMap<String, MutableList<File>>()
        for (file in files) {
            val faces = try {
                RandomAccessFile(file, "r").use { font ->
                    FontFaces.read { offset, length ->
                        if (offset >= font.length()) return@read ByteArray(0)
                        val bytes = ByteArray(minOf(length.toLong(), font.length() - offset).toInt())
                        font.seek(offset)
                        font.readFully(bytes)
                        bytes
                    }
                }
            } catch (e: IOException) {
                Log.w(TAG, "Couldn't read the system font $file: ${e.message}")
                continue
            }
            for (family in faces.map { it.family }.distinct()) families.getOrPut(family) { mutableListOf() } += file
        }
        Log.i(TAG, "${files.size} system font files, ${families.size} families")
        return families
    }

    private companion object {
        const val TAG = "SubtitleFonts"

        /** The app's own fonts in the APK's assets: Go Noto Current (satbyy/go-noto-universal v7.0, SIL OFL 1.1) and its Hangul companion. */
        const val BUNDLED_ASSETS = "subtitle-fonts"

        /** mpv's fonts directory, in the cache. */
        const val FONTS_DIRECTORY = "mpv-fonts"

        /** The imported fonts, in the app's files. */
        const val IMPORTED_FONTS = "subtitle_fonts"
        const val SYSTEM_FONTS = "/system/fonts"
        val FONT_EXTENSIONS = setOf("ttf", "otf", "ttc")
    }
}
