package com.edde746.plezy.cast

import com.edde746.plezy.format.formatTimecode
import com.edde746.plezy.log.Log
import com.edde746.plezy.presentation.cast.CastDevice
import com.edde746.plezy.presentation.cast.CastDeviceKind
import com.edde746.plezy.presentation.cast.CastDeviceRow
import com.edde746.plezy.presentation.cast.CastLinkStatus
import com.edde746.plezy.presentation.cast.CastNotice
import com.edde746.plezy.presentation.cast.CastNoticeKind
import com.edde746.plezy.presentation.cast.CastNowPlaying
import com.edde746.plezy.presentation.cast.CastPairingCode
import com.edde746.plezy.presentation.cast.CastPickerUiState
import com.edde746.plezy.presentation.cast.CastSenderUiState
import com.edde746.plezy.servers.childScope
import com.edde746.plezy.strings.T
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.time.TimeSource
import kotlinx.coroutines.withTimeoutOrNull

/** What a sender casts from: its own server access, what plays here and the artwork of its servers. Main thread. */
internal interface CastSource {
    /** This device's access to [serverId] (its per-server token, never the plex.tv account's); null when it has none. */
    fun access(serverId: String): ServerAccess?

    /** What plays on this device now, where it is: the server and the item to hand over; null when nothing does. */
    fun current(): Pair<String, CastItem>?

    /** Closes this device's player (the video's, or stops the music) once what it played went to a receiver. */
    fun stopLocal()

    /** This device casts something of [serverId]: the target's states of it carry [load] ([CastState.load]). */
    fun castBegins(serverId: String, load: String)

    /** What the target plays now, whoever cast it; null while it plays nothing or is out of sight. */
    fun onCast(state: CastState?)

    /** The poster [thumb] of [serverId] through this device's own access; null without it. */
    fun artworkUrl(serverId: String, thumb: String): String?
}

/** The bounds a sender keeps; tests shorten them. */
internal data class SenderLimits(
    /** A link that hears nothing for this long (the receiver's state comes every second) is lost. */
    val silenceMs: Long = 6_000,
    /** How long the picker says it is searching while it lists nothing. */
    val searchingMs: Long = 5_000,
    /** A link opened again that breaks before the receiver was heard on it for this long isn't opened once more. */
    val steadyMs: Long = 2_000,
    /** How long after a link broke the system may take to say that the network went. */
    val networkGoneMs: Long = 3_000,
    /** How long an app in view waits for the network to come back before it leaves the target. */
    val offlineMs: Long = 30_000,
    val handshake: HandshakeLimits = HandshakeLimits(),
)

/**
 * This device as a cast sender: the picker over the receivers [discovery] finds, the target Play plays on, the target's
 * state and its controls. A receiver this device paired with ([receivers]) links without asking; another pairs first,
 * both devices showing the code, and links once both users say it matches. While the picker is open, the remembered receivers are linked to read what they play,
 * so choosing one picks up control without restarting it. A target whose link breaks (a phone locked, its app suspended)
 * is linked again at once, else once the app is back in view ([foreground]) and [online]. Every other failure shows a notice and leaves the
 * target: Play plays on this device again. One per app session ([com.edde746.plezy.app.AppSession.castSender]). Main thread.
 */
