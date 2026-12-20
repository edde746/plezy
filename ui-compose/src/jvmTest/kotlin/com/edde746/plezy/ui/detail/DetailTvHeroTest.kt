package com.edde746.plezy.ui.detail

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.MediaRatingSource
import com.edde746.plezy.model.MediaVersion
import com.edde746.plezy.presentation.browse.CardOptions
import com.edde746.plezy.presentation.detail.EpisodeListUi
import com.edde746.plezy.presentation.detail.MediaDetailUiState
import com.edde746.plezy.presentation.detail.SectionLoad
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.TvFrame
import com.edde746.plezy.ui.probe.FocusedProbe
import com.edde746.plezy.ui.probe.LocalLayoutProbe
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The persistent TV episodic hero (`TvEpisodicHero`): localized episode codes, clean episode titles, metadata,
 * episode and fallback summaries (including spoiler hiding), fallbacks while loading/empty/failed, standalone
 * [MediaKind.SEASON], season switching, and safe Up navigation when `selectedSeason` is out of bounds.
 */
@OptIn(ExperimentalTestApi::class)
class DetailTvHeroTest {
    private val probe = FocusedProbe()

    @AfterTest
    fun restoreLocale() {
        T.locale = "en"
    }

    @Test
    fun episodicHeroShowsLocalizedCodeCleanTitleMetadataAndSummary() = runComposeUiTest {
        T.locale = "en"
        detail(
            episodicFixture(
                episodeTitle = "Good News About Hell",
                episodeSummary = "Mark leads a team of office workers.",
                durationMs = 3_420_000L,
                resolution = "4k",
            ),
        )
        onNode(hasText("S1 E1") and !hasClickAction()).assertExists()
        onNodeWithText("Good News About Hell").assertExists()
        onNodeWithText("57 min  •  4K").assertExists()
        onNodeWithText("Mark leads a team of office workers.").assertExists()
    }

    @Test
    fun episodicHeroRendersLocalizedEpisodeCodeInGerman() = runComposeUiTest {
        T.locale = "de"
        detail(episodicFixture(episodeTitle = "Pilot"))
        onNode(hasText("S1 F1") and !hasClickAction()).assertExists()
        onAllNodesWithText("S1 E1").assertCountEquals(0)
    }

    @Test
    fun episodicHeroFallsBackToShowSummaryWhenSynopsisMissing() = runComposeUiTest {
        detail(
            episodicFixture(
                showSummary = "Show overview fallback",
                episodeSummary = null,
                hideSpoilers = false,
            ),
        )
        onNodeWithText("Show overview fallback").assertExists()
    }

    @Test
    fun episodicHeroHidesFallbackSummaryWhenSpoilersAreHidden() = runComposeUiTest {
        detail(
            episodicFixture(
                showSummary = "Show overview fallback",
                episodeSummary = null,
                hideSpoilers = true,
            ),
        )
        onAllNodesWithText("Show overview fallback").assertCountEquals(0)
    }

    @Test
    fun episodicHeroShowsMetadataAndRatingsWhileLoadingAndSummaryWhenEmptyOrFailed() = runComposeUiTest {
        val loadState = mutableStateOf(SectionLoad.LOADING)
        detail(
            episodicFixture(
                showSummary = "Show overview fallback",
                showYear = 2022,
                showGenres = listOf("Sci-Fi"),
                showRatings = listOf(MediaRatingSource("imdb", 8.7)),
            ),
        ) { state ->
            state.copy(
                episodes = EpisodeListUi(load = loadState.value, rows = emptyList(), hasMore = false, moreFailed = false),
            )
        }

        onNodeWithText("2022 · Sci-Fi").assertExists()
        onNode(hasContentDescription("8.7", substring = true)).assertExists()
        onAllNodesWithText("Show overview fallback").assertCountEquals(0)

        loadState.value = SectionLoad.EMPTY
        waitForIdle()
        onNodeWithText("2022 · Sci-Fi").assertExists()
        onNode(hasContentDescription("8.7", substring = true)).assertExists()
        onNodeWithText("Show overview fallback").assertExists()

        loadState.value = SectionLoad.ERROR
        waitForIdle()
        onNodeWithText("2022 · Sci-Fi").assertExists()
        onNode(hasContentDescription("8.7", substring = true)).assertExists()
        onNodeWithText("Show overview fallback").assertExists()
    }

