package com.edde746.plezy.ui.books

import com.edde746.plezy.ui.image.argbImageBitmap
import java.io.File
import org.apache.pdfbox.Loader
import org.apache.pdfbox.rendering.PDFRenderer

internal actual fun openPdf(path: String): PdfPages {
    val document = Loader.loadPDF(File(path))
    val renderer = PDFRenderer(document).apply { isSubsamplingAllowed = true }
    return object : PdfPages {
        override val count = document.numberOfPages

        override fun render(index: Int, pixels: Int) = synchronized(document) {
            val box = document.getPage(index).cropBox
            val side = maxOf(box.width, box.height)
            require(side.isFinite() && side > 0)
            val image = renderer.renderImage(index, pixels / side)
            val rgb = image.getRGB(0, 0, image.width, image.height, null, 0, image.width)
            argbImageBitmap(rgb, image.width, image.height)
        }

        override fun close() = synchronized(document) { document.close() }
    }
}
