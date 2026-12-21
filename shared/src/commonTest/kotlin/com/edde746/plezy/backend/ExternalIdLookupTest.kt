package com.edde746.plezy.backend

import com.edde746.plezy.model.ExternalIds
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class ExternalIdLookupTest {
    private fun idsOf(id: String) = ExternalIds(tmdb = id.toInt())

    private fun failure() = MediaServerHttpException(MediaServerHttpErrorType.UNKNOWN, "HTTP 500", statusCode = 500)

    @Test
    fun asksForAnItemBeingFetchedShareItsFetchAndAsksMeanwhileGoOutTogether() = runTest {
        val gate = CompletableDeferred<Unit>()
        val fetches = mutableListOf<List<String>>()
        val lookup = ExternalIdLookup(backgroundScope) { ids ->
            fetches += ids
            if (fetches.size == 1) gate.await()
            ids.associateWith(::idsOf)
        }

        val first = async { lookup.get("1") }
        runCurrent()
        val again = async { lookup.get("1") }
        val others = (2..4).map { async { lookup.get("$it") } }
        runCurrent()
        assertEquals(listOf(listOf("1")), fetches, "one fetch runs at a time")

        gate.complete(Unit)

        assertEquals(idsOf("1"), first.await())
        assertEquals(idsOf("1"), again.await())
        assertEquals((2..4).map { idsOf("$it") }, others.awaitAll())
        assertEquals(listOf(listOf("1"), listOf("2", "3", "4")), fetches)
    }

    @Test
    fun itemsAskedTogetherGoOutInFetchesOfAtMostFifty() = runTest {
        val fetches = mutableListOf<List<String>>()
        val lookup = ExternalIdLookup(backgroundScope) { ids -> fetches += ids; ids.associateWith(::idsOf) }
        val ids = (1..120).map { "$it" }

        assertEquals(ids.associateWith(::idsOf), lookup.getAll(ids + "7"))
        assertEquals(listOf(50, 50, 20), fetches.map { it.size })
        assertEquals(ids, fetches.flatten())
    }

    @Test
    fun anItemTheFetchLeavesOutHasNoIds() = runTest {
        val lookup = ExternalIdLookup(backgroundScope) { ids -> ids.filter { it != "2" }.associateWith(::idsOf) }

        val answer = lookup.getAll(listOf("1", "2"))

        assertEquals(idsOf("1"), answer["1"])
        assertFalse(answer.getValue("2").hasAny)
    }

    @Test
    fun idsFetchedInTheLastFiveMinutesAnswerWithoutAnotherFetch() = runTest {
        val time = TestTimeSource()
        val fetches = mutableListOf<List<String>>()
        val lookup = ExternalIdLookup(backgroundScope, time) { ids -> fetches += ids; ids.associateWith(::idsOf) }

        lookup.getAll(listOf("1", "2"))
        time += 5.minutes - 1.seconds
        assertEquals(listOf("1", "2", "3").associateWith(::idsOf), lookup.getAll(listOf("1", "2", "3")))
        assertEquals(listOf(listOf("1", "2"), listOf("3")), fetches, "only the new item is fetched")

        time += 1.seconds
        assertEquals(idsOf("1"), lookup.get("1"))
        assertEquals(listOf("1"), fetches.last(), "an answer five minutes old is fetched again")
    }

    @Test
    fun aFailedFetchFailsItsAsksAloneAndTheirNextAskFetchesAgain() = runTest {
        val gate = CompletableDeferred<Unit>()
        val fetches = mutableListOf<List<String>>()
        val lookup = ExternalIdLookup(backgroundScope) { ids ->
            fetches += ids
            if (fetches.size == 1) {
                gate.await()
                throw failure()
            }
            ids.associateWith(::idsOf)
        }

        val failing = async { runCatching { lookup.get("1") } }
        runCurrent()
        val queued = async { lookup.getAll(listOf("2", "3")) }
        runCurrent()
        gate.complete(Unit)

        assertEquals(500, (failing.await().exceptionOrNull() as MediaServerHttpException).statusCode)
        assertEquals(listOf("2", "3").associateWith(::idsOf), queued.await(), "the asks queued behind it are answered")
        assertEquals(idsOf("1"), lookup.get("1"))
        assertEquals(listOf(listOf("1"), listOf("2", "3"), listOf("1")), fetches)
    }

    @Test
    fun asksStillWaitingWhenTheClientClosesFail() = runTest {
        val client = CoroutineScope(backgroundScope.coroutineContext + Job())
        val lookup = ExternalIdLookup(client) { awaitCancellation() }

        val ask = async { runCatching { lookup.get("1") } }
        runCurrent()
        client.cancel()

        assertTrue(ask.await().isFailure)
        assertFailsWith<Exception> { lookup.get("2") }
    }
}
