package com.edde746.plezy.data.watch

import com.edde746.plezy.data.Db
import com.edde746.plezy.data.Tx
import com.edde746.plezy.data.db.Offline_watch_progress
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.model.buildGlobalKey
import com.edde746.plezy.servers.OfflineWatchAction
import com.edde746.plezy.servers.OfflineWatchActionType
import com.edde746.plezy.servers.OfflineWatchQueue
import com.edde746.plezy.servers.OfflineWatchRevision

/**
 * Watch progress and watched/unwatched marks made offline, per profile, server and client scope, replayed to their
 * servers oldest first ([pendingActions]).
 *
 * Per item (global key), profile and client scope there is one progress action for each playback that finished, and at
 * most one for a position after them, merged on every update ([upsertProgress]); a manual mark replaces every action of
 * the item there ([insertMark]). Replay snapshots a row's revision ([OfflineWatchRevision.revision], its `updatedAt`)
 * and settles it only while the row still has that revision ([deleteIfUnchanged], [recordFailedAttemptIfUnchanged]), so
 * an update made during replay is never lost.
 */
class OfflineWatchRepository internal constructor(private val db: Db) : OfflineWatchQueue {
    /**
     * Queues playback progress of the item, merged into the position already queued for it in the same profile and
     * client scope; a finished playback queued there stays as it is. [shouldMarkWatched]: the caller's decision that
     * the server counts [viewOffsetMs] as watched ([com.edde746.plezy.model.WatchedRule]).
     *
     * A merge keeps the row and moves its revision past the previous one even within one clock millisecond; its retry
     * history goes, being the failed revision's.
     */
    override suspend fun upsertProgress(
        profileId: String?,
        serverId: ServerId,
        clientScopeId: String?,
        itemId: String,
        viewOffsetMs: Long,
        durationMs: Long?,
        shouldMarkWatched: Boolean,
        trackersTold: Boolean,
        watchCounted: Boolean,
        playback: Long?,
    ): OfflineWatchRevision {
        val globalKey = buildGlobalKey(serverId, itemId)
        return db.write {
            val now = now()
            val existing = positions(globalKey, profileId, clientScopeId)
            val keep = existing.firstOrNull()
            if (keep != null) {
                val revision = maxOf(now, keep.updated_at + 1)
                q.offlineWatchQueries.updateProgress(viewOffsetMs, durationMs, shouldMarkWatched, trackersTold, watchCounted, playback, revision, keep.id)
                val duplicates = existing.drop(1).map { it.id }
                if (duplicates.isNotEmpty()) q.offlineWatchQueries.deleteByIds(duplicates)
                return@write OfflineWatchRevision(keep.id, revision)
            }
            insert(
                profileId, serverId, clientScopeId, itemId, globalKey, OfflineWatchActionType.PROGRESS, viewOffsetMs, durationMs, shouldMarkWatched, now,
                trackersTold, watchCounted, playback,
            )
        }
    }

    /**
     * Queues a manual watched or unwatched mark ([type] is not [OfflineWatchActionType.PROGRESS]), replacing every
     * action queued for the item in the same profile and client scope. A watched one leaves the finished playbacks there
     * and adds nothing to them, which mark the item watched as they are replayed: the answer is the last one's.
     */
    override suspend fun insertMark(
        profileId: String?,
        serverId: ServerId,
        clientScopeId: String?,
        itemId: String,
        type: OfflineWatchActionType,
    ): OfflineWatchRevision {
        require(type != OfflineWatchActionType.PROGRESS) { "A mark is watched or unwatched" }
        val globalKey = buildGlobalKey(serverId, itemId)
        return db.write {
            val (finished, conflicting) = itemActions(globalKey, profileId, clientScopeId)
                .partition { type == OfflineWatchActionType.WATCHED && it.should_mark_watched }
            if (conflicting.isNotEmpty()) q.offlineWatchQueries.deleteByIds(conflicting.map { it.id })
            finished.lastOrNull()?.let { return@write OfflineWatchRevision(it.id, it.updated_at) }
            insert(profileId, serverId, clientScopeId, itemId, globalKey, type, null, null, false, now())
        }
    }

