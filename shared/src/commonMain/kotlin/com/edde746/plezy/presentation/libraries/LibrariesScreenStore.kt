package com.edde746.plezy.presentation.libraries

import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.backend.localizedErrorReason
import com.edde746.plezy.data.settings.DeviceSettingsRepository
import com.edde746.plezy.log.Log
import com.edde746.plezy.model.LibraryChangeEvent
import com.edde746.plezy.model.LibraryFilter
import com.edde746.plezy.model.MediaFilterField
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.MediaLibrary
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.playback.queue.PlayQueueLaunch
import com.edde746.plezy.presentation.browse.CardOptions
import com.edde746.plezy.presentation.browse.MediaMenu
import com.edde746.plezy.presentation.browse.MenuPlace
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.presentation.navigation.playlistRoute
import com.edde746.plezy.servers.childScope
import com.edde746.plezy.servers.DeletionEvent
import com.edde746.plezy.servers.HiddenLibrariesStore
import com.edde746.plezy.servers.LibrariesLoadState
import com.edde746.plezy.servers.LibrariesStore
import com.edde746.plezy.servers.LibraryRefreshType
import com.edde746.plezy.servers.RemovalEvent
import com.edde746.plezy.servers.WatchStateEvent
import com.edde746.plezy.servers.WatchStateStore
import com.edde746.plezy.settings.AppSettings
import com.edde746.plezy.settings.LibraryPrefs
import com.edde746.plezy.strings.T
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Starts playback of what the Libraries screen asks for; the app wires it to the player. Answers the play-queue launch
 * the screen holds (its loading dialog and result), or null when the request shows its own feedback.
 */
fun interface LibraryPlayback {
    fun play(request: LibraryPlayRequest): PlayQueueLaunch?
}

/** What the Libraries screen plays. */
sealed interface LibraryPlayRequest {
    /** Random videos of [library], or a music library's random tracks, through its own server. */
    data class ShuffleLibrary(val library: MediaLibrary) : LibraryPlayRequest

    /** Everything playable in [folder], in order or [shuffle]d. */
    data class Folder(val folder: MediaItem, val shuffle: Boolean) : LibraryPlayRequest

    /** A music [track], in its album's queue. */
    data class Track(val track: MediaItem) : LibraryPlayRequest
}

/** What the Libraries screen shows as a whole. */
enum class LibrariesLoad {
    /** The library list is loading: a spinner. */
    LOADING,

    /** The list failed with nothing selected: the error with Retry. */
    ERROR,

    /** No server has libraries: [LibrariesUiState.noLibraries]. */
    NO_LIBRARIES,

    /** Every library is hidden: "All libraries are hidden" with Manage libraries. */
    ALL_HIDDEN,

    /** A library is selected. */
    CONTENT,
}

data class LibrariesUiState(
    val load: LibrariesLoad = LibrariesLoad.LOADING,
    val error: String? = null,
    /** What [LibrariesLoad.NO_LIBRARIES] says: "No libraries found", or which servers' sign-in expired. */
    val noLibraries: String = T.libraries.noLibrariesFound,
    /** Every library, in the profile's order. */
    val libraries: List<MediaLibrary> = emptyList(),
    val hiddenKeys: Set<String> = emptySet(),
    /** The visible libraries as the dropdown and the quick picker list them. */
    val entries: List<LibraryListEntry> = emptyList(),
    val selected: MediaLibrary? = null,
    val tabs: List<LibraryTab> = emptyList(),
    val tab: LibraryTab = LibraryTab.BROWSE,
    val groupByServer: Boolean = true,
    /** Browse has filters set: the dot on the mobile options action. */
    val filtersActive: Boolean = false,
    /** Shuffle library is offered for the selected library. */
    val canShuffle: Boolean = false,
    /** A play queue is loading: the loading dialog's title, with Cancel. */
    val launching: String? = null,
) {
    val visible: List<MediaLibrary> get() = libraries.filter { it.globalKey !in hiddenKeys }
    val hidden: List<MediaLibrary> get() = libraries.filter { it.globalKey in hiddenKeys }

    /** The libraries the rail lists (the visible ones, or the hidden ones), grouped by server as the setting says. */
    fun railEntries(hiddenOnes: Boolean): List<LibraryListEntry> = libraryListEntries(if (hiddenOnes) hidden else visible, groupByServer)
}

