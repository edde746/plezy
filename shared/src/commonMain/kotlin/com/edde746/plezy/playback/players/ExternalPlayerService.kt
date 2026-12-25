package com.edde746.plezy.playback.players

import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.backend.SubtitleSidecar
import com.edde746.plezy.data.settings.DeviceSetting
import com.edde746.plezy.data.settings.DeviceSettingsRepository
import com.edde746.plezy.log.Log
import com.edde746.plezy.log.UrlTokens
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.MediaPart
import com.edde746.plezy.model.MediaPartTimeline
import com.edde746.plezy.net.UriComponent
import com.edde746.plezy.settings.AppSettings
import com.edde746.plezy.settings.ExternalPlayerChoice
import com.edde746.plezy.strings.T
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds

/**
 * Where playback in an external player stopped, as the player reported it: Android's activity result, or an
 * x-callback-url return link on iPhone and iPad. [positionMs] and [durationMs] are on the handed-over file's clock (one
 * part of an item stacked across files), null when unknown. [completed]: the player says it played to the end.
 * [error]: it says playback failed; nothing should be reported then.
 */
@Serializable
data class ExternalPlaybackResult(
    val positionMs: Long?,
    val durationMs: Long?,
    val completed: Boolean = false,
    val error: Boolean = false,
)

/**
 * One launch's [result], with what it was launched for: the [item], the server ([backend]; null for a download played
 * without one), the source and, for an item stacked across files, the [partTimeline] that places the handed-over file
 * on the item; the profile it was launched as ([profileId]; null: none, or a launch persisted before profiles were).
 */
data class ExternalPlaybackEnded(
    val item: MediaItem,
    val backend: MediaBackend?,
    val mediaSourceId: String?,
    val partTimeline: MediaPartTimeline?,
    val result: ExternalPlaybackResult,
    val profileId: String?,
)

/**
 * The launch awaiting its player's result, as it is persisted ([DeviceSetting.PendingExternalPlayerLaunch]) so the result is
 * still reported when the app's process was killed while the player played: the launch's [id] (an x-callback
 * session's), the [playerId], the item ([itemId] on [serverId], its [backend] id, [kind] id and [durationMs]), the
 * [mediaSourceId], an item stacked across files' [parts] (their ids and durations) with the handed-over [currentPart],
 * when it was launched ([launchedAtMs], epoch milliseconds) and as which profile ([profileId]; null in a launch
 * persisted before profiles were: whichever is active), and once it came, the player's [result], kept until it is
 * recorded.
 */
@Serializable
data class PendingExternalLaunch(
    val id: String,
    val playerId: String,
    val itemId: String,
    val serverId: String?,
    val backend: String,
    val kind: String,
    val durationMs: Long?,
    val mediaSourceId: String?,
    val parts: List<PendingExternalPart> = emptyList(),
    val currentPart: Int = 0,
    val launchedAtMs: Long,
    val result: ExternalPlaybackResult? = null,
    val profileId: String? = null,
)

/** One file of a [PendingExternalLaunch]'s item stacked across files. */
@Serializable
data class PendingExternalPart(val id: String, val durationMs: Long)

/** A subtitle handed to an Android player: its URL or a local path, its [name], [enabled] the one to show. */
data class ExternalPlayerSubtitle(val uri: String, val name: String?, val enabled: Boolean) {
    override fun toString(): String = "ExternalPlayerSubtitle(uri=<redacted>, name=$name, enabled=$enabled)"
}

/**
 * What one launch hands the platform. On Android the intent hand-off: [url] (an http(s) URL, a `content://` URI, a
 * `file://` URL or a path), [title], [startPositionMs] (0: from the beginning), the [packages] to try in order (none:
 * the system resolves it) and the [subtitles]. Elsewhere the [attempts], tried in order until one starts.
 */
