package com.edde746.plezy.profiles

import com.edde746.plezy.backend.HealthStatus
import com.edde746.plezy.jellyfin.JellyfinConnection
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.plex.tv.jsonResponse
import com.edde746.plezy.servers.Connectivity
import com.edde746.plezy.servers.ConnectivityLink
import com.edde746.plezy.servers.MediaBrowserServerClient
import com.edde746.plezy.settings.AppSettings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import com.edde746.plezy.secrets.LockedKeyring

class ProfileActivationTest {
    private val user = homeUser(protected = true)
    private val homeId = plexHomeProfileId("plex.account", user.uuid)

    /** local-a (no connections) active and bound; local-b reaches a Jellyfin server that is [health]. */
    private suspend fun ProfileHarness.twoLocals(health: HealthStatus, bPin: String? = null) {
        data.profiles.upsert(local("local-a"))
        data.profiles.upsert(local("local-b", pin = bPin))
        val jf = jellyfin()
        store(jf)
        mediaBrowser.health[jf.id] = health
        bindings.upsert(ProfileConnection("local-b", jf.id, jf.accessToken, jf.userId))
        identity.setActiveProfileId("local-a")
        assertTrue(startAndSettle())
    }

    private fun ProfileHarness.profile(id: String): Profile = services.profiles.value.single { it.id == id }

    private val machine = ServerId("jf-machine")
    private val userA = jellyfin(userId = "user-a")
    private val userB = jellyfin(userId = "user-b")

    /**
     * local-a on the Jellyfin machine as user-a, whose answer is [aHealth], active and bound; local-b on the same
     * machine as user-b, with a Plex server that answers at once beside it when [withPlex].
     */
    private suspend fun ProfileHarness.twoUsersOfOneMachine(aHealth: HealthStatus = HealthStatus.ONLINE, withPlex: Boolean) {
        data.profiles.upsert(local("local-a"))
        data.profiles.upsert(local("local-b"))
        store(userA)
        store(userB)
        mediaBrowser.health[userA.id] = aHealth
        bindings.upsert(ProfileConnection("local-a", userA.id, userA.accessToken, userA.userId))
        bindings.upsert(ProfileConnection("local-b", userB.id, userB.accessToken, userB.userId))
        if (withPlex) {
            store(plexAccount(servers = listOf(plexServer(accessToken = "home-user-token"))))
            bindings.upsert(ProfileConnection("local-b", "plex.account", "home-user-token", homeUser().uuid))
            plexTv = { plexTvAnswer(it, resourcesBody = resources(serverJson(accessToken = "home-user-token"))) }
        }
        identity.setActiveProfileId("local-a")
        assertTrue(startAndSettle())
    }

    /** Switches to [id] and returns how long it took, in ms. */
    private suspend fun TestScope.switchTimed(h: ProfileHarness, id: String): Long {
        val started = testScheduler.currentTime
        assertEquals(ProfileSwitchResult.SWITCHED, h.services.switchProfile(h.profile(id), h.pinPrompt))
        return testScheduler.currentTime - started
    }

    @Test
    fun aSecondUserOfTheMachineHoldsTheSwitchForSecondsOnlyAndShowsOnceItAnswers() = profileTest { h ->
        h.twoUsersOfOneMachine(withPlex = true)
        h.mediaBrowser.healthDelay[userB.id] = 9.seconds

        val took = switchTimed(h, "local-b")

        assertTrue(took <= 6_500, "switched after $took ms")
        assertEquals(setOf(ServerId("srv-1")), h.manager.visibleServerIds)
        assertFalse(h.manager.isServerOnline(machine), "user-a's answer isn't user-b's")
        advanceTimeBy(9.seconds)
        runCurrent()
        assertEquals(setOf(ServerId("srv-1"), machine), h.manager.visibleServerIds)
    }

    @Test
    fun theFirstUsersRefusalIsNotTheSecondUsersOnTheSameMachine() = profileTest { h ->
        h.twoUsersOfOneMachine(aHealth = HealthStatus.AUTH_ERROR, withPlex = false)
        h.mediaBrowser.healthDelay[userB.id] = 9.seconds

        switchTimed(h, "local-b")

        assertEquals(setOf(machine), h.manager.visibleServerIds)
        assertTrue(h.manager.isServerOnline(machine))
        assertFalse(machine in h.manager.refusedServerIds)
    }

    @Test
    fun aLateRefusalOfAnOnlyServerKeepsItVisibleForItsBanner() = profileTest { h ->
        h.twoLocals(HealthStatus.ONLINE)
        h.mediaBrowser.answers[jellyfin().id] = ArrayDeque(listOf(9.seconds to HealthStatus.AUTH_ERROR))

        switchTimed(h, "local-b")

        assertEquals(setOf(machine), h.manager.visibleServerIds)
        assertTrue(machine in h.manager.authErrorServerIds)
        assertFalse(h.services.bindState.value.connectivityOnlyFailure)
    }

