package com.edde746.plezy.links

import com.edde746.plezy.log.Log
import com.edde746.plezy.presentation.onboarding.profileSwitchFailure
import com.edde746.plezy.profiles.Profile
import com.edde746.plezy.profiles.ProfileSwitchResult
import com.edde746.plezy.strings.T
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Switches profiles for links. Outlives the profile session a switch replaces.
 */
interface LinkProfiles {
    /** The main screen shows, no sign-in or required profile choice over it; [DeepLinks.pump] once it does. */
    val entered: Boolean

    /** The picker a return to the app owes covers it: a link's profile is picked there, the active one's PIN asked too. */
    val picking: Boolean

    val profiles: List<Profile>

    val activeProfileId: String?

    /** The app is offline: a link opened now and acted on in the same profile waits for no server. */
    val offline: Boolean

    /**
     * Activates [profile], asking for its PIN when it is protected, and closes the picker it was picked in ([picking];
     * one still up otherwise stays). Cancelled while it asks, it takes the PIN off the
     * screen and changes nothing.
     */
    suspend fun switchTo(profile: Profile): ProfileSwitchResult

    /** A switch is past its PIN: the active profile is changing, and the switch must run to its end. */
    val switchCommitted: Boolean

    /**
     * Returns once the app's screens are the active profile's and no switch covers them: a switch starts them anew
     * after it returns, which would take off (and end the video of) a link acted on before then. True when they are
     * [profileId]'s, false when another profile took its place.
     */
    suspend fun awaitScreens(profileId: String): Boolean
}

/**
 * A profile session that acts on links: the main screen of [profileId]; [launch] acts on a link in it, waiting for its
 * server when told to.
 */
class LinkSession(val profileId: String?, val launch: suspend (link: DeepLink, waitsForServer: Boolean) -> Unit)

/**
 * Receives `plezy://` links from every platform ([receive]) and hands each to its owner: one queue for all of them.
 *
 * The same URL again within [DUPLICATE_WINDOW] is the same delivery (a platform that hands the launch link over twice).
 * One link is pending or being acted on at a time; a newer link replaces it, and a play started by hand drops it
 * ([cancel]), wherever it is, a PIN it waits at included; it reports nothing from then on. A link waits until the app
 * is [entered][LinkProfiles.entered]. A link that names a profile is applied first: at startup by the profile start, which activates that profile instead of the previous one and the picker
 * ([claimStartupProfile]/[settleStartupProfile]), and later through [host], which switches (a PIN still asked; backing
 * out drops the link). Under the picker a return owes, that is a tap on the profile there. Only then does the attached [LinkSession] of that profile get the link. An unknown profile and
 * an invalid link are reported ([report]). External player return links go straight to [returnFromExternalPlayer].
 *
 * Main thread only.
 */
