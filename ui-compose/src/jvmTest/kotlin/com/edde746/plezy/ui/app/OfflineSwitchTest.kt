package com.edde746.plezy.ui.app

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.edde746.plezy.app.AppBootstrap
import com.edde746.plezy.app.AppSession
import com.edde746.plezy.app.BuildFlavor
import com.edde746.plezy.app.SystemInputs
import com.edde746.plezy.data.DatabaseFactory
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.presentation.navigation.TopLevelDestination
import com.edde746.plezy.presentation.settings.SettingsPageId
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.TestDesktop
import com.edde746.plezy.ui.TestMain
import com.edde746.plezy.ui.probe.LayoutProbe
import com.edde746.plezy.ui.probe.LocalLayoutProbe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.MainCoroutineDispatcher
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.test.setMain
import java.awt.EventQueue
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.CoroutineContext
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Going offline switches Home to Downloads and coming back online switches back, under the phone's bar and beside the
 * rail alike; the profile item carries the offline mark meanwhile, and its menu offers Reconnect first. A screen that
 * stays (Downloads) doesn't move by a pixel as the device goes offline or comes back. The screens left on Home's stack
 * keep their state through it. As on the desktop, the app's session runs on the UI's thread (Main is Swing's event
 * thread, [EventThreadMain]), where the navigation display's screens make their lifecycles.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class OfflineSwitchTest {
    @BeforeTest
    fun setUp() {
        TestMain.install()
        SystemInputs.report(listOf("en"), region = null, captions = false, audioDescriptions = false)
    }

    @Test
    fun underTheBarGoingOfflineAndBackMovesNothingOnDownloads() = runComposeUiTest { session(400.dp, 860.dp) { app, placed -> switchesAndStaysPut(app, placed) } }

    @Test
    fun besideTheRailGoingOfflineAndBackMovesNothingOnDownloads() = runComposeUiTest { session(1280.dp, 720.dp) { app, placed -> switchesAndStaysPut(app, placed) } }

    @Test
    fun underTheBarTheProfileMenuLeadsWithReconnectWhileOffline() = runComposeUiTest { session(400.dp, 860.dp) { app, placed -> reconnectsFromTheProfileMenu(app, placed) } }

    @Test
    fun besideTheRailTheProfileMenuLeadsWithReconnectWhileOffline() = runComposeUiTest { session(1280.dp, 720.dp) { app, placed -> reconnectsFromTheProfileMenu(app, placed) } }

    @Test
    fun aScrolledScreenUnderTheTopOneKeepsItsScrollThroughAnOfflineRoundTrip() = runComposeUiTest {
        session(400.dp, 700.dp) { app, placed ->
            val page = Route.SettingsPage(SettingsPageId.VIDEO_PLAYBACK)
            open(app, page)
            scrollable().performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 400f) }
            waitForIdle()
            val scrolled = scrollable().scroll()
            assertTrue(scrolled > 0f, "the page didn't scroll")
            open(app, Route.SettingsPage(SettingsPageId.ABOUT))

            app.graph.holdOffline(true)
            waitUntil(timeoutMillis = 10_000) { OFFLINE_MARK in placed && placed.keys.any { it.startsWith("downloads.") } }
            app.graph.holdOffline(false)
            waitUntil(timeoutMillis = 10_000) { OFFLINE_MARK !in placed && app.navigator.backStack.value.last() != Route.Downloads }

            runOnUiThread { app.navigator.back() }
            waitUntil(timeoutMillis = 10_000) { app.navigator.backStack.value.last() == page }
            waitForIdle()
            assertEquals(scrolled, scrollable().scroll(), "the page's scroll after going offline and back online")
        }
    }

    /** An app session started on Home in a [width] by [height] window, then [test] with the probes placed and where. */
    private fun ComposeUiTest.session(width: Dp, height: Dp, test: ComposeUiTest.(AppSession, Map<String, Rect>) -> Unit) {
        Dispatchers.setMain(EventThreadMain())
        AppBootstrap.local(DatabaseFactory.inMemory(), BuildFlavor.SIDELOADED, "test").use { boot ->
            val platform = TestDesktop(Files.createTempDirectory("offline").toString())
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

    private fun ComposeUiTest.switchesAndStaysPut(app: AppSession, placed: Map<String, Rect>) {
        app.graph.holdOffline(true)
        waitUntil(timeoutMillis = 10_000) { OFFLINE_MARK in placed && placed.keys.any { it.startsWith("downloads.") } }
        app.graph.holdOffline(false)
        waitUntil(timeoutMillis = 10_000) { OFFLINE_MARK !in placed && placed.keys.any { it.startsWith("home.") } }

        runOnUiThread { app.shell.select(TopLevelDestination.DOWNLOADS) }
        waitUntil(timeoutMillis = 10_000) { placed.keys.any { it.startsWith("downloads.") } && placed.keys.none { it.startsWith("home.") } }
        waitForIdle()
        val page = runOnIdle { placed.filterKeys { it.startsWith("downloads.") } }
        mainClock.autoAdvance = false
        app.graph.holdOffline(true)
        staysPut(page, placed, "going offline") { OFFLINE_MARK in it }
        app.graph.holdOffline(false)
        staysPut(page, placed, "coming back online") { OFFLINE_MARK !in it }
        assertEquals(Route.Downloads, app.navigator.backStack.value.last(), "Downloads didn't stay")
    }

    /**
     * Frame by frame until [settled] holds for the placed probes, then for half a second more: every probe of [page]
     * placed in a frame is where it was.
     */
    private fun ComposeUiTest.staysPut(page: Map<String, Rect>, placed: Map<String, Rect>, what: String, settled: (Map<String, Rect>) -> Boolean) {
        var after = -1
        repeat(120) { frame ->
            mainClock.advanceTimeByFrame()
            val shown = runOnIdle { placed.toMap() }
            for ((name, bounds) in page) {
                shown[name]?.let { assertEquals(bounds, it, "$what: $name moved in frame $frame") }
            }
            if (after < 0 && settled(shown)) after = frame
            if (after >= 0 && frame - after >= 30) return
        }
        fail("$what never settled")
    }

    private fun ComposeUiTest.reconnectsFromTheProfileMenu(app: AppSession, placed: Map<String, Rect>) {
        app.graph.holdOffline(true)
        waitUntil(timeoutMillis = 10_000) { OFFLINE_MARK in placed && placed.keys.any { it.startsWith("downloads.") } }
        val item = profileItem(app)
        assertEquals(T.downloads.syncRuleOffline, item.fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription), "the profile item doesn't read as offline")
        val offlineTexts = offlineTexts()
        item.performClick()
        waitUntil(timeoutMillis = 10_000) { RECONNECT in placed && SETTINGS in placed }
        val entries = runOnIdle { placed.filterKeys { it.startsWith("nav.profile.menu.") && it != "nav.profile.menu.sheet" } }
        assertEquals(RECONNECT, entries.minBy { it.value.top }.key, "Reconnect isn't the menu's first entry")
        assertEquals(offlineTexts + 1, offlineTexts(), "the menu has no Offline header")

        // Reconnect runs once the menu has closed; with no server it ends in its message.
        onAllNodes(hasClickAction() and hasText(T.common.reconnect)).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { RECONNECT !in placed && "offline.message" in placed }

        app.graph.holdOffline(false)
        waitUntil(timeoutMillis = 10_000) { OFFLINE_MARK !in placed && placed.keys.any { it.startsWith("home.") } }
        profileItem(app).performClick()
        waitUntil(timeoutMillis = 10_000) { SETTINGS in placed }
        assertTrue(RECONNECT !in placed, "Reconnect is offered online")
    }

    private fun ComposeUiTest.offlineTexts(): Int = onAllNodes(hasText(T.downloads.syncRuleOffline)).fetchSemanticsNodes().size

    /** The profile's item: the rail's avatar or the phone bar's last item. */
    private fun ComposeUiTest.profileItem(app: AppSession): SemanticsNodeInteraction {
        val name = app.userMenu.state.value.active?.name ?: T.profiles.sectionTitle
        return onAllNodes(hasClickAction() and (hasContentDescription(T.screens.switchProfile) or hasContentDescription(T.navigation.profileMenu(name)))).onFirst()
    }

    private fun ComposeUiTest.open(app: AppSession, route: Route) {
        runOnUiThread { app.navigator.navigate(route) }
        waitUntil(timeoutMillis = 10_000) { app.navigator.backStack.value.last() == route }
        waitForIdle()
    }

    /** The shown screen's list that scrolls. */
    private fun ComposeUiTest.scrollable(): SemanticsNodeInteraction =
        onAllNodes(SemanticsMatcher("scrolls vertically") { node -> node.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange).let { it != null && it.maxValue() > 0f } }).onFirst()

    private fun SemanticsNodeInteraction.scroll(): Float = fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()

    private companion object {
        const val OFFLINE_MARK = "nav.offline"
        const val RECONNECT = "nav.profile.menu.offline.reconnect"
        const val SETTINGS = "nav.profile.menu.settings"
    }
}

/** Main as the desktop app has it: Swing's event thread, whose immediate form runs in place there. */
internal class EventThreadMain(private val inPlace: Boolean = false) : MainCoroutineDispatcher() {
    override val immediate: MainCoroutineDispatcher get() = if (inPlace) this else EventThreadMain(inPlace = true)

    override fun isDispatchNeeded(context: CoroutineContext) = !inPlace || !EventQueue.isDispatchThread()

    override fun dispatch(context: CoroutineContext, block: Runnable) = EventQueue.invokeLater(block)
}
