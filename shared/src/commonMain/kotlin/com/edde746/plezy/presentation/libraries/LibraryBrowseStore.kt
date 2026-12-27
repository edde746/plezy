package com.edde746.plezy.presentation.libraries

import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.jellyfin.JellyfinClient
import com.edde746.plezy.log.Log
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.EpisodePosterMode
import com.edde746.plezy.model.LibraryFilter
import com.edde746.plezy.model.LibraryFirstCharacter
import com.edde746.plezy.model.LibraryPage
import com.edde746.plezy.model.LibraryQuery
import com.edde746.plezy.model.LibrarySortDirection
import com.edde746.plezy.model.MediaFilter
import com.edde746.plezy.model.MediaFilterValue
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.MediaSort
import com.edde746.plezy.model.libraryFilterValueId
import com.edde746.plezy.model.libraryQueryFromSelection
import com.edde746.plezy.plex.PlexClient
import com.edde746.plezy.plex.fetchFilterValues
import com.edde746.plezy.plex.fetchFirstCharacters
import com.edde746.plezy.plex.plexFilterQueryParameters
import com.edde746.plezy.presentation.browse.LoadState
import com.edde746.plezy.presentation.browse.MediaCardUi
import com.edde746.plezy.presentation.browse.PagedCards
import com.edde746.plezy.presentation.browse.SortMenu
import com.edde746.plezy.presentation.browse.toCardUi
import com.edde746.plezy.presentation.layout.CardShape
import com.edde746.plezy.servers.HierarchicalEvent
import com.edde746.plezy.servers.RemovalEvent
import com.edde746.plezy.servers.RemovedFrom
import com.edde746.plezy.servers.WatchStateChangeType
import com.edde746.plezy.servers.one
import com.edde746.plezy.settings.LibraryPrefs
import com.edde746.plezy.strings.T
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.milliseconds

/** Browse: a library's items in a grid or list, grouped, filtered and sorted as the user chose for the library. */
data class BrowseUiState(
    /** [LoadState.LOADING] while nothing is loaded; [LoadState.EMPTY] with no results. */
    val load: LoadState = LoadState.LOADING,
    val error: String? = null,
    val grouping: BrowseGrouping = BrowseGrouping.ALL,
    val groupings: List<BrowseGrouping> = emptyList(),
    /** The library's filter fields, booleans first. */
    val filters: List<MediaFilter> = emptyList(),
    val selectedFilters: List<LibraryFilter> = emptyList(),
    val sorts: List<MediaSort> = emptyList(),
    val sort: MediaSort? = null,
    val sortDescending: Boolean = false,
    val total: Int = 0,
    val cards: Map<Int, MediaCardUi> = emptyMap(),
    /** Every cell's shape. */
    val shape: CardShape = CardShape.POSTER,
    /**
     * The alphabet bar's letters, when it shows. It marks [filterLetter] (Jellyfin, Emby), else the scroll position's
     * letter ([LibraryBrowseStore.scrollLetter], Plex).
     */
    val alphaLetters: List<String> = emptyList(),
    /** The name prefix filtering the list (Jellyfin, Emby), shown over the grid with a way to clear it. */
    val filterLetter: String? = null,
    val folders: FolderTreeUiState? = null,
    /**
     * The options are in (the grouping, the sorts, the saved filters and sort): Browse's option chips show from then
     * on, all at once and as they will stay; a reload keeps them until its own come.
     */
    val optionsLoaded: Boolean = false,
    /** Jellyfin's and Emby's filter fields, which load beside the items, are still on their way. */
    val filtersPending: Boolean = false,
    /** Jellyfin's and Emby's filter fields failed to load: the Filters sheet says so, with Retry. */
    val filtersFailed: Boolean = false,
    /** A page after the first failed and its slots are still missing: why, with Retry ([LibraryBrowseStore.retryPage]). */
    val pageError: String? = null,
    /** That page is being asked for again. */
    val pageRetrying: Boolean = false,
) {
    val filterCount: Int get() = activeFilterFieldCount(selectedFilters)
    val filtersActive: Boolean get() = selectedFilters.isNotEmpty()
    val showsFilters: Boolean get() = grouping != BrowseGrouping.FOLDERS && (filters.isNotEmpty() || selectedFilters.isNotEmpty() || filtersPending || filtersFailed)
    val showsSort: Boolean get() = grouping != BrowseGrouping.FOLDERS && sorts.isNotEmpty()

    /**
     * The sort menu ([SortMenu]): the chosen [sort], else the sort the server applies unasked as the page's own order
     * (unknown where no sort names it). [sort] stays null for the latter, as nothing is saved.
     */
    val sortMenu: SortMenu
        get() {
            val own = sorts.firstOrNull { it.unsortedDirection != null }
            return SortMenu(sorts, sort, sortDescending, own, own?.unsortedDirection?.lowercase() == "desc")
        }

    /**
     * The letter that left nothing to show: Jellyfin's and Emby's bar filters by name prefix, and no title starts with
     * it. The bar stays, so the letter can be picked again to clear it or another picked.
     */
    val emptyLetter: String? get() = filterLetter.takeIf { load == LoadState.EMPTY && alphaLetters.isNotEmpty() }

    /** The filter chip's label: "Filters" or "Filters (N)". */
    val filtersLabel: String
        get() = if (filterCount == 0) T.libraries.filters else T.libraries.filtersWithCount(filterCount.toString())

    fun card(index: Int): MediaCardUi? = cards[index]

    /**
     * Whether [other] has as many slots and the very same [cards] (a state copied for another field), told without
     * reading the cards, which a native grid would otherwise compare one by one.
     */
    fun hasSameCards(other: BrowseUiState): Boolean = total == other.total && cards === other.cards

    /** Calls [block] with each loaded card and its slot, in no order; the slots still loading are left out. */
    fun forEachCard(block: (Int, MediaCardUi) -> Unit) {
        for ((index, card) in cards) block(index, card)
    }
}

