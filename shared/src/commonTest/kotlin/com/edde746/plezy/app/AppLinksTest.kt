package com.edde746.plezy.app

import com.edde746.plezy.data.connections.ConnectionStore
import com.edde746.plezy.playback.session.PlayRequest
import com.edde746.plezy.profiles.LocalProfile
import com.edde746.plezy.profiles.ProfileConnection
import com.edde746.plezy.profiles.ProfileConnectionRegistry
import com.edde746.plezy.profiles.ProfileIdentity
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
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** Links in the running app, its one server (Ben's) never answering. */
class AppLinksTest {
    private suspend fun TestScope.app(active: String): Pair<AppSession, FakeAppPlatform> {
        val data = testData()
        val secrets = MemorySecretStore()
        data.profiles.upsert(LocalProfile(id = "a", displayName = "Ann", createdAt = 0))
        data.profiles.upsert(LocalProfile(id = "b", displayName = "Ben", createdAt = 0))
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
}
