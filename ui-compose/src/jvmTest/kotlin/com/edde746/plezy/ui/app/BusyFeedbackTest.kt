package com.edde746.plezy.ui.app

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.edde746.plezy.app.AppSession
import com.edde746.plezy.jellyfin.JellyfinConnection
import com.edde746.plezy.presentation.downloads.FolderPicker
import com.edde746.plezy.presentation.downloads.PickedFolder
import com.edde746.plezy.presentation.downloads.StorageVolumeChoice
import com.edde746.plezy.presentation.navigation.TopLevelDestination
import com.edde746.plezy.profiles.ProfileConnection
import com.edde746.plezy.profiles.stored
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.NoFolderPicker
import com.edde746.plezy.ui.appSession
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread
import kotlin.test.Test

/**
 * Work the user started shows at once while it runs: a profile switch covers the app with "Switching profile…" from
 * any screen, under the phone's bar and beside the rail alike, and the download location's button spins while its
 * folder is picked.
 */
@OptIn(ExperimentalTestApi::class)
class BusyFeedbackTest {
    @Test
    fun underTheBarASwitchStartedOnSettingsShowsSwitching() = runComposeUiTest { session(400.dp, 860.dp) { app, placed -> switchesFromSettings(app, placed) } }

    @Test
    fun besideTheRailASwitchStartedOnSettingsShowsSwitching() = runComposeUiTest { session(1280.dp, 720.dp) { app, placed -> switchesFromSettings(app, placed) } }

    @Test
    fun selectingADownloadFolderSpinsItsButtonUntilTheFolderIsPicked() {
        val picked = CompletableDeferred<PickedFolder?>()
        val picker = object : FolderPicker {
            override val available = true

            override suspend fun pick(title: String): PickedFolder? = picked.await()

            override fun volumes(): List<StorageVolumeChoice> = emptyList()
        }
        runComposeUiTest {
            session(1280.dp, 720.dp, picker) { app, _ ->
                runOnUiThread { app.shell.select(TopLevelDestination.SETTINGS) }
                runOnUiThread { app.downloadLocation!!.openDialog() }
                val spinning = hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)
                val select = hasClickAction() and hasText(T.settings.selectFolder)
                waitUntil(timeoutMillis = 10_000) { onAllNodes(select).fetchSemanticsNodes().isNotEmpty() }
                onNode(select).performClick()
                try {
                    waitUntil(timeoutMillis = 10_000) { onAllNodes(select and (spinning or hasAnyDescendant(spinning))).fetchSemanticsNodes().isNotEmpty() }
                } finally {
                    picked.complete(null)
                }
            }
        }
    }

    /**
     * Kids, a second profile whose server takes the connection and never answers, is switched to from Settings: the
     * switch waits on that server, and the app says so.
     */
    private fun ComposeUiTest.switchesFromSettings(app: AppSession, placed: Map<String, Rect>) {
        ServerSocket(0, 50, InetAddress.getByName("127.0.0.1")).use { silent ->
            val held = java.util.Collections.synchronizedList(mutableListOf<Socket>())
            thread(isDaemon = true) { runCatching { while (true) held += silent.accept() } }
            val kids = runBlocking {
                val kids = app.profiles.createLocalProfile("Kids")
                val server = JellyfinConnection(
                    id = "silent/kids",
                    baseUrl = "http://127.0.0.1:${silent.localPort}",
                    serverName = "Silent",
                    serverMachineId = "silent",
                    userId = "kids",
                    userName = "Kids",
                    accessToken = "token",
                    deviceId = "device",
                    createdAt = 1_000,
                )
                app.servers.connections.upsert(server.stored())
                app.servers.bindings.upsert(ProfileConnection(kids.id, server.id, userIdentifier = "kids", isDefault = true))
                kids
            }
            runOnUiThread { app.shell.select(TopLevelDestination.SETTINGS) }
            waitUntil(timeoutMillis = 10_000) { placed.keys.none { it.startsWith("home.") } && app.userMenu.state.value.profiles.any { it.id == kids.id } }
            runOnUiThread { app.userMenu.switchTo(kids.id) }
            waitUntil(timeoutMillis = 10_000) { SWITCHING in placed }
            synchronized(held) { held.forEach(Socket::close) }
        }
    }

    /** An app session on Home in a [width] by [height] window, then [test] once Home shows. */
    private fun ComposeUiTest.session(width: Dp, height: Dp, picker: FolderPicker = NoFolderPicker, test: ComposeUiTest.(AppSession, Map<String, Rect>) -> Unit) =
        appSession(TopLevelDestination.HOME, { DpSize(width, height) }, folderPicker = picker) { app, placed ->
            waitUntil(timeoutMillis = 20_000) { placed.keys.any { it.startsWith("home.") } }
            test(app, placed)
        }

    private companion object {
        const val SWITCHING = "app.switching"
    }
}
