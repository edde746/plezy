package com.edde746.plezy.presentation.libraries

import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.backend.localizedLoadErrorText
import com.edde746.plezy.image.Artwork
import com.edde746.plezy.image.ImageKind
import com.edde746.plezy.log.Log
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.LibraryChangeEvent
import com.edde746.plezy.model.LibraryGenre
import com.edde746.plezy.model.LibraryPage
import com.edde746.plezy.model.MediaHub
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.MediaLibrary
import com.edde746.plezy.model.MediaPlaylist
import com.edde746.plezy.model.isContinueWatchingHub
import com.edde746.plezy.presentation.browse.CardOptions
import com.edde746.plezy.presentation.browse.HubUi
import com.edde746.plezy.presentation.browse.LoadState
import com.edde746.plezy.presentation.browse.MediaCardUi
import com.edde746.plezy.presentation.browse.PagedCards
import com.edde746.plezy.presentation.browse.toCardUi
import com.edde746.plezy.presentation.browse.toHubUi
import com.edde746.plezy.presentation.layout.CardShape
import com.edde746.plezy.servers.childScope
import com.edde746.plezy.servers.DeletionEvent
import com.edde746.plezy.servers.DeletionOrigin
import com.edde746.plezy.servers.LibrariesStore
import com.edde746.plezy.servers.LibraryRefreshType
import com.edde746.plezy.servers.RefreshPacer
import com.edde746.plezy.servers.RemovalEvent
import com.edde746.plezy.servers.RemovedFrom
import com.edde746.plezy.servers.WatchLanding
import com.edde746.plezy.servers.WatchStateChangeType
import com.edde746.plezy.servers.WatchStateEvent
import com.edde746.plezy.servers.WatchStateStore
import com.edde746.plezy.servers.followRemovals
import com.edde746.plezy.strings.T
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.flow.filter

/**
 * What a library's tabs load from and follow.
 *
 * @param client the library's own server; null when it isn't connected (the tabs show an error, never another server's
 *   content).
 * @param visible the Libraries screen is on screen (not under another screen or behind another destination).
 */
class LibraryTabContext(
    val library: MediaLibrary,
    /** The library's server as connected now, null while it isn't. */
    val client: () -> MediaBackend?,
    val libraries: LibrariesStore,
    val libraryEvents: Flow<LibraryChangeEvent>,
    val watchStates: Flow<WatchStateEvent> = emptyFlow(),
    /** The watch state the app knows over the server's: the cards and the folder view's rows show it. */
    val watchState: WatchStateStore? = null,
    val deletions: Flow<DeletionEvent> = emptyFlow(),
    /** The removals the user makes, as they go: taken out at once, fetched back when refused. */
    val removals: Flow<RemovalEvent> = emptyFlow(),
    /** Playlists or collections changed in the app: those tabs load again. */
    val refreshes: Flow<LibraryRefreshType> = emptyFlow(),
    val cardOptions: () -> CardOptions = { CardOptions() },
    val visible: () -> Boolean = { true },
    val livePacing: LivePacing = LivePacing(),
    /** The clock the live refresh's cooldown is measured by. */
    val timeSource: TimeSource = TimeSource.Monotonic,
    /** Shows an error snackbar (a folder that failed to expand). */
    val notifyError: (String) -> Unit = {},
) {
    /** [item] with the watch state the app knows. */
    internal fun known(item: MediaItem): MediaItem = watchState?.apply(item) ?: item

    /** For a read of the library's server about to go out, whose items stand over the watch state the server took before. */
    internal fun landing(): WatchLanding? = watchState?.observing(client()?.cacheServerId)
}

/** The live push refresh's windows: a burst is merged over [debounce], passes are [cooldown] apart, a blocked one retries. */
data class LivePacing(val debounce: Duration = 3.seconds, val cooldown: Duration = 2.minutes, val blockedRetry: Duration = 15.seconds)

