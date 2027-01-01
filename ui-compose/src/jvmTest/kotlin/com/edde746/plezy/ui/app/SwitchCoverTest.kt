package com.edde746.plezy.ui.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalPlatformWindowInsets
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.edde746.plezy.app.AppSession
import com.edde746.plezy.jellyfin.JellyfinConnection
import com.edde746.plezy.presentation.navigation.TopLevelDestination
import com.edde746.plezy.presentation.probeName
import com.edde746.plezy.profiles.ProfileConnection
import com.edde746.plezy.profiles.stored
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.StatusBarInsets
import com.edde746.plezy.ui.appSession
import com.edde746.plezy.ui.components.AppCover
import com.edde746.plezy.ui.components.OverlayHostBox
import com.edde746.plezy.ui.navigation.extendUp
import com.edde746.plezy.ui.theme.PlezyTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.Dispatchers
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * While a profile switch is held on a server that never answers, "Switching profile…" covers the whole window opaquely
 * and takes every input: a click on a control under it, the keys (arrows, Enter, Tab) and Back (Escape) change nothing,
 * and a screen reader reaches nothing under it. A PIN asked meanwhile shows over it and takes its digits.
 */
@OptIn(ExperimentalTestApi::class)
class SwitchCoverTest {
    @Test
    fun theCoverHidesTheLastProfilesScreenAndTakesEveryInputButThePins() = runComposeUiTest {
        appSession(TopLevelDestination.HOME, { androidx.compose.ui.unit.DpSize(1280.dp, 720.dp) }) { app, placed ->
            waitUntil(timeoutMillis = 20_000) { placed.keys.any { it.startsWith("home.") } }
            runOnUiThread { app.shell.select(TopLevelDestination.SETTINGS) }
            val search = "nav.${TopLevelDestination.SEARCH.probeName}"
            waitUntil(timeoutMillis = 10_000) { placed.keys.none { it.startsWith("home.") } && search in placed }
            val control = placed.getValue(search)
            silentServer { port ->
                val kids = kidsOn(app, port)
                waitUntil(timeoutMillis = 10_000) { app.userMenu.state.value.profiles.any { it.id == kids } }
                runOnUiThread { app.userMenu.switchTo(kids) }
                waitUntil(timeoutMillis = 10_000) { COVER in placed }
                waitForIdle()
                val stack = app.navigator.backStack.value

                onRoot().performMouseInput { click(control.center) }
                onRoot().performKeyInput {
                    pressKey(Key.DirectionUp)
                    pressKey(Key.DirectionLeft)
                    pressKey(Key.Enter)
                    pressKey(Key.Tab)
                    pressKey(Key.Escape)
                }
                waitForIdle()
                assertEquals(TopLevelDestination.SETTINGS, app.shell.state.value.selected)
                assertEquals(stack, app.navigator.backStack.value)
                assertTrue(onAllNodes(hasText(T.common.settings)).fetchSemanticsNodes().isEmpty(), "a screen reader reaches the screen under the cover")
                assertOpaque()

                val pin = CompletableDeferred<String?>()
                @OptIn(DelicateCoroutinesApi::class)
                GlobalScope.launch(Dispatchers.Swing) { pin.complete(app.onboarding.pin.ask("Kids", null)) }
                waitUntil(timeoutMillis = 10_000) { "pin.dialog" in placed }
                waitForIdle()
                onRoot().performKeyInput {
                    pressKey(Key.One)
                    pressKey(Key.Two)
                    pressKey(Key.Three)
                    pressKey(Key.Four)
                }
                waitUntil(timeoutMillis = 10_000) { pin.isCompleted }
                assertEquals("1234", runBlocking { pin.await() })
                assertTrue(COVER in placed, "the cover stays under the PIN")
            }
        }
    }

    /** A phone's screens reach up under the status bar, out of the place the window leaves the app: the cover does too. */
    @OptIn(InternalComposeUiApi::class)
    @Test
    fun theCoverHidesWhatReachesUnderTheStatusBar() = runComposeUiTest {
        setContent {
            CompositionLocalProvider(LocalPlatformWindowInsets provides StatusBarInsets(LocalDensity.current, 40.dp)) {
                PlezyTheme {
                    OverlayHostBox(Modifier.fillMaxSize().padding(top = 40.dp)) {
                        Box(Modifier.fillMaxSize().extendUp(40.dp).background(Color.Red))
                        AppCover(COVER) {}
                    }
                }
            }
        }
        assertOpaque()
    }

    /** Every pixel along the window's edges is the cover's one colour: nothing of the screen under it shows through. */
    private fun ComposeUiTest.assertOpaque() {
        val pixels = onRoot().captureToImage().toPixelMap()
        val colour = pixels[2, 2]
        val samples = (0 until 20).flatMap { i ->
            val x = 2 + i * (pixels.width - 4) / 19
            val y = 2 + i * (pixels.height - 4) / 19
            listOf(Offset(x.toFloat(), 2f), Offset(x.toFloat(), pixels.height - 3f), Offset(2f, y.toFloat()), Offset(pixels.width - 3f, y.toFloat()))
        }
        val other = samples.filter { pixels[it.x.toInt(), it.y.toInt()] != colour }
        assertTrue(other.isEmpty() && colour != Color.Red && colour.alpha == 1f, "seen through the cover at $other")
    }

    /** Runs [test] with a server on a local port that takes connections and never answers; it goes after. */
    private fun silentServer(test: (port: Int) -> Unit) {
        ServerSocket(0, 50, InetAddress.getByName("127.0.0.1")).use { silent ->
            val held = java.util.Collections.synchronizedList(mutableListOf<Socket>())
            thread(isDaemon = true) { runCatching { while (true) held += silent.accept() } }
            try {
                test(silent.localPort)
            } finally {
                synchronized(held) { held.forEach(Socket::close) }
            }
        }
    }

    /** Kids, a local profile whose only server is the one on [port]; returns its id. */
    private fun kidsOn(app: AppSession, port: Int): String = runBlocking {
        val kids = app.profiles.createLocalProfile("Kids")
        val server = JellyfinConnection(
            id = "silent/kids",
            baseUrl = "http://127.0.0.1:$port",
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
        kids.id
    }

    private companion object {
        const val COVER = "app.switching"
    }
}
