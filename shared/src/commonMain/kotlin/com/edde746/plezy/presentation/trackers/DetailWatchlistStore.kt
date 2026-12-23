package com.edde746.plezy.presentation.trackers

import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.catalog.CatalogSource
import com.edde746.plezy.catalog.CatalogSourceId
import com.edde746.plezy.catalog.matching.LibraryWatchlistCandidates
import com.edde746.plezy.catalog.matching.WatchlistCandidate
import com.edde746.plezy.catalog.watchlistFailureText
import com.edde746.plezy.log.Log
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.servers.childScope
import com.edde746.plezy.strings.T
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.coroutineScope

/**
 * A detail page's watchlist button: [onWatchlist] true when the item is on any source's watchlist (a filled mark),
 * false when on none, null while every source's membership is still unknown. [label] says what a press does. [enabled]
 * false only where no source turns out to hold the item. [busy]: a press waits on what isn't known yet (the item's
 * sources or their watchlists), a spinner in the mark's place. [chooser], while open, lists the sources to pick from,
 * anchored on the button; [sources] lists them at all times where there are several (Apple TV's menu on the button).
 * [message] is a failure to show once.
 */
data class DetailWatchlistUi(
    val onWatchlist: Boolean?,
    val label: String,
    val enabled: Boolean,
    val chooser: List<WatchlistSourceOption>? = null,
    val message: String? = null,
    val sources: List<WatchlistSourceOption>? = null,
    val busy: Boolean = false,
)

/** A source in the watchlist chooser: its [logo], [name], whether the item is on its watchlist ([member]) and what picking it does ([action]). */
data class WatchlistSourceOption(val logo: CatalogSourceId, val name: String, val member: Boolean, val action: String)

/** The chooser's option for [source] given its membership ([member]: null unknown, counted as not on it). */
internal fun watchlistSourceOption(source: CatalogSourceId, member: Boolean?): WatchlistSourceOption {
    val on = member == true
    return WatchlistSourceOption(source, source.displayName, on, if (on) T.explore.removeFromWatchlist else T.explore.addToWatchlist)
}

/**
 * The watchlist button of a movie's or show's detail page ([state] null: no button, as for other kinds). [item] waits
 * for the page's item (null: none); its candidates come from the session's [candidates] (shared with the item menus),
 * every source's watchlist loads as the page opens, and the button follows each source's changes. A press toggles the
 * one candidate, or opens the chooser of several ([choose] toggles the picked source by its own membership). Every
 * press counts: the button shows what it asked for at once, a press before the candidates or a membership are known is
 * applied once they are ([DetailWatchlistUi.busy] meanwhile), and a press while a change runs is applied after it, so
 * each source ends as the last press asked. A failed change leaves a message. [release] when the page goes.
 *
 * [reserved]: a connected source may hold the item (known at once, before any request), so a movie's or show's page
 * keeps the button's place from its first frame, drawing [placeholder] wherever [state] has no button: the candidates
 * arriving fill the place in, and an item no source turns out to hold keeps it, disabled (a press made before then
 * says no watchlist matched). When looking the candidates up failed the button stays enabled: a press looks them up
 * again and is applied once they are (a press made before then says the lookup failed).
 *
 * [sources] are the connected watchlist sources: when they change the candidates are looked up again, those of a source
 * no longer bound dropped at once, and a change in progress sends each of its requests through the source bound then.
 */
