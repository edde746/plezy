package com.edde746.plezy.playback.session

import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class OpenOutcomeTest {
    private var deadlines = 0

    private fun TestScope.outcome(deadline: Duration? = null) = OpenOutcome(backgroundScope, deadline) { deadlines++ }

    private fun TestScope.elapse(duration: Duration) {
        advanceTimeBy(duration)
        runCurrent()
    }

    @Test
    fun aFailedLoadSettlesTheWaitersFalseWithoutThrowing() = runTest {
        val outcome = outcome()
        outcome.onFileStarted()
        outcome.onFailed()
        assertFalse(outcome.firstFrame.await())
    }

    @Test
    fun abortSettlesEveryPendingWaiterAndIsIdempotent() = runTest {
        val outcome = outcome()
        outcome.abort("fatal player error")
        outcome.abort("session closed")
        assertFalse(outcome.firstFrame.await())
        assertTrue(outcome.settled)
        outcome.onFileStarted()
        outcome.onProgress()
        outcome.onFirstFrame()
        assertFalse(outcome.firstFrame.await(), "nothing revives a settled open")
    }

    @Test
    fun aLoadedFileCanStillFailAndAFirstFrameStands() = runTest {
        val outcome = outcome()
        outcome.onFileStarted()
        outcome.onProgress()
        assertFalse(outcome.settled)
        outcome.onFailed()
        assertFalse(outcome.firstFrame.await())

        val rendered = outcome()
        rendered.onFileStarted()
        rendered.onFirstFrame()
        assertTrue(rendered.firstFrame.await())
        rendered.abort("too late")
        assertTrue(rendered.firstFrame.await())
    }

    @Test
    fun signalsBeforeThisAttemptStartsItsFileAreThePreviousFiles() = runTest {
        val outcome = outcome()
        outcome.onFirstFrame()
        outcome.onProgress()
        outcome.onFailed()
        assertFalse(outcome.settled)
        outcome.onFileStarted()
        outcome.onProgress()
        outcome.onFirstFrame()
        assertTrue(outcome.firstFrame.await())
    }

    @Test
    fun theDeadlineCountsFromTheLoadStartAndTellsTheOwnerAfterTheWaitersSettled() = runTest {
        val outcome = outcome(30.seconds)
        elapse(1.minutes)
        assertFalse(outcome.settled, "no clock before the load starts")
        outcome.onFileStarted()
        elapse(29.seconds)
        assertFalse(outcome.settled)
        outcome.onFileStarted()
        elapse(29.seconds)
        assertFalse(outcome.settled, "a reopen restarts the budget")
        assertEquals(0, deadlines)
        elapse(1.seconds)
        assertFalse(outcome.firstFrame.await())
        assertEquals(1, deadlines)
    }

    @Test
    fun aSlowLoadThatKeepsProgressingOutlivesTheDeadlineAndAStallAfterItFails() = runTest {
        val outcome = outcome(30.seconds)
        outcome.onProgress()
        elapse(1.minutes)
        assertFalse(outcome.settled, "the previous file's progress starts no clock")
        outcome.onFileStarted()
        elapse(29.seconds)
        outcome.onProgress()
        elapse(29.seconds)
        repeat(8) {
            outcome.onProgress()
            elapse(15.seconds)
        }
        assertFalse(outcome.settled)
        assertEquals(0, deadlines)
        elapse(15.seconds)
        assertTrue(outcome.settled)
        assertEquals(1, deadlines)
    }

    @Test
    fun aDeadlineTheEngineBeatsNeverFires() = runTest {
        val outcome = outcome(30.seconds)
        outcome.onFileStarted()
        outcome.onFailed()
        elapse(1.minutes)
        assertTrue(outcome.settled)
        assertEquals(0, deadlines)

        val rendered = outcome(30.seconds)
        rendered.onFileStarted()
        rendered.onFirstFrame()
        elapse(1.minutes)
        assertTrue(rendered.settled)
        assertEquals(0, deadlines)
    }
}
