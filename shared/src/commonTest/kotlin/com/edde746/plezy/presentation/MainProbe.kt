package com.edde746.plezy.presentation

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import kotlin.coroutines.CoroutineContext

/**
 * A main dispatcher over [inner] that tells whether it is running a task now: a test sets it as `Dispatchers.Main`,
 * calls from another thread and reads [running] where the work lands.
 */
internal class MainProbe(private val inner: CoroutineDispatcher) : CoroutineDispatcher() {
    var running = false

    override fun isDispatchNeeded(context: CoroutineContext): Boolean = !running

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
