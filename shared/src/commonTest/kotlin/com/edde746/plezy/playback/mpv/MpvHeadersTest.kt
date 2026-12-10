package com.edde746.plezy.playback.mpv

import kotlin.test.Test
import kotlin.test.assertEquals

class MpvHeadersTest {
    /**
     * FFmpeg resends its headers to every host a redirect leads to, https to http included: no credential header goes
     * to mpv, whose stream URLs carry the server's token in their query.
     */
    @Test
    fun credentialHeadersNeverReachMpv() {
        val headers = mapOf(
            "X-Plex-Client-Identifier" to "id",
            "X-Plex-Token" to "secret",
            "x-emby-authorization" to "MediaBrowser Token=secret",
            "Authorization" to "Bearer secret",
        )
        assertEquals(mapOf("X-Plex-Client-Identifier" to "id"), mpvHeaders(headers))
    }
}
