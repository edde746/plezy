package com.edde746.plezy.downloads

import com.edde746.plezy.backend.localizedErrorReason
import com.edde746.plezy.log.Log
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.servers.WatchActions
import com.edde746.plezy.servers.WatchMarkOutcome
import com.edde746.plezy.servers.isChangedBy
import com.edde746.plezy.strings.T
import kotlinx.coroutines.CancellationException

/**
 * Marks every downloaded title of the collection folder [folder] watched or unwatched (only the titles that change, a
 * show's downloaded episodes); while their server can't be reached the marks queue for the next sync. The feedback to show.
 */
suspend fun setDownloadsFolderWatched(
    controller: DownloadsController,
    watchActions: WatchActions,
    folder: MediaItem,
    watched: Boolean,
): DownloadFeedback = try {
    val titles = controller.downloadedCollectionItems(folder.globalKey).filter { it.isChangedBy(watched) }
    val text = if (watchActions.setDownloadsWatched(titles, watched) == WatchMarkOutcome.QUEUED_OFFLINE) {
        if (watched) T.messages.markedAsWatchedOffline else T.messages.markedAsUnwatchedOffline
    } else {
        if (watched) T.messages.markedAsWatched else T.messages.markedAsUnwatched
    }
    DownloadFeedback(text, isError = false)
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Log.e("Downloads", e) { "Failed to mark downloads folder ${folder.globalKey}" }
    DownloadFeedback(T.messages.errorLoading(error = localizedErrorReason(e)), isError = true)
}

/** Deletes every downloaded title of [folder] (after the caller's confirmation); the feedback to show. */
suspend fun deleteDownloadsFolder(controller: DownloadsController, folder: MediaItem): DownloadFeedback = try {
    controller.deleteCollectionDownloads(folder.globalKey)
    DownloadFeedback(T.downloads.collectionDownloadsDeleted, isError = false)
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Log.e("Downloads", e) { "Failed to delete downloads folder ${folder.globalKey}" }
    DownloadFeedback(T.messages.errorLoading(error = localizedErrorReason(e)), isError = true)
}
