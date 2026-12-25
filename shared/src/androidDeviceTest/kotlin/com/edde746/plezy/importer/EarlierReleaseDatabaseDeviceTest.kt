package com.edde746.plezy.importer

import androidx.test.platform.app.InstrumentationRegistry
import com.edde746.plezy.data.music.MusicSession
import com.edde746.plezy.data.testData
import com.edde746.plezy.secrets.MemorySecretStore
import kotlinx.coroutines.test.runTest
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The earlier releases' database read through Android's own SQLite. */
class EarlierReleaseDatabaseDeviceTest {
    private val directory = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "flutter-import-test")
    private val data = testData()

    @AfterTest
    fun removeDirectory() {
        data.close()
        directory.deleteRecursively()
    }

    @Test
    fun anEmptyVersionZeroFileHoldsNoRows() {
        directory.mkdirs()
        val file = File(directory, EARLIER_RELEASE_DATABASE_FILE_NAME).apply { createNewFile() }

        val db = readEarlierReleaseDatabase(file.path)

        assertEquals(0, db.schemaVersion)
        assertTrue(db.connections.isEmpty() && db.downloadedMedia.isEmpty() && db.pinnedApiCache.isEmpty())
        assertEquals(0L, file.length())
    }

    @Test
    fun aCachedListingLargerThanACursorWindowLeavesTheImportWorking() = runTest {
        // The earlier releases cached a whole library listing as one row; Android reads at most 2 MB of a row.
        directory.mkdirs()
        val pinnedKey = "jf-machine/user-1:/Users/user-1/Items/ep-7"
        val pinnedData = """{"Id":"ep-7","Name":"Episode 7"}"""
        val file = File(directory, EARLIER_RELEASE_DATABASE_FILE_NAME).apply { createNewFile() }
        openEarlierReleaseSqlite(file.path).use { db ->
            createEarlierReleaseSchema(db)
            val insert = "INSERT INTO api_cache (cache_key, data, cached_at, pinned) VALUES (?, ?, ?, ?)"
            db.execute(insert, listOf(pinnedKey, pinnedData, "1700000000", "1"))
            val listing = """{"Items":"${"x".repeat(3 * 1024 * 1024)}"}"""
            db.execute(insert, listOf("jf-machine/user-1:/Users/user-1/Items?ParentId=library", listing, "1700000100", "0"))
        }

        assertEquals(EarlierReleaseOutcome.IMPORTED, EarlierReleaseImport(data, MemorySecretStore()).run(install()))

        val cached = data.db.read { apiCacheQueries.selectByPrefix("").executeAsList() }
        assertEquals(listOf(Triple(pinnedKey, pinnedData, true)), cached.map { Triple(it.cache_key, it.data_, it.pinned) })
    }

    @Test
    fun aMusicQueueLargerThanACursorWindowIsLeftOutAndEverythingElseImported() = runTest {
        directory.mkdirs()
        val file = File(directory, EARLIER_RELEASE_DATABASE_FILE_NAME).apply { createNewFile() }
        val pinned = "INSERT INTO api_cache (cache_key, data, cached_at, pinned) VALUES (?, ?, 1700000000, 1)"
        val session = "INSERT INTO music_sessions VALUES (?, ?, '[0]', 0, 0, 'off', NULL, NULL, 0, 1700000000)"
        val large = """[{"summary":"${"x".repeat(3 * 1024 * 1024)}"}]"""
        openEarlierReleaseSqlite(file.path).use { db ->
            createEarlierReleaseSchema(db)
            db.execute(pinned, listOf("jf-machine/user-1:/Users/user-1/Items/ep-7", """{"Id":"ep-7"}"""))
            db.execute(session, listOf("local-aaa", large))
            db.execute(session, listOf("local-bbb", """[{"id":"t1"}]"""))
        }

        assertEquals(EarlierReleaseOutcome.IMPORTED, EarlierReleaseImport(data, MemorySecretStore()).run(install()))

        assertNull(data.musicSessions.load("local-aaa"))
        assertEquals("""[{"id":"t1"}]""", data.musicSessions.load("local-bbb")?.queueJson)
        assertEquals(1, data.db.read { apiCacheQueries.selectByPrefix("").executeAsList() }.size)
    }

    @Test
    fun aSavedQueueLargerThanACursorWindowDoesNotKeepTheOthersFromBeingRewritten() = runTest {
        fun session(profileId: String, queueJson: String) =
            MusicSession(profileId, queueJson, "[0]", 0, shuffled = false, repeatMode = "off", contextTitle = null, contextKind = null, positionMs = 0, updatedAt = 1)
        data.musicSessions.save(session("p1", """["${"x".repeat(3 * 1024 * 1024)}"]"""))
        data.musicSessions.save(session("p2", """["old"]"""))

        data.musicSessions.rewriteQueues { it.replace("old", "new") }

        assertNull(data.musicSessions.load("p1"))
        assertEquals("""["new"]""", data.musicSessions.load("p2")?.queueJson)
    }

    private fun install() = EarlierReleaseLocations(
        baseDirectory = directory.path,
        supportDirectory = directory.path,
        legacyDatabase = null,
        orphanedSupportDirectory = null,
        preferences = EarlierReleasePreferencesLocation.AndroidStores(File(directory, "none.preferences_pb").path, File(directory, "none.xml").path),
    )
}
