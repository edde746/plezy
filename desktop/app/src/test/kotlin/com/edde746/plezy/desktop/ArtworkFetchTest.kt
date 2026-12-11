package com.edde746.plezy.desktop

import com.edde746.plezy.net.PlezyHttpClient
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import java.net.InetSocketAddress
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertNull

class ArtworkFetchTest {
    private val image = Random(3).nextBytes(40_000)
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val http = PlezyHttpClient.create("test")

    init {
        server.createContext("/photo/:/transcode") { exchange ->
            exchange.sendResponseHeaders(200, image.size.toLong())
            exchange.responseBody.use { it.write(image) }
        }
        server.createContext("/missing") { exchange ->
            exchange.sendResponseHeaders(404, -1)
            exchange.close()
        }
        server.createContext("/empty") { exchange ->
            exchange.sendResponseHeaders(200, -1)
            exchange.close()
        }
        server.start()
    }

    @AfterTest
    fun stop() {
        server.stop(0)
        http.close()
    }

    private val base get() = "http://127.0.0.1:${server.address.port}"

    @Test
    fun `the artwork comes through the app client with its token in the query`() = runBlocking {
        assertContentEquals(image, fetchArtwork(http, "$base/photo/:/transcode?url=%2Fart&X-Plex-Token=secret", MAX_BYTES))
    }

    @Test
    fun `a failed or empty answer and one over the limit give no thumbnail`() = runBlocking {
        assertNull(fetchArtwork(http, "$base/missing", MAX_BYTES))
        assertNull(fetchArtwork(http, "$base/empty", MAX_BYTES))
        assertNull(fetchArtwork(http, "$base/photo/:/transcode", maxBytes = image.size - 1))
    }

    private companion object {
        const val MAX_BYTES = 8 shl 20
    }
}
