// Compose has no public hook for a platform's prefetch scheduler: its internal one is the only way in on desktop.
@file:OptIn(InternalComposeUiApi::class)

package com.edde746.plezy.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.platform.PlatformPrefetchRequest
import androidx.compose.ui.platform.PlatformPrefetchRequestScope
import androidx.compose.ui.platform.PlatformPrefetchScheduler
import javax.swing.SwingUtilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

/**
 * Runs the lazy lists' prefetch requests on the UI thread, a slice after each frame: in the time the frame leaves
 * before the next one is due.
 *
 * Compose's desktop target drops them (its own [PlatformPrefetchScheduler] does nothing), so a list's cache window and
 * its prefetch prepare nothing ahead of a scroll: a shelf scrolling into Home was composed and measured whole in the
 * frame, or the wheel event, that brought it in (30 to 70 ms of a 16 ms frame). Here that work is done ahead, between
 * the frames: [PrefetchFrames] asks for a frame while requests wait and tells [onFrame] each one's start, the slice
 * runs as the UI thread's next event after the frame, and the requests are told the time left until the next frame
 * (less [RESERVE_DIVISOR]'s part of a frame, for that frame to start on time).
 *
 * A request does a step only when the step's usual time fits in the time it is offered, so one whose step outlasts
 * what a frame leaves would wait for ever: each whole slice it declines doubles the time it is offered next, until
 * the step runs. A long step done ahead costs a late frame once; left undone it costs the same in the scroll.
 *
 * Everything here runs on the UI thread: the lists schedule from it, and [post] runs a slice on it.
 */
internal class DesktopPrefetchScheduler(
    private val nanoTime: () -> Long = System::nanoTime,
    private val post: (Runnable) -> Unit = SwingUtilities::invokeLater,
) : PlatformPrefetchScheduler {
    private val queue = ArrayDeque<PlatformPrefetchRequest>()
    private val waiting = MutableStateFlow(false)
    private var posted = false

    /** The latest frame's start, and the frames' period as their starts show it (the display's isn't always known). */
    private var frameStart = 0L
    private var hasFrame = false
    private val intervals = LongArray(INTERVALS)
    private var intervalCount = 0
    private var period = DEFAULT_PERIOD_NANOS

    /** The request that declined a whole slice, and the time it is offered when it next leads one. */
    private var declined: PlatformPrefetchRequest? = null
    private var declinedOffer = 0L

    override fun scheduleHighPriorityPrefetch(request: PlatformPrefetchRequest) {
        queue.addFirst(request)
        waiting.value = true
    }

    override fun scheduleLowPriorityPrefetch(request: PlatformPrefetchRequest) {
        queue.addLast(request)
        waiting.value = true
    }

    /** Returns once requests wait for a slice: a frame is worth asking for. */
    suspend fun awaitRequests() {
        waiting.first { it }
    }

    /** A frame starts, on the UI thread: the requests' slice is the event after it. */
    fun onFrame() {
        val now = nanoTime()
        if (hasFrame) measure(now - frameStart)
        frameStart = now
        hasFrame = true
        if (queue.isEmpty() || posted) return
        posted = true
        post(Runnable(::slice))
    }

    /**
     * The period is the shortest of the latest frame-to-frame times that could be one: frames that came late (a long
     * slice, a busy thread) or after a rest are longer, never shorter.
     */
    private fun measure(interval: Long) {
        if (interval !in SHORTEST_PERIOD_NANOS..LONGEST_PERIOD_NANOS) return
        intervals[intervalCount++ % INTERVALS] = interval
        period = (0 until minOf(intervalCount, INTERVALS)).minOf { intervals[it] }
    }

    private fun slice() {
        posted = false
        val start = nanoTime()
        val lead = queue.firstOrNull()
        if (lead == null) {
            waiting.value = false
            return
        }
        val untilNextFrame = frameStart + period - period / RESERVE_DIVISOR - start
        val offer = if (lead === declined) maxOf(declinedOffer, untilNextFrame) else untilNextFrame
        // The frame took the time there was: the next one's slice, then.
        if (offer <= 0) return
        val deadline = start + offer
        val scope = object : PlatformPrefetchRequestScope {
            override fun availableTimeNanos(): Long = (deadline - nanoTime()).coerceAtLeast(0L)
        }
        var whole = true
        try {
            while (true) {
                val request = queue.firstOrNull() ?: break
                val began = nanoTime()
                if (began >= deadline) break
                val leads = whole && request === lead
                whole = false
                val more = try {
                    with(request) { scope.execute() }
                } catch (e: Throwable) {
                    // Its failure is the UI thread's to report; asked again, it would fail every slice from here on.
                    forget(request)
                    throw e
                }
                if (!more) {
                    forget(request)
                    continue
                }
                if (leads && nanoTime() - began < DECLINED_NANOS) {
                    // Nothing done with the whole offer to do it in: its next step takes longer than that.
                    declined = request
                    declinedOffer = (offer * 2).coerceAtMost(LONGEST_OFFER_NANOS)
                } else if (request === declined) {
                    // Its long step ran: the steps after it are offered a frame's rest again.
                    declined = null
                }
                break
            }
        } finally {
            waiting.value = queue.isNotEmpty()
        }
    }

    private fun forget(request: PlatformPrefetchRequest) {
        queue.remove(request)
        if (request === declined) declined = null
    }

    private companion object {
        /** 60 Hz, until the frames show another. */
        const val DEFAULT_PERIOD_NANOS = 16_666_667L

        /** Frame-to-frame times outside 240 to 50 Hz aren't a display's period: two frames at once, or a late one. */
        const val SHORTEST_PERIOD_NANOS = 4_166_667L
        const val LONGEST_PERIOD_NANOS = 20_000_000L
        const val INTERVALS = 8

        /** An eighth of a frame stays free before the next one is due (2 ms at 60 Hz): for input, and its start. */
        const val RESERVE_DIVISOR = 8

        /** A request that comes back wanting more within this did no step: it only looked at the time it was offered. */
        const val DECLINED_NANOS = 300_000L

        const val LONGEST_OFFER_NANOS = 1_000_000_000L
    }
}

/**
 * [scheduler]'s frames, in the window's composition: asks for a frame while requests wait (none is drawn for a list at
 * rest otherwise) and tells the scheduler each one's start. A hidden window draws no frame, and prefetches nothing.
 */
@Composable
internal fun PrefetchFrames(scheduler: DesktopPrefetchScheduler) {
    LaunchedEffect(scheduler) {
        while (true) {
            scheduler.awaitRequests()
            withFrameNanos { scheduler.onFrame() }
        }
    }
}
