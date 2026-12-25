package com.edde746.plezy.catalog.simkl

import com.edde746.plezy.catalog.AlreadyOnListException
import com.edde746.plezy.catalog.CatalogAirStatus
import com.edde746.plezy.catalog.CatalogAudience
import com.edde746.plezy.catalog.CatalogAudiencePeriod
import com.edde746.plezy.catalog.CatalogBroadcast
import com.edde746.plezy.catalog.CatalogCredit
import com.edde746.plezy.catalog.CatalogCreditRole
import com.edde746.plezy.catalog.CatalogDetail
import com.edde746.plezy.catalog.CatalogFormat
import com.edde746.plezy.catalog.CatalogItem
import com.edde746.plezy.catalog.CatalogItemIds
import com.edde746.plezy.catalog.CatalogLink
import com.edde746.plezy.catalog.CatalogPage
import com.edde746.plezy.catalog.CatalogRank
import com.edde746.plezy.catalog.CatalogRankScope
import com.edde746.plezy.catalog.CatalogRowId
import com.edde746.plezy.catalog.CatalogSeasonInfo
import com.edde746.plezy.catalog.CatalogSeasonName
import com.edde746.plezy.catalog.CatalogSourceId
import com.edde746.plezy.catalog.CatalogWatchlistMachinery
import com.edde746.plezy.catalog.EntryInUseException
import com.edde746.plezy.catalog.WatchlistKeyPage
import com.edde746.plezy.catalog.parseCatalogInstant
import com.edde746.plezy.catalog.weekdayFor
import com.edde746.plezy.catalog.youTubeTrailerUrl
import com.edde746.plezy.model.CountryCodes
import com.edde746.plezy.model.ExternalIds
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.MediaRatingSource
import com.edde746.plezy.catalog.body
import com.edde746.plezy.catalog.objects
import com.edde746.plezy.catalog.requireFound
import com.edde746.plezy.catalog.string
import com.edde746.plezy.servers.KeyedLoads
import dev.edde746.trackers.ApiBody
import dev.edde746.trackers.SimklApiClient
import io.ktor.http.encodeURLParameter
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * [com.edde746.plezy.catalog.CatalogSource] backed by Simkl's REST API and its public discovery CDN.
 *
 * Every row is one unpaginated download, kept in memory for [ROW_CACHE_TTL] and sliced into pages here; the TTL is
 * checked on page 1 only, so paging through a row never swaps the list under the reader. The watchlist row and the
 * membership snapshot share one Plan to Watch download. Simkl takes the media server's external ids directly, so
 * library items resolve without an anime mapping.
 *
 * Simkl asks for visible attribution wherever the CDN trending data is shown; the source switcher's name and logo
 * supply it. Requests go out as the account behind [api] (the library's account client); [publicData] reads the CDN
 * ([dev.edde746.trackers.simkl.SimklProvider.publicData]).
 */
class SimklCatalogSource internal constructor(
    private val api: SimklApiClient,
    private val publicData: suspend (path: String) -> JsonElement,
    private val timeSource: TimeSource = TimeSource.Monotonic,
) : CatalogWatchlistMachinery() {

    private class CachedRow(val items: List<CatalogItem>, val loadedAt: TimeMark)

    private val lock = Mutex()
    private val rowCache = HashMap<CatalogRowId, CachedRow>()
    private val rowLoads = KeyedLoads<CatalogRowId, List<CatalogItem>>(memoize = false)
    private val animeIds = HashSet<Int>()
    private var allItemsCache: SimklAllItems? = null
    private val allItemsLoads = KeyedLoads<Unit, SimklAllItems>(memoize = false)
    private var allItemsGeneration = 0L

    override val id: CatalogSourceId get() = CatalogSourceId.SIMKL

    override val supportedRows: List<CatalogRowId> = listOf(
        CatalogRowId.WATCHLIST,
        CatalogRowId.TRENDING_MOVIES,
        CatalogRowId.TRENDING_SHOWS,
        CatalogRowId.TRENDING_ANIME,
        CatalogRowId.POPULAR_SHOWS,
        CatalogRowId.POPULAR_ANIME,
    )

    override val watchlistLogLabel: String get() = "Simkl: Plan to Watch"

    /** Simkl's Plan to Watch snapshot is one unpaginated response. */
    override val watchlistPageLimit: Int get() = 1

    override val watchlistMaxPages: Int get() = 1

    override suspend fun fetchRow(row: CatalogRowId, page: Int, limit: Int): CatalogPage {
        require(row in supportedRows) { "Simkl does not serve ${row.id}" }
        val normalizedPage = page.coerceAtLeast(1)
        val normalizedLimit = limit.coerceAtLeast(1)
        val items = rowItems(row, checkTtl = normalizedPage == 1)
        val start = (normalizedPage - 1).toLong() * normalizedLimit
        if (start >= items.size) return CatalogPage(emptyList())
        val end = minOf(start + normalizedLimit, items.size.toLong()).toInt()
        return CatalogPage(items.subList(start.toInt(), end), hasMore = end < items.size)
    }

    /** The cached row, loaded (once for concurrent callers) when missing or, with [checkTtl], expired. */
    private suspend fun rowItems(row: CatalogRowId, checkTtl: Boolean): List<CatalogItem> {
        lock.withLock {
            val cached = rowCache[row]
            val expired = cached != null && checkTtl && cached.loadedAt.elapsedNow() >= ROW_CACHE_TTL
            if (cached != null && !expired) return cached.items
            if (row == CatalogRowId.WATCHLIST && expired) invalidateWatchlistCache()
        }
        return rowLoads.run(row) {
            val generation = lock.withLock { allItemsGeneration }
            val items = fetchUnpaginatedRow(row)
            lock.withLock {
                // A watchlist download that a mutation outdated serves its callers but is not kept.
                if (row != CatalogRowId.WATCHLIST || generation == allItemsGeneration) rowCache[row] = CachedRow(items, timeSource.markNow())
            }
            items
        }
    }

    private suspend fun fetchUnpaginatedRow(row: CatalogRowId): List<CatalogItem> = when (row) {
        CatalogRowId.WATCHLIST -> fetchWatchlistRow()
        CatalogRowId.TRENDING_MOVIES -> fetchTrending(SimklCatalogType.MOVIES)
        CatalogRowId.TRENDING_SHOWS -> fetchTrending(SimklCatalogType.TV)
        CatalogRowId.TRENDING_ANIME -> fetchTrending(SimklCatalogType.ANIME)
        CatalogRowId.POPULAR_SHOWS -> fetchBest(SimklCatalogType.TV)
        CatalogRowId.POPULAR_ANIME -> fetchBest(SimklCatalogType.ANIME)
        else -> throw IllegalArgumentException("Simkl does not serve ${row.id}")
    }

    /**
     * The week's top 100 from the public CDN, sent without the account's token: its 401 says nothing about the session
     * and must not sign the account out.
     */
    private suspend fun fetchTrending(type: SimklCatalogType): List<CatalogItem> {
        val items = publicData("/discover/trending/${type.path}/week_100.json").objects.map(SimklTrendingItem::parse).filter { it.ids.hasAny }
        remember(type, items.map { it.ids })
        return items.map { trendingItem(it, type) }
    }

    /** `/{type}/best/watched`: the most watched titles, counted over the past month. */
    private suspend fun fetchBest(type: SimklCatalogType): List<CatalogItem> {
        val items = api.get("/${type.path}/best/watched").body(api.service).objects.map(SimklBestItem::parse).filter { it.ids.hasAny }
        remember(type, items.map { it.ids })
        return items.map { bestItem(it, type) }
    }

    private suspend fun fetchWatchlistRow(): List<CatalogItem> {
        val response = watchlistItems()
        val groups = listOf(
            SimklCatalogType.MOVIES to response.movies,
            SimklCatalogType.TV to response.shows,
            SimklCatalogType.ANIME to response.anime,
        )
        val result = ArrayList<CatalogItem>()
        for ((type, entries) in groups) {
            val kept = entries.filter { it.media?.ids?.hasAny == true }
            remember(type, kept.map { it.media!!.ids })
            kept.mapTo(result) { allItemsItem(it, type) }
        }
        return result
    }

    /** Plan to Watch, downloaded once for the watchlist row and the membership snapshot alike. */
    private suspend fun watchlistItems(): SimklAllItems {
        lock.withLock { allItemsCache }?.let { return it }
        return allItemsLoads.run(Unit) {
            val generation = lock.withLock { allItemsGeneration }
            val items = SimklAllItems.parse(api.get("/sync/all-items/all/$PLAN_TO_WATCH", "extended=full").body(api.service))
            lock.withLock { if (generation == allItemsGeneration) allItemsCache = items }
            items
        }
    }

    override suspend fun search(query: String, limit: Int): List<CatalogItem> {
        val trimmed = query.trim()
        if (trimmed.isEmpty() || limit <= 0) return emptyList()
        val perType = ((limit + 2) / 3).coerceIn(1, 50)
        val types = listOf(SimklCatalogType.MOVIES, SimklCatalogType.TV, SimklCatalogType.ANIME)
        val pages = coroutineScope {
            types.map { type ->
                async {
                    api.get("/search/${type.searchPath}", "q=${trimmed.encodeURLParameter()}&page=1&limit=$perType&extended=full")
                        .body(api.service).objects.map(SimklSearchResult::parse).filter { it.ids.hasAny }
                }
            }.awaitAll()
        }
        val result = ArrayList<CatalogItem>()
        for ((type, page) in types.zip(pages)) {
            remember(type, page.map { it.ids })
            page.mapTo(result) { searchItem(it, type) }
        }
        return result.take(limit)
    }

    override suspend fun fetchDetail(item: CatalogItem, castLimit: Int, relatedLimit: Int): CatalogDetail {
        val simklId = item.ids.simkl ?: return CatalogDetail(item)
        val type = detailTypeFor(item, simklId)
        val body = api.record("/${type.detailPath}/$simklId").body(api.service) as? JsonObject ?: return CatalogDetail(item)
        val detail = SimklDetail.parse(body)
        val recommendations = if (relatedLimit > 0) detail.recommendations.take(relatedLimit).filter { it.ids.hasAny } else emptyList()
        val related = recommendations.map { recommendation ->
            val recommendationType = recommendationType(recommendation)
            remember(recommendationType, listOf(recommendation.ids))
            recommendationItem(recommendation, recommendationType)
        }
        return CatalogDetail(item = item.enrichedWith(detailItem(detail, type)), related = related)
    }

    private suspend fun detailTypeFor(item: CatalogItem, simklId: Int): SimklCatalogType {
        val knownAnime = lock.withLock { simklId in animeIds }
        return when {
            item.format != null || knownAnime || item.ids.mal != null || item.ids.anilist != null -> SimklCatalogType.ANIME
            item.kind == MediaKind.MOVIE -> SimklCatalogType.MOVIES
            else -> SimklCatalogType.TV
        }
    }

    /** Anime ids seen in any response, so a detail request picks the anime endpoint. */
    private suspend fun remember(type: SimklCatalogType, ids: List<SimklIds>) {
        if (type != SimklCatalogType.ANIME) return
        lock.withLock { ids.mapNotNullTo(animeIds) { it.simkl } }
    }

    override suspend fun resolveItemIds(kind: MediaKind, external: ExternalIds): CatalogItemIds? =
        if (external.hasCatalogIds) CatalogItemIds.fromExternal(external) else null

    override suspend fun fetchWatchlistKeyPage(page: Int, limit: Int): WatchlistKeyPage =
        WatchlistKeyPage(plannedEntries(watchlistItems()).map { it.keys }, hasMore = false)

    /** A Plan to Watch entry: its ids and membership keys; [inUse]: it holds watched episodes or a rating. */
    private class PlannedEntry(val ids: SimklIds, val keys: List<String>, val inUse: Boolean)

    /**
     * An anime entry answers to both kinds, since Simkl's anime catalog holds films and series, but not by its TMDB and
     * TVDB ids: those number films and series apart.
     */
    private fun plannedEntries(response: SimklAllItems): List<PlannedEntry> = buildList {
        fun add(entry: SimklAllItemsEntry, kind: MediaKind, anime: Boolean) {
            val ids = entry.media?.ids ?: return
            val other = if (kind == MediaKind.MOVIE) MediaKind.SHOW else MediaKind.MOVIE
            val keys = membershipKeysFor(kind, ids.toCatalogItemIds())
            val all = if (anime) keys + membershipKeysFor(other, ids.copy(tmdb = null, tvdb = null).toCatalogItemIds()) else keys
            add(PlannedEntry(ids, all, inUse = (entry.watchedEpisodes ?: 0) > 0 || (entry.userRating ?: 0.0) > 0))
        }
        response.movies.forEach { add(it, MediaKind.MOVIE, anime = false) }
        response.shows.forEach { add(it, MediaKind.SHOW, anime = false) }
        response.anime.forEach { add(it, kindFor(SimklCatalogType.ANIME, it.animeType), anime = true) }
    }

    /** The ids that name one entry first, then the ones the seasons of an anime share. */
    override fun membershipKeysFor(kind: MediaKind, ids: CatalogItemIds): List<String> = listOfNotNull(
        ids.simkl?.let { "simkl:$it" },
        ids.mal?.let { "mal:$it" },
        ids.anilist?.let { "anilist:$it" },
        ids.imdb?.let { "imdb:$it" },
        ids.tmdb?.let { "tmdb:$it" },
        ids.tvdb?.let { "tvdb:$it" },
    ).map { "${kind.id}/$it" }

    /** The most precise id both sides carry decides: two seasons of an anime have the same IMDb, TMDB and TVDB ids. */
    override fun isEntryOf(group: Set<String>, keys: List<String>): Boolean {
        val decisive = keys.firstOrNull { key ->
            val form = key.substringBefore(':') + ":"
            group.any { it.startsWith(form) }
        }
        return decisive in group
    }

    override suspend fun performWatchlistMutation(kind: MediaKind, ids: CatalogItemIds, add: Boolean) {
        val bucket = if (kind == MediaKind.SHOW) "shows" else "movies"
        if (add) {
            val mutationIds = SimklIds.from(ids).toJson()
            // Adding would move a title already on another list (watching, completed) to Plan to Watch.
            listStatus(kind, mutationIds)?.let { if (it != PLAN_TO_WATCH) throw AlreadyOnListException(it) }
            api.post("/sync/add-to-list", ApiBody.json(mutationBody(bucket, listOf(buildJsonObject { put("to", PLAN_TO_WATCH); put("ids", mutationIds) }))))
                .requireFound(api.service)
        } else {
            // Simkl has no remove-from-list call: a bare-ids history removal drops the title from the library, watch
            // history included, which for a Plan to Watch entry is the documented removal. A title that has moved on
            // to watching or completed since the snapshot loaded is already off the list and would lose its history,
            // so re-read Plan to Watch first, and name the entry by its Simkl id alone: Simkl may take another season
            // of an anime for the ids the seasons share.
            lock.withLock { invalidateWatchlistCache() }
            val keys = membershipKeysFor(kind, ids)
            val planned = plannedEntries(watchlistItems()).filter { isEntryOf(it.keys.toSet(), keys) }
            if (planned.isEmpty()) {
                reloadWatchlistSnapshot()
                return
            }
            if (planned.any { it.inUse }) throw EntryInUseException()
            val removed = planned.map { entry -> entry.ids.simkl?.let { SimklIds(simkl = it) } ?: entry.ids }
            api.post("/sync/history/remove", ApiBody.json(mutationBody(bucket, removed.map { buildJsonObject { put("ids", it.toJson()) } })))
        }
        lock.withLock { invalidateWatchlistCache() }
    }

    /**
     * The list the user has the title on (`plantowatch`, `watching`, ...), null when it is on none.
     *
     * @throws IllegalStateException when the answer doesn't say.
     */
    private suspend fun listStatus(kind: MediaKind, ids: JsonObject): String? {
        val lookup = buildJsonArray { add(buildJsonObject { put("type", if (kind == MediaKind.SHOW) "show" else "movie"); put("ids", ids) }) }
        val title = api.post("/sync/watched", ApiBody.json(lookup)).json.objects.firstOrNull()
        title?.get("list").string?.let { return it }
        check(title != null && (title["list"] is JsonNull || title["result"].string == "not_found")) { "Simkl: no list status in its answer" }
        return null
    }

    private fun mutationBody(bucket: String, entries: List<JsonObject>): JsonObject = buildJsonObject { put(bucket, JsonArray(entries)) }

    /** Drops the Plan to Watch download and the watchlist row; an in-flight download no longer fills the cache. Hold [lock]. */
    private fun invalidateWatchlistCache() {
        allItemsGeneration++
        allItemsCache = null
        allItemsLoads.remove(Unit)
        rowCache.remove(CatalogRowId.WATCHLIST)
        rowLoads.remove(CatalogRowId.WATCHLIST)
    }

    override fun dispose() {
        invalidateWatchlistCache()
        rowCache.clear()
        rowLoads.clear()
        animeIds.clear()
        disposeWatchlistMachinery()
    }

    private fun trendingItem(item: SimklTrendingItem, type: SimklCatalogType): CatalogItem {
        val kind = kindFor(type, item.animeType)
        val rating = item.ratings?.primary
        val title = item.title.orEmpty()
        val originalTitle = originalTitle(title, item.titleRomaji)
        return CatalogItem(
            source = CatalogSourceId.SIMKL,
            kind = kind,
            title = title,
            year = item.year,
            overview = item.overview,
            runtimeMinutes = item.runtimeMinutes,
            rating = rating?.rating,
            votes = rating?.votes,
            genres = item.genres,
            trailerUrl = item.trailerUrl,
            airStatus = airStatusFor(item.status, kind),
            episodeCount = episodes(kind, item.totalEpisodes),
            network = item.network,
            ids = item.ids.toCatalogItemIds(),
            posterUrl = simklPosterUrl(item.poster),
            backdropUrl = simklFanartUrl(item.fanart),
            posterVariants = simklPosterVariants(item.poster),
            backdropVariants = simklFanartVariants(item.fanart),
            ratings = ratingsFor(item.ratings),
            ranks = rankFor(item.rank, CatalogRankScope.TRENDING, allTime = false),
            audience = audienceFor(item.watched, CatalogAudiencePeriod.WEEK, item.planToWatch, item.dropRate),
            releaseDate = date(item.theater ?: item.releaseDate),
            physicalReleaseDate = date(item.dvdDate),
            originalTitle = originalTitle,
            altTitles = alternateTitles(title, item.alternateTitles, originalTitle),
            format = formatFor(type, item.animeType),
            countries = countryFor(item.country),
            languages = languageFor(item.originalLanguage),
            links = linksFor(item.url),
        )
    }

    private fun searchItem(item: SimklSearchResult, type: SimklCatalogType): CatalogItem {
        val kind = kindFor(type, item.type)
        val rating = item.ratings?.primary
        val title = item.title.orEmpty()
        val originalTitle = originalTitle(title, item.titleRomaji)
        return CatalogItem(
            source = CatalogSourceId.SIMKL,
            kind = kind,
            title = title,
            year = item.year,
            rating = rating?.rating,
            votes = rating?.votes,
            airStatus = airStatusFor(item.status, kind),
            episodeCount = episodes(kind, item.episodeCount),
            ids = item.ids.toCatalogItemIds(),
            posterUrl = simklPosterUrl(item.poster),
            posterVariants = simklPosterVariants(item.poster),
            ratings = ratingsFor(item.ratings),
            originalTitle = originalTitle,
            altTitles = alternateTitles(title, item.allTitles, originalTitle, extra = item.titleEn),
            format = formatFor(type, item.type),
            links = linksFor(item.url),
        )
    }

    private fun bestItem(item: SimklBestItem, type: SimklCatalogType): CatalogItem {
        val rating = item.ratings?.primary
        return CatalogItem(
            source = CatalogSourceId.SIMKL,
            kind = kindFor(type, null),
            title = item.title.orEmpty(),
            year = item.year,
            rating = rating?.rating,
            votes = rating?.votes,
            ids = item.ids.toCatalogItemIds(),
            posterUrl = simklPosterUrl(item.poster),
            posterVariants = simklPosterVariants(item.poster),
            ratings = ratingsFor(item.ratings),
            audience = audienceFor(item.watched, CatalogAudiencePeriod.MONTH, null, null),
            format = formatFor(type, null),
            links = linksFor(item.url),
        )
    }

    private fun allItemsItem(entry: SimklAllItemsEntry, type: SimklCatalogType): CatalogItem {
        val media = entry.media!!
        val kind = kindFor(type, entry.animeType)
        return CatalogItem(
            source = CatalogSourceId.SIMKL,
            kind = kind,
            title = media.title.orEmpty(),
            year = media.year,
            overview = media.overview,
            runtimeMinutes = media.runtime,
            genres = media.genres,
            airStatus = airStatusFor(media.status, kind),
            episodeCount = episodes(kind, entry.totalEpisodes),
            network = media.network,
            ids = media.ids.toCatalogItemIds(),
            posterUrl = simklPosterUrl(media.poster),
            backdropUrl = simklFanartUrl(media.fanart),
            posterVariants = simklPosterVariants(media.poster),
            backdropVariants = simklFanartVariants(media.fanart),
            addedAt = date(entry.addedAt),
            userRating = entry.userRating,
            format = formatFor(type, entry.animeType),
            unairedEpisodeCount = episodes(kind, entry.notAiredEpisodes),
        )
    }

    private fun recommendationItem(item: SimklRecommendation, type: SimklCatalogType): CatalogItem {
        val title = item.title.orEmpty()
        return CatalogItem(
            source = CatalogSourceId.SIMKL,
            kind = kindFor(type, item.animeType),
            title = title,
            year = item.year,
            ids = item.ids.toCatalogItemIds(),
            posterUrl = simklPosterUrl(item.poster),
            posterVariants = simklPosterVariants(item.poster),
            altTitles = alternateTitles(title, null, null, extra = item.englishTitle),
            format = formatFor(type, item.animeType),
            recommendationCount = item.usersCount?.takeIf { it >= 0 },
            recommendationPercent = percentFraction(item.usersPercent),
        )
    }

    private fun detailItem(detail: SimklDetail, type: SimklCatalogType): CatalogItem {
        val kind = kindFor(type, detail.animeType)
        val rating = detail.ratings?.primary
        val title = detail.title.orEmpty()
        val originalTitle = originalTitle(title, detail.originalTitle)
        return CatalogItem(
            source = CatalogSourceId.SIMKL,
            kind = kind,
            title = title,
            year = detail.year,
            overview = detail.overview,
            runtimeMinutes = detail.runtime,
            rating = rating?.rating,
            votes = rating?.votes,
            genres = detail.genres,
            certification = detail.certification,
            trailerUrl = youTubeTrailerUrl(detail.trailer),
            airStatus = airStatusFor(detail.status, kind),
            episodeCount = episodes(kind, detail.totalEpisodes),
            network = detail.network,
            ids = detail.ids.toCatalogItemIds(),
            posterUrl = simklPosterUrl(detail.poster),
            backdropUrl = simklFanartUrl(detail.fanart),
            posterVariants = simklPosterVariants(detail.poster),
            backdropVariants = simklFanartVariants(detail.fanart),
            ratings = ratingsFor(detail.ratings),
            ranks = rankFor(detail.rank, CatalogRankScope.POPULAR, allTime = true),
            audience = audienceFor(null, null, null, detail.dropRate),
            broadcast = broadcastFor(detail.airs),
            releaseDate = date(detail.released ?: detail.firstAired),
            physicalReleaseDate = date(detail.physicalRelease),
            endDate = date(detail.lastAired),
            originalTitle = originalTitle,
            altTitles = alternateTitles(title, detail.alternateTitles, originalTitle, extra = detail.englishTitle),
            broadcastSeason = seasonFor(detail.seasonNameYear),
            format = formatFor(type, detail.animeType),
            studios = detail.studios,
            countries = countryFor(detail.country),
            languages = languageFor(detail.language),
            credits = creditsFor(detail.director),
            links = linksFor(detail.url),
            budget = detail.budget,
            revenue = detail.revenue,
        )
    }

    companion object {
        /** How long a downloaded row serves page 1 before it is fetched again. */
        val ROW_CACHE_TTL = 15.minutes

        private const val SITE = "https://simkl.com"

        /** Simkl's Plan to Watch list. */
        private const val PLAN_TO_WATCH = "plantowatch"

        fun airStatusFor(status: String?, kind: MediaKind): CatalogAirStatus? = when (status?.lowercase()) {
            "airing", "ongoing" -> CatalogAirStatus.AIRING
            "ended" -> if (kind == MediaKind.MOVIE) null else CatalogAirStatus.ENDED
            "premiere", "tba" -> CatalogAirStatus.UPCOMING
            else -> null
        }

        private fun recommendationType(item: SimklRecommendation): SimklCatalogType = when (item.type?.lowercase()) {
            "movie" -> SimklCatalogType.MOVIES
            "anime" -> SimklCatalogType.ANIME
            else -> SimklCatalogType.TV
        }

        private fun kindFor(type: SimklCatalogType, animeType: String?): MediaKind = when {
            type == SimklCatalogType.MOVIES -> MediaKind.MOVIE
            type == SimklCatalogType.ANIME && animeType?.lowercase() == "movie" -> MediaKind.MOVIE
            else -> MediaKind.SHOW
        }

        private fun episodes(kind: MediaKind, count: Int?): Int? = if (kind == MediaKind.MOVIE || count == null || count <= 0) null else count

        private fun formatFor(type: SimklCatalogType, raw: String?): CatalogFormat? {
            if (type != SimklCatalogType.ANIME) return null
            return when (raw?.trim()?.lowercase()) {
                null, "" -> null
                "tv" -> CatalogFormat.TV
                "tv short", "tv_short", "tv-short" -> CatalogFormat.TV_SHORT
                "movie" -> CatalogFormat.MOVIE
                "special" -> CatalogFormat.SPECIAL
                "ova" -> CatalogFormat.OVA
                "ona" -> CatalogFormat.ONA
                "music", "music video" -> CatalogFormat.MUSIC
                else -> CatalogFormat.OTHER
            }
        }

        /** Simkl's own, IMDb's and MAL's scores, each 0–10; out-of-range values and negative vote counts are dropped. */
        private fun ratingsFor(ratings: SimklRatings?): List<MediaRatingSource>? {
            if (ratings == null) return null
            val result = listOf("simkl" to ratings.simkl, "imdb" to ratings.imdb, "mal" to ratings.mal).mapNotNull { (source, rating) ->
                val value = rating?.rating?.takeIf { it in 0.0..10.0 } ?: return@mapNotNull null
                MediaRatingSource(source, value, rating.votes?.takeIf { it >= 0 })
            }
            return result.ifEmpty { null }
        }

        private fun audienceFor(viewers: Int?, viewersPeriod: CatalogAudiencePeriod?, planning: Int?, dropRate: String?): CatalogAudience? {
            val normalizedViewers = viewers?.takeIf { it >= 0 }
            val normalizedPlanning = planning?.takeIf { it >= 0 }
            val normalizedDropRate = percentFraction(dropRate)
            if (normalizedViewers == null && normalizedPlanning == null && normalizedDropRate == null) return null
            return CatalogAudience(
                viewers = normalizedViewers,
                viewersPeriod = if (normalizedViewers == null) null else viewersPeriod,
                planning = normalizedPlanning,
                dropRate = normalizedDropRate,
            )
        }

        /** `2.5%` as 0.025; null outside 0–100. */
        private fun percentFraction(raw: String?): Double? {
            val value = raw?.trim()?.replace("%", "")?.toDoubleOrNull() ?: return null
            return if (value < 0 || value > 100) null else value / 100
        }

        private fun rankFor(rank: Int?, scope: CatalogRankScope, allTime: Boolean): List<CatalogRank>? =
            if (rank == null || rank <= 0) null else listOf(CatalogRank(rank = rank, scope = scope, allTime = allTime))

        private fun originalTitle(title: String, raw: String?): String? {
            val value = raw?.trim()
            if (value.isNullOrEmpty() || value.lowercase() == title.trim().lowercase()) return null
            return value
        }

        /** [raw] then [extra], trimmed, without blanks, [title], [originalTitle] or case-insensitive repeats. */
        private fun alternateTitles(title: String, raw: List<String>?, originalTitle: String?, extra: String? = null): List<String> {
            val seen = hashSetOf(title.trim().lowercase())
            if (originalTitle != null) seen += originalTitle.lowercase()
            return (raw.orEmpty() + listOfNotNull(extra)).mapNotNull { candidate ->
                candidate.trim().takeIf { it.isNotEmpty() && seen.add(it.lowercase()) }
            }
        }

        /** The Simkl page, resolving a site-relative path against simkl.com; only http(s) links. */
        private fun linksFor(raw: String?): List<CatalogLink>? {
            val value = raw?.trim()
            if (value.isNullOrEmpty()) return null
            val scheme = Regex("^([A-Za-z][A-Za-z0-9+.-]*):").find(value)?.groupValues?.get(1)?.lowercase()
            val url = when {
                scheme == null -> if (value.startsWith("/")) "$SITE$value" else "$SITE/$value"
                scheme == "http" || scheme == "https" -> value
                else -> return null
            }
            return listOf(CatalogLink(label = "Simkl", url = url))
        }

        private val US_DATE = Regex("""^(\d{1,2})/(\d{1,2})/(\d{4})$""")

        /** ISO-8601, or the CDN's `M/D/YYYY`. */
        private fun date(raw: String?): Instant? {
            val value = raw?.trim()
            if (value.isNullOrEmpty()) return null
            parseCatalogInstant(value)?.let { return it }
            val match = US_DATE.matchEntire(value) ?: return null
            val (month, day, year) = match.destructured
            return parseCatalogInstant("$year-${month.padStart(2, '0')}-${day.padStart(2, '0')}")
        }

        private fun countryFor(raw: String?): List<String>? = raw?.trim()?.takeIf(String::isNotEmpty)?.let { listOf(CountryCodes.normalizeCode(it)) }

        private fun languageFor(raw: String?): List<String>? = raw?.trim()?.takeIf(String::isNotEmpty)?.let { listOf(it.lowercase()) }

        private fun creditsFor(director: String?): List<CatalogCredit>? =
            director?.trim()?.takeIf(String::isNotEmpty)?.let { listOf(CatalogCredit(it, CatalogCreditRole.DIRECTOR)) }

        private fun broadcastFor(airs: SimklAirs?): CatalogBroadcast? {
            if (airs == null) return null
            val weekday = weekdayFor(airs.day?.trim())
            val time = broadcastTime(airs.time)
            if (weekday == null && time == null) return null
            return CatalogBroadcast(weekday = weekday, time = time, timezone = airs.timezone?.trim()?.takeIf(String::isNotEmpty))
        }

        private val BROADCAST_TIME = Regex("""^(\d{1,2}):(\d{2})\s*([AP]M)?$""", RegexOption.IGNORE_CASE)

        /** `11:15 PM` or `23:15` as `HH:mm`; null when out of range. */
        private fun broadcastTime(raw: String?): String? {
            val match = BROADCAST_TIME.matchEntire(raw?.trim().orEmpty()) ?: return null
            var hour = match.groupValues[1].toInt()
            val minute = match.groupValues[2].toInt()
            val period = match.groupValues[3].uppercase().ifEmpty { null }
            if (minute > 59 || (period == null && hour > 23) || (period != null && (hour < 1 || hour > 12))) return null
            if (period != null) {
                hour %= 12
                if (period == "PM") hour += 12
            }
            return "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"
        }

        /** `Fall 1999`. */
        private fun seasonFor(raw: String?): CatalogSeasonInfo? {
            val parts = raw?.trim()?.split(Regex("\\s+")) ?: return null
            val name = CatalogSeasonName.parse(parts.first()) ?: return null
            return CatalogSeasonInfo(name, if (parts.size > 1) parts.last().toIntOrNull() else null)
        }
    }
}
