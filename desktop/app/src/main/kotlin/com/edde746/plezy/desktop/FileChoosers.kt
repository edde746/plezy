package com.edde746.plezy.desktop

import com.edde746.plezy.log.Log
import com.edde746.plezy.ui.app.SaveResult
import dev.edde746.desktop.DesktopWindow
import dev.edde746.desktop.FileDialogs
import dev.edde746.desktop.FileType
import dev.edde746.mpv.engine.jvm.WaylandSession
import java.awt.EventQueue
import java.awt.Window
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread

private const val TAG = "Files"

/**
 * The largest file the open dialog reads; a bigger one is refused as unreadable before it fills the heap (a video
 * picked by mistake, read whole).
 */
internal const val MAX_OPENED_BYTES = 32 * 1024 * 1024

/*
 * The desktop's file dialogs (kmp-kit's FileDialogs): a modal JFileChooser over the window in the system's look, or
 * inside the Flatpak the desktop portal's dialogs, parented to the window (under Wayland its xdg-foreign handle). Call
 * each on the AWT event thread (Compose's main thread); the answers come back there. Reading and writing the chosen
 * file happen here, on a thread of their own. None logs a path or a file's text.
 */
private val dialogs = FileDialogs(portalParent = { WaylandSession.portalParent(it) ?: DesktopWindow.portalParent(it) }, log = desktopLog)

/**
 * The folder picker of Settings → Downloads location over [parent], titled [title], opened at [initial] where that
 * folder exists: [chosen] gets the picked folder's absolute path, null when the user cancels or the dialog fails
 * (logged).
 */
internal fun chooseDirectory(parent: Window, title: String, initial: String?, chosen: (String?) -> Unit) =
    dialogs.chooseDirectory(parent, title, initial, answered = { chosen(it?.absolutePath) }, failed = { chosen(null) })

/**
 * The save dialog of Settings → Export and import and of Settings → Home's Export collections
 * (`PlezyPlatform.saveFile`) over [parent], [fileName] proposed: the chooser lists JSON files, and a name typed there
 * without an extension gets `.json`. [text] is written as UTF-8 on a thread of its own, then [done] runs on the AWT
 * event thread; FAILED also when the dialog fails.
 */
internal fun saveTextFile(parent: Window, fileName: String, text: String, done: (SaveResult) -> Unit) =
    dialogs.chooseSaveFile(
        parent,
        fileName,
        FileType("JSON", "json"),
        answered = { file -> if (file == null) done(SaveResult.CANCELLED) else write(file, text, done) },
        failed = { done(SaveResult.FAILED) },
    )

/**
 * The open dialog (`PlezyPlatform.openFile`: Settings → Export and import, Settings → Home's Import collections, the
 * player's shader import) over [parent], every file listed. The chosen file is read on a thread of its own and decoded
 * strictly as UTF-8, then its name and text go to [opened], or [failed] runs when it can't be read, is over
 * [MAX_OPENED_BYTES], isn't UTF-8 or the dialog failed, on the AWT event thread; nothing when the user cancels.
 */
internal fun openTextFile(parent: Window, opened: (name: String, text: String) -> Unit, failed: () -> Unit) =
    dialogs.chooseOpenFile(parent, answered = { file -> file?.let { read(it, opened, failed) } }, failed = { failed() })

/** Writes [text] into [file] as UTF-8 on a thread of its own, then [done] on the AWT event thread. */
private fun write(file: File, text: String, done: (SaveResult) -> Unit) {
    thread(name = "Files.save", isDaemon = true) {
        val saved = try {
            file.writeText(text)
            Log.i(TAG) { "Saved a file of ${text.length} characters" }
            true
        } catch (e: IOException) {
            Log.w(TAG) { "The file couldn't be written: ${e.javaClass.simpleName}" }
            false
        }
        EventQueue.invokeLater { done(if (saved) SaveResult.SAVED else SaveResult.FAILED) }
    }
}

/** Reads [file] on a thread of its own ([readText]): its name and text to [opened], else [failed], on the AWT event thread. */
private fun read(file: File, opened: (name: String, text: String) -> Unit, failed: () -> Unit) {
    thread(name = "Files.open", isDaemon = true) {
        val text = readText(file)
        EventQueue.invokeLater { if (text != null) opened(file.name, text) else failed() }
    }
}

/**
 * Shows the open dialog for an image (the metadata editor's artwork upload), then reads the chosen file on a thread of
 * its own: its name and bytes to [opened], else [failed], on the AWT event thread; nothing when cancelled.
 */
internal fun openImageFile(parent: Window, opened: (name: String, bytes: ByteArray) -> Unit, failed: () -> Unit) =
    openBytes(parent, null, failed) { file, bytes -> opened(file.name, bytes) }

/**
 * Shows the open dialog for a font (Subtitle Styling's Add Font File…), listing TrueType and OpenType files, then reads
 * the chosen file on a thread of its own: its bytes to [opened], else [failed], on the AWT event thread; nothing when
 * cancelled.
 */
internal fun openFontFile(parent: Window, opened: (bytes: ByteArray) -> Unit, failed: () -> Unit) =
    openBytes(parent, FileType("TrueType, OpenType", listOf("ttf", "otf")), failed) { _, bytes -> opened(bytes) }

/**
 * The open dialog listing [type]'s files (every file for `null`); the chosen file's bytes ([readBytes]) to [opened],
 * else [failed].
 */
private fun openBytes(parent: Window, type: FileType?, failed: () -> Unit, opened: (File, ByteArray) -> Unit) =
    dialogs.chooseOpenFile(
        parent,
        answered = { file ->
            if (file != null) {
                thread(name = "Files.openBytes", isDaemon = true) {
                    val bytes = readBytes(file)
                    EventQueue.invokeLater { if (bytes != null) opened(file, bytes) else failed() }
                }
            }
        },
        failed = { failed() },
        type = type,
    )

/**
 * [file]'s text, strictly UTF-8, or null when it can't be read ([readBytes]) or isn't UTF-8 (a
 * CharacterCodingException is an IOException).
 */
internal fun readText(file: File): String? = readBytes(file)?.let { bytes ->
    try {
        bytes.decodeToString(throwOnInvalidSequence = true)
    } catch (e: CharacterCodingException) {
        Log.w(TAG) { "The file couldn't be read: ${e.javaClass.simpleName}" }
        null
    }
}

/**
 * [file]'s bytes, or null when it can't be read or is over [MAX_OPENED_BYTES]. Running out of memory is a file that
 * couldn't be read too, not the reader's end with no answer.
 */
private fun readBytes(file: File): ByteArray? = try {
    val bytes = ByteArrayOutputStream()
    file.inputStream().use {
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = it.read(buffer)
            if (n < 0) break
            if (bytes.size() + n > MAX_OPENED_BYTES) throw IOException("over $MAX_OPENED_BYTES bytes")
            bytes.write(buffer, 0, n)
        }
    }
    bytes.toByteArray()
} catch (e: IOException) {
    Log.w(TAG) { "The file couldn't be read: ${e.javaClass.simpleName}" }
    null
} catch (e: OutOfMemoryError) {
    Log.w(TAG) { "The file couldn't be read: ${e.javaClass.simpleName}" }
    null
}
