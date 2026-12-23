package com.edde746.plezy.ui.livetv

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import com.edde746.plezy.app.AppBootstrap
import com.edde746.plezy.app.BuildFlavor
import com.edde746.plezy.app.SystemInputs
import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.data.DatabaseFactory
import com.edde746.plezy.livetv.LiveTvChannel
import com.edde746.plezy.livetv.LiveTvHub
import com.edde746.plezy.livetv.LiveTvHubEntry
import com.edde746.plezy.livetv.LiveTvProgram
import com.edde746.plezy.livetv.LiveTvSupport
import com.edde746.plezy.livetv.LiveTvWhatsOn
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.ServerCapabilities
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.presentation.livetv.LiveTvServers
import com.edde746.plezy.presentation.livetv.whatson.WhatsOnStore
import com.edde746.plezy.servers.LiveTvServerEntry
import com.edde746.plezy.ui.TestMain
import com.edde746.plezy.ui.TvFrame
import com.edde746.plezy.ui.app.LaunchFocusTest.TestPlatform
import com.edde746.plezy.ui.app.LocalPlezyPlatform
import com.edde746.plezy.ui.card
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import java.lang.reflect.Proxy
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.time.Instant
import dev.edde746.focus.RestoreFocus
import dev.edde746.focus.rememberFocusMemory

/** Focus among What's On's programs on TV. */
@OptIn(ExperimentalTestApi::class)
class WhatsOnTabTest {
    /** A Plex server whose What's On has two movies on now. */
    private val servers = object : LiveTvServers {
        private val whatsOn = object : LiveTvWhatsOn {
            override suspend fun fetchHubs(count: Int) = listOf(LiveTvHub("On Now", "hub-1", listOf(entry("Alpha"), entry("Bravo"))))
        }
        private val client = fake<MediaBackend>(
            "getServerId" to SERVER,
            "getBackend" to BackendKind.PLEX,
            "getCapabilities" to ServerCapabilities(liveTv = true),
            "getLiveTv" to fake<LiveTvSupport>("getWhatsOn" to whatsOn),
        )
        override val entries = listOf(LiveTvServerEntry(ServerId(SERVER), "dvr"))
        override fun client(serverId: ServerId): MediaBackend = client
    }

    @BeforeTest
    fun setUp() {
        TestMain.install()
        SystemInputs.report(listOf("en"), region = null, captions = false, audioDescriptions = false)
    }

    @Test
    fun `the program chosen has focus back as the player closes`() = runComposeUiTest {
        var player by mutableStateOf(false)
        AppBootstrap.local(DatabaseFactory.inMemory(), BuildFlavor.SIDELOADED, "test").use { boot ->
            val store = WhatsOnStore(
                servers,
                boot.graph.data.serverSettings,
                play = { player = true },
                openShowSchedule = { _, _ -> },
                use24HourClock = true,
                appForeground = MutableStateFlow(true),
                parentScope = CoroutineScope(Dispatchers.Unconfined),
                now = { Instant.fromEpochSeconds(NOW) },
                utcOffset = { 0 },
            )
            store.setChannels(listOf(LiveTvChannel(key = "ch-1", identifier = "station-a", serverId = SERVER, liveDvrKey = "dvr")))
            setContent {
                CompositionLocalProvider(LocalPlezyPlatform provides TestPlatform(FormFactor.TV)) {
                    TvFrame(onView = { !player }) {
                        val saved = rememberSaveableStateHolder()
                        if (!player) saved.SaveableStateProvider("tab") {
                            val memory = rememberFocusMemory()
                            WhatsOnTab(store, { _, _, _ -> null }, remember { FocusRequester() }, memory)
                            RestoreFocus(memory, ready = true, fallback = null)
                        }
                    }
                }
            }
            waitUntil { !store.state.value.loading }
            val bravo = onNode(card("Bravo"))
            bravo.requestFocus()
            onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
            waitForIdle()
            bravo.assertDoesNotExist()

            player = false
            waitForIdle()
            bravo.assertIsFocused()
            store.release()
        }
    }

    private companion object {
        const val SERVER = "server-1"
        const val NOW = 1_794_007_200L

        fun entry(title: String) = LiveTvHubEntry(
            metadata = MediaItem(id = title, backend = BackendKind.PLEX, kind = MediaKind.MOVIE, title = title, serverId = SERVER),
            program = LiveTvProgram(title = title, beginsAt = NOW - 600, endsAt = NOW + 3_000, channelIdentifier = "station-a", serverId = SERVER),
        )

        /** A [T] whose methods answer by name with [answers]. */
        inline fun <reified T> fake(vararg answers: Pair<String, Any>): T =
            Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
                answers.firstOrNull { method.name.substringBefore('-') == it.first }?.second ?: error("Not faked: ${method.name}")
            } as T
    }
}
