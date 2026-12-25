package com.edde746.plezy.presentation.detail

import com.edde746.plezy.backend.localizedErrorReason
import com.edde746.plezy.log.Log
import com.edde746.plezy.model.LibraryPage
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.model.mergeFetchedMediaItem
import com.edde746.plezy.presentation.browse.RemovedItems
import com.edde746.plezy.presentation.metadata.EditedItem
import com.edde746.plezy.servers.DeletionEvent
import com.edde746.plezy.servers.RemovalEvent
import com.edde746.plezy.servers.WatchStateStore
import com.edde746.plezy.servers.one
import com.edde746.plezy.strings.T
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow

/**
 * A list loaded from its start a page at a time, each page appended: [fetch] gives the page from a start, at most
 * [PAGE_SIZE] items. First the first page ([loadFirst]), then the next while one is left ([loadMore]). A failed first
 * page is [SectionLoad.ERROR] with [error]; a failed later page keeps the loaded items and is [moreError] until
 * [loadMore] (or [retry]) asks for it again. An item whose [key] is already in (pages that overlap as rows come in
 * ahead) is left out but still counts as a server position: [loadMore] pages on past it until a new row lands, and
 * [total] leaves it out; so with the rows a page covers but leaves out ([LibraryPage.rowCount]). A null [key] never
 * repeats. The rows [hidden] names are kept but not listed ([refilter]).
 *
 * One read at a time: once the list changed on the server, [refresh] reads the loaded span again from its start, what
 * was on its way is dropped, and a page asked for meanwhile is read after it. [onChange] comes as a load starts and as
 * it ends. [landing] is called as a page is asked for, and that page's items go through its result as they land. Main
 * thread.
 */
