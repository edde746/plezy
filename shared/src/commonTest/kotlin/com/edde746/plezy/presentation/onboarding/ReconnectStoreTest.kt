package com.edde746.plezy.presentation.onboarding

import com.edde746.plezy.net.NetworkState
import com.edde746.plezy.profiles.ProfileHarness
import com.edde746.plezy.profiles.profileTest
import com.edde746.plezy.servers.ConnectivityProbe
import com.edde746.plezy.servers.NetworkStateConnectivitySource
import com.edde746.plezy.strings.T
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlin.test.Test
import kotlin.test.assertEquals

class ReconnectStoreTest {
    private suspend fun TestScope.reconnectMessage(h: ProfileHarness, online: Boolean): String? {
        val network = ConnectivityProbe(NetworkStateConnectivitySource(MutableStateFlow(NetworkState(online = online, metered = false))))
        val store = ReconnectStore(h.services, h.manager, h.servers, network, backgroundScope)
        store.reconnect()
        return store.state.first { !it.reconnecting }.message
    }

    @Test
    fun aFailedReconnectWithoutANetworkSaysSo() = profileTest { h ->
        assertEquals(T.errors.noNetwork, reconnectMessage(h, online = false))
    }

    @Test
    fun aFailedReconnectWithANetworkBlamesTheServer() = profileTest { h ->
        assertEquals(T.errors.connectionFailed, reconnectMessage(h, online = true))
    }
}
