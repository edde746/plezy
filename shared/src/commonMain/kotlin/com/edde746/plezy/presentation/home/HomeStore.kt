package com.edde746.plezy.presentation.home

import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.catalog.CatalogItem
import com.edde746.plezy.catalog.CatalogRowId
import com.edde746.plezy.catalog.CatalogSource
import com.edde746.plezy.log.Log
import com.edde746.plezy.model.MediaHub
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.presentation.browse.CardOptions
import com.edde746.plezy.presentation.browse.HubIcon
import com.edde746.plezy.presentation.browse.HubUi
import com.edde746.plezy.presentation.browse.LoadState
import com.edde746.plezy.presentation.browse.MediaActions
import com.edde746.plezy.presentation.browse.MediaCardUi
import com.edde746.plezy.presentation.browse.MenuPlace
import com.edde746.plezy.presentation.explore.CatalogSourcesState
import com.edde746.plezy.presentation.explore.toCatalogCard
import com.edde746.plezy.presentation.layout.CardShape
import com.edde746.plezy.presentation.browse.toCardUi
import com.edde746.plezy.presentation.browse.toHubUi
import com.edde746.plezy.presentation.layout.hubShape
import com.edde746.plezy.presentation.navigation.PlezyNavigator
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.presentation.navigation.TopLevelDestination
import com.edde746.plezy.servers.DEFAULT_HUB_LIBRARY_KINDS
import com.edde746.plezy.servers.WatchStateStore
import com.edde746.plezy.servers.childScope
import com.edde746.plezy.settings.HomeRowSlot
import com.edde746.plezy.strings.T
import com.edde746.plezy.model.EpisodePosterMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * Home as the UIs draw it ([HomeStore]).
 *
 * @param load LOADING while Continue Watching is on its way and nothing shows (a spinner), ERROR when the first load
 *   failed (with [error], the failure's own text, and Retry), EMPTY when both halves loaded nothing.
 * @param continueWatching Continue Watching's row (Home's first shelf), null while empty.
 * @param hubsLoading the hubs are on their way with none shown: loading shelves.
 * @param failedServers the servers Home shows without, as a notice with Retry above the hubs ([DiscoverState.failedServerIds],
 *   coming with the rows that leave them out); null when none failed or outside CONTENT.
 * @param retrying a pass is under way while [failedServers] shows: its Retry's spinner.
 * @param message a one-off message to show (a failed Refresh), until [HomeStore.messageShown].
 * @param libraries the visible libraries' shortcuts, after Home's own in its chip row ([libraryShortcuts]).
 * @param loadingShape the shape Continue Watching's loading shelf takes: its cards' usual shape under the card
 *   settings (wide with episode thumbnails), so the row keeps its height as the cards arrive.
 * @param shortcutsShown the chip row shows: it has been whole ([LibraryRow.settled], as the profile's servers answered,
 *   now or the last time, [KnownLibraryRow]) while this Home lived, so the row shows at once rather than change in
 *   steps, and stays while the libraries load again.
 * @param loadingHubs the shapes of the hubs' loading shelves while [hubsLoading], one per shelf: the shapes of the rows
 *   to come as the chip row's libraries tell them ([homeLoadingShelves]), none until the row is whole, so no shelf
 *   changes shape under the user.
 * @param showContinueWatchingLoading whether Continue Watching's loading shelf belongs at the top while [load] is
 *   [LoadState.LOADING] (true only when Continue Watching is visible and ordered first).
 */
data class HomeUiState(
    val load: LoadState,
    val continueWatching: HubUi?,
    val hubs: List<HubUi>,
    val hubsLoading: Boolean,
    val error: String?,
    val failedServers: String? = null,
    val retrying: Boolean = false,
    val message: String? = null,
    val libraries: List<LibraryShortcutUi> = emptyList(),
    val loadingShape: CardShape = CardShape.POSTER,
    val shortcutsShown: Boolean = true,
    val loadingHubs: List<CardShape> = emptyList(),
    val showContinueWatchingLoading: Boolean = true,
) {
    /** Every row in order: Continue Watching, then the hubs. */
    val rows: List<HubUi> get() = listOfNotNull(continueWatching) + hubs
}

/** The hubs' loading shelves where the libraries tell nothing of the rows to come. */
private val GENERIC_LOADING_SHELVES = List(3) { CardShape.POSTER }

