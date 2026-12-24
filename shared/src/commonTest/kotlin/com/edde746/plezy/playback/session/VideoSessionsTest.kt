package com.edde746.plezy.playback.session

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VideoSessionsTest {
    private val sessions = VideoSessions()

    @Test
    fun theWaitLastsUntilEverySessionRetired() = runTest {
        val first = CompletableDeferred<Unit>()
        val second = CompletableDeferred<Unit>()
        sessions.retire(first)
        sessions.retire(second)

        val wait = async { sessions.awaitRetirements() }
        runCurrent()
        first.complete(Unit)
        runCurrent()
        assertFalse(wait.isCompleted)
        second.complete(Unit)
        runCurrent()
        assertTrue(wait.isCompleted)
    }

    @Test
    fun aFailedRetirementEndsTheWaitWithoutFailingIt() = runTest {
        val retirement = CompletableDeferred<Unit>()
        sessions.retire(retirement)

        val wait = async { sessions.awaitRetirements() }
        runCurrent()
        retirement.completeExceptionally(IllegalStateException("the report failed"))
        wait.await()
        sessions.awaitRetirements()
    }
}
