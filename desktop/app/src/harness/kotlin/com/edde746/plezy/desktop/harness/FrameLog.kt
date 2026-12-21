package com.edde746.plezy.desktop.harness

import dev.composedcomp.DirectCompositionWindowScope
import dev.composedcomp.DirectCompositionWindowState
import java.util.concurrent.CountDownLatch

/**
 * `--frame-times`: the window's Compose frames and the UI thread's stalls, for timing paths from the report.
 *
 * Each frame is a drawn Compose frame the window presented (compose-dcomp's `addOnFramePresentedListener`), kept as
 * the time of its present in epoch ms. A stall is a span over [STALL_MS] in which the UI thread ran nothing else: a
 * watcher hands it an empty task every [PING_MS] and keeps the waits that took longer, by their start and length. The
 * report takes both with each sample ([take]); times are on the epoch clock the remote harness logs its input with.
 */
internal class FrameLog {
    private val wall0 = System.currentTimeMillis()
    private val nanos0 = System.nanoTime()
    private val frames = ArrayList<Double>()
    private val stalls = ArrayList<List<Double>>()
    private var presented = 0L

    private fun wall(nanos: Long): Double = round(wall0 + (nanos - nanos0) / 1e6)

    private fun round(ms: Double): Double = Math.round(ms * 10) / 10.0

    /** What draws the window: its graphics adapter (WARP's software renderer on a machine without a GPU driver). */
    fun renderer(state: DirectCompositionWindowState): String = state.adapterName + if (state.isWarpAdapter) " (WARP)" else ""

    /** Logs [window]'s presented frames from now on and starts the stall watcher. */
    fun attach(window: DirectCompositionWindowScope) {
        window.addOnFramePresentedListener { telemetry ->
            // A bare commit (the video plane's) presents no Compose frame.
            if (telemetry.composePresentCount == presented) return@addOnFramePresentedListener
            presented = telemetry.composePresentCount
            synchronized(frames) { frames += wall(telemetry.lastFrameNanos) }
        }
        Thread({
            while (true) {
                val posted = System.nanoTime()
                val ran = CountDownLatch(1)
                window.runOnUiThread(ran::countDown)
                ran.await()
                val waited = System.nanoTime() - posted
                if (waited >= STALL_MS * 1_000_000) synchronized(stalls) { stalls += listOf(wall(posted), round(waited / 1e6)) }
                Thread.sleep(PING_MS)
            }
        }, "frame-log-stalls").apply { isDaemon = true; start() }
    }

    /** The frames (each its present's time) and stalls (`[start, ms]`) since the last call, or null when there were none. */
    fun take(): Map<String, Any?>? {
        val taken = synchronized(frames) { frames.toList().also { frames.clear() } }
        val stalled = synchronized(stalls) { stalls.toList().also { stalls.clear() } }
        if (taken.isEmpty() && stalled.isEmpty()) return null
        return linkedMapOf("frames" to taken, "stalls" to stalled)
    }

    private companion object {
        const val STALL_MS = 50L
        const val PING_MS = 4L
    }
}
