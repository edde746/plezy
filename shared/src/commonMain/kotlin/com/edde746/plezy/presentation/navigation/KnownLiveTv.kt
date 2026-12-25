package com.edde746.plezy.presentation.navigation

import com.edde746.plezy.profiles.ProfileBindState
import com.edde746.plezy.servers.MultiServerState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Whether Live TV shows ([hasLiveTv]), and whether the chrome can show that yet ([decided]). */
data class LiveTvOffer(val hasLiveTv: Boolean, val decided: Boolean)

/**
 * Whether the active profile's servers offer Live TV, for the chrome ([state]): their answer once it is in (the profile's
 * bind settled and every connected server asked), else the answer they gave the last time, kept per profile across
 * launches ([load], [save]). So the chrome's destinations are known before its first frame, and Live TV comes or goes
 * only when the servers' answer really changed. A profile with neither is undecided until its servers answer; one whose
 * bind settled with no server connected is decided without Live TV, which shows only with a server. An answer is kept
 * under the profile the bind was for ([ProfileBindState.profileId]) and counts only for that one: the active profile
 * changes before its servers do.
 */
class KnownLiveTv(
    activeProfileId: StateFlow<String?>,
    servers: StateFlow<MultiServerState>,
    bindState: StateFlow<ProfileBindState>,
    private val load: suspend (profileId: String) -> Boolean?,
    private val save: suspend (profileId: String, hasLiveTv: Boolean) -> Unit,
    scope: CoroutineScope,
) {
    /** What [profileId]'s servers answered the last time; [hasLiveTv] null when they never have. */
    private data class Remembered(val profileId: String, val hasLiveTv: Boolean?)

    /** The active profile's record once read ([load]) or answered; another profile's while the active one's is read. */
    private val remembered = MutableStateFlow<Remembered?>(null)

    val state: StateFlow<LiveTvOffer> =
        combine(activeProfileId, servers, bindState, remembered, ::offer)
            .stateIn(scope, SharingStarted.Eagerly, offer(activeProfileId.value, servers.value, bindState.value, remembered.value))

    init {
        scope.launch {
            activeProfileId.filterNotNull().distinctUntilChanged().collectLatest { id ->
                if (remembered.value?.profileId == id) return@collectLatest
                val stored = load(id)
                // An answer that came in during the read is newer than the record.
                if (remembered.value?.profileId != id) remembered.value = Remembered(id, stored)
            }
        }
        scope.launch {
            combine(servers, bindState) { servers, bind -> bind.profileId?.takeIf { answered(servers, bind) }?.let { it to servers.hasLiveTv } }
                .filterNotNull()
                .distinctUntilChanged()
                .collect { (id, hasLiveTv) ->
                    val answer = Remembered(id, hasLiveTv)
                    if (remembered.value == answer) return@collect
                    if (id == activeProfileId.value) remembered.value = answer
                    save(id, hasLiveTv)
                }
        }
    }

    private fun offer(profileId: String?, servers: MultiServerState, bind: ProfileBindState, remembered: Remembered?): LiveTvOffer {
        val own = bind.profileId == profileId
        if (own && answered(servers, bind)) return LiveTvOffer(servers.hasLiveTv, decided = true)
        // A profile left with no server at all has no Live TV, whatever it had before.
        if (own && !bind.unsettled && servers.serverIds.isEmpty()) return LiveTvOffer(hasLiveTv = false, decided = true)
        remembered?.takeIf { it.profileId == profileId }?.hasLiveTv?.let { return LiveTvOffer(it, decided = true) }
        val noServer = own && !bind.unsettled && !servers.hasConnectedServers
        return LiveTvOffer(hasLiveTv = false, decided = profileId == null || noServer)
    }

    /** The profile's bind has settled and every server it connected has said whether it offers Live TV. */
    private fun answered(servers: MultiServerState, bind: ProfileBindState): Boolean =
        !bind.unsettled && servers.hasConnectedServers && servers.liveTvChecked
}
