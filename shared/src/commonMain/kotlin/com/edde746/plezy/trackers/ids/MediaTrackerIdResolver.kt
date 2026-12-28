package com.edde746.plezy.trackers.ids

import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.log.Log
import com.edde746.plezy.model.ExternalIds
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.servers.KeyedLoads
import dev.edde746.trackers.AnimeIds
import dev.edde746.trackers.RatingKind
import dev.edde746.trackers.RatingTarget
import com.edde746.plezy.trackers.ResolvedIds
import com.edde746.plezy.trackers.TrackerIdResolver
import com.edde746.plezy.trackers.TrackerIdResolverFactory
import com.edde746.plezy.trackers.toTrackerIds
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** The resolvers of the app's media servers, all over [mappings]. */
internal fun mediaTrackerIdResolvers(mappings: AnimeMappings): TrackerIdResolverFactory =
    TrackerIdResolverFactory { backend, needsAnimeIds -> MediaTrackerIdResolver(backend, needsAnimeIds, mappings, mappings) }

/**
 * Resolves one media server's items to tracker ids: the server's external ids (an episode's are its show's, which is
 * what the mapping datasets know), and, while [needsAnimeIds] says a tracker wants them, the anime-list ids of the
 * Fribb row they map to, with the progress the anime list entry should show.
 *
 * Fribb maps show-level ids, so a split-cour show has several rows; Anime-Lists' episode mappings name the AniDB
 * entry an aired episode belongs to, and Fribb's seasons the rest. A HAMA-matched Plex library supplies an AniDB id
 * alone: Fribb's own key, so it names its row outright, but only where HAMA's plain `anidb` mode numbers the entry
 * (season 1, or no season); a later season means the library is numbered by TVDB and the catalog ids decide.
 *
 * Answers (`null` too) are cached per movie, per aired episode (`{showId}#s{season}#e{episode}`: same-season split
 * cours map different episodes to different entries) and per rating target, and the server's external ids per item,
 * until [clearCache]. Anime progress is read anew each time.
 */
