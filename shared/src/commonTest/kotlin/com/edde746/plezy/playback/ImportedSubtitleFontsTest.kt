package com.edde746.plezy.playback

import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import kotlinx.io.readByteArray
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

/** A folder of its own for a test's imported fonts, under the system's temporary folder. */
internal fun testFontsDirectory(): String = Path(SystemTemporaryDirectory, "plezy-test-fonts-${Uuid.random()}").toString()

class ImportedSubtitleFontsTest {
    private val directory = testFontsDirectory()

    private fun files() = if (SystemFileSystem.exists(Path(directory))) SystemFileSystem.list(Path(directory)).map { it.name }.sorted() else emptyList()

    @Test
    fun anImportedFontIsACopyNamedByIdWithItsFormatsExtension() = runTest {
        val fonts = ImportedSubtitleFonts(directory, UnconfinedTestDispatcher(testScheduler))
        assertEquals(emptyList(), fonts.list())
        val bytes = TestFonts.font("Inter")
        val inter = fonts.import(bytes)
        val fira = fonts.import(TestFonts.font("Fira Sans", openType = true))
        assertEquals(FontFace("Inter", "Inter Regular"), inter.face)
        assertTrue(inter.fileName.endsWith(".ttf") && fira.fileName.endsWith(".otf"), "${inter.fileName} ${fira.fileName}")
        assertEquals(listOf(inter.fileName, fira.fileName).sorted(), files())
        assertContentEquals(bytes, SystemFileSystem.source(Path(directory, inter.fileName)).buffered().use { it.readByteArray() })
        assertEquals(listOf(fira, inter), fonts.list(), "by family")
        assertEquals(listOf(fira, inter), ImportedSubtitleFonts(directory, UnconfinedTestDispatcher(testScheduler)).list(), "read again from the files")
    }

    @Test
    fun aFontOfTheSameFullNameReplacesTheOneImportedBefore() = runTest {
        val fonts = ImportedSubtitleFonts(directory, UnconfinedTestDispatcher(testScheduler))
        fonts.import(TestFonts.font("Inter"))
        val bold = fonts.import(TestFonts.font("Inter", "Inter Bold"))
        val again = fonts.import(TestFonts.font("Inter"))
        assertEquals(listOf(bold, again), fonts.list())
        assertEquals(2, files().size)
    }

    @Test
    fun aFileThatIsntAFontOfOneFaceIsRefusedAndNothingIsKept() = runTest {
        val fonts = ImportedSubtitleFonts(directory, UnconfinedTestDispatcher(testScheduler))
        for (bytes in listOf("{}".encodeToByteArray(), TestFonts.collection("A", "B"), TestFonts.font("Emoji", outlines = false))) {
            assertFailsWith<NotAFontException> { fonts.import(bytes) }
        }
        assertEquals(emptyList(), files())
    }

    @Test
    fun removingAFamilyDeletesEveryFileOfIt() = runTest {
        val fonts = ImportedSubtitleFonts(directory, UnconfinedTestDispatcher(testScheduler))
        fonts.import(TestFonts.font("Inter"))
        fonts.import(TestFonts.font("Inter", "Inter Bold"))
        val fira = fonts.import(TestFonts.font("Fira Sans"))
        fonts.remove("Inter")
        assertEquals(listOf(fira), fonts.list())
        assertEquals(listOf(fira.fileName), files())
    }
}
