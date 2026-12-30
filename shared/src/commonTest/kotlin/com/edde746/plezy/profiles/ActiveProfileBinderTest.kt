package com.edde746.plezy.profiles

import com.edde746.plezy.backend.HealthStatus
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.plex.tv.jsonResponse
import com.edde746.plezy.jellyfin.JellyfinConnection
import com.edde746.plezy.servers.PlexTvUser
import com.edde746.plezy.settings.AppSettings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Lets the background work run until [condition] holds. */
internal suspend fun TestScope.eventually(condition: suspend () -> Boolean) {
    repeat(200) {
        if (condition()) return
        runCurrent()
        advanceTimeBy(10)
    }
    fail("condition not met")
}

class ActiveProfileBinderTest {
    private val srv1 = ServerId("srv-1")
    private val user = homeUser()
    private val homeId = plexHomeProfileId("plex.account", user.uuid)

    /** The account's Home user, active, with a kept token equal to its stored server's own token. */
    private suspend fun ProfileHarness.activePlexHome(protected: Boolean = false, servers: List<com.edde746.plezy.plex.PlexServer> = listOf(plexServer(accessToken = "home-user-token"))) {
        store(plexAccount(servers = servers))
        cacheHomeUsers("plex.account", homeUser(protected = protected))
        bindings.upsert(ProfileConnection(homeId, "plex.account", "home-user-token", user.uuid))
        identity.setActiveProfileId(homeId)
    }

    /** A local profile, active, bound to the Plex account as the Home user with [token]. */
    private suspend fun ProfileHarness.activeLocalPlex(token: String?, servers: List<com.edde746.plezy.plex.PlexServer> = emptyList()) {
        store(plexAccount(servers = servers))
        data.profiles.upsert(local("local-a"))
        bindings.upsert(ProfileConnection("local-a", "plex.account", token, user.uuid))
        identity.setActiveProfileId("local-a")
    }

    private suspend fun ProfileHarness.activeLocalJellyfin(health: HealthStatus, jf: JellyfinConnection = jellyfin()) {
        store(jf)
        mediaBrowser.health[jf.id] = health
        data.profiles.upsert(local("local-a"))
        bindings.upsert(ProfileConnection("local-a", jf.id, jf.accessToken, jf.userId))
        identity.setActiveProfileId("local-a")
    }

    private val srv2 = ServerId("srv-2")

    /** The Home user with two stored servers, the second answering after [slow]; plex.tv lists the same two. */
    private suspend fun ProfileHarness.twoServersOneSlow(slow: Duration) {
        activePlexHome(servers = listOf(plexServer("srv-1", "home-user-token"), plexServer("srv-2", "home-user-token")))
        plex.answersAfter[srv2] = slow
        plexTv = { plexTvAnswer(it, resourcesBody = resources(serverJson("srv-1", "home-user-token"), serverJson("srv-2", "home-user-token"))) }
    }

