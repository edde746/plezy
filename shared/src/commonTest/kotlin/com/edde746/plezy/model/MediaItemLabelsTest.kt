package com.edde746.plezy.model

import com.edde746.plezy.strings.T
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MediaItemLabelsTest {
    @BeforeTest
    fun english() {
        T.locale = "en"
    }

    @AfterTest
    fun restore() {
        T.locale = "en"
    }

    private fun item(
        kind: MediaKind = MediaKind.MOVIE,
        title: String? = null,
        grandparentTitle: String? = null,
        parentTitle: String? = null,
        parentIndex: Int? = null,
        index: Int? = null,
        year: Int? = null,
        editionTitle: String? = null,
    ) = MediaItem(
        id = "item",
        backend = BackendKind.PLEX,
        kind = kind,
        title = title,
        grandparentTitle = grandparentTitle,
        parentTitle = parentTitle,
        parentIndex = parentIndex,
        index = index,
        year = year,
        editionTitle = editionTitle,
    )

    @Test
    fun formatsEpisodesWithShowAndSeasonEpisodeNumbers() {
        assertEquals("Show · S2 E3", formatQueueItemSubtitle(item(MediaKind.EPISODE, grandparentTitle = "Show", parentIndex = 2, index = 3)))
    }

    @Test
    fun `an episode code reads S1 E2 and E2 without its season`() {
        assertEquals("S1 E2", formatEpisodeCode(1, 2))
        assertEquals("S0 E1", formatEpisodeCode(0, 1), "a special keeps its season")
        assertEquals("E2", formatEpisodeCode(null, 2))
        assertNull(formatEpisodeCode(1, null), "a season alone is no episode")
    }

    @Test
    fun `an episode code follows the interface language`() {
        T.locale = "de"
        assertEquals("S1 F2", formatEpisodeCode(1, 2))
        assertEquals("Show · S1 F2 · Pilot", formatMediaTargetLabel(item(MediaKind.EPISODE, title = "Pilot", grandparentTitle = "Show", parentIndex = 1, index = 2)))
    }

    @Test
    fun `an episode label joins the code and the title and keeps either alone`() {
        assertEquals("S1 E2 · Pilot", formatEpisodeLabel(1, 2, "Pilot"))
        assertEquals("E2 · Pilot", formatEpisodeLabel(null, 2, "Pilot"))
        assertEquals("S1 E2", formatEpisodeLabel(1, 2, null))
        assertEquals("S1 E2", formatEpisodeLabel(1, 2, " "), "a blank title is none")
        assertEquals("Pilot", formatEpisodeLabel(null, null, "Pilot"))
        assertNull(formatEpisodeLabel(null, null, null))
    }

    @Test
    fun fallsBackThroughShowYearAndEditionThenMediaKind() {
        assertEquals("Show", formatQueueItemSubtitle(item(grandparentTitle = "Show")))
        assertEquals("2026 · Director Cut", formatQueueItemSubtitle(item(year = 2026, editionTitle = "Director Cut")))
        assertEquals("2026", formatQueueItemSubtitle(item(year = 2026)))
        assertEquals(T.common.mediaKind.movie, formatQueueItemSubtitle(item()))
    }

    @Test
    fun targetLabelNamesTheEpisodeNotJustItsShow() {
        assertEquals(
            "Show · S1 E2 · Pilot",
            formatMediaTargetLabel(item(MediaKind.EPISODE, title = "Pilot", grandparentTitle = "Show", parentIndex = 1, index = 2)),
        )
        assertEquals("Show · Season 1", formatMediaTargetLabel(item(MediaKind.SEASON, title = "Season 1", parentTitle = "Show")))
        assertEquals("Movie", formatMediaTargetLabel(item(title = "Movie")))
    }

    @Test
    fun targetLabelDropsMissingSegmentsAndFallsBackToTheDisplayTitle() {
        assertEquals("Show · Pilot", formatMediaTargetLabel(item(MediaKind.EPISODE, title = "Pilot", grandparentTitle = "Show")))
        assertEquals("", formatMediaTargetLabel(item(MediaKind.EPISODE, title = "")))
    }
}
