package com.edde746.plezy.playback.session

import com.edde746.plezy.input.VideoClickAction
import com.edde746.plezy.log.Log
import com.edde746.plezy.model.MediaFileInfo
import com.edde746.plezy.playback.PlaybackFailure
import com.edde746.plezy.playback.withoutSecrets
import com.edde746.plezy.servers.childScope
import dev.edde746.mpv.engine.EngineState
import dev.edde746.mpv.engine.LoadRequest
import dev.edde746.mpv.engine.PlaybackOptions
import dev.edde746.mpv.engine.PlayerEngine
import dev.edde746.mpv.engine.PlayerEngineListener
import dev.edde746.mpv.engine.SubtitleStyle
import io.ktor.http.URLDecodeException
import io.ktor.http.decodeURLPart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Plays one URL with no server behind it: the app's `--url` launch, which the harness's device runs use. The title is
 * the URL's file name; it plays from its start with this device's decoding and cache options ([playbackOptions], read
 * as the file loads) and subtitle style, a click on the video showing and hiding the controls (the setting's default);
 * nothing is reported or remembered. An engine error is the failure, and [retry] loads the URL again at the last
 * position. Starts playing as it is made; it opens paused after a pause asked for meanwhile, or while
 * [playbackAllowed] says video may not play (a car's driving restrictions).
 */
class UrlPlaybackSession(
    private val output: PlayerEngine,
    private val url: String,
    private val playbackOptions: suspend () -> PlaybackOptions,
    subtitleStyle: Flow<SubtitleStyle>,
    parentScope: CoroutineScope,
    private val playbackAllowed: () -> Boolean = { true },
) : PlayerSession {
    private val scope = parentScope.childScope()
    private val mutableEngineState = MutableStateFlow(EngineState())
    override val engineState: StateFlow<EngineState> = mutableEngineState.asStateFlow()
    private val mutableInfo = MutableStateFlow(SessionInfo(title = fileName(url), videoClick = VideoClickAction.CONTROLS))
    override val info: StateFlow<SessionInfo> = mutableInfo.asStateFlow()
    private val states = Channel<EngineState>(Channel.UNLIMITED)

    /** The load whose reports count; 0 until a file loads. */
    private var loadId = 0L
    private var position = 0.0
    private var closed = false

    /** The engine as the player commands it: a pause or play while the file opens is how it opens. */
    val engine: PlayerEngine = object : PlayerEngine by output {
        override fun setPaused(paused: Boolean) {
            mutableInfo.value = mutableInfo.value.copy(opensPaused = paused)
            output.setPaused(paused)
        }
    }

    init {
        output.setListener(object : PlayerEngineListener {
            override fun onState(state: EngineState) {
                states.trySend(state)
            }
        })
        scope.launch {
            for (state in states) {
                mutableEngineState.value = state
                follow(state)
            }
        }
        scope.launch { subtitleStyle.distinctUntilChanged().collect(output::setSubtitleStyle) }
        load(0.0)
    }

    private fun load(startAt: Double) {
        loadId = 0
        // Video not allowed as it opens (a car that forbids it or hasn't answered) stays paused once it is.
        mutableInfo.value = mutableInfo.value.copy(opensPaused = !playbackAllowed(), failure = null)
        scope.launch {
            val options = playbackOptions()
            if (closed) return@launch
            loadId = output.load(LoadRequest(url = url, options = options, title = mutableInfo.value.title, startSeconds = startAt))
            output.setPaused(mutableInfo.value.opensPaused || !playbackAllowed())
        }
    }

    private fun follow(state: EngineState) {
        if (state.loadId != loadId || closed) return
        val error = state.error
        if (error != null) {
            if (mutableInfo.value.failure == null) {
                val shown = error.withoutSecrets()
                Log.w(TAG) { "engine error (${shown.kind}, HTTP ${shown.httpStatus}): ${shown.message}" }
                mutableInfo.value = mutableInfo.value.copy(failure = PlaybackFailure.Engine(shown))
            }
            return
        }
        if (state.loaded && state.positionSeconds.isFinite()) position = state.positionSeconds
    }

    override fun retry() {
        if (closed || mutableInfo.value.failure == null) return
        load(position)
    }

    override fun opensPlaying(): Boolean {
        val state = mutableEngineState.value
        val info = mutableInfo.value
        return !closed && !info.opensPaused && info.failure == null && (state.loadId != loadId || !state.loaded)
    }

    override fun close() {
        if (closed) return
        closed = true
        output.setListener(null)
        states.close()
        scope.cancel()
        output.release()
    }

    /** Nothing comes before a URL's video: previous restarts it. */
    override fun playPreviousEpisode() = output.seek(0.0, exact = false)

    override fun simulateHttpError(status: Int) {
        if (closed || mutableInfo.value.failure != null) return
        mutableInfo.value = mutableInfo.value.copy(failure = PlaybackFailure.Engine(SimulatedHttpError.of(status)))
    }

    override suspend fun searchSubtitles(language: String, title: String?): List<SubtitleSearchHit> =
        error("a URL has no server to search subtitles on")

    override suspend fun downloadSubtitle(key: String): SubtitleDownloadOutcome = error("a URL has no server to download subtitles from")

    override suspend fun loadFileInfo(): MediaFileInfo? = null

    internal companion object {
        private const val TAG = "url-session"

        /** The URL's last path segment, percent-decoded (as it is when malformed); the whole URL when it has none. */
        fun fileName(url: String): String {
            val name = url.substringBefore('#').substringBefore('?').trimEnd('/').substringAfterLast('/')
            val decoded = try {
                name.decodeURLPart()
            } catch (e: URLDecodeException) {
                Log.d(TAG) { "the file name isn't percent-encoded right (${e.message}); shown as it is" }
                name
            }
            return decoded.ifBlank { url }
        }
    }
}
