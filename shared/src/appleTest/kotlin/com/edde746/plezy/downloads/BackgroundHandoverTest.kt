package com.edde746.plezy.downloads

import kotlin.test.Test
import kotlin.test.assertEquals

/** The app stays awake between two background downloads, and tells the system it is done only after that. */
class BackgroundHandoverTest {
    private val calls = mutableListOf<String>()
    private var gives = true
    private lateinit var expire: () -> Unit

    private val handover = BackgroundHandover(
        object : BackgroundTime {
            override val inBackground = true

            override fun begin(expired: () -> Unit) {
                calls += "begin"
                expire = expired
                if (!gives) expired()
            }

            override fun end() {
                calls += "end"
            }
        },
    )

    private fun delivered() = handover.eventsDelivered { calls += "completion" }

    @Test
    fun theSystemHearsTheAppIsDoneOnceTheNextTaskHasStarted() {
        handover.ended("a")
        delivered()
        assertEquals(listOf("begin"), calls)

        handover.started("b")
        assertEquals(listOf("begin", "completion", "end"), calls)
    }

    @Test
    fun aTasksEndLetsTheAppGoOnceNoOtherMayStart() {
        handover.ended("a")
        delivered()
        handover.settled()
        handover.settled()
        assertEquals(listOf("begin", "completion", "end"), calls)
    }

    @Test
    fun timeThatRunsOutIsGivenBackOnceAndTheNextEndAsksAnew() {
        handover.ended("a")
        delivered()
        expire()
        handover.started("b")
        assertEquals(listOf("begin", "completion", "end"), calls)

        handover.ended("b")
        assertEquals("begin", calls.last())
    }

    @Test
    fun withoutTimeFromTheSystemTheCompletionWaitsForNothing() {
        gives = false
        handover.ended("a")
        delivered()
        assertEquals(listOf("begin", "end", "completion"), calls)
    }
}
