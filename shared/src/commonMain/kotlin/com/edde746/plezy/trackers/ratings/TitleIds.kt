package com.edde746.plezy.trackers.ratings

import com.edde746.plezy.model.MediaRatingSource
import dev.edde746.trackers.AnimeIds
import dev.edde746.trackers.ExternalIds
import dev.edde746.trackers.ratings.RatingSource
import dev.edde746.trackers.ratings.RatingTitle
import dev.edde746.trackers.ratings.TitleRating

/**
 * Ids naming a title across the trackers: the public catalog ids (IMDb, TMDB, TVDB) and the trackers' own (Trakt id
 * and slug, MyAnimeList, AniList, Simkl). A catalog item carries the ones its provider knows; a library item the media
 * server's and the anime mapping's.
 */
data class TitleIds(
    val imdb: String? = null,
    val tmdb: Int? = null,
    val tvdb: Int? = null,
    val trakt: Int? = null,
    val slug: String? = null,
    val mal: Int? = null,
    val anilist: Int? = null,
    val simkl: Int? = null,
) {
    val hasAny: Boolean
        get() = imdb != null || tmdb != null || tvdb != null || trakt != null || slug != null || mal != null ||
            anilist != null || simkl != null

    /** These ids, with the ones missing taken from [other]. */
    fun mergedWith(other: TitleIds): TitleIds = TitleIds(
        imdb = imdb ?: other.imdb,
        tmdb = tmdb ?: other.tmdb,
        tvdb = tvdb ?: other.tvdb,
        trakt = trakt ?: other.trakt,
        slug = slug ?: other.slug,
        mal = mal ?: other.mal,
        anilist = anilist ?: other.anilist,
        simkl = simkl ?: other.simkl,
    )

    /** The whole title the trackers are asked about: a film when [movie], otherwise a show. */
    internal fun ratingTitle(movie: Boolean): RatingTitle = RatingTitle(
        movie = movie,
        ids = ExternalIds(imdb = imdb, tmdb = tmdb, tvdb = tvdb),
        anime = AnimeIds(mal = mal, anilist = anilist, simkl = simkl).takeUnless { it.isEmpty },
        trakt = trakt,
        traktSlug = slug,
    )

    internal companion object {
        fun of(ids: ExternalIds, anime: AnimeIds?): TitleIds =
            TitleIds(imdb = ids.imdb, tmdb = ids.tmdb, tvdb = ids.tvdb, mal = anime?.mal, anilist = anime?.anilist, simkl = anime?.simkl)
    }
}

/**
 * The score as the detail pages show it: on the 0–10 scale, under Plezy's source key (`rottenTomatoesCritic`,
 * `rottenTomatoesAudience`, `imdb`, `tmdb`, `metacritic`, `letterboxd`, `trakt`, `simkl`, `mal`, `anilist`); `null`
 * for a source Plezy doesn't show.
 */
internal fun TitleRating.toMediaRating(): MediaRatingSource? {
    val key = when (source) {
        RatingSource.ROTTEN_TOMATOES_CRITICS -> "rottenTomatoesCritic"
        RatingSource.ROTTEN_TOMATOES_AUDIENCE -> "rottenTomatoesAudience"
        RatingSource.IMDB -> "imdb"
        RatingSource.TMDB -> "tmdb"
        RatingSource.METACRITIC -> "metacritic"
        RatingSource.LETTERBOXD -> "letterboxd"
        RatingSource.TRAKT -> "trakt"
        RatingSource.SIMKL -> "simkl"
        RatingSource.MYANIMELIST -> "mal"
        RatingSource.ANILIST -> "anilist"
        else -> return null
    }
    return MediaRatingSource.fromScale(key, value, source.scale, votes)
}
