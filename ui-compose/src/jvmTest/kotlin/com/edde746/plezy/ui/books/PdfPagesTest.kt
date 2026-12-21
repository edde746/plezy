package com.edde746.plezy.ui.books

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.common.PDRectangle

class PdfPagesTest {
    @Test
    fun rendersOnlyTheRequestedPageAtTheRequestedResolution() {
        val path = Files.createTempFile("plezy-test", ".pdf")
        try {
            PDDocument().use {
                it.addPage(PDPage(PDRectangle(200f, 100f)))
                it.addPage(PDPage(PDRectangle(100f, 200f)))
                it.save(path.toFile())
            }
            openPdf(path.toString()).use {
                assertEquals(2, it.count)
                val image = it.render(1, 320)
                assertEquals(160, image.width)
                assertEquals(320, image.height)
            }
        } finally {
            Files.deleteIfExists(path)
        }
    }
}