class DeepLinks(
    private val scope: CoroutineScope,
    private val report: (String) -> Unit,
    private val returnFromExternalPlayer: suspend (String) -> Unit,
    private val time: TimeSource = TimeSource.Monotonic,
) {
    /** Applies a link's profile once startup is over. */
    var host: LinkProfiles? = null
        set(value) {
            field = value
            pump()
        }

    private var pending: PendingLink? = null
    private var startupClaim: PendingLink? = null
    private var session: LinkSession? = null

    /** The attached session's links: cancelled when it detaches, so a link never acts in the next profile. */
    private var sessionJob: Job? = null

    /** The link the session acts on: looking for its title, or for a server to answer. */
    private var launched: Job? = null

    /** The switch to a link's profile; null once it ended. */
    private var switch: Job? = null
    private var lastUrl: String? = null
    private var lastUrlAt: TimeMark? = null

    /** Accepts [url] from any source. */
    fun receive(url: String) {
        val since = lastUrlAt?.elapsedNow()
        if (url == lastUrl && since != null && since < DUPLICATE_WINDOW) return
        lastUrl = url
        lastUrlAt = time.markNow()

        val link = DeepLink.parse(url)
        if (link == null) {
            Log.w(TAG) { "Not a valid Plezy link" }
            report(T.deepLinks.invalid)
            return
        }
        Log.i(TAG) { "Link: ${link::class.simpleName}" }
        if (link is DeepLink.ExternalPlayerReturn) {
            scope.launch {
                try {
                    returnFromExternalPlayer(link.url)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, e) { "External player return failed" }
                }
            }
            return
        }
        cancel()
        pending = PendingLink(link, openedOffline = host?.offline)
        pump()
    }

    /** Drops the link waiting or still being acted on: the viewer started something else. */
    fun cancel() {
        pending = null
        launched?.cancel()
        launched = null
        if (host?.switchCommitted == false) {
            switch?.cancel()
            switch = null
        }
    }

    /**
     * For the profile start, before the first bind: the profile the pending link names, which the start activates in
     * place of the previously active profile and the profile picker, then answers with [settleStartupProfile]. Null
     * when the link names no profile, none that matches (reported once a session is up) or one the start can't
     * activate by itself ([claimable] false: a PIN to ask, which the switch asks once a session is up).
     */
    fun claimStartupProfile(profiles: List<Profile>, claimable: (Profile) -> Boolean = { true }): Profile? {
        val pending = pending ?: return null
        val ref = pending.link.profile
        if (ref == null || !pending.awaitsProfile) return null
        val profile = resolveLinkProfile(profiles, ref)?.takeIf(claimable) ?: return null
        startupClaim = pending
        return profile
    }

    /** The start made the claimed profile active ([applied]), or couldn't (the viewer backed out of its PIN): drops the link. */
    fun settleStartupProfile(applied: Boolean) {
        val claim = startupClaim
        startupClaim = null
        if (claim == null || pending !== claim) return
        if (applied) claim.awaitsProfile = false else pending = null
        pump()
    }

    /** Attaches the session that acts on links until [detach], and delivers a pending link for its profile. */
    fun attach(session: LinkSession) {
        if (this.session !== session) {
            sessionJob?.cancel()
            sessionJob = SupervisorJob(scope.coroutineContext[Job])
        }
        this.session = session
        pump()
    }

    fun detach(session: LinkSession) {
        if (this.session !== session) return
        this.session = null
        sessionJob?.cancel()
        sessionJob = null
    }

    /** Delivers the pending link, if it no longer waits for anything. */
    fun pump() {
        val pending = pending ?: return
        val session = session ?: return
        val host = host ?: return
        if (switch != null) return
        if (!host.entered) {
            // A profile that isn't there is reported once one is picked.
            if (host.picking && pending.awaitsProfile) resolveLinkProfile(host.profiles, pending.link.profile!!)?.let { switchFor(pending, it, host) }
            return
        }

        if (pending.awaitsProfile) {
            val ref = pending.link.profile!!
            val profile = resolveLinkProfile(host.profiles, ref)
            if (profile == null) {
                this.pending = null
                report(T.deepLinks.profileNotFound(profile = ref))
                return
            }
            if (profile.id != host.activeProfileId) {
                switchFor(pending, profile, host)
                return
            }
            pending.awaitsProfile = false
        }

        // A session about to be replaced by a profile switch must not act.
        if (session.profileId != host.activeProfileId) return
        this.pending = null
        // Taken as the link is handled: whatever turns offline or online while it waits for the screens. Online as it
        // came or as it is handled, or after its own switch, it waits.
        val waitsForServer = pending.switched || pending.openedOffline == false || !host.offline
        launched = scope.launch(sessionJob!!) {
            try {
                if (session.profileId?.let { host.awaitScreens(it) } == false) return@launch
                session.launch(pending.link, waitsForServer)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, e) { "Launching ${pending.link::class.simpleName} failed" }
            }
        }
    }

    private fun switchFor(pending: PendingLink, profile: Profile, host: LinkProfiles) {
        // Started once [switch] holds it: what it changes on the way pumps again.
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val result = try {
                host.switchTo(profile)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, e) { "Switching to ${profile.id} failed" }
                ProfileSwitchResult.FAILED
            }
            switch = null
            if (this@DeepLinks.pending === pending) {
                if (result == ProfileSwitchResult.SWITCHED) {
                    pending.switched = true
                    // A return's picker, up by now or still to come, asks again: there the link picks its profile once more.
                    pending.awaitsProfile = !host.entered
                } else {
                    this@DeepLinks.pending = null
                    profileSwitchFailure(result, profile)?.let(report)
                }
            }
            // A newer link that arrived meanwhile runs now.
            pump()
        }
        switch = job
        job.start()
    }

    /**
     * [openedOffline]: the app was offline as the link came (null before a host could tell); [switched]: the link
     * switched the profile. A link opened offline that stays in its profile waits for no server.
     */
    private class PendingLink(val link: DeepLink, val openedOffline: Boolean?) {
        var switched = false
        /** The link names a profile that isn't applied yet. */
        var awaitsProfile: Boolean = link.profile != null
    }

    companion object {
        /** How long an identical URL counts as the same delivery. */
        val DUPLICATE_WINDOW: Duration = 2.seconds
        private const val TAG = "DeepLinks"
    }
}
