package com.edde746.plezy.ui.livetv

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.navigationevent.DirectNavigationEventInput
import com.edde746.plezy.app.AppBootstrap
import com.edde746.plezy.app.BuildFlavor
import com.edde746.plezy.app.SystemInputs
import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.data.DatabaseFactory
import com.edde746.plezy.livetv.LiveTvDvrSupport
import com.edde746.plezy.livetv.LiveTvSupport
import com.edde746.plezy.livetv.MediaSubscription
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.model.ServerCapabilities
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.presentation.livetv.LiveTvServers
import com.edde746.plezy.presentation.livetv.recordings.RecordingsStore
import com.edde746.plezy.servers.LiveTvServerEntry
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.TestMain
import com.edde746.plezy.ui.TvFrame
import com.edde746.plezy.ui.app.LaunchFocusTest.TestPlatform
import com.edde746.plezy.ui.app.LocalPlezyPlatform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import java.lang.reflect.Proxy
import kotlin.test.BeforeTest
import kotlin.test.Test
import dev.edde746.focus.RestoreFocus
import dev.edde746.focus.rememberFocusMemory

/** Focus among Scheduled's recording rules on TV. */
@OptIn(ExperimentalTestApi::class)
class RecordingsTabTest {
    private val back = DirectNavigationEventInput()
    private var player by mutableStateOf(false)
    private val rules = mutableListOf(MediaSubscription("1", title = "Alpha"), MediaSubscription("2", title = "Bravo"))

    /** One server whose DVR has [rules] and nothing scheduled. */
    private val servers = object : LiveTvServers {
        private val dvr = fake<LiveTvDvrSupport>("fetchScheduledRecordings" to emptyList<Any>(), "fetchRecordingRules" to rules)
        private val client = fake<MediaBackend>(
            "getServerId" to SERVER,
            "getCapabilities" to ServerCapabilities(liveTv = true, liveTvDvr = true),
            "getLiveTv" to fake<LiveTvSupport>("getDvr" to dvr),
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
    fun `the menu the edit sheet and the delete question of a rule give focus back to it`() = recordings { _, bravo ->
        press(Key.DirectionCenter)
        onNodeWithText(T.liveTv.editRuleAction).assertIsFocused()
        goBack()
        bravo.assertIsFocused()

        press(Key.DirectionCenter)
        press(Key.DirectionCenter)
        onNodeWithText(T.common.save).assertExists()
        bravo.assertDoesNotExist()
        goBack()
        bravo.assertIsFocused()

        press(Key.DirectionCenter)
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        bravo.assertDoesNotExist()
        goBack()
        bravo.assertIsFocused()
    }

    /** The rules reload on their own: focus goes to the rule the question was about, in its new place. */
    @Test
    fun `a rule that moved while its delete question was open gets focus back`() = recordings { store, bravo ->
        press(Key.DirectionCenter)
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        rules += MediaSubscription("3", title = "Able")
        runOnIdle { store.reload() }
        waitForIdle()
        goBack()
        onNode(hasText("Able") and hasClickAction()).assertExists()
        bravo.assertIsFocused()
    }

    /** The tab loads again as it comes back: its rows by then are fewer, focus goes to the same one. */
    @Test
    fun `a rule keeps its focus when an earlier one went while the player was open`() = recordings { store, bravo ->
        player = true
        waitForIdle()
        rules.removeAt(0)
        runOnIdle { store.reload() }
        waitForIdle()
        player = false
        waitForIdle()
        onNodeWithText("Alpha").assertDoesNotExist()
        bravo.assertIsFocused()
    }

    @Test
    fun `the rule that had focus has it back as the player over Scheduled closes`() = recordings { _, bravo ->
        player = true
        waitForIdle()
        bravo.assertDoesNotExist()
        player = false
        waitForIdle()
        bravo.assertIsFocused()
    }

    /** The tab over [servers] on TV, focus on the rule Bravo, which [test] gets with its store. */
    private fun recordings(test: ComposeUiTest.(store: RecordingsStore, bravo: SemanticsNodeInteraction) -> Unit) = runComposeUiTest {
        AppBootstrap.local(DatabaseFactory.inMemory(), BuildFlavor.SIDELOADED, "test").use { boot ->
            val store = RecordingsStore(
                servers,
                boot.graph.data.serverSettings,
                use24HourClock = true,
                appForeground = MutableStateFlow(true),
                parentScope = CoroutineScope(Dispatchers.Unconfined),
            )
            setContent {
                CompositionLocalProvider(LocalPlezyPlatform provides TestPlatform(FormFactor.TV)) {
                    TvFrame(back, onView = { !player }) {
                        val saved = rememberSaveableStateHolder()
                        if (!player) saved.SaveableStateProvider("tab") {
                            val memory = rememberFocusMemory()
                            RecordingsTab(store, remember { FocusRequester() }, memory)
                            RestoreFocus(memory, ready = true, fallback = null)
                        }
                    }
                }
            }
            val bravo = onNode(hasText("Bravo") and hasClickAction())
            bravo.requestFocus()
            test(store, bravo)
        }
    }

    private fun ComposeUiTest.press(key: Key) {
        onRoot().performKeyInput { pressKey(key) }
        waitForIdle()
    }

    private fun ComposeUiTest.goBack() {
        runOnIdle { back.backCompleted() }
        waitForIdle()
    }

    private companion object {
        const val SERVER = "server-1"

        /** A [T] whose methods answer by name with [answers]. */
        inline fun <reified T> fake(vararg answers: Pair<String, Any>): T =
            Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
                answers.firstOrNull { method.name.substringBefore('-') == it.first }?.second ?: error("Not faked: ${method.name}")
            } as T
    }
}