    @Test
    fun aLateRefusalBesideAServerThatAnswersShowsItsBannerOnceItComes() = profileTest { h ->
        h.twoUsersOfOneMachine(withPlex = true)
        h.mediaBrowser.answers[userB.id] = ArrayDeque(listOf(9.seconds to HealthStatus.AUTH_ERROR))

        val took = switchTimed(h, "local-b")

        assertTrue(took <= 6_500, "switched after $took ms")
        advanceTimeBy(9.seconds)
        runCurrent()
        assertEquals(listOf(machine), h.servers.state.value.authErrorServers.map { it.serverId })
    }

    @Test
    fun aSlowProbeOfAnEarlierSwitchNeverUndoesTheAnswerOfALaterOne() = profileTest { h ->
        h.twoUsersOfOneMachine(withPlex = true)
        // user-b's first probe answers last, offline; its second at once.
        h.mediaBrowser.answers[userB.id] = ArrayDeque(listOf(9.seconds to HealthStatus.OFFLINE, Duration.ZERO to HealthStatus.ONLINE))

        val took = switchTimed(h, "local-b")
        assertTrue(took <= 6_500, "switched after $took ms")
        switchTimed(h, "local-a")
        switchTimed(h, "local-b")
        assertTrue(h.manager.isServerOnline(machine))
        val published = mutableListOf<Boolean?>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { h.manager.statusUpdates.collect { published += it[machine] } }

        advanceTimeBy(10.seconds)
        runCurrent()
        assertTrue(published.all { it == true }, "the first probe's answer isn't the last one's: $published")
        assertEquals(setOf(ServerId("srv-1"), machine), h.manager.visibleServerIds)
    }

    @Test
    fun aCheckStartedBeforeASwitchBackNeverUndoesTheUsersLaterAnswer() = profileTest { h ->
        h.twoUsersOfOneMachine(withPlex = true)
        // The switch's probe answers at once, the check's last, offline, and the switch back's at once.
        h.mediaBrowser.answers[userB.id] = ArrayDeque(
            listOf(Duration.ZERO to HealthStatus.ONLINE, 9.seconds to HealthStatus.OFFLINE, Duration.ZERO to HealthStatus.ONLINE),
        )
        switchTimed(h, "local-b")
        backgroundScope.launch { h.manager.checkServerHealth() }
        runCurrent()

        switchTimed(h, "local-a")
        switchTimed(h, "local-b")
        advanceTimeBy(10.seconds)
        runCurrent()

        assertTrue(h.manager.isServerOnline(machine))
        assertTrue(h.manager.isClientOnline(machine, userB.id), "user-b's own health is its later answer")
    }

    @Test
    fun aSlowProbeOfTheSwitchNeverUndoesTheAnswerOfACheckStartedAfterIt() = profileTest { h ->
        h.twoUsersOfOneMachine(withPlex = true)
        // The switch's probe answers last, offline; a check after a network change at once.
        h.mediaBrowser.answers[userB.id] = ArrayDeque(listOf(9.seconds to HealthStatus.OFFLINE, Duration.ZERO to HealthStatus.ONLINE))

        val took = switchTimed(h, "local-b")
        assertTrue(took <= 6_500, "switched after $took ms")
        h.manager.checkServerHealth()
        assertTrue(h.manager.isServerOnline(machine))
        val published = mutableListOf<Boolean?>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { h.manager.statusUpdates.collect { published += it[machine] } }

        advanceTimeBy(10.seconds)
        runCurrent()
        assertTrue(published.all { it == true }, "the switch's late answer isn't the check's: $published")
        assertTrue(h.manager.isServerOnline(machine))
    }

    @Test
    fun aLocalPinIsAskedUntilRight() = profileTest { h ->
        h.twoLocals(HealthStatus.ONLINE, bPin = "1234")
        h.pins = mutableListOf("0000", "1234")

        assertEquals(ProfileSwitchResult.SWITCHED, h.services.switchProfile(h.profile("local-b"), h.pinPrompt))

        assertEquals(listOf("local-b" to false, "local-b" to true), h.prompts)
        assertEquals("local-b", h.services.active.value?.id)
    }

    @Test
    fun aProtectedHomeUserWhoseAccountCantBeReadIsNotSwitchedTo() {
        val keyring = LockedKeyring()
        profileTest(keyring) { h ->
            h.data.profiles.upsert(local("local-a"))
            h.store(plexAccount())
            h.cacheHomeUsers("plex.account", user)
            val jf = jellyfin()
            h.store(jf)
            h.bindings.upsert(ProfileConnection(homeId, jf.id, jf.accessToken, jf.userId))
            h.identity.setActiveProfileId("local-a")
            h.startAndSettle()
            val home = h.services.profiles.value.single { it.id == homeId }
            // The keyring is gone, and only the other server was signed in to anew.
            keyring.gone = true
            h.store(jf)

            assertEquals(ProfileSwitchResult.FAILED, h.services.switchProfile(home, h.pinPrompt))

            assertEquals("local-a", h.services.active.value?.id)
        }
    }

