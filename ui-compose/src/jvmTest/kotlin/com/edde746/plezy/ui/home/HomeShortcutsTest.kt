package com.edde746.plezy.ui.home

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.edde746.plezy.app.AppBootstrap
import com.edde746.plezy.app.AppSession
import com.edde746.plezy.app.BuildFlavor
import com.edde746.plezy.app.SystemInputs
import com.edde746.plezy.data.DatabaseFactory
import com.edde746.plezy.presentation.navigation.TopLevelDestination
import com.edde746.plezy.ui.TestDesktop
import com.edde746.plezy.ui.TestMain
import com.edde746.plezy.ui.app.PlezyFrame
import com.edde746.plezy.ui.focus.rememberFocusMemory
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.test.BeforeTest
import kotlin.test.Test

/** Home's chip row while Home's servers haven't answered: shown once its wait is over, it shows at once when Home comes back. */
@OptIn(ExperimentalTestApi::class)
class HomeShortcutsTest {
    private val main = TestMain.dispatcher

    @BeforeTest
    fun setUp() {
        TestMain.install()
        SystemInputs.report(listOf("en"), region = null, captions = false, audioDescriptions = false)
    }

    @Test
    fun theRowShownOnceShowsAtOnceWhenHomeComesBackUnsettled() = runComposeUiTest {
        AppBootstrap.local(DatabaseFactory.inMemory(), BuildFlavor.SIDELOADED, "test").use { boot ->
            val desktop = TestDesktop(Files.createTempDirectory("home").toString())
            val app = runBlocking(main) { AppSession(boot.graph, desktop, TopLevelDestination.HOME) }
            val actions = HomeActions({ _, _ -> }, { _, _ -> }, {}, {}, {}, {}, {})
            var onHome by mutableStateOf(true)
            setContent {
                PlezyFrame(boot.graph, desktop, appearance = null, Modifier.size(960.dp, 540.dp)) {
                    // Home's screen state as the navigation keeps it while another screen covers Home.
                    val screens = rememberSaveableStateHolder()
                    if (onHome) {
                        screens.SaveableStateProvider("home") {
                            HomeShortcuts(app, emptyList(), settled = false, actions, rememberFocusMemory(), below = null, Modifier)
                        }
                    }
                }
            }
            try {
                val watchTogether = app.watchToolbar.value.label
                waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText(watchTogether)).fetchSemanticsNodes().isNotEmpty() }
                onHome = false
                waitForIdle()
                onNodeWithText(watchTogether).assertDoesNotExist()
                mainClock.autoAdvance = false
                onHome = true
                mainClock.advanceTimeByFrame()
                onNodeWithText(watchTogether).assertExists()
            } finally {
                runBlocking(main) { app.close() }
            }
        }
    }
}
