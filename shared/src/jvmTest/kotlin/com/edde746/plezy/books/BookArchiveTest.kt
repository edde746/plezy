package com.edde746.plezy.books

import com.edde746.plezy.model.BookFormat
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

class BookArchiveTest {
    private fun zip(vararg files: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, value) in files) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(value.toByteArray())
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private class Source(val content: ByteArray, val ranges: Boolean = true) : BookBytes {
        var requests = 0
        override suspend fun range(start: Int?, size: Int): BookRange? {
            requests++
            if (!ranges) return null
            val offset = start ?: (content.size - size).coerceAtLeast(0)
            return BookRange(content.copyOfRange(offset, minOf(offset + size, content.size)), content.size)
        }

        override suspend fun download(path: Path, progress: (Float) -> Unit): Int {
            check(!ranges)
            java.io.File(path.toString()).writeBytes(content)
            return content.size
        }
    }

    @Test
    fun pagesSortNaturallyAndOpeningOnlyReadsTheIndex() = runTest {
        val source = Source(zip("10.jpg" to "ten", "2.png" to "two", "ComicInfo.xml" to "metadata"))
        val doc = BookDocument(source)
        doc.open(BookFormat.CBZ) {}
        assertEquals(listOf("2.png", "10.jpg"), doc.pages)
        assertEquals(1, source.requests)
        assertContentEquals("two".toByteArray(), doc.archive!!.bytes(doc.pages[0]))
        assertEquals(1, source.requests)
        doc.close()
    }

    @Test
    fun onlyPagesOutsideTheSuffixRequireAnotherRequest() = runTest {
        val large = kotlin.random.Random(1).nextBytes(200000).decodeToString()
        val source = Source(zip("1.jpg" to large, "2.jpg" to "two"))
        val doc = BookDocument(source)
        doc.open(BookFormat.CBZ) {}
        assertEquals("two", doc.archive!!.bytes("2.jpg").decodeToString())
        assertEquals(1, source.requests)
        assertEquals(large, doc.archive!!.bytes("1.jpg").decodeToString())
        assertEquals(2, source.requests)
        doc.close()
    }

    @Test
    fun serversWithoutByteRangesUseAPrivateTemporaryFile() = runTest {
        val doc = BookDocument(Source(zip("p.jpg" to "page"), false))
        doc.open(BookFormat.CBZ) {}
        val path = Path(assertNotNull(doc.localPath))
        assertTrue(SystemFileSystem.exists(path))
        assertEquals("page", doc.archive!!.bytes("p.jpg").decodeToString())
        doc.close()
        assertFalse(SystemFileSystem.exists(path))
    }

    @Test
    fun rejectsEscapesCorruptionAndExpansionBeyondTheLimit() = runTest {
        for (name in listOf("../x.jpg", "a/../x.jpg", "/x.jpg", "C:\\x.jpg", "https://example.com/p.jpg")) {
            assertFails { BookDocument(Source(zip(name to "bad"))).open(BookFormat.CBZ) {} }
        }
        val bytes = zip("page.jpg" to "test")
        val doc = BookDocument(Source(bytes))
        doc.open(BookFormat.CBZ) {}
        assertFails { doc.archive!!.bytes("page.jpg", 3) }
        bytes[38] = (bytes[38].toInt() xor 1).toByte()
        val corrupted = BookDocument(Source(bytes))
        corrupted.open(BookFormat.CBZ) {}
        assertFails { corrupted.archive!!.bytes("page.jpg") }
    }

    @Test
    fun epubUsesTheSpineAndOnlyLocalImagesWithoutScriptContent() = runTest {
        val doc = BookDocument(Source(zip(
            "META-INF/container.xml" to """<container><rootfile full-path="OPS/book.opf"/></container>""",
            "OPS/book.opf" to """<package><manifest><item id="a" href="a.xhtml"/><item id="b" href="text/b.xhtml"/></manifest>
                <spine><itemref idref="b"/><itemref idref="a"/></spine></package>""",
            "OPS/a.xhtml" to "<html><body>second</body></html>",
            "OPS/text/b.xhtml" to """<html><body><h1>Heading</h1><p>Hello &amp; welcome</p><script>hidden</script>
                <img src="../p%201.jpg"/><img src="https://example.com/img.png"/><img src="../../../p.jpg"/></body></html>""",
            "OPS/p 1.jpg" to "local",
        )))
        doc.open(BookFormat.EPUB) {}
        assertEquals(listOf("OPS/text/b.xhtml", "OPS/a.xhtml"), doc.pages)
        assertEquals(listOf(BookBlock("Heading", heading = true), BookBlock("Hello & welcome"), BookBlock(image = "OPS/p 1.jpg")), doc.epub!!.chapter(0))
    }
}
