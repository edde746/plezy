package com.edde746.plezy.ui.app

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.edde746.plezy.app.AppBootstrap
import com.edde746.plezy.app.AppSession
import com.edde746.plezy.app.BuildFlavor
import com.edde746.plezy.app.PlatformPlayback
import com.edde746.plezy.app.SystemInputs
import com.edde746.plezy.data.DatabaseFactory
import com.edde746.plezy.data.settings.DeviceSettings
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.playback.session.PlayRequest
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.presentation.navigation.TopLevelDestination
import com.edde746.plezy.ui.TestDesktop
import com.edde746.plezy.ui.TestMain
import com.edde746.plezy.ui.probe.LayoutProbe
import com.edde746.plezy.ui.probe.LocalLayoutProbe
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.swing.Swing
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** On a TV, Back between choosing a video and its player being up: nothing opens, and the screen stays as it was. */
@OptIn(ExperimentalTestApi::class)
class OpeningPlayerBackTest {
    private var created = false
    private var focused: String? = null

    @BeforeTest
    fun setUp() {
        TestMain.install()
        SystemInputs.report(listOf("en"), region = null, captions = false, audioDescriptions = false)
    }

    @Test
    fun backWhileAPlayOpensCancelsIt() = runComposeUiTest {
        session { app ->
            val teardown = CompletableDeferred<Unit>()
            val waiting = CompletableDeferred<Unit>()
            runOnUiThread {
                app.graph.playbackCoordinator.registerMusicSession {
                    waiting.complete(Unit)
                    teardown.await()
                }
                app.play(PlayRequest.Url("https://example.test/a.mkv"))
            }
            waitUntil(timeoutMillis = 10_000) { waiting.isCompleted }
            back()
            teardown.complete(Unit)
            waitForIdle()
            assertFalse(created, "the player opened after Back")
            assertEquals(listOf<Route>(Route.Settings), app.navigator.backStack.value)
        }
    }

    @Test
    fun backBeforeThePlayersFirstFrameClosesIt() = runComposeUiTest {
        session { app ->
            // From the screen, whose own Back goes to the navigation.
            if (focused?.startsWith("settings.") != true) onRoot().performKeyInput { pressKey(Key.DirectionRight) }
            waitUntil(timeoutMillis = 10_000) { focused?.startsWith("settings.") == true }
            mainClock.autoAdvance = false
            runOnUiThread { app.navigator.navigate(Route.Player) }
            back()
            assertEquals(listOf<Route>(Route.Settings), app.navigator.backStack.value)
        }
    }

    /** Down and up at once: a press's own time would draw frames. */
    private fun ComposeUiTest.back() = onRoot().performKeyInput {
        keyDown(Key.Back)
        keyUp(Key.Back)
    }

    private fun ComposeUiTest.session(test: ComposeUiTest.(AppSession) -> Unit) {
        TestMain.install(Dispatchers.Swing)
        AppBootstrap.local(DatabaseFactory.inMemory(), BuildFlavor.SIDELOADED, "test").use { boot ->
            val platform = object : PlezyPlatform by TestDesktop(Files.createTempDirectory("back").toString()) {
                override val formFactor = FormFactor.TV

                override fun createPlayback(settings: DeviceSettings): PlatformPlayback {
                    created = true
                    error("the test plays nothing")
                }
            }
            val app = runOnUiThread { AppSession(boot.graph, platform, TopLevelDestination.SETTINGS) }
            val placed = ConcurrentHashMap<String, Rect>()
            val probe = object : LayoutProbe {
                override fun place(name: String, bounds: Rect?) {
                    if (bounds == null) placed.remove(name) else placed[name] = bounds
                }

                override fun focus(name: String, focused: Boolean) {
                    if (focused) this@OpeningPlayerBackTest.focused = name else if (this@OpeningPlayerBackTest.focused == name) this@OpeningPlayerBackTest.focused = null
                }
            }
            setContent {
                CompositionLocalProvider(LocalLayoutProbe provides probe) {
                    PlezyFrame(boot.graph, platform, appearance = null, Modifier.size(1280.dp, 720.dp)) { AppContent(app) }
                }
            }
            try {
                waitUntil(timeoutMillis = 20_000) { placed.keys.any { it.startsWith("settings.row.") } }
                waitForIdle()
                test(app)
            } finally {
                mainClock.autoAdvance = true
                runOnUiThread { app.close() }
                TestMain.install()
            }
        }
    }
}
