package com.edde746.plezy.desktop

import com.edde746.plezy.data.createPrivateDirectories
import com.edde746.plezy.data.desktopCacheDirectory
import java.io.File
import java.io.IOException
import java.lang.management.ManagementFactory
import java.nio.file.Files
import java.nio.file.Path

/** Where the desktop app caches artwork: `artwork` in [desktopCacheDirectory], a folder of this user's alone. */
internal fun desktopArtworkCacheDirectory(system: DesktopSystem = DesktopSystem(), home: String = System.getProperty("user.home")): File =
    desktopCacheDirectory(system.osName, system.env, home).resolve("artwork").toFile()

/**
 * The JVM's class archive, `-XX:SharedArchiveFile` as the launcher expanded it (the release image's options: a file per
 * build, which the JVM writes as the build's first run exits): makes its folder, which the JVM doesn't, and deletes
 * the other files there, earlier builds' archives. Nothing for a path the launcher left unexpanded (relative).
 */
internal fun prepareClassArchive(jvmArguments: List<String> = ManagementFactory.getRuntimeMXBean().inputArguments) {
    val archive = jvmArguments.lastOrNull { it.startsWith("-XX:SharedArchiveFile=") }?.substringAfter('=')?.let(Path::of)
    if (archive == null || !archive.isAbsolute) return
    val folder = createPrivateDirectories(archive.parent)
    Files.list(folder).use { files ->
        for (file in files.filter { it.fileName != archive.fileName }) {
            try {
                Files.deleteIfExists(file)
            } catch (e: IOException) {
                // Mapped by a running app of that build (Windows): deleted on a later start.
            }
        }
    }
}
