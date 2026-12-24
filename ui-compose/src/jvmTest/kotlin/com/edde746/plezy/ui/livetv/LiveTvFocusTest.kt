package com.edde746.plezy.ui.livetv

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.edde746.plezy.app.AppBootstrap
import com.edde746.plezy.app.BuildFlavor
import com.edde746.plezy.app.SystemInputs
import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.data.DatabaseFactory
import com.edde746.plezy.livetv.FavoriteChannelPersistenceMode
import com.edde746.plezy.livetv.LiveTvDvrSupport
import com.edde746.plezy.livetv.LiveTvSupport
import com.edde746.plezy.livetv.MediaSubscription
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.model.ServerCapabilities
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.presentation.livetv.LiveTvScreen
import com.edde746.plezy.presentation.livetv.LiveTvServers
import com.edde746.plezy.presentation.livetv.LiveTvTab
import com.edde746.plezy.presentation.theme.Appearance
import com.edde746.plezy.presentation.theme.AppearanceSettings
import com.edde746.plezy.servers.LiveTvServerEntry
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.TestMain
import com.edde746.plezy.ui.adaptive.AdaptiveLayout
import com.edde746.plezy.ui.app.LaunchFocusTest.TestPlatform
import com.edde746.plezy.ui.app.LocalPlezyPlatform
import com.edde746.plezy.ui.components.OverlayHostBox
import com.edde746.plezy.ui.theme.LocalAppearance
import com.edde746.plezy.ui.theme.PlezyTheme
import dev.edde746.focus.LocalScreenFocus
import dev.edde746.focus.ScreenFocus
import dev.edde746.focus.arrowKeyFocus
import dev.edde746.focus.focusGate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import java.lang.reflect.Proxy
import kotlin.test.BeforeTest
import kotlin.test.Test

/** A player over Live TV closes on a phone in use with keys: focus is back on the control that had it, header or tab. */
@OptIn(ExperimentalTestApi::class)
class LiveTvFocusTest {
    /** A server without channels whose DVR has two recording rules: Scheduled is a tab. */
    private val servers = object : LiveTvServers {
        private val rules = listOf(MediaSubscription("1", title = "Alpha"), MediaSubscription("2", title = "Bravo"))
        private val dvr = fake<LiveTvDvrSupport>("fetchScheduledRecordings" to emptyList<Any>(), "fetchRecordingRules" to rules, "fetchDvrs" to emptyList<Any>(), "getSupportsRuleProcessing" to false)
        private val liveTv = fake<LiveTvSupport>(
            "getDvr" to dvr,
            "getWhatsOn" to null,
            "isAvailable" to true,
            "fetchChannels" to emptyList<Any>(),
            "fetchSchedule" to emptyList<Any>(),
            "fetchFavoriteChannels" to emptyList<Any>(),
            "getFavoriteStoreKey" to "test",
            "getFavoritePersistenceMode" to FavoriteChannelPersistenceMode.SHARED_FULL_LIST,
            "buildFavoriteChannelSource" to "server://$SERVER/default",
        )
        private val client = fake<MediaBackend>("getServerId" to SERVER, "getCapabilities" to ServerCapabilities(liveTv = true, liveTvDvr = true), "getLiveTv" to liveTv)
        override val entries = listOf(LiveTvServerEntry(ServerId(SERVER), "dvr"))
        override fun client(serverId: ServerId): MediaBackend = client
    }

    @BeforeTest
    fun setUp() {
        TestMain.install()
        SystemInputs.report(listOf("en"), region = null, captions = false, audioDescriptions = false)
    }

    @Test
    fun aPhoneGivesFocusBackToTheHeadersActionAndToTheTabsRow() = runComposeUiTest {
        var player by mutableStateOf(false)
        AppBootstrap.local(DatabaseFactory.inMemory(), BuildFlavor.SIDELOADED, "test").use { boot ->
            val stores = LiveTvScreen(
                servers,
                serverEntries = flowOf(servers.entries),
                serverSettings = boot.graph.data.serverSettings,
                play = {},
                openShowSchedule = { _, _ -> },
                appForeground = MutableStateFlow(true),
                favoritesOnly = false,
                loadFavoriteOrder = { emptyList() },
                saveFavoriteOrder = {},
                isTv = false,
                use24HourClock = true,
                parentScope = CoroutineScope(Dispatchers.Unconfined),
            )
            setContent {
                val owner = remember {
                    object : NavigationEventDispatcherOwner {
                        override val navigationEventDispatcher = NavigationEventDispatcher()
                    }
                }
                CompositionLocalProvider(
                    LocalNavigationEventDispatcherOwner provides owner,
                    LocalPlezyPlatform provides TestPlatform(FormFactor.HANDHELD),
                    LocalAppearance provides Appearance.of(AppearanceSettings(), FormFactor.HANDHELD, supporterUnlocked = false),
                ) {
                    PlezyTheme {
                        Box(Modifier.size(411.dp, 900.dp)) {
                            AdaptiveLayout(FormFactor.HANDHELD, Modifier.arrowKeyFocus()) {
                                OverlayHostBox {
                                    val saved = rememberSaveableStateHolder()
                                    val screen = remember { ScreenFocus { !player } }
                                    Box(Modifier.fillMaxSize().then(screen.modifier).focusGate { !player }) {
                                        CompositionLocalProvider(LocalScreenFocus provides screen) {
                                            if (!player) saved.SaveableStateProvider("live") { LiveTvContent(stores, { _, _, _ -> null }) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            waitUntil { stores.screen.state.value.tabs.any { it.tab == LiveTvTab.RECORDINGS } }
            runOnIdle { stores.screen.selectTab(LiveTvTab.RECORDINGS) }
            waitForIdle()
            // Focus asked for from outside goes into the tab first.
            onNode(hasText("Bravo") and hasClickAction()).requestFocus()
            onNode(hasText("Alpha") and hasClickAction()).assertIsFocused()
            for (control in listOf(hasContentDescription(T.common.refresh) and hasClickAction(), hasText("Bravo") and hasClickAction())) {
                onNode(control).requestFocus()
                onNode(control).assertIsFocused()
                player = true
                waitForIdle()
                onNode(control).assertDoesNotExist()
                player = false
                waitForIdle()
                onNode(control).assertIsFocused()
            }
            runOnIdle { stores.close() }
        }
    }

    private companion object {
        const val SERVER = "server-1"

        /** A [T] whose methods answer by name with [answers]. */
        inline fun <reified T> fake(vararg answers: Pair<String, Any?>): T =
            Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
                (answers.firstOrNull { method.name.substringBefore('-') == it.first } ?: error("Not faked: ${method.name}")).second
            } as T
    }
}
