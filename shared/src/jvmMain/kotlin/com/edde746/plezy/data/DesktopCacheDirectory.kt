package com.edde746.plezy.data

import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions

/**
 * The desktop app's cache, a folder of this user's alone: `%LOCALAPPDATA%\com.edde746\Plezy` on Windows,
 * `~/Library/Caches/com.edde746.plezy` on macOS, and `$XDG_CACHE_HOME/com.edde746.plezy` (`~/.cache` without it) on
 * Linux, where a Flatpak's sandbox sets it to its own.
 */
fun desktopCacheDirectory(
    osName: String = System.getProperty("os.name"),
    env: (String) -> String? = System::getenv,
    home: String = System.getProperty("user.home"),
): Path {
    fun variable(name: String) = env(name)?.takeIf { it.isNotBlank() }
    return when {
        osName.startsWith("Windows") -> Path.of(variable("LOCALAPPDATA") ?: Path.of(home, "AppData", "Local").toString(), "com.edde746", "Plezy")
        osName.startsWith("Mac") -> Path.of(home, "Library", "Caches", "com.edde746.plezy")
        else -> Path.of(variable("XDG_CACHE_HOME") ?: Path.of(home, ".cache").toString(), "com.edde746.plezy")
    }
}

/** Creates [directory] and its missing parents, each only this user may open (0700) where the file system has POSIX permissions; returns it. */
fun createPrivateDirectories(directory: Path): Path =
    if ("posix" in FileSystems.getDefault().supportedFileAttributeViews()) {
        Files.createDirectories(directory, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")))
    } else {
        Files.createDirectories(directory)
    }