    @Test
    fun aSwitchWaitsForAnOnlyServerThatIsSlow() = profileTest { h ->
        h.twoLocals(HealthStatus.ONLINE)
        h.store(plexAccount(servers = listOf(plexServer(accessToken = "home-user-token"))))
        h.data.profiles.upsert(local("local-c"))
        h.bindings.upsert(ProfileConnection("local-c", "plex.account", "home-user-token", homeUser().uuid))
        h.services.profiles.first { all -> all.any { it.id == "local-c" } }
        h.plex.answersAfter[ServerId("srv-1")] = 8.seconds
        h.plexTv = { plexTvAnswer(it, resourcesBody = resources(serverJson(accessToken = "home-user-token"))) }

        assertEquals(ProfileSwitchResult.SWITCHED, h.services.switchProfile(h.profile("local-c"), h.pinPrompt))

        assertEquals("local-c", h.services.active.value?.id)
        assertEquals(setOf(ServerId("srv-1")), h.manager.visibleServerIds)
        assertEquals(listOf(ServerId("srv-1")), h.plex.raced)
    }

    @Test
    fun aServerThatDoesNotAnswerHoldsTheSwitchAndWhatWaitsForItForSecondsOnly() = profileTest { h ->
        h.twoLocals(HealthStatus.ONLINE)
        h.store(plexAccount(servers = listOf(plexServer(accessToken = "home-user-token"))))
        h.bindings.upsert(ProfileConnection("local-b", "plex.account", "home-user-token", homeUser().uuid))
        h.plex.answersAfter[ServerId("srv-1")] = 1.hours
        h.plexTv = { plexTvAnswer(it, resourcesBody = resources(serverJson(accessToken = "home-user-token"))) }
        val started = testScheduler.currentTime
        val waiting = async(start = CoroutineStart.LAZY) { h.services.awaitOf("local-b") to testScheduler.currentTime - started }
        val switch = async { h.services.switchProfile(h.profile("local-b"), h.pinPrompt) }
        h.services.active.first { it?.id == "local-b" }
        waiting.start()

        assertEquals(ProfileSwitchResult.SWITCHED, switch.await())
        val (own, waited) = waiting.await()
        assertTrue(own)
        assertTrue(waited in 1..6_500, "waited $waited ms")
        assertFalse(h.services.awaitOf("local-a"), "not the active profile")
    }

    @Test
    fun aBindThatFailsOrIsSupersededEndsTheWaitForItsServers() = profileTest { h ->
        h.twoLocals(HealthStatus.OFFLINE)
        h.mediaBrowser.healthDelay[jellyfin().id] = 10.seconds
        for (superseded in listOf(false, true)) {
            val switch = async { h.services.switchProfile(h.profile("local-b"), h.pinPrompt) }
            h.services.active.first { it?.id == "local-b" }
            val started = testScheduler.currentTime
            val waiting = async { h.services.awaitOf("local-b") to testScheduler.currentTime - started }
            if (superseded) h.services.switchProfile(h.profile("local-a"), h.pinPrompt)

            val (own, waited) = waiting.await()
            assertTrue(waited <= 10_000, "waited $waited ms")
            if (superseded) assertFalse(own)
            assertEquals(if (superseded) ProfileSwitchResult.CANCELLED else ProfileSwitchResult.FAILED, switch.await())
        }
    }

    @Test
    fun aSwitchToAProfileWhoseServersHaveNoAddressSaysSo() = profileTest { h ->
        h.twoLocals(HealthStatus.OFFLINE)
        h.store(plexAccount())
        h.bindings.upsert(ProfileConnection("local-b", "plex.account", "home-user-token", homeUser().uuid))
        h.plexTv = {
            plexTvAnswer(it, resourcesBody = """[{"provides":"server","name":"S","clientIdentifier":"srv-1","accessToken":"t","connections":[]}]""")
        }

        assertEquals(ProfileSwitchResult.NO_SERVER_ADDRESS, h.services.switchProfile(h.profile("local-b"), h.pinPrompt))

        assertEquals("local-a", h.services.active.value?.id)
    }

    @Test
    fun cancellingThePinChangesNothing() = profileTest { h ->
        h.twoLocals(HealthStatus.ONLINE, bPin = "1234")

        assertEquals(ProfileSwitchResult.CANCELLED, h.services.switchProfile(h.profile("local-b"), h.pinPrompt))

        assertEquals("local-a", h.services.active.value?.id)
        assertEquals("local-a", h.identity.activeProfileId())
    }