    /**
     * Drops the item's queued position of the user of [clientScopeId] (without a scope [profileId]'s unscoped one), and
     * with [marks] and [finished] the marks and finished playbacks too; returns how many rows went. A later watch state
     * supersedes them: replaying a position would move the resume point that state cleared.
     */
    override suspend fun deleteSuperseded(
        profileId: String?,
        serverId: ServerId,
        clientScopeId: String?,
        itemId: String,
        marks: Boolean,
        finished: Boolean,
    ): Int = db.write {
        val globalKey = buildGlobalKey(serverId, itemId)
        val rows = if (clientScopeId == null) {
            itemActions(globalKey, profileId, null)
        } else {
            q.offlineWatchQueries.selectForScope(globalKey, clientScopeId).executeAsList()
        }
        val stale = rows
            .filter {
                when {
                    it.should_mark_watched -> finished
                    it.action_type == OfflineWatchActionType.PROGRESS.id -> true
                    else -> marks
                }
            }
            .map { it.id }
        if (stale.isNotEmpty()) q.offlineWatchQueries.deleteByIds(stale)
        stale.size
    }

    /** Whether the item has any queued action in the profile and client scope. */
    override suspend fun hasActions(profileId: String?, serverId: ServerId, clientScopeId: String?, itemId: String): Boolean =
        db.read { offlineWatchQueries.selectForItem(buildGlobalKey(serverId, itemId), profileId, clientScopeId).executeAsList() }.isNotEmpty()

    /**
     * The actions of each of [globalKeys] that has any, newest revision first (then the later row), only [profileId]'s
     * when given. A key in [clientScopeIdsByGlobalKey] keeps only the actions made in its scope there (an empty scope
     * is the same as none).
     */
    override suspend fun actionsForKeys(
        globalKeys: Set<String>,
        profileId: String?,
        clientScopeIdsByGlobalKey: Map<String, String?>,
    ): Map<String, List<OfflineWatchAction>> {
        if (globalKeys.isEmpty()) return emptyMap()
        // Filtered here: a library's keys can outnumber the variables a statement binds (999 on older Androids).
        val rows = db.read { offlineWatchQueries.selectNewestFirst(profileId).executeAsList() }
        val result = LinkedHashMap<String, MutableList<OfflineWatchAction>>()
        for (row in rows) {
            if (row.global_key !in globalKeys) continue
            if (row.global_key in clientScopeIdsByGlobalKey &&
                row.client_scope_id.orNullIfEmpty() != clientScopeIdsByGlobalKey[row.global_key].orNullIfEmpty()
            ) {
                continue
            }
            result.getOrPut(row.global_key) { mutableListOf() } += row.toModel()
        }
        return result
    }

    /** [profileId]'s queued actions, oldest first: replay order. */
    override suspend fun pendingActions(profileId: String): List<OfflineWatchAction> =
        db.read { offlineWatchQueries.selectPendingForProfile(profileId).executeAsList() }.map { it.toModel() }

    /** Deletes the action if it still has [revision]; returns whether it did. */
    override suspend fun deleteIfUnchanged(rowId: Long, revision: Long): Boolean = db.write {
        if (q.offlineWatchQueries.selectById(rowId).executeAsOneOrNull()?.updated_at != revision) return@write false
        q.offlineWatchQueries.deleteByIds(listOf(rowId))
        true
    }

    /**
     * Settles an action its server took: deletes it if it still has [revision] (returns whether it did), and notes the
     * replay on the profile's other actions of the item. With [countedPlayback] (the server counted a position of it as
     * its play) what that playback queued in the row meanwhile counts none: a position is marked so, a finish goes.
     */
    override suspend fun acknowledge(rowId: Long, revision: Long, countedPlayback: Long?): Boolean = db.write {
        val row = q.offlineWatchQueries.selectById(rowId).executeAsOneOrNull() ?: return@write false
        val unchanged = row.updated_at == revision
        val counted = countedPlayback != null && row.playback == countedPlayback
        if (unchanged || (counted && row.should_mark_watched)) {
            q.offlineWatchQueries.deleteByIds(listOf(rowId))
        } else if (counted) {
            q.offlineWatchQueries.setCounted(rowId)
        }
        q.offlineWatchQueries.followReplay(now(), row.global_key, row.profile_id)
        unchanged
    }

