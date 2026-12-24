package com.edde746.plezy.app

import com.edde746.plezy.catalog.CatalogSourceId
import com.edde746.plezy.data.connections.ConnectionStore
import com.edde746.plezy.profiles.PlexHomeProfile
import com.edde746.plezy.profiles.ProfileConnection
import com.edde746.plezy.profiles.ProfileConnectionRegistry
import com.edde746.plezy.profiles.ProfileIdentity
import com.edde746.plezy.profiles.homeUser
import com.edde746.plezy.profiles.plexAccount
import com.edde746.plezy.profiles.stored
import com.edde746.plezy.secrets.MemorySecretStore
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.minutes

/** A Plex Home user as the active profile, plex.tv answering nothing. */
class AppPlexHomeTest {
    private val user = homeUser(title = "Kid")
    private val profile = PlexHomeProfile.virtualPlexHome("plex.account", user)

    private suspend fun TestScope.app(token: String?): AppSession {
        val data = testData()
        val secrets = MemorySecretStore()
        ConnectionStore(data, secrets).upsert(plexAccount().stored())
        val identity = ProfileIdentity(data)
        identity.savePlexHomeUsers("plex.account", listOf(user))
        if (token != null) ProfileConnectionRegistry(data, secrets).upsert(ProfileConnection(profile.id, "plex.account", token, user.uuid))
        identity.setActiveProfileId(profile.id)
        return AppSession(testGraph(data, secrets = secrets), FakeAppPlatform()).also { advanceTimeBy(1.minutes) }
    }

    @Test
    fun `Explore shows Plex to a Home user with its own token and never as the owner`() = runTest {
        val own = app(token = "kid-token")
        assertEquals(listOf(CatalogSourceId.PLEX), own.catalogSources.value.connected.map { it.id })
        own.close()

        val none = app(token = null)
        assertEquals(profile.id, none.profiles.active.value?.id)
        assertEquals(emptyList(), none.catalogSources.value.connected.map { it.id })
        none.close()
    }
}
