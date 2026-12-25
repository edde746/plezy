package com.edde746.plezy.presentation.livetv

import com.edde746.plezy.app.testData
import com.edde746.plezy.data.livetv.FavoriteChannel
import com.edde746.plezy.livetv.LiveTvLaunch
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
            appForeground = MutableStateFlow(true), favoritesOnly = false, loadFavoriteOrder = { emptyList() }, saveFavoriteOrder = {},
            isCurrent = { true }, isTv = true, use24HourClock = true, parentScope = backgroundScope,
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

    @Test
    fun aChannelPickedWithTheFavoritesFilterOnGoesUpAndDownThroughTheFavorites() = runTest {
        val home = ScreenLiveTv("server-a", channelKeys = listOf("a", "b", "c"))
        home.liveTv.schedule = { _, _ -> emptyList() }
        val entries = MutableStateFlow(listOf(LiveTvServerEntry(ServerId("server-a"), "dvr-a")))
        val servers = FakeLiveTvServers(entries.value, listOf(home.client))
        val launches = mutableListOf<LiveTvLaunch>()
        val screen = LiveTvScreen(
            servers = servers, serverEntries = entries, serverSettings = testData().serverSettings, play = { launches += it }, openShowSchedule = { _, _ -> },
            appForeground = MutableStateFlow(true), favoritesOnly = true, loadFavoriteOrder = { emptyList() }, saveFavoriteOrder = {},
            isCurrent = { true }, isTv = true, use24HourClock = true, parentScope = backgroundScope,
        )
        runCurrent()
        home.favorites.complete(listOf("a", "c").map { FavoriteChannel(source = "server://server-a/default", id = it, title = it) })
        runCurrent()
        val c = screen.screen.state.value.channels.single { it.key == "c" }
        screen.tune(c)
        assertEquals(listOf("a", "c"), launches.single().channels.map { it.key })
        screen.screen.showAllChannels(hadFocus = false)
        screen.tune(c)
        assertEquals(listOf("a", "b", "c"), launches.last().channels.map { it.key })
    }
}
