package com.edde746.plezy.servers

import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.model.buildGlobalKey

/** A queued offline watch action's kind; [id] is the persisted token. */
enum class OfflineWatchActionType(val id: String) {
    WATCHED("watched"),
    UNWATCHED("unwatched"),
    PROGRESS("progress"),
}

/**
 * One queued offline watch action, waiting to replay to its server.
 *
 * [profileId] is the local profile that owns it (null: queued before profiles existed). [clientScopeId] is the
 * user-scoped client namespace it replays through (a Jellyfin `"{machineId}/{userId}"`, a Plex profile scope), null
 * for the public one. [updatedAt] (epoch ms) doubles as the row's revision: every merge advances it, so a write
 * replayed from an older revision can tell the row changed meanwhile. Offsets and durations are milliseconds.
 */
data class OfflineWatchAction(
    val rowId: Long,
    val profileId: String?,
    val serverId: ServerId,
    val clientScopeId: String?,
    val itemId: String,
    val type: OfflineWatchActionType,
    val viewOffsetMs: Long? = null,
    val durationMs: Long? = null,
    /** A progress action that crossed the watched threshold: a playback that finished. */
    val shouldMarkWatched: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
    val syncAttempts: Int = 0,
    val lastError: String? = null,
    /** A progress action whose playback the trackers followed themselves. */
    val trackersTold: Boolean = false,
    /** Queued by a playback whose watch was queued before or its server had: it counts no play. */
    val watchCounted: Boolean = false,
    /** When an earlier action of the item was replayed since: the server's last play up to then can be that replay's. */
    val replayedAt: Long? = null,
    /** The playback a progress action was last queued by, a number of its own; null when an earlier version queued it. */
    val playback: Long? = null,
) {
    val globalKey: String get() = buildGlobalKey(serverId, itemId)
}

/** Where an action was queued: its row and revision, and the profile and scope it was stamped with. */
data class QueuedOfflineWatchAction(val clientScopeId: String?, val profileId: String?, val rowId: Long, val revision: Long)

/** A row's id and revision after a queue write. */
data class OfflineWatchRevision(val rowId: Long, val revision: Long)

/**
 * The persisted queue of offline watch actions. "Same item" below means the same global key, profile id and client
 * scope id, nulls matching nulls. Each write is atomic.
 */
interface OfflineWatchQueue {
    /**
     * Merges into the item's progress row that isn't watched yet, or inserts one (revision = now). A row queued with
     * [shouldMarkWatched] is one finished playback and never changes. A merge overwrites offset, duration,
     * [shouldMarkWatched], [trackersTold], [watchCounted], [playback], profile and scope, resets the attempts, the error
     * and [OfflineWatchAction.replayedAt], and advances the revision to `max(now, previous + 1)`; duplicate unfinished
     * rows of the item are deleted.
     */
    suspend fun upsertProgress(
        profileId: String?,
        serverId: ServerId,
        clientScopeId: String?,
        itemId: String,
        viewOffsetMs: Long,
        durationMs: Long?,
        shouldMarkWatched: Boolean,
        trackersTold: Boolean = false,
        watchCounted: Boolean = false,
        playback: Long? = null,
    ): OfflineWatchRevision

    /**
     * Deletes every action of the same item (opposite mark and progress alike), then inserts [type] (revision = now). A
     * watched mark leaves the item's finished playbacks, each a play of its own, and adds nothing to them: the answer is
     * the last one's row.
     */
    suspend fun insertMark(
        profileId: String?,
        serverId: ServerId,
        clientScopeId: String?,
        itemId: String,
        type: OfflineWatchActionType,
    ): OfflineWatchRevision

    /**
     * Deletes the item's position, a later watch state of it superseding that, and with [marks] and [finished] its marks
     * and finished playbacks too. They are the user's of [clientScopeId], whichever profile queued them; without a scope
     * [profileId]'s unscoped ones. Returns how many were deleted.
     */
    suspend fun deleteSuperseded(
        profileId: String?,
        serverId: ServerId,
        clientScopeId: String?,
        itemId: String,
        marks: Boolean = false,
        finished: Boolean = false,
    ): Int

    /** Whether the same item has any action, mark or progress. */
    suspend fun hasActions(profileId: String?, serverId: ServerId, clientScopeId: String?, itemId: String): Boolean

    /**
     * The actions of [globalKeys], newest revision first (then highest row id). [profileId] non-null: only that profile's
     * (a null profile id matches nothing then). A key present in [clientScopeIdsByGlobalKey] keeps only actions whose
     * scope equals the mapped one, null and empty being equal. Keys without actions are absent.
     */
    suspend fun actionsForKeys(
        globalKeys: Set<String>,
        profileId: String?,
        clientScopeIdsByGlobalKey: Map<String, String?> = emptyMap(),
    ): Map<String, List<OfflineWatchAction>>

    /** [profileId]'s actions in queue order (oldest created first). */
    suspend fun pendingActions(profileId: String): List<OfflineWatchAction>

    /** Deletes the row if it still has [revision]; whether it did. */
    suspend fun deleteIfUnchanged(rowId: Long, revision: Long): Boolean

    /**
     * The row's action reached its server: as [deleteIfUnchanged], and the profile's other actions of the item follow a
     * replay made now ([OfflineWatchAction.replayedAt]). The server counted a position of [countedPlayback] as its play:
     * what that playback queued meanwhile, in whichever scope, counts none ([OfflineWatchAction.watchCounted]).
     */
    suspend fun acknowledge(rowId: Long, revision: Long, countedPlayback: Long? = null): Boolean

    /** Counts one failed attempt with [error] if the row still has [revision]; whether it did. */
    suspend fun recordFailedAttemptIfUnchanged(rowId: Long, revision: Long, error: String?): Boolean

    /** Stamps every action without a profile with [profileId]. */
    suspend fun adoptLegacyActions(profileId: String)

    suspend fun clearAll()
}

/** A downloaded item, as the watch-state pull groups it. */
data class DownloadedWatchItem(val serverId: ServerId, val itemId: String, val kind: MediaKind, val parentId: String?) {
    val globalKey: String get() = buildGlobalKey(serverId, itemId)
}

/** What offline watch state reads from the downloads. */
interface OfflineWatchDownloads {
    /** The client scope [profileId] owns the download of [globalKey] under; null when not downloaded or unscoped. */
    suspend fun downloadedClientScopeId(profileId: String?, globalKey: String): String?

    /** The downloads [profileId] owns, after adopting downloads made before profiles existed into it. */
    suspend fun ownedDownloads(profileId: String): List<DownloadedWatchItem>

    /** A show's downloaded episodes, any order. */
    suspend fun downloadedEpisodesForShow(showGlobalKey: String): List<MediaItem>

    /**
     * The active profile has a finished download of [globalKey]; for a show or season, of an episode of it. Waits until
     * the profile's downloads are read, at the start and after a switch.
     */
    suspend fun isDownloaded(globalKey: String): Boolean

    /** The ids of [profileId]'s downloaded episodes of the show or season [containerId]. */
    suspend fun downloadedEpisodes(profileId: String?, serverId: ServerId, containerId: String): List<String>

    /** The downloaded metadata of [globalKey], parents filled; null when not downloaded. */
    suspend fun metadata(globalKey: String): MediaItem?

    /** Deletes the download of [globalKey] if it may go once [profileId], still the active one, watched it, telling the user it went. */
    suspend fun deleteWatchedDownload(globalKey: String, profileId: String?)
}