/**
 * One tab of one library. Its loads credit the library's content epoch they started under, on success only, so a
 * server push marks it stale (selected again, it reloads: [setActive]); while the tab is visible a push refreshes it in
 * place, paced, and one that came while the screen was out of view does as soon as it is back ([onSurfaceVisible]). A
 * load superseded by a newer one is discarded. Nothing loads until the first [reload]. Main thread only; [close] it when
 * the library or the screen goes.
 */
abstract class LibraryTabStore internal constructor(protected val context: LibraryTabContext, parentScope: CoroutineScope) {
    protected val scope = parentScope.childScope()
    protected val library: MediaLibrary get() = context.library
    private var loadedEpoch = 0
    private var inFlightEpoch: Int? = null

    /** The newest load; an older one's completion is dropped. */
    protected var generation = 0
        private set

    /** The tab is the selected one. */
    var active: Boolean = false
        private set

    private val pacer = RefreshPacer(
        scope,
        context.livePacing.debounce,
        context.livePacing.cooldown,
        context.livePacing.blockedRetry,
        isBlocked = { liveBlocked },
        runPass = {
            // Nothing owed any more once another load took the push in (the screen came back meanwhile).
            if (!liveVisible || !isStale) {
                false
            } else {
                scope.launch { liveRefresh() }
                true
            }
        },
        timeSource = context.timeSource,
    )

    init {
        scope.launch {
            context.libraryEvents.collect { event ->
                if (event.hasChanges && context.libraries.eventTargetsLibrary(event, library) && liveVisible) pacer.schedule()
            }
        }
    }

    /**
     * Follows the removals the user makes on the library's server: [drop] takes an item out as its removal starts, true
     * when the tab showed it; a refused one has the tab fetch again in place ([liveRefresh]).
     */
    protected fun followRemovals(drop: (RemovalEvent) -> Boolean) {
        scope.launch {
            context.removals.filter { it.serverId.value == library.serverId }.followRemovals(drop) { liveRefresh() }
        }
    }

    /** While true a live pass waits (the user is scrolling or jumping). */
    protected open val liveBlocked: Boolean get() = false

    protected val liveVisible: Boolean get() = active && context.visible()

    /** Selects or deselects the tab; selected again, it reloads if a push marked it stale meanwhile. */
    fun setActive(value: Boolean) {
        if (active == value) return
        active = value
        if (liveVisible) onShown()
        if (value && isStale) reload()
    }

    /** The tab came into view: what it left undone out of view is due. */
    protected open fun onShown() {}

    /**
     * The screen came back into view: a tab a push marked stale meanwhile refreshes at once, in place, so focus goes back
     * to the card a screen was opened from; one that doesn't show its content whole ([showsWhole]) loads from the start.
     */
    fun onSurfaceVisible() {
        if (!liveVisible) return
        onShown()
        if (!isStale) return
        if (!showsWhole) return reload()
        scope.launch { liveRefresh() }
        refreshOptions()
    }

    /** The tab shows its content with no part of it failed or on its way. */
    protected abstract val showsWhole: Boolean

    /** Loads again what [reload] does beside the content (Browse's filter options), as an in-place refresh leaves it. */
    protected open fun refreshOptions() {}

    /** A server push marked the library since the last load and no load is fetching it already. */
    val isStale: Boolean
        get() {
            val epoch = context.libraries.libraryContentEpoch(library.globalKey)
            return epoch != loadedEpoch && epoch != inFlightEpoch
        }

    /** Loads the tab again from the start (the toolbar's refresh, a retry). */
    abstract fun reload()

    /** Refetches in place for a server push: what shows stays until the new content lands, a failure stays silent. */
    protected abstract suspend fun liveRefresh()

    protected fun nextGeneration(): Int = ++generation

    protected fun isCurrent(load: Int): Boolean = load == generation

    /** The epoch a load starts under; it is in flight until [recordEpoch] or [releaseEpoch]. */
    protected fun snapshotEpoch(): Int = context.libraries.libraryContentEpoch(library.globalKey).also { inFlightEpoch = it }

    /** A load that started under [epoch] landed. */
    protected fun recordEpoch(epoch: Int) {
        loadedEpoch = epoch
        inFlightEpoch = null
        pacer.notePass()
    }

