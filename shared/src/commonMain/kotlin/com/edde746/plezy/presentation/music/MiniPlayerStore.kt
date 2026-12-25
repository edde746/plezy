package com.edde746.plezy.presentation.music

import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.music.MusicPendingPlay
import com.edde746.plezy.music.MusicPlaybackStatus
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.presentation.navigation.RoutePresentation
import com.edde746.plezy.presentation.navigation.cover
import com.edde746.plezy.servers.childScope
import com.edde746.plezy.strings.T
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.time.Duration

/**
 * The docked mini-player and, on TV, the rail's Now Playing item.
 *
 * @param track the session's track, or while nothing plays a pending play's ([MusicPendingPlay.toTrackUi]); null
 *   when neither.
 * @param loading Play/Pause spins: a picked play loads its tracks, or the track opens.
 * @param failed the session parked on a track that failed to play ([MusicPlaybackStatus.ERROR]): the track's artist
 *   line says so ([T.music.trackFailed]), and Play/Pause is Retry, which opens the track again.
 * @param visible the bar shows: a track or a pending play, not a TV, not dismissed, and neither Now Playing nor the
 *   player on top nor a sheet open.
 * @param railItem the TV rail shows Now Playing (a TV, online, a track or a pending play).
 * @param canGoPrevious Previous is enabled ([MusicState.canGoPrevious]).
 * @param canGoNext Next is enabled: the queue has an entry after the current one ([MusicState.canGoNext]).
 */
data class MiniPlayerUiState(
    val track: MusicTrackUi? = null,
    val isPlaying: Boolean = false,
    val loading: Boolean = false,
    val failed: Boolean = false,
    val visible: Boolean = false,
    val railItem: Boolean = false,
    val canGoPrevious: Boolean = false,
    val canGoNext: Boolean = false,
)

/** A pending play as the mini-player and Now Playing show it while its tracks load: its title over "Loading…". */
internal fun MusicPendingPlay.toTrackUi(backend: MediaBackend?): MusicTrackUi = MusicTrackUi(
    globalKey = "pending:${item?.globalKey ?: title}",
    title = title,
    artist = T.common.loading,
    artwork = item?.let { backend.squareArtwork(it) },
    artistLinked = false,
)

/**
 * Hides the mini-player for [backStack]'s top: a sheet open, or Now Playing or the player as the top screen, or the
 * profile picker a return to the app asked for over it.
 * Returns (hidden by a sheet, hidden by the screen).
 */
internal fun miniPlayerSuppression(backStack: List<Route>): Pair<Boolean, Boolean> {
    val top = backStack.lastOrNull() ?: return false to false
    val sheet = backStack.size > 1 && top.presentation == RoutePresentation.SHEET
    val screen = if (sheet) backStack[backStack.size - 2] else top
    return sheet to (screen == Route.NowPlaying || screen == Route.Player || backStack.cover.isNotEmpty())
}

/**
 * The mini-player's store, one for the app: over every screen while the session has a track ([MiniPlayerUiState]).
 * A swipe away ([dismiss]) stops the session. [close] when the app goes.
 */
class MiniPlayerStore internal constructor(private val screens: MusicScreens, parentScope: CoroutineScope) {
    private val playback = screens.playback
    private val scope = parentScope.childScope()
    private val mutableState = MutableStateFlow(MiniPlayerUiState())
    private val mutableProgress = MutableStateFlow(0f)
    private val dismissedKey = MutableStateFlow<String?>(null)

    val state: StateFlow<MiniPlayerUiState> = mutableState.asStateFlow()

    /** The played fraction of the track, 0–1: the card's fill. Back to 0 as soon as the track changes. */
    val progress: StateFlow<Float> = mutableProgress.asStateFlow()

    private var track: MediaItem? = null

    /** What the card shows ([MiniPlayerUiState.track]): a dismissal hides it until it changes. */
    private var shownKey: String? = null

    /** The session's track: a long press opens its item menu. */
    val item: MediaItem? get() = track

    init {
        scope.launch {
            combine(playback.state, screens.backStack, screens.offline, dismissedKey) { music, backStack, offline, dismissedKey ->
                val current = music.currentTrack
                // Another track starts at 0; a session that comes back (a restore, a profile switched back) stands where
                // its playhead already is.
                if (current?.globalKey != track?.globalKey) mutableProgress.value = if (track == null) fraction(playback.position.value, music.duration) else 0f
                track = current
                val failed = music.pending == null && music.status == MusicPlaybackStatus.ERROR
                val shown = current?.toTrackUi(screens.backend(current.serverId))?.let { if (failed) it.copy(artist = T.music.trackFailed) else it }
                    ?: music.pending?.let { it.toTrackUi(screens.backend(it.item?.serverId)) }
                shownKey = shown?.globalKey
                // A dismissed card stays away for its track; the next session's track brings it back.
                if (shown == null && dismissedKey != null) this@MiniPlayerStore.dismissedKey.value = null
                val (sheet, screen) = miniPlayerSuppression(backStack)
                val session = shown != null && !screens.tv && !screen && shown.globalKey != dismissedKey
                MiniPlayerUiState(
                    track = shown,
                    isPlaying = music.status == MusicPlaybackStatus.PLAYING,
                    loading = music.pending != null || music.status == MusicPlaybackStatus.LOADING,
                    failed = failed,
                    visible = session && !sheet,
                    railItem = screens.tv && !offline && shown != null,
                    canGoPrevious = music.canGoPrevious,
                    canGoNext = music.canGoNext,
                )
            }.collect { mutableState.value = it }
        }
        scope.launch {
            playback.position.collect { position ->
                val music = playback.state.value
                if (music.currentTrack != null) mutableProgress.value = fraction(position, music.duration)
            }
        }
    }

    private fun fraction(position: Duration, duration: Duration?): Float =
        if (duration == null || duration <= Duration.ZERO) 0f else (position / duration).toFloat().coerceIn(0f, 1f)

    /** The card tapped: Now Playing opens. */
    fun open() = screens.openNowPlaying()

    /** Play/Pause, or Retry on a failed track ([MiniPlayerUiState.failed]). */
    fun togglePlayPause() {
        scope.launch { playback.togglePlayPause() }
    }

    fun next() {
        scope.launch { playback.next() }
    }

    fun previous() {
        scope.launch { playback.previous() }
    }

    /** Swiped away or closed: the card goes at once and the session stops, a pending play with it. */
    fun dismiss() {
        dismissedKey.value = shownKey ?: return
        scope.launch { playback.stop() }
    }

    fun close() = scope.cancel()
}