/**
 * The shapes of Home's loading shelves under the chips once its [libraries] (the visible ones, in the hubs' order) are
 * known: a Jellyfin or Emby library of a kind Home lists has one row there, its Recently Added (Latest Albums for music),
 * whose shape its kind decides: wide for home and music videos, square for music, a poster for movies and shows. A Plex
 * library's rows are its server's hubs, as many as it sends, so from the first Plex library on the shelves stay posters.
 */
fun homeLoadingShelves(libraries: List<LibraryShortcutUi>): List<CardShape> {
    val known = libraries.asSequence()
        .takeWhile { it.backend.usesMediaBrowserApi }
        .filter { it.kind in DEFAULT_HUB_LIBRARY_KINDS }
        .map {
            when (it.kind) {
                MediaKind.CLIP -> CardShape.WIDE
                MediaKind.ARTIST -> CardShape.SQUARE
                else -> CardShape.POSTER
            }
        }
        .take(GENERIC_LOADING_SHELVES.size)
        .toList()
    return known + GENERIC_LOADING_SHELVES.drop(known.size)
}

/** Consolidated Home display preferences observed in a single repository query. */
data class HomeDisplaySettings(
    val showServerName: Boolean = false,
    val showWatchlistOnHome: Boolean = true,
    val rowOrder: List<String> = emptyList(),
    val hiddenRows: List<String> = emptyList(),
    val showExploreTab: Boolean = true,
)

