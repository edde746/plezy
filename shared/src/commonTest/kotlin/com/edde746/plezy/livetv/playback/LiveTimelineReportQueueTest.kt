@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.edde746.plezy.livetv.playback

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/** Reports of one tuned session go out in order, one at a time. */
class LiveTimelineReportQueueTest {
    @Test
    fun aStopDrainsTheHeartbeatInFlightAndRejectsLaterProgress() = runTest {
        val queue = LiveTimelineReportQueue()
        val gates = List(2) { CompletableDeferred<Unit>() }
        val sent = mutableListOf<String>()
        fun send(name: String, stopped: Boolean = false) = queue.send(backgroundScope, stopped) {
            sent += name
            gates[sent.lastIndex].await()
        }
        val playing = send("playing 100")
        val skipped = send("paused 200")
        val stopped = send("stopped 321", stopped = true)
        val repeated = send("stopped 0", stopped = true)
        val late = send("playing 400")
        assertEquals(listOf("playing 100"), sent)

        gates[0].complete(Unit)
        playing.await()
        skipped.await()
        runCurrent()
        assertEquals(listOf("playing 100", "stopped 321"), sent)
        assertFalse(stopped.isCompleted)

        gates[1].complete(Unit)
        listOf(stopped, repeated, late).awaitAll()
        assertEquals(listOf("playing 100", "stopped 321"), sent)
    }

    @Test
    fun aFailedHeartbeatDoesNotKeepTheStopFromGoingOut() = runTest {
        val queue = LiveTimelineReportQueue()
        val gate = CompletableDeferred<Unit>()
        val sent = mutableListOf<String>()
        val playing = queue.send(backgroundScope, stopped = false) { gate.await() }
        val stopped = queue.send(backgroundScope, stopped = true) { sent += "stopped" }
        gate.completeExceptionally(IllegalStateException("connection lost"))
        assertFailsWith<IllegalStateException> { playing.await() }
        stopped.await()
        assertEquals(listOf("stopped"), sent)
    }

    @Test
    fun aHeartbeatWhileOneIsPendingIsSkippedNotQueued() = runTest {
        val queue = LiveTimelineReportQueue()
        val gate = CompletableDeferred<Unit>()
        val sent = mutableListOf<String>()
        val first = queue.send(backgroundScope, stopped = false) {
            sent += "playing 100"
            gate.await()
        }
        queue.send(backgroundScope, stopped = false) { sent += "playing 110" }.await()
        queue.send(backgroundScope, stopped = false) { sent += "paused 120" }.await()
        assertEquals(listOf("playing 100"), sent)

        gate.complete(Unit)
        first.await()
        queue.send(backgroundScope, stopped = false) { sent += "paused 130" }.await()
        assertEquals(listOf("playing 100", "paused 130"), sent)
    }
}
