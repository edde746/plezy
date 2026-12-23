package com.edde746.plezy.catalog

import kotlin.time.Duration
import kotlin.time.Instant

// Provider-neutral catalog facts beside [CatalogItem].

/** What a leaderboard position is a position in. */
enum class CatalogRankScope {
    POPULAR,
    AIRING,
    RATED,
    TRENDING,
}

/**
 * A leaderboard position within [scope], over all time or one season/year window. Providers return several at once,
 * so an item holds a list; dropping the window would turn "#3 this season" into a false all-time claim.
 */
data class CatalogRank(
    val rank: Int,
    val scope: CatalogRankScope,
    /** True for an all-time chart; false when [year]/[season] bound it. */
    val allTime: Boolean = true,
    val year: Int? = null,
    val season: CatalogSeasonName? = null,
)

/** The window a windowed counter covers; such a number rendered without its period is a false claim. */
enum class CatalogAudiencePeriod {
    DAY,
    WEEK,
    MONTH,
    YEAR,
    ALL_TIME,
}

/** Community-size counters. Every field is optional: no provider returns all of them. */
data class CatalogAudience(
    /** Users watching right now (Trakt trending `watchers`). */
    val watchingNow: Int? = null,
    /** Users with the title on any list (MAL `num_list_users`, AniList `popularity`). */
    val listed: Int? = null,
    /** Viewers within [viewersPeriod] (Simkl `watched`); not a completion count. Never render it without the period. */
    val viewers: Int? = null,
    val viewersPeriod: CatalogAudiencePeriod? = null,
    /** Users who plan to watch it (Simkl `plan_to_watch`). */
    val planning: Int? = null,
    /** Users with it in progress on their list (MAL status count); not [watchingNow]. */
    val watching: Int? = null,
    /** Users who finished it (MAL lifetime status count). */
    val completed: Int? = null,
    val onHold: Int? = null,
    /** Users who abandoned it; [dropRate] is the share. */
    val dropped: Int? = null,
    /** Unitless recent-activity score (AniList `trending`); render comparatively or not at all. */
    val trendingActivity: Int? = null,
    val favorited: Int? = null,
    /** Share of users who dropped it, 0–1. */
    val dropRate: Double? = null,
    val comments: Int? = null,
) {
    /** Every count and [dropRate] null; [viewersPeriod] alone counts as empty. */
    val isEmpty: Boolean
        get() = watchingNow == null && listed == null && viewers == null && planning == null && watching == null &&
            completed == null && onHold == null && dropped == null && trendingActivity == null && favorited == null &&
            dropRate == null && comments == null

    /**
     * Field-wise union preferring [other]'s values: a row and its detail body each carry counters the other omits.
     * [viewersPeriod] travels with [viewers], so a count is never relabelled with someone else's window.
     */
    fun mergedWith(other: CatalogAudience): CatalogAudience = CatalogAudience(
        watchingNow = other.watchingNow ?: watchingNow,
        listed = other.listed ?: listed,
        viewers = other.viewers ?: viewers,
        viewersPeriod = if (other.viewers != null) other.viewersPeriod else viewersPeriod,
        planning = other.planning ?: planning,
        watching = other.watching ?: watching,
        completed = other.completed ?: completed,
        onHold = other.onHold ?: onHold,
        dropped = other.dropped ?: dropped,
        trendingActivity = other.trendingActivity ?: trendingActivity,
        favorited = other.favorited ?: favorited,
        dropRate = other.dropRate ?: dropRate,
        comments = other.comments ?: comments,
    )
}

/** A recurring weekly broadcast slot (Trakt `airs`, MAL `broadcast`): a schedule, never a next-episode date. */
data class CatalogBroadcast(
    /** ISO-8601 weekday, Monday = 1 through Sunday = 7. */
    val weekday: Int? = null,
    /** Local broadcast time as `HH:mm` in [timezone]. */
    val time: String? = null,
    /** IANA zone name, e.g. `Asia/Tokyo`. */
    val timezone: String? = null,
) {
    /** No weekday and no time; a timezone alone counts as empty. */
    val isEmpty: Boolean get() = weekday == null && time == null
}

/** The ISO-8601 weekday (Monday = 1) an English day name means; null for anything else. */
internal fun weekdayFor(raw: String?): Int? = when (raw?.trim()?.lowercase()) {
    "monday" -> 1
    "tuesday" -> 2
    "wednesday" -> 3
    "thursday" -> 4
    "friday" -> 5
    "saturday" -> 6
    "sunday" -> 7
    else -> null
}

