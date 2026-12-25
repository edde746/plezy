package com.edde746.plezy.music

import com.edde746.plezy.data.db.Music_sessions
import com.edde746.plezy.data.music.MusicSession
import com.edde746.plezy.data.testData
import com.edde746.plezy.model.toJson
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

class MusicSessionStoreTest {
    private val data = testData()

    @AfterTest
    fun close() = data.close()

    private fun store(profileId: String = "p1") = MusicSessionStore(data.musicSessions, profileId)

    private fun state(
        items: List<com.edde746.plezy.model.MediaItem>,
        order: List<Int> = items.indices.toList(),
        cursor: Int = 0,
        shuffled: Boolean = false,
        repeatMode: MusicRepeatMode = MusicRepeatMode.OFF,
    ) = MusicQueueState(items, order, cursor, shuffled, repeatMode)

    private suspend fun saveRow(track: String, repeatMode: String) = data.musicSessions.save(
        MusicSession(
            profileId = "p1", orderJson = "[0]", cursor = 0, shuffled = false, repeatMode = repeatMode, contextTitle = null,
            contextKind = null, positionMs = 0, updatedAt = 0,
        ),
        trackCount = 1, changedTracks = listOf(0),
    ) { track }

    @Test
    fun roundTripsQueueStateProvenanceAndPosition() = runTest {
        val items = listOf(track("a"), track("b"), track("c"))
        store().save(
            MusicSessionSnapshot(
                state(items, listOf(2, 0, 1), cursor = 1, shuffled = true, repeatMode = MusicRepeatMode.ALL),
                MusicPlayContext("Mixtape", MusicPlayContextKind.PLAYLIST),
                93.seconds,
            ),
        )

        val loaded = assertNotNull(store().load())
        assertEquals(listOf("a", "b", "c"), loaded.queue.items.ids())
        assertEquals(listOf(2, 0, 1), loaded.queue.order)
        assertEquals(1, loaded.queue.cursor)
        assertTrue(loaded.queue.shuffled)
        assertEquals(MusicRepeatMode.ALL, loaded.queue.repeatMode)
        assertEquals(MusicPlayContext("Mixtape", MusicPlayContextKind.PLAYLIST), loaded.playContext)
        assertEquals(93.seconds, loaded.position)
        // The tracks stay playable after the round trip.
        assertEquals("srv", loaded.queue.items.first().serverId)
        assertEquals(180_000L, loaded.queue.items.first().durationMs)
    }

    @Test
    fun aLoadedShuffledStateUnshufflesBackToCanonicalOrderThroughTheController() = runTest {
        val items = listOf(track("a"), track("b"), track("c"))
        store().save(MusicSessionSnapshot(state(items, listOf(2, 0, 1), shuffled = true), null, Duration.ZERO))

        val loaded = assertNotNull(store().load())
        val controller = MusicQueueController()
        assertTrue(controller.restoreState(loaded.queue))
        assertEquals(listOf("c", "a", "b"), controller.queue.ids())

        controller.toggleShuffle()
        assertEquals(listOf("a", "b", "c"), controller.queue.ids())
        assertEquals("c", controller.current?.id)
    }

    @Test
    fun updateProgressRewritesCursorAndPositionWithoutTouchingTheQueue() = runTest {
        store().save(MusicSessionSnapshot(state(listOf(track("a"), track("b"))), null, Duration.ZERO))

        store().updateProgress(cursor = 1, position = 30.seconds)

        val loaded = assertNotNull(store().load())
        assertEquals(1, loaded.queue.cursor)
        assertEquals(30.seconds, loaded.position)
        assertEquals(listOf("a", "b"), loaded.queue.items.ids())
    }

    @Test
    fun updateProgressWithoutASnapshotRowIsANoOp() = runTest {
        store().updateProgress(cursor = 3, position = 5.seconds)
        assertNull(store().load())
    }

    @Test
    fun clearRemovesTheRow() = runTest {
        store().save(MusicSessionSnapshot(state(listOf(track("a"))), null, Duration.ZERO))
        store().clear()
        assertNull(store().load())
    }

    @Test
    fun profilesAreIsolated() = runTest {
        store().save(MusicSessionSnapshot(state(listOf(track("a"))), null, Duration.ZERO))
        assertNull(store("p2").load())
        assertNotNull(store().load())
    }

    @Test
    fun aMalformedTrackDiscardsTheWholeSnapshot() = runTest {
        saveRow("not json", "off")
        assertNull(store().load())
    }

    @Test
    fun anUnknownRepeatModeIdDiscardsTheSnapshot() = runTest {
        saveRow(track("a").toJson().toString(), "bogus")
        assertNull(store().load())
    }

    @Test
    fun aNegativePersistedPositionLoadsAsZero() = runTest {
        store().save(MusicSessionSnapshot(state(listOf(track("a"))), null, Duration.ZERO))
        data.musicSessions.updateProgress("p1", cursor = 0, positionMs = -500, updatedAt = 1)
        assertEquals(Duration.ZERO, store().load()?.position)
    }

