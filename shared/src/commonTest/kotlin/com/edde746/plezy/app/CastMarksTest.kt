package com.edde746.plezy.app

import com.edde746.plezy.backend.FakeMediaBackend
import com.edde746.plezy.cast.CastState
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.model.WatchedRule
import com.edde746.plezy.presentation.cast.CastMediaKind
import com.edde746.plezy.servers.TrackerWatchMarks
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** What a cast watched reaches the sender's trackers, which the receiver has no part in. */
class CastMarksTest {
    private val marked = mutableListOf<String>()
    private var profile: String? = null

    /** How often the server counts each episode as watched. */
    private val views = mutableMapOf("e1" to 0, "e2" to 0)

    private fun TestScope.marks(): CastMarks {
        val backend = FakeMediaBackend("srv").apply {
            items = { id -> MediaItem(id, BackendKind.PLEX, MediaKind.EPISODE, title = id, serverId = "srv", viewCount = views[id]) }
            rule = WatchedRule.Plex()
        }
        val marks = CastMarks(backgroundScope, { backend.takeIf { b -> b.serverId == it } }) {
            val by = profile
            TrackerWatchMarks { item, _, watched -> marked += listOfNotNull(by, item.id, watched).joinToString(" ") }
        }
        marks.castBegins(ServerId("srv"), "load-1")
        return marks
    }

    private fun state(id: String, minutes: Int, kind: CastMediaKind = CastMediaKind.VIDEO, load: String = "load-1") = CastState(
        kind, id, serverId = "srv", itemId = id, paused = false, positionMs = minutes * 60_000L, durationMs = 6_000_000, canSeek = true, from = "Phone", load = load,
    )

    @Test
    fun `an episode counts once as its position passes what the server calls watched and so does the next`() = runTest {
        val marks = marks()
        for (minutes in listOf(1, 50, 95, 96)) {
            marks.onCast(state("e1", minutes))
            runCurrent()
        }
        marks.onCast(state("e2", 1))
        runCurrent()
        assertEquals(listOf("e1 true"), marked)
        marks.onCast(state("e2", 95))
        runCurrent()
        assertEquals(listOf("e1 true", "e2 true"), marked)
    }

    @Test
    fun `an episode that ended while the phone slept counts when the server has it watched since`() = runTest {
        val marks = marks()
        views["e2"] = 1
        for (id in listOf("e1", "e2")) {
            marks.onCast(state(id, 10))
            runCurrent()
            if (id == "e1") views["e1"] = 1
            marks.onCast(null)
            runCurrent()
        }
        assertEquals(listOf("e1 true"), marked, "one watched before and stopped early doesn't")
    }

    @Test
    fun `a profile switch leaves the marks with the profile that cast`() = runTest {
        profile = "ada"
        val marks = marks()
        marks.onCast(state("e1", 10))
        runCurrent()
        profile = "bob"
        marks.onCast(state("e1", 95))
        runCurrent()
        marks.onCast(state("e2", 95))
        runCurrent()
        assertEquals(listOf("ada e1 true", "ada e2 true"), marked)
    }

    @Test
    fun `a next cast that never plays leaves the one playing its mark`() = runTest {
        profile = "ada"
        val marks = marks()
        marks.onCast(state("e1", 10))
        runCurrent()
        profile = "bob"
        marks.castBegins(ServerId("srv"), "load-2")
        marks.onCast(state("e1", 95))
        runCurrent()
        assertEquals(listOf("ada e1 true"), marked)
        marks.onCast(state("e2", 95, load = "load-2"))
        runCurrent()
        assertEquals(listOf("ada e1 true", "bob e2 true"), marked)
        marks.onCast(state("e1", 95))
        runCurrent()
        assertEquals(2, marked.size, "the cast it took the place of is over")
    }

    @Test
    fun `what another device casts counts for nothing and a link lost past the mark is not counted twice`() = runTest {
        val marks = marks()
        for (told in listOf(state("e2", 95, load = "other"), state("e1", 95), null, state("e1", 96))) {
            marks.onCast(told)
            runCurrent()
        }
        assertEquals(listOf("e1 true"), marked)
    }

    @Test
    fun `music and channels count for nothing`() = runTest {
        val marks = marks()
        marks.onCast(state("e1", 95, CastMediaKind.LIVE))
        marks.onCast(state("e2", 95, CastMediaKind.MUSIC))
        runCurrent()
        assertEquals(emptyList(), marked)
    }
}