data class ExternalPlayerLaunch(
    val url: String,
    val title: String? = null,
    val startPositionMs: Long = 0,
    val packages: List<String> = emptyList(),
    val subtitles: List<ExternalPlayerSubtitle> = emptyList(),
    val attempts: List<ExternalPlayerAttempt> = emptyList(),
) {
    override fun toString(): String =
        "ExternalPlayerLaunch(url=<redacted>, title=$title, startPositionMs=$startPositionMs, packages=$packages, subtitles=${subtitles.size}, attempts=$attempts)"
}

enum class ExternalLaunchStatus {
    LAUNCHED,

    /** No app took it: the package isn't installed, no program or handler was found. */
    NOT_INSTALLED,

    /** It failed otherwise (a launch already waiting for its result, an error). */
    FAILED,
}

/** The platform's side of external players (`AppPlatform.externalPlayers`). */
interface ExternalPlayerLauncher {
    val platform: ExternalPlayerPlatform

    /** The host lookups detection makes ([KnownPlayers.detect]). */
    val probe: PlayerInstallProbe

    /**
     * Starts [launch]. A player that reports back (Android's activity result) calls [ended] once, later, from the main
     * thread. Never logs the URL.
     */
    suspend fun launch(launch: ExternalPlayerLaunch, ended: (ExternalPlaybackResult) -> Unit): ExternalLaunchStatus

    /**
     * Hands [handler] each result that comes back with no [launch] callback waiting, from the main thread: a launch an
     * earlier process made, which was killed while the player played (Android restores the activity's result).
     */
    fun onUnclaimedResult(handler: (ExternalPlaybackResult) -> Unit) {}
}

/** How [ExternalPlayerService.launch] went. */
sealed interface ExternalLaunchOutcome {
    data object Launched : ExternalLaunchOutcome

    /** Nothing was launched; [message] is the snackbar to show, null for none. */
    data class NotLaunched(val message: String?) : ExternalLaunchOutcome
}

/**
 * Plays items in the external player of `selected_external_player` ([AppSettings.selectedExternalPlayer]) through the
 * platform's [launcher], and hands where each launch's player stopped to [record]. One per running app.
 *
 * Off Android, players launched through x-callback-url ([KnownPlayers.launchesWithCallback]) get return links
 * `plezy://external-player/{success|cancel|error}/<session>`; the app hands every link it is opened with to
 * [handleCallbackUrl]. Only the latest launch can call back: a new launch replaces it, and each link is used once.
 *
 * Each launch that reports back is persisted ([PendingExternalLaunch]) until its result is recorded, the result kept
 * with it meanwhile: a process killed before recording it (while it waits for its server) leaves it to the next start
 * to record. A result that finds no launch in memory (the process was killed while the player played) is reported for
 * the persisted one, launched in the last [PENDING_LIFETIME], with the item fetched again from its server ([backends],
 * by the item's server id, which may wait for the server to come online; the persisted fields alone without one, a
 * download's).
 *
 * A result is reported as the profile active at its launch ([activeProfileId]): with another one active now, through
 * the server [backends] gives once that profile is active again.
 */