internal class AppendPager<T>(
    private val key: (T) -> Any?,
    private val fetch: suspend (start: Int) -> LibraryPage<T>,
    private val onChange: () -> Unit,
    private val hidden: (T) -> Boolean = { false },
    private val landing: () -> ((List<T>) -> List<T>)? = { null },
) {
    /** A page read, with what goes over its items as it lands. */
    private class Read<T>(val page: LibraryPage<T>, val land: ((List<T>) -> List<T>)?)

    private suspend fun readPage(start: Int): Read<T> {
        val land = landing()
        return Read(fetch(start), land)
    }

    /** Every row read, the hidden ones among them. */
    private var rows: List<T> = emptyList()

    /**
     * The items so far, without the [hidden] ones; the owner may put them in another order or take some out, while none
     * is hidden ([wholeListed]).
     */
    var items: List<T>
        get() = listed
        set(value) {
            rows = value
            listed = value.filterNot(hidden)
        }
    private var listed: List<T> = emptyList()

    /** The rows on the server, without the repeats. */
    private var count = 0

    /** The items the list will hold; the owner lowers it with an item the server took out. */
    var total: Int
        get() = count - (rows.size - items.size)
        set(value) {
            count = value + (rows.size - items.size)
        }
    var load = SectionLoad.LOADING
        private set
    var error: String? = null
        private set
    var loadingMore = false
        private set
    var moreError: String? = null
        private set

    /** The first page's load has ended once, loaded or failed. */
    var settled = false
        private set

    /** The first page or the loaded span ([refresh]) is being read. */
    var reading = false
        private set

    /** Bumped by every read from the start: what an older load brings is dropped. */
    private var generation = 0

    /** The list changed on the server since the rows were read, or while they are. */
    private var stale = false

    /** The next page was asked for while [reading], or dropped by it. */
    private var moreWanted = false

    /** The furthest item asked for ([loadTo]). */
    private var wanted = -1

    /** The server positions the pages took up by rows already in or left out. */
    private var repeats = 0

    /** Where the next page starts on the server. */
    private val position: Int get() = rows.size + repeats

    val hasMore: Boolean get() = items.size < total

    /** Every row read is listed: an item's place among the [items] is its place on the server. */
    val wholeListed: Boolean get() = rows.size == items.size

    /** The place among the rows on the server of the listed item at [index]. */
    fun serverIndex(index: Int): Int = if (wholeListed) index else rows.indexOfFirst { it === items[index] }

    /** Every page is in. */
    val complete: Boolean get() = load != SectionLoad.LOADING && !hasMore

    /** Loads the first page, dropping the items first; false when a newer one took over meanwhile. */
    suspend fun loadFirst(): Boolean {
        rows = emptyList()
        listed = emptyList()
        count = 0
        repeats = 0
        load = SectionLoad.LOADING
        error = null
        stale = false
        moreWanted = false
        wanted = -1
        return read()
    }

    /**
     * Reads as many rows as were loaded again and swaps them in once all are in: the list changed on the server. A
     * failure keeps what shows, read again before the next page. During another read it is done after that one. True
     * when the rows were read.
     */
    suspend fun refresh(): Boolean {
        stale = true
        if (reading) return false
        moreWanted = loadingMore
        return read() && !stale
    }

    private suspend fun read(): Boolean {
        val started = ++generation
        reading = true
        loadingMore = false
        moreError = null
        onChange()
        try {
            do {
                stale = false
                val pages = fetchSpan(started) ?: return false
                if (!stale) land(pages)
            } while (stale)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, e) { "first page failed" }
            if (started != generation) return false
            stale = true
            if (rows.isEmpty()) {
                load = SectionLoad.ERROR
                error = T.messages.errorLoading(error = localizedErrorReason(e))
            }
        } finally {
            if (started == generation) reading = false
        }
        settled = true
        onChange()
        if (moreWanted) {
            moreWanted = false
            loadWanted()
        }
        return true
    }

    /** The pages up to [position] (at least the first), null when a newer read than [started] took over. */
    private suspend fun fetchSpan(started: Int): List<Read<T>>? {
        val span = position
        val reads = mutableListOf<Read<T>>()
        var covered = 0
        do {
            val read = readPage(covered)
            if (started != generation) return null
            reads += read
            covered += read.page.rowCount
        } while (read.page.rowCount > 0 && covered < minOf(span, read.page.totalCount))
        return reads
    }

    /** [pages], read from the start, are the list now. */
    private fun land(pages: List<Read<T>>) {
        rows = emptyList()
        repeats = 0
        pages.forEach(::append)
        load = SectionLoad.CONTENT
        error = null
        list()
    }

    /**
     * Loads page after page until the item at [index] is in; nothing after a failed page ([retry] asks again). Asked
     * for a further one meanwhile, it goes on to that.
     */
    suspend fun loadTo(index: Int) {
        if (index < items.size || moreError != null) return
        wanted = maxOf(wanted, index)
        loadWanted()
    }

    /** Loads the next page, and those after it up to the [wanted] item. */
    private suspend fun loadWanted() {
        do {
            val landed = loadMore()
        } while (landed && wanted >= items.size)
    }

    /**
     * Loads the next page, and the ones after it while a page brings only repeats (at most [REPEAT_PAGES] of those
     * before the list ends: a server can answer every page from the start); nothing while one loads, before the first
     * is in, or when none is left. True when a page landed.
     */
    suspend fun loadMore(): Boolean {
        if (load != SectionLoad.CONTENT) return false
        if (reading) {
            moreWanted = true
            return false
        }
        if (loadingMore || !hasMore) return false
        val started = generation
        loadingMore = true
        moreError = null
        onChange()
        val landed = try {
            if (stale) {
                land(fetchSpan(started) ?: return false)
                stale = false
            }
            var repeatPages = 0
            while (true) {
                val read = readPage(position)
                if (started != generation) return false
                val page = read.page
                val fresh = append(read)
                list()
                if (fresh > 0 || !hasMore) break
                // A page left out whole counts too while the list's count only guesses one more row: it may have no end.
                if ((page.items.isNotEmpty() || page.totalCount <= position + 1) && ++repeatPages == REPEAT_PAGES) {
                    total = items.size
                    break
                }
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, e) { "page at $position failed" }
            if (started != generation) return false
            moreError = T.messages.errorLoading(error = localizedErrorReason(e))
            false
        } finally {
            if (started == generation) loadingMore = false
        }
        onChange()
        return landed
    }

    /** Asks again for what failed: the next page after [moreError], else the first page after [error]. */
    suspend fun retry() {
        when {
            moreError != null -> loadWanted()
            load == SectionLoad.ERROR -> loadFirst()
        }
    }

    /** Whether a row, listed or [hidden], is one [matches] names. */
    fun holds(matches: (T) -> Boolean): Boolean = rows.any(matches)

    /** Takes out the rows [gone] names, listed or [hidden], which the server no longer has; true when there were some. */
    fun drop(gone: (T) -> Boolean): Boolean {
        val kept = rows.filterNot(gone)
        if (kept.size == rows.size) return false
        count -= rows.size - kept.size
        rows = kept
        list()
        onChange()
        return true
    }

    /** Swaps rows for newer ones of the same items. */
    fun update(change: (List<T>) -> List<T>) {
        rows = change(rows)
        list()
    }

    /** [hidden] names others now: the items without them. */
    fun refilter() {
        val before = items.size
        list()
        if (items.size != before) onChange()
    }

    private fun list() {
        listed = rows.filterNot(hidden)
        if (load == SectionLoad.CONTENT && listed.isEmpty() && !hasMore) load = SectionLoad.EMPTY
        if (load == SectionLoad.EMPTY && listed.isNotEmpty()) load = SectionLoad.CONTENT
    }

    /** Appends [read]'s new rows; how many there were. */
    private fun append(read: Read<T>): Int {
        val page = read.page
        val seen = rows.mapNotNullTo(HashSet(), key)
        val fresh = (read.land?.invoke(page.items) ?: page.items).filter { item -> key(item)?.let(seen::add) ?: true }
        repeats += page.rowCount - fresh.size
        rows = rows + fresh
        // An empty page ends the list whatever the count says.
        count = if (page.rowCount == 0) rows.size else maxOf(page.totalCount, position) - repeats
        return fresh.size
    }

    companion object {
        const val PAGE_SIZE = 200
        private const val REPEAT_PAGES = 3
        private const val TAG = "AppendPager"
    }
}