    @Test
    fun aNameGivenLaterReplacesTheOneThatStoodInOnTheConnectedServerAndTheStoredOne() = profileTest { h ->
        fun listed(id: String, name: String) =
            serverJson(id, "home-user-token").replace(""""name":"$id"""", """"name":"$name","device":"DESKTOP-1"""")
        var name = ""
        h.plexTv = { plexTvAnswer(it, resourcesBody = resources(listed("srv-1", name), listed("srv-2", ""))) }
        h.activePlexHome(servers = emptyList())
        assertTrue(h.startAndSettle())
        assertEquals(setOf(srv1, srv2), h.manager.visibleServerIds)
        suspend fun stored() = h.connections.get("plex.account")!!.plexAccount()!!.servers.map { it.name }
        eventually { stored() == listOf("DESKTOP-1", "DESKTOP-1") }

        name = "Living Room"
        h.services.refreshPlexServers("plex.account")

        eventually { h.manager.serverDisplayName(srv1) == "Living Room" }
        assertEquals("DESKTOP-1", h.manager.serverDisplayName(srv2))
        assertEquals(listOf("Living Room", "DESKTOP-1"), stored())
        assertEquals(2, h.plex.created, "the connected clients are kept")
    }

    @Test
    fun aSlowServerIsWaitedForOnceAndConnectsOnce() = profileTest { h ->
        h.twoServersOneSlow(12.seconds)
        val started = testScheduler.currentTime

        assertTrue(h.startAndSettle())
        assertTrue(testScheduler.currentTime - started < 8_000, "settled after ${testScheduler.currentTime - started} ms")
        assertEquals(setOf(srv1), h.manager.visibleServerIds)

        advanceTimeBy(12.seconds)
        runCurrent()
        assertEquals(listOf(srv1, srv2), h.plex.raced, "plex.tv listing the same servers starts no connect anew")
        assertTrue(h.manager.isServerOnline(srv2))
        assertEquals(setOf(srv1, srv2), h.manager.visibleServerIds)
    }

    @Test
    fun slowPlexAndJellyfinServersHoldTheBindForSecondsOnlyAndShowOnceTheyAnswer() = profileTest { h ->
        h.twoServersOneSlow(8.seconds)
        val jf = jellyfin()
        h.store(jf)
        h.bindings.upsert(ProfileConnection(homeId, jf.id, jf.accessToken, jf.userId))
        h.mediaBrowser.healthDelay[jf.id] = 9.seconds
        val started = testScheduler.currentTime

        assertTrue(h.startAndSettle())
        assertTrue(testScheduler.currentTime - started < 8_000, "settled after ${testScheduler.currentTime - started} ms")
        assertEquals(setOf(srv1), h.manager.visibleServerIds)

        advanceTimeBy(9.seconds)
        runCurrent()
        assertEquals(setOf(srv1, srv2, ServerId("jf-machine")), h.manager.visibleServerIds)
    }

    @Test
    fun serversThatNeverAnswerHoldTheStartForSecondsOnlyAndAreTriedAgain() = profileTest { h ->
        h.twoServersOneSlow(Duration.INFINITE)
        h.plex.answersAfter[srv1] = Duration.INFINITE
        val started = testScheduler.currentTime

        assertFalse(h.startAndSettle())
        assertTrue(testScheduler.currentTime - started <= 16_000, "settled after ${testScheduler.currentTime - started} ms")

        h.plex.answersAfter.clear()
        advanceTimeBy(60.seconds)
        runCurrent()
        assertTrue(h.manager.isServerOnline(srv1) && h.manager.isServerOnline(srv2))
    }

    @Test
    fun aRefusedAccountsLateServerStaysRefused() = profileTest { h ->
        h.activePlexHome(servers = listOf(plexServer("srv-1", "home-user-token"), plexServer("srv-2", "home-user-token")))
        h.plex.answersAfter[srv2] = 12.seconds
        h.plexTv = { jsonResponse("""{"errors":[]}""", 401) }

        h.startAndSettle()
        advanceTimeBy(30.seconds)
        runCurrent()

        assertTrue(srv2 in h.manager.authErrorServerIds)
        assertFalse(h.manager.isServerOnline(srv2))
    }

    @Test
    fun aLocalProfileWithoutConnectionsBindsNoServer() = profileTest { h ->
        h.data.profiles.upsert(local("local-a"))
        h.identity.setActiveProfileId("local-a")

        assertTrue(h.startAndSettle())

        assertEquals(emptySet(), h.manager.visibleServerIds)
    }

    @Test
    fun theServersAreUnsettledUntilTheFirstBindFinishes() = profileTest { h ->
        h.activeLocalJellyfin(HealthStatus.ONLINE)
        // Before the binder starts nothing runs, yet the servers aren't the profile's: Home must not load then.
        assertFalse(h.services.bindState.value.binding)
        assertTrue(h.services.bindState.value.unsettled)

        assertTrue(h.startAndSettle())

        assertFalse(h.services.bindState.value.unsettled)
    }

    @Test
    fun aReachableJellyfinUserShows() = profileTest { h ->
        h.activeLocalJellyfin(HealthStatus.ONLINE)

        assertTrue(h.startAndSettle())

        assertEquals(setOf(ServerId("jf-machine")), h.manager.visibleServerIds)
    }

    @Test
    fun aProfilesServersAreListedInItsOrderWhicheverAnswersFirst() = profileTest { h ->
        // The profile's default binding is Jellyfin; Emby answers its probe first.
        val jellyfin = jellyfin(machineId = "jellyfin-machine")
        val emby = jellyfin(machineId = "emby-machine")
        h.store(jellyfin)
        h.store(emby)
        h.mediaBrowser.healthDelay[jellyfin.id] = 2.seconds
        h.data.profiles.upsert(local("local-a"))
        h.bindings.upsert(ProfileConnection("local-a", jellyfin.id, jellyfin.accessToken, jellyfin.userId))
        h.bindings.upsert(ProfileConnection("local-a", emby.id, emby.accessToken, emby.userId))
        h.identity.setActiveProfileId("local-a")

        assertTrue(h.startAndSettle())

        val order = listOf(ServerId("jellyfin-machine"), ServerId("emby-machine"))
        assertEquals(order, h.manager.serverOrder)
        assertEquals(order, h.manager.onlineServerIds)
        assertEquals(order, h.manager.visibleOnlineClients.keys.toList(), "what every cross-server list fans out over")
    }

    @Test
    fun anUnreachableServerIsAConnectivityOnlyFailure() = profileTest { h ->
        h.activeLocalJellyfin(HealthStatus.OFFLINE)

        assertFalse(h.startAndSettle())

        assertTrue(h.services.bindState.value.connectivityOnlyFailure)
    }

    @Test
    fun aRefusingServerStaysVisibleForItsBanner() = profileTest { h ->
        h.activeLocalJellyfin(HealthStatus.AUTH_ERROR)

        assertTrue(h.startAndSettle())

        assertFalse(h.services.bindState.value.connectivityOnlyFailure)
        assertEquals(setOf(ServerId("jf-machine")), h.manager.visibleServerIds)
    }

    @Test
    fun theFirstBindWaitsForThePickerWhenAskedToOnOpen() = profileTest { h ->
        h.activeLocalJellyfin(HealthStatus.ONLINE)
        h.data.profiles.upsert(local("local-b"))
        h.data.deviceSettings.set(AppSettings.requireProfileSelectionOnOpen, true)

        h.services.start()
        assertEquals(BootRoute.PICK_PROFILE, h.services.bootRoute())
        assertTrue(h.services.awaitBindingSettle())
        assertEquals(emptyList(), h.manager.registeredServerIds)
        assertTrue(h.services.bindState.value.awaitsPick)

        assertEquals(ProfileSwitchResult.SWITCHED, h.services.switchProfile(h.services.active.value!!, h.pinPrompt))
        assertFalse(h.services.bindState.value.awaitsPick)
        assertEquals(setOf(ServerId("jf-machine")), h.manager.visibleServerIds)
    }

    @Test
    fun aProfileALaunchLinkNamesIsActivatedInPlaceOfThePickerAndThePreviousProfile() = profileTest { h ->
        h.activeLocalJellyfin(HealthStatus.ONLINE)
        h.data.profiles.upsert(local("local-b"))
        h.data.deviceSettings.set(AppSettings.requireProfileSelectionOnOpen, true)
        val settled = mutableListOf<Boolean>()

        h.services.start(startupProfile = { profiles -> profiles.single { it.id == "local-b" } }, settleStartupProfile = { settled += it })

        assertEquals(BootRoute.MAIN, h.services.bootRoute())
        assertEquals("local-b", h.services.active.value?.id)
        assertEquals(listOf(true), settled)
    }

    @Test
    fun aColdStartBindsTheKeptTokenAtOnceThenAppliesPlexTvsAnswer() = profileTest { h ->
        val gate = CompletableDeferred<Unit>()
        h.plexTv = {
            gate.await()
            plexTvAnswer(it)
        }
        h.activePlexHome()

        assertTrue(h.startAndSettle())
        assertEquals("home-user-token", h.plex.clients.getValue(srv1).token)
        assertTrue(h.requestsTo("/switch").isEmpty())

        gate.complete(Unit)

        eventually { h.plex.clients.getValue(srv1).token == "server-token" }
        eventually { h.connections.get("plex.account")?.plexAccount()?.servers?.single()?.accessToken == "server-token" }
    }

    @Test
    fun plexTvUnreachableBindsTheStoredServers() = profileTest { h ->
        h.plexTv = { throw IOException("DNS failed") }
        h.activePlexHome()

        assertTrue(h.startAndSettle())

        assertEquals(listOf(srv1), h.manager.onlineServerIds)
    }

    @Test
    fun plexTvServerErrorKeepsTheStoredServersWhenOneOfThemIsOffline() = plexTvOutageKeepsTheStoredServers(status = 503)

    @Test
    fun plexTvRateLimitKeepsTheStoredServersWhenOneOfThemIsOffline() = plexTvOutageKeepsTheStoredServers(status = 429)

    @Test
    fun aGarbledPlexTvAnswerKeepsTheStoredServersWhenOneOfThemIsOffline() = plexTvOutageKeepsTheStoredServers(status = 200)

    /** plex.tv answers every request with an empty object and [status]; the second stored server is unreachable. */
    private fun plexTvOutageKeepsTheStoredServers(status: Int) = profileTest { h ->
        h.plexTv = { jsonResponse("{}", status) }
        h.activeLocalPlex("user-token", servers = listOf(plexServer(accessToken = "user-token"), plexServer("srv-2", accessToken = "user-token")))
        h.plex.offline = setOf(ServerId("srv-2"))

        assertTrue(h.startAndSettle())

        assertEquals(listOf(srv1), h.manager.onlineServerIds)
        assertEquals("user-token", h.bindings.get("local-a", "plex.account")?.userToken)
    }

    @Test
    fun aServerThatAnswersSecondsAfterTheBindComesOnlineWithoutAReconnect() = profileTest { h ->
        h.plexTv = { throw IOException("DNS failed") }
        h.activePlexHome()
        h.plex.offline = setOf(srv1)

        assertFalse(h.startAndSettle())
        h.plex.offline = emptySet()
        advanceTimeBy(2.seconds)
        runCurrent()

        assertEquals(listOf(srv1), h.manager.onlineServerIds)
    }

    @Test
    fun aKeptTokenPlexTvRefusesIsDroppedAndTheAccountFlagged() = profileTest { h ->
        h.plexTv = { jsonResponse("""{"errors":[]}""", 401) }
        h.activePlexHome(protected = true)

        assertTrue(h.startAndSettle())

        eventually { h.bindings.get(homeId, "plex.account")?.userToken == null }
        eventually { srv1 in h.manager.authErrorServerIds }
        assertTrue(h.requestsTo("/switch").isEmpty())
    }

    @Test
    fun `a server that still answers after plex tv refused the profile never acts as the owner of the account`() = profileTest { h ->
        h.plexTv = { jsonResponse("""{"errors":[]}""", 401) }
        h.activePlexHome(servers = listOf(plexServer(accessToken = "home-user-token"), plexServer("srv-2", accessToken = "owner-server-token")))
        assertTrue(h.startAndSettle())
        eventually { h.manager.authErrorServerIds == setOf(srv1, ServerId("srv-2")) }

        h.manager.checkServerHealth()
        h.manager.reconnectOfflineServers()

        assertEquals(setOf(srv1), h.plex.clients.keys)
        val client = h.plex.clients.getValue(srv1)
        assertEquals("home-user-token", client.token)
        assertEquals("home-user-token", client.plexTvUser?.token)
    }

    @Test
    fun aKeptTokenListingNoServerIsMintedAgain() = profileTest { h ->
        var resourceCalls = 0
        h.plexTv = { request ->
            if (request.url.encodedPath.endsWith("/resources")) resourceCalls++
            plexTvAnswer(request, switchToken = "fresh-user-token", resourcesBody = if (resourceCalls == 1) "[]" else resources(serverJson()))
        }
        h.activeLocalPlex("stale-user-token", servers = listOf(plexServer(accessToken = "stale-server-token")))

        assertTrue(h.startAndSettle())

        assertEquals(2, resourceCalls)
        assertEquals(1, h.requestsTo("/switch").size)
        assertEquals("fresh-user-token", h.bindings.get("local-a", "plex.account")?.userToken)
        assertEquals(listOf(srv1), h.manager.onlineServerIds)
    }

    @Test
    fun aKeptTokenListingNoServerKeepsTheStoredServerItConnected() = profileTest { h ->
        h.plexTv = { plexTvAnswer(it, switchToken = "fresh-user-token", resourcesBody = "[]") }
        h.activePlexHome(servers = listOf(plexServer(accessToken = "home-user-token"), plexServer("srv-2", accessToken = "home-user-token")))
        h.plex.offline = setOf(ServerId("srv-2"))

        assertTrue(h.startAndSettle())

        assertEquals(listOf(srv1), h.manager.onlineServerIds)
        assertTrue(h.requestsTo("/switch").isEmpty())
        assertEquals("home-user-token", h.bindings.get(homeId, "plex.account")?.userToken)
    }

    @Test
    fun plexTvListingNoServerAfterAColdStartKeepsTheStoredServers() = profileTest { h ->
        val stored = listOf(plexServer(accessToken = "home-user-token"))
        h.plexTv = { plexTvAnswer(it, resourcesBody = "[]") }
        h.activePlexHome(servers = stored)

        assertTrue(h.startAndSettle())
        eventually { h.requestsTo("/resources").size == 1 }
        repeat(5) {
            runCurrent()
            advanceTimeBy(10)
        }

        assertEquals(listOf(srv1), h.manager.onlineServerIds)
        assertEquals(stored, h.connections.get("plex.account")?.plexAccount()?.servers)
        assertTrue(h.requestsTo("/switch").isEmpty())
    }

    @Test
    fun aFreshTokenListingNoServerConnectsNoStoredServerOfAnotherToken() = profileTest { h ->
        h.plexTv = { plexTvAnswer(it, switchToken = "fresh-user-token", resourcesBody = "[]") }
        h.activeLocalPlex(null, servers = listOf(plexServer(accessToken = "other-user-token")))

        assertFalse(h.startAndSettle())

        assertNull(h.plex.clients[srv1])
    }

    @Test
    fun aMissingTokenIsMintedOnceAndKept() = profileTest { h ->
        h.plexTv = { plexTvAnswer(it, switchToken = "fresh-user-token") }
        h.activeLocalPlex(null)

        assertTrue(h.startAndSettle())

        assertEquals(1, h.requestsTo("/switch").size)
        assertEquals(1, h.requestsTo("/resources").size)
        assertEquals("fresh-user-token", h.bindings.get("local-a", "plex.account")?.userToken)
    }

    @Test
    fun aRefusedKeptTokenIsMintedAgainButAServerErrorIsNot() = profileTest { h ->
        h.plexTv = { request ->
            when {
                request.url.encodedPath.endsWith("/switch") -> jsonResponse("""{"authToken":"replacement-token"}""", 201)
                h.requestsTo("/resources").size == 1 -> jsonResponse("{}", 401)
                else -> jsonResponse("{}", 500)
            }
        }
        h.activeLocalPlex("rejected-token")

        assertFalse(h.startAndSettle())

        assertEquals(2, h.requestsTo("/resources").size)
        assertEquals(1, h.requestsTo("/switch").size)
        assertEquals("replacement-token", h.bindings.get("local-a", "plex.account")?.userToken)
    }

    @Test
    fun aPassiveRebindOfAProtectedHomeUserNeverAsksForThePin() = profileTest { h ->
        h.plexTv = { plexTvAnswer(it, switchToken = "fresh", resourcesBody = resources(serverJson(accessToken = "home-user-token"))) }
        h.services.pinPrompt = h.pinPrompt
        h.pins = mutableListOf("1234")
        h.activePlexHome(protected = true)
        assertTrue(h.startAndSettle())

        h.services.rebindActive()

        assertEquals(emptyList(), h.prompts)
        assertTrue(h.requestsTo("/switch").isEmpty())
    }

    @Test
    fun aPassiveRebindOfAProtectedHomeUserKeepsItsBoundServersVisible() = profileTest { h ->
        h.plexTv = { plexTvAnswer(it, switchToken = "fresh", resourcesBody = resources(serverJson(accessToken = "home-user-token"))) }
        h.activePlexHome(protected = true)
        assertTrue(h.startAndSettle())
        assertEquals(setOf(srv1), h.manager.visibleServerIds)

        h.services.rebindActive()

        assertTrue(h.settled().succeeded)
        assertEquals(setOf(srv1), h.manager.visibleServerIds)
    }

    @Test
    fun aRebindTheUserStartedWhosePinIsCancelledStillHidesTheBoundServers() = profileTest { h ->
        h.plexTv = { plexTvAnswer(it, switchToken = "fresh", resourcesBody = resources(serverJson(accessToken = "home-user-token"))) }
        h.services.pinPrompt = h.pinPrompt
        h.activePlexHome(protected = true)
        assertTrue(h.startAndSettle())

        h.services.rebindActiveIfUses("plex.account")

        assertEquals(1, h.prompts.size)
        assertEquals(emptySet(), h.manager.visibleServerIds)
    }

    @Test
    fun aPassiveRebindDropsABoundServerThatRejectsTheToken() = aPassiveRebindDropsABoundServerThat(HealthStatus.AUTH_ERROR)

    @Test
    fun aPassiveRebindDropsABoundServerThatRefusesTheAccount() = aPassiveRebindDropsABoundServerThat(HealthStatus.ACCESS_DENIED)

    private fun aPassiveRebindDropsABoundServerThat(refusal: HealthStatus) = profileTest { h ->
        h.plexTv = { plexTvAnswer(it, switchToken = "fresh", resourcesBody = resources(serverJson(accessToken = "home-user-token"))) }
        h.activePlexHome(protected = true)
        assertTrue(h.startAndSettle())
        h.plex.clients.getValue(srv1).health = { refusal }
        h.manager.checkServerHealth()
        assertTrue(srv1 in h.manager.refusedServerIds)

        h.services.rebindActive()

        assertEquals(emptySet(), h.manager.visibleServerIds)
    }

    @Test
    fun aPassiveRebindDoesNotKeepABoundServerThatWentOffline() = profileTest { h ->
        h.plexTv = { plexTvAnswer(it, switchToken = "fresh", resourcesBody = resources(serverJson(accessToken = "home-user-token"))) }
        h.activePlexHome(protected = true)
        assertTrue(h.startAndSettle())
        assertTrue(h.manager.isServerOnline(srv1))
        h.plex.clients.getValue(srv1).health = { HealthStatus.OFFLINE }
        h.manager.checkServerHealth()
        assertFalse(h.manager.isServerOnline(srv1))

        h.services.rebindActive()
        h.settled()

        assertTrue(srv1 in h.manager.registeredServerIds)
        assertFalse(srv1 in h.manager.refusedServerIds)
        assertEquals(emptySet(), h.manager.visibleServerIds)
    }

    @Test
    fun changedServersFromPlexTvBindAgain() = profileTest { h ->
        val gate = CompletableDeferred<Unit>()
        h.plexTv = {
            gate.await()
            plexTvAnswer(it, resourcesBody = resources(serverJson("srv-2")))
        }
        h.activePlexHome()
        assertTrue(h.startAndSettle())
        assertEquals(listOf(srv1), h.manager.onlineServerIds)

        gate.complete(Unit)

        eventually { h.manager.onlineServerIds == listOf(ServerId("srv-2")) }
        assertEquals(listOf("srv-2"), h.connections.get("plex.account")?.plexAccount()?.servers?.map { it.clientIdentifier })
        assertTrue(srv1 !in h.manager.registeredServerIds)
        assertTrue(h.requestsTo("/switch").isEmpty())
    }

    @Test
    fun plexTvListingTheStoredServersUnchangedStoresAndBindsNothing() = profileTest { h ->
        h.plexTv = { plexTvAnswer(it, resourcesBody = resources(serverJson(accessToken = "home-user-token"))) }
        h.activePlexHome()
        suspend fun row() = h.data.db.read { connectionQueries.selectById("plex.account").executeAsOne() }
        val stored = row()

        assertTrue(h.startAndSettle())
        eventually { h.requestsTo("/resources").size == 1 }
        h.services.refreshPlexServers("plex.account")

        assertEquals(stored, row())
        assertFalse("applyToken" in h.plex.clients.getValue(srv1).calls)
        assertEquals(listOf(srv1), h.manager.onlineServerIds)
    }

    @Test
    fun aServerTheStartCouldNotBindYetIsBoundByTheSameListOnceItComes() = profileTest { h ->
        val shared = ServerId("srv-2")
        h.plexTv = { throw IOException("DNS failed") }
        h.activePlexHome(servers = listOf(plexServer(accessToken = "home-user-token"), plexServer("srv-2", accessToken = "shared-token")))
        assertTrue(h.startAndSettle())
        assertEquals(listOf(srv1), h.manager.onlineServerIds)

        h.plexTv = { plexTvAnswer(it, resourcesBody = resources(serverJson(accessToken = "home-user-token"), serverJson("srv-2", "shared-token"))) }
        h.services.refreshPlexServers("plex.account")
        runCurrent()

        assertEquals(setOf(srv1, shared), h.manager.visibleOnlineClients.keys)
        assertEquals("shared-token", h.plex.clients.getValue(shared).token)
        assertFalse("applyToken" in h.plex.clients.getValue(srv1).calls)
    }

    @Test
    fun aConnectionRemovedOrChangedDuringItsFirstConnectIsNeitherBoundNorStoredAgain() {
        val jf = jellyfin().copy(baseUrls = listOf("https://jellyfin.local", "https://jellyfin.example"))
        for (stored in listOf(null, jf.copy(accessToken = "new"), jf.copy(baseUrls = listOf("https://jellyfin.local")))) profileTest { h ->
            h.activeLocalJellyfin(HealthStatus.ONLINE, jf)
            val racing = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            h.mediaBrowser.race = {
                racing.complete(Unit)
                gate.await()
                it.copy(baseUrl = "https://jellyfin.example")
            }
            h.services.start()
            racing.await()

            if (stored == null) h.connections.remove(jf.id) else h.store(stored)
            gate.complete(Unit)
            h.services.awaitBindingSettle()

            assertEquals(stored, h.connections.get(jf.id)?.mediaBrowser())
            assertNull(h.manager.client(ServerId("jf-machine")))
        }
    }

    @Test
    fun aConnectionWhoseChangeCannotBeStoredIsBoundAllTheSame() {
        val secrets = ControllableSecretStore()
        profileTest(secrets) { h ->
            val jf = jellyfin().copy(baseUrls = listOf("https://jellyfin.local", "https://jellyfin.example"))
            h.activeLocalJellyfin(HealthStatus.ONLINE, jf)
            // Its token and its binding's are stored: the third write is the connect's.
            secrets.failPutNumber = 2
            h.mediaBrowser.race = { it.copy(baseUrl = "https://jellyfin.example") }

            h.startAndSettle()

            assertTrue(h.manager.isServerOnline(ServerId("jf-machine")))
            assertEquals(jf, h.connections.get(jf.id)?.mediaBrowser())
        }
    }

    @Test
    fun plexTvAnsweringAfterSignOutDoesNotStoreTheAccountAgain() = profileTest { h ->
        val gate = CompletableDeferred<Unit>()
        h.plexTv = {
            gate.await()
            plexTvAnswer(it)
        }
        h.activePlexHome()
        assertTrue(h.startAndSettle())

        h.connections.remove("plex.account")
        gate.complete(Unit)
        repeat(5) {
            runCurrent()
            advanceTimeBy(10)
        }

        assertNull(h.connections.get("plex.account"))
    }

    @Test
    fun refreshingAnAccountsServersUsesTheTokenItWasBoundWith() = profileTest { h ->
        h.plexTv = { plexTvAnswer(it, resourcesBody = resources(serverJson(accessToken = "home-user-token"))) }
        h.activePlexHome()
        assertTrue(h.startAndSettle())
        eventually { h.requestsTo("/resources").size == 1 }

        h.services.refreshPlexServers("plex.account")

        assertEquals(2, h.requestsTo("/resources").size)
        assertEquals("home-user-token", h.requestsTo("/resources").last().headers["X-Plex-Token"])
    }

    @Test
    fun aHomeProfilesPlexTvCallsRunAsTheHomeUserNotTheAccountOwner() = profileTest { h ->
        h.plexTv = { plexTvAnswer(it, resourcesBody = resources(serverJson(accessToken = "home-user-token"))) }
        h.activePlexHome()

        assertTrue(h.startAndSettle())

        assertEquals(PlexTvUser("plex.${user.uuid}", "home-user-token"), h.plex.clients.getValue(srv1).plexTvUser)
    }

    @Test
    fun aLocalProfileBoundToAHomeUserRunsPlexTvCallsAsThatUser() = profileTest { h ->
        h.plexTv = { plexTvAnswer(it, switchToken = "fresh-user-token") }
        h.activeLocalPlex(null)

        assertTrue(h.startAndSettle())

        assertEquals(PlexTvUser("plex.${user.uuid}", "fresh-user-token"), h.plex.clients.getValue(srv1).plexTvUser)
    }

    @Test
    fun aSwitchBackWhileTheNextProfileStillBindsEndsWithTheFirstBoundAgain() = profileTest { h ->
        val jfA = jellyfin("user-a", machineId = "jf-a")
        val jfB = jellyfin("user-b", machineId = "jf-b")
        h.activeLocalJellyfin(HealthStatus.ONLINE, jfA)
        h.store(jfB)
        h.data.profiles.upsert(local("local-b"))
        h.bindings.upsert(ProfileConnection("local-b", jfB.id, jfB.accessToken, jfB.userId))
        assertTrue(h.startAndSettle())
        val connecting = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        h.mediaBrowser.race = {
            if (it.id == jfB.id) {
                connecting.complete(Unit)
                gate.await()
            }
            it
        }
        fun profile(id: String) = h.services.profiles.value.single { it.id == id }

        async { h.services.switchProfile(profile("local-b"), h.pinPrompt) }
        connecting.await()
        val back = async { h.services.switchProfile(profile("local-a"), h.pinPrompt) }
        runCurrent()
        gate.complete(Unit)

        assertEquals(ProfileSwitchResult.SWITCHED, back.await())
        val state = h.settled()
        assertEquals("local-a", state.profileId)
        assertTrue(state.succeeded)
        assertEquals(setOf(ServerId("jf-a")), h.manager.visibleServerIds)
        assertNull(h.manager.client(ServerId("jf-b")))
    }

    @Test
    fun aBindThatFailsBeforeItsSweepLeavesNoServerOfTheProfileBefore() {
        val secrets = ControllableSecretStore()
        profileTest(secrets) { h ->
            h.activeLocalJellyfin(HealthStatus.ONLINE)
            h.store(plexAccount(servers = emptyList()))
            h.data.profiles.upsert(local("local-b"))
            h.bindings.upsert(ProfileConnection("local-b", "plex.account", null, user.uuid))
            h.plexTv = { plexTvAnswer(it, switchToken = "fresh-user-token") }
            assertTrue(h.startAndSettle())
            assertEquals(setOf(ServerId("jf-machine")), h.manager.visibleServerIds)
            // What the servers are as the failed bind of local-b settles, before anything rolls it back.
            val atFailure = mutableListOf<Set<ServerId>>()
            backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
                h.services.bindState.collect {
                    if (!it.binding && it.profileId == "local-b") atFailure += h.manager.registeredServerIds.toSet()
                }
            }
            // Storing the token minted for local-b fails.
            secrets.failNextPut()

            h.services.switchProfile(h.services.profiles.value.single { it.id == "local-b" }, h.pinPrompt)

            assertEquals(listOf(emptySet<ServerId>()), atFailure)
        }
    }