    /** A load landed nothing: the library stays stale for the next activation. */
    protected fun releaseEpoch() {
        inFlightEpoch = null
    }

    /** The library's own server, or the failure a load shows without it. */
    protected fun requireClient(): MediaBackend = context.client() ?: throw IllegalStateException(T.errors.noClientAvailable)

    protected fun errorText(e: Throwable): String = localizedLoadErrorText(e, T.libraries.content)

    /** The card settings ([LibraryTabContext.cardOptions]) changed: the cards shown are made anew under them. */
    open fun refreshCards() {}

    open fun close() {
        pacer.dispose()
        scope.cancel()
    }
}

/** A list tab's content: Recommended's hubs, Genres' tiles. */
data class LibraryListUiState<T>(val load: LoadState, val items: List<T>, val error: String?)

/**
 * A tab loaded in one request (Recommended, Genres): a spinner while it loads, then its items; a live refresh keeps
 * what shows and stays silent when it fails.
 */
abstract class LibraryListTabStore<R, T> internal constructor(context: LibraryTabContext, parentScope: CoroutineScope) :
    LibraryTabStore(context, parentScope) {
    private val mutableState = MutableStateFlow(LibraryListUiState<T>(LoadState.LOADING, emptyList(), null))
    val state: StateFlow<LibraryListUiState<T>> = mutableState.asStateFlow()
    private var loading: Job? = null

    /** What the tab shows, as loaded. */
    protected var raw: List<R> = emptyList()
        private set

    protected abstract suspend fun fetch(client: MediaBackend): List<R>

    protected abstract fun present(raw: List<R>): List<T>

    override fun reload() {
        load(live = false)
    }

    override suspend fun liveRefresh() = load(live = true).join()

    override val showsWhole: Boolean get() = mutableState.value.load == LoadState.CONTENT

    override fun refreshCards() {
        if (mutableState.value.load == LoadState.CONTENT) replaceRaw(raw)
    }

    /** Shows [items] in place of the loaded ones (an eviction). */
    protected fun replaceRaw(items: List<R>) {
        raw = items
        val shown = present(items)
        mutableState.value = LibraryListUiState(if (shown.isEmpty()) LoadState.EMPTY else LoadState.CONTENT, shown, null)
    }

    private fun load(live: Boolean): Job {
        val load = nextGeneration()
        val epoch = snapshotEpoch()
        loading?.cancel()
        if (!live) mutableState.value = LibraryListUiState(LoadState.LOADING, emptyList(), null)
        return scope.launch {
            try {
                val fetched = fetch(requireClient())
                if (!isCurrent(load)) return@launch
                recordEpoch(epoch)
                replaceRaw(fetched)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isCurrent(load)) return@launch
                releaseEpoch()
                Log.w(TAG, e) { "Loading ${library.globalKey} failed" }
                if (!live || mutableState.value.load != LoadState.CONTENT) {
                    mutableState.value = LibraryListUiState(LoadState.ERROR, emptyList(), errorText(e))
                }
            }
        }.also { loading = it }
    }
}

/**
 * Recommended: the library's hubs, the empty ones dropped and Continue Watching first. A deletion on the server drops
 * the item (and what it held) from every hub, and one made here reloads too; a removal from Continue Watching drops it
 * from that row and reloads; another watch change refreshes in place.
 */
