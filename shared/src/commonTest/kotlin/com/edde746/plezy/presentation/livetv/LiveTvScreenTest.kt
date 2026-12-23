package com.edde746.plezy.presentation.livetv

import com.edde746.plezy.app.testData
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.servers.LiveTvServerEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class LiveTvScreenTest {
    @Test
    fun aServerThatConnectsLaterJoinsTheGuideWithoutALoadingScreen() = runTest {
        val home = ScreenLiveTv("server-a")
        val remote = ScreenLiveTv("server-b")
        for (server in listOf(home, remote)) server.liveTv.schedule = { _, _ -> emptyList() }
        val entries = MutableStateFlow(listOf(LiveTvServerEntry(ServerId("server-a"), "dvr-a")))
        val servers = FakeLiveTvServers(entries.value, listOf(home.client, remote.client))
        val screen = LiveTvScreen(
            servers = servers, serverEntries = entries, serverSettings = testData().serverSettings, play = {}, openShowSchedule = { _, _ -> },
            appForeground = MutableStateFlow(true), favoritesOnly = false, loadFavoriteOrder = { emptyList() }, saveFavoriteOrder = {}, isTv = true,
            use24HourClock = true, parentScope = backgroundScope,
        )
        runCurrent()
        assertEquals(listOf("server-a"), screen.screen.state.value.channels.map { it.serverId })
        screen.screen.focusHandled()

        val bodies = mutableListOf<LiveTvBody>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { screen.screen.state.map { it.body }.distinctUntilChanged().collect { bodies += it } }
        servers.entries += LiveTvServerEntry(ServerId("server-b"), "dvr-b")
        entries.value = servers.entries
        runCurrent()
        assertEquals(listOf<LiveTvBody>(LiveTvBody.Tabs), bodies, "no spinner in between")

        assertEquals(listOf("server-a", "server-b"), screen.screen.state.value.channels.map { it.serverId })
        assertEquals(null, screen.screen.state.value.focus, "the focus stays where the viewer has it")
        assertEquals(2, home.liveTv.calls.count { it.startsWith("fetchSchedule") })
        assertEquals(1, remote.liveTv.calls.count { it.startsWith("fetchSchedule") })
        assertFalse(screen.guide.state.value.isLoading)
    }
}
