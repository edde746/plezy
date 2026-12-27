package com.edde746.plezy.presentation.livetv

import com.edde746.plezy.backend.MediaServerHttpException
import com.edde746.plezy.backend.localizedLoadErrorMessage
import com.edde746.plezy.backend.localizedLoadErrorText
import com.edde746.plezy.format.clockTime
import com.edde746.plezy.format.localeContains
import com.edde746.plezy.data.livetv.FavoriteChannel
import com.edde746.plezy.livetv.FavoriteChannelPersistenceMode
import com.edde746.plezy.livetv.LiveTvChannel
import com.edde746.plezy.livetv.LiveTvDvrSupport
import com.edde746.plezy.livetv.LiveTvProgram
import com.edde746.plezy.livetv.favoriteChannelKey
import com.edde746.plezy.livetv.favoriteChannelOf
import com.edde746.plezy.livetv.filterLiveTvChannelsForFavorites
import com.edde746.plezy.livetv.groupLiveTvChannelsBySource
import com.edde746.plezy.livetv.inChannelOrder
import com.edde746.plezy.livetv.liveTvDvr
import com.edde746.plezy.livetv.liveTvEntryChannels
import com.edde746.plezy.livetv.liveTvNonEmpty
import com.edde746.plezy.livetv.liveTvProgramMatchesChannel
import com.edde746.plezy.livetv.scopeKey
import com.edde746.plezy.livetv.stableKey
import com.edde746.plezy.log.Log
import com.edde746.plezy.servers.childScope
import com.edde746.plezy.servers.LiveTvServerEntry
import com.edde746.plezy.strings.T
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/**
 * The Live TV screen: the channels of every Live TV server and DVR, the tabs, the favourites (filter, toggle, reorder),
 * the guide search and the app bar's actions. It drives the tab stores: the Guide gets the channels to show, What's On
 * every channel, and each tab's refresh runs only while it is the selected tab ([LiveTvRefreshGate]).
 *
 * Main thread only; [close] when the screen goes (the tab stores are their owner's to close).
 *
 * @param favoritesOnly whether the favourites filter starts on (the "Default to favourite channels" setting).
 * @param loadFavoriteOrder this device's order of the favourites across servers, by stable key ([saveFavoriteOrder]
 *   stores it after a move): each server keeps only its own favourites' order.
 * @param isCurrent whether the screen's profile has been the active one all along: once it isn't, [servers] can answer
 *   as another user, and no favourites are saved.
 * @param use24HourClock whether search results show times on a 24-hour clock (the platform's setting).
 * @param utcOffset the local UTC offset, in seconds, at an epoch millisecond.
 */
