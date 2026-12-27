package com.edde746.plezy.app

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlCursor
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlPreparedStatement
import com.edde746.plezy.crash.FailureBoundary
import com.edde746.plezy.crash.StartupPhase
import com.edde746.plezy.data.LocalData
import com.edde746.plezy.data.TestClock
import com.edde746.plezy.data.connections.ConnectionStore
import com.edde746.plezy.data.inMemoryDatabase
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.profiles.BootRoute
import com.edde746.plezy.profiles.homeUser
import com.edde746.plezy.profiles.plexHomeProfileId
import com.edde746.plezy.profiles.ProfileConnection
import com.edde746.plezy.profiles.ProfileConnectionRegistry
import com.edde746.plezy.profiles.ProfileIdentity
import com.edde746.plezy.profiles.jellyfin
import com.edde746.plezy.profiles.local
import com.edde746.plezy.profiles.mediaBrowser
import com.edde746.plezy.profiles.plexAccount
import com.edde746.plezy.profiles.stored
import com.edde746.plezy.secrets.LockedKeyring
import com.edde746.plezy.secrets.MemorySecretStore
import com.edde746.plezy.secrets.SecretStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class StartupRoutingTest {
    @Test
    fun aDatabaseThatFailsToOpenShowsTheStartupFailureAndRetryStartsAgain() = runTest {
        val driver = FailingDriver { true }
        val graph = graph(driver)
        val startup = Startup(backgroundScope, Duration.ZERO)
        val root = RootSession(graph, FakeAppPlatform(), startup)
        runCurrent()

        val failed = assertIs<RootScreen.Failed>(root.screen.value)
        assertEquals(StartupPhase.DATABASE, failed.record.phase)
        assertEquals(failed.record, graph.startupFailures.pending)
        assertEquals(StartupUiState(null, null), startup.state.value)

        driver.failing = { false }
        root.retry()
        runCurrent()
        val main = assertIs<RootScreen.Main>(root.screen.value)
        assertEquals(BootRoute.SIGN_IN, main.entry)
        root.close()
    }

    @Test
    fun aSettingThatCanNotBeReadAfterTheOpenShowsTheStartupFailureAndRetryStartsAgain() = runTest {
        // The open succeeds; the stored settings' reads after it fail.
        val driver = FailingDriver { sql -> "FROM device_setting" in sql }
        val graph = graph(driver)
        val startup = Startup(backgroundScope, Duration.ZERO)
        val root = RootSession(graph, FakeAppPlatform(), startup)
        runCurrent()

        val failed = assertIs<RootScreen.Failed>(root.screen.value)
        assertEquals(StartupPhase.PREFERENCES, failed.record.phase)
        assertEquals(failed.record, graph.startupFailures.pending)
        assertEquals(StartupUiState(null, null), startup.state.value)

        driver.failing = { false }
        root.retry()
        runCurrent()
        val main = assertIs<RootScreen.Main>(root.screen.value)
        assertEquals(BootRoute.SIGN_IN, main.entry)
        root.close()
    }

    @Test
    fun aFailureLoadingTheConnectionsGoesToTheSignInInsteadOfLeavingTheSplash() = runTest {
        val driver = FailingDriver { sql -> "connections" in sql }
        val root = RootSession(graph(driver), FakeAppPlatform(), Startup(backgroundScope, Duration.ZERO))
        runCurrent()

        val main = assertIs<RootScreen.Main>(root.screen.value)
        assertEquals(BootRoute.SIGN_IN, main.entry)
        assertEquals(listOf<Route>(Route.SignIn), main.app.navigator.backStack.value)
        root.close()
    }

    /** The account reads as gone once its server's token does, and the app would greet the device as a new one. */
    @Test
    fun aKeyringLockedSinceTheStartReadItNeverLeadsToTheSignIn() = runTest {
        for (hides in listOf(false, true)) {
            val keyring = LockedKeyring()
            // The start's check reads for certain: the keyring locks at the first plain read of a sign-in after it.
            val locking = object : SecretStore by keyring {
                override suspend fun get(key: String): ByteArray? {
                    if (key.startsWith("connection.")) keyring.locked = true
                    return keyring.get(key)
                }
            }
            val graph = graph(FailingDriver { false }, locking)
            ConnectionStore(graph.data, keyring).upsert(plexAccount().stored())
            keyring.hides = hides
            val root = RootSession(graph, FakeAppPlatform(), Startup(backgroundScope, Duration.ZERO))
            runCurrent()

            assertEquals(StartupPhase.CREDENTIALS, assertIs<RootScreen.Failed>(root.screen.value).record.phase)
            assertNull(root.app)
            root.close()
        }
    }

    /** A keyring gone for good: one server signed in to anew, the other's sign-in stays for when it can be read. */
    @Test
    fun aKeyringGoneForGoodLetsTheUserSignInAgainAndKeepsWhatWasStored() = runTest {
        val keyring = LockedKeyring()
        val graph = graph(FailingDriver { false }, keyring)
        val connections = ConnectionStore(graph.data, keyring)
        val first = jellyfin()
        val second = jellyfin(machineId = "jf-other", userId = "user-b")
        connections.upsert(first.stored())
        connections.upsert(second.stored())
        val bindings = ProfileConnectionRegistry(graph.data, keyring)
        for ((profileId, connection) in listOf("me" to first, "kids" to second)) {
            graph.data.profiles.upsert(local(profileId, pin = "1234"))
            bindings.upsert(ProfileConnection(profileId, connection.id, userIdentifier = connection.userId))
        }
        ProfileIdentity(graph.data).setActiveProfileId("me")
        keyring.gone = true
        val root = RootSession(graph, FakeAppPlatform(), Startup(backgroundScope, Duration.ZERO))
        suspend fun RootSession.shown() = screen.first { it !is RootScreen.Starting }
        assertIs<RootScreen.Failed>(root.shown())

        root.signInAgain()
        val offered = assertIs<RootScreen.Main>(root.shown())
        assertEquals(BootRoute.SIGN_IN, offered.entry)
        // Back: the failure screen again, with nothing changed.
        offered.app.onboarding.leaveSignIn!!.invoke()
        assertIs<RootScreen.Failed>(root.screen.value)

        root.signInAgain()
        val app = assertIs<RootScreen.Main>(root.shown()).app
        app.profiles.checkWritable()
        app.profiles.restoreMediaBrowserConnection(jellyfin(token = "new-token"))
        val other = jellyfin(machineId = "jf-guest", userId = "user-c")
        app.profiles.restoreMediaBrowserConnection(other)
        app.onboarding.connectionAdded(Route.SignIn, pickProfile = false)
        // The profile last active has a PIN, which a sign-in doesn't stand in for.
        assertEquals(listOf<Route>(Route.ProfilePicker(required = true)), app.navigator.backStack.value)
        // Nobody else's server goes to a profile there already: the new one got its own.
        assertEquals(listOf(first.id), bindings.bindingsForProfile("me").map { it.connectionId })
        assertEquals(1, bindings.bindingsForConnection(other.id).count { it.profileId !in setOf("me", "kids") })
        root.close()

        val restarted = RootSession(graph, FakeAppPlatform(), Startup(backgroundScope, Duration.ZERO))
        val main = assertIs<RootScreen.Main>(restarted.shown())
        // The screens show what was signed in to anew beside the one that still can't be read.
        val shown = main.app.servers.connections.observe().first().associate { it.id to it.mediaBrowser()?.accessToken }
        assertEquals(mapOf(first.id to "new-token", second.id to "", other.id to other.accessToken), shown)
        restarted.close()

        keyring.serviceReturns()
        assertEquals(listOf("new-token", second.accessToken), listOf(first.id, second.id).map { connections.get(it)?.mediaBrowser()?.accessToken })
    }

    /** Home users only, their server borrowed: with the account unreadable the picker still has a profile to pick. */
    @Test
    fun aSignInOverUnlistedHomeProfilesAloneGetsAProfileToPick() = runTest {
        val keyring = LockedKeyring()
        val graph = graph(FailingDriver { false }, keyring)
        val connections = ConnectionStore(graph.data, keyring)
        connections.upsert(plexAccount().stored())
        connections.upsert(jellyfin().stored())
        val bindings = ProfileConnectionRegistry(graph.data, keyring)
        val home = plexHomeProfileId("plex.account", homeUser().uuid)
        bindings.upsert(ProfileConnection(home, jellyfin().id, userIdentifier = jellyfin().userId))
        keyring.gone = true
        val root = RootSession(graph, FakeAppPlatform(), Startup(backgroundScope, Duration.ZERO))
        suspend fun RootSession.shown() = screen.first { it !is RootScreen.Starting }
        assertIs<RootScreen.Failed>(root.shown())
        root.signInAgain()
        val app = assertIs<RootScreen.Main>(root.shown()).app

        app.profiles.restoreMediaBrowserConnection(jellyfin(token = "new-token"))

        assertEquals(1, app.profiles.profiles.value.size)
        // The Home user keeps its binding for when the account is back.
        assertEquals(2, bindings.bindingsForConnection(jellyfin().id).size)
        root.close()
    }

    @Test
    fun withoutANetworkTheStartupBindCountsOnlyUpToTheCap() = runTest {
        val never = CompletableDeferred<Boolean>()
        val capped = async { awaitStartupBindSettle(hasNetwork = false) { never.await() } }
        val waiting = async { awaitStartupBindSettle(hasNetwork = true) { never.await() } }

        advanceTimeBy(NO_NETWORK_STARTUP_BIND - 1.milliseconds)
        assertFalse(capped.isCompleted)
        advanceTimeBy(2.milliseconds)
        assertTrue(capped.isCompleted)
        assertFalse(capped.await(), "a timeout counts as a failed bind")

        advanceTimeBy(60.seconds)
        assertFalse(waiting.isCompleted, "with a network the bind's outcome waits however long it takes")
        never.complete(true)
        assertTrue(waiting.await())
    }

    @Test
    fun aBindThatSettlesInTimeWithoutANetworkKeepsItsOutcome() = runTest {
        assertTrue(awaitStartupBindSettle(hasNetwork = false) { true })
    }

    @Test
    fun theAppStartsOfflineOnlyWhenTheBindFailedWithNoServerOnline() {
        assertTrue(shouldStartOffline(bindingSucceeded = false, hasOnlineServers = false))
        assertFalse(shouldStartOffline(bindingSucceeded = false, hasOnlineServers = true))
        assertFalse(shouldStartOffline(bindingSucceeded = true, hasOnlineServers = false))
        assertFalse(shouldStartOffline(bindingSucceeded = true, hasOnlineServers = true))
    }

    /** A graph on [driver]'s database whose failures are reported, as the product's are, and whose record is its own. */
    private fun TestScope.graph(driver: FailingDriver, secrets: SecretStore = MemorySecretStore()): AppGraph {
        val clock = TestClock()
        val data = LocalData({ schema -> driver.open(inMemoryDatabase().createDriver(schema)) }, { clock.now }, StandardTestDispatcher(testScheduler), {}, null)
        val files = Path(SystemTemporaryDirectory, "plezy-startup-routing-${Random.nextLong().toULong()}")
        SystemFileSystem.createDirectories(files)
        return AppGraph(
            data = data,
            secrets = secrets,
            flavor = BuildFlavor.SIDELOADED,
            appVersion = "test",
            http = HttpClient(MockEngine { respond("", HttpStatusCode.NotFound) }),
            scope = CoroutineScope(backgroundScope.coroutineContext + Job(backgroundScope.coroutineContext[Job]) + FailureBoundary(crash = false)),
            clock = kotlin.time.Clock.System,
            filesDirectory = files.toString(),
            requestDispatcher = StandardTestDispatcher(testScheduler),
            timeSource = testScheduler.timeSource,
        )
    }
}

/** A database whose statements fail ("database is locked") while [failing] says so of their SQL. */
internal class FailingDriver(var failing: (String) -> Boolean) {
    fun open(driver: SqlDriver): SqlDriver = object : SqlDriver by driver {
        override fun <R> executeQuery(
            identifier: Int?,
            sql: String,
            mapper: (SqlCursor) -> QueryResult<R>,
            parameters: Int,
            binders: (SqlPreparedStatement.() -> Unit)?,
        ): QueryResult<R> {
            check(!failing(sql)) { "database is locked" }
            return driver.executeQuery(identifier, sql, mapper, parameters, binders)
        }

        override fun execute(identifier: Int?, sql: String, parameters: Int, binders: (SqlPreparedStatement.() -> Unit)?): QueryResult<Long> {
            check(!failing(sql)) { "database is locked" }
            return driver.execute(identifier, sql, parameters, binders)
        }
    }
}
