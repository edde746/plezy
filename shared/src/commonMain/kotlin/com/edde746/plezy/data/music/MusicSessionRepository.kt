package com.edde746.plezy.data.music

import com.edde746.plezy.data.Db
import com.edde746.plezy.data.Tx
import com.edde746.plezy.data.db.Music_sessions
import com.edde746.plezy.data.db.SelectByProfile
import com.edde746.plezy.data.PIECE_CHARACTERS
import com.edde746.plezy.data.readInPieces

/** A profile's last music session but its queue's tracks, restored paused on the next launch. */
data class MusicSession(
    val profileId: String,
    /** The play order, a JSON array of indexes into the queue (a permutation of it while shuffled). */
    val orderJson: String,
    /** The playing position in the play order. */
    val cursor: Int,
    val shuffled: Boolean,
    /** `off`, `all` or `one`. */
    val repeatMode: String,
    /** What the queue was started from (an album, a playlist), for its title. */
    val contextTitle: String?,
    val contextKind: String?,
    val positionMs: Long,
    /** Epoch milliseconds. */
    val updatedAt: Long,
)

/**
 * Each profile's last music session, written through during playback and dropped when the user ends the session or
 * the profile goes.
 */
class MusicSessionRepository internal constructor(private val db: Db) {
    /** The profile's session and its queue's tracks, each as [track] reads its JSON. */
    suspend fun <T> load(profileId: String, track: (String) -> T): Pair<MusicSession, List<T>>? = db.read {
        musicSessionQueries.selectByProfile(profileId).executeAsOneOrNull()?.let { session ->
            session.toModel() to musicSessionQueries.selectTracks(PIECE_CHARACTERS, profileId).executeAsList().map { row ->
                val json = row.item_json.ifEmpty {
                    readInPieces { start, length ->
                        musicSessionQueries.selectTrackPiece("$start", "$length", profileId, row.position).executeAsOne()
                    }
                }
                track(json)
            }
        }
    }

    /**
     * Replaces the profile's session with [session] and a queue of [trackCount] tracks, of which only those at
     * [changedTracks] are written, as [track] has their JSON: the others are stored already.
     */
    suspend fun save(session: MusicSession, trackCount: Int, changedTracks: Iterable<Int>, track: (Int) -> String) {
        db.write {
            q.musicSessionQueries.upsert(
                Music_sessions(
                    profile_id = session.profileId,
                    queue_json = "",
                    order_json = session.orderJson,
                    cursor = session.cursor.toLong(),
                    shuffled = session.shuffled,
                    repeat_mode = session.repeatMode,
                    context_title = session.contextTitle,
                    context_kind = session.contextKind,
                    position_ms = session.positionMs,
                    updated_at = session.updatedAt,
                ),
            )
            for (position in changedTracks) q.musicSessionQueries.upsertTrack(session.profileId, position.toLong(), track(position))
            q.musicSessionQueries.deleteTracksFrom(session.profileId, trackCount.toLong())
        }
    }

    /** Moves the stored session's cursor and playhead, leaving its queue alone; does nothing when none is stored. */
    suspend fun updateProgress(profileId: String, cursor: Int, positionMs: Long, updatedAt: Long) {
        db.write { q.musicSessionQueries.updateProgress(cursor.toLong(), positionMs, updatedAt, profileId) }
    }

    /** Drops the profile's session: the user ended it, or the profile went. */
    suspend fun deleteForProfile(profileId: String) {
        db.write { delete(profileId) }
    }

    /** Drops every profile's session (a full sign-out). */
    suspend fun clearAll() {
        db.write {
            q.musicSessionQueries.deleteAll()
            q.musicSessionQueries.deleteAllTracks()
        }
    }

    /**
     * Gives each queue an earlier release saved whole its row per track, as [split] makes them of its JSON; a session it
     * returns null for goes.
     */
    internal suspend fun splitWholeQueues(split: (String) -> List<String>?) {
        db.write {
            for (profileId in q.musicSessionQueries.selectWholeQueues().executeAsList()) {
                // SQLDelight takes substr's numbers as text, which SQLite reads as the numbers.
                val whole = readInPieces { start, length ->
                    q.musicSessionQueries.selectQueuePiece("$start", "$length", profileId).executeAsOne()
                }
                val tracks = split(whole)
                if (tracks == null) {
                    delete(profileId)
                    continue
                }
                q.musicSessionQueries.deleteTracksFrom(profileId, 0)
                tracks.forEachIndexed { position, track -> q.musicSessionQueries.upsertTrack(profileId, position.toLong(), track) }
                q.musicSessionQueries.clearWholeQueue(profileId)
            }
        }
    }

    private fun Tx.delete(profileId: String) {
        q.musicSessionQueries.deleteForProfile(profileId)
        q.musicSessionQueries.deleteTracksFrom(profileId, 0)
    }
}

private fun SelectByProfile.toModel() = MusicSession(
    profileId = profile_id,
    orderJson = order_json,
    cursor = cursor.toInt(),
    shuffled = shuffled,
    repeatMode = repeat_mode,
    contextTitle = context_title,
    contextKind = context_kind,
    positionMs = position_ms,
    updatedAt = updated_at,
)