class LibraryRecommendedStore(context: LibraryTabContext, parentScope: CoroutineScope) :
    LibraryListTabStore<MediaHub, HubUi>(context, parentScope) {
    init {
        scope.launch {
            context.deletions.collect { event ->
                if (event.isDownloadOnly || event.serverId.value != library.serverId) return@collect
                dropFromHubs({ true }, event::isOrHolds)
                if (event.origin == DeletionOrigin.LOCAL) liveRefresh()
            }
        }
        scope.launch {
            context.watchStates.collect { event ->
                if (event.changeType == WatchStateChangeType.PROGRESS_UPDATE || event.serverId.value != library.serverId) return@collect
                if (event.changeType == WatchStateChangeType.REMOVED_FROM_CONTINUE_WATCHING) {
                    dropFromHubs({ it.isContinueWatchingHub }) { it.id == event.itemId }
                    liveRefresh()
                } else if (raw.any { hub -> hub.items.any { event.affectsItem(it.id) } }) {
                    liveRefresh()
                }
            }
        }
        context.watchState?.let { known ->
            scope.launch {
                known.changes.collect {
                    if (state.value.load == LoadState.CONTENT) replaceRaw(raw.map { it.copy(items = known.settled(it.items)) })
                }
            }
        }
        followRemovals { event ->
            when (event.from) {
                RemovedFrom.Server -> dropFromHubs({ true }, event::isOrHolds)
                RemovedFrom.ContinueWatching -> dropFromHubs({ it.isContinueWatchingHub }) { it.id == event.itemId }
                is RemovedFrom.Collection -> false
            }
        }
    }

    /** True when an item left. */
    private fun dropFromHubs(hubMatches: (MediaHub) -> Boolean, itemMatches: (MediaItem) -> Boolean): Boolean {
        val kept = raw.map { hub -> if (hubMatches(hub)) hub.copy(items = hub.items.filterNot(itemMatches)) else hub }.filter { it.items.isNotEmpty() }
        if (kept == raw) return false
        replaceRaw(kept)
        return true
    }

    override suspend fun fetch(client: MediaBackend): List<MediaHub> {
        val land = context.landing()
        val hubs = client.fetchLibraryHubs(library.id, library.title, limit = 20, libraryKind = library.kind)
            .filter { it.items.isNotEmpty() }
            .map { if (land == null) it else it.copy(items = land(it.items)) }
        val continueWatching = hubs.indexOfFirst { it.isContinueWatchingHub }
        return if (continueWatching <= 0) hubs else listOf(hubs[continueWatching]) + hubs.filterIndexed { i, _ -> i != continueWatching }
    }

    override fun present(raw: List<MediaHub>): List<HubUi> =
        raw.map { it.copy(items = it.items.map(context::known)).toHubUi(context.client(), context.cardOptions(), continueWatching = it.isContinueWatchingHub) }

    /** The item behind a card of the hubs. */
    fun item(cardId: String): MediaItem? = raw.firstNotNullOfOrNull { hub -> hub.items.firstOrNull { it.globalKey == cardId } }?.let(context::known)

    /** Whether the card [cardId] is one of the Continue Watching row's. */
    fun inContinueWatching(cardId: String): Boolean = raw.any { hub -> hub.isContinueWatchingHub && hub.items.any { it.globalKey == cardId } }

    /** The hub a row ([HubUi.id]) shows, for its View all. */
    fun hub(hubId: String): MediaHub? = raw.firstOrNull { (it.serverId?.let { server -> "$server:${it.id}" } ?: it.id) == hubId }
}

/** A genre tile: its title, the art behind it and its accent colour (`0xRRGGBB`). */
data class GenreTileUi(val title: String, val filterValue: String, val art: Artwork?, val accentRgb: Int)

/** Genres: the library's genres as tiles; opening one shows Browse filtered to it ([LibrariesScreenStore.openGenre]). */
class LibraryGenresStore(context: LibraryTabContext, parentScope: CoroutineScope) :
    LibraryListTabStore<LibraryGenre, GenreTileUi>(context, parentScope) {
    override suspend fun fetch(client: MediaBackend): List<LibraryGenre> = client.fetchLibraryGenres(library.id, library.kind)

    override fun present(raw: List<LibraryGenre>): List<GenreTileUi> = raw.map {
        GenreTileUi(
            it.title,
            it.filterValue,
            Artwork.of(context.client(), it.artPath, ImageKind.THUMB),
            (it.accentRgb ?: fallbackGenreAccent(it.title)) and 0xFFFFFF,
        )
    }

    fun genre(filterValue: String): LibraryGenre? = raw.firstOrNull { it.filterValue == filterValue }
}

/** A genre without the server's colour gets one of Plex Web's, by its title's hash. */
fun fallbackGenreAccent(title: String): Int {
    var hash = 0
    for (unit in title) hash = (hash * 31 + unit.code) and 0x3fffffff
    return GENRE_ACCENTS[hash % GENRE_ACCENTS.size]
}

