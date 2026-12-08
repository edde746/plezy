package com.edde746.plezy.app

import com.edde746.plezy.data.downloads.SyncRuleFilter
import com.edde746.plezy.data.downloads.SyncRuleTarget
import com.edde746.plezy.log.Log
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.servers.OfflineWatchQueue
import com.edde746.plezy.servers.OfflineWatchSyncService
import kotlin.coroutines.cancellation.CancellationException

/**
 * Puts Sync rules' failure states on [server] (the first `--dev-server`) for the active profile, through the product's
 * own paths, with ids the server doesn't have, so it answers 404 as it would for deleted items:
 * - [unsyncedWatch] watched marks ([DevLaunch.unsyncedWatch]), queued as a mark made offline is and given every attempt
 *   through [queue] as refused replays leave them; a push then reads the count Sync rules shows.
 * - with [failingRule] ([DevLaunch.failingSyncRule]), a sync rule for a missing playlist titled "Missing playlist", run
 *   once, which records its failure.
 *
 * Nothing on the server changes: every request for these ids is refused.
 *
 * @throws IllegalStateException when this device has no downloads (Apple TV) and a rule was asked for: the launch fails.
 */
@Throws(CancellationException::class, IllegalStateException::class)
suspend fun AppSession.seedDevSyncFailures(server: DevServerSession, queue: OfflineWatchQueue, unsyncedWatch: Int, failingRule: Boolean) {
    val serverId = server.connection.serverId
    val sync = servers.offlineWatchSync
    repeat(unsyncedWatch) { index ->
        val queued = sync.queueMarkWatched(serverId, missingId(index))
        repeat(OfflineWatchSyncService.MAX_SYNC_ATTEMPTS) { queue.recordFailedAttemptIfUnchanged(queued.rowId, queued.revision, "development refusal") }
    }
    if (unsyncedWatch > 0) {
        sync.syncPendingItems()
        Log.i(TAG) { "Queued $unsyncedWatch refused watched mark(s) for ${server.connection.serverName}" }
    }
    if (!failingRule) return
    val controller = checkNotNull(downloads) { "--dev-failing-sync-rule: this device has no downloads" }.controller
    controller.ensureInitialized()
    val playlist = missingId(MISSING_PLAYLIST)
    val title = MediaItem(id = playlist, backend = server.connection.kind, kind = MediaKind.PLAYLIST, title = "Missing playlist", serverId = serverId.value)
    val rule = controller.createSyncRule(serverId, playlist, SyncRuleTarget.PLAYLIST, 0, downloadFilter = SyncRuleFilter.ALL, targetMetadata = title)
    controller.executeSyncRuleFor(rule.globalKey)
    Log.i(TAG) { "Made and ran the sync rule ${rule.globalKey} for a missing playlist" }
}

/** A Jellyfin-shaped item id (32 hex digits) no server has. */
private fun missingId(index: Int): String = (MISSING_ID_BASE + index).toString(16).padStart(32, '0')

private const val MISSING_ID_BASE = 0xdead0000L
private const val MISSING_PLAYLIST = 0xffff
private const val TAG = "DevSyncFailures"
