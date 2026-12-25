package com.edde746.plezy.presentation.music

import com.edde746.plezy.backend.PlaybackException
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.music.MusicPendingPlay
import com.edde746.plezy.music.MusicPlaybackStatus
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.strings.T
import dev.edde746.mpv.engine.AudioPlayerInitializationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class MiniPlayerStoreTest {
    private val dawn = musicTrack("dawn", title = "Dawn", artist = "Test Artist")

    private fun test(tv: Boolean = false, block: suspend TestScope.(MusicHarness, MiniPlayerStore) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        val harness = MusicHarness(backgroundScope, tv = tv)
        val store = harness.screens.miniPlayer()
        try {
            block(harness, store)
        } finally {
            store.close()
        }
    }

    @Test
    fun appearsWhenTheSessionHasATrack() = test { h, store ->
        assertFalse(store.state.value.visible)
        assertNull(store.state.value.track)

        h.playback.playing(dawn)
        val state = store.state.value
        assertTrue(state.visible)
        assertEquals("Dawn", state.track?.title)
        assertEquals("Test Artist", state.track?.artist)
        assertTrue(state.isPlaying)
    }

    @Test
    fun aPlaybackFailureIsNamedWithNowPlayingClosed() = test { h, _ ->
        h.playback.playing(dawn)
        h.playback.errors.emit(AudioPlayerInitializationException("mpv_create failed"))
        h.playback.errors.emit(PlaybackException("No audio URL"))
        assertEquals(
            listOf(MusicMessage(T.messages.playbackFailed, error = true), MusicMessage(T.messages.errorLoading("No audio URL"), error = true)),
            h.messages,
        )
    }

    @Test
    fun aSessionParkedByAFailureStaysOnTheCardSayingTheTrackFailed() = test { h, store ->
        h.playback.playing(dawn)
        h.playback.state.value = h.playback.state.value.copy(status = MusicPlaybackStatus.ERROR)
        val state = store.state.value
        assertTrue(state.visible)
        assertTrue(state.failed)
        assertFalse(state.isPlaying)
        assertFalse(state.loading)
        assertEquals("Dawn", state.track?.title)
        assertEquals(T.music.trackFailed, state.track?.artist)

        h.playback.playing(dawn)
        assertFalse(store.state.value.failed)
        assertEquals("Test Artist", store.state.value.track?.artist)
    }

    @Test
    fun aPendingPlayShowsAtOnceAsLoadingAndADismissDropsIt() = test { h, store ->
        h.playback.beginPlayIntent(MusicPendingPlay("Test Artist"))
        val state = store.state.value
        assertTrue(state.visible)
        assertTrue(state.loading)
        assertEquals("Test Artist", state.track?.title)
        assertEquals(T.common.loading, state.track?.artist)

        store.dismiss()
        assertFalse(store.state.value.visible)
        assertEquals(listOf("stop"), h.playback.calls)
    }

    @Test
    fun aPendingPlayOverASessionKeepsItsTrackAndSpins() = test { h, store ->
        h.playback.playing(dawn)
        val intent = h.playback.beginPlayIntent(MusicPendingPlay("Mix"))
        assertEquals("Dawn", store.state.value.track?.title)
        assertTrue(store.state.value.loading)

        h.playback.endPlayIntent(intent)
        assertFalse(store.state.value.loading)
        assertTrue(store.state.value.visible)
    }

    @Test
    fun staysHiddenWhileNowPlayingOrThePlayerIsOnTop() = test { h, store ->
        h.playback.playing(dawn)
        h.navigator.navigate(Route.NowPlaying)
        assertFalse(store.state.value.visible)

        // A screen opened over Now Playing brings it back.
        h.navigator.navigate(Route.MusicArtist(SERVER, "artist"))
        assertTrue(store.state.value.visible)

        h.navigator.navigate(Route.Player)
        assertFalse(store.state.value.visible)
    }

    @Test
    fun staysHiddenWhileASheetIsOpen() = test { h, store ->
        h.playback.playing(dawn)
        h.navigator.navigate(Route.MusicArtist(SERVER, "artist"))
        h.navigator.navigate(Route.SeerrRequest(1, MediaKind.MOVIE, "Film"))
        assertFalse(store.state.value.visible)

        h.navigator.back()
        assertTrue(store.state.value.visible)
    }

    @Test
    fun neverShowsOnTvWhereTheRailNamesNowPlaying() = test(tv = true) { h, store ->
        h.playback.playing(dawn)
        assertFalse(store.state.value.visible)
        assertTrue(store.state.value.railItem)

        h.offline.value = true
        assertFalse(store.state.value.railItem)
    }

    @Test
    fun theRailItemIsTvOnly() = test { h, store ->
        h.playback.playing(dawn)
        assertFalse(store.state.value.railItem)
    }

    @Test
    fun dismissingHidesAtOnceAndStopsTheSession() = test { h, store ->
        h.playback.playing(dawn)
        store.dismiss()
        assertFalse(store.state.value.visible)
        assertEquals(listOf("stop"), h.playback.calls)

        // The next session shows the card again.
        h.playback.playing(dawn)
        assertTrue(store.state.value.visible)
    }

    @Test
    fun progressResetsTheMomentTheTrackChanges() = test { h, store ->
        h.playback.playing(dawn)
        h.playback.position.value = 90.seconds
        assertEquals(0.5f, store.progress.value)

        h.playback.state.value = h.playback.state.value.copy(currentTrack = musicTrack("next"))
        assertEquals(0f, store.progress.value)
    }

    @Test
    fun aSessionThatComesBackShowsWhereItsPlayheadStands() = test { h, store ->
        // A profile switched away and back: the session ends, then comes back parked at the playhead it left.
        h.playback.playing(dawn)
        h.playback.position.value = 45.seconds
        val playing = h.playback.state.value
        h.playback.state.value = playing.copy(currentTrack = null, status = MusicPlaybackStatus.IDLE)
        assertEquals(0f, store.progress.value)

        h.playback.state.value = playing.copy(status = MusicPlaybackStatus.PAUSED)
        assertEquals(0.25f, store.progress.value)
    }

    @Test
    fun theCardTapOpensNowPlaying() = test { h, store ->
        h.playback.playing(dawn)
        store.open()
        store.open()
        assertEquals(listOf(Route.Home, Route.NowPlaying), h.navigator.backStack.value)
    }

    @Test
    fun transportButtonsDriveTheSession() = test { h, store ->
        h.playback.playing(dawn)
        store.previous()
        store.togglePlayPause()
        store.next()
        assertEquals(listOf("previous", "toggle", "next"), h.playback.calls)
        assertEquals(listOf<Route>(Route.Home), h.navigator.backStack.value)
    }

    @Test
    fun previousAndNextAreEnabledOnlyWithAnEntryThatWay() = test { h, store ->
        h.playback.playing(dawn)
        assertFalse(store.state.value.canGoPrevious)
        assertFalse(store.state.value.canGoNext)

        h.playback.state.value = h.playback.state.value.copy(canGoPrevious = true, canGoNext = true)
        assertTrue(store.state.value.canGoPrevious)
        assertTrue(store.state.value.canGoNext)
    }

    @Test
    fun aDurationlessTrackShowsNoProgress() = test { h, store ->
        h.playback.playing(dawn)
        h.playback.state.value = h.playback.state.value.copy(duration = null)
        h.playback.position.value = 1.minutes
        assertEquals(0f, store.progress.value)
    }
}