    /** Each value [ProfileServices.switching] takes from now on, the current one first. */
    private fun TestScope.switchingSeen(h: ProfileHarness): List<Boolean> {
        val seen = mutableListOf<Boolean>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { h.services.switching.collect { seen += it } }
        return seen
    }

    @Test
    fun switchingHoldsFromTheAcceptedPinUntilTheSwitchHasEnded() = profileTest { h ->
        h.twoLocals(HealthStatus.ONLINE, bPin = "1234")
        h.pins = mutableListOf("0000", "1234")
        val atPrompt = mutableListOf<Boolean>()
        val seen = switchingSeen(h)

        val result = h.services.switchProfile(h.profile("local-b")) { profile, incorrect ->
            atPrompt += h.services.switching.value
            h.pinPrompt(profile, incorrect)
        }

        assertEquals(ProfileSwitchResult.SWITCHED, result)
        assertEquals(listOf(false, false), atPrompt)
        assertEquals(listOf(false, true, false), seen)
    }

    @Test
    fun aFailedSwitchEndsSwitching() = profileTest { h ->
        h.twoLocals(HealthStatus.OFFLINE)
        val seen = switchingSeen(h)

        assertEquals(ProfileSwitchResult.FAILED, h.services.switchProfile(h.profile("local-b"), h.pinPrompt))

        assertEquals(listOf(false, true, false), seen)
    }

    @Test
    fun aCancelledPinNeverStartsSwitching() = profileTest { h ->
        h.twoLocals(HealthStatus.ONLINE, bPin = "1234")
        val seen = switchingSeen(h)

        assertEquals(ProfileSwitchResult.CANCELLED, h.services.switchProfile(h.profile("local-b"), h.pinPrompt))

        assertEquals(listOf(false), seen)
    }

    @Test
    fun aSwitchStoppedWhileItBindsEndsSwitching() = profileTest { h ->
        h.twoLocals(HealthStatus.ONLINE)
        h.mediaBrowser.healthDelay[jellyfin().id] = 1.hours
        val switch = async { h.services.switchProfile(h.profile("local-b"), h.pinPrompt) }
        h.services.switching.first { it }

        switch.cancelAndJoin()

        assertFalse(h.services.switching.value)
    }

    @Test
    fun aHomeUsersPinBeingCheckedByPlexTvIsNotSwitchingYet() = profileTest { h ->
        val switchAsked = CompletableDeferred<Unit>()
        val switchAnswered = CompletableDeferred<Unit>()
        h.plexTv = { request ->
            if (request.url.encodedPath.endsWith("/switch")) {
                switchAsked.complete(Unit)
                switchAnswered.await()
            }
            plexTvAnswer(request, switchToken = "fresh-user-token", resourcesBody = resources(serverJson(accessToken = "fresh-user-token")))
        }
        h.store(plexAccount(servers = listOf(plexServer(accessToken = "fresh-user-token"))))
        h.cacheHomeUsers("plex.account", user)
        h.data.profiles.upsert(local("local-a"))
        h.identity.setActiveProfileId("local-a")
        assertTrue(h.startAndSettle())
        h.pins = mutableListOf("1234")
        val seen = switchingSeen(h)
        val switch = async { h.services.switchProfile(h.profile(homeId), h.pinPrompt) }
        switchAsked.await()

        assertFalse(h.services.switching.value)
        switchAnswered.complete(Unit)

        assertEquals(ProfileSwitchResult.SWITCHED, switch.await())
        assertEquals(listOf(false, true, false), seen)
    }

    @Test
    fun aProtectedHomeUsersPinIsCheckedByPlexTvOnceAndItsTokenUsed() = profileTest { h ->
        h.plexTv = { plexTvAnswer(it, switchToken = "fresh-user-token", resourcesBody = resources(serverJson(accessToken = "fresh-user-token"))) }
        h.store(plexAccount(servers = listOf(plexServer(accessToken = "fresh-user-token"))))
        h.cacheHomeUsers("plex.account", user)
        h.data.profiles.upsert(local("local-a"))
        h.identity.setActiveProfileId("local-a")
        assertTrue(h.startAndSettle())
        h.pins = mutableListOf("1234")

        assertEquals(ProfileSwitchResult.SWITCHED, h.services.switchProfile(h.profile(homeId), h.pinPrompt))

        assertEquals(1, h.prompts.size)
        assertEquals(listOf("1234"), h.requestsTo("/switch").map { it.url.parameters["pin"] })
        assertEquals("fresh-user-token", h.bindings.get(homeId, "plex.account")?.userToken)
        assertEquals(listOf(com.edde746.plezy.model.ServerId("srv-1")), h.manager.onlineServerIds)
    }

