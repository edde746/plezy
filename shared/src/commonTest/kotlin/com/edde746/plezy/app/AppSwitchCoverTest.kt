package com.edde746.plezy.app

import com.edde746.plezy.data.LocalData
import com.edde746.plezy.data.TestClock
import com.edde746.plezy.data.connections.ConnectionStore
import com.edde746.plezy.data.inMemoryDatabase
import com.edde746.plezy.data.connections.StoredConnection
import com.edde746.plezy.jellyfin.FakeResponse
import com.edde746.plezy.jellyfin.JellyfinTestServer
import com.edde746.plezy.links.DeepLink
import com.edde746.plezy.profiles.LocalProfile
import com.edde746.plezy.profiles.Profile
import com.edde746.plezy.profiles.ProfileConnection
import com.edde746.plezy.profiles.ProfileConnectionRegistry
import com.edde746.plezy.profiles.ProfileIdentity
import com.edde746.plezy.profiles.ProfileSwitchResult
import com.edde746.plezy.secrets.MemorySecretStore
import com.edde746.plezy.strings.T
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * "Switching profile…" covers the app from a switch's commit until the screens are the active profile's, however the
 * switch started (the menu, a link) and however it ends (switched, rolled back, superseded, cancelled): no state the UIs
 * draw shows the last profile's screens, or the next one's restarting, uncovered.
 */
class AppSwitchCoverTest {
    /** The second profile's server answers once [held] completes; until then it holds every request. */
    private var held = CompletableDeferred<Unit>()

    /** How the second profile's server answers its user. */
    private var secondUser = FakeResponse(200, """{"Id":"user-1","Name":"edde","Policy":{"IsAdministrator":false}}""")

    private val server = JellyfinTestServer(
        handler = { request ->
            if (request.url.host == "jf2.local") held.await()
            when (request.path) {
                "/Users/user-1", "/Users/Me" -> if (request.url.host == "jf2.local") secondUser else FakeResponse(200, """{"Id":"user-1","Name":"edde","Policy":{"IsAdministrator":false}}""")
                "/UserViews" -> FakeResponse(200, """{"Items":[{"Id":"lib-movies","Name":"Movies","CollectionType":"movies","Type":"CollectionFolder"}]}""")
                "/UserItems/Resume", "/Shows/NextUp", "/Items/Latest" -> FakeResponse(200, """{"Items":[]}""")
                else -> FakeResponse(404)
            }
        },
    )

    /** What the UIs draw at each change: the screens' session, whether the cover is up, the active profile. */
    private data class Drawn(val count: Int, val covered: Boolean, val active: String?)

