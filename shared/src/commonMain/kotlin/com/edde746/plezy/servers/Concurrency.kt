package com.edde746.plezy.servers

import com.edde746.plezy.log.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration

/** A scope that inherits this one's context and is cancelled with it, but whose failing children leave this one running. */
fun CoroutineScope.childScope(): CoroutineScope = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext[Job]))

private const val TAG = "Concurrency"

/**
 * [operation] ran past its [timeLimit]. An ordinary failure, not a cancellation: callers catch it like any other
 * error, and the message names the call for crash reports.
 */
class OperationTimeoutException(val operation: String, val timeLimit: Duration) : Exception("$operation timed out")

// Distinguishes a block that returned null from a timeout.
private class Settled<T>(val value: T)

/** [block]'s result, or [OperationTimeoutException] naming [operation] once [timeLimit] passes (the block is cancelled). */
suspend fun <T> namedTimeout(timeLimit: Duration, operation: String, block: suspend () -> T): T =
    (withTimeoutOrNull(timeLimit) { Settled(block()) } ?: throw OperationTimeoutException(operation, timeLimit)).value

/**
 * Like [namedTimeout], but the work runs on in [scope] when the caller stops waiting (at [timeLimit], or because the
 * caller was cancelled): a value that still arrives is handed to [releaseLate]. For work whose success allocates
 * something only the result can name (a connected client, a tuner a live tune opened), which would otherwise belong to
 * nobody. Late failures, [releaseLate]'s included, are logged at debug and dropped.
 */
suspend fun <T> timeoutReleasingLate(
    timeLimit: Duration,
    operation: String,
    scope: CoroutineScope,
    releaseLate: suspend (T) -> Unit,
    block: suspend () -> T,
): T {
    // Own supervisor: the work's failure reaches the caller through await, never the scope's other children.
    val supervisor = SupervisorJob(scope.coroutineContext[Job])
    val work = scope.async(supervisor) { block() }
    supervisor.complete()
    val settled = try {
        withTimeoutOrNull(timeLimit) { Settled(work.await()) }
    } catch (e: CancellationException) {
        releaseWhenDone(work, operation, scope, releaseLate)
        throw e
    }
    if (settled != null) return settled.value
    releaseWhenDone(work, operation, scope, releaseLate)
    throw OperationTimeoutException(operation, timeLimit)
}

private fun <T> releaseWhenDone(work: Deferred<T>, operation: String, scope: CoroutineScope, releaseLate: suspend (T) -> Unit) {
    scope.launch {
        try {
            releaseLate(work.await())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, e) { "$operation finished after its caller stopped waiting" }
        }
    }
}

/**
 * [block] on [context], for a result that owns something only it can name (a tuned channel). A result its caller never
 * takes, cancelled while the result was on its way back, is handed to [release] in [scope]. Failures of [release] are
 * logged at debug and dropped.
 */
suspend fun <T> withContextReleasingUntaken(
    context: CoroutineContext,
    scope: CoroutineScope,
    release: suspend (T) -> Unit,
    block: suspend CoroutineScope.() -> T,
): T {
    var made: Settled<T>? = null
    try {
        return withContext(context) { block().also { made = Settled(it) } }
    } catch (e: CancellationException) {
        made?.let { untaken ->
            scope.launch {
                try {
                    release(untaken.value)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.d(TAG, e) { "Releasing a result its caller never took failed" }
                }
            }
        }
        throw e
    }
}

/** The context a callback of the calling coroutine runs on: the caller's, without its job. */
suspend fun callerContext(): CoroutineContext = currentCoroutineContext().minusKey(Job)

/**
 * This progress callback for work that runs on another context than the [caller] it reports to ([callerContext]): each
 * call runs on the caller's and the work waits for it to return, so the caller hears every call in order, before the
 * work's result.
 */
fun <T> ((T) -> Unit).calledOn(caller: CoroutineContext): suspend (T) -> Unit = { value -> withContext(caller) { this@calledOn(value) } }

/** [calledOn] for a callback without a value (a check that throws to stop the work). */
fun (() -> Unit).calledOn(caller: CoroutineContext): suspend () -> Unit = { withContext(caller) { this@calledOn() } }
