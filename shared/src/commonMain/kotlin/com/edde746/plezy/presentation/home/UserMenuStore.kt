package com.edde746.plezy.presentation.home

import com.edde746.plezy.data.connections.ConnectionStore
import com.edde746.plezy.log.Log
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.presentation.onboarding.AccountsHost
import com.edde746.plezy.presentation.onboarding.ConfirmUi
import com.edde746.plezy.presentation.onboarding.PinPrompter
import com.edde746.plezy.presentation.onboarding.profileSwitchBusy
import com.edde746.plezy.presentation.onboarding.profileSwitchFailure
import com.edde746.plezy.profiles.Profile
import com.edde746.plezy.profiles.ProfileConnectionRegistry
import com.edde746.plezy.profiles.ProfileRemoval
import com.edde746.plezy.profiles.ProfileServices
import com.edde746.plezy.profiles.ProfileSwitchResult
import com.edde746.plezy.profiles.groupConnectionsByProfile
import com.edde746.plezy.profiles.resolveProfileAvatarUrls
import com.edde746.plezy.servers.childScope
import com.edde746.plezy.strings.T
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * A profile in Home's user menu: its avatar ([avatarUrl]: its Plex Home user's picture, else its oldest connection's
 * user picture, as the profile picker shows it; else its initial) and a lock where a PIN guards it.
 */
data class UserMenuProfile(val id: String, val name: String, val avatarUrl: String?, val locked: Boolean)

/** The user menu's entries after the profiles (a divider between), in this order. */
enum class UserMenuAction {
    /** The profile picker, where profiles are managed. */
    MANAGE_PROFILES,
    SETTINGS,

    /** Logs out of every profile, after a confirm. */
    LOGOUT,
    ;

    val label: String
        get() = when (this) {
            MANAGE_PROFILES -> T.profiles.manageProfiles
            SETTINGS -> T.common.settings
            LOGOUT -> T.common.logout
        }
}

/**
 * Home's user menu: the button shows [active]'s avatar (none: the account icon); the menu lists the other [profiles],
 * then [actions]. [switching] covers the screen with "Switching profile…" and disables the menu; [confirm] is Log out's
 * question; [message] a snackbar to show once. The profile menus of the bar, the rail and the sidebar list
 * [leadingActions], the [profiles], then [trailingActions].
 */
data class UserMenuUiState(
    val active: UserMenuProfile? = null,
    val profiles: List<UserMenuProfile> = emptyList(),
    val actions: List<UserMenuAction> = UserMenuAction.entries,
    val switching: Boolean = false,
    val confirm: ConfirmUi? = null,
    val message: String? = null,
) {
    /** The actions a profile menu lists before the [profiles]: Settings, at its head. */
    val leadingActions: List<UserMenuAction>
        get() = actions.filter { it == UserMenuAction.SETTINGS }

    /** The actions a profile menu lists after the [profiles]: Manage profiles, then Log out, last. */
    val trailingActions: List<UserMenuAction>
        get() = actions.filter { it != UserMenuAction.SETTINGS }
}

/**
 * Home's user menu (the toolbar's last action). A profile switches to it, its PIN asked through [pins]; Manage profiles
 * opens the profile picker, Settings [openSettings]; Log out asks first, then logs out of every profile with its
 * integrations ([ProfileRemoval.logOutAll]) and goes back to the sign-in. Nothing acts while a switch runs.
 */
class UserMenuStore(
    private val profiles: ProfileServices,
    private val removal: ProfileRemoval,
    connections: ConnectionStore,
    bindings: ProfileConnectionRegistry,
    private val pins: PinPrompter,
    private val host: AccountsHost,
    private val openSettings: () -> Unit,
    parentScope: CoroutineScope,
) {
    private val scope = parentScope.childScope()
    private var others: List<Profile> = othersOf(profiles.profiles.value, profiles.active.value)

    /** Each profile's picture by id ([resolveProfileAvatarUrls]); until the connections are read, none. */
    private var avatars: Map<String, String?> = emptyMap()

    // Seeded from the profiles as they are now, so a screen that opens with the store draws the profile at once.
    private val mutableState = MutableStateFlow(UserMenuUiState(active = profiles.active.value?.let(::entry), profiles = others.map(::entry)))
    private val switchingTo = MutableStateFlow(false)

    val state: StateFlow<UserMenuUiState> = mutableState.asStateFlow()

    init {
        scope.launch {
            // The profiles as they change, at once: a profile just made active is named from the chrome's first frame,
            // its picture the last read's until the connections are read again.
            combine(profiles.profiles, profiles.active, ::Pair).collect { (all, active) -> publish(all, active) }
        }
        scope.launch {
            combine(profiles.profiles, combine(connections.observe(), bindings.observeAll(), profiles.plexHomeUsers, ::Triple)) { all, (stored, rows, homeUsers) ->
                resolveProfileAvatarUrls(all, groupConnectionsByProfile(rows), stored.associateBy { it.id }, homeUsers)
            }.collect {
                avatars = it
                publish(profiles.profiles.value, profiles.active.value)
            }
        }
        scope.launch {
            profileSwitchBusy(switchingTo, profiles, pins).collect { switching -> mutableState.update { it.copy(switching = switching) } }
        }
    }

    private fun othersOf(all: List<Profile>, active: Profile?) = all.filter { it.id != active?.id }

    private fun publish(all: List<Profile>, active: Profile?) {
        others = othersOf(all, active)
        mutableState.update { it.copy(active = active?.let(::entry), profiles = others.map(::entry)) }
    }

    /** Switches to profile [id], asking its PIN where one guards it. */
    fun switchTo(id: String) {
        if (switchingTo.value) return
        val profile = others.firstOrNull { it.id == id } ?: return
        switchingTo.value = true
        scope.launch {
            val result = try {
                profiles.switchProfile(profile, pins::ask)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, e) { "Switching to ${profile.id} failed" }
                ProfileSwitchResult.FAILED
            } finally {
                switchingTo.value = false
            }
            profileSwitchFailure(result, profile)?.let { message -> mutableState.update { it.copy(message = message) } }
        }
    }

    fun act(action: UserMenuAction) {
        if (mutableState.value.switching) return
        when (action) {
            UserMenuAction.MANAGE_PROFILES -> host.open(Route.ProfilePicker(required = false, manage = true))
            UserMenuAction.SETTINGS -> openSettings()
            UserMenuAction.LOGOUT -> mutableState.update { it.copy(confirm = ConfirmUi(T.common.logout, T.messages.logoutConfirm, T.common.logout)) }
        }
    }

    /** Log out confirmed: every profile, account and integration goes, and the sign-in shows. */
    fun confirm() {
        if (mutableState.value.confirm == null) return
        mutableState.update { it.copy(confirm = null) }
        scope.launch {
            try {
                removal.logOutAll()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, e) { "Logging out failed" }
                mutableState.update { it.copy(message = T.errors.failedToLogOut) }
                return@launch
            }
            host.signedOut()
        }
    }

    fun dismissConfirm() {
        mutableState.update { it.copy(confirm = null) }
    }

    fun messageShown() {
        mutableState.update { it.copy(message = null) }
    }

    fun close() = scope.cancel()

    private fun entry(profile: Profile) = UserMenuProfile(profile.id, profile.displayName, avatars[profile.id] ?: profile.avatarThumbUrl, profile.isPinProtected)

    private companion object {
        const val TAG = "UserMenu"
    }
}
