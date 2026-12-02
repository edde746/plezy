package com.edde746.plezy.mpv

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

class SubtitleFontsTest {
    private val bundled = listOf("go-noto-current-regular.ttf", "go-noto-kurrent-hangul.ttf")

    private fun names(dir: java.nio.file.Path) = Files.list(dir).use { files -> files.map { it.fileName.toString() }.sorted().toList() }

    @Test
    fun theFontsAreWrittenAtTheirLengthAndNothingElseStays() {
        val dir = Files.createTempDirectory("fonts")
        Files.writeString(dir.resolve("go-noto-kurrent-hangul.ttf"), "cut short")
        Files.writeString(dir.resolve("old.ttf"), "stale")
        Files.writeString(dir.resolve("go-noto-current-regular.ttf.partial"), "a write that died")

        SubtitleFonts.write(dir, null)

        assertEquals(bundled, names(dir))
        for (name in bundled) {
            val length = SubtitleFonts::class.java.getResource("/subtitle-fonts/$name")!!.openConnection().contentLengthLong
            assertEquals(length, Files.size(dir.resolve(name)), name)
        }
    }

    @Test
    fun theImportedFontsAreCopiedInAndGoOnceDeleted() {
        val dir = Files.createTempDirectory("fonts")
        val imported = Files.createTempDirectory("imported")
        Files.writeString(imported.resolve("a.ttf"), "font a")
        Files.writeString(imported.resolve("b.otf"), "font b")
        Files.writeString(imported.resolve("c.ttf.pending"), "an import that died")

        SubtitleFonts.write(dir, imported)
        assertEquals((bundled + listOf("imported-a.ttf", "imported-b.otf")).sorted(), names(dir))
        assertEquals("font b", Files.readString(dir.resolve("imported-b.otf")))

        Files.delete(imported.resolve("a.ttf"))
        SubtitleFonts.write(dir, imported)
        assertEquals((bundled + "imported-b.otf").sorted(), names(dir))
    }
}
