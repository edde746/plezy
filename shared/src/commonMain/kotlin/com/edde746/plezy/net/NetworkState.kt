package com.edde746.plezy.net

/**
 * The device's network as the platform reports it ([com.edde746.plezy.app.AppBootstrap.onNetworkChanged]): Home,
 * Discover and Search show an offline state without it, downloads hold back on a [metered] one with Wi-Fi only on.
 *
 * @param online some network is up that may reach the internet.
 * @param metered the network costs per byte (cellular, a hotspot, a constrained or expensive path).
 * @param network names the network the platform uses now, in its own way: another name is another network, though it be
 *   online and metered as the last one was (Wi-Fi to Ethernet, a VPN that connects). The servers are looked for anew on it.
 */
data class NetworkState(val online: Boolean, val metered: Boolean, val network: String = "") {
    companion object {
        /** Until the platform reports otherwise (and on desktop, which assumes an unmetered network). */
        val ONLINE: NetworkState = NetworkState(online = true, metered = false)
        val OFFLINE: NetworkState = NetworkState(online = false, metered = false)
    }
}
