package com.edde746.plezy.ui.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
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
import com.edde746.plezy.ui.TvFrame
import com.edde746.plezy.ui.app.LocalPlezyPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.swing.Swing
import java.nio.file.Files
import kotlin.test.BeforeTest
import kotlin.test.Test

/** Focus in the custom theme editor on TV: on Start from as it opens, and back where it was as a player over it closes. */
@OptIn(ExperimentalTestApi::class)
class ThemeEditorFocusTest {
    @BeforeTest
    fun setUp() {
        TestMain.install()
        SystemInputs.report(listOf("en"), region = null, captions = false, audioDescriptions = false)
    }

    @Test
    fun focusStartsOnStartFromAndComesBackAfterThePlayer() = runComposeUiTest {
        TestMain.install(Dispatchers.Swing)
        AppBootstrap.local(DatabaseFactory.inMemory(), BuildFlavor.SIDELOADED, "test").use { boot ->
            val platform = TestDesktop(Files.createTempDirectory("theme").toString())
            val route = Route.SettingsPage(SettingsPageId.CUSTOM_THEME)
            val app = runOnUiThread { AppSession(boot.graph, platform, TopLevelDestination.SETTINGS).also { it.navigator.navigate(route) } }
            var player by mutableStateOf(false)
            setContent {
                CompositionLocalProvider(LocalPlezyPlatform provides platform) {
                    TvFrame(onView = { !player }) {
                        val saved = rememberSaveableStateHolder()
                        if (!player) saved.SaveableStateProvider("editor") { CustomThemeEditorScreen(app, route) }
                    }
                }
            }
            try {
                val startFrom = onNode(hasText(T.themeEditor.startFrom) and hasClickAction())
                val save = onNode(hasText(T.common.save) and hasClickAction())
                waitForIdle()
                startFrom.assertIsFocused()

                save.requestFocus()
                player = true
                waitForIdle()
                save.assertDoesNotExist()
                player = false
                waitForIdle()
                save.assertIsFocused()
            } finally {
                runOnUiThread { app.close() }
                TestMain.install()
            }
        }
    }
}
