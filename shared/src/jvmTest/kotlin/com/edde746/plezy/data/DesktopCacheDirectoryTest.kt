package com.edde746.plezy.data

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.Test
import kotlin.test.assertEquals

class DesktopCacheDirectoryTest {
    @Test
    fun linuxCachesInTheUsersXdgCacheHomeElseDotCache() {
        assertEquals(Path.of("/home/ann/xdg/com.edde746.plezy"), desktopCacheDirectory("Linux", mapOf("XDG_CACHE_HOME" to "/home/ann/xdg")::get, "/home/ann"))
        assertEquals(Path.of("/home/ann/.cache/com.edde746.plezy"), desktopCacheDirectory("Linux", mapOf("XDG_CACHE_HOME" to " ")::get, "/home/ann"))
    }

    @Test
    fun privateDirectoriesAndTheirNewParentsOnlyTheirOwnerMayOpen() {
        val root = Files.createTempDirectory("cache")
        val directory = createPrivateDirectories(root.resolve("com.edde746.plezy").resolve("subtitles"))

        for (created in listOf(directory, directory.parent)) {
            assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(created)), created.toString())
        }
    }
}