class CastSender internal constructor(
    parentScope: CoroutineScope,
    private val me: suspend () -> CastPeerInfo,
    private val receivers: CastPeers,
    private val discovery: CastDiscovery?,
    private val connect: suspend (host: String, port: Int) -> FrameTransport,
    private val source: CastSource,
    private val foreground: Flow<Boolean> = flowOf(true),
    private val online: Flow<Boolean> = flowOf(true),
    private val limits: SenderLimits = SenderLimits(),
    private val timeSource: TimeSource = TimeSource.Monotonic,
) {
    private val scope = parentScope.childScope()
    private val mutableState = MutableStateFlow(CastSenderUiState())

    val state: StateFlow<CastSenderUiState> = mutableState.asStateFlow()

    // The picker: open since [pickerOpened], what discovery found, the remembered receivers' links and what they play.
    private var pickerOpen = false
    private var fromPlayer = false
    private var pickerOpened = timeSource.markNow()
    private var pickerJob: Job? = null
    private var services: List<CastService> = emptyList()
    private val peeks = HashMap<String, CastLink>()
    private val peekJobs = HashMap<String, Job>()
    private val playing = HashMap<String, CastState?>()
    private var pairing: CastPairingCode? = null

    /** The user's answer that [pairing]'s code is the one the receiver shows. */
    private var confirmed: CompletableDeferred<Unit>? = null

    /** This device's own cast id, read as the picker first opens: its own receiver is never listed. */
    private var selfId: String? = null

    // The target.
    private var target: CastDevice? = null
    private var status = CastLinkStatus.IDLE
    private var link: CastLink? = null
    private var connectJob: Job? = null
    private var linkJob: Job? = null

    /** What was cast while the target's link was down, sent once it is back. */
    private var waiting: CastMessage.Load? = null

    private var remote: CastState? = null

    /** The position and the volume the controls asked for at [asked], not in the receiver's state yet. */
    private var soughtMs: Long? = null
    private var askedVolume: Int? = null
    private var asked = timeSource.markNow()
    private var controlsOpen = false
    private var notice: CastNotice? = null

    /** Opens the picker and looks for receivers while it is open; [fromPlayer] hands over what plays here on a choice. */
    fun openPicker(fromPlayer: Boolean = false) {
        this.fromPlayer = fromPlayer
        if (pickerOpen) return publish()
        pickerOpen = true
        pickerOpened = timeSource.markNow()
        pickerJob = scope.launch {
            if (selfId == null) {
                launch {
                    selfId = me().id
                    publish()
                }
            }
            launch {
                delay(limits.searchingMs)
                publish()
            }
            discovery?.browse()?.collect { found ->
                val local = discovery.localAddresses().mapTo(HashSet(), ::hostKey)
                // A receiver only this machine's addresses reach runs here (another app or install): never a target.
                services = found.filterNot { service -> service.hosts.all { hostKey(it) in local } }
                peekRemembered()
                publish()
            }
        }
        publish()
    }

    /** Closes the picker; a pairing in progress is cancelled. */
    fun closePicker() {
        if (!pickerOpen) return
        pickerOpen = false
        pickerJob?.cancel()
        pickerJob = null
        services = emptyList()
        peekJobs.values.forEach { it.cancel() }
        peekJobs.clear()
        peeks.values.forEach { it.close() }
        peeks.clear()
        playing.clear()
        // Not a target that is linked again: that isn't the picker's.
        if (linkJob == null && (status == CastLinkStatus.CONNECTING || status == CastLinkStatus.PAIRING)) drop(null)
        publish()
    }

    /** Makes receiver [deviceId] the target (pairing first when it doesn't know this device). */
    fun choose(deviceId: String) {
        if (target?.id == deviceId && status != CastLinkStatus.IDLE) return
        val service = services.firstOrNull { it.txt["id"] == deviceId } ?: return
        val device = service.device() ?: return
        drop(null)
        target = device
        status = CastLinkStatus.CONNECTING
        publish()
        connectJob = scope.launch {
            val opened = peeks.remove(deviceId)?.also { peekJobs.remove(deviceId)?.cancel() } ?: try {
                open(service, pair = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, e) { "Couldn't link to ${device.name}" }
                val kind = when ((e as? CastHandshakeException)?.reason) {
                    CastHandshakeException.Reason.REFUSED -> CastNoticeKind.PAIRING_REFUSED
                    CastHandshakeException.Reason.INCOMPATIBLE -> CastNoticeKind.INCOMPATIBLE
                    else -> CastNoticeKind.RECEIVER_UNREACHABLE
                }
                pairing = null
                drop(notice(kind, device.name))
                return@launch
            }
            pairing = null
            remote = playing.remove(deviceId)
            link = opened
            status = CastLinkStatus.CONNECTED
            val handOver = fromPlayer
            closePicker()
            linkJob = scope.launch { stay(opened, service, device) }
            if (handOver) source.current()?.let { (serverId, item) -> if (cast(serverId, item)) source.stopLocal() }
            publish()
        }
    }

    /** The user says the receiver shows [CastPickerUiState.pairing]'s code: it links once its own user allows it too. */
    fun confirmPairing() {
        val answer = confirmed ?: return
        confirmed = null
        pairing = null
        if (status == CastLinkStatus.PAIRING) status = CastLinkStatus.CONNECTING
        publish()
        answer.complete(Unit)
    }

    /** "This device": drops the target, as [disconnect], and closes the picker. */
    fun chooseThisDevice() {
        drop(null)
        closePicker()
    }

    /** Leaves the target: it keeps playing; Play plays here again. */
    fun disconnect() = drop(null)

    fun openControls() {
        if (status != CastLinkStatus.CONNECTED) return
        controlsOpen = true
        publish()
    }

    fun closeControls() {
        controlsOpen = false
        publish()
    }

    fun togglePause() = control(CastCommand.TogglePause)

    fun seekTo(seconds: Double) {
        val ms = (seconds * 1000).toLong()
        control(CastCommand.SeekTo(ms))
        soughtMs = ms
        askedNow()
    }

    /** ±10 s from the controls. */
    fun seekBy(seconds: Double) = control(CastCommand.SeekBy((seconds * 1000).toLong()))

    fun selectAudio(key: String) = control(CastCommand.Audio(key))

    fun selectSubtitle(key: String) = control(CastCommand.Subtitle(key))

    fun selectQuality(key: String) = control(CastCommand.Quality(key))

    fun next() = control(CastCommand.Next)

    fun previous() = control(CastCommand.Previous)

    /** Stops playback on the target; the target stays chosen. */
    fun stop() = control(CastCommand.Stop)

    fun setVolume(percent: Int) {
        val wanted = percent.coerceIn(0, 100)
        control(CastCommand.Volume(wanted))
        askedVolume = wanted
        askedNow()
    }

    /** Shows what was just asked for at once: the receiver's next states still say what was before. */
    private fun askedNow() {
        asked = timeSource.markNow()
        remote = remote?.let { state -> state.copy(positionMs = soughtMs ?: state.positionMs, volume = state.volume?.let { askedVolume ?: it }) }
        publish()
    }

    /** [state] with the position and the volume just asked for, until the receiver has them or [ASKED_MS] passed. */
    private fun withAsked(state: CastState): CastState {
        if (asked.elapsedNow().inWholeMilliseconds >= ASKED_MS) {
            soughtMs = null
            askedVolume = null
        }
        val sought = soughtMs
        if (sought != null && abs(state.positionMs - sought) < ASKED_NEAR_MS) soughtMs = null
        if (askedVolume == state.volume) askedVolume = null
        return state.copy(positionMs = soughtMs ?: state.positionMs, volume = state.volume?.let { askedVolume ?: it })
    }

    fun dismissNotice() {
        notice = null
        publish()
    }

    /**
     * Plays [item] of [serverId] on the target with this device's access to that server; false when no target is
     * connected or this device has no access to hand over (the play then happens here).
     */
    fun cast(serverId: String, item: CastItem): Boolean {
        if (status != CastLinkStatus.CONNECTED) return false
        val access = source.access(serverId) ?: return false
        val id = Uuid.random().toHexString()
        val load = CastMessage.Load(access, item, id)
        val open = link
        if (open == null) waiting = load else if (!open.send(load)) return false
        source.castBegins(serverId, id)
        return true
    }

    /** Whether Play plays on a receiver now. */
    internal val casting: Boolean get() = status == CastLinkStatus.CONNECTED

    private fun control(command: CastCommand) {
        // Only a pause leaves the position asked for before as it is.
        if (command !is CastCommand.Volume && command != CastCommand.TogglePause) soughtMs = null
        link?.takeIf { status == CastLinkStatus.CONNECTED }?.send(CastMessage.Control(command))
    }

    /** Opens a link to [service]'s receiver over its addresses in turn; throws the last failure. */
    private suspend fun open(service: CastService, pair: Boolean): CastLink {
        val id = service.txt["id"]
        val me = me()
        var failure: Exception = IllegalStateException("${service.instance} has no address")
        for (host in service.hosts) {
            val transport = try {
                connect(host, service.port)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = e
                continue
            }
            return senderHandshake(
                transport, me, id, receivers::get, pair,
                confirm = { receiver, code ->
                    val answer = CompletableDeferred<Unit>()
                    confirmed = answer
                    pairing = CastPairingCode(receiver.name, code, T.cast.pairing.senderTitle(receiver.name), T.cast.pairing.senderMessage(receiver.name))
                    if (target?.id == receiver.id) status = CastLinkStatus.PAIRING
                    publish()
                    answer.await()
                },
                remember = receivers::remember, scope = scope, limits = limits.handshake,
            )
        }
        throw failure
    }

    /**
     * Links the remembered receivers the picker lists (not the target) to read what they play; one that failed is tried
     * again as the list changes.
     */
    private suspend fun peekRemembered() {
        val remembered = receivers.load().map { it.device.id }.toSet()
        for (service in services) {
            val id = service.txt["id"] ?: continue
            if (id !in remembered || id == target?.id || id in peekJobs) continue
            peekJobs[id] = scope.launch {
                try {
                    val opened = try {
                        open(service, pair = false)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.d(TAG, e) { "Couldn't read what ${service.instance} plays" }
                        return@launch
                    }
                    peeks[id] = opened
                    opened.incoming.collect { message ->
                        if (message is CastMessage.State && peeks[id] === opened) {
                            playing[id] = message.state
                            publish()
                        }
                    }
                    if (peeks[id] === opened) {
                        peeks.remove(id)
                        playing.remove(id)
                        publish()
                    }
                } finally {
                    if (peekJobs[id] === coroutineContext[Job]) peekJobs.remove(id)
                }
            }
        }
    }

    /**
     * Follows the target's link and every one after it, until one can't be opened again or breaks as soon as it is: that
     * drops the target.
     */
    private suspend fun stay(first: CastLink, service: CastService, device: CastDevice) {
        var open = first
        while (follow(open, device) || open === first) {
            if (link !== open) return
            link = null
            open = relink(service, device) ?: break
            link = open
            waiting?.let(open::send)
            waiting = null
        }
        if (link === open || link == null) drop(notice(CastNoticeKind.RECEIVER_UNREACHABLE, device.name))
    }

    /**
     * A new link to the target, tried at once and, where the app went out of sight or the network was lost by then, again
     * once both are back ([comesBack]).
     */
    private suspend fun relink(service: CastService, device: CastDevice): CastLink? = coroutineScope {
        suspend fun link(): CastLink? = try {
            open(service, pair = false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, e) { "Couldn't link to ${device.name} again" }
            null
        }
        // Watched from before the try: a short loss can be over by the time it fails.
        val away = async(start = CoroutineStart.UNDISPATCHED) { combine(foreground, online) { shown, connected -> shown && connected }.firstOrNull { !it } }
        val again = link()
        // The connection breaks before the system says that the network went.
        val left = again == null && withTimeoutOrNull(limits.networkGoneMs) { away.await() } != null
        away.cancel()
        if (left && comesBack()) link() else again
    }

    /**
     * Waits until the app is in view with a network; false when it stays in view without one for
     * [SenderLimits.offlineMs]. Meanwhile it shows as linking, so Play plays here, and what was cast as the link broke is
     * dropped: the receiver may play something else by then.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun comesBack(): Boolean {
        waiting = null
        return combine(foreground, online, ::Pair).transformLatest { (shown, connected) ->
            status = if (shown && !connected) CastLinkStatus.CONNECTING else CastLinkStatus.CONNECTED
            publish()
            if (!shown) return@transformLatest
            if (!connected) delay(limits.offlineMs)
            emit(connected)
        }.first()
    }

    /** Follows the target's link until it ends; whether the receiver was heard on it for [SenderLimits.steadyMs]. */
    private suspend fun follow(open: CastLink, device: CastDevice): Boolean {
        val since = timeSource.markNow()
        var heard = since
        var steady = false
        val watchdog = scope.launch {
            while (true) {
                delay(limits.silenceMs / 3)
                if (heard.elapsedNow().inWholeMilliseconds > limits.silenceMs) {
                    Log.w(TAG) { "${device.name} went silent" }
                    open.close()
                    return@launch
                }
            }
        }
        try {
            open.incoming.collect { message ->
                heard = timeSource.markNow()
                steady = since.elapsedNow().inWholeMilliseconds >= limits.steadyMs
                when (message) {
                    is CastMessage.State -> {
                        remote = message.state?.let(::withAsked)
                        source.onCast(message.state)
                    }
                    CastMessage.Ended -> {
                        remote = null
                        source.onCast(null)
                        controlsOpen = false
                        notice = notice(CastNoticeKind.ENDED, device.name)
                    }
                    is CastMessage.Failed -> {
                        val kind = when (message.failure) {
                            CastFailure.SERVER_UNREACHABLE -> CastNoticeKind.SERVER_UNREACHABLE
                            CastFailure.PLAYBACK_FAILED -> CastNoticeKind.PLAYBACK_FAILED
                        }
                        // Another cast still plays there: the target stays with it.
                        if (remote == null) return@collect drop(notice(kind, device.name))
                        notice = notice(kind, device.name)
                    }
                    else -> Unit
                }
                publish()
            }
        } finally {
            watchdog.cancel()
        }
        return steady
    }

    /** Leaves the target (with [why] to show): its link closes, Play plays here again. */
    private fun drop(why: CastNotice?) {
        connectJob?.cancel()
        connectJob = null
        val open = link
        link = null
        linkJob?.cancel()
        linkJob = null
        open?.close()
        target = null
        status = CastLinkStatus.IDLE
        waiting = null
        source.onCast(null)
        remote = null
        soughtMs = null
        askedVolume = null
        controlsOpen = false
        pairing = null
        confirmed = null
        if (why != null) notice = why
        publish()
    }

    private fun notice(kind: CastNoticeKind, name: String): CastNotice = CastNotice(
        kind,
        when (kind) {
            CastNoticeKind.RECEIVER_UNREACHABLE -> T.cast.errors.receiverUnreachable(name)
            CastNoticeKind.PAIRING_REFUSED -> T.cast.errors.pairingRefused(name)
            CastNoticeKind.INCOMPATIBLE -> T.cast.errors.incompatible(name)
            CastNoticeKind.SERVER_UNREACHABLE -> T.cast.errors.serverUnreachable(name)
            CastNoticeKind.PLAYBACK_FAILED -> T.cast.errors.playbackFailed(name)
            CastNoticeKind.ENDED -> T.cast.errors.ended(name)
        },
    )

    private fun publish() {
        val target = target
        mutableState.value = CastSenderUiState(
            target = target,
            status = status,
            picker = if (pickerOpen) picker() else null,
            nowPlaying = remote?.takeIf { status == CastLinkStatus.CONNECTED }?.let { nowPlaying(it, target?.name.orEmpty()) },
            controlsOpen = controlsOpen && status == CastLinkStatus.CONNECTED,
            notice = notice,
        )
    }

    private fun picker(): CastPickerUiState {
        // No receiver is listed until this device's own id is known: its own receiver may be among them.
        val selfId = selfId
        val devices = services.takeIf { selfId != null }.orEmpty().mapNotNull { service ->
            val device = service.device()?.takeIf { it.id != selfId } ?: return@mapNotNull null
            val selected = target?.id == device.id
            val plays = if (selected && status == CastLinkStatus.CONNECTED) remote else playing[device.id]
            CastDeviceRow(
                device = device,
                selected = selected && status == CastLinkStatus.CONNECTED,
                connecting = selected && status != CastLinkStatus.CONNECTED,
                nowPlaying = plays?.title?.let(T.cast.picker::playing),
            )
        }.distinctBy { it.device.id }
        return CastPickerUiState(
            fromPlayer = fromPlayer,
            devices = devices,
            thisDeviceSelected = target == null,
            searching = devices.isEmpty() && pickerOpened.elapsedNow().inWholeMilliseconds < limits.searchingMs,
            pairing = pairing,
        )
    }

    private fun nowPlaying(state: CastState, receiverName: String): CastNowPlaying {
        val position = state.positionMs / 1000.0
        val duration = state.durationMs / 1000.0
        return CastNowPlaying(
            receiverName = receiverName,
            kind = state.kind,
            title = state.title,
            subtitle = state.subtitle,
            artworkUrl = state.serverId?.let { serverId -> state.thumb?.let { source.artworkUrl(serverId, it) } },
            paused = state.paused,
            buffering = state.buffering,
            positionSeconds = position,
            durationSeconds = duration,
            position = formatTimecode(position),
            duration = formatTimecode(duration),
            progress = if (state.durationMs > 0) (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f,
            canSeek = state.canSeek,
            audioTracks = state.audio,
            subtitleTracks = state.subtitles,
            qualities = state.qualities,
            hasPrevious = state.hasPrevious,
            hasNext = state.hasNext,
            volume = state.volume,
        )
    }

    internal fun close() = scope.cancel()

    private companion object {
        const val TAG = "CastSender"
        const val ASKED_MS = 3_000L
        const val ASKED_NEAR_MS = 2_000L

        /** An IP literal as compared: without an IPv6 scope (`%en0`), lower case. */
        fun hostKey(host: String): String = host.substringBefore('%').lowercase()

        fun CastService.device(): CastDevice? {
            val id = txt["id"]?.takeIf { it.isNotEmpty() } ?: return null
            val kind = CastDeviceKind.entries.firstOrNull { it.name == txt["kind"] } ?: CastDeviceKind.TV
            return CastDevice(id, txt["name"]?.takeIf { it.isNotEmpty() } ?: instance, txt["platform"].orEmpty(), kind)
        }
    }
}
