package com.edde746.plezy.presentation.home

import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.plex.PlexActivity
import com.edde746.plezy.servers.NamedServer
import com.edde746.plezy.strings.T
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Plex servers answering after [LATENCY] ms, counting the requests and how many ran at once. */
private class FakeTaskServers : ServerTaskServers {
    val list = MutableStateFlow(listOf(NamedServer(ServerId("alpha"), "Alpha")))
    override val servers = list
    val tasks = mutableMapOf<ServerId, MutableList<PlexActivity>>()
    var fetches = 0
    var inFlight = 0
    var maxInFlight = 0
    var fail = false

    /** The servers that fail alone. */
    var down = emptySet<ServerId>()
    val cancelled = mutableListOf<String>()
    var cancelAttempts = 0
    var refuse = false

    override suspend fun activities(serverId: ServerId): List<PlexActivity> {
        fetches++
        inFlight++
        maxInFlight = maxOf(maxInFlight, inFlight)
        try {
            delay(LATENCY)
            check(!fail && serverId !in down) { "server error" }
            return tasks[serverId].orEmpty().toList()
        } finally {
            inFlight--
        }
    }

    override suspend fun cancel(serverId: ServerId, uuid: String) {
        cancelAttempts++
        delay(100)
        check(!refuse) { "server refused" }
        cancelled += uuid
        tasks[serverId]?.removeAll { it.uuid == uuid }
    }

    companion object {
        const val LATENCY = 500L
    }
}

private fun task(uuid: String, cancellable: Boolean = true) = PlexActivity(uuid, "media.generate.bif", "Task $uuid", "Movies", 40, cancellable)

class ServerTasksStoreTest {
    private val latency = FakeTaskServers.LATENCY
    private val poll = ServerTasksStore.POLL_MILLIS

    private fun TestScope.store(servers: FakeTaskServers, form: FormFactor = FormFactor.DESKTOP): ServerTasksStore =
        ServerTasksStore(servers, MutableStateFlow(form), backgroundScope).also { runCurrent() }

    @Test
    fun `the panel loads at once then polls 3 s after each answer one load at a time`() = runTest {
        val servers = FakeTaskServers()
        servers.tasks[ServerId("alpha")] = mutableListOf(task("a"))
        val store = store(servers)

        store.toggle()
        runCurrent()
        assertEquals(ServerTasksLoad.LOADING, store.state.value.load)
        assertEquals(1, servers.fetches)
        advanceTimeBy(latency + 1)
        assertEquals(ServerTasksLoad.CONTENT, store.state.value.load)
        assertEquals(listOf(ServerTasksGroup("alpha", "Alpha", listOf(task("a")))), store.state.value.groups)

        advanceTimeBy(poll - 2)
        assertEquals(1, servers.fetches, "the next poll waits 3 s after the answer")
        advanceTimeBy(2)
        assertEquals(2, servers.fetches)
        assertEquals(ServerTasksLoad.CONTENT, store.state.value.load, "a poll keeps what shows")
        advanceTimeBy(latency + poll + 1)
        assertEquals(3, servers.fetches)
        assertEquals(1, servers.maxInFlight)
    }

    @Test
    fun `closing the panel stops polling and drops the request in flight`() = runTest {
        val servers = FakeTaskServers()
        val store = store(servers)

        store.toggle()
        advanceTimeBy(latency + poll + 1)
        assertEquals(2, servers.fetches)
        assertEquals(1, servers.inFlight)

        store.toggle()
        runCurrent()
        assertFalse(store.state.value.open)
        assertEquals(0, servers.inFlight)
        advanceTimeBy(10 * poll)
        assertEquals(2, servers.fetches)
    }

    @Test
    fun `cancelling a task cancels it on its server then loads the panel again keeping the tasks meanwhile`() = runTest {
        val servers = FakeTaskServers()
        servers.tasks[ServerId("alpha")] = mutableListOf(task("a"), task("b", cancellable = false))
        val store = store(servers)
        store.toggle()
        advanceTimeBy(latency + 1)

        store.cancel("alpha", "a")
        advanceTimeBy(101)
        assertEquals(listOf("a"), servers.cancelled)
        assertEquals(ServerTasksLoad.CONTENT, store.state.value.load)
        assertEquals(listOf("a", "b"), store.state.value.groups.single().tasks.map { it.uuid })
        assertEquals(2, servers.fetches)
        advanceTimeBy(latency)
        assertEquals(listOf("b"), store.state.value.groups.single().tasks.map { it.uuid })

        // The refresh replaced the poll that was due: still one load at a time, 3 s after the answer.
        advanceTimeBy(poll + latency)
        assertEquals(3, servers.fetches)
        assertEquals(1, servers.maxInFlight)
    }

