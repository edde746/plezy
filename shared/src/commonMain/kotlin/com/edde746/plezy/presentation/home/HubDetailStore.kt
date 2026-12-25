package com.edde746.plezy.presentation.home

import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.format.localeOrder
import com.edde746.plezy.log.Log
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.LibraryPage
import com.edde746.plezy.model.MediaHub
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaSort
import com.edde746.plezy.model.buildGlobalKey
import com.edde746.plezy.presentation.browse.CardOptions
import com.edde746.plezy.presentation.browse.MediaCardUi
import com.edde746.plezy.presentation.browse.PagedCards
import com.edde746.plezy.presentation.browse.SortMenu
import com.edde746.plezy.presentation.browse.toCardUi
import com.edde746.plezy.presentation.detail.AppendPager
import com.edde746.plezy.presentation.detail.followMarks
import com.edde746.plezy.presentation.detail.onDeletion
import com.edde746.plezy.presentation.detail.onRemoval
import com.edde746.plezy.presentation.metadata.EditedItem
import com.edde746.plezy.plex.plexLibrarySectionIdFromString
import com.edde746.plezy.presentation.browse.RemovedItems
import com.edde746.plezy.servers.childScope
import com.edde746.plezy.servers.DeletionEvent
import com.edde746.plezy.servers.RemovalEvent
import com.edde746.plezy.servers.RemovedFrom
import com.edde746.plezy.servers.WatchLanding
import com.edde746.plezy.servers.WatchStateChangeType
import com.edde746.plezy.servers.WatchStateEvent
import com.edde746.plezy.servers.WatchStateStore
import com.edde746.plezy.servers.one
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
 * A hub's every item, from its preview: a hub with more loads the rest at once, page by page. A custom [loadItems]
 * (Continue Watching's unlimited list) is one call. A Plex hub, which can hold a whole library, and a Jellyfin or Emby
 * server's Recently Added ("….recent") load one page at a time as the user reaches the end ([nearEnd]); a Plex hub's
 * rest too once a sort is picked. A hub of one library drops other libraries' items.
 * Sorting is client-side: a Plex library hub offers its section's sorts the items can honour, every other hub Title,
 * Release Year, Date Added and Rating. An item removed from Continue Watching leaves that list, which loads again; an
 * item marked watched or unwatched, a season or show above one (whose unwatched count it changed), or an item edited,
 * is fetched again from its server and swapped in. Main thread only; [close] when the screen goes.
 *
 * @param client the hub's server as connected now, null while it isn't; always null for a hub across servers (Continue
 *   Watching), which needs [loadItems].
 * @param cardOptions how the cards show ([toCardUi]), read as they are made.
 * @param clientOf an item's own server, for its card and for refetching it.
 */
class HubDetailStore(
    private val hub: MediaHub,
    private val client: () -> MediaBackend?,
    private val loadItems: (suspend () -> List<MediaItem>)?,
    private val cardOptions: () -> CardOptions,
    parentScope: CoroutineScope,
    watchStates: Flow<WatchStateEvent> = emptyFlow(),
    edited: Flow<EditedItem> = emptyFlow(),
    private val clientOf: (MediaItem) -> MediaBackend? = { client() },
    /** The watch state the app knows over the server's: the cards show it. */
    private val watchState: WatchStateStore? = null,
    /** The removals the user makes: an item being deleted, or being removed from Continue Watching (its View all). */
    removals: Flow<RemovalEvent> = emptyFlow(),
    /** The items deleted, here or by another app. */
    deletions: Flow<DeletionEvent> = emptyFlow(),
) {
    private val scope = parentScope.childScope()
    private val removed = RemovedItems { event, item ->
        when (event.from) {
            RemovedFrom.Server -> event.isOrHolds(item)
            RemovedFrom.ContinueWatching -> loadItems != null && item.globalKey == event.globalKey
            is RemovedFrom.Collection -> false
        }
    }

    /** The hub loads a page at a time as the user reaches the end: known with its first page. */
    private var lazyPages = false

    /** A picked sort needs every item: a page read later could belong before those shown. */
    private val sortsWhole: Boolean
        get() = lazyPages && mutableState.value.sortMenu.sort != null && client()?.backend == BackendKind.PLEX

    /** The hub's items: the preview until its first page is in. */
    private val pages = AppendPager(MediaItem::globalKey, ::fetchPage, ::publish, removed::contains, ::landing).apply { items = hub.items }
    /** The first load has ended (none to make: the preview is every item). */
    private var loadEnded = !hub.more
    private var sortsLoaded = false
    private val madeCards = PagedCards<MediaItem, MediaCardUi>()
    private val mutableState = MutableStateFlow(known(hub.items).let { HubDetailState(hub.title, it, cards(it), loading = hub.more, error = null) })

    val state: StateFlow<HubDetailState> = mutableState.asStateFlow()

    /** The [pages]' items the state shows. */
    private var shown = pages.items

    init {
        if (hub.more) load()
        scope.launch { loadSorts() }
        scope.launch {
            watchStates.collect { event ->
                val key = event.globalKey
                when (event.changeType) {
                    WatchStateChangeType.WATCHED, WatchStateChangeType.UNWATCHED ->
                        pages.items.filter { it.serverId == event.serverId.value && event.affectsItem(it.id) }.forEach { refreshItem(it) }
                    WatchStateChangeType.REMOVED_FROM_CONTINUE_WATCHING -> if (loadItems != null && pages.holds { it.globalKey == key }) {
                        removed.settle(RemovedFrom.ContinueWatching)
                        pages.drop { it.globalKey == key }
                        load()
                    }
                    WatchStateChangeType.PROGRESS_UPDATE -> Unit
                }
            }
        }
        scope.launch {
            edited.collect { edit ->
                val key = buildGlobalKey(edit.serverId, edit.itemId)
                pages.items.firstOrNull { it.globalKey == key }?.let { refreshItem(it) }
            }
        }
        watchState?.let { known -> scope.launch { pages.followMarks(known, ::show) } }
        scope.launch { removals.collect { pages.onRemoval(removed, it) } }
        scope.launch { deletions.collect(::onDeletion) }
    }

    /** Takes a deleted item, and what it held, out; a page on its way starts anew, its rows having moved up. */
    private fun onDeletion(event: DeletionEvent) {
        if (!pages.onDeletion(removed, event)) return
        if (pages.reading || lazyPages) {
            if (pages.reading || pages.loadingMore) scope.launch { pages.refresh() }
        } else if (pages.loadingMore || pages.moreError != null) {
            load()
        }
    }

    /** The hub's server, or the failure a load shows without it. */
    private fun requireClient(): MediaBackend = checkNotNull(client()) { "Hub ${hub.id} has no server connected" }

    /** Fetches [source] again from its server and swaps it in; a failure keeps what shows. */
    private suspend fun refreshItem(source: MediaItem) {
        val land = watchState?.landing()
        val fetched = try {
            clientOf(source)?.fetchItem(source.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, e) { "Refreshing ${source.globalKey} failed" }
            null
        } ?: return
        val updated = land?.one(fetched) ?: fetched
        pages.update { rows -> rows.map { if (it.globalKey == source.globalKey) updated else it } }
        publish()
    }

    /** The item a card shows, by its id (the item's global key). */
    fun item(cardId: String): MediaItem? = pages.items.firstOrNull { it.globalKey == cardId }?.let { watchState?.apply(it) ?: it }

    /** [items] with the watch state the app knows. */
    private fun known(items: List<MediaItem>): List<MediaItem> = watchState?.applyAll(items) ?: items

    /** Orders by [sort] ([descending]), or by the server's order with null. */
    fun setSort(sort: MediaSort?, descending: Boolean) {
        val menu = mutableState.value.sortMenu
        mutableState.value = mutableState.value.copy(sortMenu = menu.copy(sort = sort, descending = sort != null && descending))
        show()
        readOn()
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
        scope.launch { pages.loadMore() }
    }

    /** The user reached the grid's end: a hub that pages lazily loads its next page. */
    fun nearEnd() {
        if (lazyPages && pages.moreError == null) scope.launch { pages.loadMore() }
    }

    fun close() = scope.cancel()

    private fun load() {
        if (loadItems == null && hub.serverId == null && client() == null) {
            Log.w(TAG) { "Hub ${hub.id} has no server; its preview is all it shows" }
            loadEnded = true
            mutableState.value = mutableState.value.copy(loading = false, settled = sortsLoaded)
            return
        }
        mutableState.value = mutableState.value.copy(loading = true, error = null)
        scope.launch {
            val loaded = pages.refresh()
            // A load under way takes this one up.
            if (!loaded && pages.reading) return@launch
            loadEnded = true
            mutableState.value = mutableState.value.copy(
                loading = false,
                error = if (loaded) null else T.errors.unableToLoad(hub.title),
                settled = sortsLoaded,
            )
        }
    }

    /**
     * Reads the next page without the user reaching the end, where the hub is wanted whole or no grid shows whose end
     * the user could reach. Each page that lands asks again ([publish]), whoever read it.
     */
    private fun readOn() {
        if (lazyPages && !sortsWhole && shown.isNotEmpty()) return
        if (pages.hasMore && !pages.reading && !pages.loadingMore && pages.moreError == null) scope.launch { pages.loadMore() }
    }

    /** The hub's own pages are its server's; Continue Watching's come from many and are recorded as Home reads them. */
    private fun landing(): WatchLanding? = if (loadItems != null) watchState?.landing() else watchState?.observing(client()?.cacheServerId)

    private suspend fun fetchPage(start: Int): LibraryPage<MediaItem> {
        if (loadItems != null) return sectionFiltered(loadItems.invoke()).let { LibraryPage(it, it.size) }
        val server = requireClient()
        lazyPages = server.backend == BackendKind.PLEX || hub.id.endsWith(".recent")
        val page = server.fetchMoreHubItemsPage(hub.id, start, AppendPager.PAGE_SIZE)
        return if (lazyPages && server.backend.usesMediaBrowserApi) page else page.copy(items = sectionFiltered(page.items))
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
            else -> try {
                requireClient().fetchSortOptions(section.toString())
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

    /** The [pages] changed: their items, built into cards only where they did, and how their paging stands. */
    private fun publish() {
        if (pages.items !== shown) show()
        mutableState.value = mutableState.value.copy(pageLoading = pages.loadingMore, pageFailed = pages.moreError != null)
        readOn()
    }

    private fun show() {
        shown = pages.items
        val current = mutableState.value
        val items = sorted(known(shown), current.sortMenu.sort, current.sortMenu.descending)
        mutableState.value = current.copy(items = items, cards = cards(items))
    }

    private fun cards(items: List<MediaItem>): List<MediaCardUi> {
        val options = cardOptions()
        val clients = items.distinctBy { it.serverId }.associate { it.serverId to clientOf(it) }
        return madeCards.cards(items, options to clients) { _, item -> item.toCardUi(clients[item.serverId], options) }
    }

    companion object {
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
