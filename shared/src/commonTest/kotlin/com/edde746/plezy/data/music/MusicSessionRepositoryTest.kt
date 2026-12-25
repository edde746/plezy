package com.edde746.plezy.data.music

import com.edde746.plezy.data.testData
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MusicSessionRepositoryTest {
    private val data = testData()
    private val sessions = data.musicSessions

    @AfterTest
    fun close() = data.close()

    private fun session(profileId: String) = MusicSession(
        profileId = profileId,
        orderJson = "[1,0]",
        cursor = 0,
        shuffled = true,
        repeatMode = "all",
        contextTitle = "Album",
        contextKind = "album",
        positionMs = 1234,
        updatedAt = 1,
    )

    private suspend fun save(session: MusicSession, vararg tracks: String) =
        sessions.save(session, tracks.size, tracks.indices) { tracks[it] }

    private suspend fun load(profileId: String) = sessions.load(profileId) { it }

    @Test
    fun eachProfileKeepsItsLastSessionUntilItEnds() = runTest {
        save(session("p1"), "1")
        save(session("p2"), "2")
        assertEquals(session("p1") to listOf("1"), load("p1"))

        save(session("p1"), "3", "4")
        assertEquals(listOf("3", "4"), load("p1")?.second, "a save replaces the queue")

        sessions.deleteForProfile("p1")
        assertNull(load("p1"))
        assertEquals(session("p2") to listOf("2"), load("p2"))
        sessions.clearAll()
        assertNull(load("p2"))
        assertEquals(0, data.db.read { musicSessionQueries.selectTracks(1, "p2").executeAsList() }.size)
    }

    @Test
    fun aTrackOfAnySizeComesBackWhole() = runTest {
        val large = "é😀x".repeat(400_000)
        save(session("p1"), "1", large, "3")
        assertEquals(listOf("1", large, "3"), load("p1")?.second)
    }

    @Test
    fun progressMovesTheCursorAndPlayheadOfAStoredSessionOnly() = runTest {
        save(session("p1"), "1", "2")
        sessions.updateProgress("p1", cursor = 1, positionMs = 5000, updatedAt = 9)
        assertEquals(session("p1").copy(cursor = 1, positionMs = 5000, updatedAt = 9) to listOf("1", "2"), load("p1"))

        sessions.updateProgress("p2", cursor = 1, positionMs = 5000, updatedAt = 9)
        assertNull(load("p2"))
    }
}