    @Test
    fun standaloneSeasonWithoutEpisodesShowsMetadataRatingsAndSummaryInHero() = runComposeUiTest {
        detail(
            episodicFixture(
                showSummary = "Season overview fallback",
                showYear = 2022,
                showGenres = listOf("Sci-Fi"),
                showRatings = listOf(MediaRatingSource("imdb", 8.7)),
            ),
        ) { state ->
            state.copy(kind = MediaKind.SEASON, seasons = emptyList(), episodes = null)
        }

        onNodeWithText("2022 · Sci-Fi").assertExists()
        onNode(hasContentDescription("8.7", substring = true)).assertExists()
        onNodeWithText("Season overview fallback").assertExists()
    }

    @Test
    fun switchingSeasonsUpdatesEpisodicHeroToNewSeasonEpisode() = runComposeUiTest {
        detail(DetailFixture.show(tv = true))
        onNode(hasText("S1 E1") and !hasClickAction()).assertExists()

        press(Key.DirectionUp)
        assertEquals("detail.season.0", probe.focused)
        press(Key.DirectionRight)
        assertEquals("detail.season.1", probe.focused)

        onNode(hasText("S2 E1") and !hasClickAction()).assertExists()
        onAllNodes(hasText("S1 E1") and !hasClickAction()).assertCountEquals(0)
    }

    @Test
    fun upFromEpisodesFallsBackToPlayWhenSelectedSeasonIsOutOfBounds() = runComposeUiTest {
        val outOfBounds = mutableStateOf(false)
        detail(DetailFixture.show(tv = true)) { state ->
            if (outOfBounds.value) state.copy(selectedSeason = 99) else state
        }
        outOfBounds.value = true
        waitForIdle()

        press(Key.DirectionUp)
        assertEquals("detail.play", probe.focused)
    }

    private fun episodicFixture(
        showSummary: String? = "Show overview",
        showYear: Int? = 2022,
        showGenres: List<String>? = listOf("Drama"),
        showRatings: List<MediaRatingSource>? = null,
        episodeTitle: String = "Episode 1",
        episodeSummary: String? = "Episode synopsis",
        durationMs: Long? = null,
        resolution: String? = null,
        hideSpoilers: Boolean = false,
    ): DetailFixture {
        val season = DetailFixture.item("s1", MediaKind.SEASON, "Season 1") {
            copy(index = 1, parentId = "show")
        }
        val episode = DetailFixture.item("s1e1", MediaKind.EPISODE, episodeTitle) {
            copy(
                index = 1,
                parentIndex = 1,
                parentId = "s1",
                grandparentId = "show",
                summary = episodeSummary,
                durationMs = durationMs,
                mediaVersions = resolution?.let { listOf(MediaVersion("v1", videoResolution = it)) },
            )
        }
        val show = DetailFixture.item("show", MediaKind.SHOW, "Severance") {
            copy(
                summary = showSummary,
                year = showYear,
                genres = showGenres,
                ratings = showRatings,
            )
        }
        return DetailFixture(
            item = show,
            children = mapOf("show" to listOf(season), "s1" to listOf(episode)),
            tv = true,
            cards = CardOptions(hideSpoilers = hideSpoilers),
        )
    }

    private fun ComposeUiTest.detail(
        fixture: DetailFixture,
        transform: (MediaDetailUiState) -> MediaDetailUiState = { it },
    ) {
        setContent {
            CompositionLocalProvider(LocalLayoutProbe provides probe) {
                TvFrame {
                    val state by fixture.store.state.collectAsState()
                    DetailContent(transform(state), fixture.intents)
                }
            }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.press(key: Key) {
        onRoot().performKeyInput { pressKey(key) }
        waitForIdle()
    }
}
