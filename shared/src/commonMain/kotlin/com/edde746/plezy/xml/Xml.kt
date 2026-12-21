package com.edde746.plezy.xml

/** Inert XML for lyrics and EPUB. No DTD resolution, entity expansion or external resources. */
internal class XmlSyntaxException(message: String) : Exception(message)

internal class XmlElement(val name: String, val attributes: Map<String, String>) {
    /** [XmlElement] or [String] text, in document order. */
    val content = ArrayList<Any>()

    fun children(name: String): List<XmlElement> = content.filterIsInstance<XmlElement>().filter { it.name == name }

    fun descendants(name: String): Sequence<XmlElement> = sequence {
        for (child in content) {
            if (child !is XmlElement) continue
            if (child.name == name) yield(child)
            yieldAll(child.descendants(name))
        }
    }

    val innerText: String
        get() = content.joinToString("") { if (it is XmlElement) it.innerText else it as String }
}

/** The document as a synthetic root holding its top-level element; throws [XmlSyntaxException] when malformed. */
internal fun parseXml(text: String): XmlElement {
    val document = XmlElement("", emptyMap())
    val stack = arrayListOf(document)
    var nodes = 0
    var i = 0
    fun fail(what: String): Nothing = throw XmlSyntaxException("$what at $i")
    fun skipPast(terminator: String) {
        val end = text.indexOf(terminator, i)
        if (end < 0) fail("Unterminated markup")
        i = end + terminator.length
    }
    while (i < text.length) {
        if (text[i] != '<') {
            val end = text.indexOf('<', i).let { if (it < 0) text.length else it }
            val chunk = text.substring(i, end)
            if (stack.size > 1) stack.last().content += decodeEntities(chunk) else if (chunk.isNotBlank()) fail("Text outside the root")
            i = end
            continue
        }
        when {
            text.startsWith("<?", i) -> skipPast("?>")
            text.startsWith("<!--", i) -> skipPast("-->")
            text.startsWith("<![CDATA[", i) -> {
                val start = i + 9
                skipPast("]]>")
                if (stack.size == 1) fail("CDATA outside the root")
                stack.last().content += text.substring(start, i - 3)
            }
            text.startsWith("<!", i) -> skipPast(">")
            text.startsWith("</", i) -> {
                val end = text.indexOf('>', i)
                if (end < 0) fail("Unterminated end tag")
                val name = text.substring(i + 2, end).trim()
                if (stack.size == 1 || stack.last().name != name) fail("Mismatched end tag </$name>")
                stack.removeAt(stack.lastIndex)
                i = end + 1
            }
            else -> {
                i++
                if (++nodes > 50000 || stack.size > 96) fail("Document too complex")
                val nameStart = i
                while (i < text.length && !text[i].isWhitespace() && text[i] != '>' && text[i] != '/') i++
                val name = text.substring(nameStart, i)
                if (name.isEmpty()) fail("Empty tag name")
                val attributes = LinkedHashMap<String, String>()
                while (true) {
                    while (i < text.length && text[i].isWhitespace()) i++
                    if (i >= text.length) fail("Unterminated tag <$name>")
                    if (text[i] == '>' || text.startsWith("/>", i)) break
                    if (attributes.size >= 256) fail("Too many attributes")
                    val attrStart = i
                    while (i < text.length && text[i] != '=' && !text[i].isWhitespace() && text[i] != '>') i++
                    val attrName = text.substring(attrStart, i)
                    while (i < text.length && text[i].isWhitespace()) i++
                    if (i >= text.length || text[i] != '=') fail("Attribute without a value")
                    i++
                    while (i < text.length && text[i].isWhitespace()) i++
                    val quote = text.getOrNull(i)?.takeIf { it == '"' || it == '\'' } ?: fail("Unquoted attribute value")
                    val valueEnd = text.indexOf(quote, i + 1)
                    if (valueEnd < 0) fail("Unterminated attribute value")
                    attributes[attrName] = decodeEntities(text.substring(i + 1, valueEnd))
                    i = valueEnd + 1
                }
                val element = XmlElement(name, attributes)
                if (stack.size == 1 && document.content.isNotEmpty()) fail("Second root element")
                stack.last().content += element
                if (text[i] == '>') {
                    stack += element
                    i++
                } else {
                    i += 2
                }
            }
        }
    }
    if (stack.size > 1) throw XmlSyntaxException("Unclosed element <${stack.last().name}>")
    if (document.content.isEmpty()) throw XmlSyntaxException("No root element")
    return document
}

private val ENTITY = Regex("""&(#x[0-9a-fA-F]+|#[0-9]+|[a-zA-Z]+);""")

private fun decodeEntities(text: String): String = ENTITY.replace(text) { match ->
    val entity = match.groupValues[1]
    when {
        entity.startsWith("#x") -> codePoint(entity.substring(2).toInt(16))
        entity.startsWith("#") -> codePoint(entity.substring(1).toInt())
        entity == "lt" -> "<"
        entity == "gt" -> ">"
        entity == "amp" -> "&"
        entity == "quot" -> "\""
        entity == "apos" -> "'"
        else -> throw XmlSyntaxException("Unknown entity &$entity;")
    }
}

private fun codePoint(value: Int): String {
    if (value < 0x10000) return value.toChar().toString()
    val offset = value - 0x10000
    return charArrayOf((0xD800 + (offset shr 10)).toChar(), (0xDC00 + (offset and 0x3FF)).toChar()).concatToString()
}
