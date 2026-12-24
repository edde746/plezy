package com.edde746.plezy.app

import com.edde746.plezy.backend.FakeMediaBackend
import com.edde746.plezy.catalog.CatalogSource
import com.edde746.plezy.catalog.CatalogSourceId
import com.edde746.plezy.catalog.matching.LibraryWatchlistCandidates
import com.edde746.plezy.model.ExternalIds
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.presentation.libraries.mediaItem
import com.edde746.plezy.presentation.trackers.DetailWatchlistStore
import com.edde746.plezy.presentation.trackers.DetailWatchlistUi
import com.edde746.plezy.presentation.trackers.WatchlistSourceOption
import com.edde746.plezy.strings.T
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DetailWatchlistStoreTest {
    private val server = FakeMediaBackend("s1").apply { externalIds = { ExternalIds(imdb = "tt1") } }
    private val movie = mediaItem("m1", MediaKind.MOVIE)
    private val trakt = WatchlistSource(CatalogSourceId.TRAKT)
    private val sources = MutableStateFlow<List<CatalogSource>>(listOf(trakt))
    private var candidates = LibraryWatchlistCandidates { sources.value }

    private fun TestScope.store(item: MediaItem = movie): DetailWatchlistStore = pending { item }.also { runCurrent() }

    private fun TestScope.pending(item: suspend () -> MediaItem?): DetailWatchlistStore {
        candidates = LibraryWatchlistCandidates { sources.value }
        return DetailWatchlistStore(item, candidates, sources, server, backgroundScope, reserved = true)
    }

    /** The accounts bound now are [bound], as the catalog sources rebind: the candidates are forgotten first. */
    private fun rebind(vararg bound: CatalogSource) {
        candidates.invalidate()
        sources.value = bound.toList()
    }

    /** The kept place of an item no source can hold. */
    private val none = DetailWatchlistUi(onWatchlist = null, label = T.explore.addToWatchlist, enabled = false)

    @Test
    fun noButtonForOtherKindsAndADisabledOneForAnItemNoSourceCanHold() = runTest {
        assertNull(store(mediaItem("e", MediaKind.EPISODE)).state.value)
        assertNull(store(mediaItem("a", MediaKind.ALBUM)).state.value)
        server.externalIds = { ExternalIds() }
        assertEquals(none, store().state.value)
        sources.value = emptyList()
        server.externalIds = { ExternalIds(imdb = "tt1") }
        assertEquals(none, store().state.value)
    }

    @Test
    fun aFailedLookupKeepsTheButtonAndAPressLooksTheItemUpAgain() = runTest {
        server.externalIds = { error("down") }
        val store = store()
        assertEquals(none.copy(enabled = true), store.state.value)
        server.externalIds = { ExternalIds(imdb = "tt1") }
        store.press()
        runCurrent()
        assertEquals(listOf("add tt1"), trakt.mutations)
    }

    @Test
    fun everySourceFailingToMatchTheItemKeepsTheButtonForARetry() = runTest {
        trakt.failResolve = IllegalStateException("down")
        val store = store()
        assertEquals(none.copy(enabled = true), store.state.value)
        trakt.failResolve = null
        store.press()
        runCurrent()
        assertEquals(listOf("add tt1"), trakt.mutations)
    }

    @Test
    fun aPressWhoseLookupFailsAgainSaysTheLookupFailed() = runTest {
        server.externalIds = { error("down") }
        val store = store()
        store.press()
        runCurrent()
        assertEquals(none.copy(enabled = true, message = T.explore.watchlistLookupFailed), store.state.value)
    }

    @Test
    fun theButtonLoadsTheWatchlistsAndFollowsTheirChanges() = runTest {
        trakt.members = null
        val store = store(mediaItem("s", MediaKind.SHOW))
        assertEquals(1, trakt.loads)
        assertEquals(DetailWatchlistUi(onWatchlist = null, label = T.explore.addToWatchlist, enabled = true), store.state.value)
        trakt.members = mutableSetOf("tt1")
        trakt.changed()
        runCurrent()
        assertEquals(DetailWatchlistUi(onWatchlist = true, label = T.explore.removeFromWatchlist, enabled = true), store.state.value)
    }

    @Test
    fun aPressWhileTheWatchlistsLoadIsAppliedOnceTheyHave() = runTest {
        trakt.members = null
        val loading = CompletableDeferred<Unit>()
        trakt.loading = loading
        trakt.onLoad = mutableSetOf()
        val store = store()
        store.press()
        assertEquals(
            DetailWatchlistUi(onWatchlist = true, label = T.explore.removeFromWatchlist, enabled = true, busy = true),
            store.state.value,
            "the press shows at once",
        )
        runCurrent()
        assertEquals(emptyList(), trakt.mutations)
        loading.complete(Unit)
        runCurrent()
        assertEquals(listOf("add tt1"), trakt.mutations)
        assertEquals(DetailWatchlistUi(onWatchlist = true, label = T.explore.removeFromWatchlist, enabled = true), store.state.value)
    }

    @Test
    fun aPressJustBeforeLeavingTheScreenStillReachesTheWatchlist() = runTest {
        trakt.members = null
        val loading = CompletableDeferred<Unit>()
        trakt.loading = loading
        trakt.onLoad = mutableSetOf()
        val store = store()
        store.press()
        runCurrent()
        store.release()
        loading.complete(Unit)
        runCurrent()
        assertEquals(listOf("add tt1"), trakt.mutations)
    }

    @Test
    fun aPressDuringAChangeDoesNothing() = runTest {
        val store = store()
        val held = CompletableDeferred<Unit>()
        trakt.holding = held
        store.press()
        runCurrent()
        store.press()
        assertEquals(true, store.state.value?.onWatchlist, "the running change's state")
        runCurrent()
        trakt.holding = null
        held.complete(Unit)
        runCurrent()
        assertEquals(listOf("add tt1"), trakt.mutations)
        assertEquals(DetailWatchlistUi(onWatchlist = true, label = T.explore.removeFromWatchlist, enabled = true), store.state.value)
    }

    @Test
    fun aPressBeforeTheItemIsKnownIsAppliedOnceItIs() = runTest {
        val item = CompletableDeferred<MediaItem?>()
        val store = pending { item.await() }
        runCurrent()
        assertNull(store.state.value)
        store.press()
        assertEquals(DetailWatchlistUi(onWatchlist = null, label = T.explore.addToWatchlist, enabled = true, busy = true), store.state.value)
        item.complete(movie)
        runCurrent()
        assertEquals(listOf("add tt1"), trakt.mutations)
        assertEquals(DetailWatchlistUi(onWatchlist = true, label = T.explore.removeFromWatchlist, enabled = true), store.state.value)
    }

    @Test
    fun aPressBeforeTheItemIsKnownSaysSoWhenNoWatchlistCanHoldIt() = runTest {
        server.externalIds = { ExternalIds() }
        val item = CompletableDeferred<MediaItem?>()
        val store = pending { item.await() }
        runCurrent()
        store.press()
        item.complete(movie)
        runCurrent()
        assertEquals(none.copy(message = T.explore.watchlistNoMatch), store.state.value)
    }

    @Test
    fun oneCandidateTogglesOnPress() = runTest {
        val store = store()
        assertEquals(false, store.state.value?.onWatchlist)
        store.press()
        runCurrent()
        assertEquals(listOf("add tt1"), trakt.mutations)
        assertEquals(true, store.state.value?.onWatchlist)
        store.press()
        runCurrent()
        assertEquals(listOf("add tt1", "remove tt1"), trakt.mutations)
        assertEquals(false, store.state.value?.onWatchlist)
    }

    @Test
    fun severalCandidatesOpenTheChooserAndTogglePerSource() = runTest {
        val mdblist = WatchlistSource(CatalogSourceId.MDBLIST, mutableSetOf("tt1"))
        sources.value = listOf(trakt, mdblist)
        val store = store()
        assertEquals(true, store.state.value?.onWatchlist, "on any source's watchlist")
        store.press()
        assertEquals(
            listOf(
                WatchlistSourceOption(CatalogSourceId.TRAKT, "Trakt", member = false, action = T.explore.addToWatchlist),
                WatchlistSourceOption(CatalogSourceId.MDBLIST, "MDBList", member = true, action = T.explore.removeFromWatchlist),
            ),
            store.state.value?.chooser,
        )
        store.choose(null)
        runCurrent()
        assertNull(store.state.value?.chooser)
        assertEquals(emptyList(), trakt.mutations + mdblist.mutations)
        store.press()
        store.choose(1)
        runCurrent()
        assertNull(store.state.value?.chooser)
        assertEquals(listOf("remove tt1"), mdblist.mutations)
        assertEquals(false, store.state.value?.onWatchlist)
    }

    @Test
    fun severalCandidatesListTheirSourcesAheadAndToggleOneByIndex() = runTest {
        val mdblist = WatchlistSource(CatalogSourceId.MDBLIST, mutableSetOf("tt1"))
        sources.value = listOf(trakt, mdblist)
        val store = store()
        assertEquals(
            listOf(
                WatchlistSourceOption(CatalogSourceId.TRAKT, "Trakt", member = false, action = T.explore.addToWatchlist),
                WatchlistSourceOption(CatalogSourceId.MDBLIST, "MDBList", member = true, action = T.explore.removeFromWatchlist),
            ),
            store.state.value?.sources,
        )
        store.toggleSource(0)
        runCurrent()
        assertEquals(listOf("add tt1"), trakt.mutations)
        assertEquals(emptyList(), mdblist.mutations)
        assertEquals(true, store.state.value?.sources?.first()?.member, "Trakt's option follows its change")
        assertNull(store.state.value?.chooser, "no chooser opens")
    }

    @Test
    fun aFailedChangeLeavesAMessageOnce() = runTest {
        val store = store()
        trakt.failMutation = IllegalStateException("503")
        store.press()
        runCurrent()
        assertEquals(T.explore.watchlistUpdateFailed, store.state.value?.message)
        store.messageShown()
        assertNull(store.state.value?.message)
        trakt.failMutation = null
        store.press()
        runCurrent()
        assertEquals(listOf("add tt1"), trakt.mutations, "the failed change no longer blocks the next")
    }

    @Test
    fun theButtonFollowsAReplacedOrDisconnectedAccount() = runTest {
        val store = store()
        assertEquals(false, store.state.value?.onWatchlist)
        val replaced = WatchlistSource(CatalogSourceId.TRAKT, mutableSetOf("tt1"))
        rebind(replaced)
        runCurrent()
        assertEquals(true, store.state.value?.onWatchlist, "the new account's watchlist")
        store.press()
        runCurrent()
        assertEquals(listOf("remove tt1"), replaced.mutations)
        assertEquals(emptyList(), trakt.mutations)
        rebind()
        runCurrent()
        assertEquals(none, store.state.value)
    }

    @Test
    fun aPressStaysWithTheAccountItWasMadeOn() = runTest {
        val store = store()
        val held = CompletableDeferred<Unit>()
        trakt.holding = held
        store.press()
        runCurrent()
        assertEquals(listOf("add tt1"), trakt.mutations)
        val replaced = WatchlistSource(CatalogSourceId.TRAKT)
        rebind(replaced)
        runCurrent()
        assertEquals(false, store.state.value?.onWatchlist, "the new account's own")
        held.complete(Unit)
        runCurrent()
        assertEquals(emptyList(), replaced.mutations)
        assertEquals(false, store.state.value?.onWatchlist)
    }

    @Test
    fun aPressOnTheNewAccountWaitsForNoneOnTheReplacedOne() = runTest {
        val store = store()
        val held = CompletableDeferred<Unit>()
        trakt.holding = held
        store.press()
        runCurrent()
        val replaced = WatchlistSource(CatalogSourceId.TRAKT)
        rebind(replaced)
        runCurrent()
        store.press()
        runCurrent()
        assertEquals(listOf("add tt1"), replaced.mutations)
        held.complete(Unit)
        runCurrent()
        assertEquals(listOf("add tt1"), trakt.mutations)
        assertEquals(listOf("add tt1"), replaced.mutations)
        assertEquals(true, store.state.value?.onWatchlist)
    }
}