    @Test
    fun cancellingAHomeUsersPinLeavesTheActiveProfile() = profileTest { h ->
        h.plexTv = { plexTvAnswer(it) }
        h.store(plexAccount())
        h.cacheHomeUsers("plex.account", user)
        h.data.profiles.upsert(local("local-a"))
        h.identity.setActiveProfileId("local-a")
        assertTrue(h.startAndSettle())

        assertEquals(ProfileSwitchResult.CANCELLED, h.services.switchProfile(h.profile(homeId), h.pinPrompt))

        assertEquals("local-a", h.services.active.value?.id)
        assertTrue(h.requestsTo("/switch").isEmpty())
    }

    @Test
    fun aHomeUserWhoseAccountPlexTvRefusesAsksToSignInAgain() = profileTest { h ->
        h.plexTv = { plexTvAnswer(it) }
        h.store(plexAccount())
        h.cacheHomeUsers("plex.account", user)
        h.data.profiles.upsert(local("local-a"))
        h.identity.setActiveProfileId("local-a")
        assertTrue(h.startAndSettle())
        h.pins = mutableListOf("1234")

        assertEquals(ProfileSwitchResult.SIGN_IN_REJECTED, h.services.switchProfile(h.profile(homeId), h.pinPrompt))

        assertEquals("local-a", h.services.active.value?.id)
        assertEquals(1, h.requestsTo("/switch").size)
    }

    @Test
    fun anOfflineProfileOwningDownloadsStaysActive() = profileTest { h ->
        h.twoLocals(HealthStatus.OFFLINE)
        h.data.downloadLibrary.addDownloadOwner("local-b", "jf-machine:item-1")

        assertEquals(ProfileSwitchResult.SWITCHED, h.services.switchProfile(h.profile("local-b"), h.pinPrompt))

        assertEquals("local-b", h.services.active.value?.id)
        assertEquals("local-b", h.identity.activeProfileId())
    }

    private val jfA = jellyfin("user-a")
    private val jfB = jellyfin("user-b")

    /** local-a, active and bound, and local-b, each its own user of one Jellyfin server, each owning a download. */
    private suspend fun ProfileHarness.twoUsersOfOneServer() {
        for ((id, jf) in listOf("local-a" to jfA, "local-b" to jfB)) {
            store(jf)
            data.profiles.upsert(local(id))
            bindings.upsert(ProfileConnection(id, jf.id, jf.accessToken, jf.userId))
            data.downloadLibrary.addDownloadOwner(id, "jf-machine:item-$id")
        }
        identity.setActiveProfileId("local-a")
        assertTrue(startAndSettle())
    }

    /** The active profile is [id], bound, and its server answers as [jf]'s user. */
    private fun ProfileHarness.assertRunsAs(id: String, jf: JellyfinConnection) {
        assertEquals(id, services.active.value?.id)
        assertTrue(services.areOf(id))
        assertEquals(jf.id, assertIs<MediaBrowserServerClient>(manager.client(jf.serverId)).connection.id)
    }

    @Test
    fun goingBackFromAProfileKeptOfflineBindsTheFirstOnesOwnUserAgain() = profileTest { h ->
        h.twoUsersOfOneServer()
        h.mediaBrowser.health += mapOf(jfA.id to HealthStatus.OFFLINE, jfB.id to HealthStatus.OFFLINE)
        assertEquals(ProfileSwitchResult.SWITCHED, h.services.switchProfile(h.profile("local-b"), h.pinPrompt))
        h.mediaBrowser.health.clear()
        h.manager.reconnectOfflineServers()
        h.assertRunsAs("local-b", jfB)

        assertEquals(ProfileSwitchResult.SWITCHED, h.services.switchProfile(h.profile("local-a"), h.pinPrompt))

        h.assertRunsAs("local-a", jfA)
        assertTrue(h.manager.isServerOnline(jfA.serverId))
    }

    @Test
    fun goingBackWhileStillOfflineReconnectsTheFirstOnesOwnUser() = profileTest { h ->
        h.twoUsersOfOneServer()
        h.mediaBrowser.health += mapOf(jfA.id to HealthStatus.OFFLINE, jfB.id to HealthStatus.OFFLINE)
        assertEquals(ProfileSwitchResult.SWITCHED, h.services.switchProfile(h.profile("local-b"), h.pinPrompt))

        assertEquals(ProfileSwitchResult.SWITCHED, h.services.switchProfile(h.profile("local-a"), h.pinPrompt))
        h.mediaBrowser.health.clear()
        h.manager.reconnectOfflineServers()

        h.assertRunsAs("local-a", jfA)
        assertTrue(h.manager.isServerOnline(jfA.serverId))
    }

