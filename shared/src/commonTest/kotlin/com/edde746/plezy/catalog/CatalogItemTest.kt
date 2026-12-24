package com.edde746.plezy.catalog

import com.edde746.plezy.model.ExternalSeasonRef
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.MediaRatingSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CatalogItemTest {
    private val allIds = CatalogItemIds(
        plex = "plex-4",
        trakt = 8,
        slug = "title",
        mal = 5,
        anilist = 6,
        simkl = 7,
        imdb = "tt123",
        tmdb = 2,
        tvdb = 3,
    )

    private val item = CatalogItem(
        source = CatalogSourceId.ANILIST,
        kind = MediaKind.SHOW,
        title = "You and I Are Polar Opposites Season 2",
        altTitles = listOf("Seihantai na Kimi to Boku 2nd Season", "\u6b63\u53cd\u5bfe\u306a\u541b\u3068\u50d5 \u7b2c2\u671f"),
        season = ExternalSeasonRef(tvdb = 2, tmdb = 1),
        year = 2026,
        ids = CatalogItemIds(anilist = 210031, mal = 63832, tvdb = 457078),
    )

    @Test
    fun canonicalAndMembershipKeysAreOrderedDeterministically() {
        assertEquals("imdb:tt123", allIds.canonicalKey)
        assertEquals(
            listOf("imdb:tt123", "tmdb:2", "tvdb:3", "mal:5", "anilist:6", "simkl:7", "plex:plex-4", "trakt:8", "slug:title"),
            allIds.allKeys,
        )
        assertEquals("mal:5", CatalogItemIds(mal = 5, anilist = 6, simkl = 7).canonicalKey)
        assertEquals("anilist:6", CatalogItemIds(anilist = 6, simkl = 7).canonicalKey)
        assertEquals("simkl:7", CatalogItemIds(simkl = 7, trakt = 8).canonicalKey)
        assertEquals("plex:plex-4", CatalogItemIds(plex = "plex-4", trakt = 8).canonicalKey)
    }

    @Test
    fun entryKeyIdentifiesTheEntryNotTheSeriesItSharesWithItsSeasons() {
        // Every season of one show carries the same series ids, so the canonical key collides across seasons.
        val s1 = CatalogItemIds(mal = 39535, imdb = "tt13293588", tmdb = 94664, tvdb = 371310)
        val s2 = CatalogItemIds(mal = 51179, imdb = "tt13293588", tmdb = 94664, tvdb = 371310)

        assertEquals(s1.canonicalKey, s2.canonicalKey)
        assertEquals("mal:39535", s1.entryKey)
        assertEquals("mal:51179", s2.entryKey)
        assertEquals("anilist:6", CatalogItemIds(anilist = 6, imdb = "tt1").entryKey)
        // Falls back to the series id when the entry has no provider-native id.
        assertEquals("imdb:tt1", CatalogItemIds(imdb = "tt1").entryKey)
    }

    @Test
    fun seasonsSharingSeriesIdsRenderAsDistinctItemsAndARepeatedEntryOnce() {
        val series = CatalogItemIds(imdb = "tt2560140", tvdb = 267440)
        val s1 = CatalogItem(CatalogSourceId.MAL, MediaKind.SHOW, "Season 1", ids = series.copy(mal = 16498))
        val s2 = CatalogItem(CatalogSourceId.MAL, MediaKind.SHOW, "Season 2", ids = series.copy(mal = 25777))

        val rendered = listOf(s1, s2, s1).toMediaItems()

        assertEquals(listOf("catalog:mal:show/mal:16498", "catalog:mal:show/mal:25777"), rendered.map { it.id })
    }

    @Test
    fun aStandInHasNoServerAndCarriesItsEntry() {
        val rendered = item.toMediaItem()

        assertEquals("catalog:anilist:show/mal:63832", rendered.id)
        assertNull(rendered.serverId)
        assertEquals(item, rendered.catalogItem)
    }

    @Test
    fun carriesEveryAttributedRatingOntoTheSynthesizedMediaItem() {
        val rated = CatalogItem(
            source = CatalogSourceId.SIMKL,
            kind = MediaKind.MOVIE,
            title = "Rated",
            ids = CatalogItemIds(tmdb = 603),
            rating = 8.1,
            ratings = listOf(MediaRatingSource("simkl", 8.1, 11), MediaRatingSource("imdb", 7.9, 12)),
        )

        val rendered = rated.toMediaItem()

        assertEquals(8.1, rendered.rating)
        assertEquals(listOf("simkl", "imdb"), rendered.ratings?.map { it.source })
        assertEquals(12, rendered.ratings?.last()?.votes)
    }

    @Test
    fun enrichedWithUnionsAudienceCountersInsteadOfReplacingThem() {
        // A Simkl trending row supplies windowed viewers and planning; its detail body only a drop rate.
        val row = CatalogItem(
            source = CatalogSourceId.SIMKL,
            kind = MediaKind.SHOW,
            title = "House of the Dragon",
            ids = CatalogItemIds(simkl = 1197910),
            audience = CatalogAudience(viewers = 7603, viewersPeriod = CatalogAudiencePeriod.WEEK, planning = 8422),
        )
        val detail = row.copy(audience = CatalogAudience(dropRate = 0.031))

        val merged = row.enrichedWith(detail).audience!!
        assertEquals(7603, merged.viewers)
        assertEquals(CatalogAudiencePeriod.WEEK, merged.viewersPeriod)
        assertEquals(8422, merged.planning)
        assertEquals(0.031, merged.dropRate)
    }

    @Test
    fun enrichedWithLetsDetailReplaceARowValueAndMergesIdsPerKey() {
        val row = CatalogItem(
            source = CatalogSourceId.SEERR,
            kind = MediaKind.MOVIE,
            title = "The Matrix",
            ids = CatalogItemIds(imdb = "tt0133093"),
            ranks = listOf(CatalogRank(rank = 3, scope = CatalogRankScope.TRENDING, allTime = false)),
        )
        val detail = CatalogItem(
            source = CatalogSourceId.SEERR,
            kind = MediaKind.MOVIE,
            title = "The Matrix",
            overview = "A full synopsis the row never carried.",
            ids = CatalogItemIds(tmdb = 603),
        )

        val merged = row.enrichedWith(detail)
        assertEquals("A full synopsis the row never carried.", merged.overview)
        assertEquals("tt0133093", merged.ids.imdb, "row-only id must survive")
        assertEquals(603, merged.ids.tmdb, "detail id must be adopted")
        assertEquals(3, merged.ranks?.single()?.rank, "a rank is row context a detail body cannot know")
    }

    @Test
    fun posterVariantPicksTheNarrowestThatCoversTheTarget() {
        val poster = item.copy(posterUrl = "default", posterVariants = mapOf(342 to "w342", 500 to "w500"))

        assertEquals("w342", poster.posterFor(200))
        assertEquals("w500", poster.posterFor(400))
        assertEquals("default", poster.posterFor(800), "nothing wide enough: the default asset wins")
        assertEquals("w500", poster.copy(posterUrl = null).posterFor(800), "then the widest variant")
        assertEquals("default", poster.copy(posterVariants = null).posterFor(200))
    }
}
