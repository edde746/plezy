package com.edde746.plezy.presentation.home

import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.format.localeOrder
import com.edde746.plezy.log.Log
import com.edde746.plezy.model.MediaHub
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaSort
import com.edde746.plezy.model.buildGlobalKey
import com.edde746.plezy.presentation.browse.MediaCardUi
import com.edde746.plezy.presentation.browse.SortMenu
import com.edde746.plezy.presentation.metadata.EditedItem
import com.edde746.plezy.plex.plexLibrarySectionIdFromString
import com.edde746.plezy.servers.childScope
import com.edde746.plezy.servers.ContinuationPage
import com.edde746.plezy.servers.ContinuationPaginationCoordinator
import com.edde746.plezy.servers.RemovalEvent
import com.edde746.plezy.servers.RemovedFrom
import com.edde746.plezy.servers.WatchStateChangeType
import com.edde746.plezy.servers.WatchStateEvent
import com.edde746.plezy.strings.T
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch

/**
 * A hub's View all ([HubDetailStore]).
 *
 * @param items the hub's items in the chosen order (the server's while [sortMenu] has no sort picked).
 * @param error a failed first load (the error state with Retry); [items] then holds the preview.
 * @param pageLoading a later page is loading (the status row's spinner at the grid's end).
 * @param pageFailed a later page failed (the status row's Retry, [HubDetailStore.retryPage]).
 * @param sortMenu the Sort menu, its orders none until they load; [HubDetailStore.pickSort] takes a row's index.
 * @param settled the first load has ended, loaded or failed, and the sorts are in: the page shows, its spinner alone
 *   before. A later load (Continue Watching's after a removal, Retry) keeps it so.
 */
data class HubDetailState(
    val title: String,
    val items: List<MediaItem>,
    /** [items] as cards. */
    val cards: List<MediaCardUi>,
    val loading: Boolean,
    val error: String?,
    val pageLoading: Boolean = false,
    val pageFailed: Boolean = false,
    val sortMenu: SortMenu = SortMenu(emptyList()),
    val settled: Boolean = false,
)

/**
 * A hub's every item, from its preview: a hub with more loads the rest at once (pages of [PAGE_SIZE]). A custom
 * [loadItems] (Continue Watching's unlimited list) is one call. A Plex hub's first page is followed, when short, by the
 * full hub replacing it; a Jellyfin or Emby hub pages on by offset, its Recently Added ("….recent") one page at a time
 * as the user reaches the end ([nearEnd]). A hub of one library drops other libraries' items. Sorting is client-side:
 * a Plex library hub offers its section's sorts the items can honour, every other hub Title, Release Year, Date Added
 * and Rating. An item removed from Continue Watching leaves that list, which loads again; an item marked watched or
 * unwatched, a season or show above one (whose unwatched count it changed), or an item edited, is fetched again from its
 * server and swapped in. Main thread only; [close] when the screen goes.
 *
 * @param client the hub's server; null for a hub across servers (Continue Watching), which needs [loadItems].
 * @param clientOf an item's own server, for refetching it.
 */
