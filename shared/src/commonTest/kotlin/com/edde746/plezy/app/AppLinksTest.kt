package com.edde746.plezy.app

import com.edde746.plezy.data.connections.ConnectionStore
import com.edde746.plezy.playback.session.PlayRequest
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.profiles.BootRoute
import com.edde746.plezy.profiles.LocalProfile
import com.edde746.plezy.profiles.ProfileConnection
import com.edde746.plezy.profiles.ProfileConnectionRegistry
import com.edde746.plezy.profiles.ProfileIdentity
import com.edde746.plezy.profiles.computePinHash
import com.edde746.plezy.profiles.jellyfin
import com.edde746.plezy.profiles.stored
import com.edde746.plezy.secrets.MemorySecretStore
import com.edde746.plezy.strings.T
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** Links in the running app, its one server (Ben's) never answering. */
class AppLinksTest {
    private suspend fun TestScope.app(active: String, pin: String? = null): Pair<AppSession, FakeAppPlatform> {
        val data = testData()
        val secrets = MemorySecretStore()
        data.profiles.upsert(LocalProfile(id = "a", displayName = "Ann", createdAt = 0))
        data.profiles.upsert(LocalProfile(id = "b", displayName = "Ben", pinHash = pin?.let(::computePinHash), createdAt = 0))
        val server = jellyfin()
        ConnectionStore(data, secrets).upsert(server.stored())
        ProfileConnectionRegistry(data, secrets).upsert(ProfileConnection("b", server.id, server.accessToken, server.userId))
        ProfileIdentity(data).setActiveProfileId(active)
        val platform = FakeAppPlatform()
        return AppSession(testGraph(data, secrets = secrets), platform)
            // The servers' answers come off the test's scheduler.
            .also { app -> app.profiles.bindState.first { !it.unsettled } } to platform
    }

    @Test
    fun `backing out of the PIN a link asks leaves the video playing`() = runTest {
        val (app, platform) = app(active = "a", pin = "1234")
        app.play(PlayRequest.Url("http://h/video.mkv"))
        runCurrent()

        app.links.open("plezy://open?profile=b")
        app.onboarding.pin.request.filterNotNull().first()
        app.onboarding.pin.cancel()
        runCurrent()

        assertNotNull(app.playbacks.active.value)
        assertEquals(1, platform.playbacks.size)
        app.close()
    }

    @Test
    fun `a video started by hand stops a link still waiting for its server`() = runTest {
        val (app, platform) = app(active = "b")
        app.links.open("plezy://play?server=jf-machine&id=1")
        advanceTimeBy(1.seconds)
        app.play(PlayRequest.Url("http://h/video.mkv"))
        advanceTimeBy(5.minutes)
        runCurrent()
        assertEquals(1, platform.playbacks.size)
        assertNull(app.links.message.value)
        app.close()
    }

    @Test
    fun `a link whose profile switch fails says so`() = runTest {
        val (app, _) = app(active = "a")
        app.links.open("plezy://open?profile=Ben")
        assertEquals(T.errors.failedToSwitchProfile("Ben"), app.links.message.filterNotNull().first())
        assertEquals("a", app.profiles.active.value?.id)
        app.close()
    }

    @Test
    fun `a newer link takes the PIN of the one it replaces off the screen`() = runTest {
        val (app, _) = app(active = "a", pin = "1234")
        app.links.open("plezy://open?profile=Ben")
        val pin = app.onboarding.pin
        assertEquals("Ben", pin.request.filterNotNull().first().title)

        app.links.open("plezy://open")
        runCurrent()
        assertNull(pin.request.value)
        assertFalse(app.links.selectsProfile)
        assertNull(app.links.message.value)
        assertEquals("a", app.profiles.active.value?.id)
        app.close()
    }

    @Test
    fun `a video started by hand takes the PIN of a link off the screen`() = runTest {
        val (app, platform) = app(active = "a", pin = "1234")
        app.links.open("plezy://open?profile=Ben")
        app.onboarding.pin.request.filterNotNull().first()
        app.play(PlayRequest.Url("http://h/video.mkv"))
        runCurrent()
        assertNull(app.onboarding.pin.request.value)
        assertEquals(1, platform.playbacks.size)
        assertNotNull(app.player.value)
        app.close()
    }

    @Test
    fun `a link waits for a required profile choice and then runs once`() = runTest {
        val (app, _) = app(active = "a")
        app.onboarding.enter(BootRoute.PICK_PROFILE, recoveryRequired = false)
        app.links.open("plezy://play?server=gone&id=1&profile=Ann")
        advanceTimeBy(5.minutes)
        assertNull(app.links.message.value, "it neither plays nor gives up under the picker")

        app.onboarding.profileChosen(Route.ProfilePicker(required = true))
        assertEquals(T.deepLinks.serverUnavailable, app.links.message.filterNotNull().first())
        app.links.dismissMessage(T.deepLinks.serverUnavailable)
        advanceTimeBy(5.minutes)
        assertNull(app.links.message.value)
        app.close()
    }
}