class LiveTvStore(
    private val servers: LiveTvServers,
    private val guide: LiveTvGuideTab,
    private val whatsOn: LiveTvWhatsOnTab,
    private val recordings: LiveTvRecordingsTab,
    favoritesOnly: Boolean,
    private val loadFavoriteOrder: suspend () -> List<String>,
    private val saveFavoriteOrder: suspend (List<String>) -> Unit,
    private val isCurrent: () -> Boolean,
    parentScope: CoroutineScope,
    use24HourClock: Boolean,
    private val now: () -> Instant = { Clock.System.now() },
    private val utcOffset: (Long) -> Int = ::localUtcOffsetSeconds,
) {
    private val scope = parentScope.childScope()
    private var use24HourClock = use24HourClock

    private var channels: List<LiveTvChannel> = emptyList()
    private var loading = true
    private var error: String? = null
    private var tabs = listOf(LiveTvTab.GUIDE)
    private var selectedTab = LiveTvTab.GUIDE
    private var canProcessRules = false
    private var favoritesOnly = favoritesOnly
    private var message: LiveTvMessage? = null
    private var focus: LiveTvFocusTarget? = null
    private var channelsLoad: Job? = null
    private val running = HashSet<Work>()

    private var favorites: List<FavoriteChannel> = emptyList()
        set(value) {
            field = value
            favoriteKeys = value.mapTo(HashSet()) { it.stableKey }
        }
    private var favoriteKeys: Set<String> = emptySet()

    // The favourite source, store and persistence mode of each Live TV entry (`{serverId}\0{dvrKey}`), which entry each
    // loaded channel came through, and the store of each favourite source. The last also holds sources of favourites
    // that other servers sharing an account-wide store returned.
    private var scopeByEntry: Map<String, FavoriteScope> = emptyMap()
    private var entryByChannel: Map<String, String> = emptyMap()
    private val storeBySource = HashMap<String, String>()

    private var favoritesGeneration = 0
    private var favoritesLoad: Job? = null
    private val favoriteWrites = Mutex()

    // Whether [favorites] is an authoritative set. A reload keeps the previous set until the new one lands, so the
    // filter never widens meanwhile; mutations wait for every store to have loaded, so a write can't wipe a store whose
    // read failed.
    private var favoritesLoaded = false
    private var favoritesWritable = false

    // The favourites as the servers last had them: what a failed write puts back.
    private var savedFavorites: List<FavoriteChannel> = emptyList()

    private var search: SearchSession? = null
    private var searchGeneration = 0
    private var reorder: List<FavoriteChannel>? = null

    // A move waiting for its save, which then stores the order on the device.
    private var reordered = false

    private var pushedGuide: Triple<List<LiveTvChannel>, Set<String>, Boolean>? = null

    private val mutableState = MutableStateFlow(buildState())
    val state: StateFlow<LiveTvUiState> = mutableState.asStateFlow()

    init {
        refreshTabs()
        gateTabs()
        publish()
        loadChannels()
    }

    /** Selects [tab]; selecting the selected tab sends focus into its content. */
    fun selectTab(tab: LiveTvTab) {
        if (tab !in tabs) return
        if (tab == selectedTab) {
            focus = LiveTvFocusTarget.CONTENT
        } else {
            selectedTab = tab
            // Focus still waiting for the content of the tab left goes with it.
            focus = null
            gateTabs()
        }
        publish()
    }

    /** The screen was shown (true) or covered or left (false): the tabs' refreshes follow. */
    fun setShown(shown: Boolean) {
        guide.refresh.setShown(shown)
        whatsOn.refresh.setShown(shown)
        recordings.refresh.setShown(shown)
    }

    /** The platform's 24-hour clock setting changed. */
    fun setUse24HourClock(use24HourClock: Boolean) {
        if (this.use24HourClock == use24HourClock) return
        this.use24HourClock = use24HourClock
        publish()
    }

    /** Moves focus into the selected tab's content (down from the chips). */
    fun focusContent() = requestFocus(LiveTvFocusTarget.CONTENT)

    /** Moves focus to the tab chips (up from the content). */
    fun focusTabBar() = requestFocus(LiveTvFocusTarget.TAB_BAR)

    /** Moves focus to the app bar's buttons (right from the last chip). */
    fun focusActions() = requestFocus(LiveTvFocusTarget.ACTIONS)

    fun focusHandled() {
        focus = null
        publish()
    }

    /** Shows [message] in the screen's snackbar (an outcome of a sheet over it). */
    fun showMessage(message: LiveTvMessage) {
        this.message = message
        publish()
    }

    fun messageShown() {
        message = null
        publish()
    }

    /**
     * Runs an app bar button. Reload guide, Refresh and Process recording rules are busy until their requests have
     * answered (and the guide or the recordings have loaded again); a press meanwhile does nothing.
     */
    fun perform(action: LiveTvAction) {
        when (action) {
            LiveTvAction.SEARCH -> openSearch()
            LiveTvAction.FAVORITES_FILTER -> setFavoritesOnly(!favoritesOnly)
            LiveTvAction.REORDER_FAVORITES -> openReorder()
            LiveTvAction.PROCESS_RULES -> runBusy(Work.PROCESS_RULES) { processRecordingRules() }
            LiveTvAction.REFRESH -> if (selectedTab == LiveTvTab.RECORDINGS) {
                runBusy(Work.RECORDINGS_REFRESH) { recordings.reload().join() }
            } else {
                runBusy(Work.GUIDE_RELOAD) { reloadGuide() }
            }
        }
    }

    /** Loads the channels again after the load failed. */
    fun retry() {
        loadChannels()
    }

    /** The servers with Live TV changed: loads the channels again, those that show staying meanwhile. */
    fun serversChanged() {
        val running = channelsLoad
        channelsLoad = scope.launch {
            running?.join()
            loadChannelsOnce(quiet = channels.isNotEmpty())
        }
    }

    /** The favourites empty state's "Show all channels": the filter goes off; [hadFocus] moves focus to the guide. */
    fun showAllChannels(hadFocus: Boolean) {
        favoritesOnly = false
        if (hadFocus) focus = LiveTvFocusTarget.CONTENT
        publish()
    }

    /**
     * Adds [channel] to the favourites, or removes it: at once once the favourites have loaded (else when they have),
     * the writes one at a time; a failed write puts the stars back and says so.
     */
    fun toggleFavorite(channel: LiveTvChannel) = enqueueFavoriteMutation {
        val source = sourceFor(channel)
        val storeKey = channel.favoriteStoreKey ?: scopeFor(channel)?.storeKey
        if (storeKey != null) storeBySource[source] = storeKey
        favorites = if (favoriteChannelKey(source, channel.key) in favoriteKeys) {
            favorites.filterNot { it.id == channel.key && it.source == source }
        } else {
            favorites + favoriteChannelOf(channel, source)
        }
    }

    fun close() = scope.cancel()

    // Guide search

    /** Opens the guide search over every channel, loading the next day's airings. */
    fun openSearch() {
        val generation = ++searchGeneration
        val session = SearchSession(channels)
        search = session
        publish()
        scope.launch { loadSearchPrograms(session, generation) }
    }

    /** The search field's text. */
    fun setSearchQuery(query: String) {
        val session = search ?: return
        session.query = query
        publish()
    }

    /** The query was submitted (or came from a remote): focus goes to the first result, if any. */
    fun submitSearch() {
        val session = search ?: return
        if (searchState(session).hasResults) requestFocus(LiveTvFocusTarget.SEARCH_RESULT)
    }

    fun closeSearch() {
        search = null
        searchGeneration++
        publish()
    }

    /** Closes the search and shows [channel] in the guide. */
    fun selectSearchChannel(channel: LiveTvChannel) {
        closeSearch()
        showInGuide(channel)
        guide.jumpToChannel(channel)
    }

    /** Closes the search and shows [program] on [channel] in the guide. */
    fun selectSearchProgram(channel: LiveTvChannel, program: LiveTvProgram) {
        closeSearch()
        showInGuide(channel)
        guide.jumpToProgram(channel, program)
    }

    // Reorder favourites

    fun openReorder() {
        reorder = favorites
        publish()
    }

    fun closeReorder() {
        reorder = null
        publish()
    }

    /** Moves the favourite at [from] to [to] and saves the order. */
    fun moveFavorite(from: Int, to: Int) {
        val list = reorder?.toMutableList() ?: return
        if (from !in list.indices || to !in list.indices || from == to) return
        list.add(to, list.removeAt(from))
        reorder = list
        publish()
        enqueueFavoriteMutation {
            favorites = list
            reordered = true
        }
    }

    /** Removes the favourite at [index] and saves; removing the last closes the sheet. */
    fun removeFavorite(index: Int) {
        val list = reorder?.toMutableList() ?: return
        if (index !in list.indices) return
        val removed = list.removeAt(index)
        reorder = list.takeIf { it.isNotEmpty() }
        publish()
        enqueueFavoriteMutation { favorites = favorites.filterNot { it.stableKey == removed.stableKey } }
    }

    // Channels

    private fun loadChannels(): Job {
        channelsLoad?.takeIf { it.isActive }?.let { return it }
        return scope.launch { loadChannelsOnce() }.also { channelsLoad = it }
    }

    /** Loads the channels; [quiet] keeps what shows and the focus until they have, also when it fails. */
    private suspend fun loadChannelsOnce(quiet: Boolean = false) {
        if (!quiet) {
            loading = true
            error = null
            publish()
        }
        try {
            val entries = servers.entries
            if (entries.isEmpty()) {
                loading = false
                error = T.liveTv.noDvr
                publish()
                return
            }
            val loaded = mutableListOf<LiveTvChannel>()
            val scopes = HashMap<String, FavoriteScope>()
            val entryKeys = HashMap<String, String>()
            val stores = HashMap<String, String>()
            val failedEntries = HashSet<String>()
            var firstFailure: Exception? = null

            // One entry per DVR: ask them all, channels dedupe by scope key.
            val loads = servers.loadFromEachLiveTvServer(
                dedupeByServerId = false,
                onError = { _, entry, e ->
                    failedEntries += entryKey(entry)
                    if (firstFailure == null) firstFailure = e
                    Log.e(TAG, e) { "Failed to load channels from server ${entry.serverId.value}" }
                },
            ) { client, entry ->
                val liveTv = client.liveTv
                val source = liveTv.buildFavoriteChannelSource(entry.lineup)
                val storeKey = liveTv.favoriteStoreKey
                val entryKey = entryKey(entry)
                scopes[entryKey] = FavoriteScope(source, storeKey, liveTv.favoritePersistenceMode)
                val sourceTitle = sourceTitle(entry)
                entryKey to liveTvEntryChannels(client, entry)
                    .map { it.copy(liveTvSourceTitle = sourceTitle, favoriteSource = source, favoriteStoreKey = storeKey) }
            }
            for ((entryKey, found) in loads) {
                for (channel in found) entryKeys.getOrPut(channel.scopeKey) { entryKey }
                loaded += found
            }

            val failure = firstFailure
            if (failure != null && loads.isEmpty()) {
                if (quiet) return
                // Nothing replaces what shows: keep the loaded channels and say so, or show the error with none.
                val text = localizedLoadErrorText(failure, T.liveTv.title)
                loading = false
                if (channels.isEmpty()) error = text else message = LiveTvMessage(text, isError = true)
                publish()
                return
            }

            // A server that failed keeps the channels it answered with before.
            for (channel in channels) {
                val entryKey = entryByChannel[channel.scopeKey]?.takeIf { it in failedEntries } ?: continue
                entryKeys.getOrPut(channel.scopeKey) { entryKey }
                loaded += channel
            }
            for (entryKey in failedEntries) scopeByEntry[entryKey]?.let { scopes[entryKey] = it }
            for (scope in scopes.values) stores[scope.source] = scope.storeKey

            channels = loaded.inChannelOrder()
            scopeByEntry = scopes
            entryByChannel = entryKeys
            storeBySource.clear()
            storeBySource.putAll(stores)
            loading = false
            refreshTabs()
            gateTabs()
            whatsOn.setChannels(channels)
            if (channels.isNotEmpty() && !quiet) focus = LiveTvFocusTarget.CONTENT
            publish()
            favoritesLoad = scope.launch { loadFavorites() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loading = false
            error = localizedLoadErrorMessage(e, T.liveTv.title)
            publish()
        }
    }

    private fun sourceTitle(entry: LiveTvServerEntry): String? {
        val dvr = entry.dvrs.firstOrNull { it.key == entry.dvrKey } ?: return liveTvNonEmpty(entry.lineup)
        return liveTvNonEmpty(dvr.lineupTitle) ?: liveTvNonEmpty(dvr.lineupUrl) ?: liveTvNonEmpty(dvr.lineup)
    }

    // Tabs and actions

    private fun refreshTabs() {
        var hasWhatsOn = false
        var hasDvr = false
        var processes = false
        for (entry in servers.entries) {
            val client = servers.client(entry.serverId) ?: continue
            hasWhatsOn = hasWhatsOn || client.liveTv.whatsOn != null
            val dvr = client.liveTvDvr ?: continue
            hasDvr = true
            processes = processes || dvr.supportsRuleProcessing
        }
        tabs = listOfNotNull(LiveTvTab.GUIDE, LiveTvTab.WHATS_ON.takeIf { hasWhatsOn }, LiveTvTab.RECORDINGS.takeIf { hasDvr })
        canProcessRules = processes
        if (selectedTab !in tabs) selectedTab = LiveTvTab.GUIDE
    }

    private fun gateTabs() {
        guide.refresh.setSelected(selectedTab == LiveTvTab.GUIDE)
        whatsOn.refresh.setSelected(selectedTab == LiveTvTab.WHATS_ON)
        recordings.refresh.setSelected(selectedTab == LiveTvTab.RECORDINGS)
    }

    /** Runs [block] as [work], which shows busy meanwhile; nothing when it already runs. */
    private fun runBusy(work: Work, block: suspend () -> Unit) {
        if (!running.add(work)) return
        publish()
        scope.launch {
            try {
                block()
            } finally {
                running -= work
                publish()
            }
        }
    }

    private suspend fun reloadGuide() {
        broadcastToDvrs(T.liveTv.guideReloadRequested, T.liveTv.guideReloadFailed, "Reload guide") { dvr, entry ->
            dvr.reloadGuide(entry.dvrKey)
        }
        loadChannels().join()
        guide.reload().join()
    }

    private suspend fun processRecordingRules() {
        val reached = broadcastToDvrs(T.liveTv.rulesProcessRequested, T.liveTv.rulesProcessFailed, "Process recording rules") { dvr, _ ->
            dvr.processRecordingRules()
        }
        if (reached) recordings.reload().join()
    }

    /**
     * Runs [action] on every DVR at once, then says how it went: [success] when all took it, the admin requirement
     * when every failure was a 403, else [failure]. False when there is no DVR.
     */
    private suspend fun broadcastToDvrs(
        success: String,
        failure: String,
        what: String,
        action: suspend (LiveTvDvrSupport, LiveTvServerEntry) -> Unit,
    ): Boolean {
        val targets = servers.entries.mapNotNull { entry -> servers.client(entry.serverId)?.liveTvDvr?.let { it to entry } }
        if (targets.isEmpty()) return false
        val failures = coroutineScope {
            targets.map { (dvr, entry) ->
                async {
                    try {
                        action(dvr, entry)
                        null
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, e) { "$what failed for DVR ${entry.dvrKey}" }
                        e
                    }
                }
            }.awaitAll().filterNotNull()
        }
        message = when {
            failures.isEmpty() -> LiveTvMessage(success)
            failures.all { it is MediaServerHttpException && it.statusCode == 403 } -> LiveTvMessage(T.liveTv.dvrAdminRequired, isError = true)
            else -> LiveTvMessage(failure, isError = true)
        }
        publish()
        return true
    }

    // Favourites

    private suspend fun loadFavorites() {
        val generation = ++favoritesGeneration
        favoritesWritable = false
        val previousStores = storeBySource.toMap()
        val scopes = scopeByEntry.toMutableMap()
        val stores = HashMap(storeBySource)
        val merged = mutableListOf<FavoriteChannel>()
        val succeeded = HashSet<String>()
        val failed = HashSet<String>()
        val seen = HashSet<String>()

        // One entry per DVR: register every entry's scope, read each store once.
        servers.forEachLiveTvServer(
            dedupeByServerId = false,
            onError = { client, _, e ->
                val storeKey = client.liveTv.favoriteStoreKey
                if (storeKey !in succeeded) failed += storeKey
                Log.e(TAG, e) { "Failed to load favorite channels for $storeKey" }
            },
        ) { client, entry ->
            val liveTv = client.liveTv
            val storeKey = liveTv.favoriteStoreKey
            val source = liveTv.buildFavoriteChannelSource(entry.lineup)
            scopes[entryKey(entry)] = FavoriteScope(source, storeKey, liveTv.favoritePersistenceMode)
            stores[source] = storeKey
            if (storeKey in succeeded) return@forEachLiveTvServer
            val read = liveTv.fetchFavoriteChannels()
            succeeded += storeKey
            failed -= storeKey
            for (favorite in read) {
                stores[favorite.source] = storeKey
                if (seen.add(favorite.stableKey)) merged += favorite
            }
        }

        // A failed store keeps the favourites it had.
        for (favorite in favorites) {
            val storeKey = previousStores[favorite.source]
            if (storeKey != null && storeKey in failed && seen.add(favorite.stableKey)) merged += favorite
        }

        val ordered = inDeviceOrder(merged, loadFavoriteOrder())
        if (generation != favoritesGeneration) return
        scopeByEntry = scopes
        storeBySource.clear()
        storeBySource.putAll(stores)
        favorites = ordered
        savedFavorites = ordered
        favoritesLoaded = failed.isEmpty() || succeeded.isNotEmpty() || merged.isNotEmpty()
        favoritesWritable = failed.isEmpty()
        publish()
    }

    private fun setFavoritesOnly(on: Boolean) {
        favoritesOnly = on
        publish()
    }

    /**
     * Applies [mutation] at once, or after the favourites load in flight, then saves the favourites; the saves run one
     * at a time.
     */
    private fun enqueueFavoriteMutation(mutation: () -> Unit) {
        val pendingLoad = favoritesLoad?.takeIf { it.isActive }
        if (pendingLoad == null && !applyFavoriteMutation(mutation)) return
        scope.launch {
            favoriteWrites.withLock {
                if (pendingLoad != null) {
                    pendingLoad.join()
                    if (!applyFavoriteMutation(mutation)) return@withLock
                }
                saveFavorites()
            }
        }
    }

    /** Applies [mutation] to the favourites shown; false, saying so, when a store's favourites failed to load. */
    private fun applyFavoriteMutation(mutation: () -> Unit): Boolean {
        if (!favoritesWritable) {
            message = LiveTvMessage(T.liveTv.favoritesLoadFailed, isError = true)
            publish()
            return false
        }
        mutation()
        publish()
        return true
    }

    /**
     * Writes the favourites as they are now, unless an earlier save already wrote them. A failed store's write puts
     * back what that store has and says so; the stores that took theirs keep them. When a change came meanwhile, the
     * next save writes it with this one instead.
     */
    private suspend fun saveFavorites() {
        val list = favorites
        val saved = savedFavorites
        if (list === saved || !isCurrent()) return
        val generation = favoritesGeneration
        val failed = persistFavorites(list, saved)
        if (generation == favoritesGeneration) {
            val stored = if (failed.isEmpty()) list else storedFavorites(list, saved, failed)
            savedFavorites = stored
            if (failed.isNotEmpty() && favorites === list) {
                favorites = stored
                if (reorder != null) reorder = stored
            }
            if (reordered) {
                reordered = false
                saveFavoriteOrder(stored.map { it.stableKey })
            }
        }
        if (failed.isEmpty()) return
        message = LiveTvMessage(T.liveTv.favoritesUpdateFailed, isError = true)
        publish()
    }

    /** [favorites] in the device's [order]: the listed ones first, the rest after them in the servers' order. */
    private fun inDeviceOrder(favorites: List<FavoriteChannel>, order: List<String>): List<FavoriteChannel> {
        if (order.isEmpty()) return favorites
        val rank = order.withIndex().associate { (index, key) -> key to index }
        return favorites.sortedBy { rank[it.stableKey] ?: order.size }
    }

    /**
     * What the stores hold after a save of [list] over [saved] that the [failed] stores refused: [saved]'s order, a
     * failed store's favourites as they were, every other store's taken from [list] in its order (the ones it added last).
     */
    private fun storedFavorites(list: List<FavoriteChannel>, saved: List<FavoriteChannel>, failed: Set<String>): List<FavoriteChannel> {
        fun refused(favorite: FavoriteChannel) = storeBySource[favorite.source] in failed
        val taken = list.filterNot(::refused).iterator()
        val stored = mutableListOf<FavoriteChannel>()
        for (favorite in saved) {
            if (refused(favorite)) stored += favorite else if (taken.hasNext()) stored += taken.next()
        }
        while (taken.hasNext()) stored += taken.next()
        return stored
    }

    /**
     * Writes each store whose favourites differ from [saved], once: a shared store gets all its favourites, a
     * per-server one only that server's. Returns the stores whose write failed.
     */
    private suspend fun persistFavorites(favorites: List<FavoriteChannel>, saved: List<FavoriteChannel>): Set<String> {
        val byStore = favorites.groupBy { storeBySource[it.source] }
        val savedByStore = saved.groupBy { storeBySource[it.source] }
        val written = HashSet<String>()
        val writes = mutableListOf<Pair<String, suspend () -> Unit>>()
        for (entry in servers.entries) {
            val client = servers.client(entry.serverId) ?: continue
            val scope = scopeByEntry[entryKey(entry)] ?: continue
            if (!written.add(scope.storeKey)) continue
            val list = scope.stored(byStore[scope.storeKey].orEmpty())
            if (list == scope.stored(savedByStore[scope.storeKey].orEmpty())) continue
            writes += scope.storeKey to { client.liveTv.setFavoriteChannels(list) }
        }
        return coroutineScope {
            writes.map { (storeKey, write) ->
                async {
                    try {
                        write()
                        null
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e(TAG, e) { "Failed to update favorite channels for $storeKey" }
                        storeKey
                    }
                }
            }.awaitAll().filterNotNullTo(HashSet())
        }
    }

    /** What [scope]'s store holds of its favourites [inStore]: all of a shared store's, a per-server store's own slice. */
    private fun FavoriteScope.stored(inStore: List<FavoriteChannel>): List<FavoriteChannel> = when (mode) {
        FavoriteChannelPersistenceMode.SHARED_FULL_LIST -> inStore
        FavoriteChannelPersistenceMode.SERVER_SLICE -> inStore.filter { it.source == source }
    }

    private fun scopeFor(channel: LiveTvChannel): FavoriteScope? = entryByChannel[channel.scopeKey]?.let { scopeByEntry[it] }

    private fun sourceFor(channel: LiveTvChannel): String = channel.favoriteSource ?: scopeFor(channel)?.source.orEmpty()

    private fun isFavorite(channel: LiveTvChannel): Boolean = favoriteChannelKey(sourceFor(channel), channel.key) in favoriteKeys

    /** The channels the guide shows: all, or the favourites with the filter on. */
    fun displayedChannels(): List<LiveTvChannel> =
        filterLiveTvChannelsForFavorites(channels, favoritesOnly, favoritesLoaded, favorites, ::sourceFor)

    /** The guide shows [channel]'s row: the filter goes off when it isn't a favourite; the Guide tab is selected. */
    private fun showInGuide(channel: LiveTvChannel) {
        if (favoritesOnly && !isFavorite(channel)) favoritesOnly = false
        if (selectedTab != LiveTvTab.GUIDE) {
            selectedTab = LiveTvTab.GUIDE
            gateTabs()
        }
        publish()
    }

    // Search

    private suspend fun loadSearchPrograms(session: SearchSession, generation: Int) {
        val openedAt = now()
        val to = openedAt + SEARCH_WINDOW
        var failure: Exception? = null
        val loads = servers.loadFromEachLiveTvServer(
            onError = { _, entry, e ->
                Log.e(TAG, e) { "Guide search: failed to load programs from server ${entry.serverId.value}" }
                failure = e
            },
        ) { client, _ -> client.liveTv.fetchSchedule(openedAt, to) }
        if (generation != searchGeneration) return
        if (loads.isEmpty()) session.error = failure?.let { localizedLoadErrorText(it, T.liveTv.guide) }
        val nowSeconds = openedAt.epochSeconds
        val channelsById = HashMap<String, MutableList<LiveTvChannel>>()
        for (channel in session.channels) {
            for (id in setOfNotNull(channel.key, channel.identifier)) channelsById.getOrPut(id) { mutableListOf() } += channel
        }
        session.programs = loads.flatten()
            .filter { program -> program.endsAt.let { it == null || it > nowSeconds } }
            .mapNotNull { program ->
                val candidates = liveTvNonEmpty(program.channelIdentifier)?.let(channelsById::get)
                candidates?.firstOrNull { liveTvProgramMatchesChannel(program, it) }?.let { SearchProgram(program, it) }
            }
            .sortedBy { it.program.beginsAt ?: 0 }
        session.loading = false
        publish()
    }

    private fun searchState(session: SearchSession): GuideSearchUiState {
        val query = session.query.trim()
        fun matches(text: String?) = text != null && localeContains(text, query, T.locale)
        val channels = if (query.isEmpty()) {
            session.channels
        } else {
            session.channels.filter { channel -> matches(channel.title) || matches(channel.callSign) || matches(channel.number) }
        }
        val showsPrograms = query.length >= MIN_PROGRAM_QUERY
        val programs = if (!showsPrograms) {
            emptyList()
        } else {
            session.programs.asSequence()
                .filter { matches(it.program.title) || matches(it.program.grandparentTitle) }
                .take(MAX_PROGRAM_RESULTS)
                .toList()
        }
        val nowSeconds = now().epochSeconds
        val hasResults = channels.isNotEmpty() || programs.isNotEmpty()
        return GuideSearchUiState(
            title = T.liveTv.searchGuide,
            hint = T.liveTv.searchHint,
            query = session.query,
            channelsLabel = T.liveTv.channelsSection,
            channels = channels.map { GuideSearchChannelRow(it, it.displayName, it.number?.let { number -> T.liveTv.channelNumber(number) }) },
            programsLabel = T.liveTv.programsSection,
            showsPrograms = showsPrograms && (programs.isNotEmpty() || session.loading),
            programsLoading = session.loading,
            programs = programs.map { (program, channel) ->
                val airTime = program.beginsAt?.let { "${liveTvRelativeDay(it, nowSeconds, utcOffset)} ${clockTime(it, use24HourClock, utcOffset)}" }
                GuideSearchProgramRow(channel, program, program.displayTitle, listOfNotNull(channel.displayName, airTime).joinToString(" · "))
            },
            noResults = if (!hasResults && !(showsPrograms && session.loading)) {
                session.error?.takeIf { showsPrograms } ?: T.liveTv.searchNoResults(query)
            } else {
                null
            },
        )
    }

    // State

    private fun requestFocus(target: LiveTvFocusTarget) {
        focus = target
        publish()
    }

    private fun publish() {
        val displayed = displayedChannels()
        val state = buildState(displayed)
        val pushed = Triple(displayed, state.favoriteChannelKeys, favoritesOnly)
        if (pushed != pushedGuide) {
            pushedGuide = pushed
            guide.setChannels(pushed.first, groupLiveTvChannelsBySource(pushed.first), pushed.second)
        }
        mutableState.value = state
    }

    private fun buildState(displayed: List<LiveTvChannel> = displayedChannels()): LiveTvUiState {
        val showsFavoritesEmpty = channels.isNotEmpty() && displayed.isEmpty()
        val body = when {
            loading -> LiveTvBody.Loading
            error != null -> LiveTvBody.Failed(error!!, T.common.retry)
            channels.isEmpty() && LiveTvTab.RECORDINGS !in tabs -> LiveTvBody.Empty(T.liveTv.noChannels)
            else -> LiveTvBody.Tabs
        }
        return LiveTvUiState(
            title = T.liveTv.title,
            tabs = tabs.map { LiveTvTabUi(it, tabLabel(it)) },
            selectedTab = selectedTab,
            actions = actions(),
            body = body,
            guideEmpty = T.liveTv.noChannels.takeIf { channels.isEmpty() },
            favoritesEmpty = if (showsFavoritesEmpty) {
                LiveTvFavoritesEmptyUi(T.liveTv.noFavoriteChannels, T.liveTv.noFavoriteChannelsHint, T.liveTv.showAllChannels)
            } else {
                null
            },
            favoritesOnly = favoritesOnly,
            channels = channels,
            favoriteChannelKeys = channels.filter(::isFavorite).mapTo(HashSet()) { it.scopeKey },
            search = search?.let(::searchState),
            reorder = reorder?.let(::reorderState),
            message = message,
            focus = focus,
        )
    }

    private fun actions(): List<LiveTvActionUi> {
        val recordingsTab = selectedTab == LiveTvTab.RECORDINGS
        return listOfNotNull(
            LiveTvActionUi(LiveTvAction.SEARCH, T.liveTv.searchGuide),
            LiveTvActionUi(LiveTvAction.FAVORITES_FILTER, T.liveTv.favorites, active = favoritesOnly).takeIf { !recordingsTab },
            LiveTvActionUi(LiveTvAction.REORDER_FAVORITES, T.liveTv.reorderFavorites).takeIf { !recordingsTab && favoritesOnly && favorites.size > 1 },
            LiveTvActionUi(LiveTvAction.PROCESS_RULES, T.liveTv.processRecordingRules, busy = Work.PROCESS_RULES in running).takeIf { recordingsTab && canProcessRules },
            LiveTvActionUi(
                LiveTvAction.REFRESH,
                if (recordingsTab) T.common.refresh else T.liveTv.reloadGuide,
                busy = (if (recordingsTab) Work.RECORDINGS_REFRESH else Work.GUIDE_RELOAD) in running,
            ),
        )
    }

    private fun reorderState(list: List<FavoriteChannel>): ReorderFavoritesUiState {
        val byFavoriteKey = channels.associateBy { favoriteChannelKey(sourceFor(it), it.key) }
        return ReorderFavoritesUiState(
            title = T.liveTv.reorderFavorites,
            rows = list.map { favorite ->
                val channel = byFavoriteKey[favorite.stableKey]
                ReorderFavoriteRow(
                    key = favorite.stableKey,
                    title = channel?.displayName ?: favorite.title ?: favorite.id,
                    number = channel?.number ?: favorite.vcn,
                    thumb = channel?.thumb,
                    serverId = channel?.serverId,
                )
            },
        )
    }

    private fun tabLabel(tab: LiveTvTab): String = when (tab) {
        LiveTvTab.GUIDE -> T.liveTv.guide
        LiveTvTab.WHATS_ON -> T.liveTv.whatsOn
        LiveTvTab.RECORDINGS -> T.liveTv.scheduledRecordings
    }

    private fun entryKey(entry: LiveTvServerEntry): String = "${entry.serverId.value}\u0000${entry.dvrKey}"

    /** An app bar button's work, which shows busy while it runs. */
    private enum class Work { GUIDE_RELOAD, RECORDINGS_REFRESH, PROCESS_RULES }

    private class FavoriteScope(val source: String, val storeKey: String, val mode: FavoriteChannelPersistenceMode)

    private class SearchSession(val channels: List<LiveTvChannel>) {
        var query = ""
        var programs: List<SearchProgram> = emptyList()
        var loading = true

        /** Why no server gave its programs. */
        var error: String? = null
    }

    private data class SearchProgram(val program: LiveTvProgram, val channel: LiveTvChannel)

    private companion object {
        const val TAG = "LiveTv"
        const val MIN_PROGRAM_QUERY = 2
        const val MAX_PROGRAM_RESULTS = 30
        val SEARCH_WINDOW = 24.hours
    }
}
