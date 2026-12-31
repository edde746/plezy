package com.edde746.plezy.links

import com.edde746.plezy.app.AppServers
import com.edde746.plezy.catalog.CatalogSource
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.model.buildGlobalKey
import com.edde746.plezy.profiles.Profile
import com.edde746.plezy.profiles.ProfilePinPrompt
import com.edde746.plezy.profiles.ProfileSwitchResult
import com.edde746.plezy.servers.OfflineWatchDownloads
import com.edde746.plezy.strings.T
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.time.Duration

/**
 * The running app's `plezy://` links ([com.edde746.plezy.app.AppSession.links]): every platform hands each link it is
 * opened with to [open], and one queue ([DeepLinks]) delivers it.
 *
 * A link waits for a profile session (the active profile, once it is read and bound) and for the main screen, a sign-in
 * or a required profile choice over first. A link naming a profile is applied first: at startup the profiles' start
 * activates it ([startupProfile]); later the switch asks for its PIN as the profile picker does ([start]'s `pinPrompt`).
 * What a link can't do (an invalid link, an unknown profile, a title no server has) shows as [message] until the UI
 * dismisses it.
 */
class AppLinks internal constructor(private val scope: CoroutineScope) {
    private val mutableMessage = MutableStateFlow<String?>(null)

    /** What a link couldn't do, for the UI to show (a snackbar) and then [dismissMessage]. */
    val message: StateFlow<String?> = mutableMessage.asStateFlow()

    private var returnFromExternalPlayer: suspend (String) -> Unit = {}

    private val queue = DeepLinks(scope, ::report, { returnFromExternalPlayer(it) })

    /** Takes a link the OS handed the app. */
    fun open(url: String) = queue.receive(url)

    /** The viewer starts a playback by hand: a link still on its way there no longer plays over it. */
    internal fun cancel() = queue.cancel()

    /** Clears [message] once the UI has shown [shown]. */
    fun dismissMessage(shown: String) {
        mutableMessage.compareAndSet(shown, null)
    }

    /** For the profiles' start: the profile a launch link names, unless it has a PIN to ask. */
    internal fun startupProfile(profiles: List<Profile>): Profile? = queue.claimStartupProfile(profiles) { !it.isPinProtected }

    internal fun settleStartupProfile(applied: Boolean) = queue.settleStartupProfile(applied)

