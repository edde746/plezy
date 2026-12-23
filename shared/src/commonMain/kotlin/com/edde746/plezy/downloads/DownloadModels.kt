package com.edde746.plezy.downloads

import com.edde746.plezy.data.downloads.DownloadedMediaStatus
import com.edde746.plezy.format.formatByteSize
import com.edde746.plezy.format.formatPercent
import com.edde746.plezy.strings.T
import kotlin.math.ceil

/**
 * A download's live state as the manager reports it: every status change, every progress tick of the file being
 * fetched, and each supplementary step ([currentFile] `video`, `artwork`, `subtitles`).
 *
 * @param progress whole percent of the item, 0–100.
 * @param speed bytes per second, 0 while unknown.
 * @param thumbPath the artwork storage key once the item's artwork is stored.
 * @param downloadedAt epoch milliseconds the last file landed.
 * @param waitingForServer the transfer started, and waits (as queued) until its server answers again.
 */
data class DownloadProgress(
    val globalKey: String,
    val status: DownloadedMediaStatus,
    val progress: Int = 0,
    val downloadedBytes: Long = 0,
    val totalBytes: Long = 0,
    val speed: Double = 0.0,
    val errorMessage: String? = null,
    val currentFile: String? = null,
    val thumbPath: String? = null,
    val downloadedAt: Long? = null,
    val waitingForServer: Boolean = false,
) {
    /** [progress] as a fraction, 0–1. */
    val progressPercent: Double get() = progress / 100.0
    val hasArtworkPaths: Boolean get() = thumbPath != null

    /** [speed] as "512 B/s", "1.5 KB/s", "2.3 MB/s", in the current language's units and notation. */
    val speedFormatted: String
        get() = T.player.info.perSecond(formatByteSize(kotlin.math.round(speed).toLong(), keepZero = true))

    /** Whole minutes until [totalBytes] at the current [speed], rounded up; null while either is unknown. */
    // shortcut: a multi-part item's totalBytes ends at the part being fetched, so this reads low until its last part; count every part's size once the row stores them.
    private val minutesLeft: Int?
        get() = if (totalBytes > downloadedBytes && speed > 0) ceil((totalBytes - downloadedBytes) / speed / 60).toInt() else null

    /** A downloading row's line: "42% - 2.3 MB/s - 5 min left", in the current language's notation. */
    val progressLine: String
        get() = listOfNotNull(
            formatPercent(progressPercent, T.locale),
            speedFormatted,
            minutesLeft?.let { T.discover.minutesLeft(it.toString()) },
        ).joinToString(" - ")
}

/**
 * How far deleting [globalKey] (a single item, or a season, show, album or artist with its downloaded leaves) has got:
 * [currentItem] of [totalItems] leaves.
 */
data class DeletionProgress(
    val globalKey: String,
    val itemTitle: String,
    val currentItem: Int,
    val totalItems: Int,
    val currentOperation: String? = null,
) {
    val progressPercent: Double get() = if (totalItems > 0) currentItem.toDouble() / totalItems else 0.0

    val progressPercentInt: Int get() = kotlin.math.round(progressPercent * 100).toInt()
    val isComplete: Boolean get() = currentItem >= totalItems
}

/**
 * A container's status from its children's, in the Manage tree and on its detail screen alike: downloading over queued
 * over paused; then all completed is completed, some completed (or a partial child) partial, a failure among the rest
 * failed, and all cancelled cancelled. No children reads as queued.
 */
fun determineDownloadAggregateStatus(statuses: List<DownloadedMediaStatus>): DownloadedMediaStatus = when {
    statuses.isEmpty() -> DownloadedMediaStatus.QUEUED
    DownloadedMediaStatus.DOWNLOADING in statuses -> DownloadedMediaStatus.DOWNLOADING
    DownloadedMediaStatus.QUEUED in statuses -> DownloadedMediaStatus.QUEUED
    DownloadedMediaStatus.PAUSED in statuses -> DownloadedMediaStatus.PAUSED
    statuses.all { it == DownloadedMediaStatus.COMPLETED } -> DownloadedMediaStatus.COMPLETED
    DownloadedMediaStatus.COMPLETED in statuses || DownloadedMediaStatus.PARTIAL in statuses -> DownloadedMediaStatus.PARTIAL
    DownloadedMediaStatus.FAILED in statuses -> DownloadedMediaStatus.FAILED
    else -> DownloadedMediaStatus.CANCELLED
}
