package com.edde746.plezy.ui.app

import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.edde746.plezy.app.AppBootstrap
import com.edde746.plezy.app.AppSession
import com.edde746.plezy.app.BuildFlavor
import com.edde746.plezy.app.SystemInputs
import com.edde746.plezy.data.DatabaseFactory
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.presentation.navigation.TopLevelDestination
import com.edde746.plezy.presentation.settings.SettingsPageId
import com.edde746.plezy.settings.AppSettings
import com.edde746.plezy.ui.TestDesktop
import com.edde746.plezy.ui.TestMain
import com.edde746.plezy.ui.components.LocalOverlayHost
import com.edde746.plezy.ui.components.OverlayHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.swing.Swing
import java.nio.file.Files
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** A desktop window on the sign-in, before the app is entered: it starts in fullscreen and takes the mouse's back button. */
@OptIn(ExperimentalTestApi::class)
class AccountShellTest {
    @BeforeTest
    fun setUp() {
        TestMain.install()
        SystemInputs.report(listOf("en"), region = null, captions = false, audioDescriptions = false)
    }

    @Test
    fun theSignInStartsInFullscreenAndTheMouseGoesBackToIt() = runComposeUiTest {
        TestMain.install(Dispatchers.Swing)
        AppBootstrap.local(DatabaseFactory.inMemory(), BuildFlavor.SIDELOADED, "test").use { boot ->
            runBlocking { boot.graph.data.deviceSettings.set(AppSettings.startInFullscreen, true) }
            var entered = false
            val platform = object : PlezyPlatform by TestDesktop(Files.createTempDirectory("shell").toString()) {
                override fun setFullscreen(fullscreen: Boolean) {
                    entered = fullscreen
                }
            }
            val app = runOnUiThread {
                AppSession(boot.graph, platform, TopLevelDestination.SETTINGS).also { it.navigator.replaceStack(listOf(Route.SignIn)) }
            }
            var overlays: OverlayHost? = null
            setContent {
                PlezyFrame(boot.graph, platform, appearance = null, Modifier.size(1280.dp, 720.dp)) {
                    overlays = LocalOverlayHost.current
                    AppContent(app)
                }
            }
            try {
                waitUntil(timeoutMillis = 20_000) { entered }
                runOnUiThread { app.navigator.navigate(Route.SettingsPage(SettingsPageId.ABOUT)) }
                waitForIdle()

                runOnUiThread { overlays?.mouseBack?.invoke() }
                waitForIdle()
                assertEquals(listOf<Route>(Route.SignIn), app.navigator.backStack.value)
            } finally {
                runOnUiThread { app.close() }
                TestMain.install()
            }
        }
    }
}
