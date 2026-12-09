package com.edde746.plezy.presentation

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import kotlin.coroutines.CoroutineContext

/**
 * A main dispatcher over [inner] that tells whether it is running a task now: a test makes it `Dispatchers.Main`
 * ([com.edde746.plezy.testmain.MainSwitch.use]), calls from another thread and reads [running] where the work lands.
 *
 * It always dispatches, even `Dispatchers.Main.immediate`: [running] is one flag for every thread, so it can't tell
 * whether the caller is the thread running a main task. A call from another thread while a main task runs would
 * otherwise run in place, off the main thread.
 */
internal class MainProbe(private val inner: CoroutineDispatcher) : CoroutineDispatcher() {
    var running = false

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        inner.dispatch(context, Runnable {
            running = true
            try {
                block.run()
            } finally {
                running = false
            }
        })
    }
}
