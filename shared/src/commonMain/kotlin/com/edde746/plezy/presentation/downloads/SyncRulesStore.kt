package com.edde746.plezy.presentation.downloads

import com.edde746.plezy.data.downloads.SyncRule
import com.edde746.plezy.data.downloads.SyncRuleFilter
import com.edde746.plezy.data.downloads.SyncRuleTarget
import com.edde746.plezy.downloads.DownloadFeedback
import com.edde746.plezy.downloads.DownloadsController
import com.edde746.plezy.backend.localizedErrorReason
import com.edde746.plezy.log.Log
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.model.buildGlobalKey
import com.edde746.plezy.presentation.browse.playlistType
import com.edde746.plezy.servers.childScope
import com.edde746.plezy.servers.MultiServerState
import com.edde746.plezy.servers.OfflineWatchSyncService
import com.edde746.plezy.strings.T
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** A rule's symbol: a show or season, a collection, a video playlist, a music playlist. */
enum class SyncRuleIcon { SHOW, COLLECTION, PLAYLIST, MUSIC_PLAYLIST }

/**
 * One rule of the Sync rules screen. [title] is its item's (the rating key until known); [subtitle] what it keeps;
 * [serverLine] its server and that server's status for the active profile, or why the rule's last run failed.
 */
data class SyncRuleRow(
    val globalKey: String,
    val icon: SyncRuleIcon,
    val title: String,
    val subtitle: String,
    val serverLine: String,
    val enabled: Boolean,
    val isListRule: Boolean,
)

/** [unsyncedWatchChanges]: the profile's watch changes the server kept refusing, offered for retry or discard. */
data class SyncRulesUiState(
    val rules: List<SyncRuleRow> = emptyList(),
    val unsyncedWatchChanges: Int = 0,
    val message: DownloadFeedback? = null,
) {
    val title: String get() = T.downloads.activeSyncRules
    val empty: String get() = T.downloads.noSyncRules
    val removeLabel: String get() = T.downloads.removeSyncRule
    val unsyncedTitle: String get() = T.downloads.unsyncedWatchChanges(n = unsyncedWatchChanges)
    val unsyncedDescription: String get() = T.downloads.unsyncedWatchChangesDescription(n = unsyncedWatchChanges)
    val retryLabel: String get() = T.common.retry
    val discardLabel: String get() = T.downloads.discardUnsyncedWatchChanges
}

/**
 * The Sync rules screen: the active profile's rules with their server's status or their last failure, the enabled
 * switch ([setEnabled]), the edit on a press ([edit]: a list rule's filter, a show's or season's episode count, 0
 * offering removal) and the removal ([remove], asking first; a list rule may also delete the downloads only it holds).
 * Below them, the watch changes the server kept refusing ([OfflineWatchSyncService.unsyncedCount]), with
 * [retryUnsynced] and [discardUnsynced] (asking first).
 *
 * @param servers the servers' state: which the profile reaches, which it should have, which are online, which refuse
 *   it.
 * @param offline the app has no server connection.
 * @param activeServerName a connected server's name, null when not connected.
 * @param knownServerName a server's name from the saved connections, null when unknown.
 *
 * Main thread only; [release] when the screen goes.
 */
