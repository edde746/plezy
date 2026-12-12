package com.edde746.plezy.playback.session

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VideoSessionsTest {
    private val sessions = VideoSessions()
    private val old = Any()
    private val active = Any()

    @Test
    fun aStaleReleaseKeepsTheActiveOwnerAndAStopWaitsForIt() = runTest {
        val stopped = CompletableDeferred<Unit>()
        var oldStops = 0
        sessions.register(old, { oldStops++ })
        sessions.register(active, { stopped.await() })
        sessions.unregister(old)

        val shutdown = async { sessions.shutdownVideo() }
        runCurrent()
        assertFalse(shutdown.isCompleted)
        stopped.complete(Unit)
        shutdown.await()

        sessions.unregister(active)
        sessions.shutdownVideo()
        assertEquals(0, oldStops)
    }

    @Test
    fun lateStopsWaitForTheRetiredSessionsReportsAndNativeCleanup() = runTest {
        val report = CompletableDeferred<Unit>()
        val nativeDisposal = CompletableDeferred<Unit>()
        val retirement = async { report.await(); nativeDisposal.await() }
        sessions.register(old, {})
        sessions.unregister(old, retirement)

        val shutdown = async { sessions.shutdownVideo() }
        runCurrent()
        assertFalse(shutdown.isCompleted)
        report.complete(Unit)
        runCurrent()
        assertFalse(shutdown.isCompleted)

        nativeDisposal.complete(Unit)
        shutdown.await()
        sessions.shutdownVideo()
    }

    @Test
    fun aPredecessorsRetirementSurvivesItsReplacementAndStaleUnregisters() = runTest {
        val retirement = CompletableDeferred<Unit>()
        val activeStopped = CompletableDeferred<Unit>()
        var activeStops = 0
        sessions.register(old, {})
        sessions.unregister(old, retirement)
        sessions.register(active, { activeStops++; activeStopped.await() })
        sessions.unregister(old, retirement)

        val shutdown = async { sessions.shutdownVideo() }
        activeStopped.complete(Unit)
        runCurrent()
        assertEquals(1, activeStops)
        assertFalse(shutdown.isCompleted)

        retirement.complete(Unit)
        shutdown.await()
        sessions.unregister(old)
        sessions.unregister(active)
        sessions.shutdownVideo()
        assertEquals(1, activeStops)
    }

    @Test
    fun aReplacedOwnerCanHandOverItsRetirementWithoutReleasingItsSuccessor() = runTest {
        val retirement = CompletableDeferred<Unit>()
        var activeStops = 0
        sessions.register(old, {})
        sessions.register(active, { activeStops++ })
        sessions.unregister(old, retirement)

        val shutdown = async { sessions.shutdownVideo() }
        runCurrent()
        assertEquals(1, activeStops)
        assertFalse(shutdown.isCompleted)
        retirement.complete(Unit)
        shutdown.await()
        sessions.shutdownVideo()
        assertEquals(2, activeStops)
    }

    @Test
    fun aFailedRetirementReachesWaitingCallersAndIsReleased() = runTest {
        val retirement = CompletableDeferred<Unit>()
        val failure = IllegalStateException("native retirement failed")
        sessions.register(old, {})
        sessions.unregister(old, retirement)

        val shutdown = async { runCatching { sessions.shutdownVideo() }.exceptionOrNull() }
        runCurrent()
        retirement.completeExceptionally(failure)
        assertEquals(failure.message, shutdown.await()?.message)
        sessions.shutdownVideo()
    }

    @Test
    fun aFailedRetirementIsReleasedWithoutAWaiter() = runTest {
        val retirement = CompletableDeferred<Unit>()
        sessions.register(old, {})
        sessions.unregister(old, retirement)
        retirement.completeExceptionally(IllegalStateException("retirement failed after the player left"))
        sessions.shutdownVideo()
        assertFailsWith<IllegalStateException> { retirement.await() }
    }
}
