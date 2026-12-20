package com.edde746.plezy.presentation.settings

import com.edde746.plezy.plex.PlexCustomAddresses
import com.edde746.plezy.settings.AppSettings
import com.edde746.plezy.settings.PlexCustomAddressMode
import com.edde746.plezy.settings.PlexServerAddressConfig
import com.edde746.plezy.strings.T
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Custom Plex Server Addresses management (global connection mode, per-server URL list, and Hub entry). */
class PlexServerAddressesPageTest {
    @AfterTest
    fun resetOverrides() {
        PlexCustomAddresses.applySettings(emptyMap(), null)
    }

    private fun sampleEndpoint(
        id: String = "srv-1",
        name: String = "MediaBox",
        activeUrl: String? = "https://192-168-1-20.abc.plex.direct:32400",
        online: Boolean = true,
        configuredUrls: List<String> = emptyList(),
        mode: PlexCustomAddressMode = if (configuredUrls.isNotEmpty()) PlexCustomAddressMode.PREFER_CUSTOM else PlexCustomAddressMode.AUTOMATIC,
    ): ServerEndpointSummary {
        val isCustom = activeUrl != null && mode != PlexCustomAddressMode.AUTOMATIC && configuredUrls.any { PlexCustomAddresses.sameUrl(it, activeUrl) }
        return ServerEndpointSummary(
            serverId = id,
            name = name,
            activeUrl = activeUrl,
            online = online,
            isCustom = isCustom,
            networkLabel = if (!online) "Offline" else if (isCustom) "Direct" else "Local",
            configuredUrls = configuredUrls,
            mode = mode,
        )
    }

    @Test
    fun addEditReorderRemoveAndGlobalModeSwitchingWorkWithoutMutatingGlobalAutomaticMode() = runTest {
        val session = FakeSettingsSession()
        session.serverEndpoints.value = listOf(sampleEndpoint())
        val fixture = settingsFixture(session = session)
        val listPage = fixture.stores.plexServerAddresses(null)
        val page = fixture.stores.plexServerAddresses("srv-1")
        assertTrue(listPage.state.value.loading)
        runCurrent()

        assertFalse(listPage.state.value.loading)
        assertFalse(page.state.value.loading)
        assertEquals(PlexCustomAddressMode.PREFER_CUSTOM, listPage.state.value.globalMode)
        assertEquals(emptyList(), page.state.value.urls)
        assertEquals(PlexCustomAddressMode.AUTOMATIC, page.state.value.mode)

        // Invalid input is rejected with an inline error.
        assertNotNull(page.addAddress("not a valid url"))
        assertEquals(emptyList(), page.state.value.urls)

        // Adding the first address expands a bare IP and persists only to device settings (never mutates PlexCustomAddresses directly).
        assertNull(page.addAddress("10.0.0.5"))
        runCurrent()
        assertEquals(listOf("http://10.0.0.5:32400"), page.state.value.urls)
        assertEquals(PlexCustomAddressMode.PREFER_CUSTOM, page.state.value.mode)
        assertNull(PlexCustomAddresses.overrideFor("MediaBox", "srv-1"))

        // Duplicate rejection (including trailing slash / case variants).
        assertEquals(T.settings.plexServerAddressDuplicate, page.addAddress("HTTP://10.0.0.5:32400/"))

        // Adding a second address appends cleanly.
        assertNull(page.addAddress("https://plex.example.test"))
        runCurrent()
        assertEquals(listOf("http://10.0.0.5:32400", "https://plex.example.test"), page.state.value.urls)

        // Reordering swaps priority cleanly.
        page.moveAddress(1, 0)
        runCurrent()
        assertEquals(listOf("https://plex.example.test", "http://10.0.0.5:32400"), page.state.value.urls)

        // Switching global mode updates effective mode everywhere while preserving saved URLs.
        listPage.setGlobalMode(PlexCustomAddressMode.CUSTOM_ONLY)
        runCurrent()
        assertEquals(PlexCustomAddressMode.CUSTOM_ONLY, listPage.state.value.globalMode)
        assertEquals(PlexCustomAddressMode.CUSTOM_ONLY, page.state.value.mode)
        assertEquals(listOf("https://plex.example.test", "http://10.0.0.5:32400"), page.state.value.urls)

        listPage.setGlobalMode(PlexCustomAddressMode.AUTOMATIC)
        runCurrent()
        assertEquals(PlexCustomAddressMode.AUTOMATIC, listPage.state.value.globalMode)
        assertEquals(PlexCustomAddressMode.AUTOMATIC, page.state.value.mode)
        assertEquals(listOf("https://plex.example.test", "http://10.0.0.5:32400"), page.state.value.urls)

        // Adding an address while global mode is AUTOMATIC keeps global mode untouched.
        assertNull(page.addAddress("http://10.0.0.6:32400"))
        runCurrent()
        assertEquals(PlexCustomAddressMode.AUTOMATIC, listPage.state.value.globalMode)
        assertEquals(PlexCustomAddressMode.AUTOMATIC, page.state.value.globalMode)
        assertEquals(PlexCustomAddressMode.AUTOMATIC, page.state.value.mode)
        assertEquals(
            listOf("https://plex.example.test", "http://10.0.0.5:32400", "http://10.0.0.6:32400"),
            page.state.value.urls,
        )
        assertEquals(PlexCustomAddressMode.AUTOMATIC, fixture.data.deviceSettings.value(AppSettings.plexCustomAddressMode))

        // Switching global mode explicitly back to PREFER_CUSTOM activates the server's saved URLs.
        listPage.setGlobalMode(PlexCustomAddressMode.PREFER_CUSTOM)
        runCurrent()
        assertEquals(PlexCustomAddressMode.PREFER_CUSTOM, page.state.value.mode)

        // Editing replaces the entry at index.
        assertNull(page.editAddress(0, "https://alt.example.test"))
        runCurrent()
        assertEquals(listOf("https://alt.example.test", "http://10.0.0.5:32400", "http://10.0.0.6:32400"), page.state.value.urls)

        // Removing all addresses cleans stored server config cleanly.
        page.removeAddress(0)
        runCurrent()
        page.removeAddress(0)
        runCurrent()
        page.removeAddress(0)
        runCurrent()
        assertEquals(emptyList(), page.state.value.urls)
        assertEquals(PlexCustomAddressMode.AUTOMATIC, page.state.value.mode)
        assertTrue(fixture.data.deviceSettings.value(AppSettings.plexServerAddressConfigs).isEmpty())

        listPage.release()
        page.release()
    }

