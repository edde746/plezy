package com.edde746.plezy.plex

import com.edde746.plezy.playback.tracks.SourceSubtitleChoice
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpMethod
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * An anime episode as a Plex server returns it: English and Japanese audio, and the English "Signs & Songs", "Dialogue"
 * and "Honorifics" subtitles. The server keeps one selected audio and subtitle per part and, as Plex does under the
 * account's "shown with foreign audio" mode, re-selects the subtitle when an audio pick is stored.
 */
private class AnimeEpisodeServer(var partId: Int = 2052) {
    var audio = 4620
    var subtitle: Int? = 4622
    val requests = mutableListOf<HttpRequestData>()

    fun storeAudio(id: Int) {
        audio = id
        subtitle = if (id == 4621) 4623 else 4622
    }

    fun body(): String {
        fun selected(on: Boolean) = if (on) ""","selected":true""" else ""
        return """{"MediaContainer":{"size":1,"Metadata":[{"ratingKey":"2257","key":"/library/metadata/2257","type":"episode",""" +
            """"title":"Episode 1","grandparentTitle":"Show","index":1,"parentIndex":1,"duration":1420000,"Media":[{"id":2052,""" +
            """"duration":1420000,"container":"mkv","videoCodec":"hevc","audioCodec":"aac","Part":[{"id":$partId,""" +
            """"key":"/library/parts/$partId/1709902287/file.mkv","duration":1420000,"file":"/data/file.mkv","container":"mkv",""" +
            """"exists":true,"accessible":true,"Stream":[""" +
            """{"id":4619,"streamType":1,"default":true,"codec":"hevc","index":0,"languageCode":"eng"},""" +
            """{"id":4620,"streamType":2${selected(audio == 4620)},"default":true,"codec":"aac","index":1,"channels":2,""" +
            """"language":"English","languageTag":"en","languageCode":"eng","displayTitle":"English (AAC Stereo)"},""" +
            """{"id":4621,"streamType":2${selected(audio == 4621)},"codec":"ac3","index":2,"channels":2,""" +
            """"language":"日本語","languageTag":"ja","languageCode":"jpn","displayTitle":"日本語 (AC3 Stereo)"},""" +
            """{"id":4622,"streamType":3${selected(subtitle == 4622)},"default":true,"codec":"ass","index":3,""" +
            """"language":"English","languageTag":"en","languageCode":"eng","title":"Signs & Songs","displayTitle":"English"},""" +
            """{"id":4623,"streamType":3${selected(subtitle == 4623)},"codec":"ass","index":4,""" +
            """"language":"English","languageTag":"en","languageCode":"eng","title":"Dialogue","displayTitle":"English"},""" +
            """{"id":4624,"streamType":3${selected(subtitle == 4624)},"codec":"ass","index":5,""" +
            """"language":"English","languageTag":"en","languageCode":"eng","title":"Honorifics","displayTitle":"English"}""" +
            "]}]}]}]}}"
    }

    val client = testPlexClient({ request ->
        requests += request
        when {
            request.method == HttpMethod.Put && request.url.encodedPath == "/library/parts/$partId" -> {
                request.url.parameters["audioStreamID"]?.let { storeAudio(it.toInt()) }
                jsonResponse("{}")
            }
            request.url.encodedPath == "/library/metadata/2257" -> jsonResponse(body())
            else -> jsonResponse("{}", 404)
        }
    })

    suspend fun selectedSubtitle(partId: Int = 2052, position: Duration = 600.seconds) =
        client.selectedSubtitle("2257", partId, mediaIndex = 0, mediaSourceId = "2052", position = position)
}

class PlexSelectedSubtitleTest {
    @Test
    fun `the subtitle the server selects for the new audio is read past a fresh cached row`() = runTest {
        val server = AnimeEpisodeServer()
        // The open read and cached the row with English audio and Signs & Songs.
        assertEquals(4622, server.client.getVideoPlaybackData("2257").mediaInfo?.subtitleTracks?.single { it.selected }?.id)

        server.client.selectStreams(2052, audioStreamId = 4621)

        assertEquals(SourceSubtitleChoice.Source(4623), server.selectedSubtitle())
        assertEquals(listOf("GET", "PUT", "GET"), server.requests.map { it.method.value })
    }

    @Test
    fun `no selected subtitle reads as off`() = runTest {
        val server = AnimeEpisodeServer().apply { subtitle = null }

        assertEquals(SourceSubtitleChoice.Off, server.selectedSubtitle())
    }

    @Test
    fun `a part that is no longer the one at the playhead yields nothing`() = runTest {
        val server = AnimeEpisodeServer(partId = 3001)

        assertNull(server.selectedSubtitle(partId = 2052))
    }
}