private val GENRE_ACCENTS = intArrayOf(
    0x91293D, 0x494616, 0x4C561B, 0x883E7D, 0x8B6122, 0x8B4D43, 0x23533C, 0x33486E, 0x846E49, 0x2B717E,
    0x347431, 0x51284C, 0x37397A, 0x7A281A, 0x3B8265, 0x892959, 0x673E8B, 0x57222B, 0x704A23, 0x884624,
)

/**
 * A paged grid tab's content: [total] slots, the loaded ones in [cards]. [pageError] is why a page after the first
 * failed while its slots are still missing, with Retry ([LibraryPagedTabStore.retryPage]); [pageRetrying] while it is
 * asked for again.
 */
data class PagedGridUiState(
    val load: LoadState,
    val total: Int,
    val cards: Map<Int, MediaCardUi>,
    val shape: CardShape,
    val error: String?,
    val pageError: String? = null,
    val pageRetrying: Boolean = false,
) {
    fun card(index: Int): MediaCardUi? = cards[index]

    /**
     * Whether [other] has as many slots and the very same [cards] (a state copied for another field), told without
     * reading the cards, which a native grid would otherwise compare one by one.
     */
    fun hasSameCards(other: PagedGridUiState): Boolean = total == other.total && cards === other.cards

    /** Calls [block] with each loaded card and its slot, in no order; the slots still loading are left out. */
    fun forEachCard(block: (Int, MediaCardUi) -> Unit) {
        for ((index, card) in cards) block(index, card)
    }
}

/**
 * A grid loaded page by page (Collections, Playlists): a skeleton for a slot not loaded yet, which asks for its page
 * ([ensureIndexLoaded]). A live refresh refetches the loaded span in place; a change of [refreshType] made in the app
 * reloads it.
 */
abstract class LibraryPagedTabStore<R> internal constructor(
    context: LibraryTabContext,
    parentScope: CoroutineScope,
    private val pageSize: Int,
    refreshType: LibraryRefreshType,
) : LibraryTabStore(context, parentScope) {
    private val mutableState = MutableStateFlow(PagedGridUiState(LoadState.LOADING, 0, emptyMap(), CardShape.POSTER, null))
    val state: StateFlow<PagedGridUiState> = mutableState.asStateFlow()
    private var loading: Job? = null

    protected val pages = PagedItems(scope, { start, size -> fetchPage(requireClient(), start, size) }, ::publish)
    private val madeCards = PagedCards<R, MediaCardUi>()

    init {
        // In place: what changed (a list made, added to or deleted here) swaps in without the grid emptying first.
        scope.launch { context.refreshes.collect { if (it == refreshType) liveRefresh() } }
        followRemovals { event ->
            val index = pages.items.entries.firstOrNull { (_, item) -> idOf(item) == event.globalKey }?.key
            if (event.from != RemovedFrom.Server || index == null) return@followRemovals false
            pages.removeAndShift(index)
            true
        }
    }

    protected abstract suspend fun fetchPage(client: MediaBackend, start: Int, size: Int): LibraryPage<R>

    protected abstract fun card(item: R): MediaCardUi

    protected abstract fun idOf(item: R): String

    protected abstract fun shapeFor(loaded: Collection<R>): CardShape

    override fun reload() {
        val load = nextGeneration()
        val epoch = snapshotEpoch()
        loading?.cancel()
        pages.reset()
        mutableState.value = PagedGridUiState(LoadState.LOADING, 0, emptyMap(), mutableState.value.shape, null)
        loading = scope.launch {
            try {
                pages.loadInitial(pageSize) ?: return@launch
                if (!isCurrent(load)) return@launch
                recordEpoch(epoch)
                loading = null
                publish()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isCurrent(load)) return@launch
                releaseEpoch()
                Log.w(TAG, e) { "Loading ${library.globalKey} failed" }
                mutableState.value = PagedGridUiState(LoadState.ERROR, 0, emptyMap(), mutableState.value.shape, errorText(e))
            }
        }
    }

    override suspend fun liveRefresh() {
        val state = mutableState.value
        if (state.load != LoadState.CONTENT) return reload()
        val epoch = snapshotEpoch()
        if (pages.repopulate(::idOf) != null) recordEpoch(epoch) else releaseEpoch()
    }

    override val showsWhole: Boolean get() = mutableState.value.load == LoadState.CONTENT && pages.error == null && !pages.isLoading

    /** A skeleton at [index] showed: loads its page. */
    fun ensureIndexLoaded(index: Int) = pages.ensureIndexLoaded(index, pageSize)

    /** The grid's Retry after a page failed: the failed pages again. */
    fun retryPage() = pages.retry()

    override fun refreshCards() {
        if (mutableState.value.load == LoadState.CONTENT) publish()
    }

    private fun publish() {
        if (mutableState.value.load == LoadState.ERROR) return
        val loaded = pages.items
        val total = pages.total
        val load = when {
            total > 0 -> LoadState.CONTENT
            loading?.isActive == true -> LoadState.LOADING
            else -> LoadState.EMPTY
        }
        val cards = madeCards.cards(loaded, Pair(context.client(), context.cardOptions())) { _, it -> card(it) }
        val pageError = pages.error?.let(::errorText)
        mutableState.value = PagedGridUiState(load, total, cards, shapeFor(loaded.values), null, pageError, pageError != null && pages.isLoading)
    }
}