/**
 * Home's screen state over the active profile's [DiscoverStore] ([discover] follows profile switches): the rows as
 * cards under the card settings ([cardOptions]), the server's name after a hub's title when [HomeDisplaySettings.showServerName]
 * is on or the hubs come from several servers, the chip row's libraries ([libraryRow]), and what the screen does: open a card
 * ([open], Continue Watching's play directly), View all ([openHub]), Refresh ([refresh], a failure as
 * [HomeUiState.message], [refreshing] until it ends), the card's menu ([menu]), a library's shortcut ([openLibrary], as
 * the sidebar's library rows: [selectLibrary]). Its [state] starts from its sources' current values, so Home's first
 * frame is as whole as they are. Main thread only.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeStore(
    private val discover: StateFlow<DiscoverStore>,
    private val clients: (ServerId) -> MediaBackend?,
    cardOptions: StateFlow<CardOptions>,
    homeSettings: Flow<HomeDisplaySettings>,
    watchState: WatchStateStore?,
    private val actions: MediaActions,
    private val navigator: PlezyNavigator,
    libraryRow: StateFlow<LibraryRow>,
    private val selectLibrary: (globalKey: String) -> Unit,
    parentScope: CoroutineScope,
    private val catalogSources: StateFlow<CatalogSourcesState>? = null,
    private val openExplore: () -> Unit = { navigator.pick(TopLevelDestination.EXPLORE) },
    private val initialHomeSettings: HomeDisplaySettings = HomeDisplaySettings(),
) {
    /** Convenience constructor for tests with an explicit [showServerName] flow. */
    constructor(
        discover: StateFlow<DiscoverStore>,
        clients: (ServerId) -> MediaBackend?,
        cardOptions: StateFlow<CardOptions>,
        showServerName: StateFlow<Boolean>,
        watchState: WatchStateStore?,
        actions: MediaActions,
        navigator: PlezyNavigator,
        libraryRow: StateFlow<LibraryRow>,
        selectLibrary: (globalKey: String) -> Unit,
        scope: CoroutineScope,
    ) : this(
        discover = discover,
        clients = clients,
        cardOptions = cardOptions,
        homeSettings = showServerName.map { HomeDisplaySettings(showServerName = it) },
        watchState = watchState,
        actions = actions,
        navigator = navigator,
        libraryRow = libraryRow,
        selectLibrary = selectLibrary,
        parentScope = scope,
        initialHomeSettings = HomeDisplaySettings(showServerName = showServerName.value),
    )

    private val scope = parentScope.childScope()

    private data class WatchlistEntry(val item: CatalogItem, val card: MediaCardUi)

    private val data: Flow<DiscoverState> = discover.flatMapLatest { store ->
        store.state.flatMapLatest { state ->
            // Continue Watching's and the hubs' progress and watched marks follow the watch-state overlay between fetches.
            watchState?.freshWatchState(state.onDeck + state.hubs.flatMap { it.items })?.map(state::withItems) ?: flowOf(state)
        }
    }
    private val mutableMessage = MutableStateFlow<String?>(null)
    private val mutableRefreshing = MutableStateFlow(false)
    private val mutableWatchlistEntries = MutableStateFlow<List<WatchlistEntry>>(emptyList())
    private var watchlistChangesJob: Job? = null
    private var watchlistFetchJob: Job? = null
    private var activeWatchlistSource: CatalogSource? = null

    /** The most recent [refresh] is still running; the rows keep showing meanwhile. */
    val refreshing: StateFlow<Boolean> = mutableRefreshing.asStateFlow()

    /** Bumped by every [refresh]; only the latest one ends [refreshing]. */
    private var refreshes = 0

    /** The chip row has been whole ([HomeUiState.shortcutsShown]). */
    private var shortcutsShown = false

    /** Tracks whether the active [DiscoverStore] has finished its initial Continue Watching load at least once. */
    private var seenDiscover: DiscoverStore? = null
    private var discoverLoadedOnce = false

    private val rawHomeSettings: StateFlow<HomeDisplaySettings?> = homeSettings
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, null)

    private val homeSettingsState: Flow<HomeDisplaySettings> = rawHomeSettings
        .map { it ?: initialHomeSettings }
        .distinctUntilChanged()

    private val hasWatchlistSource: Flow<Boolean> =
        catalogSources?.map { sources -> watchlistSourceOf(sources) != null }?.distinctUntilChanged() ?: flowOf(false)

    // Wait for the first real DB emission before fetching Watchlist so a stored false preference
    // never triggers an unsolicited network call on boot or profile switch.
    private val watchlistVisibleFlow: Flow<Boolean> = rawHomeSettings
        .map { it?.showWatchlistOnHome }
        .distinctUntilChanged()
        .map { it == true }
        .distinctUntilChanged()

    private data class HomeLayoutConfig(
        val showServerName: Boolean,
        val watchlistAvailable: Boolean,
        val watchlistCards: List<MediaCardUi>,
        val rowOrder: List<String>,
        val hiddenRows: Set<String>,
        val showExploreTab: Boolean,
    )

    private val layoutConfig = combine(
        homeSettingsState,
        mutableWatchlistEntries,
        hasWatchlistSource,
    ) { settings, watchlistEntries, hasSource ->
        val hiddenSet = sanitizeHiddenRows(settings.hiddenRows)
        val watchlistCards = if (settings.showWatchlistOnHome) {
            watchlistEntries.map { it.card }
        } else {
            emptyList()
        }
        HomeLayoutConfig(
            showServerName = settings.showServerName,
            watchlistAvailable = settings.showWatchlistOnHome && hasSource,
            watchlistCards = watchlistCards,
            rowOrder = settings.rowOrder,
            hiddenRows = hiddenSet,
            showExploreTab = settings.showExploreTab,
        )
    }

    val state: StateFlow<HomeUiState> = combine(
        combine(data, cardOptions, mutableMessage, ::Triple),
        combine(libraryRow, layoutConfig, ::Pair),
    ) { (discoverState, options, message), (row, config) ->
        uiState(discoverState, options, message, row, config)
    }.stateIn(
        scope,
        SharingStarted.Eagerly,
        uiState(
            discover.value.state.value,
            cardOptions.value,
            null,
            libraryRow.value,
            HomeLayoutConfig(
                showServerName = initialHomeSettings.showServerName,
                watchlistAvailable = initialHomeSettings.showWatchlistOnHome && (catalogSources?.value?.let(::watchlistSourceOf) != null),
                watchlistCards = emptyList(),
                rowOrder = initialHomeSettings.rowOrder,
                hiddenRows = sanitizeHiddenRows(initialHomeSettings.hiddenRows),
                showExploreTab = initialHomeSettings.showExploreTab,
            ),
        ),
    )

    init {
        // Home in view again (its tab, the player or a screen over it closing), or picked again while it shows: stale
        // hubs reload, else Continue Watching takes what was played.
        scope.launch { navigator.covered(Route.Home).filter { !it }.collect { discover.value.onShown() } }
        scope.launch { navigator.reselected.filter { it == TopLevelDestination.HOME }.collect { discover.value.onShown() } }
        if (catalogSources != null) {
            scope.launch {
                combine(watchlistVisibleFlow, catalogSources) { enabled, sources ->
                    if (!enabled) null else watchlistSourceOf(sources)
                }.distinctUntilChanged().collect { source ->
                    activeWatchlistSource = source
                    watchlistChangesJob?.cancel()
                    watchlistFetchJob?.cancel()
                    // Always clear entries from a previous catalog source before loading the new one.
                    mutableWatchlistEntries.value = emptyList()
                    if (source != null) {
                        fetchWatchlist(source)
                        watchlistChangesJob = scope.launch {
                            source.watchlistChanges.collect { fetchWatchlist(source) }
                        }
                    }
                }
            }
        }
    }

    /** Stops Home's coroutines and flows when its route leaves the back stack or profile changes. */
    fun close() {
        scope.cancel()
    }

    private fun fetchWatchlist(source: CatalogSource): Job {
        watchlistFetchJob?.cancel()
        val job = scope.launch {
            try {
                val page = source.fetchRow(CatalogRowId.WATCHLIST, page = 1, limit = 25)
                if (activeWatchlistSource === source) {
                    mutableWatchlistEntries.value = page.items.mapNotNull { item ->
                        item.toMediaItem().toCatalogCard(posterPx = 300, backdropPx = 1280)?.let { card ->
                            WatchlistEntry(item, card)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, e) { "Home watchlist fetch failed" }
            }
        }
        watchlistFetchJob = job
        return job
    }

    /** The item behind the card [cardId] (its global key). */
    fun item(cardId: String): MediaItem? {
        val current = discover.value.state.value
        return current.onDeck.firstOrNull { it.globalKey == cardId } ?: current.hubs.firstNotNullOfOrNull { hub -> hub.items.firstOrNull { it.globalKey == cardId } }
    }

    /** Opens the card [cardId] of the row [hubId]; Continue Watching's play directly. */
    fun open(hubId: String, cardId: String) {
        if (hubId == WATCHLIST_ID) {
            val entry = mutableWatchlistEntries.value.firstOrNull { it.card.id == cardId || it.item.entryIdentityKey == cardId } ?: return
            navigator.navigate(Route.CatalogDetail(entry.item))
            return
        }
        val item = item(cardId) ?: return
        actions.open(item, playDirectly = hubId == CONTINUE_WATCHING_ID)
    }

    /** Opens the row [hubId]'s View all. */
    fun openHub(hubId: String) {
        if (hubId == WATCHLIST_ID) {
            if ((rawHomeSettings.value ?: initialHomeSettings).showExploreTab) openExplore()
            return
        }
        val hub = state.value.rows.firstOrNull { it.id == hubId } ?: return
        navigator.navigate(Route.HubDetail(hubId, hub.title))
    }

    /** Opens the menu of the card [cardId] of the row [hubId] ([MediaActions.menu]); Watchlist cards have no media menu. */
    fun menu(hubId: String, cardId: String) {
        if (hubId == WATCHLIST_ID) return
        val item = item(cardId) ?: return
        actions.menu.open(item, MenuPlace(continueWatching = hubId == CONTINUE_WATCHING_ID))
    }

    /** Opens the library [globalKey] in Libraries, as the sidebar's row of it does. */
    fun openLibrary(globalKey: String) {
        if (state.value.libraries.none { it.globalKey == globalKey }) return
        selectLibrary(globalKey)
    }

    /** Loads again after an error, or with the servers Home shows without ([HomeUiState.failedServers]). */
    fun retry() {
        activeWatchlistSource?.let(::fetchWatchlist)
        discover.value.load()
    }

    /** The toolbar's Refresh: everything again; a pass that reached no server says so ([message]). */
    fun refresh() {
        val ticket = ++refreshes
        mutableRefreshing.value = true
        scope.launch {
            try {
                val watchlistJob = activeWatchlistSource?.let(::fetchWatchlist)
                val outcome = discover.value.refreshNow()
                watchlistJob?.join()
                if (outcome == DiscoverRefreshOutcome.FAILED) mutableMessage.value = T.errors.unableToLoad(T.discover.title)
                if (outcome == DiscoverRefreshOutcome.DEGRADED) Log.i(TAG) { "Refresh reached only some servers" }
            } finally {
                if (ticket == refreshes) mutableRefreshing.value = false
            }
        }
    }

    fun messageShown() {
        mutableMessage.value = null
    }

    private fun uiState(
        data: DiscoverState,
        options: CardOptions,
        message: String?,
        row: LibraryRow,
        config: HomeLayoutConfig,
    ): HomeUiState {
        if (row.settled) shortcutsShown = true
        val currentDiscover = discover.value
        if (currentDiscover !== seenDiscover) {
            seenDiscover = currentDiscover
            discoverLoadedOnce = false
        }
        if (!data.isLoading) discoverLoadedOnce = true

        val continueWatching = continueWatchingRow(data.onDeck, data.hasMoreContinueWatching, options)
        val spansServers = data.hubs.mapNotNull { it.serverId }.toSet().size > 1
        val serverHubPairs = data.hubs.mapNotNull { hub ->
            val ui = hub.toHubUi(hub.serverId?.let { ServerId.tryParse(it) }?.let(clients), options)
            val titled = if ((config.showServerName || spansServers) && hub.serverName != null) ui.copy(serverName = hub.serverName) else ui
            if (titled.items.isNotEmpty()) hub to titled else null
        }
        val watchlistHub = config.watchlistCards.takeIf { it.isNotEmpty() }?.let { cards ->
            HubUi(
                id = WATCHLIST_ID,
                title = T.explore.rows.watchlist,
                items = cards,
                shape = CardShape.POSTER,
                icon = HubIcon.BOOKMARK,
                more = config.showExploreTab,
            )
        }
        val ordered = orderHomeRows(
            continueWatching = continueWatching,
            serverHubPairs = serverHubPairs,
            watchlistHub = watchlistHub,
            rowOrder = config.rowOrder,
            hiddenRowKeys = config.hiddenRows,
        )
        val noVisibleRows = ordered.continueWatching == null && ordered.hubs.isEmpty()
        val initialDiscoverLoading = !discoverLoadedOnce && data.isLoading
        val load = when {
            data.onDeckLoad == DiscoverLoad.ERROR -> LoadState.ERROR
            initialDiscoverLoading || (data.isLoading && noVisibleRows) -> LoadState.LOADING
            !data.isLoading && !data.areHubsLoading && noVisibleRows -> LoadState.EMPTY
            else -> LoadState.CONTENT
        }
        val firstVisibleSlot = HomeRowSlot.normalizeOrder(config.rowOrder).firstOrNull { slot ->
            if (slot == HomeRowSlot.WATCHLIST) config.watchlistAvailable else slot.key !in config.hiddenRows
        }
        val showContinueWatchingLoading = firstVisibleSlot == HomeRowSlot.CONTINUE_WATCHING
        val anyServerHubSlotVisible = SERVER_HUB_SLOTS.any { it.key !in config.hiddenRows }
        val failedServers = data.failedServerIds.takeIf { load == LoadState.CONTENT && it.isNotEmpty() }
            ?.joinToString(", ") { id -> clients(id)?.serverName ?: id.value }
            ?.let { T.discover.serversFailed(it) }
        return HomeUiState(
            load = load,
            continueWatching = if (load == LoadState.LOADING) null else ordered.continueWatching,
            hubs = if (load == LoadState.LOADING) emptyList() else ordered.hubs,
            hubsLoading = data.areHubsLoading && serverHubPairs.isEmpty() && anyServerHubSlotVisible,
            error = if (load == LoadState.ERROR) data.error ?: T.errors.unableToLoad(T.discover.title) else null,
            failedServers = failedServers,
            retrying = failedServers != null && (data.isLoading || data.areHubsLoading),
            message = message,
            libraries = row.libraries,
            loadingShape = if (options.episodePosterMode == EpisodePosterMode.EPISODE_THUMBNAIL) CardShape.WIDE else CardShape.POSTER,
            shortcutsShown = shortcutsShown,
            loadingHubs = if (row.settled) homeLoadingShelves(row.libraries) else emptyList(),
            showContinueWatchingLoading = showContinueWatchingLoading,
        )
    }

    /**
     * Continue Watching is a mixed row whatever it holds now: with episode thumbnails every card is wide (movies and shows
     * in their wide art), so the row has its loading shelf's shape ([HomeUiState.loadingShape]) and keeps it as its kinds
     * change.
     */
    private fun continueWatchingRow(onDeck: List<MediaItem>, more: Boolean, options: CardOptions): HubUi? {
        if (onDeck.isEmpty()) return null
        val mixed = options.copy(mixedHub = true)
        val cards = onDeck.map { it.toCardUi(client(it), mixed) }
        return HubUi(
            id = CONTINUE_WATCHING_ID,
            title = T.discover.continueWatching,
            items = cards,
            shape = hubShape(cards.map { it.shape }, options.episodePosterMode == EpisodePosterMode.EPISODE_THUMBNAIL),
            more = more,
            continueWatching = true,
        )
    }

    private fun client(item: MediaItem): MediaBackend? = ServerId.tryParse(item.serverId)?.let(clients)

    companion object {
        /** Continue Watching's row id: its View all route and focus memory. */
        const val CONTINUE_WATCHING_ID = "continue_watching"

        /** Optional Watchlist row id on Home. */
        const val WATCHLIST_ID = "home_watchlist"

        private val MUSIC_HUB_TYPES = setOf("artist", "album", "track", "music", "audio")
        private val TV_HUB_TYPES = setOf("show", "season", "episode")
        private val TV_TITLE_REGEX = Regex("""\b(tv|television|shows?|episodes?)\b""")
        private val MOVIE_TITLE_REGEX = Regex("""\b(movies?|films?)\b""")
        private val TYPE_1_PARAM_REGEX = Regex("""(?:^|[?&])type=1(?:&|$)""")
        private val TYPE_2_PARAM_REGEX = Regex("""(?:^|[?&])type=2(?:&|$)""")

        internal fun isMusicHub(hub: MediaHub): Boolean {
            if (hub.type.lowercase() in MUSIC_HUB_TYPES) return true
            val ident = hub.identifier?.lowercase().orEmpty()
            if (ident.startsWith("music.") || ".music." in ident || ident.endsWith(".music")) return true
            return hub.items.isNotEmpty() && hub.items.all { it.kind.isMusic }
        }

        internal fun isRecentlyAddedHub(hub: MediaHub): Boolean {
            if (isMusicHub(hub)) return false
            val ident = hub.identifier?.lowercase().orEmpty()
            if ("recentlyreleased" in ident || "recently_released" in ident || ".recent.released" in ident) return false
            if ("recentlyadded" in ident || "recently_added" in ident) return true
            if (ident.endsWith(".recent") || ".recent." in ident) return true
            val id = hub.id.lowercase()
            if ("recentlyadded" in id || "recently_added" in id) return true
            return "recently added" in hub.title.lowercase()
        }

        internal fun isTvHub(hub: MediaHub): Boolean {
            if (hub.type.lowercase() in TV_HUB_TYPES) return true
            val ident = hub.identifier?.lowercase().orEmpty()
            if (ident.startsWith("tv.") || ".tv." in ident || "television" in ident) return true
            if (TYPE_2_PARAM_REGEX.containsMatchIn(hub.id.lowercase())) return true
            if (hub.items.isNotEmpty()) {
                return hub.items.all { it.kind == MediaKind.SHOW || it.kind == MediaKind.SEASON || it.kind == MediaKind.EPISODE }
            }
            return TV_TITLE_REGEX.containsMatchIn(hub.title.lowercase())
        }

        internal fun isMovieHub(hub: MediaHub): Boolean {
            if (hub.type.lowercase() == "movie") return true
            val ident = hub.identifier?.lowercase().orEmpty()
            if (ident.startsWith("movie.") || ".movie." in ident || ".movies." in ident) return true
            if (TYPE_1_PARAM_REGEX.containsMatchIn(hub.id.lowercase())) return true
            if (hub.items.isNotEmpty()) {
                return hub.items.all { it.kind == MediaKind.MOVIE }
            }
            return MOVIE_TITLE_REGEX.containsMatchIn(hub.title.lowercase())
        }

        private val SERVER_HUB_SLOTS = listOf(
            HomeRowSlot.RECENTLY_ADDED_TV,
            HomeRowSlot.RECENTLY_ADDED_MOVIES,
            HomeRowSlot.OTHER_VIDEO,
            HomeRowSlot.MUSIC,
        )

        private fun watchlistSourceOf(sources: CatalogSourcesState): CatalogSource? =
            sources.active?.takeIf { it.supportsWatchlist } ?: sources.watchlistCapableSource

        private fun sanitizeHiddenRows(keys: List<String>): Set<String> =
            keys.filterTo(HashSet()) { it.isNotBlank() && it != HomeRowSlot.WATCHLIST.key }

        internal data class OrderedHomeRows(
            val continueWatching: HubUi?,
            val hubs: List<HubUi>,
        )

        /**
         * Orders all Home rows according to [rowOrder] (default: Continue Watching -> Recently Added TV ->
         * Recently Added Movies -> Watchlist -> Other Video Recommendations -> Music) while respecting
         * [hiddenRowKeys]. Watchlist visibility is controlled via [watchlistHub] being non-null.
         */
        internal fun orderHomeRows(
            continueWatching: HubUi?,
            serverHubPairs: List<Pair<MediaHub, HubUi>>,
            watchlistHub: HubUi?,
            rowOrder: List<String> = emptyList(),
            hiddenRowKeys: Set<String> = emptySet(),
        ): OrderedHomeRows {
            val (musicHubs, videoHubs) = serverHubPairs.partition { (rawHub, _) -> isMusicHub(rawHub) }
            val indexedVideo = videoHubs.withIndex().toList()

            val recentTv = indexedVideo.filter { (_, pair) -> isRecentlyAddedHub(pair.first) && isTvHub(pair.first) }
            val recentMovies = indexedVideo.filter { (_, pair) ->
                isRecentlyAddedHub(pair.first) && !isTvHub(pair.first) && isMovieHub(pair.first)
            }

            // Exclude all recently-added TV and movie hubs from OTHER_VIDEO so hiding a category hides all of them.
            val claimedIndices = buildSet {
                recentTv.forEach { add(it.index) }
                recentMovies.forEach { add(it.index) }
            }
            val remainingVideo = indexedVideo.filterNot { it.index in claimedIndices }

            val slots = HomeRowSlot.normalizeOrder(rowOrder)
            val allRows = buildList {
                for (slot in slots) {
                    if (slot != HomeRowSlot.WATCHLIST && slot.key in hiddenRowKeys) continue
                    when (slot) {
                        HomeRowSlot.CONTINUE_WATCHING -> if (continueWatching != null) add(continueWatching)
                        HomeRowSlot.RECENTLY_ADDED_TV -> recentTv.forEach { add(it.value.second) }
                        HomeRowSlot.RECENTLY_ADDED_MOVIES -> recentMovies.forEach { add(it.value.second) }
                        HomeRowSlot.WATCHLIST -> if (watchlistHub != null) add(watchlistHub)
                        HomeRowSlot.OTHER_VIDEO -> remainingVideo.forEach { add(it.value.second) }
                        HomeRowSlot.MUSIC -> musicHubs.forEach { add(it.second) }
                    }
                }
            }
            return if (allRows.firstOrNull()?.continueWatching == true) {
                OrderedHomeRows(continueWatching = allRows.first(), hubs = allRows.drop(1))
            } else {
                OrderedHomeRows(continueWatching = null, hubs = allRows)
            }
        }

        private const val TAG = "Home"

        /** Continue Watching as a hub ([HubDetailStore]'s preview): mixed kinds, more when the row had more. */
        fun continueWatchingHub(onDeck: List<MediaItem>, more: Boolean): MediaHub = MediaHub(
            id = CONTINUE_WATCHING_ID,
            title = T.discover.continueWatching,
            type = "mixed",
            items = onDeck,
            identifier = "_continue_watching_",
            size = onDeck.size + if (more) 1 else 0,
            more = more,
        )
    }
}

/** This state with [items] in its rows' places: Continue Watching's first, then each hub's in turn. */
private fun DiscoverState.withItems(items: List<MediaItem>): DiscoverState {
    var start = onDeck.size
    return copy(
        onDeck = items.subList(0, start),
        hubs = hubs.map { hub -> hub.copy(items = items.subList(start, start + hub.items.size)).also { start += hub.items.size } },
    )
}
