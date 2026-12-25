package com.edde746.plezy.jellyfin

import com.edde746.plezy.log.Log
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.WatchedRule
import com.edde746.plezy.net.UriComponent
import kotlin.concurrent.Volatile
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Instant
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/** Played, resume, favourite and like state of one item for the signed-in user. */
internal class JellyfinWatchState(private val core: JellyfinCore) {
    private val userQuery get() = listOf("userId" to core.userId)

    /** The server's resume rules once read: Jellyfin's one server-wide rule, or each Emby library's by its id. */
    @Volatile
    private var resumeRules: Map<String, WatchedRule.MediaBrowser>? = null

    /**
     * The rule the server applies to [itemId]'s playback reports: Jellyfin's `/System/Configuration` (every user may
     * read it), or on Emby its library's `LibraryOptions`, the library found through the item's ancestors only when the
     * libraries disagree. A read that fails leaves the dialect's defaults and is tried again next time.
     */
    suspend fun watchedRule(itemId: String): WatchedRule.MediaBrowser {
        val defaults = if (core.dialect.keepsResumeRulesPerLibrary) WatchedRule.MediaBrowser.EMBY else WatchedRule.MediaBrowser.JELLYFIN
        try {
            val rules = resumeRules ?: loadResumeRules().also { resumeRules = it }
            val distinct = rules.values.toSet()
            if (distinct.size <= 1) return distinct.firstOrNull() ?: defaults
            val ancestors = core.get("/Items/${UriComponent.encode(itemId)}/Ancestors", listOf("UserId" to core.userId)).throwIfError().data
            val library = (ancestors as? JsonArray)?.firstNotNullOfOrNull { (it as? JsonObject)?.str("Id")?.let(rules::get) }
            return library ?: defaults.also { Log.w(TAG) { "$itemId is in none of the libraries; the default resume rules apply" } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, e) { "Couldn't read the server's resume rules; its defaults apply" }
            return defaults
        }
    }

    private suspend fun loadResumeRules(): Map<String, WatchedRule.MediaBrowser> {
        if (!core.dialect.keepsResumeRulesPerLibrary) {
            val config = checkNotNull(core.get("/System/Configuration").throwIfError().obj) { "The server configuration is not an object" }
            return resumeRule(config)?.let { mapOf("" to it) }.orEmpty()
        }
        return core.get("/Library/VirtualFolders/Query").throwIfError().obj?.objects("Items").orEmpty().mapNotNull { library ->
            val id = library.str("ItemId") ?: return@mapNotNull null
            val rule = library.obj("LibraryOptions")?.let(::resumeRule) ?: return@mapNotNull null
            id to rule
        }.toMap()
    }

    private fun resumeRule(options: JsonObject): WatchedRule.MediaBrowser? = WatchedRule.MediaBrowser(
        minResumePct = options.int("MinResumePct") ?: return null,
        maxResumePct = options.int("MaxResumePct") ?: return null,
        minResumeDurationSeconds = options.int("MinResumeDurationSeconds") ?: return null,
    )

    /**
     * The user data of [item] as a playback left at [position] leaves it, written directly: no session, so no play is
     * counted and nothing is announced.
     */
    suspend fun writePlayState(item: MediaItem, position: Duration, played: Boolean, lastPlayedAt: Instant) {
        postUserData(item, JellyfinTime.msToTicks(position.inWholeMilliseconds), played, lastPlayedAt)
    }

    /**
     * Continue Watching membership on this API is a non-zero `PlaybackPositionTicks` alone, never `Played`. Marking
     * played normally zeroes it, but a replayed stale progress report or another client can leave a position behind
     * and pin the row forever, so the postcondition is checked on the returned user data and repaired when broken.
     * Folders report 0 while the server resets their children, so they never need the repair.
     *
     * With [playedAt] the server counts one play more, last played then; without it, it only makes sure there is one. A
     * repair that fails then is let go: the play is counted, and another try would count it again.
     */
    suspend fun markWatched(item: MediaItem, playedAt: Instant? = null) {
        // `yyyyMMddHHmmss` in UTC: Emby takes no other form, Jellyfin this one too.
        val date = playedAt?.let { listOf("DatePlayed" to it.toString().take(DATE_AND_TIME_LENGTH).filter(Char::isDigit)) }.orEmpty()
        val response = core.post(core.paths.playedItem(item.id), userQuery + date).throwIfError()
        val positionMs = JellyfinTime.ticksToMs(response.obj?.long("PlaybackPositionTicks"))
        if (positionMs == null || positionMs <= 0) return
        Log.d(TAG) { "Item stayed resumable after mark-played; clearing its resume position" }
        try {
            postUserData(item, positionTicks = 0, played = true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (playedAt == null) throw e
            Log.w(TAG, e) { "the resume position of ${item.id} stayed" }
        }
    }

    /** Emby marks an item unplayed when `Played` is left out, so it is always sent. */
    private suspend fun postUserData(item: MediaItem, positionTicks: Long, played: Boolean, lastPlayedAt: Instant? = null) {
        core.post(
            core.paths.userItemData(item.id),
            userQuery,
            buildJsonObject {
                put("PlaybackPositionTicks", JsonPrimitive(positionTicks))
                put("Played", JsonPrimitive(played))
                if (lastPlayedAt != null) put("LastPlayedDate", JsonPrimitive(lastPlayedAt.toString()))
            },
        ).throwIfError()
    }

    suspend fun markUnwatched(item: MediaItem) {
        core.delete(core.paths.playedItem(item.id), userQuery).throwIfError()
    }

    /**
     * Emby only: hides the row from `/Users/{uid}/Items/Resume` and keeps the resume position; new playback clears
     * the flag server-side. Jellyfin has no such route.
     */
    suspend fun removeFromContinueWatching(item: MediaItem) {
        if (!core.dialect.supportsContinueWatchingRemoval) {
            throw UnsupportedOperationException("${core.dialect.productName} does not support removing items from Continue Watching.")
        }
        core.post(core.paths.hideFromResume(item.id), listOf("Hide" to "true")).throwIfError()
    }

    /** The API stores only like/dislike: negative clears, 6 and up likes, the rest dislikes. */
    suspend fun rate(item: MediaItem, rating: Double) {
        val path = core.paths.itemRating(item.id)
        val response = if (rating < 0) {
            core.delete(path, userQuery)
        } else {
            core.post(path, userQuery + ("Likes" to (rating >= 6.0).toString()))
        }
        response.throwIfError()
    }

    suspend fun setFavorite(item: MediaItem, isFavorite: Boolean) = setItemFavorite(item.id, isFavorite)

    /** The per-user `IsFavorite` flag of [itemId]: items and Live TV channels alike. */
    suspend fun setItemFavorite(itemId: String, isFavorite: Boolean) {
        val path = core.paths.favoriteItem(itemId)
        val response = if (isFavorite) core.post(path, userQuery) else core.delete(path, userQuery)
        response.throwIfError()
    }

    private companion object {
        /** `2026-12-01T10:00:00`. */
        const val DATE_AND_TIME_LENGTH = 19
        const val TAG = "JellyfinWatchState"
    }
}
