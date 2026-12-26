package com.edde746.plezy.presentation.downloads

import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.data.downloads.DownloadedMediaStatus
import com.edde746.plezy.downloads.BackgroundWorkStatus
import com.edde746.plezy.downloads.DownloadFeedback
import com.edde746.plezy.downloads.DownloadsController
import com.edde746.plezy.downloads.deleteDownloadsFolder
import com.edde746.plezy.downloads.setDownloadsFolderWatched
import com.edde746.plezy.model.MediaFilterValue
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.parseGlobalKey
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.presentation.browse.CardOptions
import com.edde746.plezy.presentation.browse.MediaCardUi
import com.edde746.plezy.servers.childScope
import com.edde746.plezy.servers.WatchActions
import com.edde746.plezy.settings.LibraryPrefs
import com.edde746.plezy.strings.T
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

/** A row of the Music tab's albums grouping: an album's header, or one of its tracks (in disc and track order). */
sealed interface MusicRow {
    data class Album(val album: MediaItem, val artworkPath: String?) : MusicRow

    /** [tracks] is the album's downloaded tracks, which a press plays from [index]. */
    data class Track(val tracks: List<MediaItem>, val index: Int) : MusicRow {
        val item: MediaItem get() = tracks[index]
        val isFirst: Boolean get() = index == 0
        val isLast: Boolean get() = index == tracks.lastIndex
    }
}

/** What a content tab shows. */
sealed interface DownloadsContent {
    /** A grid of cards: shows, seasons, episodes ([episodes]: the episode grid's cell), movies, or folders. */
    data class Grid(val items: List<MediaItem>, val episodes: Boolean = false) : DownloadsContent

    /** The library grouping's sections of cards. */
    data class Sections(val sections: List<DownloadsLibrarySection>) : DownloadsContent

    /** The Music tab's albums with their tracks. */
    data class Albums(val rows: List<MusicRow>) : DownloadsContent

    /** The Music tab's flat track list, without track numbers (they're album-relative). */
    data class Tracks(val tracks: List<MediaItem>) : DownloadsContent

    /**
     * Nothing to show: with filters on, "no items match" and a Reset filters action ([filtered]); otherwise "no
     * downloads" and its description.
     */
    data class Empty(val filtered: Boolean) : DownloadsContent {
        val title: String get() = if (filtered) T.libraries.noItemsMatchFilters else T.downloads.noDownloads
        val description: String? get() = if (filtered) null else T.downloads.noDownloadsDescription
        val actionLabel: String? get() = if (filtered) T.libraries.resetFilters else null
    }
}

/** A content tab: its options and what it shows. */
data class DownloadsTabState(val tab: DownloadsTab, val options: DownloadsOptionsState, val content: DownloadsContent)

/**
 * The Downloads screen.
 *
 * @param tree the Manage tab's flattened tree (empty: `noDownloadsTree`); built while Manage is selected.
 * @param tab the selected content tab's state; null on Manage.
 * @param retryFailed whether the app bar offers "Retry failed" (the profile owns a failed download).
 * @param banner the background-restriction banner, while something downloads and the verdict isn't healthy.
 * @param libraryFilterValues the Library filter's choices: each library holding downloads ([libraryFilterValues]).
 * @param message feedback to show once ([DownloadsStore.messageShown]).
 */
data class DownloadsUiState(
    val selected: DownloadsTab = DownloadsTab.MANAGE,
    val tree: List<DownloadTreeRow> = emptyList(),
    val tab: DownloadsTabState? = null,
    val retryFailed: Boolean = false,
    val banner: BackgroundWarningBanner? = null,
    val libraryFilterValues: List<MediaFilterValue> = emptyList(),
    val message: DownloadFeedback? = null,
) {
    val title: String get() = T.downloads.title
    val emptyTree: String get() = T.downloads.noDownloadsTree
    val retryFailedLabel: String get() = T.downloads.retryFailed
    val syncRulesLabel: String get() = T.downloads.activeSyncRules
    val optionsLabel: String get() = T.downloads.options
}

