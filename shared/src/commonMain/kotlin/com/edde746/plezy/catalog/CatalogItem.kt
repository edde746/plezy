package com.edde746.plezy.catalog

import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.ExternalSeasonRef
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.MediaRatingSource
import kotlin.time.Instant

/** External catalog providers that can back the Explore tab. [id] is the persisted name. */
enum class CatalogSourceId(override val id: String, val displayName: String) : CatalogWireEnum {
    PLEX("plex", "Plex"),
    TRAKT("trakt", "Trakt"),
    MAL("mal", "MyAnimeList"),
    ANILIST("anilist", "AniList"),
    SIMKL("simkl", "Simkl"),
    SEERR("seerr", "Seerr"),
    MDBLIST("mdblist", "MDBList"),
    ;

    companion object {
        /** The order connected sources are listed in. */
        val listingOrder: List<CatalogSourceId> = listOf(TRAKT, MAL, ANILIST, SIMKL, MDBLIST, PLEX, SEERR)
    }
}

/** Airing/production status normalized across providers; null when unknown or uninteresting (released movies). */
enum class CatalogAirStatus {
    AIRING,
    ENDED,
    CANCELED,
    UPCOMING,
}

/**
 * A movie or show from an external catalog provider. Not a library item: it has no server and is matched back to the
 * user's libraries on demand.
 */
