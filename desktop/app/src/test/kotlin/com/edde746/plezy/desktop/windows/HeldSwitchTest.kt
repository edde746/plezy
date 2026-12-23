package com.edde746.plezy.desktop.windows

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/** The hold a display switch puts on its playback ends with the switch, however that goes. */
class HeldSwitchTest {
    private val display = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    @Volatile private var held = false

    @AfterTest
    fun closeDisplay() = display.close()

    @Test
    fun aPlaybackIsHeldUntilTheDelayAfterTheSwitchIsOver() = runBlocking {
        var heldInDelay = false
        heldSwitch(display, switch = { held = true; true }, settle = { heldInDelay = held }, release = { held = false })
        assertEquals(true, heldInDelay)
        assertEquals(false, held)
    }

    /** The blocking switch can't be interrupted: it holds the playback although its plan is gone by then. */
    @Test
    fun aPlanCancelledWhileTheDisplaySwitchesLetsThePlaybackGo() = runBlocking {
        val switching = CountDownLatch(1)
        val switched = CountDownLatch(1)
        val plan = launch(start = CoroutineStart.UNDISPATCHED) {
            heldSwitch(
                display,
                switch = { held = true; switching.countDown(); switched.await(); true },
                settle = { awaitCancellation() },
                release = { held = false },
            )
        }
        withContext(Dispatchers.IO) { switching.await() }
        plan.cancel()
        switched.countDown()
        plan.cancelAndJoin()
        assertEquals(false, held)
    }

    @Test
    fun aPlanCancelledInTheDelayLetsThePlaybackGo() = runBlocking {
        val plan = launch(start = CoroutineStart.UNDISPATCHED) {
            heldSwitch(display, switch = { held = true; true }, settle = { awaitCancellation() }, release = { held = false })
        }
        withContext(display) {}
        plan.cancelAndJoin()
        assertEquals(false, held)
    }
}
