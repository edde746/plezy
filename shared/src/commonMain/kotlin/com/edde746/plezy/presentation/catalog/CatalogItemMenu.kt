package com.edde746.plezy.presentation.catalog

import com.edde746.plezy.catalog.CatalogItem
import com.edde746.plezy.catalog.matching.LibraryWatchlistCandidates
import com.edde746.plezy.catalog.matching.WatchlistCandidate
import com.edde746.plezy.catalog.watchlistFailureText
import com.edde746.plezy.catalog.youTubeAppUrl
import com.edde746.plezy.log.Log
import com.edde746.plezy.presentation.explore.CatalogSourcesState
import com.edde746.plezy.strings.T
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What an entry of a catalog card's menu does. */
sealed interface CatalogMenuAction {
    /** Opens the title's detail screen (the UI navigates). */
    data object ViewDetails : CatalogMenuAction

    /** Opens the provider's trailer in another app. */
    data class Trailer(val url: String) : CatalogMenuAction

    /** Opens the provider's page on a site. */
    data class Link(val url: String) : CatalogMenuAction

    /** Adds the title to its watchlist ([add]) or removes it. */
    data class Watchlist(val add: Boolean) : CatalogMenuAction
}

/** One entry of a catalog card's menu, its [label] ready to show; it takes no press while not [enabled]. */
data class CatalogMenuEntry(val label: String, val action: CatalogMenuAction, val enabled: Boolean = true)

/**
 * A catalog card's menu (Explore's shelves, catalog search, More like this): its entries for an item and what they do.
 * Server-backed actions have no place here: a catalog title has no server.
 *
 * - View details; Watch trailer when this device can open the trailer (the web link, or without a browser the YouTube
 *   app's link once [CatalogDetailHost.youTubeAppInstalled]); "Open on <site>" for each http(s) link with a name
 *   (none without a browser); Add to or Remove from Watchlist where the title has a watchlist
 *   ([CatalogSourcesState.watchlistSourceFor]): "Watchlist", which takes no press, while its membership loads
 *   ([openEntries]), then Remove when it is on it, else Add, also when the load failed.
 * - A watchlist pick has the title end as it asks; one made while the title's change runs does nothing. It says what
 *   happened ("Added to watchlist") or that it failed.
 *
 * Its state is main-thread state: [entries] and [run] run on the main thread whichever thread calls (Swift's calls
 * arrive on another).
 */
class CatalogItemMenu(
    private val sources: StateFlow<CatalogSourcesState>,
    private val watchlistCandidates: LibraryWatchlistCandidates,
    private val host: CatalogDetailHost,
    private val scope: CoroutineScope,
) {
    /** [item]'s entries for its open menu: at once, then again once the watchlist membership they waited for loaded. */
    fun openEntries(item: CatalogItem): Flow<List<CatalogMenuEntry>> = flow {
        val entries = entries(item, loaded = false)
        emit(entries)
        if (entries.all { it.enabled }) return@flow
        // The load goes on when the menu closes meanwhile.
        scope.launch { sources.value.watchlistSourceFor(item)?.ensureWatchlistLoaded() }.join()
        emit(entries(item, loaded = true))
    }

    /** [item]'s entries, in order. [loaded]: its watchlist's load has ended, whether or not it brought the membership. */
    suspend fun entries(item: CatalogItem, loaded: Boolean): List<CatalogMenuEntry> = withContext(Dispatchers.Main.immediate) {
        val source = sources.value.watchlistSourceFor(item)
        val onWatchlist = source?.isOnWatchlist(item.kind, item.ids)
        val entries = mutableListOf(CatalogMenuEntry(T.mediaMenu.viewDetails, CatalogMenuAction.ViewDetails))
        trailerUrl(item)?.let { entries += CatalogMenuEntry(T.explore.detail.watchTrailer, CatalogMenuAction.Trailer(it)) }
        if (host.hasBrowser) {
            for (link in item.links.orEmpty()) {
                val url = webUrl(link.url) ?: continue
                if (link.label.isNotEmpty()) entries += CatalogMenuEntry(T.explore.detail.openOn(link.label), CatalogMenuAction.Link(url))
            }
        }
        if (source != null) {
            val known = onWatchlist != null || loaded
            val label = when {
                !known -> T.explore.rows.watchlist
                onWatchlist == true -> T.explore.removeFromWatchlist
                else -> T.explore.addToWatchlist
            }
            entries += CatalogMenuEntry(label, CatalogMenuAction.Watchlist(add = onWatchlist != true), enabled = known)
        }
        entries
    }

    /**
     * Does [action] for [item], except [CatalogMenuAction.ViewDetails], which is the UI's. Returns the message to show:
     * a watchlist change's outcome ("Added to watchlist", "Couldn't update watchlist"; none for a pick while the title's
     * change runs), or why a link didn't open ("Couldn't open the trailer on this device"); else null.
     */
    suspend fun run(item: CatalogItem, action: CatalogMenuAction): String? = withContext(Dispatchers.Main.immediate) {
        when (action) {
            CatalogMenuAction.ViewDetails -> null
            is CatalogMenuAction.Trailer -> if (open(action.url)) null else T.explore.detail.trailerUnavailable
            is CatalogMenuAction.Link -> if (open(action.url)) null else T.explore.detail.linkUnavailable
            is CatalogMenuAction.Watchlist -> toggleWatchlist(item, action.add)
        }
    }

    private suspend fun toggleWatchlist(item: CatalogItem, add: Boolean): String? {
        val source = sources.value.watchlistSourceFor(item) ?: return null
        return try {
            when {
                !watchlistCandidates.mutateWatchlistMembership(item.kind, WatchlistCandidate(source, item.ids), add) -> null
                add -> T.explore.addedToWatchlist
                else -> T.explore.removedFromWatchlist
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, e) { "Catalog menu watchlist update failed for ${item.identityKey}" }
            watchlistFailureText(e)
        }
    }

    private suspend fun open(url: String): Boolean {
        if (host.openUrl(url)) return true
        Log.w(TAG) { "Catalog menu could not open $url" }
        return false
    }

    private suspend fun trailerUrl(item: CatalogItem): String? {
        if (host.hasBrowser) return webUrl(item.trailerUrl)
        val appUrl = youTubeAppUrl(item.trailerUrl) ?: return null
        return appUrl.takeIf { host.youTubeAppInstalled() }
    }

    private companion object {
        const val TAG = "CatalogItemMenu"

        /** [value] when it is an http or https link. */
        fun webUrl(value: String?): String? {
            val url = value?.trim() ?: return null
            return url.takeIf { it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true) }
        }
    }
}
