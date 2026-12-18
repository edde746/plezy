package com.edde746.plezy.cast

import io.ktor.network.selector.SelectorManager
import io.ktor.network.sockets.aSocket
import io.ktor.network.sockets.openWriteChannel
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.close
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/** A cast WebSocket whose connection the other end resets, over Kotlin/Native's WebSocket framing. */
class WebSocketWireResetTest {
    @Test
    fun aConnectionThePeerResetsEndsTheSessionWithoutAFailure() = runBlocking {
        val failures = Channel<Throwable>(Channel.UNLIMITED)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> failures.trySend(e) })
        val selector = SelectorManager(Dispatchers.IO)
        try {
            withTimeout(30.seconds) {
                val listener = aSocket(selector).tcp().bind("127.0.0.1", 0)
                val peer = aSocket(selector).tcp().connect(listener.localAddress)
                val socket = listener.accept()
                // The socket's reads as the platform hands them over: a reset closes them with the reset's error.
                val input = ByteChannel()
                val ws = WebSocketWire.session(socket, input, socket.openWriteChannel(), masking = false, scope)
                input.close(IOException("ECONNRESET (54): Connection reset by peer"))

                assertTrue(ws.session.incoming.receiveCatching().isClosed, "the session's frames end")
                scope.coroutineContext.job.children.toList().joinAll()
                assertNull(failures.tryReceive().getOrNull(), "the reset reached the app's failure handler")
                peer.close()
                listener.close()
            }
        } finally {
            scope.cancel()
            selector.close()
        }
    }
}
