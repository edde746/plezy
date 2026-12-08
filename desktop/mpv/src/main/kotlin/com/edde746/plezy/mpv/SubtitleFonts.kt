package com.edde746.plezy.mpv

import com.edde746.plezy.data.createPrivateDirectories
import com.edde746.plezy.data.desktopCacheDirectory
import com.edde746.plezy.playback.BUNDLED_SUBTITLE_FONT
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * mpv's fonts directory on Windows and Linux (`sub-fonts-dir`): the subtitle fonts the app ships (resources under
 * `subtitle-fonts/`: Go Noto Current, every living script but Hangul, CJK ideographs included, and its Hangul companion
 * under the same family name) and copies of the fonts the viewer imported. libass reads fonts from one directory, so
 * they are written to `subtitle-fonts` in the app's cache directory, which only this user may open, as each engine
 * starts: a file of the wrong length is written again, through a `.partial` file and a rename, and files that are
 * neither go. The system's own fonts libass finds
 * through DirectWrite or fontconfig by their family. A failure is a warning, and subtitles fall back to the system's
 * fonts.
 */
internal object SubtitleFonts {
    private val FILES = listOf("go-noto-current-regular.ttf", "go-noto-kurrent-hangul.ttf")
    private val log = System.getLogger(SubtitleFonts::class.java.name)

    /**
     * mpv's options for the fonts and the imported ones in [imported]: `sub-fonts-dir`, and the app's own family as
     * libass's fallback for the characters a picked font lacks (`sub-fallback-font`); none when they can't be written.
     */
    fun options(imported: Path?): Map<String, String> = try {
        mapOf(
            "sub-fonts-dir" to write(createPrivateDirectories(desktopCacheDirectory().resolve("subtitle-fonts")), imported).toString(),
            "sub-fallback-font" to BUNDLED_SUBTITLE_FONT,
        )
    } catch (e: IOException) {
        log.log(System.Logger.Level.WARNING, "subtitle fonts not set up: subtitles use the system's fonts", e)
        emptyMap()
    }

    /** Writes into the existing [dir] the app's fonts and the `.ttf` and `.otf` files of [imported], keeping those already there at their length, and returns it. */
    internal fun write(dir: Path, imported: Path?): Path {
        val fonts = FILES.associateWith { name ->
            val resource = SubtitleFonts::class.java.getResource("/subtitle-fonts/$name") ?: throw IOException("the app has no $name")
            resource.openConnection().contentLengthLong to { resource.openStream() }
        } + importedFiles(imported).associate { file -> "imported-${file.fileName}" to (Files.size(file) to { Files.newInputStream(file) }) }
        Files.list(dir).use { files -> files.filter { it.fileName.toString() !in fonts }.forEach(Files::delete) }
        for ((name, source) in fonts) {
            val (length, open) = source
            val target = dir.resolve(name)
            if (Files.exists(target) && Files.size(target) == length) continue
            val partial = dir.resolve("$name.partial")
            open().use { Files.copy(it, partial, StandardCopyOption.REPLACE_EXISTING) }
            Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        }
        return dir
    }

    private fun importedFiles(dir: Path?): List<Path> {
        if (dir == null || !Files.isDirectory(dir)) return emptyList()
        return Files.list(dir).use { files ->
            files.filter { it.fileName.toString().let { name -> name.endsWith(".ttf") || name.endsWith(".otf") } }.toList()
        }
    }
}
