@file:OptIn(InternalComposeUiApi::class)

package com.edde746.plezy.desktop

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.platform.PlatformPrefetchRequest
import androidx.compose.ui.platform.PlatformPrefetchRequestScope
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

class DesktopPrefetchSchedulerTest {
    private var now = 0L
    private val posted = ArrayDeque<Runnable>()
    private val log = mutableListOf<String>()
    private val scheduler = DesktopPrefetchScheduler(nanoTime = { now }, post = posted::addLast)

    /** A frame [period] after the last one's start, [render] long, and the UI thread's events after it: the slice. */
    private fun frame(render: Long = 4 * MS, period: Long = FRAME) {
        now = frameStart + period
        frameStart = now
        scheduler.onFrame()
        now += render
        while (posted.isNotEmpty()) posted.removeFirst().run()
    }

    private var frameStart = -FRAME

    /** A request of [steps] steps of [stepNanos] each, a step done only when the time on offer covers it, as a lazy list's. */
    private inner class Steps(val name: String, var steps: Int, val stepNanos: Long) : PlatformPrefetchRequest {
        val offers = mutableListOf<Long>()

        override fun PlatformPrefetchRequestScope.execute(): Boolean {
            offers += availableTimeNanos()
            while (steps > 0 && availableTimeNanos() > stepNanos) {
                now += stepNanos
                steps--
                log += name
            }
            return steps > 0
        }
    }

    @Test
    fun aRequestWaitsForAFrameAndRunsInTheEventAfterIt() {
        scheduler.scheduleLowPriorityPrefetch(Steps("a", steps = 1, stepNanos = MS))
        assertTrue(posted.isEmpty(), "nothing runs before a frame")

        scheduler.onFrame()
        assertEquals(emptyList(), log, "nor in the frame itself")
        assertEquals(1, posted.size)
        posted.removeFirst().run()
        assertEquals(listOf("a"), log)
    }

    @Test
    fun aRequestIsOfferedTheTimeTheFrameLeavesLessTheReserve() {
        val request = Steps("a", steps = 1, stepNanos = MS)
        scheduler.scheduleLowPriorityPrefetch(request)

        frame(render = 4 * MS)

        // 60 Hz until the frames show another: 16.67 ms, less an eighth kept free, less the frame's 4 ms.
        assertEquals(listOf(FRAME - FRAME / 8 - 4 * MS), request.offers)
    }

    @Test
    fun aFrameThatTookItsPeriodLeavesNoSlice() {
        val request = Steps("a", steps = 1, stepNanos = MS)
        scheduler.scheduleLowPriorityPrefetch(request)

        frame(render = 16 * MS)
        assertEquals(emptyList(), request.offers)

        frame(render = 4 * MS)
        assertEquals(listOf("a"), log)
    }

    @Test
    fun theFramesPeriodIsTheirOwnNotSixtyHertz() {
        val period = 8_333_333L // 120 Hz
        repeat(3) { frame(render = 2 * MS, period = period) }
        val request = Steps("a", steps = 1, stepNanos = MS)
        scheduler.scheduleLowPriorityPrefetch(request)

        frame(render = 2 * MS, period = period)

        assertEquals(listOf(period - period / 8 - 2 * MS), request.offers)
    }

    @Test
    fun aLateFrameOrOneAfterARestDoesNotLengthenThePeriod() {
        frame()
        frame(period = 2 * FRAME) // late by a frame
        frame(period = 500 * MS) // after a rest
        val request = Steps("a", steps = 1, stepNanos = MS)
        scheduler.scheduleLowPriorityPrefetch(request)

        frame(render = 4 * MS)

        assertEquals(listOf(FRAME - FRAME / 8 - 4 * MS), request.offers)
    }

    @Test
    fun highPriorityRequestsRunBeforeTheLowPriorityOnesWaiting() {
        scheduler.scheduleLowPriorityPrefetch(Steps("low", steps = 1, stepNanos = MS))
        scheduler.scheduleLowPriorityPrefetch(Steps("lower", steps = 1, stepNanos = MS))
        scheduler.scheduleHighPriorityPrefetch(Steps("high", steps = 1, stepNanos = MS))

        frame()

        assertEquals(listOf("high", "low", "lower"), log)
    }

    @Test
    fun whatDoesNotFitBeforeTheNextFrameWaitsForTheSliceAfterIt() {
        scheduler.scheduleLowPriorityPrefetch(Steps("a", steps = 4, stepNanos = 4 * MS))
        scheduler.scheduleLowPriorityPrefetch(Steps("b", steps = 1, stepNanos = MS))

        frame(render = 4 * MS)
        // 10.58 ms on offer: two steps of 4 ms fit, the third would end past the next frame's start.
        assertEquals(listOf("a", "a"), log)

        frame(render = 4 * MS)
        assertEquals(listOf("a", "a", "a", "a", "b"), log)
    }

    @Test
    fun aRequestWhoseStepOutlastsAFramesRestIsOfferedTwiceTheTimeEachSliceItDeclines() {
        val rest = FRAME - FRAME / 8 - 4 * MS
        val heavy = Steps("heavy", steps = 2, stepNanos = 30 * MS)
        scheduler.scheduleLowPriorityPrefetch(heavy)

        frame() // 10.58 ms: declined
        frame() // twice that: declined
        assertEquals(emptyList(), log)
        frame() // four times: its step runs, and makes the next frame late
        assertEquals(listOf("heavy"), log)
        assertEquals(listOf(rest, 2 * rest, 4 * rest), heavy.offers)

        // Its long step ran: the offers start from a frame's rest again.
        frame(period = 3 * FRAME)
        assertEquals(rest, heavy.offers.last())
    }

    @Test
    fun aRequestThatThrowsIsDroppedAndTheOthersStillRun() {
        scheduler.scheduleLowPriorityPrefetch(object : PlatformPrefetchRequest {
            override fun PlatformPrefetchRequestScope.execute(): Boolean = error("composition failed")
        })
        scheduler.scheduleLowPriorityPrefetch(Steps("after", steps = 1, stepNanos = MS))

        assertFailsWith<IllegalStateException> { frame() }
        frame()
        assertEquals(listOf("after"), log)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun framesAreWorthAskingForOnlyWhileRequestsWait() = runTest {
        var asked = 0
        val frames = launch {
            while (true) {
                scheduler.awaitRequests()
                asked++
                frame()
            }
        }
        runCurrent()
        assertEquals(0, asked, "a list at rest asks for no frame")

        scheduler.scheduleLowPriorityPrefetch(Steps("a", steps = 3, stepNanos = 4 * MS))
        runCurrent()

        // Two steps fit in the first frame's rest, the third in the second's; then nothing waits.
        assertEquals(2, asked)
        assertEquals(listOf("a", "a", "a"), log)
        assertFalse(frames.isCompleted)
        frames.cancel()
    }

    private companion object {
        const val MS = 1_000_000L

        /** 60 Hz. */
        const val FRAME = 16_666_667L
    }
}
