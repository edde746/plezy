package com.edde746.plezy.books

import com.edde746.plezy.net.UriComponent
import com.edde746.plezy.xml.XmlElement
import com.edde746.plezy.xml.parseXml

/** Native text and local raster illustrations only. An EPUB is never opened in a web view. */
data class BookBlock(val text: String = "", val image: String? = null, val heading: Boolean = false)

internal class Epub private constructor(private val archive: BookArchive, val chapters: List<String>) {
    suspend fun chapter(index: Int): List<BookBlock> {
        val path = chapters[index]
        val doc = xml(archive, path)
        val body = doc.elements("body").first()
        val blocks = mutableListOf<BookBlock>()
        val paragraph = StringBuilder()
        fun flush(heading: Boolean) {
            val text = paragraph.toString().trim().replace(whitespace, " ")
            paragraph.clear()
            if (text.isNotEmpty()) blocks += BookBlock(text, heading = heading)
            require(blocks.size <= 10000)
        }
        fun visit(node: XmlElement, heading: Boolean = false) {
            val name = node.localName
            if (name in omitted || node.attributes["hidden"] != null) return
            val title = name in headings
            val boundary = title || name in paragraphs
            if (boundary) flush(heading)
            if (name == "img" || name == "image") {
                val ref = node.attributes["src"] ?: node.attributes["href"] ?: node.attributes["xlink:href"]
                val image = ref?.let { resolve(path, it) }
                if (image != null && image.isBookImage() && image in archive.names) {
                    flush(heading)
                    blocks += BookBlock(image = image)
                }
                return
            }
            for (child in node.content) {
                if (child is XmlElement) visit(child, heading || title) else paragraph.append(child as String)
            }
            if (boundary) flush(heading || title)
        }
        visit(body)
        flush(false)
        require(blocks.isNotEmpty())
        return blocks
    }

    companion object {
        private val whitespace = Regex("\\s+")
        private val headings = setOf("h1", "h2", "h3", "h4", "h5", "h6")
        private val paragraphs = setOf("p", "br", "li", "div", "section", "blockquote", "tr", "figcaption", "hr")
        private val omitted = setOf("script", "style", "iframe", "embed", "object", "audio", "video", "form", "noscript")
        private val XmlElement.localName get() = name.substringAfterLast(':').lowercase()

        private fun XmlElement.elements(tag: String): Sequence<XmlElement> = sequence {
            for (child in content) if (child is XmlElement) {
                if (child.localName == tag) yield(child)
                yieldAll(child.elements(tag))
            }
        }

        private suspend fun xml(archive: BookArchive, path: String) =
            parseXml(archive.bytes(path, 2 * 1024 * 1024).decodeToString().removePrefix("\uFEFF").replace("&nbsp;", " "))

        suspend fun open(archive: BookArchive): Epub {
            val container = xml(archive, "META-INF/container.xml")
            val path = container.elements("rootfile").mapNotNull { it.attributes["full-path"] }.first { it in archive.names }
            val packageXml = xml(archive, path)
            val manifest = buildMap {
                for (entry in packageXml.elements("item")) {
                    val id = entry.attributes["id"] ?: continue
                    val href = entry.attributes["href"] ?: continue
                    resolve(path, href)?.takeIf { it in archive.names }?.let { put(id, it) }
                }
            }
            val chapters = packageXml.elements("itemref").filter { it.attributes["linear"] != "no" }
                .mapNotNull { it.attributes["idref"]?.let(manifest::get) }.toList()
            require(chapters.size in 1..10000)
            return Epub(archive, chapters)
        }

        /** Relative to the containing file and confined to the archive, including percent-encoded references. */
        private fun resolve(path: String, href: String): String? {
            val local = UriComponent.decode(href.substringBefore('#').substringBefore('?'))
            if (local.isEmpty() || local.startsWith('/') || ':' in local || '\\' in local) return null
            val parts = path.split('/').dropLast(1).toMutableList()
            for (part in local.split('/')) when (part) {
                "", "." -> Unit
                ".." -> if (parts.isEmpty()) return null else parts.removeAt(parts.lastIndex)
                else -> parts.add(part)
            }
            return parts.joinToString("/")
        }
    }
}