class SyncRulesStore(
    private val controller: DownloadsController,
    private val actions: DownloadActions,
    private val dialogs: DownloadDialogs,
    private val watchSync: OfflineWatchSyncService,
    private val servers: StateFlow<MultiServerState>,
    private val offline: StateFlow<Boolean>,
    private val activeServerName: (ServerId) -> String?,
    private val knownServerName: (String) -> String?,
    parentScope: CoroutineScope,
) {
    private val scope = parentScope.childScope()
    private var message: DownloadFeedback? = null
    private val mutableState = MutableStateFlow(SyncRulesUiState())
    val state: StateFlow<SyncRulesUiState> = mutableState.asStateFlow()

    init {
        publish()
        scope.launch {
            combine(controller.changes, servers, offline, controller.syncRuleFailures, watchSync.unsyncedCount) { _, _, _, _, _ -> }
                .collect { publish() }
        }
    }

    fun setEnabled(globalKey: String, enabled: Boolean) = run { actions.setSyncRuleEnabled(globalKey, enabled) }

    fun edit(globalKey: String) = run { actions.manageSyncRule(globalKey, titleOf(globalKey)) }

    fun remove(globalKey: String) = run { actions.confirmAndRemoveSyncRule(globalKey, titleOf(globalKey)) }

    fun retryUnsynced() = run {
        val reason = watchSync.retryUnsynced()
        if (reason == null) {
            DownloadFeedback(T.downloads.unsyncedWatchChangesSynced, isError = false)
        } else {
            DownloadFeedback(T.downloads.unsyncedWatchChangesFailed(reason = reason), isError = true)
        }
    }

    fun discardUnsynced() = run {
        val profileId = watchSync.activeProfileId ?: return@run null
        val confirmed = dialogs.confirm(
            DownloadDialog.Confirm(
                title = T.downloads.discardUnsyncedWatchChangesTitle,
                message = T.downloads.discardUnsyncedWatchChangesConfirm,
                confirmLabel = T.downloads.discardUnsyncedWatchChanges,
                destructive = true,
            ),
        )
        if (confirmed == null) return@run null
        watchSync.discardUnsynced(profileId)
        DownloadFeedback(T.downloads.unsyncedWatchChangesDiscarded, isError = false)
    }

    fun messageShown() {
        message = null
        publish()
    }

    fun release() = scope.cancel()

    private fun run(block: suspend () -> DownloadFeedback?) {
        scope.launch {
            val feedback = try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, e) { "Sync rule change failed" }
                DownloadFeedback(T.messages.errorLoading(error = localizedErrorReason(e)), isError = true)
            }
            if (feedback != null) {
                message = feedback
                publish()
            }
        }
    }

    private fun ruleMetadata(rule: SyncRule) =
        controller.metadata[rule.globalKey] ?: ServerId.tryParse(rule.serverId)?.let { controller.metadata[buildGlobalKey(it, rule.ratingKey)] }

    private fun titleOf(globalKey: String): String {
        val rule = controller.getSyncRule(globalKey) ?: return globalKey
        return ruleMetadata(rule)?.title ?: rule.ratingKey
    }

    private fun publish() {
        val state = servers.value
        val failures = controller.syncRuleFailures.value
        mutableState.value = SyncRulesUiState(controller.syncRules.values.map { row(it, state, failures[it.globalKey]) }, watchSync.unsyncedCount.value, message)
    }

    private fun row(rule: SyncRule, state: MultiServerState, failure: Exception?): SyncRuleRow {
        val meta = ruleMetadata(rule)
        val serverId = ServerId.tryParse(rule.serverId)
        val name = serverId?.let(activeServerName)?.takeIf { it.isNotEmpty() }
            ?: meta?.serverName?.takeIf { it.isNotEmpty() }
            ?: knownServerName(rule.serverId)?.takeIf { it.isNotEmpty() }
        val status = if (name == null) T.downloads.syncRuleUnknownServer else syncRuleServerStatus(serverId, state, offline.value, failure)
        return SyncRuleRow(
            globalKey = rule.globalKey,
            icon = syncRuleIcon(rule.target, meta),
            title = meta?.title ?: rule.ratingKey,
            subtitle = when {
                !rule.isListRule -> rule.keepLabel
                rule.downloadFilter == SyncRuleFilter.ALL -> T.downloads.syncAllItems
                else -> T.downloads.syncUnwatchedItems
            },
            serverLine = T.downloads.syncRuleServerContext(server = name ?: rule.serverId, status = status),
            enabled = rule.enabled,
            isListRule = rule.isListRule,
        )
    }

    private companion object {
        const val TAG = "SyncRules"
    }
}

/**
 * The status of a rule's [serverId] for the active profile: sign-in required or access denied as the server last
 * answered; available when online, or the rule's last [failure] there; offline while the app has no server connection
 * or when the server is one of the profile's that it can't reach; not available for the profile only when the app is
 * online and the profile doesn't have that server.
 */
internal fun syncRuleServerStatus(serverId: ServerId?, state: MultiServerState, offline: Boolean, failure: Exception? = null): String = when {
    serverId in state.authErrorServerIds -> T.downloads.syncRuleSignInRequired
    state.accessDeniedServers.any { it.serverId == serverId } -> T.downloads.syncRuleAccessDenied
    serverId in state.onlineServerIds -> failure?.let { T.downloads.syncRuleFailed(reason = localizedErrorReason(it)) } ?: T.downloads.syncRuleAvailable
    offline || serverId in state.serverIds || serverId in state.expectedServerIds -> T.downloads.syncRuleOffline
    else -> T.downloads.syncRuleNotAvailableForProfile
}

/** A rule's symbol: its target's kind, a playlist's by its items (a playlist not loaded yet as a video one). */
internal fun syncRuleIcon(target: SyncRuleTarget, item: MediaItem?): SyncRuleIcon = when (target) {
    SyncRuleTarget.PLAYLIST -> if (item?.playlistType() == "audio") SyncRuleIcon.MUSIC_PLAYLIST else SyncRuleIcon.PLAYLIST
    SyncRuleTarget.COLLECTION -> SyncRuleIcon.COLLECTION
    SyncRuleTarget.SHOW, SyncRuleTarget.SEASON -> SyncRuleIcon.SHOW
}