/**
 * Browse of one library. A load fetches the sorts (and on Plex the filters) before the first page, so the saved sort
 * rides on it; Jellyfin's and Emby's filters load meanwhile, their Filters chip showing from the start. Grouping,
 * filters and sort persist per library ([LibraryPrefs]) and reload the items. Items load page by page around what is
 * visible ([visibleRange]).
 */
class LibraryBrowseStore(
    context: LibraryTabContext,
    parentScope: CoroutineScope,
    private val prefs: LibraryPrefs,
    private val canGroupByFolders: Boolean,
    /** The profile whose screen this is: its choices are saved as that profile's (null: the active one's). */
    private val profileId: String? = null,
) : LibraryTabStore(context, parentScope) {
    private val mutableState = MutableStateFlow(BrowseUiState(groupings = browseGroupingOptions(context.library, canGroupByFolders)))
    val state: StateFlow<BrowseUiState> = mutableState.asStateFlow()

    private val mutableScrollLetter = MutableStateFlow<String?>(null)

    /**
     * Plex: the letter of the scroll position (or the one last picked), which the alphabet bar marks; null elsewhere. Apart
     * from [state], so scrolling across letters redraws the bar alone, not the grid.
     */
    val scrollLetter: StateFlow<String?> = mutableScrollLetter.asStateFlow()

    private val mutableJumps = MutableSharedFlow<Int>(extraBufferCapacity = 8)

    /** Indexes the grid scrolls to: an alphabet jump, the first visible item kept in view by a live refresh. */
    val jumps: SharedFlow<Int> = mutableJumps.asSharedFlow()

    private val backend = context.library.backend
    private val pages = PagedItems(scope, { start, size -> fetchPage(start, size) }, ::publish, landing = context::landing)
    private val madeCards = PagedCards<MediaItem, MediaCardUi>()
    private var loading: Job? = null
    private var cachedValues: Map<String, List<MediaFilterValue>> = emptyMap()
    private var alpha = AlphaJump(emptyList())
    private var alphaLoaded = 0
    private var alphaPrefix: String? = null
    private var columns = 0
    private var visibleRows = 0
    private var firstVisible = 0
    private var visibleCount = 0
    private var scrolling = false
    /** Drags and flings begun so far: a live refresh's anchor jump stands down when one began while it fetched. */
    private var scrollStarts = 0
    private var rangeJob: Job? = null
    private var groupingJob: Job? = null
    private var folderTree: FolderTree? = null

    /** The newest full load (a reload, not an items reload): what the filters loading meanwhile belong to. */
    private var contentLoad = 0

    /** A live refresh reads what is loaded again: during a page's load it would drop the page. */
    override val liveBlocked: Boolean get() = scrolling || pages.isLoading

    /** The library's global key, which a filter editor commits its filters for ([applyFilters]). */
    val libraryKey: String get() = library.globalKey

    /** The library's server, which a filter value's remembered title is keyed by. */
    val serverId: String get() = library.serverId.orEmpty()

    init {
        scope.launch {
            context.deletions.collect { event ->
                if (event.isDownloadOnly || event.serverId.value != library.serverId) return@collect
                // A server's push names no parents: the row does.
                val parents = event.parentChain.ifEmpty { pages.items.values.firstOrNull { it.id == event.itemId }?.parentChain.orEmpty() }
                drop(event)
                scope.launch { refetch { it.id in parents } }
            }
        }
        context.watchState?.let { known ->
            scope.launch { known.changes.collect { folderTree?.onMarks(known, liveVisible) ?: pages.update(known::settled) } }
        }
        followRemovals { event ->
            if (event.from != RemovedFrom.Server || pages.items.values.none { event.isOrHolds(it) || it.id in event.parentChain }) return@followRemovals false
            drop(event)
            countDown(event)
            true
        }
        scope.launch {
            context.watchStates.collect { event ->
                val type = event.changeType
                if (type == WatchStateChangeType.PROGRESS_UPDATE || type == WatchStateChangeType.REMOVED_FROM_CONTINUE_WATCHING) return@collect
                if (event.serverId.value != library.serverId) return@collect
                refetch { event.affectsItem(it.id) }
            }
        }
    }

    /** The grid's geometry, which sizes the first page. */
    fun setLayout(columns: Int, visibleRows: Int) {
        this.columns = columns
        this.visibleRows = visibleRows
    }

    /** The user is scrolling: live refreshes wait until they stop. */
    fun setScrolling(value: Boolean) {
        if (value && !scrolling) scrollStarts++
        scrolling = value
    }

    override fun reload() {
        contentLoad++
        val load = nextGeneration()
        val epoch = snapshotEpoch()
        loading?.cancel()
        rangeJob?.cancel()
        pages.reset()
        folderTree?.close()
        folderTree = null
        alpha = AlphaJump(emptyList())
        alphaLoaded = 0
        alphaPrefix = null
        cachedValues = emptyMap()
        mutableScrollLetter.value = null
        val shown = mutableState.value
        val fresh = BrowseUiState(
            grouping = defaultBrowseGrouping(library, canGroupByFolders),
            groupings = browseGroupingOptions(library, canGroupByFolders),
        )
        // Options shown before stay until this load's come: the chips neither leave nor come back.
        mutableState.value = if (!shown.optionsLoaded) {
            fresh
        } else {
            fresh.copy(
                grouping = shown.grouping,
                filters = shown.filters,
                selectedFilters = shown.selectedFilters,
                sorts = shown.sorts,
                sort = shown.sort,
                sortDescending = shown.sortDescending,
                optionsLoaded = true,
                filtersPending = shown.filtersPending,
                filtersFailed = shown.filtersFailed,
            )
        }
        loading = scope.launch {
            try {
                val client = requireClient()
                val key = library.globalKey
                val savedFilters = prefs.filters(key)
                val savedSort = prefs.sort(key)
                val grouping = normalizeBrowseGrouping(library, prefs.grouping(key), canGroupByFolders)
                if (!isCurrent(load)) return@launch
                val sortsAsync = async { client.fetchSortOptions(library.id, sortLibraryType(grouping)) }
                val filterResult = if (backend == BackendKind.PLEX) client.fetchLibraryFiltersWithValues(library.id, library.kind) else null
                val sorts = sortsAsync.await()
                if (!isCurrent(load)) return@launch
                val sort = savedSort?.let { saved -> sorts.firstOrNull { it.key == saved.field } }
                cachedValues = filterResult?.cachedValues.orEmpty()
                mutableState.value = mutableState.value.copy(
                    grouping = grouping,
                    filters = filterResult?.filters?.let(::booleansFirst) ?: mutableState.value.filters,
                    selectedFilters = savedFilters,
                    sorts = sorts,
                    sort = sort,
                    sortDescending = sort != null && savedSort.direction == LibrarySortDirection.DESCENDING,
                    optionsLoaded = true,
                    filtersPending = filterResult == null,
                    filtersFailed = false,
                )
                if (filterResult == null) loadFiltersInBackground(client, contentLoad)
                if (grouping == BrowseGrouping.FOLDERS) {
                    val tree = FolderTree(context, scope, ::publish).also { folderTree = it }
                    if (tree.loadRoot()) recordEpoch(epoch) else releaseEpoch()
                    if (isCurrent(load)) publish()
                    return@launch
                }
                loadItems(load, epoch)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isCurrent(load)) return@launch
                releaseEpoch()
                Log.w(TAG, e) { "Loading ${library.globalKey} failed" }
                // The options that are in show (the grouping at least): the header doesn't wait on a load that failed.
                mutableState.value = mutableState.value.copy(load = LoadState.ERROR, error = errorText(e), optionsLoaded = true)
            }
        }
    }

    /**
     * The stored choices may have changed under the screen (a settings import): where they differ from what the grid
     * shows, they show and it loads by them, in place of a load or a grouping change still running.
     */
    fun readChoicesAgain() {
        scope.launch {
            val key = library.globalKey
            val filters = prefs.filters(key)
            val savedSort = prefs.sort(key)
            val grouping = normalizeBrowseGrouping(library, prefs.grouping(key), canGroupByFolders)
            val shown = mutableState.value
            val sort = savedSort?.let { saved -> shown.sorts.firstOrNull { it.key == saved.field } }
            val stored = shown.copy(
                grouping = grouping,
                selectedFilters = filters,
                sort = sort,
                sortDescending = sort != null && savedSort.direction == LibrarySortDirection.DESCENDING,
            )
            if (stored == shown && shown.optionsLoaded && groupingJob?.isActive != true) return@launch
            groupingJob?.cancel()
            mutableState.value = stored
            reload()
        }
    }

    /** The items again from the top, with the current grouping, filters, sort and prefix. */
    private suspend fun loadItems(load: Int, epoch: Int) {
        mutableState.value = mutableState.value.copy(load = LoadState.LOADING, error = null, total = 0, cards = emptyMap())
        pages.reset()
        try {
            // The bar's letters come alongside the first page and show with it; until both have, the letters shown
            // before (a filter's previous ones) stay.
            coroutineScope {
                val letters = async { alphabet() }
                pages.loadInitial(initialBrowseFetchSize(backend, visibleRows, columns)) {
                    val chars = letters.await()
                    if (isCurrent(load)) showAlphabet(chars)
                }.also { letters.cancel() }
            } ?: return
            if (!isCurrent(load)) return
            recordEpoch(epoch)
            mutableState.value = mutableState.value.copy(load = if (pages.total == 0) LoadState.EMPTY else LoadState.CONTENT)
            publish()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isCurrent(load)) return
            releaseEpoch()
            Log.w(TAG, e) { "Loading ${library.globalKey}'s items failed" }
            mutableState.value = mutableState.value.copy(load = LoadState.ERROR, error = errorText(e))
        }
    }

    private fun reloadItems() {
        val load = nextGeneration()
        val epoch = snapshotEpoch()
        loading?.cancel()
        loading = scope.launch { loadItems(load, epoch) }
    }

    private fun loadFiltersInBackground(client: MediaBackend, load: Int) {
        scope.launch {
            val result = try {
                client.fetchLibraryFiltersWithValues(library.id, library.kind)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, e) { "Library filters failed; browse content remains available" }
                if (load == contentLoad) mutableState.value = mutableState.value.copy(filters = emptyList(), filtersPending = false, filtersFailed = true)
                return@launch
            }
            if (load != contentLoad) return@launch
            cachedValues = result.cachedValues
            mutableState.value = mutableState.value.copy(filters = booleansFirst(result.filters), filtersPending = false, filtersFailed = false)
        }
    }

    /** The Filters sheet's Retry after the filter fields failed to load. */
    fun retryFilters() {
        if (!mutableState.value.filtersFailed) return
        val client = context.client() ?: return
        mutableState.value = mutableState.value.copy(filtersPending = true, filtersFailed = false)
        loadFiltersInBackground(client, contentLoad)
    }

    /** The grid's Retry after a page failed: the failed pages again. */
    fun retryPage() = pages.retry()

    private suspend fun fetchPage(start: Int, size: Int): LibraryPage<MediaItem> =
        requireClient().fetchLibraryPagedContent(library.id, buildQuery(start, size), library.kind)

    /** The page query: the grouping's type, the filters, the sort and the alphabet prefix. */
    internal fun buildQuery(offset: Int, limit: Int): LibraryQuery {
        val state = mutableState.value
        val grouping = state.grouping
        val typeParam = when {
            grouping != BrowseGrouping.ALL && grouping != BrowseGrouping.FOLDERS -> grouping.plexType?.toString()
            library.isShared -> VIDEO_TYPES
            else -> null
        }
        val query = libraryQueryFromSelection(
            clauses = state.selectedFilters,
            libraryKind = if (typeParam != null) null else library.kind,
            typeParam = typeParam,
            sortParam = state.sort?.getSortKey(state.sortDescending),
            alphaPrefix = alphaPrefix,
            offset = offset,
            limit = limit,
        )
        val rootKinds = (query.kind == null || query.kind == MediaKind.FOLDER) && query.includeKinds.isEmpty() &&
            grouping == BrowseGrouping.ALL && library.defaultBrowseKinds.isNotEmpty()
        return if (rootKinds) query.copy(includeKinds = library.defaultBrowseKinds) else query
    }

    /**
     * The alphabet bar's letters for the current grouping and filters: Jellyfin's fixed ones, else the server's; none,
     * without asking, while the bar can't show.
     */
    private suspend fun alphabet(): List<LibraryFirstCharacter> {
        val state = mutableState.value
        return when {
            !canShowAlphaBar(state) -> emptyList()
            backend == BackendKind.JELLYFIN -> AlphaJump.JELLYFIN_ALPHABET
            library.isShared -> emptyList()
            else -> try {
                if (backend == BackendKind.PLEX) {
                    val params = plexFilterQueryParameters(state.selectedFilters).toMap() + ("includeCollections" to "1")
                    (requireClient() as PlexClient).fetchFirstCharacters(library.id, state.grouping.plexType, params)
                } else {
                    val query = buildQuery(offset = 0, limit = 0).copy(nameStartsWith = null)
                    (requireClient() as JellyfinClient).fetchNamePrefixes(library.id, query, library.kind).map { LibraryFirstCharacter(it, it, 1) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, e) { "The alphabet of ${library.globalKey} failed; the bar hides" }
                emptyList()
            }
        }
    }

    /** [chars] as the bar's letters from the next publish on, the items they come with. */
    private fun showAlphabet(chars: List<LibraryFirstCharacter>) {
        val state = mutableState.value
        alphaLoaded = chars.size
        alpha = AlphaJump(chars, isTitleSortDescending(state.sort?.key, state.sortDescending))
    }

    /**
     * Whether the alphabet bar shows. Never for folders, nor for seasons and episodes, whose cards carry their show's
     * name while the servers file them under their own ("Season 1", an episode's title): a letter would pick by a name
     * the grid doesn't show.
     */
    private fun showsAlphaBar(state: BrowseUiState): Boolean {
        if (!canShowAlphaBar(state)) return false
        return if (backend == BackendKind.PLEX) {
            alphaLoaded >= 6 && state.total >= 80
        } else {
            alphaLoaded > 0 && (state.total >= 80 || alphaPrefix != null)
        }
    }

    /** The grouping and, on Plex, whose letters scroll, the sort allow the alphabet bar. */
    private fun canShowAlphaBar(state: BrowseUiState): Boolean {
        if (state.grouping in NO_ALPHABET_GROUPINGS) return false
        if (backend != BackendKind.PLEX) return true
        val sort = state.sort?.getSortKey(state.sortDescending).orEmpty()
        return sort.isEmpty() || sort.startsWith("titleSort")
    }

    /**
     * The user picked [letter] on the bar. Plex: the index to scroll to (its first item). Jellyfin and Emby: the list
     * filters to names starting with it (the active letter again clears it) and reloads from the top; null.
     */
    fun selectLetter(letter: String): Int? {
        if (backend == BackendKind.PLEX) {
            val index = alpha.indexFor(letter) ?: return null
            mutableScrollLetter.value = letter
            return index
        }
        alphaPrefix = if (alphaPrefix == letter) null else letter
        reloadItems()
        return null
    }

    /** The bar's rows for at most [count] rows ([AlphaJump.rows]). */
    fun alphaRows(count: Int): List<List<String>> = alpha.rows(count)

    /** Clears the name prefix filtering the list (Jellyfin, Emby), the list again from the top. */
    fun clearLetter() {
        if (alphaPrefix == null) return
        alphaPrefix = null
        reloadItems()
    }

    /**
     * What the grid shows now, from [first] for [count] items: loads ahead and behind, evicts what is far, moves the
     * bar's letter; 200 ms after the last call it backfills the visible range.
     */
    fun visibleRange(first: Int, count: Int) {
        firstVisible = first
        visibleCount = count
        val fetch = browseFetchSize(backend)
        pages.prefetchAhead(first, count, fetch)
        if (backend == BackendKind.PLEX && alpha.letters.isNotEmpty()) mutableScrollLetter.value = alpha.letterAt(first + maxOf(columns, 1) - 1)
        rangeJob?.cancel()
        rangeJob = scope.launch {
            delay(SETTLE)
            pages.ensureRangeLoaded(first, count, buffer = fetch / 2)
            pages.evictDistant(first)
        }
    }

    /** A skeleton at [index] showed: loads its page. */
    fun ensureIndexLoaded(index: Int) = pages.ensureIndexLoaded(index, browseFetchSize(backend))

    /** Groups by [grouping], saved for the library; sorts reload first when the grouping sorts as another type. */
    fun setGrouping(grouping: BrowseGrouping) {
        val previous = mutableState.value.grouping
        if (grouping == previous) return
        groupingJob?.cancel()
        groupingJob = scope.launch {
            prefs.setGrouping(library.globalKey, grouping.key, profileId)
            if (grouping == BrowseGrouping.FOLDERS || previous == BrowseGrouping.FOLDERS) {
                // The grouping chip names the pick at once; the rest of the options stay until the reload's come.
                mutableState.value = mutableState.value.copy(grouping = grouping)
                return@launch reload()
            }
            mutableState.value = mutableState.value.copy(grouping = grouping)
            if (sortLibraryType(grouping) != sortLibraryType(previous)) {
                val sorts = try {
                    requireClient().fetchSortOptions(library.id, sortLibraryType(grouping))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, e) { "Sorts for $grouping failed" }
                    mutableState.value.sorts
                }
                val kept = mutableState.value.sort?.takeIf { selected -> sorts.any { it.key == selected.key } }
                mutableState.value = mutableState.value.copy(sorts = sorts, sort = kept, sortDescending = kept != null && mutableState.value.sortDescending)
            }
            reloadItems()
        }
    }

    /**
     * Commits [filters]: the filter editor's once it closes, a filter menu's on each pick. Saved and reloaded only when
     * they changed and the editor or menu was opened on this library ([libraryKey]).
     */
    fun applyFilters(filters: List<LibraryFilter>, libraryKey: String = library.globalKey) {
        if (libraryKey != library.globalKey || filters == mutableState.value.selectedFilters) return
        mutableState.value = mutableState.value.copy(selectedFilters = filters)
        alphaPrefix = null
        scope.launch {
            prefs.setFilters(filters, library.globalKey, profileId)
            reloadItems()
        }
    }

    /** Commits a sort pick, once the sheet closes and only when it changed; null clears the sort (and its saved value). */
    fun applySort(sort: MediaSort?, descending: Boolean) {
        val state = mutableState.value
        if (sort?.key == state.sort?.key && (sort == null || descending == state.sortDescending)) return
        mutableState.value = state.copy(sort = sort, sortDescending = sort != null && descending)
        scope.launch {
            if (sort == null) prefs.clearSort(library.globalKey, profileId) else prefs.setSort(library.globalKey, sort.key, descending, profileId)
            reloadItems()
        }
    }

    /** Applies the sort menu's row at [index] ([BrowseUiState.sortMenu], [SortMenu.pick]). */
    fun pickSort(index: Int) {
        val pick = mutableState.value.sortMenu.pick(index) ?: return
        applySort(pick.sort, pick.descending)
    }

    /**
     * The values of [filter]'s list: Jellyfin's and Emby's as listed with the fields, Plex's fetched per field. Runs on
     * the main thread whichever thread calls, since the store and [FilterValueNames] are main-thread state.
     *
     * @throws Exception when the values can't be read (Plex's request failed, the server is gone): Swift's caller shows
     *   the field as failed to load, with a retry.
     */
    @Throws(Exception::class)
    suspend fun filterValues(filter: MediaFilter): List<MediaFilterValue> = withContext(Dispatchers.Main.immediate) {
        if (backend != BackendKind.PLEX) return@withContext cachedValues[filter.filter].orEmpty()
        val values = (requireClient() as PlexClient).fetchFilterValues(filter.key)
        val serverId = library.serverId
        if (serverId != null) {
            val titles = HashMap<String, String>(values.size * 2)
            for (value in values) titles[valueId(filter, value)] = value.title
            FilterValueNames.rememberField(serverId, library.globalKey, filter.filter, titles)
        }
        values
    }

    /** The id a value is stored by in a clause. */
    fun valueId(filter: MediaFilter, value: MediaFilterValue): String = libraryFilterValueId(value.key, filter.filter)

    /** The item behind a card. */
    fun item(cardId: String): MediaItem? = pages.items.values.firstOrNull { it.globalKey == cardId }?.let(context::known) ?: folderTree?.item(cardId)

    /** The folder tree, while grouping by folders. */
    val folders: FolderTree? get() = folderTree

    override suspend fun liveRefresh() {
        val state = mutableState.value
        if (state.grouping == BrowseGrouping.FOLDERS) {
            val epoch = snapshotEpoch()
            if (folderTree?.loadRoot() == true) recordEpoch(epoch) else releaseEpoch()
            return
        }
        if (state.load != LoadState.CONTENT) return reload()
        val epoch = snapshotEpoch()
        val starts = scrollStarts
        val anchorId = pages.items[firstVisible]?.globalKey
        val load = generation
        // The letters come alongside the span and show with it, as on a load.
        val anchor = coroutineScope {
            val letters = async { alphabet() }
            pages.repopulate({ it.globalKey }, anchorId, maxSpan = LIVE_SPAN, windowCenter = firstVisible) {
                val chars = letters.await()
                if (isCurrent(load)) showAlphabet(chars)
            }.also { letters.cancel() }
        }
        if (anchor == null) return releaseEpoch()
        recordEpoch(epoch)
        mutableState.value = mutableState.value.copy(load = if (pages.total == 0) LoadState.EMPTY else LoadState.CONTENT)
        val old = anchor.oldIndex
        val new = anchor.newIndex
        if (old != null && new != null && old != new && !scrolling && scrollStarts == starts) mutableJumps.tryEmit(new)
    }

    /** Never the folders: their tree refreshes its root alone, not the folders opened in it. */
    override val showsWhole: Boolean
        get() = mutableState.value.let { it.load == LoadState.CONTENT && it.grouping != BrowseGrouping.FOLDERS } && pages.error == null && !pages.isLoading

    override fun refreshOptions() {
        context.client()?.let { loadFiltersInBackground(it, ++contentLoad) }
    }

    override fun onShown() {
        folderTree?.onShown()
    }

    /** Fetches the listed titles [affected] names again and swaps them in; a container left empty goes. */
    private suspend fun refetch(affected: (MediaItem) -> Boolean) {
        // Pairs, not the map's entries: on Native an entry reads the live map and throws once it changed.
        for ((index, item) in pages.items.toList()) {
            if (!affected(item)) continue
            val land = context.landing()
            val fresh = try {
                requireClient().fetchItem(item.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, e) { "Refreshing ${item.id} failed" }
                null
            } ?: continue
            // A reload, re-sort or deletion meanwhile may have put another title in this slot.
            val held = pages.items[index]?.takeIf { it.globalKey == item.globalKey } ?: continue
            if (fresh.leafCount == 0) remove(listOf(index)) else pages.replace(index, held, land?.one(fresh) ?: fresh)
        }
    }

    /** Takes the items at [indexes] out. The pages on their way go with them, so what shows is asked for again. */
    private fun remove(indexes: Collection<Int>) {
        if (indexes.isEmpty()) return
        // From the end: each one taken out moves up those after it.
        indexes.sortedDescending().forEach(pages::removeAndShift)
        if (visibleCount > 0) visibleRange(firstVisible, visibleCount)
    }

    /** Takes [event]'s item, and what it held, out of the grid and the folders. */
    private fun drop(event: HierarchicalEvent) {
        folderTree?.onDeleted(event.itemId)
        remove(pages.items.filterValues(event::isOrHolds).keys)
    }

    /** Takes the episodes being deleted off their parents' counts, which are read again once they are ([refetch]). */
    private fun countDown(event: RemovalEvent) {
        for (parentId in event.parentChain) {
            val (index, parent) = pages.items.entries.firstOrNull { it.value.id == parentId }?.toPair() ?: continue
            val left = (parent.leafCount ?: continue) - event.leafCount
            if (left <= 0) remove(listOf(index)) else pages.replace(index, parent, parent.copy(leafCount = left))
        }
    }

    private fun publish() {
        val state = mutableState.value
        val options = context.cardOptions()
        val shape = gridShape(state.grouping, options.episodePosterMode)
        val client = context.client()
        val items = pages.items.mapValues { context.known(it.value) }
        val cards = madeCards.cards(items, Triple(client, options, shape)) { _, it -> it.toCardUi(client, options).copy(shape = shape) }
        val total = pages.total
        var next = state.copy(
            total = total,
            cards = cards,
            shape = shape,
            folders = folderTree?.state,
            pageError = pages.error?.let(::errorText),
            pageRetrying = pages.error != null && pages.isLoading,
            load = when {
                state.load == LoadState.ERROR -> LoadState.ERROR
                state.grouping == BrowseGrouping.FOLDERS -> folderTree?.state?.load ?: LoadState.LOADING
                state.load == LoadState.LOADING && total == 0 -> LoadState.LOADING
                total == 0 -> LoadState.EMPTY
                else -> LoadState.CONTENT
            },
        )
        val showsBar = showsAlphaBar(next)
        next = next.copy(
            alphaLetters = if (showsBar) alpha.letters else emptyList(),
            filterLetter = alphaPrefix.takeIf { backend != BackendKind.PLEX },
        )
        mutableState.value = next
        if (backend == BackendKind.PLEX) mutableScrollLetter.value = mutableScrollLetter.value?.takeIf { showsBar }
    }

    private fun gridShape(grouping: BrowseGrouping, mode: EpisodePosterMode): CardShape = when {
        grouping == BrowseGrouping.EPISODES && mode == EpisodePosterMode.EPISODE_THUMBNAIL -> CardShape.WIDE
        grouping.isMusic -> CardShape.SQUARE
        library.kind == MediaKind.CLIP -> CardShape.WIDE
        else -> CardShape.POSTER
    }

    /** The library type sorts are asked for: albums and tracks sort as themselves, the rest as the library's kind. */
    private fun sortLibraryType(grouping: BrowseGrouping): String = when (grouping) {
        BrowseGrouping.ALBUMS -> MediaKind.ALBUM.id
        BrowseGrouping.TRACKS -> MediaKind.TRACK.id
        else -> library.kind.id
    }

    override fun refreshCards() {
        folderTree?.refreshRows() ?: publish()
    }

    override fun close() {
        folderTree?.close()
        pages.reset()
        super.close()
    }

    companion object {
        private const val TAG = "LibraryBrowse"
        private val NO_ALPHABET_GROUPINGS = setOf(BrowseGrouping.FOLDERS, BrowseGrouping.SEASONS, BrowseGrouping.EPISODES)
        private const val VIDEO_TYPES = "1,2,3,4"
        private const val LIVE_SPAN = 600
        private val SETTLE = 200.milliseconds

        /** Yes/no fields first, the others in the server's order. */
        fun booleansFirst(filters: List<MediaFilter>): List<MediaFilter> = filters.filter { it.isBoolean } + filters.filterNot { it.isBoolean }
    }
}