class DetailWatchlistStore internal constructor(
    item: suspend () -> MediaItem?,
    private val candidates: LibraryWatchlistCandidates,
    sources: Flow<List<CatalogSource>>,
    private val client: MediaBackend?,
    parentScope: CoroutineScope,
    reserved: Boolean,
) {
    /** The button while [state] has none, where the page keeps its place ([reserved]); else null. */
    val placeholder: DetailWatchlistUi? =
        if (reserved) DetailWatchlistUi(onWatchlist = null, label = T.explore.addToWatchlist, enabled = true) else null

    private val scope = parentScope.childScope()
    private val mutableState = MutableStateFlow<DetailWatchlistUi?>(null)
    private var kind = MediaKind.MOVIE
    private var resolved = false
    private var found: List<WatchlistCandidate> = emptyList()
    private var chooser: List<WatchlistCandidate>? = null
    private var message: String? = null
    private var loadedItem: MediaItem? = null

    /** Looking the candidates up failed: a press looks them up again. */
    private var lookupFailed = false

    /** A press before the candidates were known, applied once they are. */
    private var waiting = false

    /** The membership each pressed source ends at, while its change runs or waits. */
    private val wanted = mutableMapOf<CatalogSourceId, Boolean>()

    /** Advanced by a press that looks the candidates up again. */
    private val retries = MutableStateFlow(0)

    val state: StateFlow<DetailWatchlistUi?> = mutableState.asStateFlow()

    init {
        scope.launch {
            val loaded = item()
            if (loaded != null && loaded.kind != MediaKind.MOVIE && loaded.kind != MediaKind.SHOW) return@launch
            loaded?.let { kind = it.kind }
            loadedItem = loaded
            combine(sources.distinctUntilChanged(), retries) { bound, _ -> bound }.collectLatest { bound ->
                found = found.filter { it.source in bound }
                chooser = chooser?.filter { it.source in bound }
                resolve()
            }
        }
    }

    /**
     * The button's press: one candidate toggles; several open the chooser. Before the candidates are known it is held
     * until they are (a second press takes it back).
     */
    fun press() {
        when {
            lookupFailed -> {
                lookupFailed = false
                resolved = false
                waiting = true
                publish()
                retries.value++
            }
            !resolved -> {
                waiting = !waiting
                publish()
            }
            found.size == 1 -> found.single().let { want(it, it.shown() != true) }
            found.size > 1 -> {
                chooser = found
                publish()
            }
        }
    }

    /** Picks the chooser's option at [index] (null: dismissed), toggling that source by its own membership. */
    fun choose(index: Int?) {
        val options = chooser ?: return
        chooser = null
        publish()
        index?.let { options[it].let { picked -> want(picked, picked.shown() != true) } }
    }

    /** Toggles the source at [index] of [DetailWatchlistUi.sources] by its own membership. */
    fun toggleSource(index: Int) {
        if (found.size > 1) found.getOrNull(index)?.let { want(it, it.shown() != true) }
    }

    /** The view showed [DetailWatchlistUi.message]. */
    fun messageShown() {
        message = null
        publish()
    }

    fun release() = scope.cancel()

    private suspend fun resolve() {
        val loaded = loadedItem
        val result = if (loaded == null) emptyList() else candidatesOf(loaded)
        lookupFailed = result == null
        found = result.orEmpty()
        resolved = true
        if (waiting) {
            waiting = false
            when {
                lookupFailed -> message = T.explore.watchlistLookupFailed
                found.isEmpty() -> message = T.explore.watchlistNoMatch
                else -> press()
            }
        }
        publish()
        if (found.isEmpty()) return
        coroutineScope {
            for (candidate in found) launch { candidate.source.ensureWatchlistLoaded() }
            merge(*found.map { it.source.watchlistChanges }.distinct().toTypedArray()).collect { publish() }
        }
    }

    /** [item]'s candidates; null when looking them up failed. */
    private suspend fun candidatesOf(item: MediaItem): List<WatchlistCandidate>? {
        val serverId = ServerId.tryParse(item.serverId) ?: return emptyList()
        return try {
            candidates.watchlistCandidatesFor(serverId, item.id, kind, client)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, e) { "Watchlist candidates of ${item.id} failed" }
            null
        }
    }

    /**
     * Has [candidate] end on its watchlist ([add]) or off it. While its change runs this only moves where it ends; the
     * change first waits for an unknown membership to load (unknown after that: the change is sent as asked).
     */
    private fun want(candidate: WatchlistCandidate, add: Boolean) {
        val id = candidate.source.id
        val running = id in wanted
        wanted[id] = add
        publish()
        if (running) return
        scope.launch {
            try {
                // The change goes ahead when the screen is left meanwhile.
                withContext(NonCancellable) {
                    var bound: WatchlistCandidate? = null
                    var applied: Boolean? = null
                    while (true) {
                        // Each request goes through the source bound now; none while it is being looked up or gone.
                        val current = found.firstOrNull { it.source.id == id } ?: break
                        if (current != bound) {
                            bound = current
                            applied = null
                            if (current.isMember() == null) current.source.ensureWatchlistLoaded()
                            continue
                        }
                        val target = wanted.getValue(id)
                        if (target == applied) break
                        if ((current.isMember() ?: !target) != target) candidates.mutateWatchlistMembership(kind, current, target)
                        applied = target
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, e) { "Watchlist change on ${id.id} failed" }
                message = watchlistFailureText(e)
            } finally {
                wanted.remove(id)
                publish()
            }
        }
    }

    private fun publish() {
        if (!resolved) {
            mutableState.value = if (waiting) placeholder?.copy(busy = true) else null
            return
        }
        if (found.isEmpty()) {
            mutableState.value = placeholder?.copy(enabled = lookupFailed, message = message)
            return
        }
        val members = found.map { it.shown() }
        val onWatchlist = when {
            true in members -> true
            false in members -> false
            else -> null
        }
        mutableState.value = DetailWatchlistUi(
            onWatchlist = onWatchlist,
            label = if (onWatchlist == true) T.explore.removeFromWatchlist else T.explore.addToWatchlist,
            enabled = true,
            chooser = chooser?.map { it.option() },
            message = message,
            sources = found.takeIf { it.size > 1 }?.map { it.option() },
            busy = found.any { it.source.id in wanted && it.isMember() == null },
        )
    }

    private fun WatchlistCandidate.option(): WatchlistSourceOption = watchlistSourceOption(source.id, shown())

    /** The membership the button shows: where a press asked it to end, else the source's. */
    private fun WatchlistCandidate.shown(): Boolean? = wanted[source.id] ?: isMember()

    private fun WatchlistCandidate.isMember(): Boolean? = source.isOnWatchlist(kind, ids)

    private companion object {
        const val TAG = "DetailWatchlist"
    }
}