    @Test
    fun repeatModesAndContextKindsPersistAsTheirStableIds() = runTest {
        val cases = listOf(
            Triple(MusicRepeatMode.OFF, MusicPlayContextKind.ALBUM, "off" to "album"),
            Triple(MusicRepeatMode.ALL, MusicPlayContextKind.ARTIST, "all" to "artist"),
            Triple(MusicRepeatMode.ONE, MusicPlayContextKind.PLAYLIST, "one" to "playlist"),
            Triple(MusicRepeatMode.OFF, MusicPlayContextKind.MIX, "off" to "mix"),
            Triple(MusicRepeatMode.ALL, MusicPlayContextKind.TRACKS, "all" to "tracks"),
            Triple(MusicRepeatMode.ONE, MusicPlayContextKind.LIBRARY, "one" to "library"),
        )
        for ((mode, kind, ids) in cases) {
            store().save(MusicSessionSnapshot(state(listOf(track("a")), repeatMode = mode), MusicPlayContext("From", kind), Duration.ZERO))

            val row = assertNotNull(data.musicSessions.load("p1") { it }).first
            assertEquals(ids.first, row.repeatMode)
            assertEquals(ids.second, row.contextKind)
            val loaded = assertNotNull(store().load())
            assertEquals(mode, loaded.queue.repeatMode)
            assertEquals(MusicPlayContext("From", kind), loaded.playContext)
        }
    }

    @Test
    fun aQueueOfAnyLengthComesBackWhole() = runTest {
        // Over 8 MB in all: Android reads at most 2 MB of a row.
        val items = List(2_000) { track("i$it").copy(summary = "é".repeat(2_000)) }
        val order = items.indices.reversed().toList()
        val session = store()
        session.save(MusicSessionSnapshot(state(items, order, cursor = 700, shuffled = true), null, Duration.ZERO))
        session.updateProgress(cursor = 1_900, position = 5.seconds)

        val loaded = assertNotNull(store().load())
        assertEquals(items.ids(), loaded.queue.items.ids())
        assertEquals(order, loaded.queue.order)
        assertEquals(1_900, loaded.queue.cursor)
        assertEquals(5.seconds, loaded.position)
        assertTrue(MusicQueueController().restoreState(loaded.queue))
    }

    @Test
    fun aSaveWritesTheTracksThatChangedAndDropsThosePastTheEnd() = runTest {
        val items = List(4) { track("i$it") }
        val session = store()
        session.save(MusicSessionSnapshot(state(items), null, Duration.ZERO))
        // Each row's own text shows whether it was written again.
        data.db.write { for (i in 0L..3L) q.musicSessionQueries.upsertTrack("p1", i, "${i}") }
        suspend fun rows() = data.db.read { musicSessionQueries.selectTracks(1_000_000, "p1").executeAsList().map { it.item_json } }

        val changed = listOf(items[0], track("new"), items[2], items[3], track("last"))
        session.save(MusicSessionSnapshot(state(changed), null, Duration.ZERO))
        assertEquals(listOf(true, false, true, true, false), rows().map { it.length == 1 })

        session.save(MusicSessionSnapshot(state(changed.take(3)), null, Duration.ZERO))
        assertEquals(3, rows().size)
        // Another session's store doesn't know what is there, and writes everything.
        store().save(MusicSessionSnapshot(state(items), null, Duration.ZERO))
        assertEquals(items.ids(), store().load()?.queue?.items?.ids())
    }

    @Test
    fun aQueueAnEarlierReleaseSavedWholeIsSplitWithoutItsImageTokens() = runTest {
        // Over 2 MB, with Jellyfin's token in the image URLs, in two profiles; a third one's doesn't parse.
        val album = "http://jf.local:8096/Items/album-1/Images/Primary"
        val items = List(600) {
            track("i$it").copy(thumbPath = "$album?api_key=secret", parentThumbPath = "$album?tag=t&api_key=secret", summary = "é😀".repeat(800))
        }
        val whole = items.joinToString(",", "[", "]") { it.toJson().toString() }
        for ((profile, queueJson) in listOf("p1" to whole, "p2" to whole, "p3" to "not json")) {
            data.db.write {
                q.musicSessionQueries.insertRow(
                    Music_sessions(profile, queueJson, items.indices.joinToString(",", "[", "]"), 7, false, "off", null, null, 42_000, 1),
                )
            }
        }

        MusicSessionStore.splitWholeQueues(data.musicSessions)

        for (profile in listOf("p1", "p2")) {
            val restored = assertNotNull(store(profile).load(), profile)
            assertEquals(items.map { it.copy(thumbPath = album, parentThumbPath = "$album?tag=t") }, restored.queue.items)
            assertEquals(7, restored.queue.cursor)
            assertEquals(42.seconds, restored.position)
        }
        assertNull(data.musicSessions.load("p3") { it })
        assertTrue(data.db.read { musicSessionQueries.selectWholeQueues().executeAsList() }.isEmpty())
    }
}
