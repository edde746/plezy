package com.edde746.plezy.desktop.windows

import com.edde746.plezy.net.PlezyHttpClient
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import java.net.InetSocketAddress
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertNull

class ThumbnailFetchTest {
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
        assertContentEquals(image, fetchThumbnail(http, "$base/photo/:/transcode?url=%2Fart&X-Plex-Token=secret"))
    }

    @Test
    fun `a failed or empty answer and one over the limit give no thumbnail`() = runBlocking {
        assertNull(fetchThumbnail(http, "$base/missing"))
        assertNull(fetchThumbnail(http, "$base/empty"))
        assertNull(fetchThumbnail(http, "$base/photo/:/transcode", maxBytes = image.size - 1))
    }
}
