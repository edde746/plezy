package com.edde746.plezy.desktop

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import com.edde746.plezy.log.Log
import com.edde746.plezy.presentation.player.MediaCommand
import com.edde746.plezy.presentation.player.MediaCommandHandler
import com.edde746.plezy.presentation.player.MediaControlsHost
import com.edde746.plezy.presentation.player.NowPlaying
import com.edde746.plezy.presentation.player.NowPlayingKind
import com.edde746.plezy.presentation.player.NowPlayingStatus
import com.edde746.plezy.settings.AppSettings
import dev.edde746.desktop.ArtworkLoader
import dev.edde746.desktop.DesktopLog
import dev.edde746.desktop.MediaKind
import dev.edde746.desktop.MediaSession
import dev.edde746.desktop.MediaState
import dev.edde746.desktop.PlaybackStatus
import dev.edde746.desktop.windows.WindowsDisplayChanges
import io.ktor.client.HttpClient
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.isSuccess
import io.ktor.utils.io.readRemaining
import kotlinx.io.readByteArray
import dev.edde746.desktop.MediaCommand as KitCommand

/*
 * Plezy's side of kmp-kit's desktop-platform: its log, the artwork its media controls show, and its media controls'
 * model.
 */

/** desktop-platform's log, written to Plezy's [Log] (and so its log buffer and uploads). */
internal val desktopLog = DesktopLog { level, tag, message, error ->
    val plezyLevel = when (level) {
        DesktopLog.Level.DEBUG -> Log.Level.DEBUG
        DesktopLog.Level.INFO -> Log.Level.INFO
        DesktopLog.Level.WARN -> Log.Level.WARN
        DesktopLog.Level.ERROR -> Log.Level.ERROR
    }
    Log.log(plezyLevel, tag, error) { message }
}

/**
 * Windows' display and power changes ([WindowsDisplayChanges]) to [onResume] and [onChange] on its own thread, until
 * closed; null, logged, where its window couldn't be made (nothing is told then).
 */
internal fun windowsDisplayChanges(onResume: () -> Unit = {}, onChange: () -> Unit = {}): WindowsDisplayChanges? = try {
    WindowsDisplayChanges(onResume, onChange, desktopLog)
} catch (e: Exception) {
    Log.w("DisplayChanges", e) { "Windows' display changes can't be followed" }
    null
}

/**
 * The media controls' artwork through the app's HTTP client (a server's image URL carries its token in the query): the
 * body when the answer succeeds and is at most [maxBytes], else null.
 */
internal fun artworkLoader(http: HttpClient) = ArtworkLoader { url, maxBytes -> fetchArtwork(http, url, maxBytes) }

internal suspend fun fetchArtwork(http: HttpClient, url: String, maxBytes: Int): ByteArray? =
    http.prepareGet(url).execute { response ->
        if (!response.status.isSuccess()) {
            Log.w(ARTWORK_TAG) { "artwork didn't load: HTTP ${response.status.value}" }
            return@execute null
        }
        val body = response.bodyAsChannel().readRemaining(maxBytes + 1L).readByteArray()
        if (body.size > maxBytes) Log.w(ARTWORK_TAG) { "artwork over $maxBytes bytes: dropped" }
        body.takeIf { it.isNotEmpty() && it.size <= maxBytes }
    }

private const val ARTWORK_TAG = "MediaControls"

/**
 * The OS's media controls (SMTC on Windows, MPRIS on Linux) as the shared player's [MediaControlsHost]: each
 * [NowPlaying] shows as a [MediaState], and each command the OS sends goes to [onCommand] (a test launch's record), then
 * to the playback's handler.
 *
 * Where the OS sends the play/pause key to its controls even with the window in front ([getsMediaKeys]: Windows, whose
 * controls make it Play or Pause), one press arrives twice, as the window's key and as the controls' command: acting on
 * both toggled back whenever the window's pause reached the controls before Windows chose Play or Pause. Whichever acts
 * first keeps the press, and the other within [SAME_PRESS_NANOS] is dropped ([leavesKey] for the window's): the key
 * still works where the controls never get it (they failed to start, or another app's session has the keys), and where
 * nothing in the window takes it ([unhandled]: music on a browse page) the controls act alone. The window's keys and the
 * controls' commands both come on the UI thread, so a key goes through the window whole before a command is read.
 */