    @Test
    fun testAddressesAndReconnectHandleSuccessWarningFailureAndErrors() = runTest {
        val session = FakeSettingsSession()
        session.serverEndpoints.value = listOf(sampleEndpoint(activeUrl = "http://10.0.0.5:32400"))
        session.onTestPlexAddresses = { _, urls ->
            PlexAddressTestSummary(
                urls.map { PlexAddressProbeResult(it, PlexAddressProbeStatus.REACHABLE, latencyMs = 4) },
            )
        }
        val fixture = settingsFixture(session = session)
        fixture.data.deviceSettings.set(
            AppSettings.plexServerAddressConfigs,
            mapOf("srv-1" to PlexServerAddressConfig(urls = listOf("http://10.0.0.5:32400"))),
        )
        val page = fixture.stores.plexServerAddresses("srv-1")
        runCurrent()

        page.testAddresses()
        runCurrent()
        assertEquals(PlexTestBannerKind.SUCCESS, page.state.value.testBanner?.kind)
        assertEquals(4L, page.state.value.probeResults["http://10.0.0.5:32400"]?.latencyMs)

        // Wrong-server response produces a WARNING banner.
        session.onTestPlexAddresses = { _, urls ->
            PlexAddressTestSummary(
                urls.map { PlexAddressProbeResult(it, PlexAddressProbeStatus.WRONG_SERVER, error = "Another server") },
            )
        }
        page.testAddresses()
        runCurrent()
        assertEquals(PlexTestBannerKind.WARNING, page.state.value.testBanner?.kind)

        // Unreachable response produces a FAILURE banner.
        session.onTestPlexAddresses = { _, urls ->
            PlexAddressTestSummary(
                urls.map { PlexAddressProbeResult(it, PlexAddressProbeStatus.UNREACHABLE, error = "Timed out") },
            )
        }
        page.testAddresses()
        runCurrent()
        assertEquals(PlexTestBannerKind.FAILURE, page.state.value.testBanner?.kind)

        // Resetting to automatic clears custom URLs cleanly.
        assertTrue(page.state.value.canResetToAutomatic)
        page.resetToAutomatic()
        runCurrent()
        assertEquals(emptyList(), page.state.value.urls)
        assertFalse(page.state.value.canResetToAutomatic)

        // Reconnect invokes per-server reconnect.
        page.reconnect()
        runCurrent()
        assertEquals(listOf<String?>("srv-1"), session.reconnectedServerIds)

        // Reconnect failure surfaces reconnectServersFailed rather than saveFailed.
        session.onReconnectServers = { throw IllegalStateException("network down") }
        page.reconnect()
        runCurrent()
        assertEquals(listOf(T.settings.reconnectServersFailed), session.notices)
        assertFalse(page.state.value.reconnecting)

        page.release()
    }

