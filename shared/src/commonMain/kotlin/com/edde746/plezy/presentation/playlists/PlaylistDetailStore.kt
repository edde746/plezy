package com.edde746.plezy.presentation.playlists

import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.backend.localizedErrorReason
import com.edde746.plezy.format.formatDurationTextual
import com.edde746.plezy.log.Log
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.EpisodePosterMode
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.MediaPlaylist
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.model.formatEpisodeLabel
import com.edde746.plezy.presentation.browse.CardOptions
import com.edde746.plezy.presentation.browse.MediaCardUi
import com.edde746.plezy.presentation.browse.PagedCards
import com.edde746.plezy.presentation.browse.RemovedItems
import com.edde746.plezy.presentation.browse.toCardUi
import com.edde746.plezy.presentation.detail.AppendPager
import com.edde746.plezy.presentation.detail.SectionLoad
import com.edde746.plezy.presentation.detail.followEdits
import com.edde746.plezy.presentation.detail.followMarks
import com.edde746.plezy.presentation.detail.onDeletion
import com.edde746.plezy.presentation.detail.onRemoval
import com.edde746.plezy.presentation.metadata.EditedItem
import com.edde746.plezy.servers.DeletionEvent
import com.edde746.plezy.servers.RemovalEvent
import com.edde746.plezy.servers.WatchStateStore
import com.edde746.plezy.servers.childScope
import com.edde746.plezy.strings.T
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * One row of a playlist: [key] tells repeated entries of the same item apart (the playlist entry's id), [card] its
 * artwork, title (an episode's show) and watch state, [name] the entry's own title (an episode's), [subtitle] "S1E2 -
 * Title", "2019 · Director's Cut", "Artist · Album" or the kind, [duration] its length, [square] a track's square artwork.
 */
data class PlaylistRow(val key: String, val card: MediaCardUi, val name: String, val subtitle: String, val duration: String?, val square: Boolean)

/**
 * A playlist's screen: [rows] once loaded ([loading] before, [error] when the first page failed), the rest loading on
 * behind it ([loadingMore], [moreError] with a retry). A smart playlist is read only; another can be edited
 * ([editable]: reordered by drag or move mode, rows removed) once every page is in and no change is on its way.
 * [editing] is Edit mode (the rows' handles and ✕), [moving] the row move mode carries.
 */
data class PlaylistDetailState(
    val title: String = "",
    val smart: Boolean = false,
    val audio: Boolean = false,
    val rows: List<PlaylistRow> = emptyList(),
    val loading: Boolean = true,
    val error: String? = null,
    val loadingMore: Boolean = false,
    val moreError: String? = null,
    val editable: Boolean = false,
    val editing: Boolean = false,
    val moving: Int? = null,
) {
    /** Play and Shuffle show. */
    val canPlay: Boolean get() = rows.isNotEmpty()

    /** Delete shows: a smart playlist is the server's rules, not deleted here. */
    val canDelete: Boolean get() = !loading && error == null && !smart

    val empty: Boolean get() = !loading && error == null && rows.isEmpty()
}

/**
 * The playlist [playlistId] of [client]'s server (as connected now, null while it isn't): loads 200 entries at a time,
 * all of them in turn, and edits them optimistically: a move or removal shows at once and goes to the server; a refusal
 * puts the order back as it was, an error (the outcome unknown) loads the playlist again. Main thread only.
 *
 * @param watchState the watch state the app knows over the server's: the rows show it.
 * @param play plays the playlist from an item (shuffled, or from its first item when null).
 * @param delete asks, then deletes the playlist, calling back once it is gone.
 * @param openMenu opens an item's menu.
 * @param message shows a message (a snackbar): the text and whether it is an error.
 */
class PlaylistDetailStore(
    private val client: () -> MediaBackend?,
    private val serverId: ServerId,
    private val playlistId: String,
    private val cardOptions: () -> CardOptions,
    private val watchState: WatchStateStore? = null,
    private val play: (MediaPlaylist, shuffle: Boolean, startIndex: Int?) -> Unit,
    private val delete: (MediaPlaylist, onDeleted: () -> Unit) -> Unit,
    private val openMenu: (MediaItem) -> Unit,
    private val back: () -> Unit,
    private val message: (String, Boolean) -> Unit,
    parentScope: CoroutineScope,
    /** The removals the user makes: an item being deleted leaves the rows at once. */
    removals: Flow<RemovalEvent> = emptyFlow(),
    /** Items whose metadata was edited: a loaded one is fetched again. */
    edited: Flow<EditedItem> = emptyFlow(),
    /** The items deleted, here or by another app. */
    deletions: Flow<DeletionEvent> = emptyFlow(),
    /** Emits when playlists change (an item added to one): the rows are read again in place. */
    playlistsChanged: Flow<Any?> = emptyFlow(),
) {
    private val scope = parentScope.childScope()
    private val mutableState = MutableStateFlow(PlaylistDetailState())
    private val items = MutableStateFlow<List<MediaItem>>(emptyList())
    private val removed = RemovedItems()
    private val pages = AppendPager(MediaItem::playlistItemId, { start -> requireClient().fetchPlaylistPage(playlistId, start, AppendPager.PAGE_SIZE) }, ::paged, removed::contains, landing = { watchState?.landing() })
    private var playlist: MediaPlaylist? = null
    private var pending = false

    /** The playlist changed on the server while a change of the user's was [pending]: it is read again after that. */
    private var stale = false
    private var moveOrigin: Pair<Int, List<MediaItem>>? = null

    /** The rows a change the server refuses goes back to, while it is [pending]. */
    private var undo: List<MediaItem> = emptyList()
    private var loadJob: Job? = null
    private var moreJob: Job? = null
    private var shown: List<MediaItem> = emptyList()
    private val madeRows = PagedCards<MediaItem, PlaylistRow>()

    val state: StateFlow<PlaylistDetailState> = mutableState.asStateFlow()

    init {
        scope.launch {
            @OptIn(ExperimentalCoroutinesApi::class)
            items.flatMapLatest(::fresh).collect { publish(it) }
        }
        watchState?.let { known ->
            scope.launch {
                pages.followMarks(known) {
                    moveOrigin = moveOrigin?.let { (index, before) -> index to known.settled(before) }
                    undo = known.settled(undo)
                    items.value = pages.items
                }
            }
        }
        scope.launch {
            removals.collect {
                if (pages.holds(it::isOrHolds)) cancelMove()
                pages.onRemoval(removed, it)
            }
        }
        scope.launch {
            deletions.collect {
                if (!it.isDownloadOnly && pages.holds(it::isOrHolds)) cancelMove()
                if (pages.onDeletion(removed, it)) refresh()
            }
        }
        scope.launch {
            pages.followEdits(edited, serverId, { client()?.fetchItem(it) }, watchState) { items.value = pages.items }
        }
        scope.launch {
            playlistsChanged.collect {
                cancelMove()
                refresh()
            }
        }
        load()
    }

    /** [items] with the watch state the app knows, now and as it changes. */
    private fun fresh(items: List<MediaItem>): Flow<List<MediaItem>> = watchState?.freshWatchState(items) ?: flowOf(items)

    /** The playlist changed on the server: its rows are read again in place. */
    private fun refresh() {
        stale = pending
        if (pending) return
        scope.launch {
            pages.refresh()
            loadRest()
        }
    }

    /** Loads the playlist from its first page (again, after an error). */
    fun load() {
        loadJob?.cancel()
        moreJob?.cancel()
        moveOrigin = null
        mutableState.value = mutableState.value.copy(loading = true, error = null, moreError = null, moving = null)
        loadJob = scope.launch {
            val metadata = try {
                playlist ?: requireClient().fetchPlaylistMetadata(playlistId) ?: throw IllegalStateException(T.playlists.errorLoading)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, e) { "Loading playlist $playlistId failed" }
                mutableState.value = mutableState.value.copy(loading = false, error = T.messages.errorLoading(error = localizedErrorReason(e)))
                return@launch
            }
            playlist = metadata
            pages.loadFirst()
            if (pages.load == SectionLoad.ERROR) {
                mutableState.value = mutableState.value.copy(loading = false, error = pages.error)
                return@launch
            }
            // The first page's rows end the loading in the same state: an unloaded playlist never shows as an empty one
            // (its Play missing) while the watch state's pass on the rows is still on its way.
            publish(
                fresh(pages.items).first(),
                mutableState.value.copy(title = metadata.title, smart = metadata.smart, audio = metadata.playlistType == AUDIO, loading = false),
            )
            loadRest()
        }
    }

    /** The continuation's error row: loads on from where it failed, keeping what loaded. */
    fun retryMore() {
        if (moreJob?.isActive == true) return
        loadRest()
    }

    fun play(shuffle: Boolean) {
        val metadata = playlist ?: return
        if (items.value.isEmpty()) return message(T.playlists.emptyPlaylist, true)
        play(metadata, shuffle, null)
    }

    /** Plays the playlist from the row at [index]. */
    fun playFrom(index: Int) {
        val metadata = playlist ?: return
        if (index !in items.value.indices) return
        play(metadata, false, pages.serverIndex(index))
    }

    /** Opens the item menu of the row at [index]. */
    fun openMenu(index: Int) {
        items.value.getOrNull(index)?.let(openMenu)
    }

    /** Asks, then deletes the playlist and leaves its screen. */
    fun delete() {
        val metadata = playlist ?: return
        if (metadata.smart) return
        delete(metadata, back)
    }

    /** Edit mode on (while [PlaylistDetailState.editable]) or off; off leaves move mode with the order as it was. */
    fun edit(on: Boolean) {
        if (on && !mutableState.value.editable) return
        if (!on) cancelMove()
        mutableState.value = mutableState.value.copy(editing = on)
    }

    /** A drag dropped the row at [from] at [to]. */
    fun move(from: Int, to: Int) {
        if (!canMutate() || moveOrigin != null) return
        val current = items.value
        if (from !in current.indices || to !in current.indices || from == to) return
        val moved = current.toMutableList().apply { add(to, removeAt(from)) }
        setRows(moved)
        persistMove(to, current)
    }

    /** Move mode on the row at [index]: [step] moves it, [confirmMove] saves, [cancelMove] puts it back. */
    fun startMove(index: Int) {
        if (!canMutate() || index !in items.value.indices) return
        moveOrigin = index to items.value
        mutableState.value = mutableState.value.copy(moving = index)
    }

    /** Moves the row in move mode one place up ([delta] -1) or down (1); false at an end. */
    fun step(delta: Int): Boolean {
        val index = mutableState.value.moving ?: return false
        val target = index + delta
        val current = items.value
        if (target !in current.indices) return false
        mutableState.value = mutableState.value.copy(moving = target)
        setRows(current.toMutableList().apply { add(target, removeAt(index)) })
        return true
    }

    /** Saves move mode's order. */
    fun confirmMove() {
        val (origin, before) = moveOrigin ?: return
        val index = mutableState.value.moving ?: return
        moveOrigin = null
        mutableState.value = mutableState.value.copy(moving = null)
        if (index == origin) return
        persistMove(index, before)
    }

    /** Leaves move mode with the order as it was; false when it wasn't on (Back goes on to leave the screen). */
    fun cancelMove(): Boolean {
        val (_, before) = moveOrigin ?: return false
        moveOrigin = null
        mutableState.value = mutableState.value.copy(moving = null)
        setRows(before)
        return true
    }

    /** Removes the row at [index] from the playlist. */
    fun remove(index: Int) {
        if (!canMutate() || moveOrigin != null) return
        val before = items.value
        val item = before.getOrNull(index) ?: return
        setRows(before.toMutableList().apply { removeAt(index) })
        mutate(T.playlists.errorRemoving, before, { requireClient().removeFromPlaylist(playlistId, item) }) {
            // The server's total shrank with the list: without this the rows fall one short and editing locks.
            pages.total -= 1
            message(T.playlists.itemRemoved, false)
        }
    }

    fun close() = scope.cancel()

    private fun persistMove(index: Int, before: List<MediaItem>) {
        val after = items.value
        val item = after[index]
        val previous = if (index == 0) null else after[index - 1]
        mutate(T.playlists.errorReordering, before, { requireClient().movePlaylistItem(playlistId, item, index, previous) }) { }
    }

    /**
     * Sends a change the rows already show: [call]'s refusal puts [before] back, an error loads the playlist again
     * (the server may or may not have applied it); both say [failure].
     */
    private fun mutate(failure: String, before: List<MediaItem>, call: suspend () -> Boolean, onSuccess: () -> Unit) {
        pending = true
        undo = before
        publish()
        scope.launch {
            // The change goes ahead when the screen is left meanwhile, and its failure is said wherever the user is.
            val accepted = withContext(NonCancellable) {
                val accepted = try {
                    call()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, e) { "Changing playlist $playlistId failed" }
                    null
                }
                if (accepted != true) message(failure, true)
                accepted
            }
            pending = false
            when (accepted) {
                true -> {
                    onSuccess()
                    publish()
                }
                false -> {
                    // Without what was deleted meanwhile. Only a whole playlist changes, so these are all its rows.
                    setRows(undo.filterNot(removed::isDeleted))
                    pages.total = pages.items.size
                    publish()
                }
                null -> load()
            }
            if (stale) refresh()
        }
    }

    /** Loads the pages after the first, one after another, until all are in or one fails. */
    private fun loadRest() {
        moreJob = scope.launch {
            while (pages.loadMore()) { /* keep paging until exhausted */ }
        }
    }

    /** The pages moved: their rows, and where the continuation stands. */
    private fun paged() {
        items.value = pages.items
        mutableState.value = mutableState.value.copy(loadingMore = pages.loadingMore, moreError = pages.moreError)
        publish()
    }

    /** [rows] are the playlist's rows now (a move, a removal, one put back). */
    private fun setRows(rows: List<MediaItem>) {
        pages.items = rows
        items.value = pages.items
    }

    /** The server, or the failure a load or a change shows without it. */
    private fun requireClient(): MediaBackend = client() ?: throw IllegalStateException(T.errors.noClientAvailable)

    private fun canMutate(): Boolean = playlist?.smart == false && pages.complete && pages.wholeListed && !pages.reading && !pending

    private fun publish(fresh: List<MediaItem> = shown, base: PlaylistDetailState = mutableState.value) {
        shown = fresh
        val options = cardOptions()
        val client = client()
        // A row's 60 × 90 poster is an episode's series poster whatever the cards show; a smart playlist's grid follows them.
        val poster = if (playlist?.smart == true) options else options.copy(episodePosterMode = EpisodePosterMode.SERIES_POSTER)
        val keys = rowKeys(fresh)
        mutableState.value = base.copy(
            rows = madeRows.cards(fresh, Pair(client, poster)) { index, item -> item.row(keys[index], client, poster) },
            editable = canMutate(),
        )
    }

    private fun MediaItem.row(key: String, client: MediaBackend?, poster: CardOptions): PlaylistRow {
        return PlaylistRow(
            key = key,
            card = toCardUi(client, poster).copy(id = key, title = displayTitle),
            name = displaySubtitle ?: displayTitle,
            subtitle = playlistSubtitle(this),
            duration = durationMs?.let(::formatDurationTextual),
            square = kind.isMusic,
        )
    }

    private companion object {
        const val TAG = "PlaylistDetailStore"
        const val AUDIO = "audio"
    }
}

/**
 * The rows' keys: each playlist entry's id, else the item's, a repeat of it (an item can be in a playlist more than
 * once) numbered by its occurrence.
 */
fun rowKeys(items: List<MediaItem>): List<String> {
    val seen = HashMap<String, Int>()
    return items.map { item ->
        val entry = item.playlistItemId
        when {
            entry == null -> {
                val occurrence = seen.getOrElse(item.id) { 0 }
                seen[item.id] = occurrence + 1
                if (occurrence == 0) item.id else "${item.id}#$occurrence"
            }
            item.backend == BackendKind.PLEX -> "p:$entry"
            else -> "j:$entry"
        }
    }
}

/** A playlist row's second line: "S1 E2 · Title", "2019 · Edition", "Artist · Album", else the kind. */
fun playlistSubtitle(item: MediaItem): String = when (item.kind) {
    MediaKind.EPISODE -> formatEpisodeLabel(item.parentIndex, item.index, item.displaySubtitle) ?: T.discover.tvShow
    MediaKind.MOVIE -> {
        val year = item.year?.toString()
        val edition = item.editionTitle
        if (year != null && edition != null) "$year · $edition" else year ?: T.discover.movie
    }
    MediaKind.TRACK -> listOfNotNull(item.trackArtistTitle, item.albumTitle).filter { it.isNotEmpty() }.joinToString(" · ")
        .ifEmpty { item.kind.id }
    else -> item.kind.id
}
