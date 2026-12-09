package com.edde746.plezy.backend

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlin.coroutines.CoroutineContext

/**
 * A caller's dispatcher that keeps what is dispatched to it until the test runs it ([run]): a thread busy with
 * something else. [running] while it runs, so a test can tell what happened on the caller's thread.
 */
internal class HeldCaller : CoroutineDispatcher() {
    private val held = ArrayDeque<Runnable>()

    var running = false
        private set

    /** How many times something came to this caller and waits to run. */
    val waiting: Int get() = held.size

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        held += block
    }

    /** Runs everything held, and what that dispatches here meanwhile. */
    fun run() {
        while (true) {
            val next = held.removeFirstOrNull() ?: return
            running = true
            try {
                next.run()
            } finally {
                running = false
            }
        }
    }
}

/**
 * The rows a mapper read of the 50 [map] is given (each [fields] of its number), its caller cancelled while it reads
 * the third: a mapping that stops at the next row read 0, 1 and 2.
 */
internal suspend fun rowsReadByACancelledMapping(fields: (Int) -> Map<String, JsonElement>, map: suspend (List<JsonObject>) -> Any?): Set<Int> {
    val read = linkedSetOf<Int>()
    coroutineScope {
        launch(start = CoroutineStart.UNDISPATCHED) {
            val caller = currentCoroutineContext().job
            map(
                List(50) { number ->
                    val row = fields(number)
                    JsonObject(
                        object : Map<String, JsonElement> by row {
                            override fun get(key: String): JsonElement? {
                                read += number
                                if (number == 2) caller.cancel()
                                return row[key]
                            }
                        },
                    )
                },
            )
        }
    }
    return read
}
