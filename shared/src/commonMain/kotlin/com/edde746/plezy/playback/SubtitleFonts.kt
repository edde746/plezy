package com.edde746.plezy.playback

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray
import kotlin.uuid.Uuid

/**
 * The family of the subtitle fonts every app ships (Go Noto Current, every living script but Hangul, and its Hangul
 * companion under the same family name): plain-text subtitles' font unless the viewer picks another
 * ([SubtitleStyle.font]), and libass's fallback for a character the font a subtitle asks for lacks (mpv's
 * `sub-fallback-font`), so a Latin font picked for the subtitles still shows Chinese, Japanese and Korean.
 */
const val BUNDLED_SUBTITLE_FONT = "Go Noto Current-Regular"

/**
 * The fonts the subtitles can be drawn in on this device besides the app's own ([BUNDLED_SUBTITLE_FONT]): the system's
 * and, where the viewer can pick files, the imported ones.
 */
interface SubtitleFonts {
    /**
     * The families of the system's fonts that libass can draw (outlines FreeType reads), each once, sorted; the app's own
     * family left out. Read off the main thread.
     */
    suspend fun systemFamilies(): List<String>

    /** The fonts the viewer imported; null where fonts can't be imported (TVs: no file picker). */
    val imported: ImportedSubtitleFonts?
}

/** One face of a font file: its family as libass finds it (the `name` table's font family) and its full name. */
data class FontFace(val family: String, val fullName: String)

/**
 * The faces of a TrueType or OpenType font, or of each font of a collection, read from its tables: the families libass
 * matches a subtitle's font name against (the `name` table's font family, name ID 1, of the Windows platform in US
 * English first) and the full names. A face libass can't draw as text ([drawable]: no outlines FreeType reads, or
 * colour glyphs) is left out, so is one without a family.
 */
object FontFaces {
    /** The faces of [bytes]; empty when they aren't a font. */
    fun read(bytes: ByteArray): List<FontFace> = read { offset, length ->
        if (offset >= bytes.size) ByteArray(0) else bytes.copyOfRange(offset.toInt(), minOf(bytes.size.toLong(), offset + length).toInt())
    }

    /**
     * The faces of the font that [read] gives the bytes of (from an offset, at most a length of them; fewer at the
     * file's end); empty when it isn't a font.
     */
    fun read(read: (offset: Long, length: Int) -> ByteArray): List<FontFace> {
        val header = Bytes(read(0, 12))
        if (header.size < 12) return emptyList()
        return when (header.u32(0)) {
            TTC -> {
                val count = header.u32(8).coerceAtMost(MAX_FACES)
                val offsets = Bytes(read(12, (count * 4).toInt()))
                if (offsets.size < count * 4) return emptyList()
                (0 until count.toInt()).mapNotNull { face(read, offsets.u32(it * 4)) }
            }
            TRUETYPE, OPENTYPE, APPLE_TRUETYPE -> listOfNotNull(face(read, 0))
            else -> emptyList()
        }
    }

    /**
     * A face with these tables (their tags) draws as subtitle text: it has outlines FreeType reads (`glyf`, `CFF ` or
     * `CFF2`; not Apple's `hvgl`) and no colour glyphs (`COLR`, `CBDT`, `sbix`: an emoji font).
     */
    fun drawable(tables: Set<String>): Boolean = OUTLINE_TABLES.any { it in tables } && COLOUR_TABLES.none { it in tables }

    /** The face whose table directory is at [at]. */
    private fun face(read: (Long, Int) -> ByteArray, at: Long): FontFace? {
        val header = Bytes(read(at, 12))
        if (header.size < 12 || header.u32(0) !in SFNT_VERSIONS) return null
        val count = header.u16(4)
        val records = Bytes(read(at + 12, count * 16))
        if (records.size < count * 16) return null
        val tags = (0 until count).associate { records.u32(it * 16) to (records.u32(it * 16 + 8) to records.u32(it * 16 + 12)) }
        if (!drawable(tags.keys.mapTo(HashSet(), ::tagText))) return null
        val (offset, length) = tags[NAME] ?: return null
        val names = Bytes(read(offset, length.coerceAtMost(MAX_NAME_TABLE).toInt()))
        val family = name(names, FAMILY) ?: return null
        return FontFace(family, name(names, FULL_NAME) ?: family)
    }

    /**
     * The name [id] of a `name` table: the Windows platform's in US English, else in any language, else the Unicode
     * platform's (both UTF-16), else the Macintosh platform's in English (Mac Roman, read as Latin-1); null when it has
     * none, or only empty ones.
     */
    private fun name(table: Bytes, id: Int): String? {
        if (table.size < 6) return null
        val count = table.u16(2)
        val strings = table.u16(4)
        var best: String? = null
        var bestRank = Int.MAX_VALUE
        for (i in 0 until count) {
            val record = 6 + i * 12
            if (record + 12 > table.size) break
            if (table.u16(record + 6) != id) continue
            val platform = table.u16(record)
            val language = table.u16(record + 4)
            val rank = when {
                platform == WINDOWS && language == US_ENGLISH -> 0
                platform == WINDOWS -> 1
                platform == UNICODE -> 2
                platform == MACINTOSH && language == 0 -> 3
                else -> continue
            }
            if (rank >= bestRank) continue
            val start = strings + table.u16(record + 10)
            val end = start + table.u16(record + 8)
            if (end > table.size) continue
            val text = if (platform == MACINTOSH) table.latin1(start, end) else table.utf16(start, end)
            val trimmed = text.trim()
            if (trimmed.isEmpty()) continue
            best = trimmed
            bestRank = rank
        }
        return best
    }

