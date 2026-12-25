package com.edde746.plezy.presentation.libraries

import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.presentation.browse.PagedCards
import com.edde746.plezy.presentation.browse.placeholderKind
import com.edde746.plezy.presentation.browse.PlaceholderKind
import com.edde746.plezy.backend.localizedLoadErrorText
import com.edde746.plezy.format.formatDurationTextual
import com.edde746.plezy.image.Artwork
import com.edde746.plezy.image.ImageKind
import com.edde746.plezy.log.Log
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.EpisodePosterMode
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.formatContentRating
import com.edde746.plezy.model.formatEpisodeCode
import com.edde746.plezy.presentation.browse.CardOptions
import com.edde746.plezy.presentation.browse.LoadState
import com.edde746.plezy.presentation.browse.showsWatched
import com.edde746.plezy.presentation.ratings.formatRating
import com.edde746.plezy.servers.WatchStateStore
import com.edde746.plezy.strings.T
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** One row of the folder tree: a folder (or a show, a season, …) to expand, or an item to open. */
data class FolderRowUi(
    /** The item's global key. */
    val id: String,
    val depth: Int,
    val title: String,
    /** A plain folder: the chevron, the folder icon, and Play and Shuffle. */
    val folder: Boolean,
    val expandable: Boolean,
    val expanded: Boolean,
    /** Its children are loading: a spinner in place of the chevron. */
    val loading: Boolean,
    /** "S1 E4" for an episode, else the item's subtitle. */
    val subtitle: String?,
    /** "PG-13 · 2019 · 2h 10m · ★7.5". */
    val metadata: String?,
    val thumb: Artwork?,
    /** What the thumbnail shows without artwork. */
    val placeholder: PlaceholderKind,
    /** The thumbnail is 16:9 (an episode's under the episode-thumbnail setting). */
    val wide: Boolean,
    val watched: Boolean,
    /** An unwatched episode's thumbnail blurs (hide spoilers). */
    val blurred: Boolean,
)

data class FolderTreeUiState(val load: LoadState, val rows: List<FolderRowUi>, val error: String?)

/**
 * Browse by folders: the library's root folders, each expanding in place into its children, page by page as they
 * arrive. Expanded folders and their children are kept; a failed expansion drops its partial pages and says so in an
 * error snackbar ([LibraryTabContext.notifyError]).
 */
