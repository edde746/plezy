package com.edde746.plezy.trackers

import com.edde746.plezy.model.ExternalIds
import dev.edde746.trackers.AnimeIds
import dev.edde746.trackers.TrackerContext
import dev.edde746.trackers.TrackerMediaKind
import dev.edde746.trackers.TrackerService
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import dev.edde746.trackers.ExternalIds as TrackerIds

/**
 * A tracker write's item as the coordinator handles it: the [context] the trackers get, and the item's library
 * (`{serverId}:{libraryId}`, `null` when unknown) for the trackers' library filters. A queued write keeps it as it was
 * ([TrackedItemSerializer]), so a replay writes exactly this item without resolving it again.
 */
data class TrackedItem(val context: TrackerContext, val libraryGlobalKey: String?)

/**
 * The media server's item [ratingKey] as the trackers know it: [TrackerContext.metaId] and [TrackerContext.videoId]
 * are the item's own id (logged, never sent), and [TrackerContext.animeEpisode] is the episode's number ([episode]),
 * which a series counter claims when the anime mapping has no progress for it. [episodeIds] are the episode's own,
 * where the server has them.
 */
internal fun trackerContext(
    ratingKey: String,
    kind: TrackerMediaKind,
    ids: TrackerIds,
    anime: AnimeIds? = null,
    season: Int? = null,
    episode: Int? = null,
    animeProgress: Int? = null,
    episodeIds: TrackerIds? = null,
): TrackerContext = TrackerContext(
    metaId = ratingKey,
    videoId = ratingKey,
    kind = kind,
    ids = ids,
    anime = anime,
    season = season,
    episode = episode,
    animeEpisode = episode,
    animeProgress = animeProgress,
    episodeIds = episodeIds,
)

/** The ids Trakt, Simkl and MDBList take: AniDB's isn't one. */
internal fun ExternalIds.toTrackerIds(): TrackerIds = TrackerIds(imdb = imdb, tmdb = tmdb, tvdb = tvdb)

/** A movie, or an episode with its season and number; an episode without them goes by its own ids alone. */
internal val TrackerContext.numbered: Boolean get() = isMovie || season != null && episode != null

/**
 * Whether [service]'s live reports name the item: a numbered one by the title ids the service takes (MDBList IMDb's and
 * TMDB's, Simkl also an anime entry's), never by an episode's own ids. Reports of an item they can't name don't go out.
 */
internal fun TrackerContext.reportable(service: TrackerService): Boolean {
    if (!numbered) return false
    val titled = when (service) {
        TrackerService.MDBLIST -> !ids.imdb.isNullOrBlank() || ids.tmdb != null
        else -> !ids.isEmpty
    }
    return titled || service == TrackerService.SIMKL && anime != null && (isMovie || (animeEpisode ?: 0) > 0)
}

/** The item as logs name it: one of its ids, and an episode's numbers, else its own ids. */
internal val TrackerContext.logName: String
    get() {
        val id = when {
            !ids.imdb.isNullOrBlank() -> "imdb=${ids.imdb}"
            ids.tmdb != null -> "tmdb=${ids.tmdb}"
            ids.tvdb != null -> "tvdb=${ids.tvdb}"
            else -> anime?.let { "mal=${it.mal}, anilist=${it.anilist}" } ?: "no ids"
        }
        return when {
            isMovie -> id
            numbered -> "$id s${season}e$episode"
            else -> "$id episode $episodeIds"
        }
    }

/**
 * A [TrackedItem] in the tracker write queue's `context_json`: the library's [TrackerContext] fields with
 * `libraryGlobalKey` beside them. Rows Plezy wrote before it used the library read as well: they have no `metaId` or
 * `videoId` but the item's `ratingKey`, their `ids` may carry `anidb`, and a series counter fell back to their
 * `episode`. Keys neither shape knows (`contentType`, which an earlier library kept, or one a later build adds) are
 * skipped by the queue's decoder.
 */
internal object TrackedItemSerializer : KSerializer<TrackedItem> {
    @Serializable
    @SerialName("TrackedItem")
    private class Stored(
        val metaId: String? = null,
        val videoId: String? = null,
        /** The item's id in rows written before the library: [TrackerContext.metaId] and [TrackerContext.videoId]. */
        val ratingKey: String? = null,
        val kind: TrackerMediaKind,
        val ids: TrackerIds = TrackerIds(),
        val anime: AnimeIds? = null,
        val season: Int? = null,
        val episode: Int? = null,
        val animeEpisode: Int? = null,
        val animeProgress: Int? = null,
        val episodeIds: TrackerIds? = null,
        val libraryGlobalKey: String? = null,
    )

    override val descriptor: SerialDescriptor = Stored.serializer().descriptor

    override fun serialize(encoder: Encoder, value: TrackedItem) {
        val c = value.context
        encoder.encodeSerializableValue(
            Stored.serializer(),
            Stored(
                metaId = c.metaId,
                videoId = c.videoId,
                kind = c.kind,
                ids = c.ids,
                anime = c.anime,
                season = c.season,
                episode = c.episode,
                animeEpisode = c.animeEpisode,
                animeProgress = c.animeProgress,
                episodeIds = c.episodeIds,
                libraryGlobalKey = value.libraryGlobalKey,
            ),
        )
    }

    override fun deserialize(decoder: Decoder): TrackedItem {
        val s = decoder.decodeSerializableValue(Stored.serializer())
        val earlier = s.metaId == null && s.videoId == null
        val context = TrackerContext(
            metaId = s.metaId ?: s.videoId ?: s.ratingKey.orEmpty(),
            videoId = s.videoId ?: s.metaId ?: s.ratingKey.orEmpty(),
            kind = s.kind,
            ids = s.ids,
            anime = s.anime,
            season = s.season,
            episode = s.episode,
            animeEpisode = if (earlier) s.episode else s.animeEpisode,
            animeProgress = s.animeProgress,
            episodeIds = s.episodeIds,
        )
        return TrackedItem(context, s.libraryGlobalKey)
    }
}
