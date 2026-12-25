package com.edde746.plezy.catalog

import com.edde746.plezy.log.Log
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.servers.KeyedLoads
import kotlin.concurrent.Volatile
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One snapshot page of watchlist membership: each group holds every key form of one watchlist entry. */
data class WatchlistKeyPage(val groups: List<List<String>>, val hasMore: Boolean)

/**
 * The watchlist half of [CatalogSource] for sources with a user watchlist: a session-long membership snapshot and
 * optimistic mutations. Subclasses supply key derivation, the snapshot page fetch and the mutation call.
 *
 * The snapshot maps every key form of an entry to the entry's whole key group, so a mutation carrying only some of the
 * entry's id forms (a media-detail remove works from server ids, without Trakt's trakt/slug) still drops the whole
 * entry; with a flat key set the sibling keys survived and membership stayed true for the session.
 */
abstract class CatalogWatchlistMachinery : CatalogSource {
    /** Log prefix naming the source and its list, e.g. `Trakt: watchlist`. */
    protected abstract val watchlistLogLabel: String

    /** Snapshot page size. */
    protected abstract val watchlistPageLimit: Int

    /** Pages read before the snapshot is truncated (and the truncation logged). */
    protected abstract val watchlistMaxPages: Int

    /** One snapshot page as key groups, one group per entry. [page] starts at 1. */
    protected abstract suspend fun fetchWatchlistKeyPage(page: Int, limit: Int): WatchlistKeyPage

    /**
     * The API mutation for the resolved [ids]. The snapshot is loaded once per session, so a remove must not trust it:
     * where the service's delete takes more than the watchlist entry with it, re-read the entry first, leave anything
     * no longer on the watchlist alone, and call [reloadWatchlistSnapshot].
     */
    protected abstract suspend fun performWatchlistMutation(kind: MediaKind, ids: CatalogItemIds, add: Boolean)

    /**
     * The concrete ids the mutation needs (MAL maps external ids to a MAL id). Throws when the item cannot exist in
     * this source's domain. Default: [ids] unchanged.
     */
    protected open suspend fun resolveWatchlistMutationIds(kind: MediaKind, ids: CatalogItemIds): CatalogItemIds = ids

    /**
     * Whether the entry of [group] is the title [keys] (its [membershipKeysFor]) name, given that they share one. For a
     * source whose entries can share ids and still be different titles.
     */
    protected open fun isEntryOf(group: Set<String>, keys: List<String>): Boolean = true

    override val supportsWatchlist: Boolean get() = true

    /** A loaded snapshot; [generation] changes only when a load replaces it, never on a mutation. */
    private class Snapshot(val generation: Long, val groups: Map<String, Set<String>>)

    @Volatile
    private var snapshot: Snapshot? = null
    private var generations = 0L
    private val snapshotLock = Mutex()
    private val loads = KeyedLoads<Unit, Unit>(memoize = false)

    /** Changes made with no snapshot to put them in: what a load read before one is out of date. */
    private var unseenChanges = 0

    @Volatile
    private var disposed = false
    private val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    private val mutations = MutableSharedFlow<Unit>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    override val watchlistChanges: Flow<Unit> = changes.asSharedFlow()

    override val watchlistMutations: Flow<Unit> = mutations.asSharedFlow()

    private fun notifyMutated() {
        if (disposed) return
        changes.tryEmit(Unit)
        mutations.tryEmit(Unit)
    }

    override suspend fun ensureWatchlistLoaded() {
        if (snapshot == null) loads.run(Unit) { loadSnapshot() }
    }

    private suspend fun loadSnapshot() {
        if (snapshot != null) return
        val changesBefore = snapshotLock.withLock { unseenChanges }
        val groups = HashMap<String, Set<String>>()
        try {
            var page = 1
            while (true) {
                val result = fetchWatchlistKeyPage(page, watchlistPageLimit)
                for (group in result.groups) {
                    val shared = group.toSet()
                    for (key in shared) groups[key] = shared
                }
                if (!result.hasMore) break
                if (page >= watchlistMaxPages) {
                    Log.w(TAG) { "$watchlistLogLabel snapshot truncated at ${groups.size} keys ($page pages)" }
                    break
                }
                page++
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, e) { "$watchlistLogLabel snapshot load failed" }
            return
        }
        val current = snapshotLock.withLock {
            (unseenChanges == changesBefore).also { if (it) snapshot = Snapshot(++generations, groups) }
        }
        if (!current) return loadSnapshot()
        if (!disposed) changes.tryEmit(Unit)
    }

