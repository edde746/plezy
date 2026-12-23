package com.edde746.plezy.presentation.detail

import com.edde746.plezy.backend.localizedErrorReason
import com.edde746.plezy.log.Log
import com.edde746.plezy.model.LibraryPage
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.model.mergeFetchedMediaItem
import com.edde746.plezy.presentation.metadata.EditedItem
import com.edde746.plezy.strings.T
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow

/**
 * A list loaded from its start a page at a time, each page appended: [fetch] gives the page from a start, at most
 * [PAGE_SIZE] items. First the first page ([loadFirst]), then the next while one is left ([loadMore]). A failed first
 * page is [SectionLoad.ERROR] with [error]; a failed later page keeps the loaded items and is [moreError] until
 * [loadMore] (or [retry]) asks for it again. A first-page load drops what an older load still brings. An item whose
 * [key] is already in (pages that overlap as rows come in ahead) is left out but still counts as a server position:
 * [loadMore] pages on past it until a new row lands, and [total] leaves it out. A null [key] never repeats. [onChange] comes as a load starts and as it ends. Main thread.
 */
internal class AppendPager<T>(
    private val key: (T) -> Any?,
    private val fetch: suspend (start: Int) -> LibraryPage<T>,
    private val onChange: () -> Unit,
) {
    /** The items so far; the owner may patch them (a row read again, a deleted one taken out). */
    var items: List<T> = emptyList()

    /** The rows the list will hold: the server's count without the repeats left out; the owner lowers it with a deleted item. */
    var total = 0
    var load = SectionLoad.LOADING
    var error: String? = null
        private set
    var loadingMore = false
        private set
    var moreError: String? = null
        private set

    /** The first page's load has ended once, loaded or failed. */
    var settled = false
        private set

    /** Bumped by every first-page load: what an older load brings is dropped. */
    var generation = 0
        private set

    /** The server positions the pages took up by rows already in. */
    private var repeats = 0

    /** Where the next page starts on the server. */
    private val position: Int get() = items.size + repeats

    val hasMore: Boolean get() = items.size < total

    /** Every page is in. */
    val complete: Boolean get() = load != SectionLoad.LOADING && !hasMore

    /**
     * Loads the first page, dropping the items first, or, [inPlace], as many pages as were loaded, swapped in for the
     * items once all are in (the list changed under what shows; a failure keeps what shows); false when a newer
     * first-page load took over meanwhile.
     */
    suspend fun loadFirst(inPlace: Boolean = false): Boolean {
        val started = ++generation
        val span = if (inPlace) position else 0
        if (!inPlace) {
            items = emptyList()
            total = 0
            load = SectionLoad.LOADING
        }
        error = null
        loadingMore = false
        moreError = null
        onChange()
        try {
            val pages = mutableListOf<LibraryPage<T>>()
            var read = 0
            do {
                val page = fetch(read)
                if (started != generation) return false
                pages += page
                read += page.items.size
            } while (page.items.isNotEmpty() && read < minOf(span, page.totalCount))
            items = emptyList()
            repeats = 0
            pages.forEach(::append)
            load = if (items.isEmpty()) SectionLoad.EMPTY else SectionLoad.CONTENT
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, e) { "first page failed" }
            if (started != generation) return false
            if (!inPlace || items.isEmpty()) {
                load = SectionLoad.ERROR
                error = T.messages.errorLoading(error = localizedErrorReason(e))
            }
        }
        settled = true
        onChange()
        return true
    }

    /**
     * Loads the next page, and the ones after it while a page brings only repeats (at most [REPEAT_PAGES] of those
     * before the list ends: a server can answer every page from the start); nothing while one loads, before the first
     * is in, or when none is left. True when a page landed.
     */
    suspend fun loadMore(): Boolean {
        if (loadingMore || load != SectionLoad.CONTENT || !hasMore) return false
        val started = generation
        loadingMore = true
        moreError = null
        onChange()
        val landed = try {
            var repeatPages = 0
            while (true) {
                val page = fetch(position)
                if (started != generation) return false
                if (append(page) > 0 || page.items.isEmpty() || !hasMore) break
                if (++repeatPages == REPEAT_PAGES) {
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
            moreError != null -> loadMore()
            load == SectionLoad.ERROR -> loadFirst()
        }
    }

    /** Takes the items [gone] names out of the list and its [total]; true when there were some. */
    fun drop(gone: (T) -> Boolean): Boolean {
        val kept = items.filterNot(gone)
        if (kept.size == items.size) return false
        total -= items.size - kept.size
        items = kept
        if (kept.isEmpty()) load = SectionLoad.EMPTY
        return true
    }

    /** Appends [page]'s new rows; how many there were. */
    private fun append(page: LibraryPage<T>): Int {
        val seen = items.mapNotNullTo(HashSet(), key)
        val fresh = page.items.filter { item -> key(item)?.let(seen::add) ?: true }
        repeats += page.items.size - fresh.size
        items = items + fresh
        // An empty page ends the list whatever the count says.
        total = if (page.items.isEmpty()) items.size else maxOf(page.totalCount, position) - repeats
        return fresh.size
    }

    companion object {
        const val PAGE_SIZE = 200
        private const val REPEAT_PAGES = 3
        private const val TAG = "AppendPager"
    }
}

/**
 * Follows the edits of [serverId]'s items: a listed one is fetched again ([fetch]) and swapped in where it stands, then
 * [onSwapped]; a failed fetch keeps what shows.
 */
internal suspend fun AppendPager<MediaItem>.followEdits(
    edits: Flow<EditedItem>,
    serverId: ServerId,
    fetch: suspend (String) -> MediaItem?,
    onSwapped: () -> Unit,
) {
    edits.collect { edit ->
        if (edit.serverId != serverId || items.none { it.id == edit.itemId }) return@collect
        val fetched = try {
            fetch(edit.itemId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("AppendPager", e) { "refreshing ${edit.itemId} failed" }
            null
        } ?: return@collect
        items = items.map {
            if (it.id == edit.itemId) mergeFetchedMediaItem(fetched, serverId, it).copy(playlistItemId = it.playlistItemId) else it
        }
        onSwapped()
    }
}
