package com.edde746.plezy.desktop

import androidx.compose.ui.input.key.Key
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
 * to the playback's handler. Where the OS sends the media keys to its controls even with the window in front
 * ([getsMediaKeys]: Windows), the window leaves those keys to them while a playback shows ([leavesKey]): a press acting
 * both ways toggled twice whenever the window's pause reached the controls before Windows chose Play or Pause.
 */
internal class DesktopMediaControls(
    private val session: MediaSession,
    private val getsMediaKeys: Boolean,
    private val onCommand: (MediaCommand) -> Unit = {},
) : MediaControlsHost, AutoCloseable {
    @Volatile private var showing = false

    override fun show(nowPlaying: NowPlaying, commands: MediaCommandHandler) {
        showing = true
        session.show(nowPlaying.toMediaState()) { command ->
            val plezy = command.toPlezy()
            onCommand(plezy)
            commands.perform(plezy)
        }
    }

    override fun hide() {
        showing = false
        session.hide()
    }

    /** Whether the window leaves [key] to the OS's controls, which get it too. */
    fun leavesKey(key: Key): Boolean = getsMediaKeys && showing && key in MEDIA_KEYS

    override fun close() = session.close()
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

/** The keys SMTC gets as its buttons: play/pause, play, pause, stop, next and previous. */
private val MEDIA_KEYS = setOf(Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause, Key.MediaStop, Key.MediaNext, Key.MediaPrevious)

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