class FolderTree internal constructor(
    private val context: LibraryTabContext,
    private val scope: CoroutineScope,
    private val onChanged: () -> Unit,
) {
    private val library = context.library
    private var root: List<MediaItem> = emptyList()
    private val children = HashMap<String, List<MediaItem>>()
    private val expanded = LinkedHashSet<String>()
    private val loading = HashMap<String, Job>()
    /** The rows as made of their items: a mark makes those of the items it changed. */
    private val madeRows = PagedCards<MediaItem, FolderRowUi>()
    private var load = LoadState.LOADING
    private var error: String? = null

    /** Marks changed since the rows were made. */
    private var behind = false

    var state: FolderTreeUiState = FolderTreeUiState(LoadState.LOADING, emptyList(), null)
        private set

    /**
     * Loads the root listing (again); true once it landed. A first load shows its pages as they come, and none of them
     * when it fails; a later one keeps the listing shown until the new one is whole.
     */
    suspend fun loadRoot(): Boolean {
        val client = context.client()
        if (client == null) {
            load = LoadState.ERROR
            error = T.errors.noClientAvailable
            publish()
            return false
        }
        val first = root.isEmpty()
        val land = context.watchState?.landing()
        return try {
            val items = client.fetchLibraryFolders(library.id) { page ->
                if (!first) return@fetchLibraryFolders
                root = land?.invoke(page) ?: page
                if (load == LoadState.LOADING) load = LoadState.CONTENT
                publish()
            }
            root = land?.invoke(items) ?: items
            load = if (items.isEmpty()) LoadState.EMPTY else LoadState.CONTENT
            error = null
            publish()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, e) { "Folders of ${library.globalKey} failed" }
            if (first) {
                root = emptyList()
                load = LoadState.ERROR
                error = localizedLoadErrorText(e, T.libraries.content)
            }
            publish()
            false
        }
    }

    /** Expands or collapses the row [id]; expanding loads its children unless they are kept. */
    fun toggle(id: String) {
        val item = item(id) ?: return
        if (id in expanded) {
            expanded -= id
            publish()
            return
        }
        expanded += id
        if (id in children || id in loading) return publish()
        loadChildren(id, item)
    }

    /**
     * The item [itemId] of this library was deleted: the listing that held it is fetched again, the root's for a root
     * item, else its folder's (its kept children dropped first).
     */
    fun onDeleted(itemId: String) {
        if (root.any { it.id == itemId }) {
            scope.launch { loadRoot() }
            return
        }
        val folderId = children.entries.firstOrNull { (_, list) -> list.any { it.id == itemId } }?.key ?: return
        val folder = item(folderId) ?: return
        loading.remove(folderId)?.cancel()
        children -= folderId
        loadChildren(folderId, folder)
    }

    private fun loadChildren(id: String, item: MediaItem) {
        loading[id] = scope.launch {
            try {
                val client = checkNotNull(context.client()) { T.errors.noClientAvailable }
                val land = context.watchState?.landing()
                val list = client.fetchFolderChildren(item, library.id, library.title) { page ->
                    children[id] = land?.invoke(page) ?: page
                    publish()
                }
                children[id] = land?.invoke(list) ?: list
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, e) { "Children of $id failed" }
                children -= id
                expanded -= id
                context.notifyError(localizedLoadErrorText(e, item.displayTitle))
            } finally {
                // A load a newer one replaced (a deletion's refetch) leaves the newer one's entry.
                if (loading[id] === coroutineContext[Job]) loading -= id
                publish()
            }
        }
        publish()
    }

    /** Whether tapping [item] expands it rather than opening it. */
    fun isExpandable(item: MediaItem): Boolean {
        if (item.kind == MediaKind.FOLDER) return true
        if (library.backend == BackendKind.PLEX) return false
        if (item.kind == MediaKind.SHOW || item.kind == MediaKind.SEASON) return true
        return library.kind == MediaKind.ARTIST && (item.kind == MediaKind.ARTIST || item.kind == MediaKind.ALBUM)
    }

    /** Whether a plain folder offers Play and Shuffle: always on Plex, outside music libraries on Jellyfin and Emby. */
    val canPlayFolders: Boolean get() = library.backend == BackendKind.PLEX || library.kind != MediaKind.ARTIST

    fun item(id: String): MediaItem? = find(root, id)?.let(context::known)

    private fun find(items: List<MediaItem>, id: String): MediaItem? {
        for (item in items) {
            if (item.globalKey == id) return item
            children[item.globalKey]?.let { list -> find(list, id)?.let { return it } }
        }
        return null
    }

    fun close() {
        loading.values.forEach { it.cancel() }
        loading.clear()
        children.clear()
        expanded.clear()
        root = emptyList()
    }

    /** The card settings changed: the rows are made anew under them. */
    fun refreshRows() = publish()

    /**
     * The marks the app knows changed: those the server took go into the listings, and the rows follow, out of view (the
     * player over them) only once they show again ([onShown]).
     */
    fun onMarks(known: WatchStateStore, visible: Boolean) {
        root = known.settled(root)
        for (listing in children.entries) listing.setValue(known.settled(listing.value))
        if (visible) publish() else behind = true
    }

    fun onShown() {
        if (behind) publish()
    }

    private fun publish() {
        behind = false
        val listed = mutableListOf<MediaItem>()
        val depths = mutableListOf<Int>()
        fun add(items: List<MediaItem>, depth: Int) {
            for (item in items) {
                listed += context.known(item)
                depths += depth
                val id = item.globalKey
                if (id in expanded) children[id]?.let { add(it, depth + 1) }
            }
        }
        add(root, 0)
        val options = context.cardOptions()
        val client = context.client()
        val rows = madeRows.cards(listed, options to client) { _, item -> row(item, options, client) }.mapIndexed { index, row ->
            val open = row.id in expanded
            val busy = row.id in loading
            if (depths[index] == 0 && !open && !busy) row else row.copy(depth = depths[index], expanded = open, loading = busy)
        }
        state = FolderTreeUiState(load, rows, error)
        onChanged()
    }

    /** [item] as a closed root row, titled by its own title (a season "Season 1" under its show, not the show's name). */
    private fun row(item: MediaItem, options: CardOptions, client: MediaBackend?): FolderRowUi {
        val episode = item.kind == MediaKind.EPISODE
        val wide = episode && options.episodePosterMode == EpisodePosterMode.EPISODE_THUMBNAIL
        val thumb = if (episode && !wide) item.grandparentThumbPath ?: item.thumbPath else item.thumbPath
        val title = item.title?.trim()?.takeIf { it.isNotEmpty() } ?: item.displayTitle
        return FolderRowUi(
            id = item.globalKey,
            depth = 0,
            title = title,
            folder = item.kind == MediaKind.FOLDER,
            expandable = isExpandable(item),
            expanded = false,
            loading = false,
            subtitle = if (episode && item.parentIndex != null && item.index != null) {
                formatEpisodeCode(item.parentIndex, item.index)
            } else {
                item.displaySubtitle?.trim()?.takeIf { it.isNotEmpty() && it != title }
            },
            metadata = listOfNotNull(
                item.contentRating?.let(::formatContentRating),
                item.year?.toString(),
                item.durationMs?.let(::formatDurationTextual),
                item.rating?.let { "★${formatRating(it)}" },
            ).joinToString(" · ").ifEmpty { null },
            thumb = if (item.kind == MediaKind.FOLDER) null else Artwork.of(client, thumb, if (wide) ImageKind.THUMB else ImageKind.POSTER),
            placeholder = placeholderKind(item.kind),
            wide = wide,
            watched = item.showsWatched(options),
            blurred = options.hideSpoilers && wide && item.shouldHideSpoiler,
        )
    }

    private companion object {
        const val TAG = "FolderTree"
    }
}
