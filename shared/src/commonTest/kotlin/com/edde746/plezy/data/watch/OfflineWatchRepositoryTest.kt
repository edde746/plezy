package com.edde746.plezy.data.watch

import com.edde746.plezy.data.TestClock
import com.edde746.plezy.data.testData
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.servers.OfflineWatchAction
import com.edde746.plezy.servers.OfflineWatchActionType
import com.edde746.plezy.servers.OfflineWatchActionType.PROGRESS
import com.edde746.plezy.servers.OfflineWatchActionType.UNWATCHED
import com.edde746.plezy.servers.OfflineWatchActionType.WATCHED
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OfflineWatchRepositoryTest {
    private val clock = TestClock()
    private val data = testData(clock)
    private val watch = data.offlineWatch
    private val srv = ServerId("srv")
    private val p = "p1"

    @AfterTest
    fun close() = data.close()

    /** A row written as it is, with the given times. */
    private suspend fun insertRaw(
        itemId: String,
        type: OfflineWatchActionType,
        updatedAt: Long,
        createdAt: Long = updatedAt,
        serverId: String = "s",
        profileId: String? = null,
        clientScopeId: String? = null,
    ): Long = data.db.write {
        q.offlineWatchQueries.insertAction(
            profileId, serverId, clientScopeId, itemId, "$serverId:$itemId", type.id, null, null, false, createdAt, updatedAt, false, false, null,
        )
        q.offlineWatchQueries.lastInsertId().executeAsOne()
    }

    private suspend fun progress(
        viewOffset: Long,
        shouldMarkWatched: Boolean = false,
        clientScopeId: String? = null,
        profileId: String? = p,
        itemId: String = "42",
        playback: Long? = null,
    ) = watch.upsertProgress(profileId, srv, clientScopeId, itemId, viewOffset, 10_000, shouldMarkWatched, playback = playback)

    private suspend fun mark(
        type: OfflineWatchActionType,
        itemId: String = "42",
        clientScopeId: String? = null,
        profileId: String? = p,
    ) = watch.insertMark(profileId, srv, clientScopeId, itemId, type)

    /** Every profile's actions of the item, newest first. */
    private suspend fun actions(globalKey: String = "srv:42"): List<OfflineWatchAction> =
        watch.actionsForKeys(setOf(globalKey), profileId = null)[globalKey].orEmpty()

    @Test
    fun progressIsQueuedAsOneRowPerItem() = runTest {
        progress(5000)
        val row = watch.pendingActions(p).single()
        assertEquals("srv:42", row.globalKey)
        assertEquals(srv, row.serverId)
        assertEquals("42", row.itemId)
        assertNull(row.clientScopeId)
        assertEquals(PROGRESS, row.type)
        assertEquals(5000L, row.viewOffsetMs)
        assertEquals(10_000L, row.durationMs)
        assertFalse(row.shouldMarkWatched)
        assertEquals(0, row.syncAttempts)

        progress(9500, shouldMarkWatched = true)
        val merged = watch.pendingActions(p).single()
        assertEquals(row.rowId, merged.rowId)
        assertEquals(9500L, merged.viewOffsetMs)
        assertTrue(merged.shouldMarkWatched)
    }

    @Test
    fun aFinishedPlaybackStaysAsItIsAndALaterPositionIsItsOwnRow() = runTest {
        progress(4000)
        val first = progress(9500, shouldMarkWatched = true)
        progress(1000)
        progress(2000)
        val rows = watch.pendingActions(p)
        assertEquals(listOf(9500L to true, 2000L to false), rows.map { it.viewOffsetMs to it.shouldMarkWatched }, "replayed in this order")
        assertEquals(first.revision, rows.first().updatedAt)

        // The second playback finishes too: its position row becomes its own finished playback.
        progress(9800, shouldMarkWatched = true)
        assertEquals(listOf(9500L to true, 9800L to true), watch.pendingActions(p).map { it.viewOffsetMs to it.shouldMarkWatched })
    }

    @Test
    fun droppingThePositionKeepsFinishedPlaybacksMarksAndOtherUsers() = runTest {
        progress(9500, shouldMarkWatched = true)
        progress(1000)
        progress(1000, profileId = "p2")
        mark(UNWATCHED, itemId = "43")
        watch.deleteSuperseded(p, srv, null, "42")
        watch.deleteSuperseded(p, srv, null, "43")
        assertEquals(listOf(PROGRESS, UNWATCHED), watch.pendingActions(p).map { it.type })
        assertTrue(watch.pendingActions(p).first().shouldMarkWatched)
        assertEquals(1, watch.pendingActions("p2").size)
    }

    @Test
    fun whatIsLeftOfAnItemFollowsTheReplayUntilThePlaybackGoesOn() = runTest {
        val finished = progress(9500, shouldMarkWatched = true)
        progress(1000)
        progress(1000, itemId = "43")
        progress(1000, profileId = "p2")
        assertTrue(watch.acknowledge(finished.rowId, finished.revision))
        assertEquals(listOf(true, false), watch.pendingActions(p).map { it.replayedAt != null })
        assertEquals(listOf(null), watch.pendingActions("p2").map { it.replayedAt })

        progress(2000)
        assertEquals(null, watch.pendingActions(p).first().replayedAt, "newer than the replay")
    }

    @Test
    fun whatAPlaybackQueuedWhileItsPositionWasCountedCountsNothing() = runTest {
        val position = progress(8500, playback = 1)
        progress(3000, playback = 1)
        assertFalse(watch.acknowledge(position.rowId, position.revision, countedPlayback = 1))
        assertEquals(listOf(3000L to true), watch.pendingActions(p).map { it.viewOffsetMs to it.watchCounted })

        val later = progress(8500, playback = 1)
        progress(9500, shouldMarkWatched = true, playback = 1)
        assertFalse(watch.acknowledge(later.rowId, later.revision, countedPlayback = 1))
        assertEquals(listOf(9500L to true), watch.pendingActions(p).map { it.viewOffsetMs to it.watchCounted })
    }

    @Test
    fun whatAnotherPlaybackQueuedWhileAPositionWasCountedCountsItself() = runTest {
        for (finished in listOf(false, true)) {
            val position = progress(8500, playback = 1, itemId = "$finished")
            progress(9000, shouldMarkWatched = finished, playback = 2, itemId = "$finished")
            assertFalse(watch.acknowledge(position.rowId, position.revision, countedPlayback = 1))
        }
        assertEquals(listOf(false to false, true to false), watch.pendingActions(p).map { it.shouldMarkWatched to it.watchCounted })
    }

    @Test
    fun aMergeIsANewRevisionEvenWithinOneMillisecondAndForgetsTheFailedOnesRetries() = runTest {
        val first = progress(1000)
        assertEquals(clock.now, first.revision)
        assertTrue(watch.recordFailedAttemptIfUnchanged(first.rowId, first.revision, "boom"))

        val second = progress(2000)
        assertEquals(first.rowId, second.rowId)
        assertEquals(first.revision + 1, second.revision)
        val row = watch.pendingActions(p).single()
        assertEquals(0, row.syncAttempts)
        assertNull(row.lastError)

        // Replay settles only the revision it sent.
        assertFalse(watch.deleteIfUnchanged(first.rowId, first.revision))
        assertFalse(watch.recordFailedAttemptIfUnchanged(first.rowId, first.revision, "late"))
        assertTrue(watch.deleteIfUnchanged(second.rowId, second.revision))
        assertEquals(emptyList(), watch.pendingActions(p))
    }

    @Test
    fun scopedUsersKeepSeparateProgress() = runTest {
        progress(1000, clientScopeId = "srv/user-a")
        progress(9000, shouldMarkWatched = true, clientScopeId = "srv/user-b")
        val rows = watch.pendingActions(p).sortedBy { it.clientScopeId }
        assertEquals(listOf("srv/user-a", "srv/user-b"), rows.map { it.clientScopeId })
        assertEquals(listOf(1000L, 9000L), rows.map { it.viewOffsetMs })
    }

    @Test
    fun aMarkReplacesTheItemsQueuedActions() = runTest {
        progress(5000)
        mark(WATCHED)
        val row = watch.pendingActions(p).single()
        assertEquals(WATCHED, row.type)
        assertNull(row.viewOffsetMs)

        mark(UNWATCHED)
        assertEquals(listOf(UNWATCHED), watch.pendingActions(p).map { it.type })
    }

    @Test
    fun aMarkReplacesOnlyTheSameProfileAndScopesActions() = runTest {
        progress(1000, clientScopeId = "srv/user-a")
        progress(2000, clientScopeId = "srv/user-b")
        progress(3000, profileId = "p2", clientScopeId = "srv/user-a")
        progress(4000, profileId = null, clientScopeId = "srv/user-a")
        mark(WATCHED, clientScopeId = "srv/user-a")
        assertEquals(
            setOf(Triple(p, "srv/user-a", WATCHED), Triple(p, "srv/user-b", PROGRESS), Triple("p2", "srv/user-a", PROGRESS), Triple(null, "srv/user-a", PROGRESS)),
            actions().map { Triple(it.profileId, it.clientScopeId, it.type) }.toSet(),
        )
    }

    @Test
    fun aWatchedMarkAddsNothingToQueuedFinishedPlaybacks() = runTest {
        progress(9500, shouldMarkWatched = true)
        val last = progress(9600, shouldMarkWatched = true)
        progress(1000)
        assertEquals(last, mark(WATCHED))
        assertEquals(listOf(9500L, 9600L), watch.pendingActions(p).map { it.viewOffsetMs })

        mark(UNWATCHED)
        assertEquals(listOf(UNWATCHED), watch.pendingActions(p).map { it.type })
    }

    @Test
    fun whatALaterStateSupersedesIsItsUsersWhicheverProfileQueuedIt() = runTest {
        suspend fun left() = (watch.pendingActions(p) + watch.pendingActions("p2")).map { Triple(it.profileId, it.itemId, it.type) }
        progress(9500, shouldMarkWatched = true, clientScopeId = "srv/user-a")
        progress(5000, clientScopeId = "srv/user-a")
        progress(5000, clientScopeId = "srv/user-a", profileId = "p2")
        progress(5000, clientScopeId = "srv/user-b", profileId = "p2")
        mark(UNWATCHED, itemId = "43", clientScopeId = "srv/user-a")
        assertEquals(2, watch.deleteSuperseded("p2", srv, "srv/user-a", "42"))
        assertEquals(0, watch.deleteSuperseded("p2", srv, "srv/user-a", "43"), "marks stay")
        assertEquals(listOf(Triple(p, "42", PROGRESS), Triple(p, "43", UNWATCHED), Triple("p2", "42", PROGRESS)), left())

        assertEquals(1, watch.deleteSuperseded("p2", srv, "srv/user-a", "43", marks = true))
        assertEquals(1, watch.deleteSuperseded("p2", srv, "srv/user-a", "42", marks = true, finished = true))
        assertEquals(listOf(Triple("p2", "42", PROGRESS)), left(), "another user's")
    }

    @Test
    fun replayIsOldestFirst() = runTest {
        insertRaw("1", WATCHED, updatedAt = 100, createdAt = 100, profileId = p)
        insertRaw("2", WATCHED, updatedAt = 50, createdAt = 50, profileId = p)
        insertRaw("3", WATCHED, updatedAt = 10, createdAt = 10, profileId = "p2")
        assertEquals(listOf("2", "1"), watch.pendingActions(p).map { it.itemId })
    }

    @Test
    fun theFirstProfileAdoptsActionsFromBeforeProfiles() = runTest {
        mark(WATCHED, itemId = "1", profileId = null)
        mark(WATCHED, itemId = "2", profileId = "profile-existing")
        watch.adoptLegacyActions("")
        assertEquals(listOf<String?>(null), actions("srv:1").map { it.profileId })

        watch.adoptLegacyActions("profile-a")
        assertEquals(listOf("1"), watch.pendingActions("profile-a").map { it.itemId })
        assertEquals(listOf("2"), watch.pendingActions("profile-existing").map { it.itemId })
    }

    @Test
    fun readsAreNewestFirstWithTheLaterRowWinningATie() = runTest {
        val oldest = insertRaw("ordered", PROGRESS, updatedAt = 100)
        val olderTie = insertRaw("ordered", WATCHED, updatedAt = 200)
        val newerTie = insertRaw("ordered", UNWATCHED, updatedAt = 200)
        assertEquals(listOf(newerTie, olderTie, oldest), actions("s:ordered").map { it.rowId })
    }

    @Test
    fun readsTellANullScopeFromACompoundOne() = runTest {
        val nullScope = insertRaw("scoped", UNWATCHED, updatedAt = 100)
        val compound = insertRaw("scoped", WATCHED, updatedAt = 200, clientScopeId = "s/user-a")
        suspend fun inScope(scope: String?) =
            watch.actionsForKeys(setOf("s:scoped"), profileId = null, clientScopeIdsByGlobalKey = mapOf("s:scoped" to scope)).getValue("s:scoped").map { it.rowId }
        assertEquals(listOf(nullScope), inScope(null))
        assertEquals(listOf(compound), inScope("s/user-a"))
        assertEquals(listOf(nullScope), inScope(""), "an empty scope is none")
        assertEquals(listOf(compound, nullScope), actions("s:scoped").map { it.rowId }, "a key the map doesn't name isn't filtered")
    }

    @Test
    fun readsIsolateProfiles() = runTest {
        val profileA = insertRaw("profiled", UNWATCHED, updatedAt = 100, profileId = "profile-a")
        val profileB = insertRaw("profiled", WATCHED, updatedAt = 200, profileId = "profile-b")
        val legacy = insertRaw("profiled", WATCHED, updatedAt = 300)
        assertEquals(listOf(profileA), watch.actionsForKeys(setOf("s:profiled"), profileId = "profile-a").getValue("s:profiled").map { it.rowId })
        assertEquals(listOf(legacy, profileB, profileA), actions("s:profiled").map { it.rowId }, "unfiltered: every profile")
    }

    @Test
    fun readsTakeWildcardCharactersLiterally() = runTest {
        val exact = insertRaw("item%_", WATCHED, updatedAt = 100, serverId = "server_%", profileId = "profile_%", clientScopeId = "server_%/user_1")
        insertRaw("item%_", UNWATCHED, updatedAt = 400, serverId = "server_%", profileId = "profile_abc", clientScopeId = "server_%/user_1")
        insertRaw("item%_", UNWATCHED, updatedAt = 300, serverId = "server_%", profileId = "profile_%", clientScopeId = "server_abc/user_a")
        insertRaw("itemZZZx", UNWATCHED, updatedAt = 200, serverId = "server_abc", profileId = "profile_%", clientScopeId = "server_%/user_1")
        val key = "server_%:item%_"

        val batched = watch.actionsForKeys(setOf(key), profileId = "profile_%", clientScopeIdsByGlobalKey = mapOf(key to "server_%/user_1"))
        assertEquals(setOf(key), batched.keys)
        val action = batched.getValue(key).single()
        assertEquals(exact, action.rowId)
        assertEquals(ServerId("server_%"), action.serverId)
        assertEquals("item%_", action.itemId)
    }

    @Test
    fun batchedReadsListOnlyKeysWithActions() = runTest {
        insertRaw("1", PROGRESS, updatedAt = 1000)
        insertRaw("1", WATCHED, updatedAt = 1100)
        insertRaw("2", UNWATCHED, updatedAt = 1000)
        val actions = watch.actionsForKeys(setOf("s:1", "s:2", "s:3-missing"), profileId = null)
        assertEquals(setOf("s:1", "s:2"), actions.keys)
        assertEquals(listOf(WATCHED, PROGRESS), actions.getValue("s:1").map { it.type })
        assertEquals(listOf(UNWATCHED), actions.getValue("s:2").map { it.type })
        assertEquals(emptyMap(), watch.actionsForKeys(emptySet(), profileId = null))
    }

    @Test
    fun aFailedReplayCountsAnAttemptAndKeepsTheLastError() = runTest {
        val queued = mark(WATCHED)
        assertTrue(watch.recordFailedAttemptIfUnchanged(queued.rowId, queued.revision, "boom"))
        var row = watch.pendingActions(p).single()
        assertEquals(1, row.syncAttempts)
        assertEquals("boom", row.lastError)

        assertTrue(watch.recordFailedAttemptIfUnchanged(row.rowId, row.updatedAt, null))
        row = watch.pendingActions(p).single()
        assertEquals(2, row.syncAttempts)
        assertNull(row.lastError)

        assertFalse(watch.recordFailedAttemptIfUnchanged(999, 0, "irrelevant"))
        assertFalse(watch.deleteIfUnchanged(999, 0))
    }

    @Test
    fun deleteIfUnchangedRemovesOnlyThatRow() = runTest {
        val first = mark(WATCHED, itemId = "1")
        mark(WATCHED, itemId = "2")
        assertTrue(watch.deleteIfUnchanged(first.rowId, first.revision))
        assertEquals(listOf("2"), watch.pendingActions(p).map { it.itemId })
    }

    @Test
    fun aProfilesActionsGoWithItAndClearAllEmptiesTheQueue() = runTest {
        mark(WATCHED, itemId = "1")
        mark(WATCHED, itemId = "2", profileId = "p2")
        mark(UNWATCHED, itemId = "3", profileId = null)
        watch.deleteForProfile(p)
        assertTrue(watch.pendingActions(p).isEmpty())
        assertEquals(listOf("2"), watch.pendingActions("p2").map { it.itemId })
        watch.clearAll()
        assertTrue(watch.pendingActions("p2").isEmpty())
    }
}
