package com.edde746.plezy.presentation.downloads

import com.edde746.plezy.backend.FakeMediaBackend
import com.edde746.plezy.data.downloads.SyncRuleTarget
import com.edde746.plezy.data.testData
import com.edde746.plezy.downloads.ControllerHarness
import com.edde746.plezy.downloads.DownloadFeedback
import com.edde746.plezy.downloads.FakeBackgroundWorkProbe
import com.edde746.plezy.downloads.diagnostics
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.servers.MultiServerState
import com.edde746.plezy.servers.OfflineWatchSyncService
import com.edde746.plezy.servers.WatchStateNotifier
import com.edde746.plezy.servers.offlineWatchSync
import com.edde746.plezy.strings.T
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class SyncRulesStoreTest {
    private var harness: ControllerHarness? = null

    @AfterTest
    fun close() {
        harness?.close()
    }

    private fun TestScope.store(
        h: ControllerHarness,
        dialogs: DownloadDialogs = DownloadDialogs(),
        watchSync: OfflineWatchSyncService = offlineWatchSync(WatchStateNotifier()),
    ): SyncRulesStore {
        val settings = testData().deviceSettings
        val warning = BackgroundDownloadWarning(diagnostics(FakeBackgroundWorkProbe()), settings, {}, { true }, backgroundScope)
        return SyncRulesStore(
            controller = h.controller,
            actions = DownloadActions(h.controller, dialogs, warning, settings),
            dialogs = dialogs,
            watchSync = watchSync,
            servers = MutableStateFlow(MultiServerState()),
            offline = MutableStateFlow(false),
            activeServerName = { null },
            knownServerName = { null },
            parentScope = backgroundScope,
        )
    }

    @Test
    fun aScreenOpenedWithRulesListsThemInItsFirstState() = runTest {
        val h = ControllerHarness.create().also { harness = it }
        val rule = h.controller.createSyncRule(ServerId("srv"), "show", SyncRuleTarget.SHOW, 5)

        assertEquals(listOf(rule.globalKey), store(h).state.value.rules.map { it.globalKey })
    }

    @Test
    fun aDiscardConfirmedAfterAnotherProfileTookOverLeavesItsWatchChanges() = runTest {
        val h = ControllerHarness.create().also { harness = it }
        val queue = testData().offlineWatch
        val watchSync = offlineWatchSync(WatchStateNotifier(), queue = queue)
        val dialogs = DownloadDialogs()
        val store = store(h, dialogs, watchSync)
        watchSync.setActiveProfileId("profile-b")
        watchSync.queueMarkWatched(ServerId("srv"), "42")
        repeat(OfflineWatchSyncService.MAX_SYNC_ATTEMPTS) {
            val action = queue.pendingActions("profile-b").single()
            queue.recordFailedAttemptIfUnchanged(action.rowId, action.updatedAt, "refused")
        }
        watchSync.setActiveProfileId("profile-a")
        store.discardUnsynced()
        dialogs.dialog.first { it != null }

        watchSync.setActiveProfileId("profile-b")
        dialogs.confirm()
        store.state.first { it.message != null }

        assertEquals(1, queue.pendingActions("profile-b").size)
    }

    @Test
    fun switchingARuleOffWhileTheRulesRunSaysToTryAgainLater() = runTest {
        val h = ControllerHarness.create().also { harness = it }
        val running = CompletableDeferred<Unit>()
        suspend fun hold(): Nothing {
            running.complete(Unit)
            awaitCancellation()
        }
        h.servers.register(
            FakeMediaBackend("srv").apply {
                items = { hold() }
                children = { hold() }
                playableDescendants = { hold() }
            },
        )
        val rule = h.controller.createSyncRule(ServerId("srv"), "show", SyncRuleTarget.SHOW, 5)
        val store = store(h)
        backgroundScope.launch { h.controller.executeSyncRules(force = true) }
        running.await()

        store.setEnabled(rule.globalKey, enabled = false)

        assertEquals(DownloadFeedback(T.downloads.syncRuleCleanupBusy, isError = true), store.state.first { it.message != null }.message)
    }
}
