package com.edde746.plezy.ui.app

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.edde746.plezy.app.AppSession
import com.edde746.plezy.presentation.home.UserMenuAction
import com.edde746.plezy.presentation.navigation.AuthErrorBannerUi
import com.edde746.plezy.presentation.navigation.TopLevelDestination
import com.edde746.plezy.presentation.probeName
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.components.BusyOverlay
import com.edde746.plezy.ui.components.ButtonStyle
import com.edde746.plezy.ui.components.ConfirmDialog
import com.edde746.plezy.ui.components.ItemMenuEntry
import com.edde746.plezy.ui.components.ItemMenuSection
import com.edde746.plezy.ui.components.PlezyButton
import com.edde746.plezy.ui.components.PlezySurface
import com.edde746.plezy.ui.components.SectionedItemMenu
import com.edde746.plezy.ui.components.TimedToast
import com.edde746.plezy.ui.icons.PlezyIcons
import com.edde746.plezy.ui.navigation.OfflineMark
import com.edde746.plezy.ui.navigation.icon
import com.edde746.plezy.ui.onboarding.ProfileAvatar
import com.edde746.plezy.ui.probe.layoutProbe
import com.edde746.plezy.ui.theme.LocalAppearance
import com.edde746.plezy.ui.theme.PlezyColors
import com.edde746.plezy.ui.theme.LocalPlezyDimens

/**
 * The running profile's avatar at the foot of the rail and the TV column ([expanded]: its name beside it, the open TV
 * column), with the offline mark on its corner while the device is offline ([OfflineMark]). It opens the profile menu
 * ([ProfileMenu]), which holds the rail's Settings: [selected] (Settings shows, beside the rail) draws the rail's
 * selected tone round it and a ring in the text colour, as the tone alone shows only as a thin edge round the avatar.
 * Phones have the menu on their bar's profile item instead. Harness names: `nav.profile`, `nav.offline`.
 */
