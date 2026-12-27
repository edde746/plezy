package com.edde746.plezy.presentation.player

import com.edde746.plezy.downloads.testMediaItem
import com.edde746.plezy.input.PlayerCommand
import com.edde746.plezy.input.PlayerMenu
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.playback.session.SubtitleDownloadOutcome
import com.edde746.plezy.playback.session.SubtitleSearchHit
import com.edde746.plezy.strings.T
import kotlinx.coroutines.CompletableDeferred
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

class SubtitleSearchTest {
    @Test
    fun theLanguageIsTheOneKeptElseTheViewersElseEnglish() {
        assertEquals("fr", SubtitleSearch.language("fr", "nl"), "prefers the saved language")
        assertEquals("pt-BR", SubtitleSearch.language("pt_BR", "nl"), "normalizes a saved locale, its variant kept")
        assertEquals("de", SubtitleSearch.language("de_CH", "nl"), "a region no provider tells apart goes")
        assertEquals("en", SubtitleSearch.language("eng", "nl"), "and a three-letter language")
        assertEquals("nl", SubtitleSearch.language("zz", "nl"), "an invalid saved language falls back to the system's")
        assertEquals("en", SubtitleSearch.language("zz", "xx"), "then to English")
        assertEquals("nl", SubtitleSearch.language(null, "nl"))
    }

    /** Brazilian and European Portuguese, Simplified and Traditional Chinese and Latin American Spanish stay apart. */
    @Test
    fun regionalVariantsStayApartAndTheViewersLanguageKeepsItsVariant() {
        assertEquals("pt-BR", SubtitleSearch.language(null, "pt-BR"))
        assertEquals("pt-BR", SubtitleSearch.language(null, "pt"), "the interface's plain Portuguese is Brazil's")
        assertEquals("pt-PT", SubtitleSearch.language(null, "pt-PT"))
        assertEquals("pt-PT", SubtitleSearch.language(null, "pt-AO"))
        assertEquals("zh-Hant", SubtitleSearch.language(null, "zh-TW"))
        assertEquals("zh-Hant", SubtitleSearch.language(null, "zh-Hant-HK"))
        assertEquals("zh-Hans", SubtitleSearch.language(null, "zh"))
        assertEquals("zh-Hans", SubtitleSearch.language(null, "zh-CN"))
        assertEquals("es-419", SubtitleSearch.language("ea", "en"))
        assertEquals("pt-BR", SubtitleSearch.language("pob", "en"))
        assertEquals("pt", SubtitleSearch.language("pt", "pt-BR"), "a kept plain language stays plain")
        val listed = SubtitleSearch.languages("pt-BR", "en") { PlayerCommand.SearchSubtitles(it, null) }
        val codes = listed.map { (it.command as PlayerCommand.SearchSubtitles).language }
        assertTrue(codes.containsAll(listOf("pt", "pt-BR", "pt-PT", "zh", "zh-Hans", "zh-Hant", "es", "es-419")), "$codes")
        assertEquals(listOf("pt-BR"), listed.filter { it.selected }.map { (it.command as PlayerCommand.SearchSubtitles).language })
    }

    @Test
    fun aRegionalVariantIsSearchedAsItIs() = playerTest {
        searchable()
        dispatch(PlayerCommand.OpenMenu(PlayerMenu.SUBTITLE_SEARCH))
        session.actions.clear()
        dispatch(PlayerCommand.SearchSubtitles("pt-BR", null, now = true))
        assertEquals(listOf("search pt-BR null"), session.actions)
        assertEquals("pt-BR", preferences.choices.value.subtitleSearchLanguage)
    }

    private fun PlayerHarness.searchable() {
        playing()
        sessionInfo { it.copy(subtitleSearch = true) }
    }

    @Test
    fun onlyAServerWithSearchHasTheSheet() = playerTest {
        playing()
        assertNull(state.subtitleSearch)
        sessionInfo { it.copy(subtitleSearch = true) }
        assertEquals("Big Buck Bunny", state.subtitleSearch?.title)
    }

    @Test
    fun openingTheSheetSearchesAtOnceInTheKeptLanguage() = playerTest(preferences = PlayerChoices(subtitleSearchLanguage = "de")) {
        searchable()
        session.searchHits = listOf(SubtitleSearchHit("k1", "Movie.de.srt", "OpenSubtitles"))
        dispatch(PlayerCommand.OpenMenu(PlayerMenu.SUBTITLE_SEARCH))
        assertEquals(listOf("search de null"), session.actions)
        val search = assertNotNull(state.subtitleSearch)
        assertEquals("de", search.languageCode)
        assertEquals(listOf(SubtitleResult("k1", "Movie.de.srt", "OpenSubtitles", PlayerCommand.DownloadSubtitle("k1"))), search.results)
        assertNull(search.message)
        assertEquals(listOf("de"), search.languages.filter { it.selected }.map { (it.command as PlayerCommand.SearchSubtitles).language })
    }

    @Test
    fun titleEditsSearchOnceTheyRestHalfASecondAndANewLanguageAtOnce() = playerTest {
        searchable()
        dispatch(PlayerCommand.OpenMenu(PlayerMenu.SUBTITLE_SEARCH))
        assertEquals("No subtitles found", state.subtitleSearch?.message)
        session.actions.clear()
        dispatch(PlayerCommand.SearchSubtitles("en", "Big"))
        advance(300.milliseconds)
        dispatch(PlayerCommand.SearchSubtitles("en", "Big Buck"))
        advance(499.milliseconds)
        assertEquals(emptyList(), session.actions)
        advance(1.milliseconds)
        assertEquals(listOf("search en Big Buck"), session.actions)
        assertEquals("Big Buck", state.subtitleSearch?.title)

        dispatch(PlayerCommand.SearchSubtitles("en", "Big Buck Bunny", now = true))
        assertEquals("search en Big Buck Bunny", session.actions.last(), "a submit searches now")
        dispatch(PlayerCommand.SearchSubtitles("fr", "Big Buck Bunny"))
        assertEquals("search fr Big Buck Bunny", session.actions.last(), "a new language searches now")
        assertEquals("fr", preferences.choices.value.subtitleSearchLanguage, "and is kept")
    }