    private class Bytes(val bytes: ByteArray) {
        val size get() = bytes.size
        fun u16(at: Int): Int = (bytes[at].toInt() and 0xFF shl 8) or (bytes[at + 1].toInt() and 0xFF)
        fun u32(at: Int): Long = (u16(at).toLong() shl 16) or u16(at + 2).toLong()
        fun utf16(start: Int, end: Int): String = buildString { for (at in start until end - 1 step 2) append(u16(at).toChar()) }
        fun latin1(start: Int, end: Int): String = buildString { for (at in start until end) append((bytes[at].toInt() and 0xFF).toChar()) }
    }

    private fun tag(text: String): Long = text.fold(0L) { tag, c -> (tag shl 8) or c.code.toLong() }

    private fun tagText(tag: Long): String = CharArray(4) { ((tag shr (24 - 8 * it)) and 0xFF).toInt().toChar() }.concatToString()

    private val TTC = tag("ttcf")
    private const val TRUETYPE = 0x00010000L
    private val OPENTYPE = tag("OTTO")
    private val APPLE_TRUETYPE = tag("true")
    private val SFNT_VERSIONS = setOf(TRUETYPE, OPENTYPE, APPLE_TRUETYPE)
    private val NAME = tag("name")
    private val OUTLINE_TABLES = listOf("glyf", "CFF ", "CFF2")
    private val COLOUR_TABLES = listOf("COLR", "CBDT", "sbix")
    private const val MAX_FACES = 256L
    private const val MAX_NAME_TABLE = 1L shl 20
    private const val FAMILY = 1
    private const val FULL_NAME = 4
    private const val UNICODE = 0
    private const val MACINTOSH = 1
    private const val WINDOWS = 3
    private const val US_ENGLISH = 0x409
}

/** A font the viewer imported: its copy's [fileName] in [ImportedSubtitleFonts.directory] and its one face. */
data class ImportedSubtitleFont(val fileName: String, val face: FontFace)

/** An imported file that isn't a TrueType or OpenType font of one face with outlines. */
class NotAFontException : Exception("Not a TrueType or OpenType font")

/**
 * The fonts the viewer imported for the subtitles: copies in [directory], the app's own folder, each named by a random
 * id with the format's extension (`.ttf`, `.otf`), so nothing the viewer picked names a file here. A font of the same
 * full name as one imported before replaces it. The engines give mpv every one of them (`sub-fonts-dir`).
 */
class ImportedSubtitleFonts internal constructor(val directory: String, private val io: CoroutineDispatcher) {
    constructor(directory: String) : this(directory, Dispatchers.IO)

    private val lock = Mutex()

    /** The faces of the copies this process read, by file name: a copy never changes. */
    private val faces = mutableMapOf<String, FontFace?>()

    /** The imported fonts, by family and full name; a copy that no longer reads as a font is left out. */
    suspend fun list(): List<ImportedSubtitleFont> = withContext(io) {
        lock.withLock { current() }
    }

    /**
     * Keeps a copy of the font file [bytes]; throws [NotAFontException] when they aren't a TrueType or OpenType font of
     * one face with outlines.
     */
    suspend fun import(bytes: ByteArray): ImportedSubtitleFont = withContext(io) {
        if (bytes.size < 4 || bytes.decodeToString(0, 4) == "ttcf") throw NotAFontException()
        val face = FontFaces.read(bytes).singleOrNull() ?: throw NotAFontException()
        val extension = if (bytes.decodeToString(0, 4) == "OTTO") "otf" else "ttf"
        lock.withLock {
            val replaced = current().filter { it.face.fullName == face.fullName }
            SystemFileSystem.createDirectories(Path(directory))
            val fileName = "${Uuid.random()}.$extension"
            val pending = Path(directory, "$fileName.pending")
            try {
                SystemFileSystem.sink(pending).buffered().use { it.write(bytes) }
                SystemFileSystem.atomicMove(pending, Path(directory, fileName))
            } finally {
                SystemFileSystem.delete(pending, mustExist = false)
            }
            faces[fileName] = face
            for (old in replaced) delete(old.fileName)
            ImportedSubtitleFont(fileName, face)
        }
    }

    /** Deletes the imported fonts of [family]. */
    suspend fun remove(family: String) = withContext(io) {
        lock.withLock { current().filter { it.face.family == family }.forEach { delete(it.fileName) } }
    }

    private fun current(): List<ImportedSubtitleFont> {
        val dir = Path(directory)
        if (!SystemFileSystem.exists(dir)) return emptyList()
        return SystemFileSystem.list(dir)
            .filter { it.name.endsWith(".ttf") || it.name.endsWith(".otf") }
            .mapNotNull { path ->
                val face = faces.getOrPut(path.name) { FontFaces.read(SystemFileSystem.source(path).buffered().use { it.readByteArray() }).singleOrNull() }
                face?.let { ImportedSubtitleFont(path.name, it) }
            }
            .sortedWith(compareBy({ it.face.family.lowercase() }, { it.face.fullName.lowercase() }))
    }

    private fun delete(fileName: String) {
        SystemFileSystem.delete(Path(directory, fileName), mustExist = false)
        faces.remove(fileName)
    }
}
