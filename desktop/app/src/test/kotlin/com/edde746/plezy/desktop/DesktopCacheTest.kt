package com.edde746.plezy.desktop

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class DesktopCacheTest {
    private fun system(os: String, vararg env: Pair<String, String>) = DesktopSystem(osName = os, osVersion = "1", env = env.toMap()::get)

    @Test
    fun theClassArchiveGetsItsFolderAndEarlierBuildsArchivesGo() {
        val jvm = Files.createTempDirectory("cache").resolve("com.edde746.plezy").resolve("jvm")
        prepareClassArchive(listOf("-Xss1m", "-XX:SharedArchiveFile=\$APPDIR/app.jsa", "-XX:SharedArchiveFile=${jvm.resolve("2604.jsa")}"))
        assertEquals(emptyList(), jvm.listDirectoryEntries(), "the folder made, nothing in it")

        jvm.resolve("2603.jsa").writeText("earlier build")
        jvm.resolve("2604.jsa").writeText("this build")
        prepareClassArchive(listOf("-XX:SharedArchiveFile=${jvm.resolve("2604.jsa")}"))

        assertEquals(listOf("2604.jsa"), jvm.listDirectoryEntries().map { it.name })
    }

    @Test
    fun aClassArchivePathTheLauncherLeftUnexpandedMakesNoFolder() {
        val cwd = Path.of("").toAbsolutePath()
        prepareClassArchive(listOf("-XX:SharedArchiveFile=\$XDG_CACHE_HOME/com.edde746.plezy/jvm/2604.jsa"))

        assertFalse(cwd.resolve("\$XDG_CACHE_HOME").exists())
    }

    @Test
    fun windowsCachesArtworkInTheUsersLocalAppDataNotTheRoamingOneOrTemp() {
        val windows = system("Windows 11", "LOCALAPPDATA" to "C:\\Users\\ann\\AppData\\Local", "APPDATA" to "C:\\Users\\ann\\AppData\\Roaming", "TEMP" to "C:\\Temp")

        assertEquals(Path.of("C:\\Users\\ann\\AppData\\Local", "com.edde746", "Plezy", "artwork"), desktopArtworkCacheDirectory(windows, home = "C:\\Users\\ann").toPath())
    }

    @Test
    fun linuxCachesArtworkInTheUsersXdgCacheHome() {
        val flatpak = system("Linux", "XDG_CACHE_HOME" to "/home/ann/.var/app/com.edde746.plezy/cache")

        assertEquals(Path.of("/home/ann/.var/app/com.edde746.plezy/cache/com.edde746.plezy/artwork"), desktopArtworkCacheDirectory(flatpak, home = "/home/ann").toPath())
    }

    @Test
    fun linuxWithoutXdgCacheHomeCachesInDotCache() {
        val expected = Path.of("/home/ann/.cache/com.edde746.plezy/artwork")

        assertEquals(expected, desktopArtworkCacheDirectory(system("Linux"), home = "/home/ann").toPath())
        assertEquals(expected, desktopArtworkCacheDirectory(system("Linux", "XDG_CACHE_HOME" to ""), home = "/home/ann").toPath())
    }

    @Test
    fun macCachesArtworkInTheUsersCaches() {
        assertEquals(Path.of("/Users/ann/Library/Caches/com.edde746.plezy/artwork"), desktopArtworkCacheDirectory(system("Mac OS X"), home = "/Users/ann").toPath())
    }
}
