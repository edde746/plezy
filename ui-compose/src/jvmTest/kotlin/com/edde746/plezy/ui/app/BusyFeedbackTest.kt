package com.edde746.plezy.ui.app

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.unit.dp
import com.edde746.plezy.app.AppBootstrap
import com.edde746.plezy.app.AppSession
import com.edde746.plezy.app.BuildFlavor
import com.edde746.plezy.app.SystemInputs
import com.edde746.plezy.data.DatabaseFactory
import com.edde746.plezy.jellyfin.JellyfinConnection
import com.edde746.plezy.presentation.downloads.FolderPicker
import com.edde746.plezy.presentation.downloads.PickedFolder
import com.edde746.plezy.presentation.downloads.StorageVolumeChoice
import com.edde746.plezy.presentation.navigation.TopLevelDestination
import com.edde746.plezy.profiles.ProfileConnection
import com.edde746.plezy.profiles.stored
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.TestDesktop
import com.edde746.plezy.ui.TestMain
import com.edde746.plezy.ui.probe.LayoutProbe
import com.edde746.plezy.ui.probe.LocalLayoutProbe
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.setMain
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread
import kotlin.test.BeforeTest
import kotlin.test.Test

/**
 * Work the user started shows at once while it runs: a profile switch covers the app with "Switching profile…" from
 * any screen, under the phone's bar and beside the rail alike, and the download location's button spins while its
 * folder is picked.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class BusyFeedbackTest {
    @BeforeTest
    fun setUp() {
        TestMain.install()
        SystemInputs.report(listOf("en"), region = null, captions = false, audioDescriptions = false)
    }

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
        ServerSocket(0).use { silent ->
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

    /** An app session started on Home in a [width] by [height] window, then [test] with the probes placed and where. */
    private fun ComposeUiTest.session(width: Dp, height: Dp, picker: FolderPicker? = null, test: ComposeUiTest.(AppSession, Map<String, Rect>) -> Unit) {
        Dispatchers.setMain(EventThreadMain())
        AppBootstrap.local(DatabaseFactory.inMemory(), BuildFlavor.SIDELOADED, "test").use { boot ->
            val directory = Files.createTempDirectory("busy").toString()
            val platform = if (picker != null) TestDesktop(directory, picker) else TestDesktop(directory)
            val app = runOnUiThread { AppSession(boot.graph, platform, TopLevelDestination.HOME) }
            val placed = ConcurrentHashMap<String, Rect>()
            val probe = LayoutProbe { name, bounds -> if (bounds == null) placed.remove(name) else placed[name] = bounds }
            setContent {
                CompositionLocalProvider(LocalLayoutProbe provides probe) {
                    PlezyFrame(boot.graph, platform, appearance = null, Modifier.size(width, height)) { AppContent(app) }
                }
            }
            try {
                waitUntil(timeoutMillis = 20_000) { placed.keys.any { it.startsWith("home.") } }
                test(app, placed)
            } finally {
                mainClock.autoAdvance = true
                runOnUiThread { app.close() }
                TestMain.install()
            }
        }
    }

    private companion object {
        const val SWITCHING = "nav.profile.switching"
    }
}
