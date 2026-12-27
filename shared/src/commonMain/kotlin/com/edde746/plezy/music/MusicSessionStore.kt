package com.edde746.plezy.music

import com.edde746.plezy.data.music.MusicSession
import com.edde746.plezy.data.music.MusicSessionRepository
import com.edde746.plezy.jellyfin.JellyfinImageAbsolutizer
import com.edde746.plezy.log.Log
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.fromJson
import com.edde746.plezy.model.toJson
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/** What rebuilds a parked music session on the next launch. Volume isn't in it: it is a setting of its own. */
data class MusicSessionSnapshot(val queue: MusicQueueState, val playContext: MusicPlayContext?, val position: Duration)

/**
 * The profile's last music session over [MusicSessionRepository]. [save] writes the session with the tracks that changed
 * since the last one and runs on queue-shape and mode changes only; [updateProgress] is the cheap cursor and playhead
 * write for track changes, pauses and the throttled position tick. A malformed session is discarded whole: a restore
 * never makes a half-valid one.
 */
class MusicSessionStore(
    private val repository: MusicSessionRepository,
    private val profileId: String,
    private val clock: Clock = Clock.System,
) {
    // One write at a time, each against what the one before stored.
    private val lock = Mutex()

    // The queue's items as the database has them; null when that isn't known.
    private var stored: List<MediaItem>? = null

    suspend fun save(snapshot: MusicSessionSnapshot) = lock.withLock {
        val queue = snapshot.queue
        val before = stored
        stored = null
        repository.save(
            MusicSession(
                profileId = profileId,
                orderJson = queue.order.joinToString(",", "[", "]"),
                cursor = queue.cursor,
                shuffled = queue.shuffled,
                repeatMode = queue.repeatMode.id,
                contextTitle = snapshot.playContext?.title,
                contextKind = snapshot.playContext?.kind?.id,
                positionMs = snapshot.position.inWholeMilliseconds.coerceAtLeast(0),
                updatedAt = clock.now().toEpochMilliseconds(),
            ),
            trackCount = queue.items.size,
            changedTracks = queue.items.indices.filter { queue.items[it] !== before?.getOrNull(it) },
        ) { queue.items[it].toJson().toString() }
        stored = queue.items
    }

    /** Moves the stored cursor and playhead. */
    suspend fun updateProgress(cursor: Int, position: Duration) = lock.withLock {
        repository.updateProgress(
            profileId,
            cursor = cursor,
            positionMs = position.inWholeMilliseconds.coerceAtLeast(0),
            updatedAt = clock.now().toEpochMilliseconds(),
        )
    }

    suspend fun load(): MusicSessionSnapshot? = lock.withLock {
        // Null for a track that doesn't read.
        val (row, tracks) = repository.load(profileId) { json ->
            try {
                MediaItem.fromJson(Json.parseToJsonElement(json).jsonObject)
            } catch (e: Exception) {
                Log.w(TAG, e) { "A malformed track in the persisted music session" }
                null
            }
        } ?: return null
        val items = tracks.filterNotNull()
        if (items.size < tracks.size) return null
        val order = try {
            Json.parseToJsonElement(row.orderJson).jsonArray.map { it.jsonPrimitive.int }
        } catch (e: Exception) {
            Log.w(TAG, e) { "Discarding a malformed persisted music session" }
            return null
        }
        val repeatMode = MusicRepeatMode.entries.firstOrNull { it.id == row.repeatMode } ?: return null
        val contextKind = row.contextKind?.let { id -> MusicPlayContextKind.entries.firstOrNull { it.id == id } }
        stored = items
        MusicSessionSnapshot(
            queue = MusicQueueState(items, order, row.cursor, row.shuffled, repeatMode),
            playContext = if (row.contextTitle != null && contextKind != null) MusicPlayContext(row.contextTitle, contextKind) else null,
            position = row.positionMs.coerceAtLeast(0).milliseconds,
        )
    }

    /** Returns once every write asked for before is done: another store of this profile may load what they left. */
    suspend fun settle() = lock.withLock {}

    suspend fun clear() = lock.withLock {
        stored = null
        repository.deleteForProfile(profileId)
    }

    companion object {
        private const val TAG = "MusicSessionStore"
        private const val TOKEN = "api_key"

        /**
         * Gives each queue an earlier release saved whole a row per track, without Jellyfin's and Emby's `api_key` token
         * in the image URLs: those releases saved it there, and the images load without it. A session whose queue doesn't
         * parse goes.
         */
        suspend fun splitWholeQueues(repository: MusicSessionRepository) = repository.splitWholeQueues { whole ->
            try {
                Json.parseToJsonElement(whole).jsonArray.map { stripTokens(it).toString() }
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, e) { "Discarding a malformed persisted music session" }
                null
            }
        }

        private fun stripTokens(element: JsonElement): JsonElement = when (element) {
            is JsonObject -> JsonObject(element.mapValues { stripTokens(it.value) })
            is JsonArray -> JsonArray(element.map(::stripTokens))
            is JsonPrimitive -> {
                val text = element.content
                val tokenedUrl = element.isString && TOKEN in text && (text.startsWith("http://") || text.startsWith("https://"))
                if (tokenedUrl) JsonPrimitive(JellyfinImageAbsolutizer.removeQueryParam(text, TOKEN)) else element
            }
        }
    }
}