class HubDetailStore(
    private val hub: MediaHub,
    private val client: MediaBackend?,
    private val loadItems: (suspend () -> List<MediaItem>)?,
    private val toCard: (MediaItem) -> MediaCardUi,
    parentScope: CoroutineScope,
    watchStates: Flow<WatchStateEvent> = emptyFlow(),
    edited: Flow<EditedItem> = emptyFlow(),
    private val clientOf: (MediaItem) -> MediaBackend? = { client },
    /** The removals the user makes: an item being deleted, or being removed from Continue Watching (its View all). */
    removals: Flow<RemovalEvent> = emptyFlow(),
) {
    private val scope = parentScope.childScope()
    private var items: List<MediaItem> = hub.items
    private var replaceOnContinuation = false
    private val lazyPages = loadItems == null && client != null && client.backend.usesMediaBrowserApi && hub.id.endsWith(".recent")
    private var lazyTotal = 0
    private var lazyLoading = false
    private var lazyFailed = false
    /** The first load has ended (none to make: the preview is every item). */
    private var loadEnded = !hub.more
    private var sortsLoaded = false
    private val mutableState = MutableStateFlow(HubDetailState(hub.title, hub.items, hub.items.map(toCard), loading = hub.more, error = null))

    val state: StateFlow<HubDetailState> = mutableState.asStateFlow()

    private val continuation = ContinuationPaginationCoordinator(
        scope,
        loadPage = ::continuationPage,
        onPage = { page -> replaceItems(if (replaceOnContinuation) page.items else items + page.items) },
        onStateChanged = ::publishPaging,
        onError = { Log.w(TAG, it) { "Loading the rest of ${hub.id} failed" } },
    )

    /** The removals under way whose items left ([onRemoval]). */
    private val removing = mutableSetOf<RemovalEvent>()

    init {
        if (hub.more) load()
        scope.launch { loadSorts() }
        scope.launch {
            watchStates.collect { event ->
                val key = event.globalKey
                when (event.changeType) {
                    WatchStateChangeType.WATCHED, WatchStateChangeType.UNWATCHED ->
                        items.filter { it.serverId == event.serverId.value && event.affectsItem(it.id) }.forEach { refreshItem(it) }
                    WatchStateChangeType.REMOVED_FROM_CONTINUE_WATCHING -> if (loadItems != null && items.any { it.globalKey == key }) {
                        replaceItems(items.filterNot { it.globalKey == key })
                        load()
                    }
                    WatchStateChangeType.PROGRESS_UPDATE -> {
                        val book = items.firstOrNull { it.kind == MediaKind.BOOK && it.globalKey == key } ?: return@collect
                        replaceItems(items.map { if (it === book) book.copy(viewOffsetMs = event.viewOffset) else it })
                    }
                }
            }
        }
        scope.launch {
            edited.collect { edit ->
                val key = buildGlobalKey(edit.serverId, edit.itemId)
                items.firstOrNull { it.globalKey == key }?.let { refreshItem(it) }
            }
        }
        scope.launch { removals.collect(::onRemoval) }
    }

    /** A removal under way takes its items out at once, as its success will; a refused one has them loaded again. */
    private fun onRemoval(event: RemovalEvent) {
        if (event.refused) {
            if (removing.remove(event.copy(refused = false))) load()
            return
        }
        val gone = { item: MediaItem ->
            item.serverId == event.serverId.value && when (event.from) {
                RemovedFrom.Server -> item.id == event.itemId || item.parentId == event.itemId || item.grandparentId == event.itemId
                RemovedFrom.ContinueWatching -> loadItems != null && item.id == event.itemId
                is RemovedFrom.Collection -> false
            }
        }
        if (items.none(gone)) return
        removing += event
        replaceItems(items.filterNot(gone))
    }

    /** Fetches [source] again from its server and swaps it in; a failure keeps what shows. */
    private suspend fun refreshItem(source: MediaItem) {
        val updated = try {
            clientOf(source)?.fetchItem(source.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, e) { "Refreshing ${source.globalKey} failed" }
            null
        } ?: return
        replaceItems(items.map { if (it.globalKey == source.globalKey) updated else it })
    }

    /** The item a card shows, by its id (the item's global key). */
    fun item(cardId: String): MediaItem? = items.firstOrNull { it.globalKey == cardId }

    /** Orders by [sort] ([descending]), or by the server's order with null. */
    fun setSort(sort: MediaSort?, descending: Boolean) {
        val menu = mutableState.value.sortMenu
        mutableState.value = mutableState.value.copy(sortMenu = menu.copy(sort = sort, descending = sort != null && descending))
        replaceItems(items)
    }

    /** Applies the Sort menu's row at [index] ([HubDetailState.sortMenu], [SortMenu.pick]). */
    fun pickSort(index: Int) {
        val pick = mutableState.value.sortMenu.pick(index) ?: return
        setSort(pick.sort, pick.descending)
    }

    /** Loads again after the first load failed. */
    fun retry() = load()

    /** Loads the page that failed, and on. */
    fun retryPage() {
        if (lazyPages) {
            lazyFailed = false
            nearEnd()
        } else {
            continuation.retry()
        }
    }

    /** The user reached the grid's end: a hub that pages lazily loads its next page. */
    fun nearEnd() {
        if (!lazyPages || lazyLoading || lazyFailed || items.size >= lazyTotal || mutableState.value.loading) return
        val start = items.size
        lazyLoading = true
        publishPaging()
        scope.launch {
            try {
                val page = checkNotNull(client).fetchMoreHubItemsPage(hub.id, start, minOf(PAGE_SIZE, lazyTotal - start))
                lazyTotal = page.totalCount
                replaceItems(items + page.items)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, e) { "Loading ${hub.id} from $start failed" }
                lazyFailed = true
            } finally {
                lazyLoading = false
                publishPaging()
            }
        }
    }

    fun close() {
        continuation.dispose()
        scope.cancel()
    }

    private fun load() {
        if (loadItems == null && client == null) {
            Log.w(TAG) { "Hub ${hub.id} has no server; its preview is all it shows" }
            loadEnded = true
            mutableState.value = mutableState.value.copy(loading = false, settled = sortsLoaded)
            return
        }
        mutableState.value = mutableState.value.copy(loading = true, error = null)
        scope.launch {
            var loaded: List<MediaItem> = emptyList()
            var total = 0
            var consumed = 0
            try {
                val applied = continuation.runNewGeneration {
                    when {
                        loadItems != null -> {
                            loaded = sectionFiltered(loadItems.invoke())
                            total = loaded.size
                            consumed = loaded.size
                        }
                        else -> {
                            val page = checkNotNull(client).fetchMoreHubItemsPage(hub.id, 0, PAGE_SIZE)
                            loaded = if (lazyPages) page.items else sectionFiltered(page.items)
                            total = page.totalCount
                            consumed = page.items.size
                        }
                    }
                }
                if (!applied) return@launch
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, e) { "Loading ${hub.id} failed" }
                loadEnded = true
                mutableState.value = mutableState.value.copy(loading = false, error = T.errors.unableToLoad(hub.title), settled = sortsLoaded)
                return@launch
            }
            replaceItems(loaded)
            loadEnded = true
            mutableState.value = mutableState.value.copy(loading = false, settled = sortsLoaded)
            val server = client
            if (lazyPages) {
                lazyTotal = total
            } else if (loadItems == null && server != null && consumed < total) {
                replaceOnContinuation = !server.backend.usesMediaBrowserApi
                if (replaceOnContinuation) continuation.setContinuation(0, 1) else continuation.setContinuation(consumed, total)
                continuation.loadRemaining()
            }
        }
    }

    private suspend fun continuationPage(start: Int): ContinuationPage<MediaItem> {
        val server = checkNotNull(client) { "Hub ${hub.id} has no server" }
        if (replaceOnContinuation) {
            val full = sectionFiltered(server.fetchMoreHubItems(hub.id, null))
            check(full.isNotEmpty() || items.isEmpty()) { "Hub ${hub.id} answered no items" }
            return ContinuationPage(full, totalCount = 1, consumedCount = 1)
        }
        val page = server.fetchMoreHubItemsPage(hub.id, start, PAGE_SIZE)
        return ContinuationPage(sectionFiltered(page.items), page.totalCount, page.items.size)
    }

    /** A hub of one library keeps that library's items: the server's Recently Added can reach into others. */
    private fun sectionFiltered(list: List<MediaItem>): List<MediaItem> {
        val section = hub.libraryId?.toIntOrNull() ?: return list
        return list.filter { it.libraryId?.toIntOrNull() == section }
    }

    private suspend fun loadSorts() {
        val section = plexLibrarySectionIdFromString(hub.id)
        val sorts = when {
            section == null -> emptyList()
            client == null -> {
                Log.w(TAG) { "Hub ${hub.id} names section $section but no server; offering the default sorts" }
                emptyList()
            }
            else -> try {
                client.fetchSortOptions(section.toString())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, e) { "Loading the sorts of section $section failed" }
                emptyList()
            }
        }
        // Sorting is client-side: offer only the sorts the loaded items carry a value for.
        val offered = sorts.filter { comparatorFor(it.key) != null }.ifEmpty { defaultSorts() }
        val own = ownOrder(hub)?.let { (key, descending) -> offered.firstOrNull { it.key == key }?.let { it to descending } }
        sortsLoaded = true
        val menu = mutableState.value.sortMenu.copy(sorts = offered, own = own?.first, ownDescending = own?.second == true)
        mutableState.value = mutableState.value.copy(sortMenu = menu, settled = loadEnded)
    }

    private fun replaceItems(list: List<MediaItem>) {
        items = list
        val current = mutableState.value
        val shown = sorted(list, current.sortMenu.sort, current.sortMenu.descending)
        mutableState.value = current.copy(items = shown, cards = shown.map(toCard))
    }

    private fun publishPaging() {
        mutableState.value = if (lazyPages) {
            mutableState.value.copy(pageLoading = lazyLoading, pageFailed = lazyFailed)
        } else {
            mutableState.value.copy(pageLoading = continuation.isLoading, pageFailed = continuation.error != null)
        }
    }

    companion object {
        /** Items asked for per page. */
        const val PAGE_SIZE = 200

        private const val TAG = "HubDetail"

        /** The sorts of a hub that names none of its own, and of an Explore shelf's View All. */
        internal fun defaultSorts(): List<MediaSort> = listOf(
            MediaSort("titleSort", T.hubDetail.title, defaultDirection = "asc"),
            MediaSort("year", T.hubDetail.releaseYear, descKey = "year:desc", defaultDirection = "desc"),
            MediaSort("addedAt", T.hubDetail.dateAdded, descKey = "addedAt:desc", defaultDirection = "desc"),
            MediaSort("rating", T.hubDetail.rating, descKey = "rating:desc", defaultDirection = "desc"),
        )

        private val SORT_QUERY = Regex("[?&]sort=([^&,:]+)(:desc)?")

        /**
         * The order a hub's server lists its items in, as a sort key and whether it runs descending, where the hub
         * names it: its key's `sort=` query (Plex's `addedAt:desc`), else a Recently Added hub's newest first (Plex's
         * `recentlyAdded` keys and identifiers, Jellyfin's and Emby's `….recent` and `….latestalbums`, listed by date
         * created). Null where the server keeps an order of its own (Continue Watching's, Next Up's, a promoted hub's):
         * the View all's Sort then checks no order, and its directions apply to the first order it offers ([SortMenu]).
         */
        internal fun ownOrder(hub: MediaHub): Pair<String, Boolean>? {
            SORT_QUERY.find(hub.id)?.let { return it.groupValues[1] to it.groupValues[2].isNotEmpty() }
            val names = listOfNotNull(hub.id, hub.identifier)
            val recent = names.any { it.contains("recentlyadded", ignoreCase = true) } ||
                hub.id.substringAfterLast('.') in setOf("recent", "latestalbums")
            return ("addedAt" to true).takeIf { recent }
        }

        /** [items] in [sort]'s order, turned round where [descending]; as they come with null. */
        internal fun sorted(items: List<MediaItem>, sort: MediaSort?, descending: Boolean): List<MediaItem> {
            if (sort == null) return items
            val compare = comparatorFor(sort.key) ?: comparatorFor("titleSort")!!
            return items.sortedWith(if (descending) compare.reversed() else compare)
        }

        /**
         * The order a sort [key] names (the default sorts' keys and Plex's section sort keys alike); null for one naming
         * nothing the items carry (resolution, bitrate, random).
         */
        fun comparatorFor(key: String): Comparator<MediaItem>? = when (key) {
            "titleSort", "title" -> compareBy(localeOrder(T.locale)) { it.titleSort ?: it.title ?: "" }
            "addedAt" -> compareBy { it.addedAt ?: 0L }
            "year" -> compareBy { it.year ?: 0 }
            // ISO dates order as text; an undated item sorts by its year.
            "originallyAvailableAt" -> compareBy { it.originallyAvailableAt ?: (it.year?.toString() ?: "") }
            "rating" -> compareBy { it.rating ?: 0.0 }
            "userRating" -> compareBy { it.userRating ?: 0.0 }
            "contentRating" -> compareBy { it.contentRating ?: "" }
            "duration" -> compareBy { it.durationMs ?: 0L }
            "viewOffset" -> compareBy { it.viewOffsetMs ?: 0L }
            "viewCount" -> compareBy { it.viewCount ?: 0 }
            "lastViewedAt" -> compareBy { it.lastViewedAt ?: 0L }
            "unviewedLeafCount" -> compareBy { it.unwatchedCount ?: 0 }
            else -> null
        }
    }
}