@Composable
internal fun ProfileButton(app: AppSession, expanded: Boolean, selected: Boolean) {
    val state by app.userMenu.state.collectAsState()
    val offline = app.shell.state.collectAsState().value.offline
    var open by remember { mutableStateOf(false) }
    val active = state.active
    Box {
        PlezySurface(
            onClick = { open = true },
            enabled = !state.switching,
            shape = CircleShape,
            color = if (selected) PlezyColors.Text.copy(alpha = 0.16f) else Color.Transparent,
            selected = selected,
            modifier = Modifier
                .layoutProbe("nav.profile")
                .then(if (selected) Modifier.border(2.dp, PlezyColors.Text, CircleShape) else Modifier)
                .semantics {
                    contentDescription = T.screens.switchProfile
                    if (offline) stateDescription = T.downloads.syncRuleOffline
                },
        ) {
            Row(
                Modifier.padding(AvatarInset).then(if (expanded) Modifier.padding(end = 12.dp) else Modifier),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (active != null) {
                    ProfileAvatar(active.name, active.avatarUrl, AvatarSize, locked = false)
                } else {
                    Icon(PlezyIcons.Person, contentDescription = null, Modifier.size(AvatarSize))
                }
                if (expanded && active != null) {
                    Text(active.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        // Over the avatar's lower trailing corner, outside the button's circle (which would cut it).
        if (offline) OfflineMark(MarkSize, Modifier.padding(start = AvatarInset + AvatarSize - MarkSize + MarkOverhang, top = AvatarInset + AvatarSize - MarkSize + MarkOverhang))
        ProfileMenu(app, open, onDismiss = { open = false })
    }
}

/**
 * The profile menu, opened at the element it is placed beside (in a Box around both): while the device is offline,
 * Reconnect first under an Offline header (Reconnecting while it runs), then one list: the destinations a phone's bar
 * leaves to it ([held] but Settings, which [onSelect] shows), Settings, the other profiles to switch to (a PIN asked
 * where one guards it) with Manage profiles, and Log out (asked first, [UserMenuNotices]). Shown by the rail's avatar
 * ([ProfileButton]) and a phone bar's profile item. Harness names: `nav.profile.menu.<entry>` (`offline.reconnect`,
 * `destination.<name>`, `profile.<id>`, `manage_profiles`, `settings`, `logout`).
 */
@Composable
internal fun ProfileMenu(
    app: AppSession,
    open: Boolean,
    onDismiss: () -> Unit,
    held: List<TopLevelDestination> = emptyList(),
    onSelect: (TopLevelDestination) -> Unit = {},
) {
    val state by app.userMenu.state.collectAsState()
    val offline = app.shell.state.collectAsState().value.offline
    val reconnecting = app.reconnect.state.collectAsState().value.reconnecting
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val destinations = held.filter { it != TopLevelDestination.SETTINGS }.map { destination ->
        ItemMenuEntry(destination.label, probe = "destination.${destination.probeName}", icon = destination.icon()) { onSelect(destination) }
    }
    fun action(action: UserMenuAction) = ItemMenuEntry(
        action.label,
        probe = action.name.lowercase(),
        icon = when (action) {
            UserMenuAction.SETTINGS -> PlezyIcons.Settings
            UserMenuAction.MANAGE_PROFILES -> PlezyIcons.Group
            UserMenuAction.LOGOUT -> PlezyIcons.Logout
        },
        destructive = action == UserMenuAction.LOGOUT,
    ) { app.userMenu.act(action) }
    val profiles = state.profiles.map { profile ->
        ItemMenuEntry(
            profile.name,
            probe = "profile.${profile.id}",
            contentLabel = true,
            leading = { ProfileAvatar(profile.name, profile.avatarUrl, 24.dp, locked = false) },
            trailing = if (profile.locked) ({ Icon(PlezyIcons.Lock, contentDescription = null, Modifier.size(14.dp), tint = muted) }) else null,
        ) { app.userMenu.switchTo(profile.id) }
    }
    // One list without dividers in the store's order (Settings, the profiles, Manage profiles, Log out): the menu is short.
    val entries = destinations + state.leadingActions.map(::action) + profiles + state.trailingActions.map(::action)
    val reconnect = ItemMenuEntry(
        if (reconnecting) T.watchTogether.reconnecting else T.common.reconnect,
        probe = "offline.reconnect",
        icon = PlezyIcons.Refresh,
        onClick = app.reconnect::reconnect,
    )
    val sections = listOfNotNull(ItemMenuSection(T.downloads.syncRuleOffline, listOf(reconnect)).takeIf { offline }, ItemMenuSection(null, entries))
    SectionedItemMenu(open, onDismiss, sections, "nav.profile.menu", title = state.active?.name, contentTitle = state.active != null)
    UserMenuNotices(app)
}

/**
 * The profile menu's notices: "Switching profile…" over the app while a switch runs, wherever it started, then Log out's
 * confirmation and its message. Harness name `nav.profile.switching`.
 */
@Composable
private fun UserMenuNotices(app: AppSession) {
    val state by app.userMenu.state.collectAsState()
    if (state.switching) BusyOverlay(T.profiles.switchingProfile, null, "nav.profile.switching")
    state.confirm?.let { confirm ->
        ConfirmDialog(
            confirm.title,
            confirm.message,
            confirm.confirmLabel,
            onConfirm = app.userMenu::confirm,
            onCancel = app.userMenu::dismissConfirm,
            probe = "nav.profile.logout",
            modifier = Modifier.layoutProbe("nav.profile.logout", reportsFocus = false),
        )
    }
    state.message?.let { TimedToast(it, "nav.profile.message", app.userMenu::messageShown) }
}

private val AvatarSize = 40.dp
private val MarkSize = 20.dp

/** Room round the avatar inside the button's circle. */
private val AvatarInset = 4.dp

/** How far the offline mark reaches past the avatar's edge. */
private val MarkOverhang = 4.dp

/**
 * A line across the top of the screen while a server refuses the account ([auth]: its message, with Sign in again for
 * an expired session). Its content keeps to the screens' edges ([com.edde746.plezy.ui.theme.PlezyDimens.screenPadding],
 * on TV the overscan-safe one). Screen readers speak it as it shows and as it changes. Harness names: `nav.sync`,
 * `auth.signInAgain`.
 */
@Composable
internal fun SyncLine(icon: ImageVector, text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Surface(color = PlezyColors.SurfaceHigh, modifier = Modifier.fillMaxWidth().layoutProbe("nav.sync")) {
        Row(
            modifier.padding(horizontal = LocalPlezyDimens.current.screenPadding, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = PlezyColors.Error)
            Text(
                text,
                Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.labelLarge,
                color = PlezyColors.Text,
            )
            action?.invoke()
        }
    }
}

/**
 * A [SyncLine]'s action: a quiet text button, on TV the primary's solid tint, as on the line's own surface a remote's
 * button at rest would read as more of the line's text.
 */
@Composable
private fun SyncLineAction(text: String, onClick: () -> Unit, probe: String) {
    PlezyButton(text, onClick, Modifier.layoutProbe(probe), style = if (LocalAppearance.current.tv) ButtonStyle.PRIMARY else ButtonStyle.TEXT)
}

/**
 * [SyncLine] for servers refusing the account ([AuthErrorBannerUi]); an expired session offers Sign in again. Harness
 * names `app.authBanner`, `app.authBanner.signIn`.
 */
@Composable
internal fun AuthLine(banner: AuthErrorBannerUi, onSignInAgain: () -> Unit, modifier: Modifier = Modifier) {
    val text = listOfNotNull(banner.sessionExpired, banner.accessDenied).joinToString("\n")
    SyncLine(PlezyIcons.SyncProblem, text, modifier.layoutProbe("app.authBanner", reportsFocus = false)) {
        if (banner.signInAgain) SyncLineAction(T.connections.signInAgain, onSignInAgain, "app.authBanner.signIn")
    }
}
