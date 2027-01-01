package com.edde746.plezy.playback.session

import com.edde746.plezy.backend.AudioTrackPreference
import com.edde746.plezy.backend.HealthStatus
import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.backend.PlaybackException
import com.edde746.plezy.backend.PlaybackFailureReason
import com.edde746.plezy.backend.PlaybackInitializationOptions
import com.edde746.plezy.backend.PlaybackInitializationResult
import com.edde746.plezy.backend.PlaybackSubtitleSidecar
import com.edde746.plezy.backend.ScrubPreviewSource
import com.edde746.plezy.backend.SubtitlePreference
import com.edde746.plezy.backend.TranscodeQualityPreset
import com.edde746.plezy.backend.TranscodeStopping
import com.edde746.plezy.backend.classifyPlaybackFailure
import com.edde746.plezy.format.isImageSubtitleCodec
import com.edde746.plezy.format.isTranscodableSubtitleCodec
import com.edde746.plezy.input.VideoClickAction
import com.edde746.plezy.log.Log
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.MediaFileInfo
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.MediaMarker
import com.edde746.plezy.model.MediaVersionPreference
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.model.formatEpisodeCode
import com.edde746.plezy.model.formatEpisodeLabel
import com.edde746.plezy.playback.PlaybackFailure
import com.edde746.plezy.playback.follow
import com.edde746.plezy.playback.mpv.mpvHeaders
import com.edde746.plezy.playback.of
import com.edde746.plezy.playback.queue.AdjacentEpisodes
import com.edde746.plezy.playback.queue.EpisodeQueue
import com.edde746.plezy.playback.report.PlayMethod
import com.edde746.plezy.playback.report.PlaybackProgressTracker
import com.edde746.plezy.playback.report.PlaybackReportState
import com.edde746.plezy.playback.report.PlayerProgress
import com.edde746.plezy.playback.report.markSameFileSiblingsWatched
import com.edde746.plezy.playback.source.PlaybackContext
import com.edde746.plezy.playback.source.PlaybackReportingMode
import com.edde746.plezy.playback.source.PlaybackSource
import dev.edde746.mpv.engine.EngineError
import dev.edde746.mpv.engine.EngineErrorKind
import dev.edde746.mpv.engine.EngineState
import dev.edde746.mpv.engine.HardwareDecoder
import dev.edde746.mpv.engine.LoadRequest
import dev.edde746.mpv.engine.PlaybackOptions
import dev.edde746.mpv.engine.PlayerEngine
import dev.edde746.mpv.engine.PlayerEngineListener
import dev.edde746.mpv.engine.ServerStream
import dev.edde746.mpv.engine.SkipKind
import dev.edde746.mpv.engine.SkipSegment
import dev.edde746.mpv.engine.SkipSegments
import dev.edde746.mpv.engine.SubtitleStyle
import dev.edde746.mpv.engine.Track
import dev.edde746.mpv.engine.TrackKind
import com.edde746.plezy.playback.source.QualityChoice as StartupQuality
import com.edde746.plezy.playback.source.resolveOpenResumePosition
import com.edde746.plezy.playback.source.transcodedCopyFileInfo
import com.edde746.plezy.playback.tracks.CARRIED_AUDIO_TRACK_ID
import com.edde746.plezy.playback.tracks.NativeAudioTrack
import com.edde746.plezy.playback.tracks.NativeSubtitleTrack
import com.edde746.plezy.playback.tracks.NativeTracks
import com.edde746.plezy.playback.tracks.PlaybackSubtitleResolver
import com.edde746.plezy.playback.tracks.PlayerSyncOffsets
import com.edde746.plezy.playback.tracks.PlexSubtitleDownloader
import com.edde746.plezy.playback.tracks.PreferredSubtitle
import com.edde746.plezy.playback.tracks.SourceSwitchOutcome
import com.edde746.plezy.playback.tracks.SourceSubtitleChoice
import com.edde746.plezy.playback.tracks.SyncOffsetKind
import com.edde746.plezy.playback.tracks.TrackManager
import com.edde746.plezy.playback.tracks.TrackPlayer
import com.edde746.plezy.playback.tracks.TrackType
import com.edde746.plezy.playback.tracks.engineTrackId
import com.edde746.plezy.playback.tracks.findSourceTrackForNativeSubtitle
import com.edde746.plezy.playback.tracks.sourceTrackId
import com.edde746.plezy.playback.tracks.toNativeAudioTrack
import com.edde746.plezy.playback.tracks.toNativeSubtitleTrack
import com.edde746.plezy.playback.withoutSecrets
import com.edde746.plezy.plex.PlexClient
import com.edde746.plezy.plex.PlexSubtitleSearchResult
import com.edde746.plezy.plex.pingTranscodeSession
import com.edde746.plezy.plex.searchSubtitles
import com.edde746.plezy.plex.selectStreams
import com.edde746.plezy.plex.selectedSubtitle
import com.edde746.plezy.servers.QueueNavigationStatus
import com.edde746.plezy.servers.WatchStateSnapshot
import com.edde746.plezy.servers.childScope
import com.edde746.plezy.settings.AppSettings
import com.edde746.plezy.settings.ScopedPlayerPrefs
import com.edde746.plezy.settings.json.MediaVersionPreferences
import com.edde746.plezy.strings.T
import com.edde746.plezy.trackers.TrackedPosition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * Plays a server's items (Plex, Jellyfin, Emby) and their downloads in one engine: the player screen's [PlayerSession].
 *
 * - [start] resolves the request on its server ([com.edde746.plezy.playback.source.PlaybackSourceResolver]); a play the
 *   app launches is [prepare]d before its engine is built, so the resolve runs while the music session stops
 *   ([com.edde746.plezy.music.PlaybackCoordinator.claimVideo], the app's, before it builds the engine) and the engine
 *   starts. The file loads with the server's headers at the resume point ([resolveOpenResumePosition]: the request's
 *   position, the start for a shuffle that starts episodes over, the server's offset). The startup quality is the
 *   request's, else the saved default (the cellular one on a metered network) ([StartupQuality.atStartup]); a
 *   download may replace a default, never a quality picked here.
 * - Tracks: the server's subtitle catalog is resolved before the open ([PlaybackSubtitleResolver]), its sidecars are
 *   fetched to this device ([SidecarFetcher]) and added to the file as they come while it opens and plays (one that
 *   fails or times out is left out), and a [TrackManager] picks the engine's tracks once listed, keeps the viewer's
 *   picks (carried to the next item, demoted to their meaning on another item) and writes them to the server. While the
 *   server transcodes, its own tracks are the choice ([SessionInfo.sourceAudio], [SessionInfo.sourceSubtitles],
 *   [selectSourceTrack]).
 * - Reports: a [PlaybackProgressTracker] reports playing, paused and stopped to the server (or the offline queue for a
 *   download), from the first frame on; an open that showed no frame still ends its server session (stopped at the
 *   resume point, no watched mark); trackers ([com.edde746.plezy.trackers.TrackedPlayback]) hear the start, the
 *   playing changes, each second moved and each seek, and the stop (on leaving, a reload, before the next item, and at
 *   the end with the duration as the position). The local history records each online open.
 * - The next and previous items come from the queue ([com.edde746.plezy.playback.queue.EpisodeQueue]), in the offline
 *   library from the show's downloads ([PlaybackEnvironment.downloadedEpisodes]); up next shows the next one
 *   ([SessionInfo.nextEpisode], offline with the still its download saved) with the settings' auto-play and countdown.
 *   Another item, version, quality or server track reloads in place ([reload]): the old session's stopped report goes
 *   first (Plex may end a transcode sharing its session id), and a reload that fails before its file opens, or whose
 *   load the engine refuses (it plays on the old file), rolls back to the file playing. A next item that failed to
 *   open from the end on a server that didn't answer ([SessionInfo.nextFailures]) is offered again.
 * - The end of the file: an end short of the duration on a stream is the stream dying ([SpuriousEofRecovery]), which
 *   reloads at the position (twice) and then shows the failure, as does a transcode that played and then answers 404
 *   (its server session is gone, [followLostTranscode]); a stacked item's part opens the next part; the real
 *   end reports stopped at the duration once ([CompletionLatch]). With nothing to play next
 *   (the queue's end, no queue) the video [SessionInfo.ended]; a queue that couldn't be read is read once more, and
 *   if it still can't be, the viewer is told and the player stays.
 * - In the background on a TV, a paused video gives its decoders back ([suspendInBackground]) and opens again where
 *   it was on the way back ([restoreAfterBackground]).
 * - Failures follow [resolvePlaybackFailureAction]: HTTP statuses the engine logged (403, 404, 500) latch per open, a
 *   503 open ends after [Http503Watchdog.PATIENCE], an open that stops progressing after [OpenOutcome.DEADLINE]; the
 *   first fatal one latches until the next open ([retry], a reload). A direct play the server refused (HTTP 500) or the
 *   player couldn't read or decode offers the item transcoded once ([offersTranscode], [forceTranscode]).
 * - A server stream that starts waiting for data while it plays asks its server once whether it answers, and tells a
 *   lost connection when it doesn't ([followStall]); its server back online reloads it at the position ([followServers]).
 *
 * Call everything on the main thread; the engine may call its listener from any thread.
 */
class PlaybackSession(
    engine: PlayerEngine,
    private val hardwareDecoder: HardwareDecoder,
    private val env: PlaybackEnvironment,
    parentScope: CoroutineScope,
) : PlayerSession {
    private val output = engine
    private val scope = parentScope.childScope()

    private val mutableEngineState = MutableStateFlow(EngineState())
    override val engineState: StateFlow<EngineState> = mutableEngineState.asStateFlow()

    private val mutableInfo = MutableStateFlow(SessionInfo(title = "", resolving = true))
    override val info: StateFlow<SessionInfo> = mutableInfo.asStateFlow()

    private val mutablePlayingKey = MutableStateFlow<String?>(null)

    /** The global key (`serverId:itemId`) of the item playing; null before one and once closed. */
    val playingKey: StateFlow<String?> = mutablePlayingKey.asStateFlow()

    private val mutableOpened = MutableStateFlow<OpenedFile?>(null)

    /** The file last committed to the engine (a new value for each open, the same file's too); null before one and once closed. */
    val opened: StateFlow<OpenedFile?> = mutableOpened.asStateFlow()

    /**
     * Whether a watch-together room starts this player's files now: it opens them paused and sets the speed, so a reload
     * (another version, quality or track, the next item) doesn't start the file, and the title's saved speed isn't
     * applied. The room's side of the player sets it.
     */
    var roomOwnsStart: () -> Boolean = { false }

    /**
     * The engine the player store commands: seeks are in the item's time, which for a stacked item's part becomes the
     * part's time, and a seek outside the open part opens the part that holds it.
     */
    val engine: PlayerEngine = object : PlayerEngine by output {
        override fun seek(seconds: Double, exact: Boolean) = seekItem(seconds, exact)

        // While a reload runs the old file stays paused: a pause or play then is for the file that opens.
        override fun setPaused(paused: Boolean) {
            pauseAsked = paused
            if (paused) earlierLookup?.cancel()
            if (reloading != null) return
            file?.viewerPlaying = !paused
            output.setPaused(paused)
        }
    }

    /**
     * Runs before each file's engine open with the server's stream ([LoadRequest.server]): the display's switch to the
     * video's mode where the platform makes it first (`PlaybackOutput.preOpen`), which returns once the display settled.
     */
    var beforeOpen: (suspend (ServerStream?) -> Unit)? = null

    private val states = Channel<EngineState>(Channel.UNLIMITED)
    private val versionPreferences = MediaVersionPreferences(env.settings)
    private val syncOffsets = PlayerSyncOffsets(env.settings) { kind, seconds ->
        if (kind == SyncOffsetKind.AUDIO) output.setAudioDelay(seconds) else output.setSubtitleDelay(seconds)
    }
    private val latch = CompletionLatch()
    private val eofRecovery = SpuriousEofRecovery(scope, { at -> recover(at) }) {
        fail(PlaybackFailure.Engine(EngineError("the stream was interrupted", kind = EngineErrorKind.CUT_SHORT)))
    }
    private val watchdog = Http503Watchdog(scope) { onOpenFailure(FailureCause.SERVER_HTTP_503, EngineError("HTTP 503 for the whole open", 503, EngineErrorKind.OPEN)) }
    private val trackPlayer = EngineTrackPlayer()
    private var ids = SessionIds()

    private var request: PlayRequest.Item? = null

    /**
     * What a play of the video playing now asks for: the launch's request, moved on to the item, version and quality of
     * each in-place reload that opened its file (a reload that failed leaves it as it was). Null before [start].
     */
    val launched: PlayRequest.Item? get() = request
    private var current: Playing? = null
    private var file: EngineFile? = null
    private var quality: StartupQuality? = null
    private var tracker: PlaybackProgressTracker? = null
    private var trackManager: TrackManager? = null
    private var adjacency: AdjacentEpisodes = AdjacentEpisodes.UNAVAILABLE

    /** The queue sheet's items by their entry keys, as [SessionInfo.queue] shows them ([playQueueItem]). */
    private var queueItems: Map<String, MediaItem> = emptyMap()

    /**
     * Resume offsets by global key as they changed while this player is open: where each item was left, whether or not
     * its stop reached the server, and what changed later. The queue's items keep their older ones.
     */
    private val changedOffsets = mutableMapOf<String, Long?>()

    /** The queue's next and previous items loading for the item playing. */
    private var adjacentLoad: Job? = null

    /** Previous looking up the episode before, which the queue leaves out: another press waits for it; a pause, a seek or any reload ends it. */
    private var earlierLookup: Job? = null

    /** Why the last in-place reload failed before its file opened. */
    private var reloadFailure: PlaybackFailureReason? = null

    /** The video given back in the background ([suspendInBackground]), until [restoreAfterBackground]. */
    private var suspended: Suspended? = null

    /** The last target whose file showed a frame: what [retry] restores after a switch away from it failed. */
    private var workingTarget: Target? = null

    /** The item whose chapters and markers are loading: another load for it meanwhile is skipped. */
    private var extrasLoading: String? = null
    private var attempt: Job? = null

    /** The engine's last load; 0 before the first. */
    private var lastLoadId = 0L

    /** The `remember_track_selections` setting as it last changed: off, reports carry no track picks. */
    private var rememberTrackSelections = true

    /** Each server's online state as [PlaybackEnvironment.serverStatus] last said it; one it doesn't name counts as online. */
    private var serverStatus: Map<ServerId, Boolean> = emptyMap()

    private var transition: Job? = null

    /** The reload [transition] runs, when it is one: a newer reload replaces it while it resolves. */
    private var reloading: Reload? = null

    /**
     * The last pause (true) or play (false) asked for since the play or the last reload began: until the file's first
     * picture it says how that opens ([plays]), whatever the engine reports, and how the file before goes on when it
     * doesn't. Null: none asked, the open's own [Target.autoStart] holds.
     */
    private var pauseAsked: Boolean? = null

    /** Subtitle shortcut presses not applied yet ([cycleSourceSubtitles]), and the loop applying them. */
    private var pendingSubtitleCycles = 0
    private var subtitleCycleDrain: Job? = null

    /** Plex audio picks are stored in the order they were made, and only the last one ([audioPicks]) reloads. */
    private val audioPickSaves = Mutex()
    private var audioPicks = 0

    /** The last Plex audio pick while it waits to be stored. */
    private var pendingAudioPick: Int? = null
    private var transcodeFallbackUsed = false

    /** The server's probe of the stream waiting for data ([followStall]); null while it doesn't wait. */
    private var stallProbe: Job? = null
    private var fatal = false
    private var queueJoined = false
    private var closed = false

    /** The tracks the viewer chose in this player, carried to every later file. */
    private var audioPreference: NativeAudioTrack? = null
    private var subtitlePreference: PreferredSubtitle? = null
    private var secondarySubtitlePreference: PreferredSubtitle? = null

    /** Downloads' stopped reports still on their way, by their item's global key ([reload]): its next file's reports wait. */
    private val stopsUnderWay = mutableMapOf<String, Job>()

    // Where trackers were told the video is.
    private var trackedVideo = false
    private var trackedPlaying = false
    private var trackedPositionMillis = 0L

    init {
        output.setListener(object : PlayerEngineListener {
            override fun onState(state: EngineState) {
                states.trySend(state)
            }
        })
        scope.launch {
            for (reported in states) onEngineState(reported)
        }
        scope.launch {
            SubtitleStyle.follow(env.settings.observe()).collect(output::setSubtitleStyle)
        }
        scope.launch { followSettings() }
        scope.launch { followServers() }
        scope.launch {
            env.notifier.events.collect { event ->
                val change = WatchStateSnapshot.fromEvent(event)
                if (change.hasViewOffsetMs) changedOffsets[event.globalKey] = change.viewOffsetMs
            }
        }
    }

    /** Plays [request] in a session that has opened nothing yet: another item opens in place ([reload]). */
    fun start(request: PlayRequest.Item) = start(request) {
        val found = Found.of(request, env)
        val playIds = ids
        withContext(env.requests) { prepared(request, env, playIds, found) }
    }

    /** Plays [launch], whose source has been resolving since before this session's engine was built ([prepare]). */
    internal fun start(launch: Launch) {
        ids = launch.ids
        start(launch.request) { launch.prepared.await() }
    }

    private fun start(request: PlayRequest.Item, prepare: suspend () -> Prepared) {
        check(!closed) { "the session is closed" }
        this.request = request
        // Video not allowed as the play begins (a car that forbids it or hasn't answered) stays paused once it is.
        pauseAsked = if (env.playbackAllowed()) null else true
        transcodeFallbackUsed = false
        workingTarget = null
        mutablePlayingKey.value = request.globalKey
        val item = request.item
        mutableInfo.value = SessionInfo(
            title = item?.let(::titleOf).orEmpty(),
            subtitle = item?.let(::subtitleOf),
            resolving = true,
            episode = item?.kind == MediaKind.EPISODE,
            mayHaveOthers = item != null && env.queue.mayHaveAdjacent(item),
            local = request.offline,
            skipping = mutableInfo.value.skipping,
            videoClick = mutableInfo.value.videoClick,
            rewindOnResumeSeconds = mutableInfo.value.rewindOnResumeSeconds,
        )
        audioPreference = carriedAudio(request)
        subtitlePreference = request.subtitleTrack?.let(::preferredOf)
        secondarySubtitlePreference = request.secondarySubtitleTrack?.let(::preferredOf)
        restart { begin(prepare()) }
    }

    private suspend fun begin(prepared: Prepared) {
        when (prepared) {
            Prepared.Unavailable -> fail(PlaybackFailure.Server(PlaybackFailureReason.SERVER_UNAVAILABLE, T.messages.errorLoading(T.messages.serverUnavailableForProfile)))
            is Prepared.Failed -> {
                prepared.startup?.let { quality = it }
                failStart(prepared.error)
            }
            is Prepared.Ready -> {
                quality = prepared.startup
                noFile(prepared.target, prepared.context)?.let { return fail(it) }
                val options = settle(prepared.context)
                open(prepared.target, prepared.context, options)
            }
        }
    }

    private suspend fun resolve(target: Target, offline: Boolean, downloadOutranksQuality: Boolean): PlaybackContext {
        val client = env.resolver.playbackClient(target.item.serverId?.let(::ServerId), offline)
        val transcoded = current?.let { it.result.isTranscoding && it.target.quality.isOriginal && it.item.globalKey == target.item.globalKey } == true
        return resolveSource(env, ids, target, client, offline, downloadOutranksQuality, audioPreference?.toPreference(), subtitlePreference?.toPreference(), transcoded)
    }

    // Opening

    /** Why [context] has no file to open for [target]; null when it has one. */
    private fun noFile(target: Target, context: PlaybackContext): PlaybackFailure.Server? {
        val result = context.result
        // Plex names the version it chose by its index alone: the version at that index is its source.
        val selectedSourceId = result.selectedMediaSourceId ?: result.selectedVersion?.id
        val strictMismatch = target.strict && (result.selectedMediaIndex != target.mediaIndex || target.mediaSourceId != null && selectedSourceId != target.mediaSourceId)
        return when {
            strictMismatch -> PlaybackFailure.Server(PlaybackFailureReason.NO_PLAYABLE_SOURCE, T.messages.playbackFailed)
            result.videoUrl == null -> PlaybackFailure.Server(PlaybackFailureReason.NO_PLAYABLE_SOURCE, T.messages.fileInfoNotAvailable)
            else -> null
        }
    }

    /** Everything [context]'s file waits for before it opens; the options it loads with. */
    private suspend fun settle(context: PlaybackContext): PlaybackOptions {
        // A local file opens before the account's preferences may have loaded: they pick its tracks, so wait for them.
        if (context.usesLocalMedia) env.awaitProfile()
        val options = PlaybackOptions.of(env.settings.settings(), hardwareDecoder)
        beforeOpen?.invoke(context.serverStream)
        return options
    }

    /**
     * Opens [context]'s file ([noFile] found one) for [target]: the source is committed, the engine loads at the
     * target's position (the open part's time for a stacked item), and the tracks, reports and extras of the file
     * follow. Suspends nowhere, so nothing asked meanwhile is missed.
     */
    private fun open(asked: Target, context: PlaybackContext, options: PlaybackOptions, rollback: Rollback? = null) {
        // A watch-together room starts the file itself, once everyone is ready.
        val roomStarts = roomOwnsStart() || request?.roomStart == true
        val target = if (roomStarts) asked.copy(autoStart = false) else asked
        val result = context.result
        val url = checkNotNull(result.videoUrl)
        // The file replaced is no longer the way back for the one before it.
        file?.let { f -> f.rollback?.let(::release); f.rollback = null }
        val previous = current
        val source = PlaybackSource.of(context, target.quality, target.mediaSourceId)
        val sameItem = previous?.item?.globalKey == context.item.globalKey
        val playing = Playing(target.copy(itemChanged = false), context, source, backend = context.reportingClient ?: target.backend)
        current = playing
        request = request?.let { r ->
            r.copy(
                itemId = context.item.id, item = context.item, mediaIndex = target.mediaIndex, mediaSourceId = target.mediaSourceId,
                qualityPreset = if (quality?.explicit == true) target.quality else r.qualityPreset,
                // A show's Play names its first item only: the next one plays on its own.
                showPlay = r.showPlay && r.itemId == context.item.id,
                // It names the play's own file: later ones ask [roomOwnsStart], and the viewer may have left the room.
                roomStart = false,
            )
        }
        latch.reset()
        if (!sameItem) {
            eofRecovery.resetBudget()
            adjacency = AdjacentEpisodes.UNAVAILABLE
            transcodeFallbackUsed = false
        }
        if (result.fallbackReason != null && !target.quality.isOriginal) showNotice(T.videoControls.transcodeUnavailableFallback)
        if (!context.usesLocalMedia && request?.offline != true) scope.launch { env.history.recordPlayback(context.item) }

        val selection = PlaybackSubtitleResolver.resolve(
            metadata = context.item,
            mediaInfo = result.mediaInfo,
            sidecars = result.subtitleSidecars,
            profile = env.profile(),
            preferredAudioTrack = audioPreference,
            preferredSubtitle = subtitlePreference,
            preferredSecondarySubtitle = secondarySubtitlePreference,
            preserveSourceIdentity = sameItem,
            isTranscoding = result.isTranscoding,
        )
        val timeline = result.mediaInfo?.partTimeline
        val partStart = timeline?.current?.start?.inWholeMilliseconds?.let { it / 1000.0 } ?: 0.0
        val sidecars = selection.sidecarsAtOpen
        val startAt = ((target.startPosition?.inWholeMilliseconds ?: 0L) / 1000.0 - partStart).coerceAtLeast(0.0)
        // The file before told the server where it stopped, which is where this one starts, once it showed a picture.
        val before = file?.takeIf { sameItem }
        val resumeAt = when {
            before == null -> (resumeOffset(context.item) ?: 0L).milliseconds
            before.rendered -> (partStart + startAt).seconds
            else -> before.resumeAt
        }
        val newFile = EngineFile(playing, partStart, startAt, resumeAt)
        file?.cancelSidecarFetches()
        endStall()
        file = newFile
        trackPlayer.reset()
        fatal = false
        watchdog.disarm()
        // A file replaced before its first picture has no say in the one after it.
        newFile.outcome = OpenOutcome(scope) { if (file === newFile) onOpenFailure(FailureCause.OPEN_TIMED_OUT, EngineError("no load progress for ${OpenOutcome.DEADLINE.inWholeSeconds}s", kind = EngineErrorKind.OPEN)) }
        newFile.loadId = output.load(
            LoadRequest(
                url = url,
                options = options,
                title = titleOf(context.item),
                headers = mpvHeaders(context.streamHeaders.orEmpty()),
                startSeconds = startAt,
                server = context.serverStream,
            ),
        )
        lastLoadId = newFile.loadId
        newFile.outcome.onFileStarted()
        mutableOpened.value = OpenedFile(
            context.item, source.mediaIndex, result.selectedMediaSourceId, offline = context.usesLocalMedia,
            serial = (mutableOpened.value?.serial ?: 0) + 1, loadId = newFile.loadId, startMs = millis(partStart + startAt),
        )
        // A room starts its files itself: neither what the viewer asked for nor the room's early commands do. They hold
        // for the file before, should this one be refused.
        if (roomStarts) {
            pauseAsked?.let { rollback?.wasPlaying = !it }
            pauseAsked = null
        }
        if (!env.playbackAllowed()) pauseAsked = true
        newFile.viewerPlaying = pauseAsked?.not() ?: target.autoStart
        output.setPaused(!newFile.viewerPlaying)
        addSidecars(newFile, sidecars)

        if (rollback == null) trackManager?.dispose()
        trackManager = TrackManager(
            player = trackPlayer,
            scope = scope,
            settings = env.settings,
            isActive = { !closed && file === newFile },
            metadata = context.item,
            mediaInfo = result.mediaInfo,
            persistTrackPreference = (playing.backend as? PlexClient)?.let { plex -> { partId, type, streamId -> plexSelect(plex, partId, type, streamId) } },
            // Jellyfin keeps a pick through the progress reports once the account's memory is on; Emby keeps none.
            enableTrackSelectionMemory = playing.backend?.takeIf { it.backend == BackendKind.JELLYFIN }?.let { backend ->
                env.trackSelectionMemory?.let { memory -> { type -> memory(backend, type) } }
            },
            getProfileSettings = env.profile,
            waitForProfileSettings = { if (context.usesLocalMedia) env.awaitProfile() },
            showMessage = ::showNotice,
            wantedSubtitleSidecar = {
                playing.subtitleSourceId?.let { id -> result.subtitleSidecars.firstOrNull { it.sourceStreamId == id } }?.let { newFile.sidecarFetches[it] }
            },
            preferredAudioTrack = audioPreference,
            preferredSubtitle = if (selection.isOff) selection.declinedPreference ?: PreferredSubtitle.Off else PreferredSubtitle.Native(selection.primaryTrack),
            preferredSecondarySubtitle = selection.secondaryTrack?.let { PreferredSubtitle.Native(it) } ?: secondarySubtitlePreference,
            primarySubtitleIsServerRendered = result.isTranscoding && selection.primarySourceStreamId != null && selection.primarySidecar == null,
            persistAutomaticSubtitleSelection = selection.primaryHonorsPreference,
        ).also { it.applyTrackSelectionWhenReady() }
        playing.subtitleSourceId = selection.primarySourceStreamId
        playing.subtitleOffIsDeliberate = !selection.isOff || selection.declinedPreference == null
        if (rollback == null) tracker?.dispose()
        tracker = progressTracker(playing, newFile)
        // Until its first frame, the reload can still go back to the file it replaced.
        newFile.rollback = rollback
        scope.launch { syncOffsets.applyFor(context.item) }
        // A room's speed is the room's, not the title's saved one.
        if (!roomStarts) {
            if (rollback != null && rollback.speed == null) rollback.speed = mutableEngineState.value.speed
            scope.launch { applySpeed(newFile) }
        }
        // The queue is joined (or left) as the item opens, before its neighbours are looked up in it: the series queue
        // a lookup builds is then never cleared under its result.
        if (!queueJoined) {
            queueJoined = true
            env.queue.onPlayerOpened(context.item)
        } else if (target.itemChanged) {
            env.queue.onItemChanged(context.item)
        }

        updateInfo {
            it.copy(
                title = titleOf(context.item),
                subtitle = subtitleOf(context.item),
                artworkUrl = playing.backend?.let { b -> imageOf(b, context.item.thumbPath ?: context.item.artPath, ARTWORK_PX) },
                posterUrl = playing.backend?.let { b -> imageOf(b, context.item.grandparentThumbPath ?: context.item.thumbPath) },
                item = context.item,
                resolving = false,
                failure = null,
                ended = false,
                episode = context.item.kind == MediaKind.EPISODE,
                local = context.usesLocalMedia,
                versions = result.availableVersions.map { v -> VersionOption(v.displayLabel, v.parts.firstOrNull()?.file?.substringAfterLast('/')) },
                versionIndex = source.mediaIndex,
                quality = qualityChoice(playing),
                transcoding = result.isTranscoding,
                multipart = timeline != null,
                sourceAudio = sourceAudio(playing),
                sourceSubtitles = sourceSubtitles(playing),
                subtitleSearch = playing.backend?.capabilities?.externalSubtitleSearch == true && !context.usesLocalMedia,
                // A transcoded download's file info is known without the server.
                fileInfo = playing.backend != null || !result.downloadedQuality.isOriginal,
                chapters = if (sameItem) it.chapters else null,
                segments = if (sameItem) it.segments else null,
                scrubPreview = if (sameItem && it.scrubPreview != null && previous.result.mediaInfo?.partId == result.mediaInfo?.partId) it.scrubPreview else null.also { _ -> if (rollback == null) it.scrubPreview?.dispose() },
                // Another item's neighbours aren't this one's: until its lookup lands, the queue shown marks it alone.
                nextEpisode = if (sameItem) it.nextEpisode else null,
                hasPreviousEpisode = sameItem && it.hasPreviousEpisode,
                mayHaveEarlier = sameItem && it.mayHaveEarlier,
                mayHaveOthers = if (sameItem) it.mayHaveOthers else env.queue.mayHaveAdjacent(context.item),
                queue = if (sameItem) it.queue else it.queue.map { e -> e.copy(current = queueItems[e.key]?.globalKey == context.item.globalKey) },
            )
        }
        if (!sameItem) scope.launch { loadExtras(playing) }
        // A queue may list the item twice: another entry of it has neighbours of its own.
        if (!sameItem || target.itemChanged) adjacentLoad = scope.launch { loadAdjacent(playing) }
    }

    private fun progressTracker(playing: Playing, file: EngineFile): PlaybackProgressTracker {
        val context = playing.context
        val backend = playing.backend.takeUnless { context.reportingMode == PlaybackReportingMode.OFFLINE_QUEUE }
        return PlaybackProgressTracker(
            backend = backend,
            item = context.item,
            player = {
                val state = mutableEngineState.value
                PlayerProgress(state.positionSeconds.seconds, itemDuration(state, file).seconds, isActive = !state.paused && !state.eof, tracks = trackPlayer.tracks.value)
            },
            scope = env.reportScope,
            notifier = env.notifier,
            isOffline = backend == null,
            offlineQueue = env.offlineQueue,
            // A stream whose server went offline keeps its position for the offline sync, as a download played online does.
            queueOnOnlineFailure = { context.shouldQueueOnReportFailure || backend != null && serverStatus[backend.serverId] == false },
            playMethod = PlayMethod.of(context.result.playMethod, context.result.isTranscoding),
            playSessionId = context.result.playSessionId,
            mediaInfo = context.result.mediaInfo,
            rememberTrackSelections = { rememberTrackSelections },
            onScrobbled = backend?.let { b ->
                val marks = env.trackerMarks() ?: return@let null
                suspend { markSameFileSiblingsWatched(env.playbackState.sameFileSiblings(context.item, context.result.mediaInfo?.partId?.toString()), b, env.notifier, marks) }
            },
            onPausedKeepalive = (backend as? PlexClient)?.takeIf { context.result.isTranscoding }?.let { plex -> suspend { plex.pingTranscodeSession(ids.transcode) } },
            canReportPlayback = { this.file === file && file.rendered && !fatal },
            hasRenderedPlayback = { file.rendered },
            endUnseen = (backend as? TranscodeStopping)?.let { b -> suspend { context.result.playSessionId?.takeIf { context.result.isTranscoding }?.let { b.stopTranscode(it) } } },
            resumeAt = file.resumeAt,
            subtitleOffIsDeliberate = { playing.subtitleOffIsDeliberate },
            burnedSubtitleStreamIndex = { playing.subtitleSourceId.takeIf { context.result.isTranscoding } },
            stopUnderWay = stopsUnderWay[context.item.globalKey],
        )
    }

    // The engine's reports

    private fun onEngineState(reported: EngineState) {
        // The unloaded engine's reports aren't the video's: it stays as it was, paused, until it opens again.
        if (suspended != null) return
        val file = file
        // A load the engine refused before it replaced the file: after the load's error, the file it plays on is current
        // again under its own load id.
        val back = file?.rollback
        val refusal = file?.error
        val outgoing = back?.file
        if (file != null && back != null && refusal != null && outgoing != null && !file.rendered && reported.loadId == outgoing.loadId && !closed) {
            Log.w(TAG) { "the engine refused the load; back to the file it plays" }
            file.rollback = null
            mutableEngineState.value = itemTime(reported, outgoing)
            val shown = refusal.withoutSecrets()
            rollBack(back, PlaybackFailure.Engine(shown), shown.message)
            // Reported before the rollback asked the file to play.
            val starts = outgoing.startsPlaying
            onEngineState(reported)
            outgoing.startsPlaying = starts
            return
        }
        if (file == null || reported.loadId != file.loadId || closed) {
            // Only the engine's state before its first load is the player's; a retired load's (its end, its position)
            // belongs to a file that's gone.
            if (lastLoadId == 0L && !closed) mutableEngineState.value = reported
            return
        }
        // A transcode whose server session is gone plays nothing more of the video: its skips, end and errors aren't the
        // video's, which stays where it was until it reopens.
        if (file.transcodeLost) return
        followOpen(file, reported)
        val error = reported.error
        if (error != null) {
            mutableEngineState.value = itemTime(reported, file)
            if (file.error == null) {
                file.error = error
                onEngineError(file, error)
            }
            return
        }
        val state = judgeEnd(file, reported)
        mutableEngineState.value = itemTime(state, file)
        trackPlayer.publish(state)
        if (!state.loaded) return
        if (!file.rendered) onFirstFrame(file, state) else if (!state.paused) file.startsPlaying = null
        followPosition(file, state)
        followPlaying(file, state)
        followStall(file, state)
        if (state.eof) onEnd(file, state)
        followServerStop()
    }

    /** Whether the server ended the reporting session, as the tracker knows it now ([SessionInfo.stoppedByServer]). */
    private fun followServerStop() {
        val stoppedByServer = tracker?.stoppedByServer == true
        if (stoppedByServer != mutableInfo.value.stoppedByServer) updateInfo { it.copy(stoppedByServer = stoppedByServer) }
    }

    /**
     * The open's progress, the HTTP statuses it latches and the 503 watchdog. Progress is a read end that moved or more
     * bytes read: a seek that reads the file up to its target to build an index yields no packet until it is there.
     */
    private fun followOpen(file: EngineFile, state: EngineState) {
        val status = state.httpErrorStatus
        if (status == 404 && file.rendered) followLostTranscode(file)
        if (status != null && status in FATAL_PLAYBACK_HTTP_STATUSES) file.latchedStatuses += status
        if (state.playbackRestarts > file.restarts) {
            file.restarts = state.playbackRestarts
            file.latchedStatuses.clear()
        }
        if (!file.rendered && status == 503) watchdog.onOpenPhase503()
        if (state.tracks.isNotEmpty() || state.durationSeconds > 0) file.outcome.onProgress()
        val read = state.cacheEndSeconds
        val bytes = state.inputBytes
        if ((read != null && read != file.lastRead) || (bytes != null && bytes != file.lastBytes)) {
            file.lastRead = read ?: file.lastRead
            file.lastBytes = bytes ?: file.lastBytes
            file.outcome.onProgress()
        }
        if (state.error != null) file.outcome.onFailed()
    }

    /**
     * A transcode that played and then answers 404 lost its session on the server: Plex ends a transcode nobody asked
     * about for three minutes (a paused app the system suspended), and Jellyfin and Emby end idle ones too. FFmpeg's hls
     * demuxer would skip each missing segment to the playlist's end, which then plays as the video's end. The video
     * reopens at the position instead, a new transcode, as a dying stream does ([SpuriousEofRecovery.onStreamDied]).
     */
    private fun followLostTranscode(file: EngineFile) {
        val playing = file.playing
        if (file.transcodeLost || !playing.result.isTranscoding || playing.context.usesLocalMedia || transition != null) return
        file.transcodeLost = true
        Log.w(TAG) { "the transcode answered 404: its server session is gone" }
        eofRecovery.onStreamDied(millis(currentItemSeconds()), serverStopped = tracker?.stoppedByServer == true)
    }

    private fun onFirstFrame(file: EngineFile, state: EngineState) {
        file.rendered = true
        file.startsPlaying = null
        file.rollback?.let(::release)
        file.rollback = null
        file.outcome.onFirstFrame()
        watchdog.disarm()
        eofRecovery.clearPark()
        val playing = file.playing
        // This request is proven: a later switch that fails restores it ([retry]).
        workingTarget = playing.target
        val item = playing.item
        val position = itemSeconds(state.positionSeconds, file)
        // The first frame's report is the playing one; a change of playing before it wasn't reported, nor is it again.
        file.wasPlaying = !state.paused && !state.eof
        tracker?.startTracking(position.seconds, itemDuration(state, file).seconds)
        val backend = playing.backend
        if (backend != null) trackStart(item, backend, trackedAt(state, file), playing = !state.paused)
        if (env.scrubPreviews && mutableInfo.value.scrubPreview == null) {
            val mediaInfo = playing.result.mediaInfo
            // A downloaded copy previews from what its download saved, offline too; a stream asks its server.
            val load: (suspend () -> ScrubPreviewSource?)? = when {
                playing.context.usesLocalMedia -> { { env.resolver.downloadedScrubPreview(item, mediaInfo) } }
                backend != null && mediaInfo != null -> { { backend.createScrubPreviewSource(item, mediaInfo) } }
                else -> null
            }
            if (load != null) {
                scope.launch {
                    val preview = loading("the scrub previews") { load() }
                    if (current === playing && mutableInfo.value.scrubPreview == null) updateInfo { it.copy(scrubPreview = preview) } else preview?.dispose()
                }
            }
        }
        // The extras the open found empty may have been a stale cached row: the server is asked again.
        if (mutableInfo.value.chapters == null && mutableInfo.value.segments == null) scope.launch { loadExtras(playing, forceRefresh = true) }
    }

    private fun followPosition(file: EngineFile, state: EngineState) {
        val positionMillis = millis(itemSeconds(state.positionSeconds, file))
        val durationMillis = millis(itemDuration(state, file))
        rearming { latch.classifyPosition(positionMillis, durationMillis) }
        eofRecovery.onPositionAdvanced(positionMillis)
        if (trackedVideo && abs(positionMillis - trackedPositionMillis) >= TRACKED_POSITION_STEP_MILLIS) {
            trackedPositionMillis = positionMillis
            env.trackers?.onPosition(trackedAt(state, file))
        }
    }

    /**
     * Runs [change] to the end latch: once it re-arms (the viewer went back from the end), the video plays on, so the
     * server hears of it again after the end's stopped report, trackers too, and it no longer [SessionInfo.ended].
     * Nothing while another item opens: this one is over, and the trackers wait for that one.
     */
    private inline fun rearming(change: () -> Unit) {
        if (reloading?.target?.itemChanged == true) return
        val wasTriggered = latch.triggered
        change()
        if (!wasTriggered || latch.triggered) return
        tracker?.resumeAfterStoppedReport()
        val file = file
        val backend = current?.backend
        if (file != null && backend != null) trackStart(file.playing.item, backend, trackedNow(file), playing = isPlaying())
        if (mutableInfo.value.ended) updateInfo { it.copy(ended = false) }
    }

    private fun followPlaying(file: EngineFile, state: EngineState) {
        val playing = !state.paused && !state.eof
        if (playing != file.wasPlaying) {
            file.wasPlaying = playing
            scope.launch {
                tracker?.sendProgress(if (playing) PlaybackReportState.PLAYING else PlaybackReportState.PAUSED)
                // Playing after a pause opens a new session where the server ended the last one.
                followServerStop()
            }
        }
        if (trackedVideo && playing != trackedPlaying) {
            trackedPlaying = playing
            env.trackers?.onPlayingChanged(playing, trackedAt(state, file))
        }
    }

    /**
     * [reported]'s end as the session takes it: an end the recovery handles ([SpuriousEofRecovery]) isn't one, nor is a
     * stacked part's end with a part after it (the next part opens). An end during a [transition] is judged once that is
     * over ([judgeHeldEnd]): a reload may replace the file, and a subtitle pick may only take a moment.
     */
    private fun judgeEnd(file: EngineFile, reported: EngineState): EngineState {
        file.heldEnd = null
        if (!reported.eof || !reported.loaded) {
            file.endJudged = false
            file.nextPartAt = null
            return reported
        }
        if (file.endJudged) return if (file.endIntercepted) reported.copy(eof = false, buffering = true) else reported
        if (transition != null) {
            file.heldEnd = reported
            return reported.copy(eof = false, buffering = true)
        }
        file.endJudged = true
        val playing = file.playing
        val timeline = playing.result.mediaInfo?.partTimeline
        val died = !playing.context.usesLocalMedia && eofRecovery.interceptEof(
            EofReport(
                positionMillis = millis(itemSeconds(reported.positionSeconds, file)),
                playerDurationMillis = if (timeline == null) millis(reported.durationSeconds) else 0,
                metadataDurationMillis = playing.item.durationMs,
                partEndMillis = timeline?.current?.end?.inWholeMilliseconds,
                transcoding = playing.result.isTranscoding,
                transportFault = reported.transportFault || reported.httpErrorStatus != null,
                fileSizeBytes = reported.fileSizeBytes,
                fileFormat = reported.fileFormat,
                serverStopped = tracker?.stoppedByServer == true,
            ),
        )
        val nextPart = if (died || timeline == null) null else timeline.parts.getOrNull(timeline.currentIndex + 1)
        nextPart?.let {
            file.nextPartAt = it.start
            // Stream ids are the part's: the next part picks its own.
            reload(playing.target.copy(startPosition = it.start, audioStreamId = null, autoStart = true), "next part")
        }
        file.endIntercepted = died || nextPart != null
        return if (file.endIntercepted) reported.copy(eof = false, buffering = true) else reported
    }

    /** Takes the end the file playing reported while a transition ran, now that it is over ([judgeEnd]). */
    private fun judgeHeldEnd() {
        file?.heldEnd?.let(::onEngineState)
    }

    /**
     * The video's real end: once per approach to the end, the stopped report at the duration, trackers
     * and what comes after it ([settleEnd]).
     */
    private fun onEnd(file: EngineFile, state: EngineState) {
        if (latch.triggered || transition != null) return
        latch.latch()
        val duration = itemDuration(state, file)
        scope.launch { tracker?.sendStoppedProgressOnce(duration.seconds) }
        trackStop(TrackedPosition(millis(duration), millis(duration)))
        scope.launch { settleEnd(file) }
    }

    /**
     * What follows [file]'s end once the queue answered: up next for a next item; a queue that couldn't be read is read
     * once more, and still failing says so; nothing next: the video [SessionInfo.ended].
     */
    private suspend fun settleEnd(file: EngineFile) {
        adjacentLoad?.join()
        fun stillEnded() = this.file === file && latch.triggered && !closed
        if (!stillEnded()) return
        var action = completionNavigationAction(adjacency.next != null, adjacency.nextStatus)
        if (action == CompletionAction.RETRY_ADJACENT) {
            loadAdjacent(file.playing)
            if (!stillEnded()) return
            action = completionNavigationAction(adjacency.next != null, adjacency.nextStatus)
        }
        when (action) {
            CompletionAction.PRESENT_NEXT -> Unit
            CompletionAction.RETRY_ADJACENT -> showNotice(T.messages.errorLoadingSeries)
            CompletionAction.EXIT -> updateInfo { it.copy(ended = true) }
        }
    }

    // Failures

    private fun onEngineError(file: EngineFile, error: EngineError) {
        val shown = error.withoutSecrets()
        Log.w(TAG) { "engine error (${shown.kind}, HTTP ${shown.httpStatus}): ${shown.message}" }
        val cause = when {
            shown.kind == EngineErrorKind.AUDIO_OUTPUT -> FailureCause.AUDIO_OUTPUT
            shown.httpStatus == 500 || shown.httpStatus == 509 -> FailureCause.SERVER_HTTP_LIMIT
            shown.httpStatus == 404 -> FailureCause.SERVER_HTTP_404
            (shown.kind == EngineErrorKind.DECODE || shown.kind == EngineErrorKind.FORMAT) && !file.rendered -> FailureCause.STREAM_INIT
            else -> null
        }
        decide(file, cause, shown)
    }

    /** A failure of the open that the engine never reported: the 503 watchdog's, or the open deadline's. */
    private fun onOpenFailure(cause: FailureCause, error: EngineError) {
        val file = file ?: return
        if (file.rendered && cause == FailureCause.SERVER_HTTP_503) return
        file.outcome.abort(error.message)
        decide(file, cause, error)
    }

    private fun decide(file: EngineFile, cause: FailureCause?, error: EngineError) {
        if (fatal || this.file !== file) return
        val playing = file.playing
        val transcodeOffered = offersTranscode(
            capabilities = playing.backend?.capabilities,
            directPlay = !playing.context.usesLocalMedia && !playing.result.isTranscoding,
            fallbackAlreadyUsed = transcodeFallbackUsed || playing.target.forceTranscode,
        )
        val failure = when (resolvePlaybackFailureAction(cause, file.latchedStatuses.toSet() + listOfNotNull(error.httpStatus?.takeIf { it == 403 }))) {
            PlaybackFailureAction.PLAYBACK_NOT_ALLOWED -> PlaybackFailure.Server(PlaybackFailureReason.PLAYBACK_NOT_ALLOWED, T.messages.playbackNotAllowedBody)
            PlaybackFailureAction.SERVER_LIMIT -> PlaybackFailure.ServerLimit(transcodeOffered)
            PlaybackFailureAction.MEDIA_UNREADABLE -> PlaybackFailure.Server(PlaybackFailureReason.NO_PLAYABLE_SOURCE, T.messages.mediaUnreadableBody)
            PlaybackFailureAction.SERVER_BUSY -> PlaybackFailure.Server(PlaybackFailureReason.SERVER_UNAVAILABLE, T.messages.serverBusyBody)
            PlaybackFailureAction.UNPLAYABLE -> PlaybackFailure.Engine(error, transcodeOffered)
            PlaybackFailureAction.FATAL -> PlaybackFailure.Engine(error)
        }
        fail(failure)
    }

    /** Shows [failure] and latches it: the engine pauses, reports stop until the next open. */
    private fun fail(failure: PlaybackFailure) {
        fatal = true
        file?.failure = failure
        watchdog.disarm()
        endStall()
        file?.outcome?.abort("failed")
        output.setPaused(true)
        tracker?.stopTracking()
        if (trackedVideo && trackedPlaying) {
            trackedPlaying = false
            file?.let { f -> env.trackers?.onPlayingChanged(false, trackedNow(f)) }
        }
        updateInfo { it.copy(resolving = false, failure = failure) }
    }

    private fun failStart(error: Exception) {
        Log.w(TAG, error) { "the playback couldn't start" }
        val classified = error as? PlaybackException ?: classifyPlaybackFailure(error)
        fail(PlaybackFailure.Server(classified.reason, classified.message ?: T.messages.playbackFailed))
    }

    // Actions

    /**
     * Opens again what failed: after a switch away from a file that played (another version, quality or track of the
     * item), that file at the position the switch asked for; the part that didn't open after the one that ended; else
     * the failed file, from the position when it showed a frame.
     */
    override fun retry() {
        if (closed || mutableInfo.value.failure == null) return
        val playing = current
        val request = request ?: return
        if (playing == null) return start(request)
        val failed = playing.target
        val working = workingTarget
        val nextPart = file?.nextPartAt
        val target = when {
            nextPart != null -> failed.copy(startPosition = nextPart, audioStreamId = null)
            working != null && working.item.globalKey == failed.item.globalKey && !working.sameSourceAs(failed) ->
                working.copy(startPosition = failed.startPosition ?: working.startPosition, itemChanged = false)
            file?.rendered == true -> failed.copy(startPosition = currentItemSeconds().seconds)
            else -> failed
        }.copy(autoStart = true)
        val shown = mutableInfo.value.failure
        updateInfo { it.copy(failure = null, resolving = true) }
        reload(target, "retry", showError = false, restoreFailure = shown)
    }

    override fun playNextEpisode() {
        val next = adjacency.next ?: return
        if (closed) return
        // Started by the end of the video or from its credits (up next, its countdown, picture in picture): a server
        // blip that fails it offers it again.
        val atEnd = latch.triggered || finishesIfClosed()
        scope.launch {
            if (playItem(next) != ReloadOutcome.FAILED || !atEnd || reloadFailure != PlaybackFailureReason.SERVER_UNAVAILABLE) return@launch
            if (adjacency.next != null) updateInfo { it.copy(nextFailures = it.nextFailures + 1) }
        }
    }

    /**
     * The item before, looked up in the show where the queue starts at the episode playing ([SessionInfo.mayHaveEarlier]);
     * with none, this one from its start. Whether past its first seconds it restarts is the store's.
     */
    override fun playPreviousEpisode() {
        if (closed || earlierLookup?.isActive == true) return
        val previous = adjacency.previous
        val playing = current
        if (previous != null) {
            scope.launch { playItem(previous) }
        } else if (playing != null && mutableInfo.value.mayHaveEarlier) {
            earlierLookup = scope.launch {
                val earlier = withTimeoutOrNull(EARLIER_LOOKUP_TIMEOUT) { env.queue.earlierEpisode(playing.item, playing.result.mediaInfo?.partId?.toString()) }
                if (earlier != null) playItem(earlier) else engine.seek(0.0, exact = false)
            }
        } else {
            engine.seek(0.0, exact = false)
        }
    }

    override fun playQueueItem(key: String) {
        val item = queueItems[key] ?: return Log.w(TAG) { "queue pick $key: not in the queue shown" }
        if (closed) return
        scope.launch {
            val outcome = playItem(item)
            if (outcome != ReloadOutcome.OPENED) Log.w(TAG) { "queue pick $key: $outcome" }
        }
    }

    /**
     * Another item in place, with what moves on with the viewer: the playing version by its signature (another item
     * lists its versions in its own order), the quality, and the audio and subtitle choices. With
     * `follow_server_track_selections` on, no track choice moves on and the server's selection plays.
     */
    private suspend fun playItem(item: MediaItem): ReloadOutcome {
        val playing = current ?: return ReloadOutcome.REJECTED
        val tracks = if (env.settings.value(AppSettings.followServerTrackSelections)) {
            CarriedTracks()
        } else {
            CarriedTracks(audioPreference, PreferredSubtitle.demoteToIntent(subtitlePreference), PreferredSubtitle.demoteToIntent(secondarySubtitlePreference))
        }
        val carriedQuality = quality?.preset ?: playing.target.quality
        val shuffleFromStart = env.playbackState.isShuffleActive && env.settings.value(AppSettings.shuffleStartsFromBeginning)
        val target = Target(
            item = item,
            backend = playing.backend,
            mediaIndex = 0,
            mediaSourceId = null,
            versionSignature = playing.result.availableVersions.getOrNull(playing.source.mediaIndex)?.signature,
            quality = carriedQuality,
            audioStreamId = null,
            startPosition = resolveOpenResumePosition(null, shuffleFromStart, viewOffsetMs = resumeOffset(item)),
            forceTranscode = false,
            autoStart = true,
            itemChanged = true,
        )
        return reload(target, "item change", carries = tracks).await()
    }

    /** Where [item] was left, in milliseconds: in this player when it played here, else as its server listed it. */
    private fun resumeOffset(item: MediaItem): Long? {
        val key = item.globalKey
        return if (key in changedOffsets) changedOffsets[key] else item.viewOffsetMs
    }

    /**
     * Opens [item]'s version [mediaIndex] ([mediaSourceId]) in place for a watch-together room, once a reload under way
     * is over: paused for the room to start it, at the item's saved position, on its own tracks, with nothing shown when
     * it fails (the file playing stays). SUPERSEDED when the room no longer [wants] it after the wait; REJECTED when the
     * session plays nothing (yet) or closed; FAILED when the item's server is unknown or its file didn't resolve.
     */
    suspend fun openForRoom(item: MediaItem, mediaIndex: Int, mediaSourceId: String?, wants: () -> Boolean): ReloadOutcome {
        while (true) {
            val running = transition ?: break
            running.join()
        }
        val playing = current
        if (closed || playing == null) return ReloadOutcome.REJECTED
        if (!wants()) return ReloadOutcome.SUPERSEDED
        val backend = item.serverId?.let { env.servers.client(ServerId(it)) } ?: return ReloadOutcome.FAILED
        val target = Target(
            item = item,
            backend = backend,
            mediaIndex = mediaIndex,
            mediaSourceId = mediaSourceId,
            versionSignature = null,
            quality = playing.target.quality,
            audioStreamId = null,
            startPosition = resolveOpenResumePosition(viewOffsetMs = item.viewOffsetMs),
            forceTranscode = false,
            autoStart = false,
            itemChanged = true,
        )
        return reload(target, "watch together media switch", showError = false, carries = CarriedTracks()).await()
    }

    override fun onSeek(seconds: Double) {
        val file = file ?: return
        if (closed) return
        earlierLookup?.cancel()
        if (mutableInfo.value.failure != null && eofRecovery.parked) {
            updateInfo { it.copy(failure = null) }
            eofRecovery.retry(seconds)
            return
        }
        val state = mutableEngineState.value
        if (trackedVideo) {
            trackedPositionMillis = millis(seconds)
            env.trackers?.onPosition(TrackedPosition(millis(seconds), millis(itemDuration(state, file))))
        }
        if (seconds < itemDuration(state, file) - CompletionLatch.REARM_WINDOW_MILLIS / 1000.0) rearming { latch.reset() }
    }

    /**
     * The store's seek, in the item's time ([engine]): another part than the open one opens there, and so does the file
     * of a switch of the item that reloads ([reload]).
     */
    private fun seekItem(seconds: Double, exact: Boolean) {
        val file = file ?: return output.seek(seconds, exact)
        val covered = file.playing.result.mediaInfo?.partTimeline?.covers(seconds.seconds) != false
        if (covered) output.seek(seconds - file.partStart, exact)
        val reload = reloading
        if (reload != null) {
            if (!reload.target.itemChanged) reload.target = reload.target.copy(startPosition = seconds.seconds)
        } else if (!covered) {
            // Stream ids are the part's: the other part picks its own.
            reload(file.playing.target.copy(startPosition = seconds.seconds, audioStreamId = null, autoStart = plays()), "part change")
        }
    }

    override fun onTrackSelected(kind: TrackKind, id: Long?) {
        val manager = trackManager ?: return
        val tracks = mutableEngineState.value.tracks
        scope.launch {
            when (kind) {
                TrackKind.AUDIO -> {
                    val track = tracks.firstOrNull { it.kind == kind && it.id == id }?.toNativeAudioTrack() ?: return@launch
                    audioPreference = track
                    if (manager.onAudioTrackSelectedByUser(track)) followServerSubtitle()
                }
                TrackKind.SUBTITLE -> {
                    val track = tracks.firstOrNull { it.kind == kind && it.id == id }?.let { it.toNativeSubtitleTrack(trackPlayer.uriOf(it.id)) } ?: NativeSubtitleTrack.OFF
                    subtitlePreference = if (track == NativeSubtitleTrack.OFF) PreferredSubtitle.Off else PreferredSubtitle.Native(track)
                    current?.subtitleOffIsDeliberate = true
                    manager.onSubtitleTrackSelectedByUser(track)
                }
                TrackKind.VIDEO -> {}
            }
            tracker?.onTracksChanged()
        }
    }

    /** Hidden isn't off: the reports say nothing of the subtitle, which the server would keep as the item's choice. */
    override fun onSubtitlesHidden(hidden: Boolean) {
        current?.subtitleOffIsDeliberate = !hidden
    }

    override fun onSecondSubtitleSelected(id: Long?) {
        val track = mutableEngineState.value.tracks.firstOrNull { it.kind == TrackKind.SUBTITLE && it.id == id }
        secondarySubtitlePreference = track?.let { PreferredSubtitle.Native(it.toNativeSubtitleTrack(trackPlayer.uriOf(it.id))) } ?: PreferredSubtitle.Off
    }

    /**
     * Fetches [sidecars] alongside the open ([SidecarFetcher], with the stream's headers; one not preloaded, which the
     * server may extract from the file first, within [SidecarFetcher.EXTRACTION_TIMEOUT]) and adds each one's local
     * file to the engine once [file] is loaded (its first frame), in the order they come: `sub-add` before then lists
     * nothing. One on its way or added already isn't asked for again; one that fails or times out is left out, and none
     * is added to a file that failed or was left.
     */
    private fun addSidecars(file: EngineFile, sidecars: List<PlaybackSubtitleSidecar>) {
        val stream = file.playing.result.videoUrl ?: return
        val headers = file.playing.context.streamHeaders.orEmpty()
        for (sidecar in sidecars) {
            val track = sidecar.track
            val asked = file.sidecarFetches[sidecar]
            if (asked != null && (asked.isActive || track.url in file.sidecarUrls.values)) continue
            val timeout = if (sidecar.preload) SidecarFetcher.TIMEOUT else SidecarFetcher.EXTRACTION_TIMEOUT
            file.sidecarFetches[sidecar] = scope.async {
                val local = env.sidecars.fetch(track.url, stream, headers, timeout) ?: return@async false
                if (!file.outcome.firstFrame.await() || closed || this@PlaybackSession.file !== file) return@async false
                file.sidecarUrls[local] = track.url
                output.addSubtitle(local, track.title, track.language)
                true
            }
        }
    }

    override fun setAutoPlayNext(enabled: Boolean) {
        if (closed) return
        updateInfo { it.copy(nextEpisode = it.nextEpisode?.copy(autoplay = enabled)) }
        scope.launch { env.settings.set(AppSettings.autoPlayNextEpisode, enabled) }
    }

    override fun selectVersion(index: Int) {
        val playing = current ?: return
        val version = playing.result.availableVersions.getOrNull(index) ?: return
        if (closed || reloading == null && index == playing.source.mediaIndex) return
        scope.launch { versionPreferences.save(playing.item, MediaVersionPreference.forVersion(version, index, env.clock.now())) }
        val base = switchBase(playing)
        if (base.item.globalKey == playing.item.globalKey) {
            reload(base.copy(mediaIndex = index, mediaSourceId = version.id, versionSignature = null, audioStreamId = null), "version switch") { it.copy(versionIndex = index) }
        } else {
            // Another item opening: it takes the version that matches this one.
            reload(base.copy(versionSignature = version.signature), "version switch")
        }
    }

    override fun selectQuality(preset: TranscodeQualityPreset) {
        val playing = current ?: return
        if (closed || reloading == null && preset == playing.target.quality) return
        val picked = (quality ?: StartupQuality(preset, explicit = true)).picked(preset)
        reload(switchBase(playing).copy(quality = preset, forceTranscode = false), "quality switch", picked = picked) { it.copy(quality = it.quality?.copy(selected = preset)) }
    }

    override fun selectSourceTrack(kind: TrackKind, id: Int?) {
        val playing = current ?: return
        if (closed) return
        when (kind) {
            TrackKind.AUDIO -> {
                val streamId = id ?: return
                if (reloading == null && streamId == (pendingAudioPick ?: playing.target.audioStreamId)) return
                playing.result.mediaInfo?.audioTracks?.firstOrNull { it.id == streamId }?.let { row ->
                    audioPreference = PlaybackSubtitleResolver.audioTrackForSource(row)
                }
                val base = switchBase(playing)
                when {
                    // Another item opening: it takes the audio preference the pick set.
                    base.item.globalKey != playing.item.globalKey -> reload(base, "audio switch")
                    playing.backend !is PlexClient || trackManager == null -> reloadAudio(playing, base, streamId)
                    // As Plex's own players: the pick is stored first, the server re-picks the subtitle for the new
                    // audio, and the transcode restarts with both.
                    else -> scope.launch {
                        val pick = ++audioPicks
                        pendingAudioPick = streamId
                        // Another reload may open the part again meanwhile: the pick is stored and goes on from there.
                        val subtitle = audioPickSaves.withLock {
                            val stored = samePartNow(playing) != null && trackManager?.onSourceAudioSelectedByUser(streamId) == true
                            if (stored) serverSubtitle(playing) else null
                        }
                        if (pick != audioPicks) return@launch
                        pendingAudioPick = null
                        val now = samePartNow(playing) ?: return@launch
                        // Taken back to what plays before the pick between was stored.
                        if (reloading == null && now.target.audioStreamId == streamId) return@launch
                        val from = switchBase(now)
                        if (from.item.globalKey == now.item.globalKey) reloadAudio(now, from, streamId, subtitle)
                    }
                }
            }
            TrackKind.SUBTITLE -> scope.launch { switchSourceSubtitle(id?.let { SourceSubtitleChoice.Source(it) } ?: SourceSubtitleChoice.Off) }
            TrackKind.VIDEO -> {}
        }
    }

    /** What plays now, while that is still the part of [playing]'s item. */
    private fun samePartNow(playing: Playing): Playing? = current?.takeIf {
        !closed && it.item.globalKey == playing.item.globalKey && it.result.mediaInfo?.partId == playing.result.mediaInfo?.partId
    }

    /**
     * What a pick in the player changes: the target of the reload under way, which the pick's reload replaces, else the
     * file playing's, at the playhead and resuming if it plays.
     */
    private fun switchBase(playing: Playing): Target =
        reloading?.target ?: playing.target.copy(startPosition = currentItemSeconds().seconds, autoStart = plays(), itemChanged = false)

    override fun cycleSourceSubtitles() {
        if (closed || current == null) return
        pendingSubtitleCycles++
        if (subtitleCycleDrain != null) return
        subtitleCycleDrain = scope.launch {
            try {
                drainSubtitleCycles()
            } finally {
                pendingSubtitleCycles = 0
                subtitleCycleDrain = null
            }
        }
    }

    /**
     * Applies the pending presses as one switch whenever no transition runs; presses made during it wait for the next.
     * A reload that left no server catalog drops the presses that aimed at it.
     */
    private suspend fun drainSubtitleCycles() {
        while (!closed && pendingSubtitleCycles > 0) {
            var running = transition
            while (running != null && running.isActive) {
                running.join()
                running = transition
            }
            val playing = current ?: return
            val ids = mutableInfo.value.sourceSubtitles.map { it.id }
            if (closed || ids.isEmpty()) return
            val advances = pendingSubtitleCycles
            val shown = playing.subtitleSourceId?.takeIf { it in ids }?.let { SourceSubtitleChoice.Source(it) } ?: SourceSubtitleChoice.Off
            val target = PlaybackSubtitleResolver.advanceSourceChoice(ids, shown, advances)
            if (switchSourceSubtitle(target) == SourceSwitchOutcome.BUSY) continue
            pendingSubtitleCycles -= advances
        }
    }

    override fun forceTranscode() {
        val playing = current ?: return
        val failure = mutableInfo.value.failure ?: return
        if (closed || !failure.transcodeOffered) return
        transcodeFallbackUsed = true
        file?.latchedStatuses?.clear()
        updateInfo { it.copy(failure = null, resolving = true) }
        // A transcode that can't even start shows the failure again, without the offer it used.
        val restore = when (failure) {
            is PlaybackFailure.Engine -> failure.copy(transcodeOffered = false)
            is PlaybackFailure.ServerLimit -> failure.copy(transcodeOffered = false)
            is PlaybackFailure.Server -> failure
        }
        reload(playing.target.copy(forceTranscode = true, autoStart = true), "transcode fallback", restoreFailure = restore)
    }

    /** What the last subtitle search found, and for which item (its global key), however often that loads anew. */
    private var foundSubtitles: Pair<String, List<PlexSubtitleSearchResult>>? = null

    override suspend fun searchSubtitles(language: String, title: String?): List<SubtitleSearchHit> {
        val playing = current ?: return emptyList()
        val plex = playing.backend as? PlexClient ?: error("subtitle search is Plex's")
        val results = plex.searchSubtitles(playing.item.id, language, title)
        foundSubtitles = playing.item.globalKey to results
        return results.map { r ->
            SubtitleSearchHit(r.key, r.title ?: r.language ?: r.key, listOfNotNull(r.providerTitle, r.codec?.uppercase()).joinToString(" · ").ifEmpty { null })
        }
    }

    override suspend fun downloadSubtitle(key: String): SubtitleDownloadOutcome {
        val playing = current ?: return SubtitleDownloadOutcome.NOT_APPLIED
        val plex = playing.backend as? PlexClient ?: error("subtitle download is Plex's")
        val result = foundSubtitles?.takeIf { (item, _) -> item == playing.item.globalKey }?.second?.firstOrNull { it.key == key }
            ?: error("no search result $key")
        return PlexSubtitleDownloader(plex).downloadAndApply(
            ratingKey = playing.item.id,
            result = result,
            searchLanguage = result.languageCode ?: result.language ?: "en",
            existingSourceIds = playing.result.mediaInfo?.subtitleTracks.orEmpty().map { it.id }.toSet(),
            position = { currentItemSeconds().seconds },
            isCurrent = { current?.item?.globalKey == playing.item.globalKey && !closed },
            switchToSource = { id -> switchSubtitleSource(id) },
        )
    }

    private suspend fun switchSubtitleSource(id: Int): SourceSwitchOutcome {
        val playing = current ?: return SourceSwitchOutcome.UNAVAILABLE
        subtitlePreference = PreferredSubtitle.Native(NativeSubtitleTrack(id = sourceTrackId(id)))
        return reloadForSubtitle(playing, "downloaded subtitle")
    }

    /**
     * The server subtitle [choice] picked: the engine's own track for that stream when it has one (a sidecar added at
     * open, or the file's own track while the server burns nothing in), else a reload with it. A transcode reloads when
     * the change needs a new burn-in: something is burned in now, or the target has no sidecar. A sidecar the engine
     * hasn't listed yet is fetched if need be and selected once it shows up. Picking the current choice again reloads
     * nothing. Another subtitle switch under way finishes first; a reload under way is replaced by one with [choice].
     */
    private suspend fun switchSourceSubtitle(choice: SourceSubtitleChoice, persist: Boolean = true): SourceSwitchOutcome {
        while (reloading == null) {
            val lease = transition ?: break
            lease.join()
        }
        val playing = current ?: return SourceSwitchOutcome.UNAVAILABLE
        if (closed) return SourceSwitchOutcome.UNAVAILABLE
        if (reloading == null) {
            val lease = Job()
            transition = lease
            val selected = try {
                selectSourceSubtitleLocally(playing, choice, persist)
            } finally {
                lease.complete()
                if (transition === lease) transition = null
                judgeHeldEnd()
            }
            if (closed || current !== playing) return SourceSwitchOutcome.SUPERSEDED
            if (selected) return SourceSwitchOutcome.APPLIED
            val shown = playing.subtitleSourceId?.let { SourceSubtitleChoice.Source(it) } ?: SourceSubtitleChoice.Off
            if (choice == shown) return SourceSwitchOutcome.UNCHANGED
        }
        val id = (choice as? SourceSubtitleChoice.Source)?.id
        val track = id?.let { PlaybackSubtitleResolver.preferredTrackForSource(playing.result.mediaInfo, it) }
        subtitlePreference = track?.let { PreferredSubtitle.Native(it) } ?: PreferredSubtitle.Off
        val sameItem = switchBase(playing).item.globalKey == playing.item.globalKey
        return reloadForSubtitle(playing, "subtitle switch") { if (sameItem) it.copy(sourceSubtitles = it.sourceSubtitles.map { s -> s.copy(selected = s.id == id) }) else it }
    }

    /** Applies [choice] to the engine without a reload; false when only a reload can show it. */
    private suspend fun selectSourceSubtitleLocally(playing: Playing, choice: SourceSubtitleChoice, persist: Boolean): Boolean {
        val manager = trackManager ?: return false
        val result = playing.result
        val rows = result.mediaInfo?.subtitleTracks.orEmpty()
        val shownId = playing.subtitleSourceId
        val targetId = (choice as? SourceSubtitleChoice.Source)?.id
        val target = targetId?.let { id -> rows.firstOrNull { it.id == id } }
        fun sidecarOf(id: Int) = result.subtitleSidecars.firstOrNull { it.sourceStreamId == id }
        fun isCurrent() = !closed && current === playing
        val renegotiate = PlaybackSubtitleResolver.burnRequiresRenegotiation(
            isTranscoding = result.isTranscoding,
            currentSourceStreamId = shownId,
            currentSelectionHasSidecar = shownId != null && sidecarOf(shownId) != null,
            targetIsOff = targetId == null,
            targetHasSidecar = target != null && sidecarOf(target.id) != null,
        )
        if (renegotiate) return false

        if (targetId == null) {
            trackPlayer.selectSecondarySubtitleTrack(NativeSubtitleTrack.OFF)
            secondarySubtitlePreference = PreferredSubtitle.Off
            trackPlayer.selectSubtitleTrack(NativeSubtitleTrack.OFF)
            if (!isCurrent()) return false
            commitSourceSubtitle(playing, manager, NativeSubtitleTrack.OFF, null, persist)
            return true
        }
        target ?: return false
        val sidecar = sidecarOf(targetId)
        val tracks = trackPlayer.tracks.value
        val native = PlaybackSubtitleResolver.nativeTrackForSource(
            source = target,
            nativeTracks = tracks.subtitle,
            allSourceTracks = rows,
            sidecarUrl = sidecar?.track?.url,
            currentSourceStreamId = shownId,
            selectedNativeTrack = tracks.selectedSubtitle,
        )
        if (native == null) {
            if (!result.isTranscoding || sidecar == null) return false
            // Not listed yet (preloaded still loading, or a lazy server-extracted track): hide any previous subtitle,
            // fetch on demand if needed, and let the manager select it once the engine lists it.
            if (tracks.selectedSubtitle != null && tracks.selectedSubtitle != NativeSubtitleTrack.OFF) {
                trackPlayer.selectSubtitleTrack(NativeSubtitleTrack.OFF)
                if (!isCurrent()) return false
            }
            file?.let { addSidecars(it, listOf(sidecar)) }
            val deferred = PlaybackSubtitleResolver.subtitleTrackForSource(target, sidecar)
            manager.preferredSubtitle = PreferredSubtitle.Native(deferred)
            commitSourceSubtitle(playing, manager, deferred, targetId, persist)
            if (!isCurrent()) return false
            manager.applyTrackSelectionWhenReady()
            return true
        }
        trackPlayer.selectSubtitleTrack(native)
        if (!isCurrent()) return false
        commitSourceSubtitle(playing, manager, native, targetId, persist)
        return true
    }

    /**
     * Keeps [track] (server stream [sourceId]; null: off) as the viewer's pick, carried on and, when [persist], written
     * to the server.
     */
    private suspend fun commitSourceSubtitle(playing: Playing, manager: TrackManager, track: NativeSubtitleTrack, sourceId: Int?, persist: Boolean) {
        val reference = sourceId?.let { PlaybackSubtitleResolver.preferredTrackForSource(playing.result.mediaInfo, it) }
        subtitlePreference = reference?.let { PreferredSubtitle.Native(it) } ?: PreferredSubtitle.Off
        playing.subtitleSourceId = sourceId
        playing.subtitleOffIsDeliberate = true
        updateInfo { it.copy(sourceSubtitles = sourceSubtitles(playing)) }
        if (persist) manager.onSubtitleTrackSelectedByUser(track, sourceId) else manager.invalidatePendingSelection().await()
        tracker?.onTracksChanged()
    }

    /**
     * Reloads [playing]'s item at [base] with the server's audio stream [streamId]; with [subtitle], the subtitle the
     * server picked for it, shown instead of the current one.
     */
    private fun reloadAudio(playing: Playing, base: Target, streamId: Int, subtitle: SourceSubtitleChoice? = null) {
        val subtitleId = (subtitle as? SourceSubtitleChoice.Source)?.id
        if (subtitle != null) {
            subtitlePreference = subtitleId?.let { PlaybackSubtitleResolver.preferredTrackForSource(playing.result.mediaInfo, it) }
                ?.let { PreferredSubtitle.Native(it) } ?: PreferredSubtitle.Off
        }
        reload(base.copy(audioStreamId = streamId), "audio switch") { info ->
            val shown = info.copy(sourceAudio = info.sourceAudio.map { it.copy(selected = it.id == streamId) })
            if (subtitle == null) shown else shown.copy(sourceSubtitles = shown.sourceSubtitles.map { it.copy(selected = it.id == subtitleId) })
        }
    }

    /**
     * Plex re-selects a part's subtitle when an audio pick is stored on it (the account's subtitle mode, such as shown
     * with foreign audio), and its own players re-read the item and show that selection: so does this. The server
     * already holds it, so nothing is written back.
     */
    private suspend fun followServerSubtitle() {
        val playing = current ?: return
        val choice = serverSubtitle(playing) ?: return
        if (closed || current !== playing) return
        val shown = shownSubtitleSource(playing)?.let { SourceSubtitleChoice.Source(it) } ?: SourceSubtitleChoice.Off
        if (choice != shown) switchSourceSubtitle(choice, persist = false)
    }

    /** The subtitle the Plex server selects now on the part [playing] plays; null when it can't be read. */
    private suspend fun serverSubtitle(playing: Playing): SourceSubtitleChoice? {
        val plex = playing.backend as? PlexClient ?: return null
        val info = playing.result.mediaInfo ?: return null
        val partId = info.partId ?: return null
        return try {
            plex.selectedSubtitle(playing.item.id, partId, info.mediaIndex ?: 0, info.mediaSourceId, currentItemSeconds().seconds)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, e) { "Could not read the subtitle the server selected for the new audio" }
            null
        }
    }

    /** The server stream the viewer sees as the subtitle: burned in or a sidecar on a transcode, else the engine's. */
    private fun shownSubtitleSource(playing: Playing): Int? {
        if (playing.result.isTranscoding) return playing.subtitleSourceId
        val tracks = trackPlayer.tracks.value
        val selected = tracks.selectedSubtitle?.takeIf { it.id != NativeSubtitleTrack.OFF.id } ?: return null
        return findSourceTrackForNativeSubtitle(selected, playing.result.mediaInfo?.subtitleTracks.orEmpty(), tracks.subtitle)?.id
    }

    private suspend fun reloadForSubtitle(playing: Playing, reason: String, shows: (SessionInfo) -> SessionInfo = { it }): SourceSwitchOutcome =
        when (reload(switchBase(playing), reason, shows = shows).await()) {
            ReloadOutcome.OPENED -> SourceSwitchOutcome.APPLIED
            ReloadOutcome.REJECTED -> SourceSwitchOutcome.BUSY
            ReloadOutcome.SUPERSEDED -> SourceSwitchOutcome.SUPERSEDED
            ReloadOutcome.FAILED -> SourceSwitchOutcome.FAILED
        }

    override suspend fun loadFileInfo(): MediaFileInfo? {
        val playing = current ?: return null
        val server = playing.backend?.getFileInfo(playing.item)
        val quality = playing.result.downloadedQuality
        if (quality.isOriginal) return server
        return transcodedCopyFileInfo(server, playing.result.selectedMediaIndex, quality, playing.item.durationMs)
    }

    override fun onSyncOffsetChanged(audio: Boolean, seconds: Double) {
        val item = current?.item ?: return
        val ms = (seconds * 1000).roundToLong().toInt().coerceIn(ScopedPlayerPrefs.MIN_SYNC_OFFSET_MS, ScopedPlayerPrefs.MAX_SYNC_OFFSET_MS)
        syncOffsets.recordApplied(if (audio) SyncOffsetKind.AUDIO else SyncOffsetKind.SUBTITLE, ms)
        val pref = if (audio) ScopedPlayerPrefs.audioSyncOffset else ScopedPlayerPrefs.subtitleSyncOffset
        scope.launch { ScopedPlayerPrefs.write(env.settings, pref, item, ms, env.clock.now().toEpochMilliseconds()) }
    }

    override fun onSpeedChanged(speed: Double) {
        val item = current?.item ?: return
        scope.launch { ScopedPlayerPrefs.write(env.settings, ScopedPlayerPrefs.playbackSpeed, item, speed, env.clock.now().toEpochMilliseconds()) }
    }

    /** The session asks nothing ([SessionInfo.choice] stays null): an answer only clears what shows. */
    override fun answerChoice(index: Int?) = updateInfo { it.copy(choice = null) }

    /** As the engine's error for [status] would ([onEngineError]), the 503 as its watchdog's: the failure decides. */
    override fun simulateHttpError(status: Int) {
        val file = file ?: return
        decide(file, SimulatedHttpError.cause(status), SimulatedHttpError.of(status))
    }

    override fun finishesIfClosed(): Boolean {
        val file = file ?: return false
        return !closed && file.rendered && !mutableInfo.value.live &&
            pastCredits(currentItemSeconds(), itemDuration(mutableEngineState.value, file), creditsStart())
    }

    override fun opensPlaying(): Boolean {
        if (closed) return false
        return when {
            reloading != null -> plays()
            attempt?.isActive == true -> !roomOwnsStart() && request?.roomStart != true && pauseAsked != true
            else -> file?.startsPlaying != null && mutableInfo.value.failure == null && plays()
        }
    }

    override fun close() {
        if (closed) return
        val file = file
        val playhead = currentItemSeconds()
        // Left from its credits (or past 90% without them) the item is finished, as an advance from there finishes it:
        // its end is reported, since the servers mark played only past their own threshold and keep a resume point.
        val duration = file?.let { itemDuration(mutableEngineState.value, it) } ?: 0.0
        val position = if (finishesIfClosed()) duration else playhead
        val tracker = tracker
        file?.let { trackStop(trackedNow(it)) }
        closed = true
        mutablePlayingKey.value = null
        mutableOpened.value = null
        output.setListener(null)
        attempt?.cancel()
        transition?.cancel()
        watchdog.disarm()
        file?.outcome?.abort("the player closed")
        trackManager?.dispose()
        file?.rollback?.let(::release)
        mutableInfo.value.scrubPreview?.dispose()
        states.close()
        val stops = stopsUnderWay.values.toList()
        val retirement = env.reportScope.async {
            // An open that showed no frame still ends its server session (a transcode it started): the tracker
            // reports it at the last reportable position, without a scrobble.
            tracker?.sendStoppedProgressOnce(position.seconds)
            tracker?.dispose()
            stops.joinAll()
        }
        env.videoSessions.retire(retirement)
        scope.cancel()
        output.release()
    }

    /**
     * The app sat in the background on a TV: the video, paused, gives the engine's decoders back for other apps (the
     * engine unloads it) and its server session ends (the stopped report, retried while the TV's network wakes), keeping
     * where it was for [restoreAfterBackground]. False while a reload or the first frame is on its way: ask again later.
     */
    override fun suspendInBackground(): Boolean {
        val file = file
        if (closed || suspended != null || file == null || fatal) return true
        if (transition != null || !file.rendered) return false
        val position = currentItemSeconds()
        val duration = itemDuration(mutableEngineState.value, file)
        suspended = Suspended(file.playing.item.globalKey, position)
        Log.i(TAG) { "suspending in the background at $position s" }
        trackStop(trackedNow(file))
        val tracker = tracker
        tracker?.stopTracking()
        output.stop()
        if (tracker != null) {
            env.reportScope.launch {
                tracker.sendStoppedProgressOnce(position.seconds)
                tracker.redeliverStoppedReport(position.seconds, duration.seconds) { suspended != null && !closed && this@PlaybackSession.tracker === tracker }
            }
        }
        return true
    }

    /**
     * Back from [suspendInBackground]: the same item opens again where it was, paused, with the tracks the viewer
     * chose, as a fresh playback decision on the server; one that fails shows the failure.
     */
    override suspend fun restoreAfterBackground() {
        val held = suspended ?: return
        suspended = null
        val playing = current ?: return
        if (closed || playing.item.globalKey != held.key) return
        val target = playing.target.copy(startPosition = held.positionSeconds.seconds, autoStart = false, itemChanged = false)
        if (reload(target, "background restore", showError = false).await() == ReloadOutcome.FAILED) {
            fail(PlaybackFailure.Server(PlaybackFailureReason.UNKNOWN, T.messages.playbackFailed))
        }
    }

    // Reloads

    /**
     * Reopens the video as [target] says, in place, the player showing it resolving with [shows] applied (a pick's
     * selection). The old file is paused, its stopped report delivered (at its end when [target] is another item and
     * the old one was left past its credits, [pastCredits]) and trackers told it stopped before the new one resolves; a
     * download's report is only sent, not waited for ([stopsUnderWay]). A reload still resolving is replaced
     * ([ReloadOutcome.SUPERSEDED]): this one goes back, if it fails, to the file before both. One already opening its
     * file, or a subtitle switch, is waited for. A pause or play asked for meanwhile is how the new file opens (unless
     * a room starts it), and a seek in the item where: one into another part than the one resolved resolves again.
     * A resolve that fails, or a load the engine refuses, rolls back to the old file ([rollBack]), with the quality
     * preference before [picked] and the tracks before [carries], another item's.
     */
    private fun reload(
        target: Target,
        reason: String,
        showError: Boolean = true,
        restoreFailure: PlaybackFailure? = null,
        picked: StartupQuality? = null,
        carries: CarriedTracks? = null,
        shows: (SessionInfo) -> SessionInfo = { it },
    ): Deferred<ReloadOutcome> {
        if (closed || current == null) return CompletableDeferred(ReloadOutcome.REJECTED)
        // Something else opens, or the episode it found: nothing of it is left to do.
        earlierLookup?.cancel()
        val running = reloading
        val replaced = running?.takeUnless { it.opening }
        if (replaced != null) {
            Log.i(TAG) { "the $reason replaces the reload under way" }
            replaced.job.cancel()
            replaced.outcome.complete(ReloadOutcome.SUPERSEDED)
        }
        // The engine hasn't said yet whether a file asked to play does.
        val played = if (running?.opening == true || running == null && file?.startsPlaying != null) plays() else null
        if (running == null) pauseAsked = null
        val before = transition
        // A replaced reload that never began hasn't shown its pick yet, nor carried its tracks: this one does both.
        val unbegun = replaced?.takeIf { it.back == null }
        val reload = Reload(
            target, carried = replaced?.let { it.back ?: it.carried }, played = played ?: replaced?.played, carries = carries ?: unbegun?.carries,
            shows = if (unbegun == null) shows else { info -> shows(unbegun.shows(info)) },
        )
        reload.job = scope.launch {
            before?.join()
            val previous = current ?: return@launch
            val fileBefore = file
            val back = reload.carried?.copy(showError = showError, restoreFailure = restoreFailure) ?: Rollback(
                playing = previous, file = fileBefore, info = mutableInfo.value, key = mutablePlayingKey.value,
                request = request, quality = quality, opened = mutableOpened.value, adjacency = adjacency, tracker = tracker,
                trackManager = trackManager, fatal = fatal, wasPlaying = reload.played ?: isPlaying(), showError = showError, restoreFailure = restoreFailure,
            )
            reload.back = back
            if (picked != null) quality = picked
            reload.carries?.let {
                if (back.tracks == null) back.tracks = CarriedTracks(audioPreference, subtitlePreference, secondarySubtitlePreference)
                carry(it)
            }
            Log.i(TAG) { "reloading in place: $reason" }
            output.setPaused(true)
            if (target.itemChanged) mutablePlayingKey.value = target.item.globalKey
            updateInfo {
                val shown = reload.shows(it).copy(resolving = true)
                if (!target.itemChanged) return@updateInfo shown
                shown.copy(
                    title = titleOf(target.item), subtitle = subtitleOf(target.item), nextEpisode = null,
                    mayHaveOthers = env.queue.mayHaveAdjacent(target.item),
                )
            }
            // Another item from the credits finishes this one: its end is reported, since the servers mark played only
            // past their own threshold (MediaBrowser's MaxResumePct, Plex's percent) and would keep a resume point.
            val leftAt = currentItemSeconds()
            val leftDuration = fileBefore?.let { itemDuration(mutableEngineState.value, it) } ?: 0.0
            val finished = target.itemChanged && pastCredits(leftAt, leftDuration, creditsStart())
            val stoppedAt = if (finished) leftDuration else leftAt
            if (fileBefore?.rendered == true) {
                changedOffsets[previous.item.globalKey] = if (finished) 0 else stoppedAt.seconds.inWholeMilliseconds
            }
            fileBefore?.let { trackStop(trackedNow(it)) }
            val leaving = tracker
            // A download holds nothing on the server that must end first, and its server may be gone.
            if (previous.context.usesLocalMedia) {
                val key = previous.item.globalKey
                val stop = env.reportScope.launch(start = CoroutineStart.UNDISPATCHED) { leaving?.sendStoppedProgressOnce(stoppedAt.seconds) }
                stopsUnderWay[key] = stop
                stop.invokeOnCompletion { if (stopsUnderWay[key] === stop) stopsUnderWay -= key }
            } else {
                leaving?.sendStoppedProgressOnce(stoppedAt.seconds)
            }
            trackManager?.retirePendingSelection()?.await()
            while (true) {
                val asked = reload.target
                reload.opening = false
                val context = try {
                    resolve(asked, request?.offline == true, quality?.downloadOutranksQuality ?: false)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, e) { "the $reason failed before its file opened" }
                    val failure = classify(e)
                    reloadFailure = failure.reason
                    rollBack(back, failure, failure.message)
                    reload.outcome.complete(ReloadOutcome.FAILED)
                    return@launch
                }
                val unopened = noFile(asked, context)
                if (unopened != null) {
                    Log.w(TAG) { "the $reason found no file to open" }
                    reloadFailure = unopened.reason
                    rollBack(back, unopened, unopened.message)
                    reload.outcome.complete(ReloadOutcome.FAILED)
                    return@launch
                }
                reload.opening = true
                val options = settle(context)
                val sought = reload.target.startPosition
                if (sought == null || sought == asked.startPosition || context.result.mediaInfo?.partTimeline?.covers(sought) != false) {
                    open(reload.target, context, options, back)
                    break
                }
                // Sought into another part meanwhile: that one resolves, with its own stream ids.
                reload.target = reload.target.copy(audioStreamId = null)
            }
            reload.outcome.complete(ReloadOutcome.OPENED)
        }
        transition = reload.job
        reloading = reload
        reload.job.invokeOnCompletion {
            // Ended without an outcome: the session closed.
            reload.outcome.complete(ReloadOutcome.REJECTED)
            if (transition === reload.job) transition = null
            if (reloading === reload) reloading = null
            if (transition == null) judgeHeldEnd()
        }
        return reload.outcome
    }

    /**
     * Back to the file [back] replaced, after its reload failed: as it was when the reload began, its reports resumed
     * (trackers told it started again), playing again if it was, with a notice of [message] unless the reload was a
     * retry: then the failure it retried ([Rollback.restoreFailure]) shows again. A stacked part that ended has nothing
     * to go back to: it stays stopped, [failure] shows, and its retry opens the next part. A file that failed during the
     * reload shows its own failure. What the new file opened goes.
     */
    private fun rollBack(back: Rollback, failure: PlaybackFailure, message: String) {
        val failed = file
        val sameItem = current?.item?.globalKey == back.playing.item.globalKey
        if (failed !== back.file) {
            failed?.cancelSidecarFetches()
            failed?.outcome?.abort("rolled back")
        }
        if (tracker !== back.tracker) tracker?.dispose()
        if (trackManager !== back.trackManager) trackManager?.dispose()
        current = back.playing
        file = back.file
        request = back.request
        quality = back.quality
        tracker = back.tracker
        trackManager = back.trackManager
        if (!sameItem) adjacency = back.adjacency
        back.tracks?.let(::carry)
        back.speed?.let(output::setSpeed)
        val failedMeanwhile = back.file?.failure?.takeUnless { back.fatal }
        fatal = back.fatal || failedMeanwhile != null
        mutablePlayingKey.value = back.key
        mutableOpened.value = back.opened
        // The last message stays, so the next one's serial is new. What the item's lookups found meanwhile stays too:
        // they aren't asked again.
        val now = mutableInfo.value
        val info = back.info.copy(failure = back.restoreFailure ?: failedMeanwhile ?: back.info.failure, resolving = false, notice = now.notice)
        mutableInfo.value = if (!sameItem) info else info.copy(
            chapters = now.chapters,
            segments = now.segments,
            nextEpisode = now.nextEpisode ?: info.nextEpisode,
            hasPreviousEpisode = now.hasPreviousEpisode,
            mayHaveEarlier = now.mayHaveEarlier,
            // Pending only while nothing answered, before the reload or during it.
            mayHaveOthers = now.mayHaveOthers && info.mayHaveOthers,
            queue = now.queue,
            shuffled = now.shuffled,
        )
        val fileBefore = back.file
        if (fileBefore?.nextPartAt != null) return fail(failure)
        tracker?.resumeAfterStoppedReport()
        // The open cancelled what this file was still fetching, and the reload retired the selection waiting on it.
        fileBefore?.let { addSidecars(it, it.sidecarFetches.filterValues { fetch -> fetch.isCancelled }.keys.toList()) }
        trackManager?.resumeRetiredSelection()
        if (fileBefore != null && !fatal) {
            if (!env.playbackAllowed()) pauseAsked = true
            val plays = pauseAsked?.not() ?: back.wasPlaying
            if (fileBefore.rendered) back.playing.backend?.let { trackStart(back.playing.item, it, trackedNow(fileBefore), playing = plays) }
            if (!fileBefore.rendered || plays && !mutableEngineState.value.eof && fileBefore.heldEnd == null) fileBefore.startsPlaying = plays
            fileBefore.viewerPlaying = plays
            output.setPaused(!plays)
        }
        if (back.showError && back.restoreFailure == null) showNotice(T.messages.errorLoading(message))
    }

    /** The file that [back] would go back to is gone for good: what it kept for the way back goes too. */
    private fun release(back: Rollback) {
        back.tracker?.dispose()
        back.trackManager?.dispose()
        back.info.scrubPreview?.takeIf { it !== mutableInfo.value.scrubPreview }?.dispose()
    }

    /**
     * The recovery's reload of a dying stream at [atSeconds], with nothing shown ([SpuriousEofRecovery]): it plays on
     * only if the viewer was playing before the stream died.
     */
    private suspend fun recover(atSeconds: Double): ReloadOutcome {
        val target = current?.target ?: return ReloadOutcome.REJECTED
        val play = file?.viewerPlaying ?: target.autoStart
        return reload(target.copy(startPosition = atSeconds.seconds, autoStart = play), "stream recovery", showError = false).await()
    }

    private fun classify(error: Exception): PlaybackFailure.Server {
        val classified = error as? PlaybackException ?: classifyPlaybackFailure(error)
        return PlaybackFailure.Server(classified.reason, classified.message ?: T.messages.playbackFailed)
    }

    // What the session learns about the item

    /**
     * The item's chapters and markers: from its server ([forceRefresh] past its cache), the cached ones when the server
     * doesn't answer, and only the cached ones without a server (offline).
     */
    private suspend fun loadExtras(playing: Playing, forceRefresh: Boolean = false) {
        val key = playing.item.globalKey
        if (extrasLoading == key) return
        extrasLoading = key
        try {
            val backend = playing.backend
            val introPattern = env.settings.value(AppSettings.introPattern)
            val creditsPattern = env.settings.value(AppSettings.creditsPattern)
            val force = env.settings.value(AppSettings.forceSkipMarkerFallback)
            val extras = if (backend == null) {
                loading("the cached chapters and markers") { env.resolver.cachedPlaybackExtras(playing.item, introPattern, creditsPattern, force) }
            } else {
                try {
                    backend.fetchPlaybackExtras(playing.item.id, introPattern, creditsPattern, force, forceRefresh)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, e) { "loading the chapters and markers failed; trying the cached ones" }
                    loading("the cached chapters and markers") { backend.fetchPlaybackExtrasFromCacheOnly(playing.item.id, introPattern, creditsPattern, force) }
                }
            } ?: return
            if (current?.item?.globalKey != key) return
            val durationSeconds = (playing.item.durationMs ?: 0L) / 1000.0
            // A download's saved thumbnail first, then the server's.
            val chapters = extras.chapters.takeIf { c -> c.isNotEmpty() }?.map { c ->
                val image = env.resolver.downloadedArtwork(playing.item, c.thumb) ?: backend?.let { b -> imageOf(b, c.thumb) }
                SessionChapter(c.title, c.startTime.inWholeMilliseconds / 1000.0, c.endTime?.let { e -> e.inWholeMilliseconds / 1000.0 }, image)
            }
            if (current?.item?.globalKey != key) return
            updateInfo {
                it.copy(
                    chapters = chapters,
                    segments = segmentsOf(extras.markers, durationSeconds),
                )
            }
        } finally {
            if (extrasLoading == key) extrasLoading = null
        }
    }

    /**
     * The next and previous items: from the queue, or in the offline library from the show's downloads in watch order
     * (the specials where the settings put them), with or without a server. They and the queue's entries are read from
     * one state of the queue, with nothing between that could change it.
     */
    private suspend fun loadAdjacent(playing: Playing) {
        val item = playing.item
        val offline = request?.offline == true
        val backend = playing.backend.takeUnless { offline }
        val hide = env.settings.value(AppSettings.hideSpoilers)
        val found = when {
            offline -> item.seriesGlobalKey?.let { show ->
                val downloaded = loading("the show's downloads") { env.downloadedEpisodes(show) } ?: return@let AdjacentEpisodes.FAILED
                EpisodeQueue.offlineAdjacent(item, downloaded, env.settings.value(AppSettings.specialsOrdering))
            } ?: AdjacentEpisodes.UNAVAILABLE
            backend != null -> {
                if (item.backend == BackendKind.PLEX && item.kind == MediaKind.EPISODE) env.queue.ensurePlexShowQueue(item)
                env.queue.loadAdjacent(item, playing.result.mediaInfo?.partId?.toString(), showPlay = request?.showPlay == true)
            }
            else -> AdjacentEpisodes.UNAVAILABLE
        }
        if (current?.item?.globalKey != item.globalKey) return
        adjacency = found
        val next = found.next
        if (backend != null) next?.let { scope.launch { env.queue.primeNext(it) } }
        val alone = item.kind == MediaKind.EPISODE && item.grandparentId != null && next == null && found.previous == null &&
            found.nextStatus != QueueNavigationStatus.FAILED
        val entries = env.queue.entries(hide) { e -> backend?.let { b -> imageOf(b, e.thumbPath) } }
        queueItems = entries.associate { (entry, item) -> entry.key to item }
        updateInfo {
            it.copy(
                nextEpisode = next?.let { n -> nextEpisodeOf(n, backend) },
                hasPreviousEpisode = found.previous != null,
                mayHaveEarlier = backend != null && found.previous == null && env.queue.mayHaveEarlier(item),
                mayHaveOthers = found.nextStatus == QueueNavigationStatus.FAILED || alone,
                queue = entries.map { (entry, _) -> entry },
                shuffled = env.queue.shuffled,
            )
        }
        // The show's downloads can't tell what else it has. Apart from this lookup, which the video's end waits for.
        if (alone && !offline) {
            scope.launch {
                if (!env.queue.showHasOthers(item) && current?.item?.globalKey == item.globalKey) updateInfo { it.copy(mayHaveOthers = false, mayHaveEarlier = false) }
            }
        }
    }

    private suspend fun nextEpisodeOf(next: MediaItem, backend: MediaBackend?): NextEpisode {
        val code = formatEpisodeCode(next.parentIndex, next.index)
        val title = next.title?.trim()?.takeIf { it.isNotEmpty() }
        return NextEpisode(
            title = title ?: code.orEmpty(),
            subtitle = code.takeIf { title != null },
            autoplay = env.settings.value(AppSettings.autoPlayNextEpisode),
            countdownSeconds = env.settings.value(AppSettings.playNextCountdown),
            // Offline, the still the download saved.
            imageUrl = if (backend != null) imageOf(backend, next.thumbPath) else env.resolver.downloadedArtwork(next, next.thumbPath),
        )
    }

    /** The settings the player follows as they change: skipping, a click on the video, rewind on resume, up next, chapter marks. */
    private suspend fun followSettings() {
        val followed = listOf(
            AppSettings.skipIntroMode, AppSettings.skipCreditsMode, AppSettings.autoSkipDelay, AppSettings.clickVideoTogglesPlayback,
            AppSettings.rewindOnResume, AppSettings.rememberTrackSelections, AppSettings.autoPlayNextEpisode,
            AppSettings.playNextCountdown, AppSettings.showChapterMarkersOnTimeline,
        )
        env.settings.observe(followed).collect { values ->
            val skipping = SkipModes(
                intros = values[AppSettings.skipIntroMode],
                credits = values[AppSettings.skipCreditsMode],
                autoSkipDelaySeconds = values[AppSettings.autoSkipDelay],
            )
            val click = VideoClickAction.of(values[AppSettings.clickVideoTogglesPlayback])
            val rewind = values[AppSettings.rewindOnResume]
            rememberTrackSelections = values[AppSettings.rememberTrackSelections]
            val autoplay = values[AppSettings.autoPlayNextEpisode]
            val countdown = values[AppSettings.playNextCountdown]
            val chapterMarks = values[AppSettings.showChapterMarkersOnTimeline]
            val follow = { info: SessionInfo ->
                info.copy(
                    skipping = skipping,
                    videoClick = click,
                    rewindOnResumeSeconds = rewind,
                    chapterMarks = chapterMarks,
                    nextEpisode = info.nextEpisode?.copy(autoplay = autoplay, countdownSeconds = countdown),
                )
            }
            updateInfo(follow)
            // What a reload would go back to follows them too.
            (reloading?.let { it.back ?: it.carried } ?: file?.rollback)?.let { it.info = follow(it.info) }
        }
    }

    /**
     * Keeps [serverStatus]. The server back online while its stream waits for data reloads the stream at the position
     * (as a dying stream's recovery does): the stream's own reconnects may be minutes apart by then. A parked stream
     * retries.
     */
    private suspend fun followServers() {
        env.serverStatus.collect { status ->
            val serverId = request?.serverId
            val was = serverId?.let { serverStatus[it] }
            serverStatus = status
            // A video given back in the background opens again as the viewer returns ([restoreAfterBackground]).
            if (suspended != null || serverId == null || was != false || status[serverId] != true) return@collect
            val state = mutableEngineState.value
            when {
                eofRecovery.parked -> {
                    updateInfo { it.copy(failure = null) }
                    eofRecovery.retry(currentItemSeconds())
                }
                state.buffering && file?.rendered == true && file?.playing?.context?.usesLocalMedia == false && transition == null ->
                    scope.launch { recover(currentItemSeconds()) }
            }
        }
    }

    /**
     * A server stream that starts waiting for data ([EngineState.buffering]) while its file plays asks its server once
     * whether it still answers ([MediaBackend.checkHealth]): one that doesn't shows the wait as a lost connection
     * ([SessionInfo.connectionLost]) until the stream plays again. The probe's failure reaches the app's servers
     * ([com.edde746.plezy.servers.MultiServerManager] confirms it), and the server back online there reloads the stream
     * ([followServers]) unless its own reconnects ([dev.edde746.mpv.engine.MpvLoad]) brought it back first.
     */
    private fun followStall(file: EngineFile, state: EngineState) {
        val backend = file.playing.backend?.takeUnless { file.playing.context.usesLocalMedia }
        if (!state.buffering || backend == null) return endStall()
        if (stallProbe != null) return
        stallProbe = scope.launch {
            val lost = backend.checkHealth() == HealthStatus.OFFLINE
            ensureActive()
            if (lost) updateInfo { it.copy(connectionLost = true) }
        }
    }

    /** The stream plays again (or its file is gone): no probe, no lost connection. */
    private fun endStall() {
        stallProbe?.cancel()
        stallProbe = null
        if (mutableInfo.value.connectionLost) updateInfo { it.copy(connectionLost = false) }
    }

    private suspend fun applySpeed(opened: EngineFile) {
        val speed = ScopedPlayerPrefs.resolve(env.settings, ScopedPlayerPrefs.playbackSpeed, opened.playing.item)
        if (file === opened && speed != mutableEngineState.value.speed) output.setSpeed(speed)
    }

    // Helpers

    private fun restart(block: suspend CoroutineScope.() -> Unit) {
        attempt?.cancel()
        attempt = scope.launch(block = block)
    }

    private suspend fun plexSelect(plex: PlexClient, partId: Int, type: TrackType, streamId: Int): Boolean = when (type) {
        TrackType.AUDIO -> plex.selectStreams(partId, audioStreamId = streamId)
        TrackType.SUBTITLE -> plex.selectStreams(partId, subtitleStreamId = streamId)
    }

    private fun qualityChoice(playing: Playing): QualityChoice? {
        if (playing.context.usesLocalMedia || playing.backend?.capabilities?.videoTranscoding != true) return null
        val version = playing.result.selectedVersion
        return QualityChoice(playing.source.qualityPreset, version?.bitrate, playing.item.durationMs, version?.sizeBytes)
    }

    private fun sourceAudio(playing: Playing): List<SourceTrack> {
        if (!playing.result.isTranscoding) return emptyList()
        val active = playing.result.activeAudioStreamId
        return playing.result.mediaInfo?.audioTracks.orEmpty().map { SourceTrack(it.id, it.label.primary, it.label.secondary, selected = it.id == active || active == null && it.selected) }
    }

    /**
     * The server's subtitles a transcode can show: one with a sidecar, else one the server burns in. A bitmap is burned
     * in wherever it comes from; a text file the client has to fetch itself is shown only through its sidecar, so
     * without one it isn't offered.
     */
    private fun sourceSubtitles(playing: Playing): List<SourceTrack> {
        if (!playing.result.isTranscoding) return emptyList()
        val selected = playing.subtitleSourceId
        val sidecars = playing.result.subtitleSidecars.mapNotNullTo(HashSet()) { it.sourceStreamId }
        return playing.result.mediaInfo?.subtitleTracks.orEmpty()
            .filter { row ->
                val needsSidecar = !isImageSubtitleCodec(row.codec) &&
                    (row.isExternalFile || !row.usesExternalDelivery && !row.key.isNullOrEmpty())
                row.id in sidecars || !needsSidecar && isTranscodableSubtitleCodec(row.codec)
            }
            .map { SourceTrack(it.id, it.label.primary, it.label.secondary, selected = it.id == selected) }
    }

    private fun isPlaying(): Boolean = mutableEngineState.value.let { !it.paused && !it.eof }

    /**
     * Whether the video is to play: a file asked to start ([EngineFile.startsPlaying]) or to pause meanwhile
     * ([pauseAsked]) as it was asked, whose engine may still report the pause before that, else as the engine says. A
     * reload's file never while a watch-together room starts it ([roomOwnsStart]).
     */
    private fun plays(): Boolean {
        val reload = reloading
        if (reload != null && roomOwnsStart()) return false
        val starts = reload?.target?.autoStart ?: file?.startsPlaying ?: return isPlaying()
        return pauseAsked?.not() ?: starts
    }

    private fun carry(tracks: CarriedTracks) {
        audioPreference = tracks.audio
        subtitlePreference = tracks.subtitle
        secondarySubtitlePreference = tracks.secondarySubtitle
    }

    /** Where the video is in the item's time: where its file opens until the first picture, whatever the engine reports. */
    private fun currentItemSeconds(): Double {
        val file = file ?: return 0.0
        if (!file.rendered) return itemSeconds(file.startAt, file)
        return mutableEngineState.value.positionSeconds.takeIf { it.isFinite() && it >= 0 } ?: itemSeconds(file.startAt, file)
    }

    /** [state] in the item's time: a stacked item's part moves by its start, and the duration is the whole item's. */
    private fun itemTime(state: EngineState, file: EngineFile?): EngineState {
        if (file == null || file.partStart == 0.0 && file.playing.result.mediaInfo?.partTimeline == null) return state
        val timeline = file.playing.result.mediaInfo?.partTimeline ?: return state
        return state.copy(
            positionSeconds = state.positionSeconds + file.partStart,
            durationSeconds = timeline.duration.inWholeMilliseconds / 1000.0,
            cacheEndSeconds = state.cacheEndSeconds?.plus(file.partStart),
            cacheStartSeconds = state.cacheStartSeconds?.plus(file.partStart),
            chapters = state.chapters.map { it.copy(startSeconds = it.startSeconds + file.partStart) },
        )
    }

    private fun itemSeconds(engineSeconds: Double, file: EngineFile): Double = engineSeconds + file.partStart

    private fun itemDuration(state: EngineState, file: EngineFile): Double {
        file.playing.result.mediaInfo?.partTimeline?.let { return it.duration.inWholeMilliseconds / 1000.0 }
        return state.durationSeconds.takeIf { it > 0 } ?: ((file.playing.item.durationMs ?: 0L) / 1000.0)
    }

    /** Where trackers are told [state] is: [state] is the engine's, in the open part's time. */
    private fun trackedAt(state: EngineState, file: EngineFile): TrackedPosition =
        TrackedPosition(millis(itemSeconds(state.positionSeconds, file)), millis(itemDuration(state, file)))

    /** Where trackers are told the video is now: the published state, already in the item's time. */
    private fun trackedNow(file: EngineFile): TrackedPosition {
        val state = mutableEngineState.value
        return TrackedPosition(millis(state.positionSeconds), millis(itemDuration(state, file)))
    }

    /** Tells trackers [item] started at [at]; nothing while they follow a video already, or without trackers. */
    private fun trackStart(item: MediaItem, backend: MediaBackend, at: TrackedPosition, playing: Boolean) {
        val trackers = env.trackers
        if (trackedVideo || trackers == null) return
        trackedVideo = true
        trackedPlaying = playing
        trackedPositionMillis = at.positionMillis
        trackers.onVideoStarted(item, backend, at, playing = playing, live = false)
    }

    /** Tells trackers the video stopped at [at]; nothing unless they follow one. */
    private fun trackStop(at: TrackedPosition) {
        if (!trackedVideo) return
        trackedVideo = false
        env.trackers?.onVideoStopped(at)
    }

    /** Where the credits that run to the end start: the server's, else by the file's own chapters, as up next takes them. */
    private fun creditsStart(): Double? = SkipSegments.creditsStart(mutableInfo.value.segments ?: chapterSegments(mutableEngineState.value))

    /** A stacked item's part is judged by its own length, and only the last one's credits run to the item's end. */
    override fun chapterSegments(state: EngineState): List<SkipSegment> {
        val timeline = file?.playing?.result?.mediaInfo?.partTimeline ?: return super.chapterSegments(state)
        val start = timeline.current.start.inWholeMilliseconds / 1000.0
        val length = timeline.current.duration.inWholeMilliseconds / 1000.0
        return SkipSegments.of(state.chapters.map { it.copy(startSeconds = it.startSeconds - start) }, length)
            .map { it.copy(startSeconds = it.startSeconds + start, endSeconds = it.endSeconds + start, toEnd = it.toEnd && !timeline.hasNext) }
    }

    /** Shows [text] as the player's toast ([SessionInfo.notice]): a fallback taken, a reload that failed. */
    private fun showNotice(text: String) {
        updateInfo { it.copy(notice = SessionNotice(text, (it.notice?.serial ?: 0) + 1)) }
    }

    private inline fun updateInfo(change: (SessionInfo) -> SessionInfo) {
        mutableInfo.value = change(mutableInfo.value)
    }

    private suspend fun <T> loading(what: String, load: suspend () -> T): T? = try {
        load()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, e) { "loading $what failed" }
        null
    }

    /**
     * The engine as the track selection sees it ([TrackPlayer]): its track lists, with each sidecar's URL, and the
     * commands that pick from them.
     */
    private inner class EngineTrackPlayer : TrackPlayer {
        private val mutableTracks = MutableStateFlow(NativeTracks())
        override val tracks: StateFlow<NativeTracks> = mutableTracks.asStateFlow()
        override val disposed: Boolean get() = closed

        /** The engine's track list [tracks] was made of, and the file it is of: every report of a position repeats it. */
        private var published: Pair<EngineFile?, List<Track>>? = null

        /** The sidecar URL subtitle track [id] was added from, by the local file the engine opened for it. */
        fun uriOf(id: Long): String? {
            val file = file ?: return null
            val local = mutableEngineState.value.tracks.firstOrNull { it.kind == TrackKind.SUBTITLE && it.id == id }?.externalFilename
            return local?.let { file.sidecarUrls[it] }
        }

        fun reset() {
            published = null
            mutableTracks.value = NativeTracks()
        }

        fun publish(state: EngineState) {
            if (published?.first === file && published?.second === state.tracks) return
            published = file to state.tracks
            val audio = state.tracks.filter { it.kind == TrackKind.AUDIO }.map { it.toNativeAudioTrack() }
            val subtitles = state.tracks.filter { it.kind == TrackKind.SUBTITLE }.map { it.toNativeSubtitleTrack(if (it.external) uriOf(it.id) else null) }
            val next = NativeTracks(
                audio = audio,
                subtitle = subtitles,
                selectedAudio = state.tracks.firstOrNull { it.kind == TrackKind.AUDIO && it.selected }?.toNativeAudioTrack(),
                selectedSubtitle = subtitles.firstOrNull { s -> state.tracks.any { it.kind == TrackKind.SUBTITLE && it.selected && it.id.toString() == s.id } } ?: NativeSubtitleTrack.OFF,
                selectedSecondarySubtitle = subtitles.firstOrNull { s -> state.tracks.any { it.kind == TrackKind.SUBTITLE && it.secondary && it.id.toString() == s.id } },
            )
            if (next != mutableTracks.value) mutableTracks.value = next
        }

        override suspend fun selectAudioTrack(track: NativeAudioTrack) {
            engineTrackId(track.id)?.let { output.selectTrack(TrackKind.AUDIO, it) }
        }

        override suspend fun selectSubtitleTrack(track: NativeSubtitleTrack) {
            output.selectTrack(TrackKind.SUBTITLE, if (track == NativeSubtitleTrack.OFF || track.id == NativeSubtitleTrack.OFF.id) null else engineTrackId(track.id) ?: return)
        }

        override suspend fun selectSecondarySubtitleTrack(track: NativeSubtitleTrack) {
            output.selectSecondSubtitle(if (track.id == NativeSubtitleTrack.OFF.id) null else engineTrackId(track.id) ?: return)
        }
    }

    /**
     * What plays and how it was asked for: [target] the request (another version, quality, track, item or position
     * reloads it), [context] what the server answered, [source] the effective selections.
     */
    private class Playing(val target: Target, val context: PlaybackContext, val source: PlaybackSource, val backend: MediaBackend?) {
        val item: MediaItem get() = context.item
        val result: PlaybackInitializationResult get() = context.result

        /** The server subtitle stream shown (a sidecar or burned in); null for none. */
        var subtitleSourceId: Int? = null
        var subtitleOffIsDeliberate = true
    }

    /** What [suspendInBackground] kept: the item ([key]) and where it was. */
    private class Suspended(val key: String, val positionSeconds: Double)

    /**
     * One load in the engine and what the session saw of it; [partStart] is where its part starts in the item,
     * [resumeAt] the item's resume point on its server as it opens. Its sidecars' URLs are by the local file the engine
     * got for each ([addSidecars]), which it lists as the track's.
     */
    private class EngineFile(val playing: Playing, val partStart: Double, val startAt: Double, val resumeAt: Duration) {
        val sidecarUrls = mutableMapOf<String, String>()

        /** Each sidecar asked for, and its last fetch: true once the engine has its file, false if it never will. */
        val sidecarFetches = mutableMapOf<PlaybackSubtitleSidecar, Deferred<Boolean>>()

        fun cancelSidecarFetches() = sidecarFetches.values.forEach(Job::cancel)

        var loadId = 0L
        lateinit var outcome: OpenOutcome
        var rendered = false

        /**
         * Whether the file was asked to play, until the engine can be asked instead: from its load to its first
         * picture, and from a rollback to it until the engine reports it playing.
         */
        var startsPlaying: Boolean? = playing.target.autoStart
        var error: EngineError? = null

        /** What last failed it ([fail]). */
        var failure: PlaybackFailure? = null
        var wasPlaying = false

        /**
         * Whether the viewer has it playing, which a recovery of a dying stream keeps: as it was opened or asked since,
         * since the engine pauses a file on its own as it ends, and may say so before it says that it ended.
         */
        var viewerPlaying = playing.target.autoStart
        var restarts = 0
        var lastRead: Double? = null
        var lastBytes: Long? = null
        val latchedStatuses = mutableSetOf<Int>()
        var endJudged = false
        var endIntercepted = false

        /** Its end as reported during a transition, not judged yet. */
        var heldEnd: EngineState? = null

        /** Where the item's next part starts, once this one ended before it: what opens next, however often it takes. */
        var nextPartAt: Duration? = null

        /** A transcode whose server session is gone ([followLostTranscode]). */
        var transcodeLost = false

        /** What a reload replaced, kept until this file's first frame: the way back when the engine refuses its load. */
        var rollback: Rollback? = null
    }

    /** The tracks the viewer chose, as another item takes them ([playItem]); null for none. */
    private class CarriedTracks(val audio: NativeAudioTrack? = null, val subtitle: PreferredSubtitle? = null, val secondarySubtitle: PreferredSubtitle? = null)

    /**
     * What a reload replaces, as it was when the reload began: what [rollBack] restores. [info] follows the settings
     * meanwhile; [tracks] and [speed] are what another item replaced, null while nothing did.
     */
    private data class Rollback(
        val playing: Playing,
        val file: EngineFile?,
        var info: SessionInfo,
        val key: String?,
        val request: PlayRequest.Item?,
        val quality: StartupQuality?,
        val opened: OpenedFile?,
        val adjacency: AdjacentEpisodes,
        val tracker: PlaybackProgressTracker?,
        val trackManager: TrackManager?,
        val fatal: Boolean,
        var wasPlaying: Boolean,
        val showError: Boolean,
        val restoreFailure: PlaybackFailure?,
        var tracks: CarriedTracks? = null,
        var speed: Double? = null,
    )

    /**
     * A reload under way ([reload]): what it opens (a seek meanwhile moves it), what it replaces ([back], once it began;
     * [carried] from the reload it replaced), whether a file the engine hasn't reported on yet [played] before it, and how it
     * ended.
     */
    private class Reload(
        var target: Target,
        val carried: Rollback?,
        val played: Boolean?,
        val carries: CarriedTracks?,
        val shows: (SessionInfo) -> SessionInfo,
    ) {
        var back: Rollback? = null
        val outcome = CompletableDeferred<ReloadOutcome>()

        /** It is opening its file: a newer reload waits for it instead of replacing it. */
        var opening = false
        lateinit var job: Job
    }

    /** What to open: the item, its version, quality and server tracks, where, and whether it plays at once. */
    internal data class Target(
        val item: MediaItem,
        val backend: MediaBackend?,
        val mediaIndex: Int,
        val mediaSourceId: String?,
        val versionSignature: String?,
        val quality: TranscodeQualityPreset,
        val audioStreamId: Int?,
        val startPosition: Duration?,
        val forceTranscode: Boolean,
        val autoStart: Boolean,
        val strict: Boolean = false,
        val itemChanged: Boolean = false,
    ) {
        /** The same file of the same item: version, quality, server audio track and transcode alike. */
        fun sameSourceAs(other: Target): Boolean =
            item.globalKey == other.item.globalKey && mediaIndex == other.mediaIndex && mediaSourceId == other.mediaSourceId &&
                quality == other.quality && audioStreamId == other.audioStreamId && forceTranscode == other.forceTranscode
    }

    /** The ids a playback's server sessions go by, kept across its reloads (Plex ends a transcode by them). */
    internal class SessionIds(val playback: String = randomId(), val transcode: String = randomId())

    /** A play's start as resolved before it opens: its server's item, quality and source, or why it can't play. */
    internal sealed interface Prepared {
        /** No client of the item's server: the profile can't reach it. */
        data object Unavailable : Prepared

        /** The item or its source couldn't be read; [startup] when it failed resolving the source. */
        class Failed(val error: Exception, val startup: StartupQuality?) : Prepared

        class Ready(val target: Target, val startup: StartupQuality, val context: PlaybackContext) : Prepared
    }

    /**
     * A server item's play from before its engine exists: its source is resolving while the music session stops and
     * the engine is built, then [start] opens it ([prepare]).
     */
    internal class Launch(val request: PlayRequest.Item, val ids: SessionIds, val prepared: Deferred<Prepared>)

    /**
     * What a play's start reads of state that changes on the main thread, read there before the rest of the start runs
     * on [PlaybackEnvironment.requests]: the server manager's clients and their status (health checks change them), the
     * server's capabilities, the play queue's shuffle and the network.
     */
    private class Found(
        val backend: MediaBackend?,
        val client: MediaBackend?,
        val transcoding: Boolean,
        val shuffleActive: Boolean,
        val metered: Boolean,
    ) {
        companion object {
            fun of(request: PlayRequest.Item, env: PlaybackEnvironment): Found {
                val backend = if (request.offline) null else env.servers.client(request.serverId)
                val serverId = if (request.item != null) request.item.serverId?.let(::ServerId) else request.serverId
                return Found(
                    backend = backend,
                    client = env.resolver.playbackClient(serverId, request.offline),
                    transcoding = backend?.capabilities?.videoTranscoding ?: false,
                    shuffleActive = env.playbackState.isShuffleActive,
                    metered = env.meteredNetwork(),
                )
            }
        }
    }

    internal companion object {
        private const val TAG = "session"

        /** How long Previous looks up an episode its queue leaves out before it restarts what plays instead. */
        private val EARLIER_LOOKUP_TIMEOUT = 5.seconds

        /** Trackers hear the position once it moved this much. */
        const val TRACKED_POSITION_STEP_MILLIS = 1000L

        fun millis(seconds: Double): Long = if (seconds.isFinite() && seconds > 0) (seconds * 1000).roundToLong() else 0

        private fun randomId(): String = buildString { repeat(24) { append("0123456789abcdefghijklmnopqrstuvwxyz"[Random.nextInt(36)]) } }

        /**
         * Starts resolving [request] before anything else waits (the music session's stop, the engine's construction):
         * its server, its item, the startup quality (the request's, else the saved default; the cellular one on a
         * metered network) and the source. The servers are looked up here, on the caller's thread; the rest runs in
         * [scope] on [PlaybackEnvironment.requests]. [PlaybackSession.start] opens it.
         */
        fun prepare(request: PlayRequest.Item, env: PlaybackEnvironment, scope: CoroutineScope): Launch {
            val ids = SessionIds()
            val found = Found.of(request, env)
            return Launch(request, ids, scope.async(env.requests) { prepared(request, env, ids, found) })
        }

        private suspend fun prepared(request: PlayRequest.Item, env: PlaybackEnvironment, ids: SessionIds, found: Found): Prepared {
            val backend = found.backend
            if (!request.offline && backend == null) return Prepared.Unavailable
            val item = try {
                request.item ?: backend?.fetchItem(request.itemId) ?: throw PlaybackException(T.messages.playbackFailed, PlaybackFailureReason.NO_PLAYABLE_SOURCE)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return Prepared.Failed(e, startup = null)
            }
            val startup = StartupQuality.atStartup(
                requested = request.qualityPreset,
                offlineLibraryMode = request.offline,
                serverSupportsTranscoding = found.transcoding,
                onCellularOnly = found.metered,
                cellularDefault = env.settings.value(AppSettings.cellularQualityPreset),
                generalDefault = env.settings.value(AppSettings.defaultQualityPreset),
            )
            // Only a shuffle whose queue holds the item: a queue left from an earlier play is not this one's.
            val shuffleFromStart = found.shuffleActive && env.playbackState.isItemInActiveQueue(item) &&
                env.settings.value(AppSettings.shuffleStartsFromBeginning)
            // A play that names no version plays the one saved for the item or its series, as its detail screen shows.
            val namesVersion = request.offline || request.strictMediaSelection || request.mediaIndex != 0 ||
                request.mediaSourceId != null || request.preferredVersionSignature != null
            val saved = if (namesVersion) null else MediaVersionPreferences(env.settings).saved(item)
            val target = Target(
                item = item,
                backend = backend,
                mediaIndex = saved?.let { it.resolveIndex(item.mediaVersions.orEmpty()) ?: 0 } ?: request.mediaIndex,
                mediaSourceId = request.mediaSourceId,
                versionSignature = saved?.signature ?: request.preferredVersionSignature,
                quality = startup.preset,
                audioStreamId = request.audioStreamId,
                startPosition = resolveOpenResumePosition(request.startPosition, shuffleFromStart, viewOffsetMs = item.viewOffsetMs),
                forceTranscode = false,
                // A watch-together room starts the file itself, once everyone is ready.
                autoStart = !request.roomStart,
                strict = request.strictMediaSelection,
            )
            val context = try {
                resolveSource(
                    env, ids, target, found.client, request.offline, startup.downloadOutranksQuality,
                    carriedAudio(request)?.toPreference(), request.subtitleTrack?.let(::preferredOf)?.toPreference(),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return Prepared.Failed(e, startup)
            }
            return Prepared.Ready(target, startup, context)
        }

        /**
         * The source of [target]. Its server audio track goes along where the server encodes the audio: a quality below
         * Original, a forced transcode, or the item [transcoded] at Original already, its file one the device can't play.
         * A direct play picks its track in the engine.
         */
        private suspend fun resolveSource(
            env: PlaybackEnvironment,
            ids: SessionIds,
            target: Target,
            client: MediaBackend?,
            offline: Boolean,
            downloadOutranksQuality: Boolean,
            audio: AudioTrackPreference?,
            subtitle: SubtitlePreference?,
            transcoded: Boolean = false,
        ): PlaybackContext {
            val options = PlaybackInitializationOptions(
                metadata = target.item,
                selectedMediaIndex = target.mediaIndex,
                selectedMediaSourceId = target.mediaSourceId,
                preferredVersionSignature = target.versionSignature,
                qualityPreset = target.quality,
                selectedAudioStreamId = target.audioStreamId.takeIf { !target.quality.isOriginal || target.forceTranscode || transcoded },
                preferredAudioTrack = audio,
                preferredSubtitleTrack = subtitle,
                sessionIdentifier = ids.playback,
                transcodeSessionId = ids.transcode,
                startPosition = target.startPosition,
                forceTranscode = target.forceTranscode,
            )
            return env.resolver.resolve(options, client, offline, downloadOutranksQuality)
        }

        private fun carriedAudio(request: PlayRequest.Item): NativeAudioTrack? =
            request.audioTrack?.let { NativeAudioTrack(id = CARRIED_AUDIO_TRACK_ID, title = it.title, language = it.language, codec = it.codec, channels = it.channels) }

        private fun preferredOf(preference: SubtitlePreference): PreferredSubtitle = when (preference) {
            SubtitlePreference.Off -> PreferredSubtitle.Off
            is SubtitlePreference.Track -> PreferredSubtitle.Intent(preference)
        }

        /** An episode's series, else the item's own title. */
        fun titleOf(item: MediaItem): String =
            (if (item.kind == MediaKind.EPISODE) item.grandparentTitle else null) ?: item.title.orEmpty()

        /** An episode's code and title (`S1 E2 · Pilot`); null for other items. */
        fun subtitleOf(item: MediaItem): String? =
            if (item.kind == MediaKind.EPISODE) formatEpisodeLabel(item.parentIndex, item.index, item.title) else null

        /** [path] on [backend], scaled down to fit [maxPx] square when given. */
        private fun imageOf(backend: MediaBackend, path: String?, maxPx: Int? = null): String? =
            path?.takeIf { it.isNotBlank() }?.let { backend.thumbnailUrl(it, maxPx, maxPx, cover = false) }

        /**
         * The OS media controls' artwork fits in this square: the largest any of them shows, Android's session metadata
         * at 320 dp on a 4x screen.
         */
        private const val ARTWORK_PX = 1280

        /**
         * The server's intro, recap and credits markers as skip segments; credits that run to within [CREDITS_TO_END_SECONDS]
         * of the end are the credits to the end (up next and the watched mark start there). Null without markers.
         */
        fun segmentsOf(markers: List<MediaMarker>, durationSeconds: Double): List<SkipSegment>? {
            if (markers.isEmpty()) return null
            return markers.mapNotNull { marker ->
                val kind = when (marker.type) {
                    MediaMarker.INTRO -> SkipKind.INTRO
                    MediaMarker.RECAP -> SkipKind.RECAP
                    MediaMarker.CREDITS -> SkipKind.CREDITS
                    else -> return@mapNotNull null
                }
                val start = marker.startTimeOffset / 1000.0
                val end = marker.endTimeOffset / 1000.0
                SkipSegment(kind, start, end, toEnd = kind == SkipKind.CREDITS && durationSeconds > 0 && end >= durationSeconds - CREDITS_TO_END_SECONDS)
            }.sortedBy { it.startSeconds }
        }

        private const val CREDITS_TO_END_SECONDS = 1.0
    }
}
