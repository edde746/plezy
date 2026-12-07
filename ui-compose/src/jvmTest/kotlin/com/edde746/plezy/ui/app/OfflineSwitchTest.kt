package com.edde746.plezy.ui.app

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.edde746.plezy.app.AppBootstrap
import com.edde746.plezy.app.AppSession
import com.edde746.plezy.app.BuildFlavor
import com.edde746.plezy.app.SystemInputs
import com.edde746.plezy.data.DatabaseFactory
import com.edde746.plezy.presentation.navigation.TopLevelDestination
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
import kotlin.test.assertFalse
import kotlin.test.fail

/**
 * Going offline switches Home to Downloads and coming back online switches back, under the phone's bar and beside the
 * rail alike. The offline line and the screen change in the same frame: no frame shows the screen leaving under the
 * line coming, or the screen coming without the line it comes with. As on the desktop, the app's session runs on the
 * UI's thread (Main is Swing's event thread, [EventThreadMain]), where the navigation display's screens make their
 * lifecycles.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class OfflineSwitchTest {
    @BeforeTest
    fun setUp() {
        TestMain.install()
        SystemInputs.report(listOf("en"), region = null, captions = false, audioDescriptions = false)
    }

    @Test
    fun underTheBarTheLineAndTheScreenChangeInOneFrame() = runComposeUiTest { switchesInOneFrame(400.dp, 860.dp) }

    @Test
    fun besideTheRailTheLineAndTheScreenChangeInOneFrame() = runComposeUiTest { switchesInOneFrame(1280.dp, 720.dp) }

    private fun ComposeUiTest.switchesInOneFrame(width: Dp, height: Dp) {
        Dispatchers.setMain(EventThreadMain())
        AppBootstrap.local(DatabaseFactory.inMemory(), BuildFlavor.SIDELOADED, "test").use { boot ->
            val platform = TestDesktop(Files.createTempDirectory("offline").toString())
            val app = runOnUiThread { AppSession(boot.graph, platform, TopLevelDestination.HOME) }
            val placed = ConcurrentHashMap.newKeySet<String>()
            val probe = LayoutProbe { name, bounds -> if (bounds == null) placed.remove(name) else placed.add(name) }
            setContent {
                CompositionLocalProvider(LocalLayoutProbe provides probe) {
                    PlezyFrame(boot.graph, platform, appearance = null, Modifier.size(width, height)) { AppContent(app) }
                }
            }
            try {
                waitUntil(timeoutMillis = 20_000) { placed.any { it.startsWith("home.") } }
                mainClock.autoAdvance = false

                boot.graph.holdOffline(true)
                framesUntil("Downloads under the line", placed) { line, home, downloads ->
                    assertFalse(line && home, "Home shows under the offline line")
                    assertFalse(downloads && !line, "Downloads shows without the offline line")
                    line && downloads
                }

                boot.graph.holdOffline(false)
                framesUntil("Home without the line", placed) { line, home, downloads ->
                    assertFalse(downloads && !line, "Downloads shows once the offline line has gone")
                    assertFalse(home && line, "Home shows under the offline line")
                    home && !line
                }
            } finally {
                mainClock.autoAdvance = true
                runOnUiThread { app.close() }
                TestMain.install()
            }
        }
    }

    /**
     * Frame by frame, [frame] with whether the offline line, Home and Downloads are placed in it, until it returns true
     * ([what] shows); at most a second of frames.
     */
    private fun ComposeUiTest.framesUntil(what: String, placed: Set<String>, frame: (line: Boolean, home: Boolean, downloads: Boolean) -> Boolean) {
        repeat(60) {
            mainClock.advanceTimeByFrame()
            val shown = runOnIdle { placed.toSet() }
            if (frame("nav.sync" in shown, shown.any { it.startsWith("home.") }, shown.any { it.startsWith("downloads.") })) return
        }
        fail("$what never showed")
    }
}

/** Main as the desktop app has it: Swing's event thread, whose immediate form runs in place there. */
private class EventThreadMain(private val inPlace: Boolean = false) : MainCoroutineDispatcher() {
    override val immediate: MainCoroutineDispatcher get() = if (inPlace) this else EventThreadMain(inPlace = true)

    override fun isDispatchNeeded(context: CoroutineContext) = !inPlace || !EventQueue.isDispatchThread()

    override fun dispatch(context: CoroutineContext, block: Runnable) = EventQueue.invokeLater(block)
}