data class CatalogItem(
    val source: CatalogSourceId,
    /** [MediaKind.MOVIE] or [MediaKind.SHOW]. */
    val kind: MediaKind,
    val title: String,
    val ids: CatalogItemIds,
    /**
     * Other titles the entry is known by (MAL `alternative_titles`, AniList romaji/native/synonyms). They widen the
     * reverse library lookup; candidates are still verified by exact external id.
     */
    val altTitles: List<String> = emptyList(),
    /** Season of the parent series this entry maps to (Fribb `season`); null for whole-series entries. */
    val season: ExternalSeasonRef? = null,
    val year: Int? = null,
    val overview: String? = null,
    val runtimeMinutes: Int? = null,
    /** Provider community rating, 0–10. */
    val rating: Double? = null,
    /** How many users [rating] is based on. */
    val votes: Int? = null,
    val genres: List<String>? = null,
    val certification: String? = null,
    val trailerUrl: String? = null,
    val airStatus: CatalogAirStatus? = null,
    /** Aired (Trakt) or total (MAL) episodes; shows only. */
    val episodeCount: Int? = null,
    /** TV network (Trakt) or animation studio (MAL). */
    val network: String? = null,
    /** Absolute https URLs on the provider's CDN; the default asset for every surface. */
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    /** Width-keyed alternates of [posterUrl]/[backdropUrl], keyed by real pixel width; see [posterFor]. */
    val posterVariants: Map<Int, String>? = null,
    val backdropVariants: Map<Int, String>? = null,
    /** Transparent title treatment (Trakt `images.logo`). */
    val logoUrl: String? = null,
    /** Wide banner art (Plex `banner`), distinct from the 16:9 backdrop. */
    val bannerUrl: String? = null,
    /** Dominant cover colour as `#rrggbb` (AniList `coverImage.color`). */
    val accentColor: String? = null,
    /** Scores beyond [rating], each attributed. */
    val ratings: List<MediaRatingSource>? = null,
    /** Leaderboard positions; several windows at once. */
    val ranks: List<CatalogRank>? = null,
    val audience: CatalogAudience? = null,
    /** Recurring weekly slot; never render it as a next-episode date. */
    val broadcast: CatalogBroadcast? = null,
    val nextEpisode: CatalogNextEpisode? = null,
    /** What the user's own servers have, and what has been requested (Seerr). */
    val serverState: CatalogServerState? = null,
    /** Exact premiere/release date; [year] stays the coarse fallback. */
    val releaseDate: Instant? = null,
    /** Home-media release (Simkl `released_dvd`). */
    val physicalReleaseDate: Instant? = null,
    /** Final air date of an ended show. */
    val endDate: Instant? = null,
    /** When the user added it to the list this item came from. */
    val addedAt: Instant? = null,
    /** The user's own score, 0–10. */
    val userRating: Double? = null,
    /** Native-language or production title when it differs from [title]. */
    val originalTitle: String? = null,
    val tagline: String? = null,
    /** Calendar broadcast window ("Fall 2025"); unrelated to [season]. */
    val broadcastSeason: CatalogSeasonInfo? = null,
    val format: CatalogFormat? = null,
    val sourceMaterial: CatalogSourceMaterial? = null,
    /** Production studios; [network] stays the broadcast network. */
    val studios: List<String>? = null,
    /** ISO 3166-1 alpha-2 codes. */
    val countries: List<String>? = null,
    /** ISO 639-1 codes; the first is the original language. */
    val languages: List<String>? = null,
    val credits: List<CatalogCredit>? = null,
    val tags: List<CatalogTag>? = null,
    val links: List<CatalogLink>? = null,
    /** Episodes announced but not yet broadcast (Simkl `not_aired_episodes_count`). */
    val unairedEpisodeCount: Int? = null,
    /** Who recommended this title and why; the provenance is the point, so people, not a count. */
    val recommenders: List<CatalogRecommender>? = null,
    /** Age-appropriateness prose beyond [certification] (Plex Common Sense). */
    val contentAdvisory: String? = null,
    /** Production budget and box-office revenue in USD. */
    val budget: Long? = null,
    val revenue: Long? = null,
    /** Provider-flagged adult content (MAL `nsfw`, TMDB `adult`). */
    val isAdult: Boolean? = null,
    /** Users who recommended this item from another item; set only on related/recommendation results. */
    val recommendationCount: Int? = null,
    /** Share of users who recommended this item from another item, 0–1; independent of [recommendationCount]. */
    val recommendationPercent: Double? = null,
    /** Production/background prose (MAL `background`), distinct from [overview]. */
    val background: String? = null,
    /** Cast carried on the row item itself (AniList); null means not known yet, not no cast. */
    val cast: List<CatalogCastMember>? = null,
) {
    /** Kind-namespaced identity for caches and dedupe: `<kind>/<canonicalKey>`. */
    val identityKey: String get() = ids.identityKeyFor(kind)

    /** Identity for anything season-specific: `<kind>/<entryKey>`. */
    val entryIdentityKey: String get() = "${kind.id}/${ids.entryKey}"

    /** The narrowest poster at least [targetPx] wide; see [variantFor]. */
    fun posterFor(targetPx: Int): String? = variantFor(posterUrl, posterVariants, targetPx)

    /** The narrowest backdrop at least [targetPx] wide; see [variantFor]. */
    fun backdropFor(targetPx: Int): String? = variantFor(backdropUrl, backdropVariants, targetPx)

    /**
     * This row item enriched by a [detail] payload for the same title. Detail wins for descriptive content; the row
     * wins only for values that exist because of the row it came from (rank, recommendation provenance and counts,
     * when the user listed it, their own score). Ids merge per key, audience counters union, and detail aliases come
     * first without losing the row's.
     */
    fun enrichedWith(detail: CatalogItem): CatalogItem = copy(
        title = detail.title.ifEmpty { title },
        ids = ids.mergedWith(detail.ids),
        altTitles = when {
            detail.altTitles.isEmpty() -> altTitles
            altTitles.isEmpty() -> detail.altTitles
            else -> (detail.altTitles + altTitles).distinct()
        },
        season = detail.season ?: season,
        year = detail.year ?: year,
        overview = detail.overview ?: overview,
        runtimeMinutes = detail.runtimeMinutes ?: runtimeMinutes,
        rating = detail.rating ?: rating,
        votes = detail.votes ?: votes,
        genres = detail.genres ?: genres,
        certification = detail.certification ?: certification,
        trailerUrl = detail.trailerUrl ?: trailerUrl,
        airStatus = detail.airStatus ?: airStatus,
        episodeCount = detail.episodeCount ?: episodeCount,
        network = detail.network ?: network,
        posterUrl = detail.posterUrl ?: posterUrl,
        backdropUrl = detail.backdropUrl ?: backdropUrl,
        posterVariants = detail.posterVariants ?: posterVariants,
        backdropVariants = detail.backdropVariants ?: backdropVariants,
        logoUrl = detail.logoUrl ?: logoUrl,
        bannerUrl = detail.bannerUrl ?: bannerUrl,
        accentColor = detail.accentColor ?: accentColor,
        ratings = detail.ratings ?: ratings,
        ranks = ranks ?: detail.ranks,
        audience = audience?.mergedWith(detail.audience ?: CatalogAudience()) ?: detail.audience,
        broadcast = detail.broadcast ?: broadcast,
        nextEpisode = detail.nextEpisode ?: nextEpisode,
        serverState = detail.serverState ?: serverState,
        releaseDate = detail.releaseDate ?: releaseDate,
        physicalReleaseDate = detail.physicalReleaseDate ?: physicalReleaseDate,
        endDate = detail.endDate ?: endDate,
        addedAt = addedAt ?: detail.addedAt,
        userRating = userRating ?: detail.userRating,
        originalTitle = detail.originalTitle ?: originalTitle,
        tagline = detail.tagline ?: tagline,
        broadcastSeason = detail.broadcastSeason ?: broadcastSeason,
        format = detail.format ?: format,
        sourceMaterial = detail.sourceMaterial ?: sourceMaterial,
        studios = detail.studios ?: studios,
        countries = detail.countries ?: countries,
        languages = detail.languages ?: languages,
        credits = detail.credits ?: credits,
        tags = detail.tags ?: tags,
        links = detail.links ?: links,
        unairedEpisodeCount = detail.unairedEpisodeCount ?: unairedEpisodeCount,
        recommenders = recommenders ?: detail.recommenders,
        contentAdvisory = detail.contentAdvisory ?: contentAdvisory,
        budget = detail.budget ?: budget,
        revenue = detail.revenue ?: revenue,
        isAdult = detail.isAdult ?: isAdult,
        recommendationCount = recommendationCount ?: detail.recommendationCount,
        recommendationPercent = recommendationPercent ?: detail.recommendationPercent,
        background = detail.background ?: background,
        cast = detail.cast ?: cast,
    )

    /**
     * A rendering-only [MediaItem] so catalog items flow through the shelf/grid/card stack: id
     * `catalog:<source>:<entryIdentityKey>` (seasons of one series stay apart), no server, and this item as its
     * [MediaItem.catalogItem]. Never persist it or hand it to server-backed paths; [backend] is an arbitrary tag. Poster
     * and backdrop are absolute URLs.
     */
    fun toMediaItem(): MediaItem = MediaItem(
        id = "catalog:${source.id}:$entryIdentityKey",
        backend = BackendKind.PLEX,
        kind = kind,
        title = title,
        summary = overview,
        year = year,
        contentRating = certification,
        durationMs = runtimeMinutes?.let { it * 60_000L },
        addedAt = addedAt?.epochSeconds,
        rating = rating,
        ratings = ratings,
        genres = genres,
        thumbPath = posterUrl,
        artPath = backdropUrl,
        catalogItem = this,
    )
}

/** These items as [CatalogItem.toMediaItem]s, an entry a provider lists twice (or two pages overlap on) shown once. */
fun List<CatalogItem>.toMediaItems(): List<MediaItem> = distinctBy { it.source to it.entryIdentityKey }.map { it.toMediaItem() }

/**
 * The narrowest variant at least [targetPx] wide. When none is wide enough the default asset wins (the provider's
 * canonical, usually largest rendition; upscaling a too-small image looks worse), then the widest variant.
 */
private fun variantFor(fallback: String?, variants: Map<Int, String>?, targetPx: Int): String? {
    if (variants.isNullOrEmpty()) return fallback
    val best = variants.keys.filter { it >= targetPx }.minOrNull()
        ?: return fallback ?: variants.getValue(variants.keys.max())
    return variants.getValue(best)
}
