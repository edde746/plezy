package com.edde746.plezy.playback

import kotlinx.io.files.Path
import kotlinx.io.files.SystemTemporaryDirectory
import kotlin.uuid.Uuid

/** A folder of its own for a test's imported fonts, under the system's temporary folder. */
internal fun testFontsDirectory(): String = Path(SystemTemporaryDirectory, "plezy-test-fonts-${Uuid.random()}").toString()

/** One record of a test font's `name` table: platform, language, name id, text (UTF-16, or Latin-1 on the Macintosh platform). */
internal data class TestName(val platform: Int, val language: Int, val id: Int, val text: String)

/** Font files built for tests: just the table directory, a `name` table, with outlines an empty `glyf` table, and any [more] tables empty. */
internal object TestFonts {
    const val WINDOWS = 3
    const val MACINTOSH = 1
    const val US_ENGLISH = 0x409

    /** A TrueType font (OpenType's `OTTO` with [openType]) whose Windows names in US English are [family] and [fullName]. */
    fun font(family: String, fullName: String = "$family Regular", outlines: Boolean = true, openType: Boolean = false, more: List<String> = emptyList()): ByteArray =
        sfnt(listOf(TestName(WINDOWS, US_ENGLISH, 1, family), TestName(WINDOWS, US_ENGLISH, 4, fullName)), outlines, openType, more = more)

    /** A font with exactly [names], laid out from [base] (its place in a collection), with empty tables of the tags [more]. */
    fun sfnt(names: List<TestName>, outlines: Boolean = true, openType: Boolean = false, base: Int = 0, more: List<String> = emptyList()): ByteArray {
        val name = nameTable(names)
        val tables = buildList {
            if (outlines) add((if (openType) "CFF " else "glyf") to ByteArray(4))
            for (tag in more) add(tag to ByteArray(4))
            add("name" to name)
        }
        val out = Out()
        out.u32(if (openType) 0x4F54544FL else 0x00010000L)
        out.u16(tables.size)
        out.u16(0)
        out.u16(0)
        out.u16(0)
        var offset = base + 12 + tables.size * 16
        for ((tag, bytes) in tables) {
            out.tag(tag)
            out.u32(0)
            out.u32(offset.toLong())
            out.u32(bytes.size.toLong())
            offset += bytes.size
        }
        for ((_, bytes) in tables) out.bytes(bytes)
        return out.toByteArray()
    }

    /** A TrueType collection of [faces] (each a family, its full name "<family> Regular"). */
    fun collection(vararg faces: String): ByteArray {
        val out = Out()
        out.tag("ttcf")
        out.u32(0x00010000L)
        out.u32(faces.size.toLong())
        var at = 12 + faces.size * 4
        val built = faces.map { family ->
            val bytes = sfnt(listOf(TestName(WINDOWS, US_ENGLISH, 1, family), TestName(WINDOWS, US_ENGLISH, 4, "$family Regular")), base = at)
            out.u32(at.toLong())
            at += bytes.size
            bytes
        }
        built.forEach(out::bytes)
        return out.toByteArray()
    }

    private fun nameTable(names: List<TestName>): ByteArray {
        val strings = names.map { if (it.platform == MACINTOSH) latin1(it.text) else utf16(it.text) }
        val out = Out()
        out.u16(0)
        out.u16(names.size)
        out.u16(6 + names.size * 12)
        var offset = 0
        names.forEachIndexed { i, name ->
            out.u16(name.platform)
            out.u16(if (name.platform == MACINTOSH) 0 else 1)
            out.u16(name.language)
            out.u16(name.id)
            out.u16(strings[i].size)
            out.u16(offset)
            offset += strings[i].size
        }
        strings.forEach(out::bytes)
        return out.toByteArray()
    }

    private fun utf16(text: String) = ByteArray(text.length * 2) { i -> (text[i / 2].code shr (if (i % 2 == 0) 8 else 0)).toByte() }

    private fun latin1(text: String) = ByteArray(text.length) { text[it].code.toByte() }

    private class Out {
        private val bytes = mutableListOf<Byte>()
        fun u16(value: Int) {
            bytes += (value shr 8).toByte()
            bytes += value.toByte()
        }
        fun u32(value: Long) {
            u16((value shr 16).toInt() and 0xFFFF)
            u16(value.toInt() and 0xFFFF)
        }
        fun tag(text: String) = text.forEach { bytes += it.code.toByte() }
        fun bytes(more: ByteArray) {
            bytes += more.toList()
        }
        fun toByteArray() = bytes.toByteArray()
    }
}