    /**
     * Counts a failed replay of the action and records [error] (null clears it), if it still has [revision]; returns
     * whether it did.
     */
    override suspend fun recordFailedAttemptIfUnchanged(rowId: Long, revision: Long, error: String?): Boolean = db.write {
        if (q.offlineWatchQueries.selectById(rowId).executeAsOneOrNull()?.updated_at != revision) return@write false
        q.offlineWatchQueries.recordSyncAttempt(error, rowId)
        true
    }

    /**
     * Gives [profileId] the actions queued before profiles existed (no profile), so watch progress made offline then
     * isn't stranded. An empty id does nothing.
     */
    override suspend fun adoptLegacyActions(profileId: String) {
        if (profileId.isEmpty()) return
        db.write { q.offlineWatchQueries.adoptLegacy(profileId) }
    }

    /** Drops a removed profile's queued actions. */
    suspend fun deleteForProfile(profileId: String) {
        db.write { q.offlineWatchQueries.deleteForProfile(profileId) }
    }

    /** Drops every queued action (a full sign-out). */
    override suspend fun clearAll() {
        db.write { q.offlineWatchQueries.deleteAll() }
    }

    /** The item's actions in the profile and client scope (nulls matching nulls), oldest row first. */
    private fun Tx.itemActions(globalKey: String, profileId: String?, clientScopeId: String?): List<Offline_watch_progress> =
        q.offlineWatchQueries.selectForItem(globalKey, profileId, clientScopeId).executeAsList()

    /** Those of [itemActions] that are a position short of watched: one, but for what an earlier release left. */
    private fun Tx.positions(globalKey: String, profileId: String?, clientScopeId: String?): List<Offline_watch_progress> =
        itemActions(globalKey, profileId, clientScopeId).filter { it.action_type == OfflineWatchActionType.PROGRESS.id && !it.should_mark_watched }

    private fun Tx.insert(
        profileId: String?,
        serverId: ServerId,
        clientScopeId: String?,
        itemId: String,
        globalKey: String,
        type: OfflineWatchActionType,
        viewOffsetMs: Long?,
        durationMs: Long?,
        shouldMarkWatched: Boolean,
        now: Long,
        trackersTold: Boolean = false,
        watchCounted: Boolean = false,
        playback: Long? = null,
    ): OfflineWatchRevision {
        q.offlineWatchQueries.insertAction(
            profileId, serverId.value, clientScopeId, itemId, globalKey, type.id, viewOffsetMs, durationMs, shouldMarkWatched, now, now, trackersTold,
            watchCounted, playback,
        )
        return OfflineWatchRevision(q.offlineWatchQueries.lastInsertId().executeAsOne(), now)
    }
}

private fun String?.orNullIfEmpty(): String? = if (isNullOrEmpty()) null else this

private fun Offline_watch_progress.toModel() = OfflineWatchAction(
    rowId = id,
    profileId = profile_id,
    serverId = ServerId(server_id),
    clientScopeId = client_scope_id,
    itemId = rating_key,
    type = OfflineWatchActionType.entries.firstOrNull { it.id == action_type }
        ?: throw IllegalArgumentException("Unknown offline watch action '$action_type'"),
    viewOffsetMs = view_offset,
    durationMs = duration,
    shouldMarkWatched = should_mark_watched,
    createdAt = created_at,
    updatedAt = updated_at,
    syncAttempts = sync_attempts.toInt(),
    lastError = last_error,
    trackersTold = trackers_told,
    watchCounted = watch_counted,
    replayedAt = replayed_at,
    playback = playback,
)