    @Test
    fun aProfileKeptOfflineThatGoesLeavesNoServer() = profileTest { h ->
        h.twoUsersOfOneServer()
        h.mediaBrowser.health += mapOf(jfA.id to HealthStatus.OFFLINE, jfB.id to HealthStatus.OFFLINE)
        assertEquals(ProfileSwitchResult.SWITCHED, h.services.switchProfile(h.profile("local-b"), h.pinPrompt))
        assertEquals(listOf(jfB.serverId), h.manager.registeredServerIds)

        h.data.profiles.remove("local-b")
        h.services.active.first { it == null }
        h.settled()

        assertEquals(emptyList(), h.manager.registeredServerIds)
    }

    @Test
    fun aServerThatAnswersOnlyTheOtherUserIsNeverTheOtherUsers() = profileTest { h ->
        h.twoUsersOfOneServer()
        h.mediaBrowser.health[jfB.id] = HealthStatus.OFFLINE

        assertEquals(ProfileSwitchResult.SWITCHED, h.services.switchProfile(h.profile("local-b"), h.pinPrompt))
        h.assertRunsAs("local-b", jfB)
        assertFalse(h.manager.isServerOnline(jfB.serverId))

        assertEquals(ProfileSwitchResult.SWITCHED, h.services.switchProfile(h.profile("local-a"), h.pinPrompt))
        h.assertRunsAs("local-a", jfA)
        assertTrue(h.manager.isServerOnline(jfA.serverId))
    }

    @Test
    fun anAppStartedOfflineComesOnlineAsItsOwnUser() = profileTest { h ->
        h.mediaBrowser.health += mapOf(jfA.id to HealthStatus.OFFLINE, jfB.id to HealthStatus.OFFLINE)
        h.store(jfA)
        h.store(jfB)
        h.data.profiles.upsert(local("local-a"))
        h.bindings.upsert(ProfileConnection("local-a", jfA.id, jfA.accessToken, jfA.userId))
        h.identity.setActiveProfileId("local-a")
        assertFalse(h.startAndSettle())

        h.mediaBrowser.health.clear()
        h.manager.reconnectOfflineServers()

        h.assertRunsAs("local-a", jfA)
        assertTrue(h.manager.isServerOnline(jfA.serverId))
    }

    /** local-b, a Plex Home user without a kept token whose account has a stored server; plex.tv answers while [online]. */
    private suspend fun ProfileHarness.plexUserWithoutToken(online: () -> Boolean) {
        plexTv = { request ->
            if (online()) plexTvAnswer(request, switchToken = "b-token", resourcesBody = resources(serverJson(accessToken = "b-token"))) else jsonResponse("{}", 503)
        }
        store(plexAccount())
        data.profiles.upsert(local("local-b"))
        bindings.upsert(ProfileConnection("local-b", "plex.account", null, homeUser().uuid))
        data.downloadLibrary.addDownloadOwner("local-b", "srv-1:item-1")
    }

    @Test
    fun aPlexProfileKeptOfflineBindsItsServersOnceTheNetworkIsBack() = profileTest { h ->
        var online = false
        h.plexUserWithoutToken { online }
        h.data.profiles.upsert(local("local-a"))
        h.identity.setActiveProfileId("local-a")
        assertTrue(h.startAndSettle())
        assertEquals(ProfileSwitchResult.SWITCHED, h.services.switchProfile(h.profile("local-b"), h.pinPrompt))
        assertEquals(emptyList(), h.manager.onlineServerIds)

        online = true
        h.connectivity.emit(Connectivity.of(ConnectivityLink.WIFI))
        advanceTimeBy(5.seconds)

        assertTrue(h.settled().succeeded)
        assertEquals(listOf(ServerId("srv-1")), h.manager.onlineServerIds)
        assertFalse(h.manager.isRegisteredForOtherProfile(ServerId("srv-1"), "local-b"))
    }

    @Test
    fun aProfilePickedOnOpenWhileOfflineBindsOnceTheNetworkIsBack() = profileTest { h ->
        var online = false
        h.plexUserWithoutToken { online }
        h.data.profiles.upsert(local("local-a"))
        h.identity.setActiveProfileId("local-a")
        h.data.deviceSettings.set(AppSettings.requireProfileSelectionOnOpen, true)
        h.startAndSettle()
        assertTrue(h.services.bindState.value.awaitsPick)
        assertEquals(ProfileSwitchResult.SWITCHED, h.services.switchProfile(h.profile("local-b"), h.pinPrompt))

        online = true
        h.connectivity.emit(Connectivity.of(ConnectivityLink.WIFI))
        advanceTimeBy(5.seconds)

        assertFalse(h.settled().awaitsPick)
        assertEquals(listOf(ServerId("srv-1")), h.manager.onlineServerIds)
    }