    @Test
    fun `a task shows as cancelling at once and a refused cancel says so and shows the task as before`() = runTest {
        val servers = FakeTaskServers()
        servers.tasks[ServerId("alpha")] = mutableListOf(task("a"))
        val store = store(servers)
        store.toggle()
        advanceTimeBy(latency + 1)

        servers.refuse = true
        store.cancel("alpha", "a")
        assertEquals(setOf("a"), store.state.value.cancelling)
        store.cancel("alpha", "a")
        advanceTimeBy(101)
        assertEquals(1, servers.cancelAttempts, "a second press while cancelling does nothing")
        assertEquals(emptySet(), store.state.value.cancelling)
        assertEquals(T.serverTasks.cancelFailed, store.state.value.message)
        assertEquals(listOf("a"), store.state.value.groups.single().tasks.map { it.uuid })

        store.messageShown()
        assertEquals(null, store.state.value.message)
    }

    @Test
    fun `a failed first load says so and stops while a failed poll keeps the tasks and polls on`() = runTest {
        val servers = FakeTaskServers()
        servers.tasks[ServerId("alpha")] = mutableListOf(task("a"))
        servers.fail = true
        val store = store(servers)

        store.toggle()
        advanceTimeBy(latency + 1)
        assertEquals(ServerTasksLoad.ERROR, store.state.value.load)
        advanceTimeBy(10 * poll)
        assertEquals(1, servers.fetches)

        store.toggle()
        servers.fail = false
        store.toggle()
        advanceTimeBy(latency + 1)
        assertEquals(ServerTasksLoad.CONTENT, store.state.value.load)
        servers.fail = true
        advanceTimeBy(poll + latency)
        assertEquals(ServerTasksLoad.CONTENT, store.state.value.load)
        assertEquals(listOf("a"), store.state.value.groups.single().tasks.map { it.uuid })
        servers.fail = false
        advanceTimeBy(poll + latency)
        assertEquals(4, servers.fetches)
    }

    @Test
    fun `a server that fails keeps the tasks it showed while the others follow theirs`() = runTest {
        val servers = FakeTaskServers()
        val (alpha, beta) = listOf(ServerId("alpha"), ServerId("beta"))
        servers.list.value = listOf(NamedServer(alpha, "Alpha"), NamedServer(beta, "Beta"))
        servers.tasks[alpha] = mutableListOf(task("a"))
        servers.tasks[beta] = mutableListOf(task("b"))
        servers.down = setOf(alpha)
        val store = store(servers)
        fun shown() = store.state.value.groups.associate { it.name to it.tasks.map { task -> task.uuid } }

        store.toggle()
        advanceTimeBy(latency + 1)
        assertEquals(mapOf("Beta" to listOf("b")), shown(), "one server failing leaves the others' tasks")

        servers.down = emptySet()
        advanceTimeBy(poll + latency)
        servers.down = setOf(alpha)
        servers.tasks[beta] = mutableListOf(task("c"))
        advanceTimeBy(poll + latency)
        assertEquals(mapOf("Alpha" to listOf("a"), "Beta" to listOf("c")), shown())
    }

    @Test
    fun `servers without tasks leave nothing running`() = runTest {
        val servers = FakeTaskServers()
        servers.list.value = listOf(NamedServer(ServerId("alpha"), "Alpha"), NamedServer(ServerId("beta"), "Beta"))
        servers.tasks[ServerId("beta")] = mutableListOf(task("x"))
        val store = store(servers)

        store.toggle()
        advanceTimeBy(latency + 1)
        assertEquals(listOf("Beta"), store.state.value.groups.map { it.name }, "only servers running tasks are listed")

        servers.tasks.clear()
        advanceTimeBy(poll + latency)
        assertEquals(ServerTasksLoad.CONTENT, store.state.value.load)
        assertTrue(store.state.value.groups.isEmpty())
    }

    @Test
    fun `the button shows off phones and tablets while a Plex server is online`() = runTest {
        val handheld = FakeTaskServers()
        val phone = store(handheld, FormFactor.HANDHELD)
        assertFalse(phone.state.value.shown)
        phone.toggle()
        runCurrent()
        assertFalse(phone.state.value.open)
        assertEquals(0, handheld.fetches)

        assertTrue(store(FakeTaskServers(), FormFactor.TV).state.value.shown)

        val servers = FakeTaskServers()
        val desktop = store(servers)
        assertTrue(desktop.state.value.shown)
        desktop.toggle()
        advanceTimeBy(latency + 1)
        servers.list.value = emptyList()
        runCurrent()
        assertFalse(desktop.state.value.shown)
        assertFalse(desktop.state.value.open, "the last Plex server going closes the panel")
        advanceTimeBy(10 * poll)
        assertEquals(1, servers.fetches)
    }
}
