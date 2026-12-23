package com.edde746.plezy.ui.livetv

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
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

/** Focus among Scheduled's recording rules on TV. */
@OptIn(ExperimentalTestApi::class)
class RecordingsTabTest {
    private val back = DirectNavigationEventInput()

    @BeforeTest
    fun setUp() {
        TestMain.install()
        SystemInputs.report(listOf("en"), region = null, captions = false, audioDescriptions = false)
    }

    @Test
    fun `the menu the edit sheet and the delete question of a rule give focus back to it`() = runComposeUiTest {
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
                    TvFrame(back) { RecordingsTab(store, remember { FocusRequester() }) }
                }
            }
            val rule = onNode(hasText("Bravo") and hasClickAction())
            rule.requestFocus()

            press(Key.DirectionCenter)
            onNodeWithText(T.liveTv.editRuleAction).assertIsFocused()
            goBack()
            rule.assertIsFocused()

            press(Key.DirectionCenter)
            press(Key.DirectionCenter)
            onNodeWithText(T.common.save).assertExists()
            rule.assertDoesNotExist()
            goBack()
            rule.assertIsFocused()

            press(Key.DirectionCenter)
            press(Key.DirectionDown)
            press(Key.DirectionCenter)
            rule.assertDoesNotExist()
            goBack()
            rule.assertIsFocused()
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

        /** One server whose DVR has two recording rules and nothing scheduled. */
        val servers = object : LiveTvServers {
            private val dvr = fake<LiveTvDvrSupport>(
                "fetchScheduledRecordings" to emptyList<Any>(),
                "fetchRecordingRules" to listOf(MediaSubscription("1", title = "Alpha"), MediaSubscription("2", title = "Bravo")),
            )
            private val client = fake<MediaBackend>(
                "getServerId" to SERVER,
                "getCapabilities" to ServerCapabilities(liveTv = true, liveTvDvr = true),
                "getLiveTv" to fake<LiveTvSupport>("getDvr" to dvr),
            )
            override val entries = listOf(LiveTvServerEntry(ServerId(SERVER), "dvr"))
            override fun client(serverId: ServerId): MediaBackend = client
        }

        /** A [T] whose methods answer by name with [answers]. */
        inline fun <reified T> fake(vararg answers: Pair<String, Any>): T =
            Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
                answers.firstOrNull { method.name.substringBefore('-') == it.first }?.second ?: error("Not faked: ${method.name}")
            } as T
    }
}
