package com.edde746.plezy.data

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.edde746.plezy.backend.TranscodeQualityPreset
import com.edde746.plezy.data.db.PlezyDatabase
import com.edde746.plezy.data.downloads.SyncRuleFilter
import com.edde746.plezy.data.downloads.SyncRuleTarget
import com.edde746.plezy.data.music.MusicSession
import com.edde746.plezy.music.MusicSessionStore
import com.edde746.plezy.servers.OfflineWatchActionType
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import java.util.Properties
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.nameWithoutExtension
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Each released schema (`src/commonMain/sqldelight/databases/<version>.db`, the release step's snapshot) with a row in
 * every table migrates, as the app opens it, to the schema of a fresh install, and keeps its rows; `DatabaseMigrationTest`
 * runs the same checks over a made-up next version. A sync rule the 3.0 betas (version 1) saved keeps its options.
 */
class ReleasedSchemaMigrationTest {
    private val snapshots = Path.of("src/commonMain/sqldelight/databases")

    @Test
    fun everyReleasedSchemaMigratesToAFreshInstallsSchemaAndKeepsItsRows() {
        val versions = snapshots.takeIf(Files::isDirectory)?.listDirectoryEntries("*.db").orEmpty().map { it.nameWithoutExtension.toLong() }
        val fresh = open(Files.createTempDirectory("plezy-db").resolve(DATABASE_FILE_NAME)) { schemaShape(it) }
        for (version in versions) {
            val file = released(version)
            val rows = JdbcSqliteDriver("jdbc:sqlite:$file", Properties()).use { driver ->
                seedEveryTable(driver)
                readEveryRow(driver)
            }

            open(file) { driver ->
                assertEquals(PlezyDatabase.Schema.version, userVersion(driver), "version $version's database")
                assertEquals(fresh, schemaShape(driver), "version $version's schema, migrated")
                assertRowsSurvive(rows, readEveryRow(driver))
            }
        }
    }

    @Test
    fun aSyncRuleTheBetasSavedKeepsItsOptionsAndHasNoVersionSignature() {
        val file = released(1)
        JdbcSqliteDriver("jdbc:sqlite:$file", Properties()).use { driver ->
            driver.execute(
                null,
                """
                INSERT INTO sync_rules (
                    profile_id, server_id, rating_key, global_key, target_type, episode_count, enabled, created_at,
                    last_executed_at, media_index, download_filter, include_specials, download_links_initialized, transcode_quality
                ) VALUES ('profile', 'plex-machine', 'playlist-1', 'profile|plex-machine:playlist-1', 'playlist', 0, 1, 1000,
                    2000, 1, 'all', 1, 1, 'P720_2MBPS')
                """.trimIndent(),
                0,
            )
        }

        val rule = LocalData(DatabaseFactory(file)).use { data ->
            runBlocking {
                data.open()
                data.syncRules.rule("profile|plex-machine:playlist-1")
            }
        }

        assertNotNull(rule)
        assertEquals(SyncRuleTarget.PLAYLIST, rule.target)
        assertEquals(1, rule.mediaIndex)
        assertEquals(SyncRuleFilter.ALL, rule.downloadFilter)
        assertEquals(TranscodeQualityPreset.P720_2MBPS, rule.transcodeQuality)
        assertEquals(2000L, rule.lastExecutedAt)
        assertEquals(true, rule.downloadLinksInitialized)
        assertNull(rule.versionSignature)
    }

    @Test
    fun aQueueAnEarlierVersionSavedWholeComesBackAfterTheMigration() {
        for (from in 1L..2L) {
            val file = released(1)
            val tracks = List(700) { """{"id":"t$it","title":"${"é".repeat(2_000)}"}""" }
            JdbcSqliteDriver("jdbc:sqlite:$file", Properties()).use { driver ->
                if (from > 1) {
                    PlezyDatabase.Schema.migrate(driver, 1, from)
                    driver.execute(null, "PRAGMA user_version = $from", 0)
                }
                driver.execute(null, "INSERT INTO music_sessions VALUES ('p1', ?, '[0]', 5, 1, 'all', 'Album', 'album', 42, 7)", 1) {
                    bindString(0, tracks.joinToString(",", "[", "]"))
                }
            }

            LocalData(DatabaseFactory(file)).use { data ->
                runBlocking {
                    data.open()
                    MusicSessionStore.splitWholeQueues(data.musicSessions)
                    val (session, queue) = assertNotNull(data.musicSessions.load("p1") { it }, "from version $from")
                    assertEquals(MusicSession("p1", "[0]", 5, true, "all", "Album", "album", 42, 7), session)
                    assertEquals(tracks, queue)
                }
            }
        }
    }

    @Test
    fun whatAnEarlierVersionQueuedOfflineIsStillReplayedTrackersIncluded() {
        for (from in 1L..3L) {
            val file = released(1)
            JdbcSqliteDriver("jdbc:sqlite:$file", Properties()).use { driver ->
                if (from > 1) {
                    PlezyDatabase.Schema.migrate(driver, 1, from)
                    driver.execute(null, "PRAGMA user_version = $from", 0)
                }
                driver.execute(
                    null,
                    """
                    INSERT INTO offline_watch_progress (
                        profile_id, server_id, rating_key, global_key, action_type, view_offset, duration, should_mark_watched, created_at, updated_at
                    ) VALUES ('p1', 'srv', '42', 'srv:42', 'progress', 95000, 100000, 1, 5, 7)
                    """.trimIndent(),
                    0,
                )
            }

            val action = LocalData(DatabaseFactory(file)).use { data ->
                runBlocking {
                    data.open()
                    data.offlineWatch.pendingActions("p1").single()
                }
            }
            assertEquals(OfflineWatchActionType.PROGRESS, action.type, "from version $from")
            assertEquals(true, action.shouldMarkWatched)
            assertEquals(95_000L, action.viewOffsetMs)
            assertEquals(7L, action.updatedAt)
            assertEquals(false, action.trackersTold)
        }
    }

    /** A copy of the released schema [version] at the version its release opens it at (the snapshot holds the schema only). */
    private fun released(version: Long): Path {
        val file = Files.createTempDirectory("plezy-db").resolve(DATABASE_FILE_NAME)
        Files.copy(snapshots.resolve("$version.db"), file)
        JdbcSqliteDriver("jdbc:sqlite:$file", Properties()).use { it.execute(null, "PRAGMA user_version = $version", 0) }
        return file
    }

    private fun <T> open(file: Path, block: (app.cash.sqldelight.db.SqlDriver) -> T): T =
        DatabaseFactory(file).createDriver(PlezyDatabase.Schema).use(block)
}
