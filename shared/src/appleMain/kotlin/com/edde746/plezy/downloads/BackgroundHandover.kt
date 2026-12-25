package com.edde746.plezy.downloads

import com.edde746.plezy.log.Log
import kotlin.time.Clock
import kotlin.time.Instant

/** Time to run in the background, which the system gives and takes back (iOS: a background task). Main thread only. */
interface BackgroundTime {
    val inBackground: Boolean

    /** Asks for time until [end]; [expired] runs once the system wants it back, at once when it gives none. */
    fun begin(expired: () -> Unit)

    fun end()
}

/**
 * Keeps the app running from a download's end until the next one has started ([started]) or none can ([settled]):
 * suspended in between, the queue would stand still until the app is opened. The system's completion handler for its
 * background events ([eventsDelivered]), which lets it suspend the app, waits for that too. The log says when each task
 * started and ended and how long the gap was. Main thread only.
 */
class BackgroundHandover internal constructor(private val time: BackgroundTime, private val clock: Clock) {
    constructor(time: BackgroundTime) : this(time, Clock.System)

    private var held = false
    private var endedAt: Instant? = null
    private val delivered = mutableListOf<() -> Unit>()

    /** The task [id] ended, not stopped by the downloader. */
    fun ended(id: String) {
        endedAt = clock.now()
        Log.i(TAG) { "task $id ended${place()}" }
        if (held) return
        held = true
        time.begin {
            if (held) Log.i(TAG) { "the time to start the next task ran out" }
            release()
        }
    }

    fun started(id: String) {
        val gap = endedAt?.let { clock.now() - it }
        endedAt = null
        Log.i(TAG) { "task $id started${place()}" + if (gap != null) ", ${gap.inWholeMilliseconds} ms after the last one ended" else "" }
        release()
    }

    /** No task is about to start ([DownloadPlatform.onSettled]). */
    fun settled() {
        endedAt = null
        release()
    }

    /** The system delivered its background events; [completion] tells it that the app is done with them. */
    fun eventsDelivered(completion: () -> Unit) {
        if (held) delivered += completion else completion()
    }

    private fun release() {
        if (!held) return
        held = false
        val completions = delivered.toList()
        delivered.clear()
        completions.forEach { it() }
        time.end()
    }

    private fun place() = if (time.inBackground) " in the background" else ""

    private companion object {
        const val TAG = "downloads"
    }
}
