package com.edde746.plezy.testmain

import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Delay
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.MainCoroutineDispatcher
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.test.setMain
import kotlin.concurrent.Volatile
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.resume

/**
 * [Dispatchers.Main] for tests, set once per test process: [use] and [reset] change only the dispatcher it hands its
 * work to. This directory holds only this file: the UI tests compile it too.
 *
 * Setting Main (`Dispatchers.setMain`, `Dispatchers.resetMain`) while another thread reads it fails ("Dispatchers.Main
 * is used concurrently with setting it"), at that set or, recorded by the read, at the next one, in a later test. A
 * closed graph's coroutine that was off Main (a database read, a request) reads Main whenever it resumes, so no test
 * sets Main itself.
 *
 * Main hands each coroutine, delay and timeout to the dispatcher in use, as Main set to it would. A test dispatcher in
 * use doesn't lend its scheduler to `runTest` as one set as Main does: give both the same scheduler (`testScheduler`,
 * or `runTest(scheduler)`). With none in use, Main fails as a missing Main does.
 */
@OptIn(ExperimentalCoroutinesApi::class, InternalCoroutinesApi::class)
object MainSwitch : MainCoroutineDispatcher(), Delay {
    private val unset = object : CoroutineDispatcher() {
        override fun isDispatchNeeded(context: CoroutineContext): Boolean = missing()

        override fun dispatch(context: CoroutineContext, block: Runnable) = missing()

        private fun missing(): Nothing = throw IllegalStateException("Dispatchers.Main is unset: a test sets it with MainSwitch.use")
    }

    @Volatile
    private var target: CoroutineDispatcher = unset

    init {
        Dispatchers.setMain(this)
    }

    /** Makes Main run its work on [dispatcher], until the next [use] or [reset]. */
    fun use(dispatcher: CoroutineDispatcher) {
        target = dispatcher
    }

    /** Leaves Main without a dispatcher: its work fails, as with no Main. */
    fun reset() {
        target = unset
    }

    override val immediate: MainCoroutineDispatcher get() = (target as? MainCoroutineDispatcher)?.immediate ?: this

    override fun isDispatchNeeded(context: CoroutineContext): Boolean = target.isDispatchNeeded(context)

    override fun dispatch(context: CoroutineContext, block: Runnable) = target.dispatch(context, block)

    /** On the dispatcher's clock (a test dispatcher's virtual time); on the real one for a dispatcher without one. */
    override fun scheduleResumeAfterDelay(timeMillis: Long, continuation: CancellableContinuation<Unit>) {
        val delay = target as? Delay
        if (delay != null) {
            delay.scheduleResumeAfterDelay(timeMillis, continuation)
        } else {
            val timeout = super.invokeOnTimeout(timeMillis, Runnable { continuation.resume(Unit) }, continuation.context)
            continuation.invokeOnCancellation { timeout.dispose() }
        }
    }

    override fun invokeOnTimeout(timeMillis: Long, block: Runnable, context: CoroutineContext): DisposableHandle =
        (target as? Delay)?.invokeOnTimeout(timeMillis, block, context) ?: super.invokeOnTimeout(timeMillis, block, context)
}
