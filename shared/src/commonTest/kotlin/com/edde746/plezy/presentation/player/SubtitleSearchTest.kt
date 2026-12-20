package com.edde746.plezy.presentation.player

import com.edde746.plezy.input.PlayerCommand
import com.edde746.plezy.input.PlayerMenu
import com.edde746.plezy.playback.session.SubtitleDownloadOutcome
import com.edde746.plezy.playback.session.SubtitleSearchHit
import com.edde746.plezy.strings.T
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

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

    @Test
    fun whereTheServerTellsNoVariantApartTheSheetOffersTheirLanguage() = playerTest(preferences = PlayerChoices(subtitleSearchLanguage = "pt-BR")) {
        searchable()
        sessionInfo { it.copy(subtitleSearchVariants = false) }
        dispatch(PlayerCommand.OpenMenu(PlayerMenu.SUBTITLE_SEARCH))
        val search = assertNotNull(state.subtitleSearch)
        assertEquals("pt", search.languageCode)
        val codes = search.languages.map { (it.command as PlayerCommand.SearchSubtitles).language }
        assertTrue("pt" in codes && codes.none { "-" in it }, "$codes")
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
        session.searchHits = listOf(SubtitleSearchHit("p1", "BBB.1080p", null))
        dispatch(PlayerCommand.SearchSubtitles("en", "Big Buck remux", now = true))
        assertEquals(listOf("p1"), state.subtitleSearch?.results?.map { it.key }, "the server's answer to the title, shown whole")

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

    @Test
    fun closingTheSheetGivesUpItsDownloadSoItCannotReloadOverALaterPick() = playerTest {
        searchable()
        session.searchHits = listOf(SubtitleSearchHit("k1", "a.srt", null))
        dispatch(PlayerCommand.OpenMenu(PlayerMenu.SUBTITLE_SEARCH))
        session.holdDownloads = true
        dispatch(PlayerCommand.DownloadSubtitle("k1"))
        dispatch(PlayerCommand.CloseMenu)
        assertTrue(session.heldDownloads.single().isCancelled, "the session's wait for the file is cancelled")

        session.holdDownloads = false
        dispatch(PlayerCommand.OpenMenu(PlayerMenu.SUBTITLE_SEARCH))
        dispatch(PlayerCommand.DownloadSubtitle("k1"))
        assertEquals(T.videoControls.subtitleDownloaded, state.osd, "and the sheet downloads again")
    }

    @Test
    fun aDownloadGivenUpAsItsSheetClosedLeavesTheNextDownloadAlone() = playerTest {
        searchable()
        session.searchHits = listOf(SubtitleSearchHit("k1", "a.srt", null), SubtitleSearchHit("k2", "b.srt", null))
        dispatch(PlayerCommand.OpenMenu(PlayerMenu.SUBTITLE_SEARCH))
        session.holdDownloads = true
        session.downloadsRunToTheirEnd = true
        dispatch(PlayerCommand.DownloadSubtitle("k1"))
        dispatch(PlayerCommand.CloseMenu)
        dispatch(PlayerCommand.OpenMenu(PlayerMenu.SUBTITLE_SEARCH))
        dispatch(PlayerCommand.DownloadSubtitle("k2"))
        session.heldDownloads.first().complete(SubtitleDownloadOutcome.APPLIED)
        advance(1.milliseconds)
        assertEquals(PlayerMenu.SUBTITLE_SEARCH, state.menu, "the sheet opened since stays open")
        assertEquals("k2", state.subtitleSearch?.downloading, "on the download it runs")
        assertNull(state.osd, "and the download given up is not reported")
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

    @Test
    fun whereTheServerTakesNoTitleTheTitleNarrowsTheRowsFoundWithoutSearchingAgain() = playerTest {
        playing()
        sessionInfo { it.copy(subtitleSearch = true, subtitleTitleFiltersByReleaseName = true) }
        session.searchHits = listOf(SubtitleSearchHit("k1", "Big.Buck.Bunny.2008.1080p.GalaxyRG", null), SubtitleSearchHit("k2", "BBB.720p.YIFY", null))
        dispatch(PlayerCommand.OpenMenu(PlayerMenu.SUBTITLE_SEARCH))
        session.actions.clear()
        fun shown(title: String?, now: Boolean = false): List<String>? {
            dispatch(PlayerCommand.SearchSubtitles("en", title, now))
            advance(1.seconds)
            return state.subtitleSearch?.results?.map { it.key }
        }
        assertEquals(listOf("k1"), shown("galaxy rg"), "letters and digits only, any case")
        assertEquals(emptyList(), shown("remux", now = true))
        assertEquals(T.videoControls.noSubtitlesFound, state.subtitleSearch?.message)
        assertEquals(listOf("k1", "k2"), shown(null), "a cleared title")
        assertEquals(listOf("k1", "k2"), shown("Big Buck Bunny", now = true), "the video's own title, which the field starts with")
        assertEquals(listOf("k1"), shown("Big Buck Bunny 1080p", now = true), "words added to it, each anywhere in the name")
        assertEquals(listOf("k2"), shown("Bunny 720p Big", now = true), "its own words, wherever they stand, narrow nothing")
        assertEquals(listOf("k1"), shown("Big Buck Bunny\u30001080p", now = true), "words apart by any space or sign")
        assertEquals(emptyList(), session.actions, "the server is never asked again")
        shown("remux")
        session.hold = true
        dispatch(PlayerCommand.SearchSubtitles("fr", "remux"))
        assertEquals("search fr remux", session.actions.last(), "another language is")
        assertNull(state.subtitleSearch?.message, "and nothing is said while it is")
    }

    @Test
    fun whereTheServerTakesNoTitleASubmitAfterAFailedSearchSearchesAgain() = playerTest {
        playing()
        sessionInfo { it.copy(subtitleSearch = true, subtitleTitleFiltersByReleaseName = true) }
        session.searchFailure = IllegalStateException("HTTP 500")
        dispatch(PlayerCommand.OpenMenu(PlayerMenu.SUBTITLE_SEARCH))
        session.searchFailure = null
        session.actions.clear()
        val language = assertNotNull(state.subtitleSearch).languageCode
        dispatch(PlayerCommand.SearchSubtitles(language, "galaxy"))
        advance(1.seconds)
        assertEquals(emptyList(), session.actions, "typing doesn't search")
        session.searchHits = listOf(SubtitleSearchHit("k1", "Big.Buck.Bunny.2008.1080p.GalaxyRG", null))
        session.hold = true
        dispatch(PlayerCommand.SearchSubtitles(language, null, now = true))
        dispatch(PlayerCommand.SearchSubtitles(language, null, now = true))
        assertEquals(listOf("search $language null"), session.actions, "a submit while it runs adds no search")
        session.heldSearches.single().complete(session.searchHits)
        advance(1.seconds)
        assertEquals(listOf("k1"), state.subtitleSearch?.results?.map { it.key })
    }
}