    /** Drops the snapshot and loads it afresh, for a source that found the service disagreeing with it. */
    protected suspend fun reloadWatchlistSnapshot() {
        snapshotLock.withLock { snapshot = null }
        ensureWatchlistLoaded()
    }

    override fun isOnWatchlist(kind: MediaKind, ids: CatalogItemIds): Boolean? {
        val groups = snapshot?.groups ?: return null
        val keys = membershipKeysFor(kind, ids)
        return keys.any { key -> groups[key]?.let { isEntryOf(it, keys) } == true }
    }

    override suspend fun addToWatchlist(kind: MediaKind, ids: CatalogItemIds) = mutateWatchlist(kind, ids, add = true)

    override suspend fun removeFromWatchlist(kind: MediaKind, ids: CatalogItemIds) = mutateWatchlist(kind, ids, add = false)

    private suspend fun mutateWatchlist(kind: MediaKind, ids: CatalogItemIds, add: Boolean) {
        val resolved = resolveWatchlistMutationIds(kind, ids)
        val keys = membershipKeysFor(kind, resolved)
        // A snapshot still loading would land pages read before this change.
        ensureWatchlistLoaded()

        // Optimistic: flip the snapshot first so the UI toggles at once; revert on failure.
        var generation: Long? = null
        var unseen = false
        var addedGroup: Set<String>? = null
        var removedGroups: List<Set<String>> = emptyList()
        snapshotLock.withLock {
            val current = snapshot
            if (current == null) {
                unseen = true
                return@withLock
            }
            if (keys.isEmpty()) return@withLock
            val groups = current.groups.toMutableMap()
            if (add) {
                val group = keys.toSet()
                for (key in group) groups[key] = group
                addedGroup = group
            } else {
                removedGroups = groups.values.distinct().filter { group -> keys.any(group::contains) && isEntryOf(group, keys) }
                if (removedGroups.isEmpty()) return@withLock
                dropGroups(groups, removedGroups)
            }
            snapshot = Snapshot(current.generation, groups)
            generation = current.generation
        }
        if (generation != null) notifyMutated()

        try {
            performWatchlistMutation(kind, resolved, add)
        } catch (e: Throwable) {
            if (generation != null && revert(generation, addedGroup, removedGroups)) notifyMutated()
            throw e
        }
        if (unseen) {
            snapshotLock.withLock {
                unseenChanges++
                snapshot = null
            }
        }
        // The optimistic notify (none without a snapshot, or when the snapshot already agreed) reached listeners
        // before the service had the change; listeners that read the service itself hear it now.
        notifyMutated()
    }

    /** Undoes an optimistic flip unless a load replaced the snapshot meanwhile; whether anything was undone. */
    private suspend fun revert(generation: Long?, addedGroup: Set<String>?, removedGroups: List<Set<String>>): Boolean =
        withContext(NonCancellable) {
            snapshotLock.withLock {
                val current = snapshot?.takeIf { it.generation == generation } ?: return@withLock false
                val groups = current.groups.toMutableMap()
                if (addedGroup != null) dropGroups(groups, listOf(addedGroup))
                for (group in removedGroups) for (key in group) groups[key] = group
                snapshot = Snapshot(current.generation, groups)
                true
            }
        }

    /** Call from the subclass's [dispose]; later loads and mutations no longer emit [watchlistChanges]. */
    protected fun disposeWatchlistMachinery() {
        disposed = true
    }

    private companion object {
        const val TAG = "CatalogWatchlist"

        /** Takes the entry groups [dropped] out of [groups]; a key another entry holds too is that one's from now on. */
        fun dropGroups(groups: MutableMap<String, Set<String>>, dropped: List<Set<String>>) {
            val kept = groups.values.distinct().filter { group -> dropped.none { it == group } }
            for (key in dropped.flatten()) {
                val other = kept.lastOrNull { key in it }
                if (other != null) groups[key] = other else groups.remove(key)
            }
        }
    }
}