/**
 * The Downloads screen's store: four tabs (Manage, TV Shows, Movies, Music), the Manage tree with its per-row actions,
 * the content tabs' groupings, filters and sorts ([options]), collection folders and library sections, Retry failed,
 * the background-restriction banner, and the empty states.
 *
 * Deleting asks first ([dialogs]) and shows progress when slow ([deletion]); resuming and retrying need the item's
 * server ([clientFor], null while it isn't reachable). Episode cards follow the card settings ([cardOptions]: episode
 * poster mode, episode numbers), as the library's do.
 *
 * Its [state] is the downloads' whenever a screen reads it: one opened after downloads changed lists them in its first
 * frame. While none collects it, the downloads' changes build nothing.
 *
 * Main thread only; [release] when the screen goes.
 */
class DownloadsStore(
    private val controller: DownloadsController,
    private val prefs: LibraryPrefs,
    /** The profile whose screen this is: the tabs' choices are its own ([DownloadsTabOptions]). */
    profileId: String?,
    private val warning: BackgroundDownloadWarning,
    private val diagnostics: StateFlow<BackgroundWorkStatus>,
    private val watchActions: WatchActions,
    private val offline: StateFlow<Boolean>,
    private val clientFor: (serverId: String) -> MediaBackend?,
    private val serverNameOf: (serverId: String) -> String?,
    private val cardOptions: () -> CardOptions,
    val dialogs: DownloadDialogs,
    val deletion: SmartDeletion,
    parentScope: CoroutineScope,
) {
    private val scope = parentScope.childScope()

    /** The content tabs' options. */
    val options: Map<DownloadsTab, DownloadsTabOptions> =
        DownloadsTab.entries.filter { it.sectionId != null }.associateWith { DownloadsTabOptions(it, prefs, profileId, scope) }

    private var selected = DownloadsTab.MANAGE
    private var expanded = emptySet<String>()
    private var message: DownloadFeedback? = null

    /** The [DownloadsController.changes] the state was built at. */
    private var published = 0L

    private val mutableState = MutableStateFlow(DownloadsUiState())
    private val built = mutableState.asStateFlow()
    val state: StateFlow<DownloadsUiState>
        get() {
            if (controller.changes.value != published) publish()
            return built
        }

    init {
        publish()
        scope.launch {
            val stored = prefs.tab(SECTION_ID)
            val tab = stored?.let { name -> DownloadsTab.entries.firstOrNull { it.name == name } }
            if (tab != null && tab != selected) {
                selected = tab
                publish()
            }
        }
        scope.launch {
            mutableState.subscriptionCount.map { it > 0 }.distinctUntilChanged().collectLatest { collected ->
                if (collected) combine(controller.changes, diagnostics) { _, _ -> }.collect { publish() }
            }
        }
        scope.launch {
            merge(*options.values.map { it.state }.toTypedArray()).collect { publish() }
        }
    }

    /** The stored sorts, filters and groupings may have changed under the screen (a settings import). */
    fun readOptionsAgain() = options.values.forEach { it.readAgain() }

    fun select(tab: DownloadsTab) {
        selected = tab
        publish()
        scope.launch { prefs.setTab(SECTION_ID, tab.name) }
    }

    /** Opens or closes a container row of the tree. */
    fun toggle(key: String) {
        expanded = if (key in expanded) expanded - key else expanded + key
        publish()
    }

    /**
     * Runs [action] on the row [shown], as the downloads stand now (a menu keeps the row it opened on, and a question
     * waits for its answer); nothing when it is gone, or no longer offers [action] (Cancel would delete a download that
     * finished meanwhile). Deleting asks first, and a yes counts whatever became of the row.
     */
    fun perform(shown: DownloadTreeNode, action: DownloadRowAction) {
        scope.launch { controller.asOneProfile { performed(shown, action) } }
    }

    private suspend fun performed(shown: DownloadTreeNode, action: DownloadRowAction) {
        var node = currentRow(shown.key) ?: return
        if (action.confirms) {
            val confirmed = confirmDeletion(controller, dialogs, node.title, ruleKeyOf(node)) ?: return
            node = currentRow(shown.key) ?: return
            confirmed.ruleKey?.let { controller.deleteSyncRule(it) }
        } else if (action !in downloadRowActions(node)) {
            return
        }
        when (action) {
            DownloadRowAction.PAUSE -> controller.pauseDownload(node.key)
            DownloadRowAction.RESUME -> if (!resume(node.key)) showUnreachable(1)
            DownloadRowAction.CANCEL -> try {
                controller.cancelDownload(node.key)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                show(deletionFailed(node.key, e))
            }
            DownloadRowAction.RETRY -> clientOf(node.key)?.let { controller.retryDownload(node.key, it) } ?: showUnreachable(1)
            DownloadRowAction.DELETE -> deletion.deleteWithProgress(node.key)?.let(::show)
            DownloadRowAction.PAUSE_ALL -> node.leafKeys { it.status == DownloadedMediaStatus.DOWNLOADING || it.status == DownloadedMediaStatus.QUEUED }
                .forEach { controller.pauseDownload(it) }
            DownloadRowAction.RESUME_ALL -> showUnreachable(node.leafKeys { it.status == DownloadedMediaStatus.PAUSED }.count { !resume(it) })
            DownloadRowAction.RETRY_ALL -> showUnreachable(controller.retryDownloads(node.leafKeys { it.canRetry }, ::clientOf).unreachable)
            // Through the container's own key, so the whole show, season or album goes in one pass.
            DownloadRowAction.DELETE_ALL -> {
                val keys = resolveDownloadContainerGlobalKey(node, controller.metadata)?.let(::listOf) ?: node.leafKeys()
                keys.forEach { key -> deletion.deleteWithProgress(key)?.let(::show) }
            }
        }
    }

    /** The app bar's Retry failed: every failed download of the profile. */
    fun retryFailed() {
        scope.launch { showUnreachable(controller.retryDownloads(controller.failedDownloadKeys, ::clientOf).unreachable) }
    }

    /** The banner's action. */
    fun showBackgroundDetails() = warning.showDetails()

    /** A collection folder's menu entry. */
    fun performFolder(folder: MediaItem, entry: DownloadMenuEntry) {
        scope.launch { controller.asOneProfile { folderPerformed(folder, entry) }?.let(::show) }
    }

    private suspend fun folderPerformed(folder: MediaItem, entry: DownloadMenuEntry): DownloadFeedback? = when (entry) {
        DownloadMenuEntry.MARK_WATCHED, DownloadMenuEntry.MARK_UNWATCHED ->
            setDownloadsFolderWatched(controller, watchActions, folder, entry == DownloadMenuEntry.MARK_WATCHED, offline.value)
        DownloadMenuEntry.DELETE_FOLDER_DOWNLOADS -> dialogs.confirm(
            DownloadDialog.Confirm(
                T.downloads.deleteCollectionDownloads,
                T.downloads.deleteCollectionDownloadsConfirm(title = folder.displayTitle),
                T.common.delete,
                destructive = true,
            ),
        )?.let { deleteDownloadsFolder(controller, folder) }
        else -> null
    }

    /** The downloaded titles of a collection folder, for its screen. */
    fun folderItems(folder: MediaItem): List<MediaItem> = controller.downloadedCollectionItems(folder.globalKey)

    /** [item] as its card ([downloadCard]): its stored artwork and caption as the library has them, a folder's title count. */
    fun card(item: MediaItem): MediaCardUi {
        val options = cardOptions()
        val stored = ServerId.tryParse(item.serverId)?.let { controller.getArtworkLocalPath(it, item.posterThumb(options.episodePosterMode)) }
        return downloadCard(item, stored ?: controller.getArtworkPath(item.globalKey), options, folderCount = if (item.isDownloadsFolder) folderItems(item).size else null)
    }

    fun messageShown() {
        message = null
        publish()
    }

    fun release() = scope.cancel()

    /** False when the download's server has no client, so nothing was resumed. */
    private suspend fun resume(globalKey: String): Boolean {
        val client = clientOf(globalKey) ?: return false
        controller.resumeDownload(globalKey, client)
        return true
    }

    /** Says that [count] downloads did not start because their server could not be reached; nothing when none. */
    private fun showUnreachable(count: Int) {
        if (count == 0) return
        val text = if (count == 1) T.messages.errorLoading(error = T.errors.reasonUnreachable) else T.downloads.serverUnreachableCount(n = count)
        show(DownloadFeedback(text, isError = true))
    }

    private fun clientOf(globalKey: String): MediaBackend? = clientFor(parseGlobalKey(globalKey)?.first?.value ?: globalKey)

    private fun currentRow(key: String): DownloadTreeNode? = buildDownloadTree(controller.downloads, controller.metadata).find(key)

    /** The key a sync rule of the container row [node] would have; null for a download's row. */
    private fun ruleKeyOf(node: DownloadTreeNode): String? =
        resolveDownloadContainerGlobalKey(node, controller.metadata)?.let(::parseGlobalKey)?.let { (serverId, id) -> controller.syncRuleKeyFor(serverId, id) }

    private fun show(feedback: DownloadFeedback) {
        message = feedback
        publish()
    }

    /** Builds the selected tab only: a running download's every tick publishes. */
    private fun publish() {
        published = controller.changes.value
        val downloads = controller.downloads
        val pending = downloads.values.any { it.status == DownloadedMediaStatus.DOWNLOADING || it.status == DownloadedMediaStatus.QUEUED }
        val tabOptions = options[selected]
        mutableState.value = DownloadsUiState(
            selected = selected,
            tree = if (tabOptions == null) flattenDownloadTree(buildDownloadTree(downloads, controller.metadata), expanded) else emptyList(),
            tab = tabOptions?.let { DownloadsTabState(selected, it.state.value, content(selected, it)) },
            retryFailed = controller.hasFailedDownloads,
            banner = warning.banner(diagnostics.value, pending),
            libraryFilterValues = libraryFilterValues(controller.downloadedLibraries) { serverNameOf(it) ?: it },
            message = message,
        )
    }

    private fun content(tab: DownloadsTab, tabOptions: DownloadsTabOptions): DownloadsContent {
        val grouping = tabOptions.state.value.grouping
        val filtered = tabOptions.state.value.hasActiveFilters
        fun applied(items: List<MediaItem>) = tabOptions.apply(items, controller::downloadSortExtras)
        fun orEmpty(content: DownloadsContent, isEmpty: Boolean) = if (isEmpty) DownloadsContent.Empty(filtered) else content

        if (tab == DownloadsTab.MUSIC) {
            return when (grouping) {
                DownloadsGrouping.TRACKS -> applied(controller.downloadedTracks).let { orEmpty(DownloadsContent.Tracks(it), it.isEmpty()) }
                DownloadsGrouping.LIBRARY -> bucketDownloadsByLibrary(applied(controller.downloadedAlbums), serverNameOf).let { orEmpty(DownloadsContent.Sections(it), it.isEmpty()) }
                else -> {
                    val albums = applied(controller.downloadedAlbums)
                    val rows = buildList {
                        for (album in albums) {
                            val tracks = controller.getDownloadedTracksForAlbum(album.globalKey)
                            if (tracks.isEmpty()) continue
                            add(MusicRow.Album(album, ServerId.tryParse(album.serverId)?.let { controller.getArtworkLocalPath(it, album.thumbPath) }))
                            tracks.indices.forEach { add(MusicRow.Track(tracks, it)) }
                        }
                    }
                    orEmpty(DownloadsContent.Albums(rows), rows.isEmpty())
                }
            }
        }

        val raw = when {
            tab == DownloadsTab.MOVIES -> controller.downloadedMovies
            grouping == DownloadsGrouping.SEASONS -> controller.downloadedSeasons
            grouping == DownloadsGrouping.EPISODES -> controller.downloadedEpisodes
            else -> controller.downloadedShows
        }
        val items = applied(raw)
        return when (grouping) {
            DownloadsGrouping.LIBRARY -> bucketDownloadsByLibrary(items, serverNameOf).let { orEmpty(DownloadsContent.Sections(it), it.isEmpty()) }
            DownloadsGrouping.COLLECTIONS -> tabOptions.sortFolders(items, controller.groupDownloadsByCollection(items))
                .let { orEmpty(DownloadsContent.Grid(it), it.isEmpty()) }
            else -> orEmpty(DownloadsContent.Grid(items, episodes = grouping == DownloadsGrouping.EPISODES), items.isEmpty())
        }
    }

    private companion object {
        const val SECTION_ID = "downloads"
    }
}

/** Whether [item] is a Downloads collection folder (its press opens the folder's downloads). */
val MediaItem.isDownloadsFolder: Boolean get() = kind == MediaKind.COLLECTION