    private fun TestScope.drawn(app: AppSession): List<Drawn> {
        val drawn = mutableListOf<Drawn>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            combine(app.profileSession, app.profiles.activeId) { session, active -> Drawn(session.count, session.covered, active) }.collect { drawn += it }
        }
        return drawn
    }

    /**
     * Once the cover first went up, nothing shows uncovered until the screens of the profile active at the end are
     * there: every uncovered state from then on is the last session's, of [active].
     */
    private fun List<Drawn>.coveredUntilTheEnd(active: String) {
        val from = indexOfFirst { it.covered }
        assertTrue(from >= 0, "the cover never went up: $this")
        val last = last()
        assertEquals(Drawn(last.count, covered = false, active), last)
        val uncovered = drop(from).filter { !it.covered }
        assertTrue(uncovered.all { it.count == last.count && it.active == active }, "shown uncovered: $this")
    }

    @Test
    fun aLinksSwitchIsCoveredFromItsCommitUntilTheNextProfilesScreensAreThere() = runTest {
        val app = app()
        val drawn = drawn(app)

        app.links.open(DeepLink.Open("profile-2").toUrl())
        app.profiles.activeId.first { it == "profile-2" }
        advanceTimeBy(3.seconds)
        assertTrue(app.profileSession.value.covered, "held on its server, the switch covers the app")

        held.complete(Unit)
        assertTrue(app.awaitScreensFor("profile-2"))
        drawn.coveredUntilTheEnd("profile-2")
        app.close()
    }

    @Test
    fun aFailedSwitchIsCoveredUntilTheRestoredProfilesScreensAreThere() = runTest {
        secondUser = FakeResponse(500)
        held.complete(Unit)
        val app = app()
        val drawn = drawn(app)

        app.userMenu.switchTo("profile-2")
        app.userMenu.state.first { it.message != null }
        assertTrue(app.awaitScreensFor("profile-1"))

        assertEquals(T.errors.failedToSwitchProfile("Other"), app.userMenu.state.value.message)
        drawn.coveredUntilTheEnd("profile-1")
        app.close()
    }

    @Test
    fun aSwitchThatFailsAfterASecondOneBeganIsCoveredUntilTheSecondProfilesScreens() = runTest {
        secondUser = FakeResponse(500)
        val app = app()
        app.graph.data.profiles.upsert(LocalProfile(id = "profile-3", displayName = "Third", createdAt = 0))
        val third = app.profiles.profiles.first { all -> all.any { it.id == "profile-3" } }.single { it.id == "profile-3" }
        val drawn = drawn(app)

        val first = async { app.profiles.switchProfile(profile(app, "profile-2")) { _, _ -> null } }
        app.profiles.activeId.first { it == "profile-2" }
        advanceTimeBy(1.seconds)
        val second = async { app.profiles.switchProfile(third) { _, _ -> null } }
        runCurrent()
        held.complete(Unit)

        assertEquals(ProfileSwitchResult.SWITCHED, second.await())
        assertEquals(ProfileSwitchResult.CANCELLED, first.await())
        assertTrue(app.awaitScreensFor("profile-3"))
        drawn.coveredUntilTheEnd("profile-3")
        app.close()
    }

    @Test
    fun aSwitchCancelledWhileItsServerHoldsItEndsItsCoverOnceTheScreensAreThere() = runTest {
        val app = app()
        val drawn = drawn(app)

        val switch = launch { app.profiles.switchProfile(profile(app, "profile-2")) { _, _ -> null } }
        app.profiles.activeId.first { it == "profile-2" }
        advanceTimeBy(1.seconds)
        switch.cancel()
        held.complete(Unit)

        assertTrue(app.awaitScreensFor("profile-2"))
        assertFalse(app.profileSession.value.covered)
        drawn.coveredUntilTheEnd("profile-2")
        app.close()
    }

    @Test
    fun aSwitchBackAndForthNeverShowsTheScreensOfTheProfileInBetween() = runTest {
        val app = app()
        val drawn = drawn(app)

        val there = async { app.profiles.switchProfile(profile(app, "profile-2")) { _, _ -> null } }
        app.profiles.activeId.first { it == "profile-2" }
        val back = async { app.profiles.switchProfile(profile(app, "profile-1")) { _, _ -> null } }
        runCurrent()
        held.complete(Unit)

        assertEquals(ProfileSwitchResult.SWITCHED, back.await())
        there.await()
        assertTrue(app.awaitScreensFor("profile-1"))
        drawn.coveredUntilTheEnd("profile-1")
        app.close()
    }

    @Test
    fun aRestartThatFailedKeepsTheCoverWithRetryUntilARetryBringsTheScreens() = runTest {
        held.complete(Unit)
        val driver = FailingDriver { false }
        val app = app(driver)
        val drawn = drawn(app)
        driver.failing = { it.startsWith("DELETE FROM api_cache WHERE pinned = 0") }

        assertEquals(ProfileSwitchResult.SWITCHED, app.profiles.switchProfile(profile(app, "profile-2")) { _, _ -> null })
        app.profileSession.first { it.failed }
        advanceTimeBy(10.seconds)
        assertTrue(app.profileSession.value.covered, "the last profile's screens stay covered")
        assertTrue(app.profileSession.value.failed)

        driver.failing = { false }
        app.retryRestart()
        assertFalse(app.profileSession.value.failed, "no Retry while retrying")
        assertTrue(app.awaitScreensFor("profile-2"))
        assertEquals(ProfileSession(app.profileSession.value.count, covered = false, failed = false), app.profileSession.value)
        drawn.coveredUntilTheEnd("profile-2")
        app.close()
    }

    private fun profile(app: AppSession, id: String): Profile = app.profiles.profiles.value.single { it.id == id }

    /**
     * profile-1 active with a Jellyfin server that answers, its libraries loaded; profile-2 ("Other") with a server of
     * its own on another machine (`jf2.local`), which answers as [held] and [secondUser] say.
     */
    private suspend fun TestScope.app(driver: FailingDriver? = null): AppSession {
        val data = driver?.let { failing ->
            val clock = TestClock()
            LocalData({ schema -> failing.open(inMemoryDatabase().createDriver(schema)) }, { clock.now }, StandardTestDispatcher(testScheduler), {}, null)
        } ?: testData()
        val secrets = MemorySecretStore()
        val first = server.connection()
        val second = first.copy(id = "machine-2/user-1", baseUrl = "http://jf2.local:8096", serverMachineId = "machine-2", serverName = "machine-2")
        data.profiles.upsert(LocalProfile(id = "profile-1", displayName = "Me", createdAt = 0))
        data.profiles.upsert(LocalProfile(id = "profile-2", displayName = "Other", createdAt = 0))
        for ((profile, connection) in listOf("profile-1" to first, "profile-2" to second)) {
            ConnectionStore(data, secrets).upsert(StoredConnection(connection.id, connection.kind, connection.toConfigJson(), connection.createdAt))
            ProfileConnectionRegistry(data, secrets).upsert(ProfileConnection(profileId = profile, connectionId = connection.id, userIdentifier = "user-1"), makeDefault = true)
        }
        ProfileIdentity(data).setActiveProfileId("profile-1")
        val app = AppSession(testGraph(data, http = server.http, secrets = secrets, survives = driver != null), FakeAppPlatform())
        app.primed = true
        app.servers.libraries.state.first { it.hasLoaded }
        app.profiles.profiles.first { all -> all.any { it.id == "profile-2" } }
        return app
    }
}