    /**
     * Starts delivering links in the app over [servers]: profile switches through [servers]' profiles with [pinPrompt],
     * sessions following the active profile, a link's title resolved over its servers ([PlayLinkResolver]: [downloads] for
     * downloaded copies, no wait for a server while [isOffline], the connected Plex catalog ([plexCatalog]) for a
     * catalogue link's Plex GUID) and handed to [launch], with how long the link may wait for a server, once the screens
     * are the profile's ([screensFor]) and the app is [entered] (read again at each of [enteredChanges]), external
     * player returns to [externalPlayerReturn]. A
     * link's profile switch, its PIN accepted, first ends the video playing ([beforeSwitch]), so its last progress
     * report goes out as the profile it played for; backing out of the PIN leaves the video.
     * Under the picker a return owes ([picking]) a link picks its profile, and [picked] closes the picker.
     */
    internal fun start(
        servers: AppServers,
        downloads: OfflineWatchDownloads,
        isOffline: () -> Boolean,
        plexCatalog: () -> CatalogSource?,
        beforeSwitch: suspend () -> Unit,
        screensFor: suspend (profileId: String) -> Boolean,
        entered: () -> Boolean,
        picking: () -> Boolean,
        picked: suspend () -> Unit,
        enteredChanges: Flow<*>,
        launch: suspend (link: DeepLink, resolver: PlayLinkResolver, serverWait: Duration) -> Unit,
        externalPlayerReturn: suspend (String) -> Unit,
    ) {
        val profiles = servers.profiles
        returnFromExternalPlayer = externalPlayerReturn
        queue.host = object : LinkProfiles {
            override val entered: Boolean get() = entered()
            override val picking: Boolean get() = picking()
            override val profiles: List<Profile> get() = profiles.profiles.value
            override val activeProfileId: String? get() = profiles.active.value?.id
            override val offline: Boolean get() = isOffline()

            override suspend fun switchTo(profile: Profile): ProfileSwitchResult {
                // Only a choice made in the picker, its PIN typed over it, closes it: not one from before the return.
                var inPicker = this.picking
                val prompt: ProfilePinPrompt = { target, incorrect ->
                    // In the picker a wrong PIN ends the link; the viewer goes on there.
                    if (incorrect && inPicker) null else profiles.pinPrompt?.invoke(target, incorrect)?.also { inPicker = this.picking }
                }
                return profiles.switchProfile(
                    profile,
                    prompt,
                    beforeSwitch = { if (profile.id != activeProfileId) beforeSwitch() },
                    // Under the switch's cover, so the picker isn't seen again on its way out.
                    afterSwitch = { result -> if (result == ProfileSwitchResult.SWITCHED && inPicker) picked() },
                )
            }

            override val switchCommitted: Boolean get() = profiles.switching.value

            override suspend fun awaitScreens(profileId: String) = screensFor(profileId)
        }
        scope.launch { enteredChanges.collect { queue.pump() } }
        scope.launch {
            var session: LinkSession? = null
            // A profile's session starts once its bind has settled ([ProfileBindState.unsettled] is also true before
            // the first bind starts, right after the profile is read). The three are read together at each change, not
            // from combine's arguments, which can pair one flow's new value with another's old one: a link handed to a
            // session that detaches a moment later is cancelled and gone.
            combine(profiles.active, profiles.hydrated, profiles.bindState) { _, _, _ -> }.collect {
                val profileId = profiles.active.value?.id?.takeIf { profiles.hydrated.value }
                // A session stays through its own profile's rebinds: a link it acts on waits for the servers again.
                if (profileId != null && session?.profileId == profileId) return@collect
                session?.let(queue::detach)
                session = profileId?.takeIf { !profiles.bindState.value.unsettled }?.let { id ->
                    LinkSession(id) { link, waitsForServer ->
                        val serverWait = if (waitsForServer) PlayLinkResolver.SERVER_WAIT else Duration.ZERO
                        val store = servers.store
                        val plex = plexCatalog()
                        val resolver = PlayLinkResolver(
                            PlayLinkSources(
                                clientFor = store::client,
                                isServerOnline = { store.state.value.isServerOnline(it) },
                                hasOnlineServers = { store.state.value.hasConnectedServers },
                                serversChanged = store.state,
                                findCatalogCopies = { target ->
                                    servers.aggregation.findByExternalIdsAloneAcrossServers(
                                        target.ids,
                                        target.kind,
                                        store.state.value.expectedServerIds.toSet(),
                                        target.plexGuid,
                                    )
                                },
                                findPlaylists = { target ->
                                    servers.aggregation.findPlaylists(target.title, target.serverId?.let(::setOf) ?: store.state.value.expectedServerIds.toSet())
                                },
                                downloadedItem = { serverId: ServerId, itemId: String ->
                                    buildGlobalKey(serverId, itemId).let { if (downloads.isDownloaded(it)) downloads.metadata(it) else null }
                                },
                                resolvePlexHash = if (plex == null) null else { target -> plex.resolveItemIds(target.kind, target.ids)?.plex },
                            ),
                            serverWait = serverWait,
                        )
                        launch(link, resolver, serverWait)
                    }
                }
                session?.let(queue::attach)
            }
        }
    }

    /** Shows [failure] as what a link to a title couldn't do ([message]). */
    internal fun report(failure: PlayLinkFailure) = report(
        when (failure) {
            PlayLinkFailure.SERVER_UNAVAILABLE -> T.deepLinks.serverUnavailable
            PlayLinkFailure.NOT_FOUND -> T.deepLinks.notFound
            PlayLinkFailure.UNSUPPORTED_ITEM -> T.deepLinks.unsupportedItem
        },
    )

    /** Shows [message] ([AppLinks.message]): an invalid link, an unknown profile, a live channel not found. */
    internal fun report(message: String) {
        mutableMessage.value = message
    }
}
