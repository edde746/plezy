package com.edde746.plezy.app

import com.edde746.plezy.data.connections.ConnectionStore
import com.edde746.plezy.data.connections.StoredConnection
import com.edde746.plezy.jellyfin.FakeResponse
import com.edde746.plezy.jellyfin.JellyfinTestServer
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.net.NetworkState
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.profiles.BootRoute
import com.edde746.plezy.profiles.LocalProfile
import com.edde746.plezy.profiles.ProfileConnection
import com.edde746.plezy.profiles.ProfileConnectionRegistry
import com.edde746.plezy.profiles.ProfileIdentity
import com.edde746.plezy.secrets.MemorySecretStore
import com.edde746.plezy.settings.AppLocale
import com.edde746.plezy.settings.AppSettings
import com.edde746.plezy.settings.ProfileSettings
import com.edde746.plezy.strings.InterfaceLocale
import com.edde746.plezy.strings.SystemLanguageSetting
import com.edde746.plezy.strings.T
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class RootSessionTest {
    @Test
    fun aFreshInstallShowsTheSignInOnceTheDatabaseIsOpenAndCloseEndsIt() = runTest {
        val startup = Startup(backgroundScope, Duration.ZERO)
        val root = RootSession(testGraph(), FakeAppPlatform(), startup)
        runCurrent()

        val main = assertIs<RootScreen.Main>(root.screen.value)
        assertEquals(listOf<Route>(Route.SignIn), main.app.navigator.backStack.value)
        assertEquals(StartupUiState(null, null), startup.state.value)

        root.close()
        assertNull(root.app)
    }

    @Test
    fun aFreshInstallEntersAtTheSignIn() = runTest {
        val root = RootSession(testGraph(), FakeAppPlatform(), Startup(backgroundScope, Duration.ZERO))
        runCurrent()

        val main = assertIs<RootScreen.Main>(root.screen.value)
        assertEquals(BootRoute.SIGN_IN, main.entry)
        assertEquals(false, main.recoveryRequired)
        root.close()
    }

    @Test
    fun startupAndTheRunningSessionUseTheDevicesInterfaceScale() = runTest {
        suspend fun checkScale(os: String, factor: FormFactor, car: Boolean, initial: Double, updated: Double) {
            val data = testData()
            data.deviceSettings.set(AppSettings.tvUiScalePercent, 75)
            data.deviceSettings.set(AppSettings.automotiveUiScale, 1.8)
            data.deviceSettings.set(AppSettings.forceTvMode, true)
            val platform = object : AppPlatform by FakeAppPlatform(formFactor = factor, appleTv = os == "tvOS") {
                override val device = DeviceIdentity(os, "1", null, null, isTv = factor == FormFactor.TV)
                override val automotive = car
            }
            val root = RootSession(testGraph(data), platform, Startup(backgroundScope, Duration.ZERO))
            try {
                runCurrent()
                val app = assertIs<RootScreen.Main>(root.screen.value).app
                assertEquals(initial, root.startupAppearance.value?.uiScale)
                assertEquals(initial, app.appearance.value.uiScale)
                data.deviceSettings.set(AppSettings.tvUiScalePercent, 125)
                runCurrent()
                assertEquals(updated, app.appearance.value.uiScale)
                assertEquals(if (car) 1.0 else updated, app.appearance.value.tvUiScale)
            } finally {
                root.close()
            }
        }
        checkScale("Android", FormFactor.TV, car = false, initial = 0.75, updated = 1.25)
        checkScale("Android", FormFactor.HANDHELD, car = false, initial = 1.0, updated = 1.0)
        checkScale("Android", FormFactor.HANDHELD, car = true, initial = 1.8, updated = 1.8)
        checkScale("tvOS", FormFactor.TV, car = false, initial = 0.75, updated = 1.25)
        checkScale("iOS", FormFactor.HANDHELD, car = false, initial = 1.0, updated = 1.0)
        checkScale("Linux", FormFactor.DESKTOP, car = false, initial = 1.0, updated = 1.0)
    }

    @Test
    fun aLinkTheAppDoesNotOpenIsDropped() = runTest {
        val platform = FakeAppPlatform()
        val root = RootSession(testGraph(), platform, Startup(backgroundScope, Duration.ZERO))
        runCurrent()

        root.openUrl("plezy://play?type=movie&tmdb=603")

        val main = assertIs<RootScreen.Main>(root.screen.value)
        assertEquals(listOf<Route>(Route.SignIn), main.app.navigator.backStack.value)
        assertEquals(emptyList(), platform.opened)
        root.close()
    }

    @Test
    fun aLinkHandedOverWhileTheAppIsPreparedElsewhereReachesTheApp() = runTest {
        val root = RootSession(testGraph(), FakeAppPlatform(), Startup(backgroundScope, Duration.ZERO), StandardTestDispatcher(testScheduler))
        root.openUrl("plezy://not-a-link")
        runCurrent()

        val main = assertIs<RootScreen.Main>(root.screen.value)
        assertEquals(T.deepLinks.invalid, main.app.links.message.value)
        root.close()
    }

    @Test
    fun theStoredLanguageShowsFromTheFirstFrameAndAPickSwitchesTheRunningApp() = runTest {
        InterfaceLocale.setSystemLanguages(listOf("en-US"))
        val data = testData()
        data.deviceSettings.set(AppSettings.appLocale, AppLocale.DE.storedName)
        val root = RootSession(testGraph(data), FakeAppPlatform(), Startup(backgroundScope, Duration.ZERO))
        runCurrent()

        assertIs<RootScreen.Main>(root.screen.value)
        assertEquals("de-US", InterfaceLocale.tag.value, "German under the system's region")
        assertEquals("Abspielen", T.common.play)

        data.deviceSettings.set(AppSettings.appLocale, AppLocale.ZH_HANT.storedName)
        runCurrent()
        assertEquals("zh-Hant-US", InterfaceLocale.tag.value)
        // Reset: the device's languages again.
        data.deviceSettings.reset(AppSettings.appLocale)
        runCurrent()
        assertEquals("en-US", InterfaceLocale.tag.value)
        root.close()
    }

    @Test
    fun aStoredLanguageThisBuildDoesNotKnowIsEnglishNotTheDevices() = runTest {
        InterfaceLocale.setSystemLanguages(listOf("fr-FR"))
        val data = testData()
        data.deviceSettings.set(AppSettings.appLocale, "tlh")
        val root = RootSession(testGraph(data), FakeAppPlatform(), Startup(backgroundScope, Duration.ZERO))
        runCurrent()

        assertEquals("en-FR", InterfaceLocale.tag.value)
        assertEquals("Play", T.common.play)
        root.close()
    }

    /**
     * Where the system keeps the app's language (Android 13+): one set there while the app was closed wins over the stored
     * one; one set there while it runs, System default too, is stored; a pick in the app is written there.
     */
    @Test
    fun aLanguageSetInTheSystemsSettingsWinsAndAPickInTheAppIsWrittenThere() = runTest {
        InterfaceLocale.setSystemLanguages(listOf("en-US"))
        val setting = object : SystemLanguageSetting {
            override var tag: String? = "fr"
        }
        InterfaceLocale.systemSetting = setting
        val data = testData()
        data.deviceSettings.set(AppSettings.appLocale, AppLocale.DE.storedName)
        val root = RootSession(testGraph(data), FakeAppPlatform(), Startup(backgroundScope, Duration.ZERO))
        runCurrent()
        assertEquals("fr-US", InterfaceLocale.tag.value)

        setting.tag = null
        InterfaceLocale.followSystemSetting()
        runCurrent()
        assertEquals("en-US", InterfaceLocale.tag.value)
        assertNull(data.deviceSettings.value(AppSettings.appLocale), "System default in the system's settings clears the stored language")

        data.deviceSettings.set(AppSettings.appLocale, AppLocale.JA.storedName)
        runCurrent()
        assertEquals("ja", setting.tag)
        assertEquals("ja-US", InterfaceLocale.tag.value)
        root.close()
    }

    @Test
    fun withANetworkTheMainScreenShowsWhileTheStartupBindWaitsForTheServer() = runTest {
        val answering = CompletableDeferred<Unit>()
        val server = JellyfinTestServer(handler = {
            answering.await()
            FakeResponse(503)
        })
        val root = RootSession(signedInGraph(server), FakeAppPlatform(), Startup(backgroundScope, Duration.ZERO))
        runCurrent()

        val main = assertIs<RootScreen.Main>(root.screen.value)
        assertEquals(BootRoute.MAIN, main.entry)
        assertTrue(main.app.profiles.bindState.value.binding, "the bind goes on under the app")

        answering.complete(Unit)
        main.app.profiles.bindState.first { !it.binding }
        root.close()
    }

    @Test
    fun withANetworkAFirstStartKeepsTheSplashUntilTheServersAnswerForLiveTv() = runTest {
        val answering = CompletableDeferred<Unit>()
        val server = JellyfinTestServer(handler = {
            answering.await()
            FakeResponse(503)
        })
        val root = RootSession(signedInGraph(server, liveTvKept = false), FakeAppPlatform(), Startup(backgroundScope, Duration.ZERO))
        runCurrent()
        assertEquals(RootScreen.Starting, root.screen.value)

        // The server can't be reached: no Live TV shows, and the app starts.
        answering.complete(Unit)
        val main = assertIs<RootScreen.Main>(root.screen.first { it is RootScreen.Main })
        assertEquals(BootRoute.MAIN, main.entry)
        root.close()
    }

    @Test
    fun withoutANetworkTheSplashWaitsForTheStartupBindUpToTheCap() = runTest {
        val server = JellyfinTestServer(handler = { awaitCancellation() })
        val graph = signedInGraph(server)
        graph.setNetwork(NetworkState.OFFLINE)
        val root = RootSession(graph, FakeAppPlatform(), Startup(backgroundScope, Duration.ZERO))
        runCurrent()
        assertEquals(RootScreen.Starting, root.screen.value)

        advanceTimeBy(NO_NETWORK_STARTUP_BIND + 1.milliseconds)
        val main = assertIs<RootScreen.Main>(root.screen.value)
        assertEquals(BootRoute.MAIN, main.entry)
        root.close()
    }

    @Test
    fun aPlayLinkThatStartsTheAppPlaysOnceTheServersAnswer() = runTest {
        for (url in listOf("plezy://play?server=machine-1&id=movie-1", "plezy://play?content_id=plezy_machine-1_movie-1")) {
            val answering = CompletableDeferred<Unit>()
            val server = JellyfinTestServer(handler = { request ->
                answering.await()
                when {
                    request.path == "/Users/user-1" || request.path == "/Users/Me" ->
                        FakeResponse(200, """{"Id":"user-1","Name":"edde","Policy":{"IsAdministrator":false}}""")
                    request.path == "/UserViews" ->
                        FakeResponse(200, """{"Items":[{"Id":"lib-movies","Name":"Movies","CollectionType":"movies","Type":"CollectionFolder"}]}""")
                    request.path == "/Items/movie-1" -> FakeResponse(200, """{"Id":"movie-1","Type":"Movie","Name":"Heat","MediaSources":$SOURCES}""")
                    request.path == "/Items/movie-1/PlaybackInfo" -> FakeResponse(200, """{"PlaySessionId":"play-1","MediaSources":$SOURCES}""")
                    else -> FakeResponse(404)
                }
            })
            val platform = FakeAppPlatform()
            val root = RootSession(signedInGraph(server), platform, Startup(backgroundScope, Duration.ZERO), StandardTestDispatcher(testScheduler))
            root.openUrl(url)
            runCurrent()
            val main = assertIs<RootScreen.Main>(root.screen.value)
            assertTrue(main.app.profiles.bindState.value.binding, "the servers are still connecting")

            answering.complete(Unit)
            advanceTimeBy(5.seconds)
            assertEquals("machine-1:movie-1", main.app.player.value?.request?.globalKey, url)
            assertEquals(Route.Player, main.app.navigator.backStack.value.last(), url)
            root.close()
        }
    }

    /**
     * A graph whose active profile is bound to one Jellyfin user of [server]; with [liveTvKept], its servers' Live TV
     * answer from an earlier start is kept.
     */
    private suspend fun TestScope.signedInGraph(server: JellyfinTestServer, liveTvKept: Boolean = true): AppGraph {
        val data = testData()
        val secrets = MemorySecretStore()
        val connection = server.connection()
        ConnectionStore(data, secrets).upsert(StoredConnection(connection.id, connection.kind, connection.toConfigJson(), connection.createdAt))
        data.profiles.upsert(LocalProfile(id = "profile-1", displayName = "Me", createdAt = 0))
        ProfileConnectionRegistry(data, secrets).upsert(
            ProfileConnection(profileId = "profile-1", connectionId = connection.id, userIdentifier = "user-1"),
            makeDefault = true,
        )
        ProfileIdentity(data).setActiveProfileId("profile-1")
        if (liveTvKept) data.profileSettings.set("profile-1", ProfileSettings.liveTvOffered, false)
        return testGraph(data, http = server.http, secrets = secrets)
    }

    @AfterTest
    fun resetLanguage() {
        InterfaceLocale.systemSetting = null
        InterfaceLocale.setChosen(null)
        InterfaceLocale.setSystemLanguages(listOf("en"))
    }

    private companion object {
        const val SOURCES = """[{"Id":"src-1","Container":"mkv","SupportsDirectPlay":true,"MediaStreams":[{"Index":0,"Type":"Video"}]}]"""
    }
}