class ExternalPlayerService(
    private val launcher: ExternalPlayerLauncher,
    private val settings: DeviceSettingsRepository,
    private val scope: CoroutineScope,
    private val activeProfileId: () -> String?,
    private val backends: suspend (serverId: String, profileId: String?) -> MediaBackend?,
    private val record: suspend (ExternalPlaybackEnded) -> Unit,
    private val clock: Clock = Clock.System,
) {
    val platform: ExternalPlayerPlatform get() = launcher.platform

    private val detection = Mutex()
    private var detected: List<KnownPlayer>? = null
    private var callbackSession: CallbackSession? = null

    init {
        launcher.onUnclaimedResult { result -> scope.launch { reportPersisted(null, result) } }
        // A result an earlier process got but didn't get to record.
        scope.launch {
            val launch = settings.value(DeviceSetting.PendingExternalPlayerLaunch)
            val result = launch?.result ?: return@launch
            Log.i(TAG) { "recording launch ${launch.id}, whose result an earlier process got" }
            recordPersisted(launch, result)
        }
    }

    /**
     * The known players offered here and found installed ([KnownPlayers.detect]), detected once per process: a player
     * installed while the app runs appears after a restart.
     */
    suspend fun players(): List<KnownPlayer> = detection.withLock {
        detected ?: KnownPlayers.detect(launcher.platform, launcher.probe).also { detected = it }
    }

    /**
     * Plays [item] in the selected external player: a download's file [videoUrl] (with the [downloadedSubtitles] saved
     * beside it, handed to Android players, and for one file of several the [videoTimeline] placing it on the item), or
     * else the stream [backend] resolves for it. The player starts at the resume point, on the handed-over file's clock
     * for an item stacked across files. The launch is [profileId]'s, the profile active as the user asked for it.
     */
    suspend fun launch(
        item: MediaItem,
        backend: MediaBackend?,
        mediaIndex: Int = 0,
        mediaSourceId: String? = null,
        videoUrl: String? = null,
        downloadedSubtitles: List<SubtitleSidecar> = emptyList(),
        videoTimeline: MediaPartTimeline? = null,
        profileId: String? = activeProfileId(),
    ): ExternalLaunchOutcome {
        try {
            val resume = item.viewOffsetMs?.takeIf { it > 0 }?.milliseconds
            val url: String
            var subtitles: List<SubtitleSidecar> = emptyList()
            val partTimeline: MediaPartTimeline?
            if (videoUrl != null) {
                url = videoUrl
                subtitles = downloadedSubtitles
                partTimeline = videoTimeline
            } else if (backend != null) {
                val target = backend.resolveExternalPlayback(item, mediaIndex, mediaSourceId, resume)
                if (target == null || target.url.isEmpty()) return ExternalLaunchOutcome.NotLaunched(T.messages.fileInfoNotAvailable)
                url = target.url
                subtitles = target.subtitles
                partTimeline = target.partTimeline
            } else {
                Log.e(TAG) { "launching an external player needs a download's file or a server" }
                return ExternalLaunchOutcome.NotLaunched(null)
            }
            val start = startPosition(resume, partTimeline)

            val choice = settings.value(AppSettings.selectedExternalPlayer)
            // Nothing to hand off to: the system default on Apple TV, where it stays the stored default.
            if (!KnownPlayers.isAvailable(choice, platform)) return ExternalLaunchOutcome.NotLaunched(T.externalPlayer.launchFailed)
            val name = if (choice.isCustom) choice.name else KnownPlayers.findById(choice.id)?.name ?: choice.name

            if (platform == ExternalPlayerPlatform.ANDROID) {
                val launch = ExternalPlayerLaunch(
                    url = url,
                    title = item.title?.trim()?.takeIf { it.isNotEmpty() },
                    startPositionMs = start?.inWholeMilliseconds ?: 0,
                    packages = if (choice.id == KnownPlayers.SYSTEM_DEFAULT_ID) emptyList() else KnownPlayers.androidPackageCandidates(choice),
                    subtitles = subtitles.mapNotNull(::subtitleArgument),
                )
                val id = launchId()
                persist(id, choice.id, item, mediaSourceId, partTimeline, profileId)
                val status = launcher.launch(launch) { result -> report(id, ExternalPlaybackEnded(item, backend, mediaSourceId, partTimeline, result, profileId)) }
                if (status != ExternalLaunchStatus.LAUNCHED) forget(id)
                return when (status) {
                    ExternalLaunchStatus.LAUNCHED -> ExternalLaunchOutcome.Launched
                    ExternalLaunchStatus.NOT_INSTALLED -> ExternalLaunchOutcome.NotLaunched(T.externalPlayer.appNotInstalled(name))
                    ExternalLaunchStatus.FAILED -> ExternalLaunchOutcome.NotLaunched(T.externalPlayer.launchFailed)
                }
            }

            val status = if (!choice.isCustom && KnownPlayers.launchesWithCallback(choice.id, platform)) {
                val session = beginCallbackSession(choice.id, item, backend, mediaSourceId, partTimeline, profileId)
                persist(session, choice.id, item, mediaSourceId, partTimeline, profileId)
                val options = ExternalPlayerLaunchOptions(
                    startPositionMs = start?.inWholeMilliseconds,
                    returnLinks = returnLinks(session),
                    filename = playerFilename(item, url),
                )
                val playUri = KnownPlayers.callbackPlayUri(choice.id, url, options)!!
                callbackLog { "launching ${choice.id} for ${item.id} (session $session, start $start, durationMs ${item.durationMs}): ${redactTokens(url)}" }
                callbackLog { "player url: ${redactTokens(playUri)}" }
                val attempts = KnownPlayers.attempts(choice, platform, url, launcher.probe.environment, callbackUrl = playUri)
                launcher.launch(ExternalPlayerLaunch(url, attempts = attempts)) {}.also { status ->
                    callbackLog { "launch returned $status" }
                    if (status != ExternalLaunchStatus.LAUNCHED) {
                        if (callbackSession?.id == session) callbackSession = null
                        forget(session)
                    }
                }
            } else {
                launcher.launch(ExternalPlayerLaunch(url, attempts = KnownPlayers.attempts(choice, platform, url, launcher.probe.environment))) {}
            }
            return if (status == ExternalLaunchStatus.LAUNCHED) {
                ExternalLaunchOutcome.Launched
            } else {
                ExternalLaunchOutcome.NotLaunched(T.externalPlayer.appNotInstalled(name))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, e) { "launching the external player failed" }
            return ExternalLaunchOutcome.NotLaunched(T.externalPlayer.launchFailed)
        }
    }

    /** Begins the callback session of a launch of [playerId]: its id, base 36 microseconds since the epoch. */
    internal fun beginCallbackSession(
        playerId: String,
        item: MediaItem,
        backend: MediaBackend?,
        mediaSourceId: String? = null,
        partTimeline: MediaPartTimeline? = null,
        profileId: String? = activeProfileId(),
    ): String {
        val id = launchId()
        callbackSession = CallbackSession(id, playerId, item, backend, mediaSourceId, partTimeline, profileId)
        return id
    }

    /** A launch's id: base 36 microseconds since the epoch. */
    private fun launchId(): String {
        val now = clock.now()
        return (now.epochSeconds * 1_000_000 + now.nanosecondsOfSecond / 1_000).toString(36)
    }

    private suspend fun persist(id: String, playerId: String, item: MediaItem, mediaSourceId: String?, partTimeline: MediaPartTimeline?, profileId: String?) {
        val parts = partTimeline?.parts?.map { PendingExternalPart(it.partId, it.duration.inWholeMilliseconds) }.orEmpty()
        val launch = PendingExternalLaunch(
            id, playerId, item.id, item.serverId, item.backend.id, item.kind.id, item.durationMs, mediaSourceId, parts,
            partTimeline?.currentIndex ?: 0, clock.now().toEpochMilliseconds(), profileId = profileId,
        )
        settings.set(DeviceSetting.PendingExternalPlayerLaunch, launch)
    }

    /** Drops the persisted launch [id], unless a newer one replaced it. */
    private suspend fun forget(id: String) {
        settings.update(DeviceSetting.PendingExternalPlayerLaunch) { if (it?.id == id) null else it }
    }

    /**
     * Reports [result] for the persisted launch: [id]'s, or for [id] null whichever is persisted, while it awaits its
     * result. Returns whether there was one (launched in the last [PENDING_LIFETIME]); the result is kept with it, and
     * the report follows once its server is known.
     */
    private suspend fun reportPersisted(id: String?, result: (PendingExternalLaunch) -> ExternalPlaybackResult): Boolean {
        val launch = settings.value(DeviceSetting.PendingExternalPlayerLaunch)
        if (launch == null || (id != null && launch.id != id) || launch.result != null) {
            Log.w(TAG) { "a result came for launch $id, but ${launch?.id} is persisted (its result ${launch?.result}); ignoring" }
            return false
        }
        if (clock.now().toEpochMilliseconds() - launch.launchedAtMs > PENDING_LIFETIME.inWholeMilliseconds) {
            forget(launch.id)
            Log.w(TAG) { "a result came for launch ${launch.id}, launched over $PENDING_LIFETIME ago; ignoring" }
            return false
        }
        val ended = result(launch)
        settings.set(DeviceSetting.PendingExternalPlayerLaunch, launch.copy(result = ended))
        Log.i(TAG) { "reporting launch ${launch.id} after a restart" }
        scope.launch { recordPersisted(launch, ended) }
        return true
    }

    /** Records the persisted [launch]'s [result] ([restoredEnded]), then drops the launch. */
    private suspend fun recordPersisted(launch: PendingExternalLaunch, result: ExternalPlaybackResult) {
        record(restoredEnded(launch, result))
        forget(launch.id)
    }

    private suspend fun reportPersisted(id: String?, result: ExternalPlaybackResult): Boolean = reportPersisted(id) { result }

    /** [launch]'s [result] with its item fetched again from its server, or as persisted without one. */
    private suspend fun restoredEnded(launch: PendingExternalLaunch, result: ExternalPlaybackResult): ExternalPlaybackEnded {
        val backend = launch.serverId?.let { backends(it, launch.profileId) }
        val fetched = try {
            backend?.fetchItem(launch.itemId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, e) { "fetching ${launch.itemId} to report its external playback failed; reporting what was persisted" }
            null
        }
        val item = fetched ?: MediaItem(
            id = launch.itemId,
            backend = BackendKind.entries.first { it.id == launch.backend },
            kind = MediaKind.fromString(launch.kind),
            durationMs = launch.durationMs,
            serverId = launch.serverId,
        )
        val partTimeline = MediaPartTimeline.fromParts(launch.parts.map { MediaPart(id = it.id, durationMs = it.durationMs) }, launch.currentPart)
        return ExternalPlaybackEnded(item, backend, launch.mediaSourceId, partTimeline, result, launch.profileId)
    }

    /**
     * Handles `plezy://external-player/<result>/<session>?position=&duration=`, the return link an x-callback-url player
     * opens when playback ends, and reports what it says on [ended]. Returns whether the link belonged to the pending
     * launch; anything else is ignored.
     */
    suspend fun handleCallbackUrl(url: String): Boolean {
        callbackLog { "received: ${redactTokens(url)}" }
        val link = AppLink.parse(url)
        if (link == null || link.scheme != SCHEME || link.host != RETURN_HOST || link.segments.size < 2) {
            callbackLog { "not an external-player return link; ignoring" }
            return false
        }
        val session = callbackSession
        if (session == null || session.id != link.segments[1]) {
            callbackLog { "session ${link.segments[1]} is not pending in memory (${session?.id}); trying the persisted launch" }
            return reportPersisted(link.segments[1]) { launch -> callbackResult(link, launch.playerId, launch.durationMs) }
        }
        callbackSession = null
        val result = callbackResult(link, session.playerId, session.item.durationMs)
        report(session.id, ExternalPlaybackEnded(session.item, session.backend, session.mediaSourceId, session.partTimeline, result, session.profileId))
        return true
    }

    private fun callbackResult(link: AppLink, playerId: String, itemDurationMs: Long?): ExternalPlaybackResult {
        val reportedDuration = callbackNumber(link.query["duration"])
        val msPerUnit = msPerUnit(reportedDuration, itemDurationMs)
        val durationMs = reportedDuration?.let { (it * msPerUnit).roundToLong() }
        val positionMs = callbackNumber(link.query["position"])?.let { (it * msPerUnit).roundToLong() }
        // A reported position always wins. Without one, success means the video finished only for players that call it
        // on completion (not VLC, which calls it on every stop).
        val successMeansFinished = KnownPlayers.xCallbackPlayer(playerId)?.successMeansFinished ?: true
        val result = when (link.segments[0]) {
            SUCCESS -> ExternalPlaybackResult(positionMs, durationMs, completed = positionMs == null && successMeansFinished)
            CANCEL -> ExternalPlaybackResult(positionMs, durationMs)
            else -> ExternalPlaybackResult(null, null, error = true)
        }
        callbackLog {
            "result ${link.segments[0]} from $playerId: position=${link.query["position"]} duration=${link.query["duration"]} " +
                "-> msPerUnit $msPerUnit, $result (item durationMs $itemDurationMs)"
        }
        return result
    }

    /**
     * Records [ended], launch [id]'s result, kept with the persisted launch until it is recorded. With another profile
     * than the launch's ([ExternalPlaybackEnded.profileId]) active now, it goes through that profile's server.
     */
    private fun report(id: String, ended: ExternalPlaybackEnded) {
        Log.i(TAG) { "${ended.item.id} ended in the external player: ${ended.result}" }
        scope.launch {
            settings.update(DeviceSetting.PendingExternalPlayerLaunch) { if (it?.id == id) it.copy(result = ended.result) else it }
            val profileId = ended.profileId
            val switched = profileId != null && profileId != activeProfileId()
            record(if (switched) ended.copy(backend = ended.item.serverId?.let { backends(it, profileId) }) else ended)
            forget(id)
        }
    }

    private class CallbackSession(
        val id: String,
        val playerId: String,
        val item: MediaItem,
        val backend: MediaBackend?,
        val mediaSourceId: String?,
        val partTimeline: MediaPartTimeline?,
        val profileId: String?,
    )

    companion object {
        /** The app's link scheme. */
        const val SCHEME: String = "plezy"

        /** The host of the return links: `plezy://external-player/…`. */
        const val RETURN_HOST: String = "external-player"

        private const val SUCCESS = "success"
        private const val CANCEL = "cancel"
        private const val ERROR = "error"
        private const val TAG = "ExternalPlayers"

        /** How long a persisted launch waits for its result. */
        val PENDING_LIFETIME = 24.hours

        /** The return links of callback session [session]: in the path, since players append their own query. */
        fun returnLinks(session: String): ExternalPlayerReturnLinks {
            fun link(result: String) = "$SCHEME://$RETURN_HOST/$result/$session"
            return ExternalPlayerReturnLinks(success = link(SUCCESS), cancel = link(CANCEL), error = link(ERROR))
        }

        /** [url] is an external player's return link, for the app's link handling to route. */
        fun isReturnLink(url: String): Boolean = AppLink.parse(url)?.let { it.scheme == SCHEME && it.host == RETURN_HOST } == true

        /**
         * Where the handed-over file starts: the resume point, or for an item stacked across files the resume point
         * minus the current file's start when that file covers it, else nothing.
         */
        fun startPosition(resume: Duration?, partTimeline: MediaPartTimeline?): Duration? = when {
            partTimeline == null -> resume
            resume != null && partTimeline.covers(resume) -> resume - partTimeline.current.start
            else -> null
        }

        /**
         * A name players can identify [item] by: `Title (Year).ext` for a movie, `Show - S01E02 - Title.ext` for an
         * episode, the extension copied from [streamUrl]'s last path segment. Null when the item lacks what that needs.
         */
        fun playerFilename(item: MediaItem, streamUrl: String): String? {
            val name = when (item.kind) {
                MediaKind.MOVIE -> {
                    val title = fileNamePart(item.title)
                    val year = item.year
                    if (title == null || year == null) title else "$title ($year)"
                }
                MediaKind.EPISODE -> {
                    val show = fileNamePart(item.grandparentTitle)
                    val season = item.parentIndex
                    val episode = item.index
                    if (show == null || season == null || episode == null) {
                        null
                    } else {
                        val code = "S" + season.toString().padStart(2, '0') + "E" + episode.toString().padStart(2, '0')
                        val title = fileNamePart(item.title)
                        if (title == null) "$show - $code" else "$show - $code - $title"
                    }
                }
                else -> null
            } ?: return null
            val lastSegment = AppLink.parse(streamUrl)?.segments?.lastOrNull().orEmpty()
            val extension = EXTENSION.find(lastSegment)?.groupValues?.get(1)
            return if (extension == null) name else "$name.$extension"
        }

        /** Masks server tokens ([UrlTokens]) before a URL reaches the log. */
        fun redactTokens(text: String): String = UrlTokens.redact(text, "<redacted>")

        private val EXTENSION = Regex("\\.([A-Za-z0-9]{2,4})$")
        private val UNSAFE_FILE_CHARACTERS = Regex("[\\\\/:*?\"<>|]")
        private val WHITESPACE = Regex("\\s+")

        private fun fileNamePart(value: String?): String? =
            value?.replace(UNSAFE_FILE_CHARACTERS, " ")?.replace(WHITESPACE, " ")?.trim()?.takeIf { it.isNotEmpty() }

        /** One subtitle as the intent hand-off takes it; a `file:` URL goes as its path, shared like the video. */
        private fun subtitleArgument(subtitle: SubtitleSidecar): ExternalPlayerSubtitle? {
            val uri = subtitle.url.takeIf { it.isNotEmpty() } ?: return null
            val path = if (uri.startsWith("file:")) UriComponent.decode(uri.removePrefix("file://").removePrefix("file:")) else uri
            return ExternalPlayerSubtitle(path, subtitle.title?.trim()?.takeIf { it.isNotEmpty() }, subtitle.isDefault)
        }

        private fun callbackNumber(value: String?): Double? = value?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }

        /**
         * Milliseconds per reported time unit: seconds (Outplayer documents its `position` so), unless the reported
         * duration lines up with the item's runtime in milliseconds.
         */
        private fun msPerUnit(reportedDuration: Double?, itemDurationMs: Long?): Int {
            if (reportedDuration == null || itemDurationMs == null || itemDurationMs <= 0) return 1000
            val asMs = abs(reportedDuration - itemDurationMs)
            val asSeconds = abs(reportedDuration * 1000 - itemDurationMs)
            return if (asMs < asSeconds) 1 else 1000
        }

        private fun callbackLog(message: () -> String) = Log.d(TAG) { "[callback] " + message() }
    }
}

