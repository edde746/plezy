package com.edde746.plezy.data

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.edde746.plezy.data.downloads.DownloadedMediaStatus
import com.edde746.plezy.data.downloads.SyncRuleTarget
import com.edde746.plezy.downloads.insertDownload
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.servers.OfflineWatchActionType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Libraries larger than the 999 variables a statement may bind on the system SQLite of Android before 12. */
class VariableLimitTest {
    private val data = LocalData(
        { schema -> JdbcSqliteDriver("jdbc:sqlite::memory:", Properties().apply { setProperty("limit_variable_number", "999") }, schema) },
        { 1_790_000_000_000L },
        Dispatchers.Default,
        {},
        null,
    )
    private val ids = (1..1_200).map { "m$it" }
    private val keys = ids.map { "srv:$it" }

    @AfterTest
    fun close() = data.close()

    private suspend fun queueAll() {
        for (id in ids) {
            data.insertDownload("srv", id, status = DownloadedMediaStatus.QUEUED)
            data.downloadLibrary.addToQueue("srv:$id")
        }
    }

    @Test
    fun `offline actions are found among more items than a statement binds`() = runTest {
        data.offlineWatch.insertMark("p", ServerId("srv"), null, "m1100", OfflineWatchActionType.WATCHED)
        data.offlineWatch.insertMark("other", ServerId("srv"), null, "m3", OfflineWatchActionType.WATCHED)

        assertEquals(setOf("srv:m1100"), data.offlineWatch.actionsForKeys(keys.toSet(), "p", emptyMap()).keys)
        assertEquals(setOf("srv:m1100", "srv:m3"), data.offlineWatch.actionsForKeys(keys.toSet(), null, emptyMap()).keys)
    }

    @Test
    fun `a full storage fails every active download and leaves the rest`() = runTest {
        queueAll()
        data.insertDownload("srv", "done", status = DownloadedMediaStatus.COMPLETED)
        data.downloadLibrary.addToQueue("srv:done")

        assertEquals(keys, data.downloadLibrary.failActiveDownloadsForStorageFull("full"))

        val failed = data.downloadLibrary.getAllDownloads().filter { it.status == DownloadedMediaStatus.FAILED.code }
        assertEquals(keys.toSet(), failed.map { it.global_key }.toSet())
        assertEquals(setOf("full"), failed.map { it.error_message }.toSet())
        assertEquals(listOf("srv:done"), data.downloadLibrary.getQueue().map { it.media_global_key }, "a completed download still asks for its subtitles")
    }

    @Test
    fun `the queue passes over more waiting downloads than a statement binds`() = runTest {
        queueAll()

        assertEquals("srv:m1150", data.downloadLibrary.getNextQueueItem(keys.toSet() - "srv:m1150")?.media_global_key)
        assertNull(data.downloadLibrary.getNextQueueItem(keys.toSet()))
    }

    @Test
    fun `a rule finds the downloads only it holds among more than a statement binds`() = runTest {
        suspend fun rule(profile: String, item: String) =
            data.syncRules.upsert(profileId = profile, serverId = ServerId("srv"), ratingKey = item, target = SyncRuleTarget.SHOW, episodeCount = 0)
        val rule = rule("p", "show")
        val sibling = rule("p", "season")
        val foreign = rule("other", "show")
        keys.forEach { data.syncRules.linkDownload(rule, it) }
        data.syncRules.linkDownload(sibling, "srv:m7")
        data.syncRules.linkDownload(foreign, "srv:m8")

        assertEquals((keys - "srv:m7").toSet(), data.syncRules.exclusiveDownloadKeys(rule).toSet())
    }
}
