package com.edde746.plezy

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.edde746.plezy.net.NetworkState
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowConnectivityManager
import kotlin.test.AfterTest
import kotlin.test.assertEquals

/** A system that refuses to say what the network is doesn't end the process as it starts: the app counts as online. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ProcessNetworkTest.RefusingConnectivityManager::class])
class ProcessNetworkTest {
    @Implements(ConnectivityManager::class)
    class RefusingConnectivityManager : ShadowConnectivityManager() {
        @Implementation
        override fun getNetworkCapabilities(network: Network?): NetworkCapabilities? {
            if (refusesReads) throw SecurityException("Package android does not belong to 10308")
            return super.getNetworkCapabilities(network)
        }

        @Implementation
        override fun registerDefaultNetworkCallback(callback: ConnectivityManager.NetworkCallback?) {
            registration?.let { throw it }
            super.registerDefaultNetworkCallback(callback)
        }

        companion object {
            var refusesReads = false
            var registration: RuntimeException? = null
        }
    }

    private fun started() = ProcessNetwork(RuntimeEnvironment.getApplication()) { emptyList() }.apply { start() }.state

    @AfterTest
    fun allow() {
        RefusingConnectivityManager.refusesReads = false
        RefusingConnectivityManager.registration = null
    }

    @Test
    fun `a refused read counts as online and metered`() {
        RefusingConnectivityManager.refusesReads = true
        assertEquals(NetworkState(online = true, metered = true), started())
    }

    @Test
    fun `an offline start whose changes are refused does not stay offline`() {
        RuntimeEnvironment.getApplication().getSystemService(ConnectivityManager::class.java).let {
            (org.robolectric.Shadows.shadowOf(it)).setDefaultNetworkActive(false)
            (org.robolectric.Shadows.shadowOf(it)).setActiveNetworkInfo(null)
        }
        assertEquals(NetworkState.OFFLINE, started())
        for (refusal in listOf(SecurityException("no"), IllegalArgumentException("no"))) {
            RefusingConnectivityManager.registration = refusal
            assertEquals(NetworkState(online = true, metered = true), started())
        }
    }

    @Test
    fun `a WiFi start whose changes are refused counts as metered`() {
        val connectivity = RuntimeEnvironment.getApplication().getSystemService(ConnectivityManager::class.java)
        val wifi = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
        org.robolectric.Shadows.shadowOf(wifi).apply {
            addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        }
        org.robolectric.Shadows.shadowOf(connectivity).setNetworkCapabilities(connectivity.activeNetwork, wifi)
        assertEquals(NetworkState(online = true, metered = false, network = connectivity.activeNetwork.toString()), started())
        RefusingConnectivityManager.registration = SecurityException("no")
        assertEquals(NetworkState(online = true, metered = true), started())
    }
}
