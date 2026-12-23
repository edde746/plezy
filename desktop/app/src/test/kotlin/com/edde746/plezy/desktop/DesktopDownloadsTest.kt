package com.edde746.plezy.desktop

import com.edde746.plezy.downloads.BaseDirectory
import io.ktor.client.HttpClient
import java.io.File
import java.nio.file.Files
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalPathApi::class)
class DesktopDownloadsTest {
    private val http = HttpClient()
    private val dir = Files.createTempDirectory("downloads")

    @AfterTest
    fun cleanUp() {
        http.close()
        dir.deleteRecursively()
    }

    @Test
    fun theBaseDirectoryIsTheEarlierReleasesDataFolder() {
        val platform = DesktopDownloads(http, supportDirectory = dir.toString())

        assertEquals(dir.toString(), platform.baseDirectoryPath(BaseDirectory.APPLICATION_SUPPORT))
        assertEquals(File(dir.toFile(), "download_tasks").path, platform.tempDirectory)
    }

    @Test
    fun capacityIsTheNearestExistingDirectorysVolume() {
        val platform = DesktopDownloads(http, supportDirectory = dir.toString())
        val capacity = assertNotNull(platform.capacity(dir.resolve("Movies").resolve("Title (2000)").toString()))
        assertTrue(capacity.total > 0)
        assertTrue(capacity.available in 1..capacity.total)
    }
}