/**
 * A URL as the return-link handling reads it: [scheme] and [host] lowercased, the path's [segments] percent-decoded
 * (empty ones dropped), the [query] after the first `?` split at `&` and the first `=`, decoded with `+` as a space.
 */
internal class AppLink(val scheme: String, val host: String, val segments: List<String>, val query: Map<String, String>) {
    companion object {
        fun parse(url: String): AppLink? {
            val schemeEnd = url.indexOf("://")
            if (schemeEnd <= 0) return null
            val withoutFragment = url.substringBefore('#')
            val rest = withoutFragment.substring(schemeEnd + 3)
            val beforeQuery = rest.substringBefore('?')
            val queryText = if ('?' in rest) rest.substringAfter('?') else ""
            val host = beforeQuery.substringBefore('/').substringAfterLast('@').substringBefore(':')
            val path = if ('/' in beforeQuery) beforeQuery.substringAfter('/') else ""
            val segments = path.split('/').filter { it.isNotEmpty() }.map(UriComponent::decode)
            val query = queryText.split('&').filter { it.isNotEmpty() }.associate { pair ->
                fun decode(text: String) = UriComponent.decode(text.replace('+', ' '))
                decode(pair.substringBefore('=')) to decode(pair.substringAfter('=', ""))
            }
            return AppLink(url.substring(0, schemeEnd).lowercase(), host.lowercase(), segments, query)
        }
    }
}
