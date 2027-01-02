package com.edde746.plezy.plex

import com.edde746.plezy.backend.TranscodeQualityPreset
import com.edde746.plezy.downloads.canTranscodeDownload
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpMethod
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PlexDownloadTranscodeTest {
    private fun movie(id: String = "42", durationMs: Long? = 60_000L, kind: MediaKind = MediaKind.MOVIE) = MediaItem(
        id = id,
        backend = BackendKind.PLEX,
        kind = kind,
        title = "Movie",
        durationMs = durationMs,
        serverId = TEST_SERVER_ID,
    )

    private fun metadataBody(
        ratingKey: String = "42",
        durationMs: Long = 60_000L,
        multiVersion: Boolean = false,
        stacked: Boolean = false,
    ): String {
        val streams = """[
            {"id":10,"streamType":1,"codec":"hevc","selected":true},
            {"id":20,"streamType":2,"codec":"truehd","language":"English","languageCode":"eng","channels":8,"selected":false},
            {"id":21,"streamType":2,"codec":"ac3","language":"French","languageCode":"fra","channels":6,"selected":true},
            {"id":30,"streamType":3,"codec":"pgs","language":"English","languageCode":"eng","selected":true,"forced":true},
            {"id":31,"streamType":3,"codec":"srt","language":"English","languageCode":"eng","selected":false},
            {"id":32,"streamType":3,"codec":"srt","language":"English","languageCode":"eng","displayTitle":"English (SRT)","key":"/library/streams/32","selected":false,"forced":false},
            {"id":33,"streamType":3,"codec":"ass","language":"Japanese","languageCode":"jpn","displayTitle":"Japanese (ASS)","key":"/library/streams/33","selected":false,"forced":true},
            {"id":34,"streamType":3,"codec":"vobsub","language":"Spanish","languageCode":"spa","displayTitle":"Spanish (VOBSUB)","key":"/library/streams/34","selected":false}
        ]"""
        val parts = if (stacked) {
            """[
                {"id":100,"key":"/library/parts/100/file.mkv","duration":30000,"Stream":$streams},
                {"id":101,"key":"/library/parts/101/file2.mkv","duration":30000,"Stream":$streams}
            ]"""
        } else {
            """[{"id":100,"key":"/library/parts/100/file.mkv","duration":$durationMs,"Stream":$streams}]"""
        }
        val secondMedia = if (multiVersion) {
            """,{"id":"2001","duration":$durationMs,"videoResolution":"1080","bitrate":10000,
                "Part":[{"id":200,"key":"/library/parts/200/file.mkv","duration":$durationMs,"Stream":[
                    {"id":40,"streamType":1,"codec":"h264","selected":true},
                    {"id":41,"streamType":2,"codec":"aac","language":"English","languageCode":"eng","selected":true}
                ]}]}"""
        } else {
            ""
        }
        return """{"MediaContainer":{"Metadata":[{"ratingKey":"$ratingKey","type":"movie","title":"Movie","duration":$durationMs,"Media":[
            {"id":"1001","duration":$durationMs,"videoResolution":"4k","bitrate":45000,"Part":$parts}$secondMedia
        ]}]}}"""
    }

    private fun decisionBody(
        container: String = "mpegts",
        transcodeDecisionCode: Int = 1001,
        generalDecisionCode: Int = 1001,
        videoBitrateKbps: Int? = null,
        audioBitrateKbps: Int? = 192,
        mediaBitrateKbps: Int? = null,
        durationMs: Long = 60_000L,
    ): String {
        val streamEntries = buildList {
            if (videoBitrateKbps != null) add("""{"streamType":1,"codec":"h264","bitrate":$videoBitrateKbps,"decision":"transcode"}""")
            if (audioBitrateKbps != null) add("""{"streamType":2,"codec":"aac","bitrate":$audioBitrateKbps,"decision":"transcode"}""")
        }
        val streams = if (streamEntries.isEmpty()) "" else ""","Part":[{"decision":"transcode","Stream":[${streamEntries.joinToString(",")}]}]"""
        val mediaBitrate = mediaBitrateKbps?.let { ""","bitrate":$it""" } ?: ""
        return """{"MediaContainer":{"generalDecisionCode":$generalDecisionCode,"transcodeDecisionCode":$transcodeDecisionCode,
            "Metadata":[{"duration":$durationMs,"Media":[{"container":"$container","duration":$durationMs$mediaBitrate$streams}]}]}}"""
    }

    private fun queryParams(url: String): Map<String, String> = SimpleUri.parse(url)?.query.orEmpty()
        .split('&')
        .filter { it.isNotEmpty() }
        .associate {
            val eq = it.indexOf('=')
            if (eq < 0) it to "" else com.edde746.plezy.net.UriComponent.decode(it.substring(0, eq)) to com.edde746.plezy.net.UriComponent.decode(it.substring(eq + 1))
        }

    @Test
    fun `each preset negotiates a progressive MPEG TS transcode with sidecar text subtitles and no burn in`() = runTest {
        for (preset in TranscodeQualityPreset.entries.filter { !it.isOriginal }) {
            val requests = mutableListOf<HttpRequestData>()
            val videoBitrate = preset.videoBitrateKbps!!
            val client = testPlexClient(
                handler = { req ->
                    requests += req
                    when (req.url.encodedPath) {
                        "/" -> jsonResponse("""{"MediaContainer":{"transcoderVideo":true}}""")
                        "/library/metadata/42" -> jsonResponse(metadataBody())
                        "/video/:/transcode/universal/decision" -> jsonResponse(
                            decisionBody(videoBitrateKbps = videoBitrate, audioBitrateKbps = 192),
                        )
                        else -> error("Unexpected request: ${req.method} ${req.url}")
                    }
                },
                scope = backgroundScope,
            )

            val resolution = client.resolveTranscodedDownload(movie(), mediaIndex = 0, mediaSourceId = null, quality = preset)

            // Never modifies part subtitle selections (no burn-in).
            assertTrue(requests.none { it.method == HttpMethod.Put })
            val decision = requests.single { it.url.encodedPath == "/video/:/transcode/universal/decision" }
            assertEquals("http", decision.url.parameters["protocol"])
            assertEquals("0", decision.url.parameters["directPlay"])
            assertEquals("0", decision.url.parameters["directStream"])
            assertEquals("none", decision.url.parameters["subtitles"])
            assertEquals("0", decision.url.parameters["mediaIndex"])
            assertEquals("0", decision.url.parameters["partIndex"])
            assertEquals(null, decision.url.parameters["maxVideoBitrate"])
            assertEquals(preset.videoResolution, decision.url.parameters["videoResolution"])
            assertEquals(preset.videoQuality.toString(), decision.url.parameters["videoQuality"])
            assertEquals("21", decision.url.parameters["audioStreamID"], "selected audio track")
            val profileExtra = decision.url.parameters["X-Plex-Client-Profile-Extra"]!!
            assertTrue("protocol=http&container=mpegts&videoCodec=h264&audioCodec=aac" in profileExtra)
            assertTrue("name=video.bitrate&value=$videoBitrate" in profileExtra)
            assertFalse("subtitleProfile" in profileExtra)

            val url = assertNotNull(resolution.videoUrl)
            assertEquals("/video/:/transcode/universal/start.ts", SimpleUri.parse(url)?.path)
            val params = queryParams(url)
            assertEquals("http", params["protocol"])
            assertEquals("0", params["directPlay"])
            assertEquals("0", params["directStream"])
            assertEquals("none", params["subtitles"])
            assertEquals(TEST_TOKEN, params["X-Plex-Token"])
            val session = assertNotNull(params["session"])
            val sessionId = assertNotNull(params["X-Plex-Session-Identifier"])
            assertEquals(decision.url.parameters["session"], session)
            assertEquals(decision.url.parameters["X-Plex-Session-Identifier"], sessionId)
            assertNotEquals(session, sessionId)

            assertEquals("1001", resolution.mediaSourceId)
            val transcode = assertNotNull(resolution.transcode)
            assertEquals(preset, transcode.quality)
            assertEquals(60_000L, transcode.durationMs)
            assertEquals((videoBitrate + 192).toLong() * 60_000L / 8L, transcode.expectedBytes)

            // Only external text subtitles are included; embedded streams and external image subtitles stay out.
            assertEquals(listOf(32, 33), resolution.externalSubtitles.map { it.id })
            assertEquals(listOf("srt", "ass"), resolution.externalSubtitles.map { it.codec })
            assertTrue(resolution.externalSubtitles.all { TEST_TOKEN in it.url })
            assertTrue(resolution.additionalParts.isEmpty())
            client.close()
        }
    }

    @Test
    fun `version selection forwards mediaIndex and validates mediaSourceId`() = runTest {
        val requests = mutableListOf<HttpRequestData>()
        val client = testPlexClient(
            handler = { req ->
                requests += req
                when (req.url.encodedPath) {
                    "/" -> jsonResponse("""{"MediaContainer":{"transcoderVideo":true}}""")
                    "/library/metadata/42" -> jsonResponse(metadataBody(multiVersion = true))
                    "/video/:/transcode/universal/decision" -> jsonResponse(decisionBody())
                    else -> error("Unexpected request: ${req.url}")
                }
            },
            scope = backgroundScope,
        )

        val resolution = client.resolveTranscodedDownload(movie(), mediaIndex = 1, mediaSourceId = "2001", quality = TranscodeQualityPreset.P720_2MBPS)
        val decision = requests.single { it.url.encodedPath == "/video/:/transcode/universal/decision" }
        assertEquals("1", decision.url.parameters["mediaIndex"])
        assertEquals("41", decision.url.parameters["audioStreamID"])
        assertEquals("2001", resolution.mediaSourceId)

        assertFailsWith<IllegalStateException> {
            client.resolveTranscodedDownload(movie(), mediaIndex = 0, mediaSourceId = "missing-source", quality = TranscodeQualityPreset.P720_2MBPS)
        }
        client.close()
    }

    @Test
    fun `expected bytes fall back to preset bitrate when decision omits bitrates`() = runTest {
        val client = testPlexClient(
            handler = { req ->
                when (req.url.encodedPath) {
                    "/" -> jsonResponse("""{"MediaContainer":{"transcoderVideo":true}}""")
                    "/library/metadata/42" -> jsonResponse(metadataBody())
                    "/video/:/transcode/universal/decision" -> jsonResponse(
                        decisionBody(videoBitrateKbps = null, audioBitrateKbps = null, mediaBitrateKbps = null),
                    )
                    else -> error("Unexpected request: ${req.url}")
                }
            },
            scope = backgroundScope,
        )

        val resolution = client.resolveTranscodedDownload(movie(durationMs = null), 0, null, TranscodeQualityPreset.P720_2MBPS)
        assertEquals(60_000L, resolution.transcode!!.durationMs)
        assertEquals(2000L * 60_000L / 8L, resolution.transcode!!.expectedBytes)
        client.close()
    }

    @Test
    fun `rejects original quality non video kinds and stacked multi part items`() = runTest {
        val client = testPlexClient(
            handler = { req ->
                when (req.url.encodedPath) {
                    "/" -> jsonResponse("""{"MediaContainer":{"transcoderVideo":true}}""")
                    "/library/metadata/42" -> jsonResponse(metadataBody(stacked = true))
                    else -> error("Unexpected request: ${req.url}")
                }
            },
            scope = backgroundScope,
        )

        assertFailsWith<IllegalArgumentException> {
            client.resolveTranscodedDownload(movie(), 0, null, TranscodeQualityPreset.ORIGINAL)
        }
        assertFailsWith<IllegalArgumentException> {
            client.resolveTranscodedDownload(movie(kind = MediaKind.TRACK), 0, null, TranscodeQualityPreset.P720_2MBPS)
        }
        assertFailsWith<IllegalStateException> {
            client.resolveTranscodedDownload(movie(), 0, null, TranscodeQualityPreset.P720_2MBPS)
        }
        client.close()
    }

    @Test
    fun `fails cleanly and disables capability when server has transcoderVideo false`() = runTest {
        val paths = mutableListOf<String>()
        val client = testPlexClient(
            handler = { req ->
                paths += req.url.encodedPath
                when (req.url.encodedPath) {
                    "/" -> jsonResponse("""{"MediaContainer":{"transcoderVideo":false}}""")
                    else -> error("Should not request ${req.url.encodedPath} when video transcoding is disabled")
                }
            },
            scope = backgroundScope,
        )

        assertFailsWith<IllegalStateException> {
            client.resolveTranscodedDownload(movie(), 0, null, TranscodeQualityPreset.P720_2MBPS)
        }
        assertEquals(listOf("/"), paths)
        assertFalse(client.capabilities.videoTranscoding)
        assertFalse(client.capabilities.downloadTranscoding)
        assertFalse(canTranscodeDownload(movie(), client))
        client.close()
    }

    @Test
    fun `fails cleanly when the server declines to transcode or ignores the mpegts container`() = runTest {
        for (body in listOf(
            decisionBody(transcodeDecisionCode = 1000, generalDecisionCode = 1000),
            decisionBody(transcodeDecisionCode = 2000, generalDecisionCode = 2000),
            decisionBody(container = "mp4"),
        )) {
            val client = testPlexClient(
                handler = { req ->
                    when (req.url.encodedPath) {
                        "/" -> jsonResponse("""{"MediaContainer":{"transcoderVideo":true}}""")
                        "/library/metadata/42" -> jsonResponse(metadataBody())
                        "/video/:/transcode/universal/decision" -> jsonResponse(body)
                        else -> error("Unexpected request: ${req.url}")
                    }
                },
                scope = backgroundScope,
            )
            assertFailsWith<IllegalStateException> {
                client.resolveTranscodedDownload(movie(), 0, null, TranscodeQualityPreset.P720_2MBPS)
            }
            client.close()
        }
    }

    @Test
    fun `stopping a download transcode hits Plex universal stop with the URL session id`() = runTest {
        val requests = mutableListOf<HttpRequestData>()
        val client = testPlexClient(
            handler = { req ->
                requests += req
                jsonResponse("", status = 200)
            },
            scope = backgroundScope,
        )

        client.stopDownloadTranscode(
            "$TEST_BASE_URL/video/:/transcode/universal/start.ts?protocol=http&session=sess-123&X-Plex-Token=$TEST_TOKEN",
        )

        val request = requests.single()
        assertEquals(HttpMethod.Get, request.method)
        assertEquals("/video/:/transcode/universal/stop", request.url.encodedPath)
        assertEquals("sess-123", request.url.parameters["session"])
        client.close()
    }

    @Test
    fun `stopping a URL without a session is a no op and server errors are swallowed best effort`() = runTest {
        val requests = mutableListOf<HttpRequestData>()
        val client = testPlexClient(
            handler = { req ->
                requests += req
                jsonResponse("", status = 500)
            },
            scope = backgroundScope,
        )

        client.stopDownloadTranscode("$TEST_BASE_URL/library/parts/100/file.mkv?X-Plex-Token=$TEST_TOKEN")
        assertTrue(requests.isEmpty())

        client.stopDownloadTranscode("$TEST_BASE_URL/video/:/transcode/universal/start.ts?session=sess-err")
        assertEquals(1, requests.size)
        client.close()
    }
}