    @Test
    fun aSwitchBackWhoseBindFailsEarlyLeavesNoServerOfTheProfileItInterrupted() {
        val secrets = ControllableSecretStore()
        profileTest(secrets) { h ->
            h.activeLocalJellyfin(HealthStatus.ONLINE)
            val fast = jellyfin("user-b", machineId = "jf-fast")
            val slow = jellyfin("user-b", machineId = "jf-slow")
            h.store(fast)
            h.store(slow)
            h.data.profiles.upsert(local("local-b"))
            h.bindings.upsert(ProfileConnection("local-b", fast.id, fast.accessToken, fast.userId))
            h.bindings.upsert(ProfileConnection("local-b", slow.id, slow.accessToken, slow.userId))
            assertTrue(h.startAndSettle())
            val connecting = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            h.mediaBrowser.race = {
                if (it.id == slow.id) {
                    connecting.complete(Unit)
                    gate.await()
                }
                it
            }
            val atFailure = mutableListOf<Set<ServerId>>()
            backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
                h.services.bindState.collect {
                    if (!it.binding && !it.succeeded && it.profileId == "local-a") atFailure += h.manager.registeredServerIds.toSet()
                }
            }
            fun profile(id: String) = h.services.profiles.value.single { it.id == id }

            async { h.services.switchProfile(profile("local-b"), h.pinPrompt) }
            connecting.await()
            runCurrent()
            assertTrue(ServerId("jf-fast") in h.manager.registeredServerIds)
            val back = async { h.services.switchProfile(profile("local-a"), h.pinPrompt) }
            runCurrent()
            // local-a's own pass can't read its bindings.
            secrets.failReads = true
            gate.complete(Unit)
            h.services.bindState.first { !it.binding && it.profileId == "local-a" }
            secrets.failReads = false
            back.await()

            assertEquals(1, atFailure.size, "local-a's pass failed once")
            assertTrue(ServerId("jf-fast") !in atFailure.single(), "${atFailure.single()}")
        }
    }

    @Test
    fun theTokenCachePolicy() {
        assertTrue(shouldUsePlexHomeTokenCache(preVerified = false, hasBoundOnce = false))
        assertTrue(shouldUsePlexHomeTokenCache(preVerified = true, hasBoundOnce = true))
        assertFalse(shouldUsePlexHomeTokenCache(preVerified = false, hasBoundOnce = true))
    }
}