/**
 * The Libraries destination: the library list (from [libraries], less [hidden]), the selected library and its tabs, and
 * the rail's Libraries section. On first show it selects the saved library if still visible, else the first visible
 * one; a selection made before that (the rail) wins. The selection, each library's tab and every Browse choice persist
 * per profile ([prefs]). Main thread only; [close] when the destination goes.
 *
 * @param clientFor a library's own server, or null while it isn't connected.
 * @param visible the screen is on screen: not under another screen or behind another destination.
 * @param navigate opens a route (a playlist, a genre's Browse, a hub's View all).
 * @param activate opens an item's card as a tap anywhere does (the app's `MediaActions`): an episode plays or opens its
 *   detail as the episode action setting says, a movie opens its detail.
 * @param menu the item and playlist menus a card's long press opens; null where none is wired.
 * @param canAdminister the user may run a library's admin actions: owner or admin of its server, not a non-admin Plex
 *   Home profile.
 * @param sessionExpired the names of the servers whose sign-in expired, which the screen names when it has no library.
 * @param notify shows a snackbar (an error's in the error style).
 */
class LibrariesScreenStore(
    private val libraries: LibrariesStore,
    private val hidden: HiddenLibrariesStore,
    private val prefs: LibraryPrefs,
    /** The profile whose screen this is: its choices are saved as that profile's (null: the active one's). */
    private val profileId: String? = null,
    /** The profile active now: the shared order takes no change of [profileId]'s once another is. */
    private val activeProfileId: () -> String? = { profileId },
    private val settings: DeviceSettingsRepository,
    private val clientFor: (MediaLibrary) -> MediaBackend?,
    private val libraryEvents: Flow<LibraryChangeEvent>,
    private val watchStates: Flow<WatchStateEvent>,
    private val watchState: WatchStateStore?,
    private val deletions: Flow<DeletionEvent>,
    private val removals: Flow<RemovalEvent>,
    private val refreshes: Flow<LibraryRefreshType>,
    visible: Flow<Boolean>,
    private val navigate: (Route) -> Unit,
    private val activate: (MediaItem) -> Unit,
    private val playback: LibraryPlayback?,
    private val menu: MediaMenu?,
    private val canAdminister: (MediaLibrary) -> Boolean,
    sessionExpired: Flow<List<String>>,
    private val notify: (text: String, isError: Boolean) -> Unit,
    parentScope: CoroutineScope,
) {
    private val scope = parentScope.childScope()
    private val mutableState = MutableStateFlow(LibrariesUiState())
    val state: StateFlow<LibrariesUiState> = mutableState.asStateFlow()

    private val tabStores = LinkedHashMap<LibraryTab, LibraryTabStore>()
    private var initializing = false
    private var screenVisible = false
    private var browseFilters: Job? = null
    private var launching: PlayQueueLaunch? = null

    private val cardOptions: StateFlow<CardOptions> = combine(
        settings.observe(AppSettings.episodePosterMode),
        settings.observe(AppSettings.showEpisodeNumberOnCards),
        settings.observe(AppSettings.hideSpoilers),
        settings.observe(AppSettings.showWatchedIndicators),
        settings.observe(AppSettings.showUnwatchedCount),
    ) { mode, number, spoilers, watched, unwatched -> CardOptions(mode, number, spoilers, watched, unwatched) }
        .stateIn(scope, SharingStarted.Eagerly, CardOptions())

    init {
        scope.launch {
            combine(libraries.state, hidden.state, settings.observe(AppSettings.groupLibrariesByServer), sessionExpired) { list, hiddenState, group, expired ->
                Snapshot(list.libraries, list.listedServerIds, list.loadState, list.errorMessage, hiddenState.hiddenLibraryKeys, hiddenState.isInitialized, group, expired)
            }.collect(::onLibraries)
        }
        scope.launch {
            visible.collect { shown ->
                val was = screenVisible
                screenVisible = shown
                if (shown && !was) onShown()
            }
        }
        // A card setting turned (Show unwatched count, the watched badges, spoilers, the episode poster): the cards on
        // screen follow it at once, without a reload.
        scope.launch { cardOptions.drop(1).collect { tabStores.values.forEach(LibraryTabStore::refreshCards) } }
    }

    private data class Snapshot(
        val libraries: List<MediaLibrary>,
        val listedServers: Set<ServerId>,
        val load: LibrariesLoadState,
        val error: String?,
        val hidden: Set<String>,
        val hiddenReady: Boolean,
        val groupByServer: Boolean,
        val sessionExpired: List<String>,
    )

    private fun onLibraries(snapshot: Snapshot) {
        // Its server answered without the selected library: it is gone. One that didn't answer says nothing of it.
        mutableState.value.selected?.let { old ->
            if (ServerId.tryParse(old.serverId) in snapshot.listedServers && snapshot.libraries.none { it.globalKey == old.globalKey }) deselect()
        }
        val state = mutableState.value
        val visible = snapshot.libraries.filter { it.globalKey !in snapshot.hidden }
        val selected = state.selected?.globalKey?.let { key -> snapshot.libraries.firstOrNull { it.globalKey == key } } ?: state.selected
        val load = when {
            selected != null -> LibrariesLoad.CONTENT
            snapshot.load == LibrariesLoadState.ERROR -> LibrariesLoad.ERROR
            snapshot.load != LibrariesLoadState.LOADED -> LibrariesLoad.LOADING
            snapshot.libraries.isEmpty() -> LibrariesLoad.NO_LIBRARIES
            !snapshot.hiddenReady -> LibrariesLoad.LOADING
            visible.isEmpty() -> LibrariesLoad.ALL_HIDDEN
            else -> LibrariesLoad.LOADING
        }
        mutableState.value = state.copy(
            load = load,
            error = snapshot.error,
            noLibraries = when (snapshot.sessionExpired.size) {
                0 -> T.libraries.noLibrariesFound
                1 -> T.libraries.sessionExpiredOne(snapshot.sessionExpired.single())
                else -> T.libraries.sessionExpiredMany(snapshot.sessionExpired.joinToString(T.detail.listSeparator))
            },
            libraries = snapshot.libraries,
            hiddenKeys = snapshot.hidden,
            entries = libraryListEntries(visible, snapshot.groupByServer),
            selected = selected,
            groupByServer = snapshot.groupByServer,
        )
        if (selected == null && visible.isNotEmpty() && snapshot.hiddenReady) initialize()
    }

    private fun deselect() {
        closeTabs()
        mutableState.update {
            it.copy(selected = null, tabs = emptyList(), tab = LibraryTab.BROWSE, canShuffle = false, filtersActive = false)
        }
    }

    /** Selects the saved library if it is still visible, else the first visible; a selection made meanwhile wins. */
    private fun initialize() {
        if (initializing) return
        initializing = true
        scope.launch {
            try {
                hidden.ensureInitialized()
                if (mutableState.value.selected != null) return@launch
                val saved = prefs.selectedLibraryKey()
                val state = mutableState.value
                if (state.selected != null) return@launch
                val visible = state.visible
                val key = visible.firstOrNull { it.globalKey == saved }?.globalKey ?: visible.firstOrNull()?.globalKey ?: return@launch
                selectLibrary(key)
            } finally {
                initializing = false
            }
        }
    }

    /**
     * Shows the library [globalKey] (the dropdown, the picker, the rail), hidden ones too. Its tab set replaces the
     * last one, the selection is saved, and the library's saved tab restored; a library with none saved opens on
     * Browse, else its first tab. Showing the library already shown keeps its tab.
     */
    fun selectLibrary(globalKey: String) {
        val state = mutableState.value
        // The store's list may not have reached this state yet (a rail pick as the screen first shows).
        val library = (state.libraries.ifEmpty { libraries.libraries }).firstOrNull { it.globalKey == globalKey } ?: return
        val tabs = visibleLibraryTabs(library)
        val carried = state.tab.takeIf { state.selected?.globalKey == globalKey && it in tabs }
            ?: LibraryTab.BROWSE.takeIf { it in tabs }
            ?: tabs.first()
        if (state.selected?.globalKey != globalKey) closeTabs()
        mutableState.value = state.copy(
            load = LibrariesLoad.CONTENT,
            selected = library,
            tabs = tabs,
            tab = carried,
            canShuffle = playback != null && canShuffleLibrary(library),
            filtersActive = false,
        )
        activate(carried)
        scope.launch {
            prefs.setSelectedLibraryKey(globalKey, profileId)
            if (mutableState.value.selected?.globalKey != globalKey) return@launch
            val saved = LibraryTab.of(prefs.tab(globalKey))
            val current = mutableState.value
            if (current.selected?.globalKey != globalKey) return@launch
            if (saved != null && saved in current.tabs && saved != current.tab) {
                mutableState.value = current.copy(tab = saved)
                activate(saved)
            }
        }
    }

    /** The user picked [tab]: shown and saved for the library. */
    fun selectTab(tab: LibraryTab) {
        val state = mutableState.value
        val library = state.selected ?: return
        if (tab !in state.tabs) return
        if (tab != state.tab) {
            mutableState.value = state.copy(tab = tab)
            activate(tab)
        }
        scope.launch { prefs.setTab(library.globalKey, tab.key, profileId) }
    }

    private fun activate(tab: LibraryTab) {
        store(tab)
        for ((key, store) in tabStores) store.setActive(key == tab)
    }

    /** The store of the selected library's [tab], made (and loaded) the first time it is asked for. */
    private fun store(tab: LibraryTab): LibraryTabStore? {
        tabStores[tab]?.let { return it }
        val library = mutableState.value.selected ?: return null
        if (tab !in mutableState.value.tabs) return null
        val context = LibraryTabContext(
            library = library,
            client = { clientFor(library) },
            libraries = libraries,
            libraryEvents = libraryEvents,
            watchStates = watchStates,
            watchState = watchState,
            deletions = deletions,
            removals = removals,
            refreshes = refreshes,
            cardOptions = { cardOptions.value },
            visible = { screenVisible },
            notifyError = { notify(it, true) },
        )
        val store = when (tab) {
            LibraryTab.RECOMMENDED -> LibraryRecommendedStore(context, scope)
            LibraryTab.BROWSE -> LibraryBrowseStore(context, scope, prefs, canGroupByFolders(library), profileId).also { browse ->
                browseFilters = scope.launch {
                    browse.state.collect { browseState ->
                        val active = browseState.filtersActive
                        if (mutableState.value.filtersActive != active) mutableState.value = mutableState.value.copy(filtersActive = active)
                    }
                }
            }
            LibraryTab.COLLECTIONS -> LibraryCollectionsStore(context, scope)
            LibraryTab.PLAYLISTS -> LibraryPlaylistsStore(context, scope)
            LibraryTab.GENRES -> LibraryGenresStore(context, scope)
        }
        tabStores[tab] = store
        store.reload()
        return store
    }

    fun recommended(): LibraryRecommendedStore? = store(LibraryTab.RECOMMENDED) as? LibraryRecommendedStore

    fun browse(): LibraryBrowseStore? = store(LibraryTab.BROWSE) as? LibraryBrowseStore

    fun collections(): LibraryCollectionsStore? = store(LibraryTab.COLLECTIONS) as? LibraryCollectionsStore

    fun playlists(): LibraryPlaylistsStore? = store(LibraryTab.PLAYLISTS) as? LibraryPlaylistsStore

    fun genres(): LibraryGenresStore? = store(LibraryTab.GENRES) as? LibraryGenresStore

    private fun canGroupByFolders(library: MediaLibrary): Boolean = !library.isShared && clientFor(library)?.capabilities?.folderGrouping == true

    private fun closeTabs() {
        browseFilters?.cancel()
        tabStores.values.forEach { it.close() }
        tabStores.clear()
    }

    /** The screen came into view: the visible tab takes in what a push changed meanwhile. */
    private fun onShown() {
        tabStores[mutableState.value.tab]?.onSurfaceVisible()
    }

    /** Pull to refresh: the library list and the current tab load again (folder grouping: the tree from its root). */
    fun refreshTab() {
        scope.launch { libraries.refresh() }
        tabStores[mutableState.value.tab]?.reload()
    }

    /** The toolbar's refresh: the library list and every tab made so far. */
    fun refresh() {
        scope.launch { libraries.refresh() }
        reloadTabs()
    }

    /** Every tab made so far loads again. */
    fun reloadTabs() = tabStores.values.forEach { it.reload() }

    /** The stored sorts, filters and groupings may have changed under the screen ([LibraryBrowseStore.readChoicesAgain]). */
    fun readOptionsAgain() {
        (tabStores[LibraryTab.BROWSE] as? LibraryBrowseStore)?.readChoicesAgain()
    }

    /** Opens the Browse tab filtered to the genre [filterValue] alone, in the library's default grouping. */
    fun openGenre(filterValue: String) {
        val library = mutableState.value.selected ?: return
        val genre = (tabStores[LibraryTab.GENRES] as? LibraryGenresStore)?.genre(filterValue)
        library.serverId?.let { server ->
            genre?.let { FilterValueNames.remember(server, library.globalKey, MediaFilterField.GENRE, filterValue, it.title) }
        }
        scope.launch {
            prefs.setFilters(listOf(LibraryFilter(MediaFilterField.GENRE, listOf(filterValue))), library.globalKey, profileId)
            prefs.setGrouping(library.globalKey, defaultBrowseGrouping(library, canGroupByFolders(library)).key, profileId)
            if (mutableState.value.selected?.globalKey != library.globalKey) return@launch
            tabStores[LibraryTab.BROWSE]?.reload()
            selectTab(LibraryTab.BROWSE)
        }
    }

    /**
     * Hides or shows a library (Manage libraries); hiding the selected one selects the first visible, or, the last
     * visible one hidden, leaves nothing selected: every library is hidden.
     */
    fun setHidden(globalKey: String, hide: Boolean) {
        scope.launch {
            val hiddenKeys = hidden.setLibraryHidden(globalKey, hide, profileId)
            val state = mutableState.value
            if (!hide || state.selected?.globalKey != globalKey) return@launch
            val first = state.libraries.firstOrNull { it.globalKey !in hiddenKeys }
            if (first != null) return@launch selectLibrary(first.globalKey)
            deselect()
            mutableState.update { it.copy(load = LibrariesLoad.ALL_HIDDEN) }
        }
    }

    /**
     * Moves a library to [toIndex] of Manage libraries' list (its drag, Move up, Move down) and saves the order, over
     * the libraries loaded now; an index outside the list, or a library not in it, changes nothing.
     */
    fun moveLibrary(globalKey: String, toIndex: Int) {
        val order = mutableState.value.libraries
        val from = order.indexOfFirst { it.globalKey == globalKey }
        if (from < 0 || toIndex !in order.indices || toIndex == from) return
        val moved = order.toMutableList().apply { add(toIndex, removeAt(from)) }
        scope.launch { libraries.updateLibraryOrder(reconcileLibraryOrder(moved, libraries.libraries), profileId, ::checkCurrent) }
    }

    /** Stops a change of the shared order once another profile than the screen's is active. */
    private fun checkCurrent() {
        if (activeProfileId() != profileId) throw CancellationException("another profile is active")
    }

    /** The admin actions Manage libraries' ⋮ offers for [library]: none unless the user administers its server. */
    fun adminActions(library: MediaLibrary): List<LibraryAdminAction> =
        if (canAdminister(library)) LibraryAdminAction.offeredFor(library) else emptyList()

    /**
     * Runs [action] (confirmed already) on [library]'s own server: a progress snackbar, then the server's answer. A
     * library whose server isn't connected fails without asking another.
     */
    fun runAdminAction(library: MediaLibrary, action: LibraryAdminAction) {
        if (action !in adminActions(library)) return
        scope.launch {
            try {
                val client = clientFor(library) ?: throw IllegalStateException(T.errors.noClientAvailable)
                notify(action.progress(library), false)
                action.run(client, library)
                notify(action.started(library), false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, e) { "${action.name} of ${library.globalKey} failed" }
                notify(action.failed(localizedErrorReason(e)), true)
            }
        }
    }

    /** Plays the selected library shuffled. */
    fun shuffle() {
        val library = mutableState.value.selected ?: return
        play(LibraryPlayRequest.ShuffleLibrary(library))
    }

    /** Plays the folder [cardId] of the folder tree, in order or shuffled. */
    fun playFolder(cardId: String, shuffle: Boolean) {
        val folder = browse()?.folders?.item(cardId) ?: return
        play(LibraryPlayRequest.Folder(folder, shuffle))
    }

    /** Whether folders offer Play and Shuffle. */
    val canPlayFolders: Boolean get() = playback != null && browse()?.folders?.canPlayFolders == true

    /** Cancel on the loading dialog. */
    fun cancelLaunch() {
        launching?.cancel()
    }

    private fun play(request: LibraryPlayRequest) {
        val playback = playback ?: return
        if (launching != null) return
        val started = playback.play(request) ?: return
        launching = started
        mutableState.update { it.copy(launching = started.title) }
        scope.launch {
            val result = try {
                started.await()
            } finally {
                launching = null
                mutableState.update { it.copy(launching = null) }
            }
            result.message?.let { notify(it, true) }
        }
    }

    /**
     * Opens what the card [cardId] of the current tab stands for: an item as a tap anywhere opens it ([activate]), a
     * playlist, a genre. A folder-tree row that expands toggles instead.
     */
    fun open(cardId: String) {
        when (mutableState.value.tab) {
            LibraryTab.PLAYLISTS -> {
                val playlist = playlists()?.playlist(cardId) ?: return
                val server = ServerId.tryParse(playlist.serverId) ?: return
                navigate(playlistRoute(server, playlist.id, playlist.playlistType))
            }
            LibraryTab.BROWSE -> {
                val browse = browse() ?: return
                val tree = browse.folders
                val folderItem = tree?.item(cardId)
                if (tree != null && folderItem != null && tree.isExpandable(folderItem)) return tree.toggle(cardId)
                browse.item(cardId)?.let(::openItem)
            }
            LibraryTab.RECOMMENDED -> recommended()?.item(cardId)?.let(::openItem)
            LibraryTab.COLLECTIONS -> collections()?.item(cardId)?.let(::openItem)
            LibraryTab.GENRES -> openGenre(cardId)
        }
    }

    /** A music track plays in its album's queue; anything else opens as a tap anywhere opens it ([activate]). */
    private fun openItem(item: MediaItem) {
        val playback = playback
        if (item.kind == MediaKind.TRACK && playback != null) {
            playback.play(LibraryPlayRequest.Track(item))
            return
        }
        activate(item)
    }

    /** Opens the row [hubId]'s View all ([Route.HubDetail]) of the Recommended tab. */
    fun openHub(hubId: String) {
        val hub = recommended()?.hub(hubId) ?: return
        navigate(Route.HubDetail(hubId, hub.title))
    }

    /**
     * Opens the menu of the card [cardId] of the current tab ([MediaMenu]): a playlist's, or an item's (as Continue
     * Watching's in that Recommended row). Genre tiles have none.
     */
    fun menu(cardId: String) {
        val menu = menu ?: return
        when (mutableState.value.tab) {
            LibraryTab.PLAYLISTS -> playlists()?.playlist(cardId)?.let { menu.open(it) }
            LibraryTab.RECOMMENDED -> {
                val recommended = recommended() ?: return
                val item = recommended.item(cardId) ?: return
                menu.open(item, MenuPlace(continueWatching = recommended.inContinueWatching(cardId)))
            }
            LibraryTab.BROWSE, LibraryTab.COLLECTIONS -> item(cardId)?.let { menu.open(it) }
            LibraryTab.GENRES -> Unit
        }
    }

    /** The item behind the card [cardId] of the current tab (the item menu acts on it). */
    fun item(cardId: String): MediaItem? = when (mutableState.value.tab) {
        LibraryTab.RECOMMENDED -> recommended()?.item(cardId)
        LibraryTab.BROWSE -> browse()?.item(cardId)
        LibraryTab.COLLECTIONS -> collections()?.item(cardId)
        else -> null
    }

    fun close() {
        closeTabs()
        scope.cancel()
    }

    private companion object {
        const val TAG = "Libraries"
    }
}
