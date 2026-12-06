package com.edde746.plezy.ui.detail

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.edde746.plezy.model.MediaRatingSource
import com.edde746.plezy.presentation.detail.DetailHeroUi
import com.edde746.plezy.ui.probe.LayoutProbe
import com.edde746.plezy.ui.probe.LocalLayoutProbe
import com.edde746.plezy.ui.theme.PlezyTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The detail's ratings strip on a phone-wide column: where the trackers' scores are still to come it holds its line
 * before they land, and however many land it stays that one line, so nothing under it moves.
 */
@OptIn(ExperimentalTestApi::class)
class DetailRatingsRowTest {
    private val placed = mutableMapOf<String, Rect>()
    private val probe = LayoutProbe { name, bounds -> if (bounds == null) placed.remove(name) else placed[name] = bounds }

    @Test
    fun theStripKeepsOneLineFromBeforeItsScoresToAfterManyLand() = runComposeUiTest {
        var hero by mutableStateOf(hero(emptyList(), line = true))
        setContent {
            CompositionLocalProvider(LocalLayoutProbe provides probe) {
                PlezyTheme {
                    Box(Modifier.requiredWidth(360.dp)) { RatingsRow(hero, centred = true) }
                }
            }
        }
        waitForIdle()
        val empty = strip()

        hero = hero(Scores.take(1), line = true)
        waitForIdle()
        assertEquals(empty, strip(), "one score lands in the line")

        hero = hero(Scores, line = true)
        waitForIdle()
        assertEquals(empty, strip(), "the scores that don't fit run on sideways")
    }

    @Test
    fun noStripWithoutScoresOrTrackersToBringThem() = runComposeUiTest {
        setContent {
            CompositionLocalProvider(LocalLayoutProbe provides probe) {
                PlezyTheme { RatingsRow(hero(emptyList(), line = false), centred = true) }
            }
        }
        waitForIdle()
        assertNull(placed["ratings.strip"])
    }

    private fun strip(): Rect = checkNotNull(placed["ratings.strip"]) { "no ratings strip in $placed" }

    private fun hero(ratings: List<MediaRatingSource>, line: Boolean) = DetailHeroUi(
        title = "Yume Anime",
        episodeTitle = null,
        logo = null,
        backdrops = emptyList(),
        poster = null,
        tagline = null,
        metadata = listOf("2026"),
        genres = emptyList(),
        summary = null,
        qualityLabels = emptyList(),
        sizeLabel = null,
        edition = null,
        ratings = ratings,
        ratingsLine = line,
    )

    private companion object {
        /** More scores than a phone's column holds on one line. */
        val Scores = listOf(
            MediaRatingSource("rottentomatoes", 8.5),
            MediaRatingSource("audience", 8.3),
            MediaRatingSource("imdb", 7.6),
            MediaRatingSource("tmdb", 7.7),
            MediaRatingSource("metacritic", 7.4),
            MediaRatingSource("letterboxd", 3.7),
            MediaRatingSource("trakt", 7.8),
            MediaRatingSource("myanimelist", 8.07),
            MediaRatingSource("anilist", 7.9),
            MediaRatingSource("simkl", 8.0),
            MediaRatingSource("mdblist", 7.5),
        )
    }
}