/** The next episode's actual air time (AniList `nextAiringEpisode`). */
data class CatalogNextEpisode(val airsAt: Instant, val episode: Int? = null) {
    /** Remaining time from [now], clamped at zero once the slot has passed. */
    fun timeUntil(now: Instant): Duration = (airsAt - now).coerceAtLeast(Duration.ZERO)
}

/** Whether the title exists on the user's own media servers, per quality tier. */
enum class CatalogAvailability {
    UNAVAILABLE,
    PARTIALLY_AVAILABLE,
    AVAILABLE,
}

/** Where a request for the title stands in the approval/download pipeline. */
enum class CatalogRequestState {
    PENDING,
    APPROVED,
    PROCESSING,
    DECLINED,
    FAILED,
}

/**
 * Seerr's server-side knowledge about a discovery result. Availability and request state are independent: a show can
 * be available in HD while a 4K request for it is pending.
 */
data class CatalogServerState(
    val availability: CatalogAvailability? = null,
    val availability4k: CatalogAvailability? = null,
    val request: CatalogRequestState? = null,
    val request4k: CatalogRequestState? = null,
    /** Seasons already on the server, when the provider breaks it down. */
    val availableSeasons: Int? = null,
    val totalSeasons: Int? = null,
) {
    val isEmpty: Boolean
        get() = availability == null && availability4k == null && request == null && request4k == null &&
            availableSeasons == null && totalSeasons == null
}

/** Anime broadcast season (AniList `season`/`seasonYear`, MAL `start_season`). */
enum class CatalogSeasonName(override val id: String) : CatalogWireEnum {
    WINTER("winter"),
    SPRING("spring"),
    SUMMER("summer"),
    FALL("fall"),
    ;

    companion object {
        /** Case-insensitive: AniList's `FALL` and MAL's `fall` alike. */
        fun parse(raw: String?): CatalogSeasonName? = catalogEnumOf<CatalogSeasonName>(raw?.lowercase())
    }
}

/** A calendar broadcast window, "Fall 2025". */
data class CatalogSeasonInfo(val name: CatalogSeasonName, val year: Int? = null)

/** Release format, finer-grained than the media kind (AniList `format`, MAL `media_type`): a show can be an OVA. */
enum class CatalogFormat {
    TV,
    TV_SHORT,
    MOVIE,
    SPECIAL,
    OVA,
    ONA,
    MUSIC,
    OTHER,
}

/** What the title was adapted from (AniList/MAL `source`). */
enum class CatalogSourceMaterial {
    ORIGINAL,
    MANGA,
    LIGHT_NOVEL,
    NOVEL,
    VISUAL_NOVEL,
    GAME,
    WEB_COMIC,
    MUSIC_RELEASE,
    OTHER_MEDIA,
}

/** A non-cast credit. */
enum class CatalogCreditRole {
    DIRECTOR,
    WRITER,
    PRODUCER,
    CREATOR,
    COMPOSER,
}

data class CatalogCredit(val name: String, val role: CatalogCreditRole)

/** A ranked descriptive tag (AniList `tags`); some spoil the plot. */
data class CatalogTag(
    val name: String,
    /** 0–100 community relevance, when the provider ranks them. */
    val rank: Int? = null,
    val isSpoiler: Boolean = false,
)

/** An outbound link the provider supplies (AniList `externalLinks`/`streamingEpisodes`, Simkl `url`). */
data class CatalogLink(
    /** Site name as the provider gives it; a proper noun, never translated. */
    val label: String,
    val url: String,
    /** Plays the title rather than describing it ("Watch on" versus "Links"). */
    val isStreaming: Boolean = false,
)

/** Why a person appears against a recommended title. */
enum class CatalogRecommendationReason {
    FAVORITED,
    RECOMMENDED,
}

/** A user whose activity produced a recommendation (Trakt `favorited_by`/`recommended_by`). */
data class CatalogRecommender(
    val username: String,
    val reason: CatalogRecommendationReason,
    val name: String? = null,
    /** Free-text note the user attached to the recommendation. */
    val note: String? = null,
) {
    /** The display name when set, otherwise the handle. */
    val displayName: String get() = name?.takeIf { it.isNotEmpty() } ?: username
}

/** One cast entry: an actor with their character (Trakt) or an anime character with its role (MAL). */
data class CatalogCastMember(
    val name: String,
    /** Character name, or a role such as `Main` / `Supporting`. */
    val secondary: String? = null,
    /** Absolute https headshot/portrait URL. */
    val imageUrl: String? = null,
    /** The source's id of the person: Seerr's TMDB person id, which opens their Seerr person page. */
    val personId: Int? = null,
)
