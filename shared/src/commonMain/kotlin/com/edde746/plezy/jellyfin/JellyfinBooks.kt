package com.edde746.plezy.jellyfin

import com.edde746.plezy.books.BookBytes
import com.edde746.plezy.books.BookDownloadDenied
import com.edde746.plezy.books.BookRange
import com.edde746.plezy.books.MAX_BOOK_BYTES
import com.edde746.plezy.net.readBody
import com.edde746.plezy.playback.resolve.ContentRange
import io.ktor.client.HttpClient
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpHeaders
import io.ktor.http.contentLength
import io.ktor.utils.io.readAvailable
import io.ktor.utils.io.readBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray

/** Streams the original file. Never forward the server's credentials to a download redirect. */
internal class JellyfinBooks(private val core: JellyfinCore, http: HttpClient) {
    private val transport = lazy { http.config { followRedirects = false } }

    fun close() {
        if (transport.isInitialized()) transport.value.close()
    }

    private suspend fun <T> request(id: String, range: String?, consume: suspend (HttpResponse) -> T): T {
        check(!core.offlineMode)
        val url = core.connection.baseUrl + "/Items/${JellyfinCore.segment(id)}/Download"
        return transport.value.prepareGet(url) {
            expectSuccess = false
            for ((name, value) in core.defaultHeaders) if (!name.equals(HttpHeaders.Accept, true)) header(name, value)
            header(HttpHeaders.Accept, "*/*")
            header(HttpHeaders.AcceptEncoding, "identity")
            if (range != null) header(HttpHeaders.Range, range)
            timeout { requestTimeoutMillis = 300_000; socketTimeoutMillis = 30_000 }
        }.execute { response ->
            if (response.status.value == 403) throw BookDownloadDenied()
            consume(response)
        }
    }

    fun source(id: String): BookBytes = object : BookBytes {
        override suspend fun range(start: Int?, size: Int): BookRange? {
            require(size in 1..MAX_BOOK_BYTES && (start == null || start in 0..MAX_BOOK_BYTES - size))
            val spec = if (start == null) "-$size" else "$start-${start + size - 1}"
            return request(id, "bytes=$spec") { response ->
                // The initial suffix probe may be ignored or explicitly refused. Cancel the body immediately.
                if (start == null && response.status.value in listOf(200, 416)) return@request null
                check(response.status.value == 206)
                val range = requireNotNull(ContentRange.parse(response.headers[HttpHeaders.ContentRange]))
                val total = requireNotNull(range.total)
                require(total in 1..MAX_BOOK_BYTES.toLong())
                val first = start ?: (total.toInt() - size).coerceAtLeast(0)
                val last = if (start == null) total - 1 else first + size - 1L
                require(range.first == first.toLong() && range.last == last && last < total)
                val count = last - first + 1
                require(response.contentLength()?.let { it == count } != false)
                response.readBody { channel ->
                    val bytes = channel.readBuffer(count + 1)
                    require(bytes.size == count)
                    BookRange(bytes.readByteArray(), total.toInt())
                }
            }
        }

        override suspend fun download(path: Path, progress: (Float) -> Unit) = withContext(Dispatchers.IO) {
            request(id, null) { response ->
                check(response.status.value == 200)
                val length = response.contentLength()
                require(length == null || length in 1..MAX_BOOK_BYTES.toLong())
                response.readBody { channel ->
                    SystemFileSystem.sink(path).buffered().use { file ->
                        val chunk = ByteArray(64 * 1024)
                        var received = 0L
                        while (true) {
                            val n = channel.readAvailable(chunk, 0, chunk.size)
                            if (n < 0) break
                            received += n
                            require(received <= MAX_BOOK_BYTES)
                            file.write(chunk, 0, n)
                            if (length != null) progress(received.toFloat() / length)
                        }
                        require(received > 0 && (length == null || received == length))
                        received.toInt()
                    }
                }
            }
        }
    }
}