/** Collections: the library's collections, 36 a page; square cards when every one is music. */
class LibraryCollectionsStore(context: LibraryTabContext, parentScope: CoroutineScope) :
    LibraryPagedTabStore<MediaItem>(context, parentScope, pageSize = 36, LibraryRefreshType.COLLECTIONS) {
    override suspend fun fetchPage(client: MediaBackend, start: Int, size: Int) = client.fetchCollectionsPage(library.id, start, size)

    override fun card(item: MediaItem) = item.toCardUi(context.client(), context.cardOptions())

    override fun idOf(item: MediaItem) = item.globalKey

    override fun shapeFor(loaded: Collection<MediaItem>): CardShape =
        if (loaded.isNotEmpty() && loaded.all { isMusicCollection(it) }) CardShape.SQUARE else CardShape.POSTER

    /** Plex collections belong to their library; Jellyfin and Emby ones are server-wide, so only their own kind counts. */
    private fun isMusicCollection(item: MediaItem): Boolean =
        item.kind.isMusic || item.subtype in MUSIC_KINDS || (item.backend == BackendKind.PLEX && library.kind == MediaKind.ARTIST)

    fun item(cardId: String): MediaItem? = pages.items.values.firstOrNull { it.globalKey == cardId }

    private companion object {
        val MUSIC_KINDS = setOf("artist", "album", "track")
    }
}

/**
 * Playlists: the server's playlists (audio ones in a music library), in the shared library those shared with the user,
 * 200 a page; square cards in a music library.
 */
class LibraryPlaylistsStore(context: LibraryTabContext, parentScope: CoroutineScope) :
    LibraryPagedTabStore<MediaPlaylist>(context, parentScope, pageSize = 200, LibraryRefreshType.PLAYLISTS) {
    private val music = library.kind == MediaKind.ARTIST

    override suspend fun fetchPage(client: MediaBackend, start: Int, size: Int) =
        if (library.isShared) {
            client.fetchSharedPlaylistsPage(start, size)
        } else {
            client.fetchPlaylistsPage(playlistType = if (music) "audio" else "video", start = start, size = size)
        }

    override fun card(item: MediaPlaylist): MediaCardUi = item.toCardUi(context.client(), if (music) CardShape.SQUARE else CardShape.POSTER)

    override fun idOf(item: MediaPlaylist) = item.globalKey

    override fun shapeFor(loaded: Collection<MediaPlaylist>) = if (music) CardShape.SQUARE else CardShape.POSTER

    fun playlist(cardId: String): MediaPlaylist? = pages.items.values.firstOrNull { it.globalKey == cardId }
}

private const val TAG = "LibraryTabs"
