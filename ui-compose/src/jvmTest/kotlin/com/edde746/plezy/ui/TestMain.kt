package com.edde746.plezy.ui

import coil3.SingletonImageLoader
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.MainCoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.setMain
import java.util.concurrent.Executors
import kotlin.coroutines.CoroutineContext

/**
 * The tests' main thread, as the product has one: a single thread for the whole test run, made [Dispatchers.Main] by
 * each test that runs an app graph, and never reset.
 *
 * A graph's scope runs on Main, and closing a graph cancels its coroutines without waiting for them: one that was off
 * Main at the time (a database read, a request) resumes on Main once that work returns, after its test has ended. The
 * test JVM has no platform Main, so with Main reset that resumption fails, and the failure is reported in whichever
 * test runs then. With Main never reset, it ends on this thread like any other cancelled coroutine.
 *
 * Such a resumption reads Main from its own thread whenever its work returns, so Main is set once, on first use, and
 * never again: [Dispatchers.setMain] while another thread reads Main fails ("Dispatchers.Main is used concurrently
 * with setting it"), in that test or, thrown at the next set, in the next. [install] changes only the thread Main
 * hands its coroutines to.
 */
@OptIn(ExperimentalCoroutinesApi::class)
object TestMain {
    /** The one main thread; a daemon, so it never holds the test JVM open. */
    val dispatcher: CoroutineDispatcher =
        Executors.newSingleThreadExecutor { task -> Thread(task, "test-main").apply { isDaemon = true } }.asCoroutineDispatcher()

    @Volatile
    private var thread: CoroutineDispatcher = dispatcher

    /** Main, set once: it runs each coroutine on [thread] as Main set to [thread] would, its immediate form included. */
    private object Main : MainCoroutineDispatcher() {
        override val immediate: MainCoroutineDispatcher get() = (thread as? MainCoroutineDispatcher)?.immediate ?: this

        override fun isDispatchNeeded(context: CoroutineContext) = thread.isDispatchNeeded(context)

        override fun dispatch(context: CoroutineContext, block: Runnable) = thread.dispatch(context, block)
    }

    init {
        Dispatchers.setMain(Main)
    }

    /**
     * Makes [main] ([dispatcher] unless a test runs its session elsewhere) Main's thread for the calling test and every
     * test after it, and drops Coil's singleton loader: a closed graph's coroutine resuming after its test (above) can
     * load an image and so make that loader, which the next app frame's image setup
     * ([com.edde746.plezy.ui.image.ProvideImageLoader]) may no longer replace.
     */
    fun install(main: CoroutineDispatcher = dispatcher) {
        thread = main
        SingletonImageLoader.reset()
    }
}