    @Test
    fun aNetworkThatComesUpWhileTheBindStillFailsIsNotMissed() = profileTest { h ->
        h.plexUserWithoutToken { true }
        val answer = h.plexTv
        val asked = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        h.plexTv = { request ->
            if (request.url.encodedPath.endsWith("/switch") && asked.complete(Unit)) {
                gate.await()
                // Not retried by the client, so the bind fails.
                jsonResponse("{}", 404)
            } else {
                answer(request)
            }
        }
        h.data.profiles.upsert(local("local-a"))
        h.identity.setActiveProfileId("local-a")
        assertTrue(h.startAndSettle())
        val switch = async { h.services.switchProfile(h.profile("local-b"), h.pinPrompt) }
        asked.await()

        h.connectivity.emit(Connectivity.of(ConnectivityLink.WIFI))
        advanceTimeBy(3.seconds)
        gate.complete(Unit)

        assertEquals(ProfileSwitchResult.SWITCHED, switch.await())
        assertTrue(h.services.bindState.value.succeeded)
        assertEquals(listOf(ServerId("srv-1")), h.manager.onlineServerIds)
    }

    @Test
    fun aProtectedHomeUserKeptOfflineBindsWithTheTokenItsPinGave() = profileTest { h ->
        var online = false
        h.plexTv = { request ->
            val body = resources(serverJson(accessToken = "fresh-user-token"))
            if (online || request.url.encodedPath.endsWith("/switch")) plexTvAnswer(request, "fresh-user-token", body) else jsonResponse("{}", 503)
        }
        h.services.pinPrompt = h.pinPrompt
        h.store(plexAccount())
        h.cacheHomeUsers("plex.account", user)
        h.data.downloadLibrary.addDownloadOwner(homeId, "srv-1:item-1")
        h.data.profiles.upsert(local("local-a"))
        h.identity.setActiveProfileId("local-a")
        assertTrue(h.startAndSettle())
        h.pins = mutableListOf("1234")
        assertEquals(ProfileSwitchResult.SWITCHED, h.services.switchProfile(h.profile(homeId), h.pinPrompt))
        assertFalse(h.services.bindState.value.succeeded)

        online = true
        h.connectivity.emit(Connectivity.of(ConnectivityLink.WIFI))
        advanceTimeBy(5.seconds)

        assertTrue(h.settled().succeeded)
        assertEquals(listOf(ServerId("srv-1")), h.manager.onlineServerIds)
        assertEquals(1, h.requestsTo("/switch").size)
        assertEquals(1, h.prompts.size)
    }

    @Test
    fun aNetworkThatComesBackAsksForNoPin() = profileTest { h ->
        h.plexTv = { plexTvAnswer(it, switchToken = "fresh-user-token") }
        h.services.pinPrompt = h.pinPrompt
        h.store(plexAccount())
        h.cacheHomeUsers("plex.account", user)
        h.identity.setActiveProfileId(homeId)
        h.services.start(allowInitialPinPrompt = false)
        h.services.bootRoute()
        assertFalse(h.services.awaitBindingSettle())

        repeat(2) {
            h.connectivity.emit(Connectivity.of(ConnectivityLink.WIFI))
            advanceTimeBy(5.seconds)
        }

        assertEquals(emptyList(), h.prompts)
        assertFalse(h.settled().succeeded)
    }

    @Test
    fun aPlexProfileTheAppStartedWithOfflineBindsOnceTheNetworkIsBack() = profileTest { h ->
        var online = false
        h.plexUserWithoutToken { online }
        h.identity.setActiveProfileId("local-b")
        assertFalse(h.startAndSettle())

        online = true
        h.connectivity.emit(Connectivity.of(ConnectivityLink.WIFI))
        advanceTimeBy(5.seconds)

        assertTrue(h.settled().succeeded)
        assertEquals(listOf(ServerId("srv-1")), h.manager.onlineServerIds)
    }

    @Test
    fun anOfflineProfileWithoutDownloadsRollsBack() = profileTest { h ->
        h.twoLocals(HealthStatus.OFFLINE)

        assertEquals(ProfileSwitchResult.FAILED, h.services.switchProfile(h.profile("local-b"), h.pinPrompt))

        assertEquals("local-a", h.services.active.value?.id)
        assertEquals("local-a", h.identity.activeProfileId())
        assertTrue(h.services.bindState.value.succeeded)
    }

