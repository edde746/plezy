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
import kotlin.time.TimeSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class ExternalIdLookupTest {
    private fun idsOf(id: String) = ExternalIds(tmdb = id.toInt())

    private fun failure() = MediaServerHttpException(MediaServerHttpErrorType.UNKNOWN, "HTTP 500", statusCode = 500)

    private val fetches = mutableListOf<List<String>>()

    /** A lookup without cached rows unless [cached] gives some, recording each fetch in [fetches]. */
    private fun TestScope.lookup(
        cached: suspend (String) -> ExternalIds? = { null },
        offline: () -> Boolean = { false },
        time: TimeSource.WithComparableMarks = TimeSource.Monotonic,
        scope: CoroutineScope = backgroundScope,
        fetch: suspend (List<String>) -> Map<String, ExternalIds> = { ids -> ids.associateWith(::idsOf) },
    ) = ExternalIdLookup(scope, cached, offline, time) { ids ->
        fetches += ids
        fetch(ids)
    }

    @Test
    fun asksForAnItemBeingFetchedShareItsFetchAndAsksMeanwhileGoOutTogether() = runTest {
        val gate = CompletableDeferred<Unit>()
        val lookup = lookup { ids ->
            if (fetches.size == 1) gate.await()
            ids.associateWith(::idsOf)
        }

        val first = async { lookup.get("1") }
        runCurrent()
        val again = async { lookup.get("1") }
        val others = (2..4).map { async { lookup.get("$it") } }
        runCurrent()
        assertEquals(listOf(listOf("1")), fetches, "one fetch runs at a time")
        first.cancel()
        runCurrent()

        gate.complete(Unit)

        assertEquals(idsOf("1"), again.await(), "an asker sharing a fetch keeps it when the first asker goes")
        assertEquals((2..4).map { idsOf("$it") }, others.awaitAll())
        assertEquals(listOf(listOf("1"), listOf("2", "3", "4")), fetches)
    }

    @Test
    fun itemsAskedTogetherGoOutInFetchesOfAtMostFifty() = runTest {
        val lookup = lookup()
        val ids = (1..120).map { "$it" }

        assertEquals(ids.associateWith(::idsOf), lookup.getAll(ids + "7"))
        assertEquals(listOf(50, 50, 20), fetches.map { it.size })
        assertEquals(ids, fetches.flatten())
    }

    @Test
    fun anItemTheFetchLeavesOutHasNoIds() = runTest {
        val lookup = lookup { ids -> ids.filter { it != "2" }.associateWith(::idsOf) }

        val answer = lookup.getAll(listOf("1", "2"))

        assertEquals(idsOf("1"), answer["1"])
        assertFalse(answer.getValue("2").hasAny)
    }

    @Test
    fun idsFetchedInTheLastFiveMinutesAnswerWithoutAnotherFetch() = runTest {
        val time = TestTimeSource()
        val lookup = lookup(time = time)

        lookup.getAll(listOf("1", "2"))
        time += 5.minutes - 1.seconds
        assertEquals(listOf("1", "2", "3").associateWith(::idsOf), lookup.getAll(listOf("1", "2", "3")))
        assertEquals(listOf(listOf("1", "2"), listOf("3")), fetches, "only the new item is fetched")

        time += 1.seconds
        assertEquals(idsOf("1"), lookup.get("1"))
        assertEquals(listOf("1"), fetches.last(), "an answer five minutes old is fetched again")
    }

    @Test
    fun aCachedRowAnswersOnlyWhileItIsFreshAndIsNeverKept() = runTest {
        // The row was cached at 0:00 and is asked for at 4:59 and again at 5:01, when the cache no longer gives it.
        var row: ExternalIds? = ExternalIds(tmdb = 42)
        val lookup = lookup(cached = { row })

        assertEquals(ExternalIds(tmdb = 42), lookup.get("1"))
        row = null
        assertEquals(idsOf("1"), lookup.get("1"))
        assertEquals(listOf(listOf("1")), fetches)
    }

    @Test
    fun aFailedFetchFailsItsAsksAloneAndTheirNextAskFetchesAgain() = runTest {
        val gate = CompletableDeferred<Unit>()
        val lookup = lookup { ids ->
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
    fun askedTogetherAFailedFetchLeavesOutOnlyItsOwnItems() = runTest {
        val lookup = lookup(cached = { if (it == "1") ExternalIds(tmdb = 42) else null }) { ids ->
            if (fetches.size == 2) throw failure()
            ids.associateWith(::idsOf)
        }
        val cold = (2..52).map { "$it" }

        val answer = lookup.getAll(listOf("1") + cold)

        assertEquals(ExternalIds(tmdb = 42), answer["1"], "the cached row answers whatever the fetches do")
        assertEquals(cold.take(50).associateWith(::idsOf), answer - "1", "the first fetch's items are kept")
        assertEquals(idsOf("2"), lookup.get("2"))
        assertEquals(idsOf("52"), lookup.get("52"))
        assertEquals(listOf(listOf("52")), fetches.drop(2), "the failed item is fetched again, the others are known")
    }

    @Test
    fun anItemWhoseCachedRowFailsIsLeftOutAndTheOthersAreAnswered() = runTest {
        val lookup = lookup(cached = { id ->
            when (id) {
                "1" -> ExternalIds(tmdb = 42)
                "2" -> throw IllegalStateException("unreadable row")
                else -> null
            }
        })

        assertEquals(mapOf("1" to ExternalIds(tmdb = 42), "3" to idsOf("3")), lookup.getAll(listOf("1", "2", "3")))
        assertEquals(listOf(listOf("3")), fetches)
        assertFailsWith<IllegalStateException> { lookup.get("2") }
    }

    @Test
    fun aClosedClientAnswersNothingFromItsMemoryOrItsCachedRows() = runTest {
        val client = CoroutineScope(backgroundScope.coroutineContext + Job())
        val lookup = lookup(cached = { if (it == "8") ExternalIds(tmdb = 8) else null }, scope = client)
        assertEquals(idsOf("7"), lookup.get("7"))

        client.cancel()

        assertEquals(MediaServerHttpErrorType.CANCELLED, assertFailsWith<MediaServerHttpException> { lookup.get("7") }.type)
        assertEquals(MediaServerHttpErrorType.CANCELLED, assertFailsWith<MediaServerHttpException> { lookup.get("8") }.type)
        assertEquals(emptyMap<String, ExternalIds>(), lookup.getAll(listOf("7", "8")))
        assertEquals(listOf(listOf("7")), fetches)
    }

    @Test
    fun aCachedRowReadAsTheClientClosesAnswersNothing() = runTest {
        val gate = CompletableDeferred<Unit>()
        val lookup = lookup(cached = {
            gate.await()
            ExternalIds(tmdb = 8)
        })

        val ask = async { runCatching { lookup.get("8") } }
        val best = async { lookup.getAll(listOf("8")) }
        runCurrent()
        lookup.close()
        gate.complete(Unit)

        assertEquals(MediaServerHttpErrorType.CANCELLED, (ask.await().exceptionOrNull() as MediaServerHttpException).type)
        assertEquals(emptyMap<String, ExternalIds>(), best.await())
    }

    @Test
    fun aForgottenItemIsFetchedAgainAndAFetchRunningAsItChangedIsNotKept() = runTest {
        val gate = CompletableDeferred<Unit>()
        var tmdb = 1
        val lookup = lookup { ids ->
            val answer = ids.associateWith { ExternalIds(tmdb = tmdb) }
            if (fetches.size == 2) gate.await()
            answer
        }

        assertEquals(ExternalIds(tmdb = 1), lookup.get("7"))
        lookup.forget("7")
        val running = async { lookup.get("7") }
        runCurrent()
        // Rematched while that fetch runs.
        tmdb = 2
        lookup.forget("7")
        gate.complete(Unit)

        assertEquals(ExternalIds(tmdb = 1), running.await(), "its askers get the fetch they asked for")
        assertEquals(ExternalIds(tmdb = 2), lookup.get("7"), "the late answer isn't kept")
        assertEquals(3, fetches.size)
    }

    @Test
    fun offlineTheCachedRowsAnswerAndNothingIsFetchedOrKept() = runTest {
        var offline = true
        val lookup = lookup(cached = { if (it == "1" && offline) ExternalIds(tmdb = 42) else null }, offline = { offline })

        assertEquals(mapOf("1" to ExternalIds(tmdb = 42), "2" to ExternalIds()), lookup.getAll(listOf("1", "2")))
        assertFalse(lookup.get("2").hasAny)
        assertTrue(fetches.isEmpty())

        offline = false
        assertEquals(listOf("1", "2").associateWith(::idsOf), lookup.getAll(listOf("1", "2")), "back online, nothing offline is kept")
        assertEquals(listOf(listOf("1", "2")), fetches)
    }

    @Test
    fun asksStillWaitingWhenTheClientClosesFailWithoutCancellingTheirCallers() = runTest {
        val client = CoroutineScope(backgroundScope.coroutineContext + Job())
        val lookup = lookup(scope = client) { awaitCancellation() }

        val ask = async { runCatching { lookup.get("1") } }
        val best = async { lookup.getAll(listOf("2")) }
        runCurrent()
        client.cancel()

        assertEquals(MediaServerHttpErrorType.CANCELLED, (ask.await().exceptionOrNull() as MediaServerHttpException).type)
        assertEquals(emptyMap<String, ExternalIds>(), best.await())
        assertEquals(MediaServerHttpErrorType.CANCELLED, assertFailsWith<MediaServerHttpException> { lookup.get("3") }.type)
    }
}
