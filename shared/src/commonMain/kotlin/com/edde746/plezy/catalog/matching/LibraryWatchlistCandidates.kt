package com.edde746.plezy.catalog.matching

import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.catalog.CatalogItemIds
import com.edde746.plezy.catalog.CatalogSource
import com.edde746.plezy.log.Log
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.servers.KeyedLoads
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.coroutines.cancellation.CancellationException

private const val TAG = "WatchlistCandidates"

/** A watchlist-capable catalog source paired with a library item's ids in that source's terms. */
data class WatchlistCandidate(val source: CatalogSource, val ids: CatalogItemIds)

/**
 * Which of [sources] can hold library item [itemId] on their watchlist, with the ids each needs for membership and
 * mutation. The item's external ids come from its own server ([client]); each source maps them to its own id forms
 * (MyAnimeList and AniList through the anime mappings, Plex Discover server-side). A source that can't hold the item
 * (non-anime on MyAnimeList, no usable ids) is absent from the answer. A source whose resolution fails is logged,
 * skipped and reported to [onSourceFailed], so one flaky provider doesn't hide the rest and the caller can tell the
 * partial answer from a complete one. A failed external-id fetch throws, as does every source failing.
 */
internal suspend fun resolveWatchlistCandidates(
    client: MediaBackend?,
    itemId: String,
    kind: MediaKind,
    sources: List<CatalogSource>,
    onSourceFailed: (CatalogSource) -> Unit = {},
): List<WatchlistCandidate> {
    if (client == null || sources.isEmpty()) return emptyList()
    val ids = client.fetchExternalIds(itemId)
    if (!ids.hasAny) return emptyList()
    val candidates = ArrayList<WatchlistCandidate>()
    var failures = 0
    var lastFailure: Exception? = null
    for (source in sources) {
        try {
            source.resolveItemIds(kind, ids)?.let { candidates += WatchlistCandidate(source, it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, e) { "Watchlist external-id resolution failed for ${source.id.id}" }
            failures++
            lastFailure = e
            onSourceFailed(source)
        }
    }
    if (failures == sources.size) throw checkNotNull(lastFailure)
    return candidates
}

/**
 * The watchlist candidates of library items for one session, shared by the media detail screen and the item menus so an
 * item fetches its external ids at most once per session; and every surface's watchlist changes, one of a title at a time.
 *
 * [sources] are the connected catalog sources, read when a load starts; only those with a watchlist are asked. The
 * owner calls [invalidate] whenever the sources rebind.
 */
@OptIn(ExperimentalAtomicApi::class)
class LibraryWatchlistCandidates(private val sources: () -> List<CatalogSource>) {
    /** Complete answers by item key; [generation] advances on [invalidate]. */
    private class Cache(val generation: Int, val results: Map<String, List<WatchlistCandidate>>)

    private val cache = AtomicReference(Cache(0, emptyMap()))
    /** By cache generation and item key. */
    private val loads = KeyedLoads<Pair<Int, String>, List<WatchlistCandidate>>(memoize = false)
    private val lock = Mutex()
    /** The membership keys of the titles whose watchlist change runs, by account ([CatalogSource]). */
    private val changing = HashSet<Pair<CatalogSource, String>>()

    /**
     * Every watchlist-capable source item [itemId] on [serverId] exists in, with its ids there. A complete answer is
     * kept for the session; one missing a source that failed to resolve is not (it would hide that source's action for
     * the session), nor is a failure, which throws. A null [client] (the server is offline) answers empty without
     * caching. Concurrent calls for one item share one load.
     */
    suspend fun watchlistCandidatesFor(serverId: ServerId, itemId: String, kind: MediaKind, client: MediaBackend?): List<WatchlistCandidate> {
        val key = itemKey(serverId, itemId)
        val known = cache.load()
        known.results[key]?.let { return it }
        if (client == null) return emptyList()
        return loads.run(known.generation to key) {
            // A load waited for and cancelled leaves this one to start: another may have answered since.
            val now = cache.load()
            now.results[key]?.let { return@run it }
            var complete = true
            resolveWatchlistCandidates(client, itemId, kind, sources().filter { it.supportsWatchlist }) { complete = false }
                .also { if (complete) store(now.generation, key, it) }
        }
    }

    /**
     * The candidates already resolved for item [itemId] on [serverId], or null when not resolved this session. Menus
     * label from this without waiting; empty means no connected source can hold the item.
     */
    fun cachedWatchlistCandidatesFor(serverId: ServerId, itemId: String): List<WatchlistCandidate>? =
        cache.load().results[itemKey(serverId, itemId)]

    /** Drops every resolved answer; loads in flight finish without caching, and later calls start afresh. */
    fun invalidate() {
        while (true) {
            val known = cache.load()
            if (cache.compareAndSet(known, Cache(known.generation + 1, emptyMap()))) return
        }
    }

    /**
     * Has [candidate]'s item end on its source's watchlist ([add]) or off it: an unknown membership loads first (still
     * unknown, the change is sent as asked), and an item already as asked needs no request. False when a change of the
     * title, either way, is already running on that account: nothing was done. API failures propagate to the caller,
     * which owns the user feedback.
     */
    suspend fun mutateWatchlistMembership(kind: MediaKind, candidate: WatchlistCandidate, add: Boolean): Boolean {
        val (source, ids) = candidate
        // A title the source has no key for yet (an anime without its own id) goes by its canonical one.
        val keys = source.membershipKeysFor(kind, ids).ifEmpty { listOf(ids.identityKeyFor(kind)) }.map { source to it }
        if (!lock.withLock { keys.none(changing::contains) && changing.addAll(keys) }) return false
        try {
            if (source.isOnWatchlist(kind, ids) == null) source.ensureWatchlistLoaded()
            if (source.isOnWatchlist(kind, ids) != add) {
                if (add) source.addToWatchlist(kind, ids) else source.removeFromWatchlist(kind, ids)
            }
            return true
        } finally {
            withContext(NonCancellable) { lock.withLock { changing.removeAll(keys) } }
        }
    }

    /** Keeps [candidates] for [key] unless an [invalidate] came after the load started. */
    private fun store(generation: Int, key: String, candidates: List<WatchlistCandidate>) {
        while (true) {
            val known = cache.load()
            if (known.generation != generation) return
            if (cache.compareAndSet(known, Cache(generation, known.results + (key to candidates)))) return
        }
    }

    private fun itemKey(serverId: ServerId, itemId: String): String = "$serverId/$itemId"
}