/** The user removes an item, or the server refused to: the rows without it, or with it again. */
internal fun AppendPager<MediaItem>.onRemoval(removed: RemovedItems, event: RemovalEvent) {
    removed.onRemoval(event)
    refilter()
}

/**
 * An item was deleted from its server, here or by another app: the rows go without it. True when there were some, or
 * a page is on its way that may hold it: the rows after them moved up on the server, so the list is to be read again
 * ([AppendPager.refresh]).
 */
internal fun AppendPager<MediaItem>.onDeletion(removed: RemovedItems, event: DeletionEvent): Boolean {
    if (event.isDownloadOnly) return false
    removed.onDeletion(event)
    return drop(event::isOrHolds) || reading || loadingMore
}

/** Follows the marks the app knows ([WatchStateStore]): those the server took go into the rows, then [onChanged]. */
internal suspend fun AppendPager<MediaItem>.followMarks(watchState: WatchStateStore, onChanged: () -> Unit) {
    watchState.changes.collect {
        update(watchState::settled)
        onChanged()
    }
}

/**
 * Follows the edits of [serverId]'s items: a listed one is fetched again ([fetch]) and swapped in where it stands, then
 * [onSwapped]; a failed fetch keeps what shows. It lands over [watchState]'s marks ([WatchStateStore.landing]).
 */
internal suspend fun AppendPager<MediaItem>.followEdits(
    edits: Flow<EditedItem>,
    serverId: ServerId,
    fetch: suspend (String) -> MediaItem?,
    watchState: WatchStateStore?,
    onSwapped: () -> Unit,
) {
    edits.collect { edit ->
        if (edit.serverId != serverId || items.none { it.id == edit.itemId }) return@collect
        val land = watchState?.landing()
        val fetched = try {
            fetch(edit.itemId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("AppendPager", e) { "refreshing ${edit.itemId} failed" }
            null
        } ?: return@collect
        update { rows ->
            rows.map { row ->
                if (row.id != edit.itemId) return@map row
                val merged = mergeFetchedMediaItem(fetched, serverId, row).copy(playlistItemId = row.playlistItemId)
                land?.one(merged) ?: merged
            }
        }
        onSwapped()
    }
}