internal class MediaTrackerIdResolver(
    private val backend: MediaBackend,
    private val needsAnimeIds: () -> Boolean,
    private val fribb: FribbLookup,
    private val animeLists: AnimeListsLookup,
    private val animeProgress: AnimeEpisodeProgressLookup = AnimeEpisodeProgressResolver(backend),
) : TrackerIdResolver {
    /** By key and whether anime ids were wanted: a tracker connected later may want them. */
    private val cache = MutableStateFlow<Map<Pair<String, Boolean>, Resolution?>>(emptyMap())
    private val externalIdLoads = KeyedLoads<String, ExternalIds>(memoize = true)

    /** What the ids say about an item before its anime progress is read. */
    private class Resolution(
        val ids: ExternalIds,
        val anime: AnimeIds?,
        val scope: AnimeProgressScope? = null,
        val match: AnimeEpisodeMatch? = null,
        /** Named by the server's AniDB id alone, the mapping having no row for it yet: looked up again next time. */
        val unmapped: Boolean = false,
        /** The mapping couldn't be loaded, so its anime ids are unknown: looked up again next time. */
        val mappingsMissing: Boolean = false,
    )

    override var lastLackedAnimeMappings: Boolean = false
        private set

    override suspend fun resolveForMovie(movie: MediaItem): ResolvedIds? {
        val resolution = cached(movie.id) { build(externalIds(movie.id), season = null, episode = null, isMovie = true) }
        return resolution?.let { ResolvedIds(it.ids, it.anime) }
    }

    override suspend fun resolveForEpisode(episode: MediaItem, includeCurrentEpisode: Boolean, readProgress: Boolean): ResolvedIds? =
        resolveEpisode(episode, includeAnimeProgress = readProgress, includeCurrentEpisode = includeCurrentEpisode)

    override suspend fun animeProgress(episodes: List<MediaItem>, watched: Boolean): Int? {
        val scoped = episodes.mapNotNull { episode -> episodeResolution(episode)?.takeIf { it.scope != null }?.let { episode to it } }
        if (!watched) {
            return scoped.minWithOrNull(compareBy({ (episode, r) -> r.match?.anidbEpisode ?: episode.parentIndex }, { (episode, _) -> episode.index }))
                ?.let { (episode, r) -> animeProgress.position(episode, r.scope!!, r.match) }
        }
        // The mapped and show scopes read the whole show, whichever episode asks; the season scope one season.
        return scoped.sortedByDescending { (_, r) -> r.match?.anidbEpisode ?: 0 }.distinctBy { (episode, r) -> r.scope to episode.parentIndex.takeIf { r.scope == AnimeProgressScope.SEASON } }
            .mapNotNull { (episode, r) -> progress(episode, r, includeCurrentEpisode = false) }
            .maxOrNull()
    }

    override suspend fun episodeIds(episodes: List<MediaItem>): Map<String, ExternalIds> {
        if (episodes.isEmpty()) return emptyMap()
        val read = try {
            backend.fetchExternalIds(episodes.map { it.id })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The episodes still go by their numbers.
            Log.d(TAG, e) { "episode ids not read" }
            return emptyMap()
        }
        return read.filterValues { it.hasCatalogIds }
    }

    override suspend fun resolveForRating(item: MediaItem): RatingTarget? = when (item.kind) {
        MediaKind.MOVIE -> resolveForMovie(item)?.let { RatingTarget(RatingKind.MOVIE, it.ids.toTrackerIds(), it.anime) }
        MediaKind.SHOW -> showRating(item.id, season = null)?.let { RatingTarget(RatingKind.SHOW, it.ids.toTrackerIds(), it.anime) }
        MediaKind.SEASON -> {
            val showId = item.parentId?.takeIf { it.isNotEmpty() }
            val season = item.index ?: item.parentIndex
            if (showId == null || season == null) {
                null
            } else {
                showRating(showId, season)?.let { RatingTarget(RatingKind.SEASON, it.ids.toTrackerIds(), it.anime, season = season) }
            }
        }
        MediaKind.EPISODE -> {
            val season = item.parentIndex
            val number = item.index
            if (season == null || number == null) {
                null
            } else {
                resolveEpisode(item, includeAnimeProgress = false, includeCurrentEpisode = true)
                    ?.let { RatingTarget(RatingKind.EPISODE, it.ids.toTrackerIds(), it.anime, season = season, episode = number) }
            }
        }
        else -> null
    }

    override fun clearCache() {
        cache.value = emptyMap()
        externalIdLoads.clear()
        animeProgress.clearCache()
    }

    private suspend fun resolveEpisode(episode: MediaItem, includeAnimeProgress: Boolean, includeCurrentEpisode: Boolean): ResolvedIds? {
        val resolution = episodeResolution(episode) ?: return null
        val progress = if (includeAnimeProgress) progress(episode, resolution, includeCurrentEpisode) else null
        return ResolvedIds(resolution.ids, resolution.anime, season = episode.parentIndex, episode = episode.index, animeProgress = progress)
    }

    private suspend fun episodeResolution(episode: MediaItem): Resolution? {
        val showId = episode.grandparentId?.takeIf { it.isNotEmpty() } ?: return null
        val season = episode.parentIndex
        val number = episode.index
        val key = if (season != null && number != null) "$showId#s$season#e$number" else showId
        return cached(key) { build(externalIds(showId), season, number, isMovie = false) }
    }

    private suspend fun progress(episode: MediaItem, resolution: Resolution, includeCurrentEpisode: Boolean): Int? {
        val scope = resolution.scope ?: return null
        val match = resolution.match
        return animeProgress.resolve(
            episode,
            scope,
            animeMatch = match,
            episodeMatcher = match?.let { { other: MediaItem -> episodeMatch(resolution.ids, other.parentIndex, other.index) } },
            includeCurrentEpisode = includeCurrentEpisode,
        )
    }

    /** The cached resolution of [key], else [build]'s, cached (`null` too) unless it lacked the mappings it wanted. */
    private suspend fun cached(key: String, build: suspend () -> Resolution?): Resolution? {
        val slot = key to needsAnimeIds()
        val known = cache.value
        val resolution = if (slot in known) {
            known[slot]
        } else {
            build().also { built ->
                if (built?.mappingsMissing != true && built?.unmapped != true) cache.update { it + (slot to built) }
            }
        }
        lastLackedAnimeMappings = resolution?.mappingsMissing == true
        return resolution
    }

    private suspend fun externalIds(itemId: String): ExternalIds = externalIdLoads.run(itemId) { backend.fetchExternalIds(itemId) }

    private suspend fun build(ids: ExternalIds, season: Int?, episode: Int?, isMovie: Boolean): Resolution? {
        if (!ids.hasAny) return null
        // An AniDB-only item has no other name a tracker takes: Simkl's own entry is in the mapping too.
        if (!needsAnimeIds() && ids.hasCatalogIds) return withoutAnimeIds(ids)
        val anidb = usableAnidb(ids, if (isMovie) null else season)
        val rows = fribb.lookup(isMovie, anidb, ids.tvdb, ids.tmdb, ids.imdb) ?: return withoutMappings(ids, anidb)
        val match = if (isMovie || season == null || episode == null) null else episodeMatch(ids, season, episode)
        // An AniDB special (season 0 on AniDB) sits beside its entry's regular episodes: written as progress, its
        // number would rewind or complete the series. Trackers that take the episode by its external ids still do.
        if (match != null && match.anidbSeason == 0) return withoutAnimeIds(ids)
        val row = if (isMovie) movieRow(rows) else showRow(rows, season, anidb, match)
        if (row?.animeIds?.isEmpty != false && !ids.hasCatalogIds) return nativeAnidb(ids, anidb)
        return Resolution(ids, row?.animeIds, progressScope(row, rows, season, isMovie, match), match)
    }

    /**
     * An AniDB-only item the mapping names no list entry for: Simkl takes the
     * [anidb] id itself. `null` when that id doesn't describe what plays ([usableAnidb]).
     */
    private fun nativeAnidb(ids: ExternalIds, anidb: Int?): Resolution? =
        anidb?.let { Resolution(ids, AnimeIds(anidb = it), unmapped = true) }

    /**
     * The ids while the mapping couldn't be loaded: no anime list entry, Simkl's [anidb] for an AniDB-only item
     * ([nativeAnidb]). Nothing more is looked up, which would load the mapping anew and mix its answer with this one's.
     */
    private fun withoutMappings(ids: ExternalIds, anidb: Int?): Resolution? = when {
        ids.hasCatalogIds -> Resolution(ids, anime = null, mappingsMissing = true)
        else -> anidb?.let { Resolution(ids, AnimeIds(anidb = it), unmapped = true, mappingsMissing = true) }
    }

    /**
     * The ids without anime ids: for trackers that never use them, and an episode no anime entry counts. `null` for an
     * AniDB-only item: no tracker without anime ids can address an AniDB id.
     */
    private fun withoutAnimeIds(ids: ExternalIds): Resolution? = if (ids.hasCatalogIds) Resolution(ids, anime = null) else null

    /** The AniDB id when it describes what plays: HAMA's plain `anidb` mode numbers its entry as season 1. */
    private fun usableAnidb(ids: ExternalIds, season: Int?): Int? = ids.anidb?.takeIf { season == null || season == 1 }

    private suspend fun showRating(showId: String, season: Int?): Resolution? {
        if (showId.isEmpty()) return null
        val key = if (season != null) "$showId#rating-s$season" else "$showId#rating"
        return cached(key) {
            val ids = externalIds(showId)
            when {
                !ids.hasAny -> null
                !needsAnimeIds() && ids.hasCatalogIds -> withoutAnimeIds(ids)
                else -> {
                    val anidb = usableAnidb(ids, season)
                    val rows = fribb.lookup(false, anidb, ids.tvdb, ids.tmdb, ids.imdb) ?: return@cached withoutMappings(ids, anidb)
                    val entries = if (season == null) animeIdsForShow(ids) else animeIdsForSeason(ids, season)
                    // One Anime-Lists entry names the row; several are ambiguous; none leaves it to Fribb's seasons.
                    val row = when (entries.size) {
                        1 -> rows.firstOrNull { it.anidb == entries.single() }
                        0 -> showRow(rows, season, anidb, match = null)
                        else -> null
                    }
                    if (row?.animeIds?.isEmpty != false && !ids.hasCatalogIds) nativeAnidb(ids, anidb) else Resolution(ids, row?.animeIds)
                }
            }
        }
    }

    private fun movieRow(rows: List<FribbRow>): FribbRow? =
        // The lookup searched film ids only; some rows are untyped and TMDB lists some OVAs and specials as films.
        rows.firstOrNull { it.isMovie } ?: rows.firstOrNull()

    /**
     * The show row for [season]: the matched episode's entry; else the usable AniDB id's; else the row Fribb maps to
     * [season]. A row mapped to a season describes that season alone, so a season Fribb hasn't mapped yet (a new cour)
     * never lands on another one, which would rewrite a finished entry as a rewatch; a row without a season covers the
     * show in absolute numbering and still applies, but never to specials. Among those, a regular series first, then
     * any but a film.
     */
    private fun showRow(rows: List<FribbRow>, season: Int?, anidb: Int?, match: AnimeEpisodeMatch?): FribbRow? {
        if (rows.isEmpty()) return null
        if (match != null) return rows.firstOrNull { it.anidb == match.anidbId }
        if (anidb != null) rows.firstOrNull { it.anidb == anidb }?.let { return it }
        var candidates = rows
        if (season != null) {
            val mapped = rows.filter { it.tvdbSeason == season || it.tmdbSeason == season }
            (mapped.firstOrNull { it.isRegularSeries } ?: mapped.firstOrNull())?.let { return it }
            if (season <= 0) return null
            candidates = rows.filter { !it.hasSeasonMapping }
            if (candidates.isEmpty()) return null
        }
        return candidates.firstOrNull { it.isRegularSeries } ?: candidates.firstOrNull { !it.isMovie } ?: candidates.first()
    }

    /**
     * Where the selected [row]'s progress comes from: the matched episode's own entry ([AnimeProgressScope.MAPPED]),
     * the exact season a regular row maps ([AnimeProgressScope.SEASON]), or the whole show when it is the show's only
     * regular row ([AnimeProgressScope.SHOW]); otherwise none, and the local episode number stands in.
     */
    private fun progressScope(row: FribbRow?, rows: List<FribbRow>, season: Int?, isMovie: Boolean, match: AnimeEpisodeMatch?): AnimeProgressScope? {
        if (isMovie || season == null || season <= 0 || row == null) return null
        if (match != null && row.anidb == match.anidbId) return AnimeProgressScope.MAPPED
        if (row.hasSeasonMapping) {
            val exact = row.tvdbSeason == season || row.tmdbSeason == season
            return AnimeProgressScope.SEASON.takeIf { exact && row.isRegularSeries }
        }
        return AnimeProgressScope.SHOW.takeIf { rows.filter { it.isRegularSeries }.singleOrNull() == row }
    }

    /** The Anime-Lists match of an aired episode; `null` when there is none or the dataset failed. */
    private suspend fun episodeMatch(ids: ExternalIds, season: Int?, episode: Int?): AnimeEpisodeMatch? {
        if (season == null || episode == null) return null
        return lenient(null) { animeLists.lookupEpisode(ids.tvdb, ids.tmdb, season, episode) }
    }

    private suspend fun animeIdsForShow(ids: ExternalIds): Set<Int> = lenient(emptySet()) { animeLists.animeIdsForShow(ids.tvdb, ids.tmdb) }

    private suspend fun animeIdsForSeason(ids: ExternalIds, season: Int): Set<Int> =
        lenient(emptySet()) { animeLists.animeIdsForSeason(ids.tvdb, ids.tmdb, season) }

    /** An Anime-Lists answer, or [fallback] when the dataset failed: Fribb's rows still name an entry without it. */
    private suspend fun <T> lenient(fallback: T, lookup: suspend () -> T): T = try {
        lookup()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.d(TAG, e) { "anime ids: the Anime-Lists lookup failed" }
        fallback
    }

    private companion object {
        const val TAG = "trackers"
    }
}