internal class DesktopMediaControls(
    private val session: MediaSession,
    private val getsMediaKeys: Boolean,
    private val now: () -> Long = System::nanoTime,
    private val onCommand: (MediaCommand) -> Unit = {},
) : MediaControlsHost, AutoCloseable {
    /** When the window last acted on its play/pause key, and the controls on a play or pause ([now]); null for never. */
    private var windowPress: Long? = null
    private var controlsPress: Long? = null

    override fun show(nowPlaying: NowPlaying, commands: MediaCommandHandler) =
        session.show(nowPlaying.toMediaState()) { command ->
            val plezy = command.toPlezy()
            if (plezy == MediaCommand.Play || plezy == MediaCommand.Pause) {
                if (getsMediaKeys && recent(windowPress)) return@show
                controlsPress = now()
            }
            onCommand(plezy)
            commands.perform(plezy)
        }

    override fun hide() {
        windowPress = null
        controlsPress = null
        session.hide()
    }

    /**
     * The window's [event] before anything in it sees it: true (left alone) for a play/pause press the controls already
     * acted on; else such a press counts as the window's, until [unhandled] says nothing in it took the press.
     */
    fun leavesKey(event: KeyEvent): Boolean {
        if (!playPausePress(event)) return false
        if (recent(controlsPress)) return true
        windowPress = now()
        return false
    }

    /** [event] went through the window and nothing took it. */
    fun unhandled(event: KeyEvent) {
        if (playPausePress(event)) windowPress = null
    }

    private fun playPausePress(event: KeyEvent) = getsMediaKeys && event.key == Key.MediaPlayPause && event.type == KeyEventType.KeyDown

    private fun recent(time: Long?) = time != null && now() - time < SAME_PRESS_NANOS

    override fun close() = session.close()

    private companion object {
        /** The window's key and the controls' command of one press came 1 to 26 ms apart on Windows 11. */
        const val SAME_PRESS_NANOS = 250_000_000L
    }
}

internal fun NowPlaying.toMediaState() = MediaState(
    title = title,
    subtitle = subtitle,
    artworkUrl = artworkUrl,
    durationSeconds = durationSeconds,
    positionSeconds = positionSeconds,
    rate = rate,
    status = when (status) {
        NowPlayingStatus.BUFFERING -> PlaybackStatus.BUFFERING
        NowPlayingStatus.PLAYING -> PlaybackStatus.PLAYING
        NowPlayingStatus.PAUSED -> PlaybackStatus.PAUSED
        NowPlayingStatus.STOPPED -> PlaybackStatus.STOPPED
    },
    canPlayPause = canPlayPause,
    canSeek = canSeek,
    canSkipNext = canSkipNext,
    canSkipPrevious = canSkipPrevious,
    speedRange = AppSettings.PLAYBACK_SPEED_RANGE.takeIf { canSetSpeed },
    kind = when (kind) {
        NowPlayingKind.VIDEO -> MediaKind.VIDEO
        NowPlayingKind.MUSIC -> MediaKind.MUSIC
    },
    album = album,
    trackKey = item?.globalKey,
)

private fun KitCommand.toPlezy(): MediaCommand = when (this) {
    KitCommand.Play -> MediaCommand.Play
    KitCommand.Pause -> MediaCommand.Pause
    KitCommand.TogglePause -> MediaCommand.TogglePause
    is KitCommand.SeekTo -> MediaCommand.SeekTo(seconds)
    is KitCommand.SeekBy -> MediaCommand.SeekBy(seconds)
    is KitCommand.SetSpeed -> MediaCommand.SetSpeed(speed)
    KitCommand.Next -> MediaCommand.Next
    KitCommand.Previous -> MediaCommand.Previous
    KitCommand.Stop -> MediaCommand.Stop
}
