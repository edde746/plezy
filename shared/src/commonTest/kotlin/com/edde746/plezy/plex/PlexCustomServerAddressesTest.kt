package com.edde746.plezy.plex

import com.edde746.plezy.settings.PlexCustomAddressMode
import com.edde746.plezy.settings.PlexServerAddressConfig
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlexCustomServerAddressesTest {
    @AfterTest
    fun resetOverrides() {
        PlexCustomAddresses.applySettings(emptyMap(), null)
    }

    private fun sampleServer(name: String = "MediaBox", id: String = "srv-1") = PlexServer(
        name = name,
        clientIdentifier = id,
        accessToken = "tok",
        connections = listOf(
            PlexConnection("https", "192.168.1.20", 32400, "https://192-168-1-20.abc.plex.direct:32400", local = true, relay = false, ipv6 = false),
            PlexConnection("https", "1.2.3.4", 32400, "https://1-2-3-4.abc.plex.direct:32400", local = false, relay = false, ipv6 = false),
        ),
        owned = true,
        httpsRequired = true,
        publicAddressMatches = true,
    )

    @Test
    fun scopedConfigLeadsCandidatesForMatchingServerOnly() {
        PlexCustomAddresses.setServerConfigs(
            mapOf("srv-1" to PlexServerAddressConfig(urls = listOf("http://10.0.0.5:32400"))),
        )
        val matching = sampleServer("MediaBox", "srv-1")
        val other = sampleServer("OtherBox", "srv-2")

        val matchingCandidates = matching.prioritizedCandidates()
        assertEquals("http://10.0.0.5:32400", matchingCandidates.first().url)
        assertTrue(matchingCandidates.first().isCustom)
        assertTrue(matchingCandidates.first().connection.local)
        assertEquals(3, matchingCandidates.size)

        val otherCandidates = other.prioritizedCandidates()
        assertFalse(otherCandidates.any { it.isCustom })
        assertEquals(2, otherCandidates.size)
    }

    @Test
    fun nameKeyedConfigMatchesCaseInsensitivelyAndCustomOnlyDropsPublishedConnections() {
        PlexCustomAddresses.applySettings(
            configs = mapOf("mediabox" to PlexServerAddressConfig(urls = listOf("https://plex.example.test"))),
            globalMode = PlexCustomAddressMode.CUSTOM_ONLY,
        )
        val server = sampleServer("MediaBox", "srv-1")

        val candidates = server.prioritizedCandidates()
        assertEquals(listOf("https://plex.example.test"), candidates.map { it.url })
        assertFalse(candidates.single().connection.local)
        assertEquals(listOf("https://plex.example.test"), server.prioritizedEndpointUrls("https://1-2-3-4.abc.plex.direct:32400"))
    }

    @Test
    fun globalModeControlsPreferCustomCustomOnlyAndAutomaticAcrossConfiguredServers() {
        val media = sampleServer("MediaBox", "srv-1")
        val music = sampleServer("MusicBox", "srv-2")

        // Default global mode is PREFER_CUSTOM; servers without custom URLs resolve as AUTOMATIC.
        assertEquals(PlexCustomAddressMode.PREFER_CUSTOM, PlexCustomAddresses.effectiveGlobalMode())
        assertEquals(PlexCustomAddressMode.AUTOMATIC, PlexCustomAddresses.resolveFor(music).mode)
        assertEquals(PlexAddressSource.AUTOMATIC, PlexCustomAddresses.resolveFor(music).source)

        // Multiple structured URLs in PREFER_CUSTOM lead published connections.
        PlexCustomAddresses.setServerConfigs(
            mapOf("srv-1" to PlexServerAddressConfig(urls = listOf("http://10.0.0.5:32400", "https://plex.example.test"))),
        )
        val initial = PlexCustomAddresses.resolveFor(media)
        assertEquals(listOf("http://10.0.0.5:32400", "https://plex.example.test"), initial.urls)
        assertEquals(PlexCustomAddressMode.PREFER_CUSTOM, initial.mode)
        assertEquals(PlexAddressSource.USER, initial.source)
        val preferCandidates = media.prioritizedCandidates()
        assertEquals(listOf("http://10.0.0.5:32400", "https://plex.example.test"), preferCandidates.take(2).map { it.url })
        assertEquals(4, preferCandidates.size)

        // Global CUSTOM_ONLY drops published connections for servers WITH custom addresses, while leaving others automatic.
        PlexCustomAddresses.setGlobalMode(PlexCustomAddressMode.CUSTOM_ONLY)
        assertEquals(listOf("http://10.0.0.5:32400", "https://plex.example.test"), media.prioritizedCandidates().map { it.url })
        assertEquals(2, music.prioritizedCandidates().size)
        assertFalse(music.prioritizedCandidates().any { it.isCustom })

        // Global AUTOMATIC suppresses custom overrides while preserving saved URLs.
        PlexCustomAddresses.setGlobalMode(PlexCustomAddressMode.AUTOMATIC)
        val disabled = PlexCustomAddresses.resolveFor(media)
        assertEquals(PlexCustomAddressMode.AUTOMATIC, disabled.mode)
        assertEquals(listOf("http://10.0.0.5:32400", "https://plex.example.test"), disabled.urls)
        assertNull(disabled.activeOverride)
        assertFalse(media.prioritizedCandidates().any { it.isCustom })
    }

    @Test
    fun canonicalUrlComparisonMatchesCaseTrailingSlashAndDefaultPorts() {
        PlexCustomAddresses.applySettings(
            configs = mapOf("srv-1" to PlexServerAddressConfig(urls = listOf("https://plex.example.test"))),
            globalMode = PlexCustomAddressMode.CUSTOM_ONLY,
        )
        val server = sampleServer("MediaBox", "srv-1")

        assertTrue(PlexCustomAddresses.isCustomUrl("MediaBox", "srv-1", "HTTPS://Plex.Example.Test:443/"))
        assertFalse(PlexCustomAddresses.isCustomUrl("MediaBox", "srv-1", "https://1-2-3-4.abc.plex.direct:32400"))

        val candidate = server.candidateForUrl("HTTPS://Plex.Example.Test:443/")
        assertNotNull(candidate)
        assertTrue(candidate.isCustom)

        // Preferred URL differing only in case, trailing slash, or default port stays allowed and deduplicated.
        val urls = server.prioritizedEndpointUrls("HTTPS://Plex.Example.Test:443/")
        assertEquals(listOf("HTTPS://Plex.Example.Test:443/"), urls)

        // Path case stays distinct.
        assertFalse(PlexCustomAddresses.sameUrl("https://plex.example.test/Plex", "https://plex.example.test/plex"))
    }

    @Test
    fun parseAddressEntriesExpandsBareIpsDeduplicatesCanonicallyAndReportsInvalidTokens() {
        val (valid, invalid) = PlexCustomAddresses.parseAddressEntries(
            "10.0.0.5, 10.0.0.6/, 10.0.0.7/plex, HTTPS://Plex.Example.Test:32400/, https://plex.example.test:32400, not a url",
        )
        assertEquals(
            listOf(
                "http://10.0.0.5:32400",
                "http://10.0.0.6:32400",
                "http://10.0.0.7:32400/plex",
                "https://plex.example.test:32400",
            ),
            valid,
        )
        assertEquals(listOf("not a url"), invalid)
    }

    @Test
    fun adversarialUrlsAreRejectedWhileValidIpv6AndLanFailoverWork() {
        val rejected = listOf(
            "https://myplex.local@evil.example",
            "https://user:pass@evil.example",
            "http://[::1]8080",
            "http://[bad::ip::v6]:32400",
            "http://192.168.1.1:32400:32400",
            "http://foo[bar]:32400",
            "https://evil.com\\trusted.com",
            "10.0.0.999",
            "http://10.0.0.5:0",
            "http://10.0.0.5:65536",
            "http://10.0.0.5:32400?token=abc",
            "http://10.0.0.5:32400#frag",
            "http://10.0.0.5\u200B:32400",
        )
        for (bad in rejected) {
            assertEquals(emptyList(), PlexCustomAddresses.expandAddress(bad), "expected rejection for $bad")
        }

        assertEquals(listOf("http://[::1]:32400"), PlexCustomAddresses.expandAddress("[::1]:32400"))
        assertEquals(listOf("http://[2001:db8::1]:32400"), PlexCustomAddresses.expandAddress("2001:db8::1"))

        // Custom external domain in PREFER_CUSTOM still retains published LAN failover candidates.
        PlexCustomAddresses.setServerConfigs(
            mapOf("srv-1" to PlexServerAddressConfig(urls = listOf("https://plex.example.test"))),
        )
        val server = sampleServer("MediaBox", "srv-1")
        val failover = server.prioritizedEndpointUrls("https://plex.example.test")
        assertEquals("https://plex.example.test", failover.first())
        assertTrue(failover.any { it.contains("192-168-1-20") }, "expected LAN failover candidate to remain in $failover")
    }
}