    @Test
    fun plexServerAddressesAppearsUnderAddConnectionInHubAndNotOnApple() = runTest {
        val session = FakeSettingsSession()
        session.serverEndpoints.value = listOf(
            sampleEndpoint(
                id = "srv-1",
                name = "MediaBox",
                activeUrl = "http://10.0.0.5:32400",
                configuredUrls = listOf("http://10.0.0.5:32400"),
                mode = PlexCustomAddressMode.PREFER_CUSTOM,
            ),
            sampleEndpoint(id = "srv-2", name = "MusicBox", activeUrl = "https://192-168-1-25.abc.plex.direct:32400"),
        )
        val fixture = settingsFixture(session = session)
        val hub = fixture.page(SettingsPageId.HUB)
        runCurrent()

        val connectionsGroup = hub.store.state.value.groups.first { it.id == "connections" }
        val rowIds = connectionsGroup.rows.map { it.id }
        assertEquals(HubPage.ADD_CONNECTION, rowIds[0])
        assertEquals(HubPage.PLEX_SERVER_ADDRESSES, rowIds[1])
        assertEquals(T.settings.plexServerAddressesActiveOne, (connectionsGroup.rows[1] as SettingLinkRow).caption)

        hub.store.activate(HubPage.PLEX_SERVER_ADDRESSES)
        runCurrent()
        assertEquals<SettingsEvent>(SettingsEvent.Open(SettingsPageId.PLEX_SERVER_ADDRESSES, null), hub.events.last())

        // Apple platforms hide Compose-only Plex Server Addresses rows so Swift never opens EmptyView().
        val iosFixture = settingsFixture(
            platform = SettingsPlatform(os = "iOS", deviceModel = "iPhone", formFactor = com.edde746.plezy.model.FormFactor.HANDHELD),
            session = session,
        )
        val iosHub = iosFixture.page(SettingsPageId.HUB)
        runCurrent()
        assertFalse(iosHub.has(HubPage.PLEX_SERVER_ADDRESSES))
    }

    @Test
    fun nameKeyedConfigRemovalAndResetDoNotResurrectUrls() = runTest {
        val session = FakeSettingsSession()
        session.serverEndpoints.value = listOf(sampleEndpoint(id = "srv-1", name = "MediaBox"))
        val fixture = settingsFixture(session = session)
        fixture.data.deviceSettings.set(
            AppSettings.plexServerAddressConfigs,
            mapOf("mediabox" to PlexServerAddressConfig(urls = listOf("http://10.0.0.9:32400"))),
        )
        val page = fixture.stores.plexServerAddresses(serverId = "srv-1")
        runCurrent()
        assertEquals(listOf("http://10.0.0.9:32400"), page.state.value.urls)

        // Removing the last URL of a name-keyed config must not resurrect it.
        page.removeAddress(0)
        runCurrent()
        assertEquals(emptyList(), page.state.value.urls)
        assertEquals(emptyMap(), fixture.data.deviceSettings.value(AppSettings.plexServerAddressConfigs))

        // Reset also clears name-keyed configs cleanly.
        fixture.data.deviceSettings.set(
            AppSettings.plexServerAddressConfigs,
            mapOf("mediabox" to PlexServerAddressConfig(urls = listOf("http://10.0.0.9:32400"))),
        )
        runCurrent()
        assertEquals(listOf("http://10.0.0.9:32400"), page.state.value.urls)
        page.resetToAutomatic()
        runCurrent()
        assertEquals(emptyList(), page.state.value.urls)
        page.release()
    }
}