    @Test
    fun aFailureOtherThanConnectivityRollsBackDespiteDownloads() = profileTest { h ->
        h.plexTv = { request ->
            if (request.url.encodedPath.endsWith("/switch")) plexTvAnswer(request, switchToken = "user-token") else jsonResponse("{}", 500)
        }
        h.store(plexAccount(servers = emptyList()))
        h.data.profiles.upsert(local("local-a"))
        h.data.profiles.upsert(local("local-b"))
        h.bindings.upsert(ProfileConnection("local-b", "plex.account", null, homeUser().uuid))
        h.data.downloadLibrary.addDownloadOwner("local-b", "srv-1:item-1")
        h.identity.setActiveProfileId("local-a")
        assertTrue(h.startAndSettle())

        // plex.tv fails with no server known: not an offline profile.
        assertEquals(ProfileSwitchResult.FAILED, h.services.switchProfile(h.profile("local-b"), h.pinPrompt))
        assertEquals("local-a", h.services.active.value?.id)
    }

    @Test
    fun goingBackToAPlexHomeProfileUsesItsTokenWithoutItsPin() = profileTest { h ->
        h.plexTv = { plexTvAnswer(it, resourcesBody = resources(serverJson(accessToken = "home-user-token"))) }
        h.services.pinPrompt = h.pinPrompt
        h.store(plexAccount(servers = listOf(plexServer(accessToken = "home-user-token"))))
        h.cacheHomeUsers("plex.account", user)
        h.bindings.upsert(ProfileConnection(homeId, "plex.account", "home-user-token", user.uuid))
        h.data.profiles.upsert(local("local-b"))
        val jf = jellyfin()
        h.store(jf)
        h.mediaBrowser.health[jf.id] = HealthStatus.OFFLINE
        h.bindings.upsert(ProfileConnection("local-b", jf.id, jf.accessToken, jf.userId))
        h.identity.setActiveProfileId(homeId)
        assertTrue(h.startAndSettle())

        assertEquals(ProfileSwitchResult.FAILED, h.services.switchProfile(h.profile("local-b"), h.pinPrompt))

        assertEquals(homeId, h.services.active.value?.id)
        assertTrue(h.services.bindState.value.succeeded)
        assertEquals(emptyList(), h.prompts)
        assertTrue(h.requestsTo("/switch").isEmpty())
        assertEquals(listOf(com.edde746.plezy.model.ServerId("srv-1")), h.manager.onlineServerIds)
    }

    @Test
    fun aSwitchAskedForWhileAnotherWaitsForItsPinStaysActive() = profileTest { h ->
        h.data.profiles.upsert(local("local-c"))
        h.twoLocals(HealthStatus.ONLINE, bPin = "1234")
        val asked = CompletableDeferred<Unit>()
        val typed = CompletableDeferred<String?>()
        val first = async {
            h.services.switchProfile(h.profile("local-b")) { _, _ ->
                asked.complete(Unit)
                typed.await()
            }
        }
        asked.await()

        assertEquals(ProfileSwitchResult.SWITCHED, h.services.switchProfile(h.profile("local-c"), h.pinPrompt))
        typed.complete("1234")

        assertEquals(ProfileSwitchResult.CANCELLED, first.await())
        assertEquals("local-c", h.services.active.value?.id)
        assertEquals("local-c", h.identity.activeProfileId())
    }

    @Test
    fun aSwitchAskedForWhilePlexTvChecksAHomeUsersPinStaysActive() = profileTest { h ->
        val switchAsked = CompletableDeferred<Unit>()
        val switchAnswered = CompletableDeferred<Unit>()
        h.plexTv = { request ->
            if (request.url.encodedPath.endsWith("/switch")) {
                switchAsked.complete(Unit)
                switchAnswered.await()
            }
            plexTvAnswer(request, switchToken = "fresh-user-token", resourcesBody = resources(serverJson(accessToken = "fresh-user-token")))
        }
        h.store(plexAccount(servers = listOf(plexServer(accessToken = "fresh-user-token"))))
        h.cacheHomeUsers("plex.account", user)
        h.data.profiles.upsert(local("local-a"))
        h.data.profiles.upsert(local("local-b"))
        h.identity.setActiveProfileId("local-a")
        assertTrue(h.startAndSettle())
        h.pins = mutableListOf("1234")
        val first = async { h.services.switchProfile(h.profile(homeId), h.pinPrompt) }
        switchAsked.await()

        assertEquals(ProfileSwitchResult.SWITCHED, h.services.switchProfile(h.profile("local-b"), h.pinPrompt))
        switchAnswered.complete(Unit)

        assertEquals(ProfileSwitchResult.CANCELLED, first.await())
        assertEquals("local-b", h.services.active.value?.id)
        assertEquals("local-b", h.identity.activeProfileId())
    }

    @Test
    fun verifyProfilePinChecksOnlyLocalProfiles() {
        assertTrue(verifyProfilePin(local("local-a"), "anything"))
        assertTrue(verifyProfilePin(local("local-a", pin = "1234"), "1234"))
        assertEquals(false, verifyProfilePin(local("local-a", pin = "1234"), "0000"))
        assertEquals(false, verifyProfilePin(PlexHomeProfile.virtualPlexHome("plex.account", user), "1234"))
    }
}
