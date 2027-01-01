package com.edde746.plezy.jellyfin

import com.edde746.plezy.backend.MediaServerHttpErrorType
import com.edde746.plezy.backend.MediaServerHttpException
import com.edde746.plezy.jellyfin.ItemRows.items
import com.edde746.plezy.jellyfin.ItemRows.testServer
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.ExternalIds
import com.edde746.plezy.model.ExternalSeasonRef
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class JellyfinExternalIdLookupTest {
    private fun series(id: String = "series-1", tmdb: Int = 42) =
        """{"Id":"$id","Type":"Series","Name":"Parent Series","ProviderIds":{"Tmdb":"$tmdb"}}"""

    private fun movie(id: String, tmdb: Int) = """{"Id":"$id","Type":"Movie","Name":"The Matrix","ProviderIds":{"Tmdb":"$tmdb"}}"""

    /** Stamps from [libraries] (item id → id and title), as the ancestors lookup would. */
    private fun lookup(
        core: JellyfinCore,
        libraries: Map<String, Pair<String, String>> = emptyMap(),
        children: suspend (String) -> List<MediaItem> = { error("Season hierarchy must not be requested: $it") },
        stampLibrary: suspend (MediaItem) -> MediaItem = { item ->
            libraries[item.id]?.let { (id, title) -> item.copy(libraryId = id, libraryTitle = title) } ?: item
        },
    ) = JellyfinSearch(core, fetchLibraries = { error("unused") }, fetchChildren = children, stampLibrary = stampLibrary)

    @Test
    fun searchesEveryTitleAndUnionsTheIdVerifiedCopiesEachOneReaches() = runTest {
        // A copy filed under another language's title is only reachable through that title.
        val server = testServer { request ->
            when (request.query["SearchTerm"]) {
                "Parent Series" -> items(series())
                "Oya Series" -> items(series(), series(id = "series-romaji"))
                else -> items()
            }
        }

        val matches = lookup(server.core(), mapOf("series-1" to ("library-1" to "Shows")))
            .findByExternalIds(ExternalIds(tmdb = 42), MediaKind.SHOW, titles = listOf("Parent Series Season 2", "Parent Series", "Oya Series"))!!

        assertEquals(setOf("Parent Series Season 2", "Parent Series", "Oya Series"), server.requests.map { it.query["SearchTerm"] }.toSet())
        assertEquals(3, server.requests.size)
        assertEquals(listOf("series-1", "series-romaji"), matches.map { it.id }, "the shared copy appears once")
        assertEquals("library-1", matches.first().libraryId)
        assertEquals("Shows", matches.first().libraryTitle)
        val query = server.requests.first().query
        assertEquals("/Items", server.requests.first().path)
        assertEquals("user-1", query["userId"])
        assertEquals("true", query["Recursive"])
        assertEquals("50", query["Limit"])
        assertEquals("Series", query["IncludeItemTypes"])
        assertEquals("ProviderIds,RecursiveItemCount,ChildCount,OriginalTitle,SortName,Overview,DateCreated,CanDelete", query["Fields"])
        assertFalse("anyProviderIdEquals" in query)
    }

    @Test
    fun rejectsATitleHitWhoseProviderIdsDoNotIntersect() = runTest {
        val server = testServer { items(series(tmdb = 99)) }

        val matches = lookup(server.core()).findByExternalIds(ExternalIds(tmdb = 42), MediaKind.SHOW, titles = listOf("Parent Series"))

        assertEquals(emptyList(), matches)
    }

    @Test
    fun appliesTheYearWindowToTheFirstTitleOnly() = runTest {
        val server = testServer { request -> if (request.query["SearchTerm"] == "Parent Series") items(series()) else items() }

        val matches = lookup(server.core())
            .findByExternalIds(ExternalIds(tmdb = 42), MediaKind.SHOW, titles = listOf("Parent Series Season 2", "Parent Series"), year = 2024)!!

        assertEquals(listOf("series-1"), matches.map { it.id })
        val bySearch = server.requests.associate { it.query["SearchTerm"] to it.query }
        assertEquals("2023,2024,2025", bySearch.getValue("Parent Series Season 2")["years"])
        assertFalse("years" in bySearch.getValue("Parent Series"))
    }

    @Test
    fun aSequelSeasonSkipsTheYearWindow() = runTest {
        val server = testServer { items(series()) }

        lookup(server.core(), children = { emptyList() })
            .findByExternalIds(ExternalIds(tmdb = 42), MediaKind.SHOW, titles = listOf("Parent Series"), year = 2024, season = ExternalSeasonRef(tvdb = 2, tmdb = 1))

        assertFalse("years" in server.requests.single().query)
    }

    @Test
    fun requiresAnAgreedSequelSeasonToExistInTheMatchedSeries() = runTest {
        suspend fun lookupWithSeasons(seasons: List<Int>): List<String> {
            val server = testServer { items(series()) }
            val core = server.core()
            val children: suspend (String) -> List<MediaItem> = { id ->
                assertEquals("series-1", id)
                seasons.map { MediaItem(id = "season-$it", backend = BackendKind.JELLYFIN, kind = MediaKind.SEASON, index = it) }
            }
            return lookup(core, children = children)
                .findByExternalIds(ExternalIds(tmdb = 42), MediaKind.SHOW, titles = listOf("Parent Series"), year = 2024, season = ExternalSeasonRef(tvdb = 2, tmdb = 2))!!
                .map { it.id }
        }

        assertEquals(emptyList(), lookupWithSeasons(listOf(1)))
        assertEquals(listOf("series-1"), lookupWithSeasons(listOf(1, 2)))
    }

    @Test
    fun doesNotGateWhenTvdbAndTmdbSeasonsDisagree() = runTest {
        val server = testServer { items(series()) }

        val matches = lookup(server.core())
            .findByExternalIds(ExternalIds(tmdb = 42), MediaKind.SHOW, titles = listOf("Parent Series"), season = ExternalSeasonRef(tvdb = 2, tmdb = 1))!!

        assertEquals(listOf("series-1"), matches.map { it.id })
    }

    @Test
    fun returnsEveryLibraryCopyOfATitleEachStampedWithItsOwnLibrary() = runTest {
        val server = testServer { items(movie("movie-4k", 603), movie("movie-hd", 603)) }

        val matches = lookup(server.core(), mapOf("movie-4k" to ("library-4k" to "Movies 4K"), "movie-hd" to ("library-hd" to "Movies")))
            .findByExternalIds(ExternalIds(tmdb = 603), MediaKind.MOVIE, titles = listOf("The Matrix"))!!

        assertEquals(
            listOf(Triple("movie-4k", "library-4k", "Movies 4K"), Triple("movie-hd", "library-hd", "Movies")),
            matches.map { Triple(it.id, it.libraryId, it.libraryTitle) },
        )
        assertEquals("Movie", server.requests.single().query["IncludeItemTypes"])
    }

    @Test
    fun aFailedLibraryStampLeavesTheMatchUnstamped() = runTest {
        val server = testServer { items(movie("movie-1", 603)) }

        val matches = lookup(server.core(), stampLibrary = { throw MediaServerHttpException(MediaServerHttpErrorType.UNKNOWN, "HTTP 500", statusCode = 500) })
            .findByExternalIds(ExternalIds(tmdb = 603), MediaKind.MOVIE, titles = listOf("The Matrix"))!!

        assertEquals("movie-1", matches.single().id)
        assertNull(matches.single().libraryId)
    }

    @Test
    fun cannotRunWithoutIdsTitlesOrAMovieOrShowKind() = runTest {
        val server = testServer()
        val lookup = lookup(server.core())

        assertNull(lookup.findByExternalIds(ExternalIds(), MediaKind.MOVIE, titles = listOf("The Matrix")))
        assertNull(lookup.findByExternalIds(ExternalIds(tmdb = 603), MediaKind.MOVIE, titles = emptyList()))
        assertNull(lookup.findByExternalIds(ExternalIds(tmdb = 603), MediaKind.EPISODE, titles = listOf("The Matrix")))
        assertEquals(emptyList(), server.requests)
    }

    @Test
    fun aFailedTitleSearchFailsTheLookup() = runTest {
        val server = testServer { FakeResponse(500, "boom") }

        assertFailsWith<MediaServerHttpException> {
            lookup(server.core()).findByExternalIds(ExternalIds(tmdb = 603), MediaKind.MOVIE, titles = listOf("The Matrix"))
        }
    }

    // findByExternalIdsAlone.

    /** A library of [rows], newest first, that ignores a provider id asked for, as Jellyfin does, and serves pages and `Ids`. */
    private fun library(request: RecordedRequest, rows: List<String>): FakeResponse {
        request.query["Ids"]?.split(",")?.let { ids -> return items(*rows.filter { row -> ids.any { """"Id":"$it"""" in row } }.toTypedArray()) }
        val start = request.query.getValue("StartIndex").toInt()
        return items(*rows.drop(start).take(request.query.getValue("Limit").toInt()).toTypedArray())
    }

    @Test
    fun `without a title the librarys own ids find the copies though the server ignores the ids asked for`() = runTest {
        val rows = listOf(movie("other", 1), movie("movie-4k", 603), movie("movie-hd", 603), """{"Id":"bare","Type":"Movie","Name":"Bare"}""")
        val server = testServer { library(it, rows) }

        val matches = lookup(server.core(), mapOf("movie-hd" to ("library-hd" to "Movies")))
            .findByExternalIdsAlone(ExternalIds(imdb = "tt0133093", tmdb = 603), MediaKind.MOVIE)!!

        assertEquals(listOf("movie-4k" to null, "movie-hd" to "Movies"), matches.map { it.id to it.libraryTitle })
        val read = server.requests.first().query
        assertEquals("Movie", read["IncludeItemTypes"])
        assertEquals("imdb.tt0133093,tmdb.603", read["AnyProviderIdEquals"])
        assertEquals("ProviderIds", read["Fields"])
        for (off in listOf("EnableImages", "EnableUserData", "EnableTotalRecordCount")) assertEquals("false", read[off], off)
    }

    @Test
    fun `without a title a match on the second page is found and no later page is read`() = runTest {
        val rows = List(2500) { movie("movie-$it", it) }
        val server = testServer { library(it, rows) }

        val matches = lookup(server.core()).findByExternalIdsAlone(ExternalIds(tmdb = 1700), MediaKind.MOVIE)!!

        assertEquals("movie-1700", matches.single().id)
        assertEquals(listOf("0", "1000", null), server.requests.map { it.query["StartIndex"] })
    }

    @Test
    fun `without a title one no row has is not found once the library is read`() = runTest {
        val rows = List(1000) { series("series-$it", it) }
        val server = testServer { library(it, rows) }

        assertEquals(emptyList(), lookup(server.core()).findByExternalIdsAlone(ExternalIds(tmdb = 5000), MediaKind.SHOW))
        assertEquals(listOf("0", "1000"), server.requests.map { it.query["StartIndex"] })
    }

    @Test
    fun `without a title it cannot run on no catalog id or another kind`() = runTest {
        val server = testServer()
        val lookup = lookup(server.core())

        assertNull(lookup.findByExternalIdsAlone(ExternalIds(), MediaKind.MOVIE))
        assertNull(lookup.findByExternalIdsAlone(ExternalIds(tmdb = 603), MediaKind.EPISODE))
        assertEquals(emptyList(), server.requests)
    }

    // fetchExternalIds.

    @Test
    fun itemsAreReadInOneIdsReadOfTheirProviderIdsAlone() = runTest {
        val server = testServer { items(movie("item-2", 2), """{"Id":"item-3","Type":"Movie","Name":"Bare"}""") }

        val ids = lookup(server.core()).fetchExternalIds(listOf("item-2", "item-3", "item-gone"))

        assertEquals(ExternalIds(tmdb = 2), ids["item-2"])
        assertFalse(ids.getValue("item-3").hasAny)
        assertFalse("item-gone" in ids, "an item the server leaves out has no ids")
        val request = server.requests.single()
        assertEquals("/Items", request.path)
        assertEquals("item-2,item-3,item-gone", request.query["Ids"])
        assertEquals("ProviderIds", request.query["Fields"])
        assertEquals("false", request.query["EnableImages"])
        assertEquals("false", request.query["EnableUserData"])
    }

    @Test
    fun aFailedIdsReadFailsTheExternalIds() = runTest {
        val server = testServer { FakeResponse(500, "boom") }

        val error = assertFailsWith<MediaServerHttpException> { lookup(server.core()).fetchExternalIds(listOf("item-1")) }

        assertTrue(error.statusCode == 500)
    }
}