    @Test
    fun aFailedSearchSaysWhy() = playerTest {
        searchable()
        session.searchFailure = IllegalStateException("HTTP 500")
        dispatch(PlayerCommand.OpenMenu(PlayerMenu.SUBTITLE_SEARCH))
        assertEquals(T.errors.searchFailed(T.errors.reasonUnexpected), state.subtitleSearch?.message)
        assertEquals(emptyList(), state.subtitleSearch?.results)
    }

    @Test
    fun eachDownloadOutcomeHasItsTextAndAShownSubtitleClosesTheSheet() = playerTest {
        searchable()
        session.searchHits = listOf(SubtitleSearchHit("k1", "a.srt", null))
        dispatch(PlayerCommand.OpenMenu(PlayerMenu.SUBTITLE_SEARCH))
        for ((outcome, text) in listOf(
            SubtitleDownloadOutcome.NOT_APPLIED to T.videoControls.subtitleDownloadedNotApplied,
            SubtitleDownloadOutcome.TIMED_OUT to T.videoControls.subtitleDownloadTimedOut,
        )) {
            session.downloadOutcome = outcome
            dispatch(PlayerCommand.DownloadSubtitle("k1"))
            assertEquals(text, state.subtitleSearch?.message)
            assertEquals(PlayerMenu.SUBTITLE_SEARCH, state.menu)
            assertNull(state.subtitleSearch?.downloading)
        }
        session.downloadFailure = IllegalStateException()
        dispatch(PlayerCommand.DownloadSubtitle("k1"))
        assertEquals(T.videoControls.subtitleDownloadFailed, state.subtitleSearch?.message)

        session.downloadFailure = null
        session.downloadOutcome = SubtitleDownloadOutcome.APPLIED
        dispatch(PlayerCommand.DownloadSubtitle("k1"))
        assertNull(state.menu)
        assertEquals(T.videoControls.subtitleDownloaded, state.osd)
    }

    /** The next episode under the open page searches for itself; with the page closed the old results go. */
    @Test
    fun anotherItemLeavesNoResultsOfTheOneBefore() = playerTest {
        searchable()
        sessionInfo { it.copy(item = testMediaItem("e1", MediaKind.EPISODE, "srv")) }
        session.searchHits = listOf(SubtitleSearchHit("a", "One.srt", null))
        dispatch(PlayerCommand.OpenMenu(PlayerMenu.SUBTITLE_SEARCH))
        session.searchHits = listOf(SubtitleSearchHit("b", "Two.srt", null))
        sessionInfo { it.copy(item = testMediaItem("e2", MediaKind.EPISODE, "srv")) }
        assertEquals(listOf("b"), state.subtitleSearch?.results?.map { it.key })

        dispatch(PlayerCommand.CloseMenu)
        sessionInfo { it.copy(item = testMediaItem("e3", MediaKind.EPISODE, "srv")) }
        assertEquals(emptyList(), state.subtitleSearch?.results)
        assertEquals(2, session.actions.count { it.startsWith("search") }, "nobody looks at it: nothing searches")
    }

    /** A download still on its way as another item opens says nothing about that one and leaves its page open. */
    @Test
    fun aDownloadForTheItemBeforeLeavesTheNextOnesPageAlone() = playerTest {
        searchable()
        sessionInfo { it.copy(item = testMediaItem("e1", MediaKind.EPISODE, "srv")) }
        session.searchHits = listOf(SubtitleSearchHit("a", "One.srt", null))
        dispatch(PlayerCommand.OpenMenu(PlayerMenu.SUBTITLE_SEARCH))
        val answer = CompletableDeferred<Unit>()
        session.downloads = { answer.await() }
        dispatch(PlayerCommand.DownloadSubtitle("a"))
        assertEquals("a", state.subtitleSearch?.downloading)
        sessionInfo { it.copy(item = testMediaItem("e2", MediaKind.EPISODE, "srv")) }
        assertNull(state.subtitleSearch?.downloading)
        answer.complete(Unit)
        advance(Duration.ZERO)
        assertEquals(PlayerMenu.SUBTITLE_SEARCH, state.menu)
        assertNull(state.osd)
        assertNull(state.subtitleSearch?.message)
    }

    @Test
    fun `a slow earlier search cannot break downloading a result of the later one`() = playerTest {
        searchable()
        session.hold = true
        dispatch(PlayerCommand.OpenMenu(PlayerMenu.SUBTITLE_SEARCH))
        dispatch(PlayerCommand.SearchSubtitles("fr", null))
        assertEquals(2, session.heldSearches.size)
        session.heldSearches[1].complete(listOf(SubtitleSearchHit("b", "Movie.fr.srt", null)))
        advance(Duration.ZERO)
        session.heldSearches[0].complete(listOf(SubtitleSearchHit("a", "Movie.en.srt", null)))
        advance(Duration.ZERO)
        assertEquals(listOf("b"), state.subtitleSearch?.results?.map { it.key })

        dispatch(PlayerCommand.DownloadSubtitle("b"))
        assertNull(state.menu, "the later search's subtitle downloads and shows")
        assertEquals(T.videoControls.subtitleDownloaded, state.osd)
    }
}
