package com.edde746.plezy.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.edde746.plezy.app.AppSession
import com.edde746.plezy.plex.PlexCustomAddresses
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.presentation.settings.PlexAddressProbeResult
import com.edde746.plezy.presentation.settings.PlexAddressProbeStatus
import com.edde746.plezy.presentation.settings.PlexServerAddressesPage
import com.edde746.plezy.presentation.settings.PlexServerAddressesUiState
import com.edde746.plezy.presentation.settings.PlexTestBanner
import com.edde746.plezy.presentation.settings.PlexTestBannerKind
import com.edde746.plezy.presentation.settings.ServerEndpointSummary
import com.edde746.plezy.presentation.settings.SettingIcon
import com.edde746.plezy.presentation.settings.SettingsPageId
import com.edde746.plezy.presentation.settings.plexServerActiveLine
import com.edde746.plezy.presentation.settings.plexServerModeSummary
import com.edde746.plezy.settings.PlexCustomAddressMode
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.components.ButtonStyle
import com.edde746.plezy.ui.components.Chevron
import com.edde746.plezy.ui.components.GroupRow
import com.edde746.plezy.ui.components.IconButtonStyle
import com.edde746.plezy.ui.components.PlezyButton
import com.edde746.plezy.ui.components.PlezyIconButton
import com.edde746.plezy.ui.components.PlezySurface
import com.edde746.plezy.ui.components.TextFieldDialog
import com.edde746.plezy.ui.icons.PlezyIcons
import com.edde746.plezy.ui.probe.layoutProbe
import com.edde746.plezy.ui.theme.LocalPlezyColors
import com.edde746.plezy.ui.theme.LocalPlezyDimens
import com.edde746.plezy.ui.theme.PlezyColors
import dev.edde746.focus.FocusMemory
import dev.edde746.focus.OnTextChange
import dev.edde746.focus.RestoreFocus
import dev.edde746.focus.rememberFocus
import dev.edde746.focus.rememberFocusMemory

private val BannerShape = RoundedCornerShape(14.dp)

@Composable
private fun warningTint(): Color = if (LocalPlezyColors.current.isDark) PlezyColors.Brand else Color(0xFFB34700)

/**
 * Settings → Connections → Plex Server Addresses ([SettingsPageId.PLEX_SERVER_ADDRESSES]):
 * - When [serverId] is null: lists all connected Plex servers, shows the global Connection Mode selector
 *   (`Prefer Custom Addresses` / `Only Use Custom Addresses` / `Automatic (plex.tv)`), and Reconnect Servers.
 * - When [serverId] is non-null: lets the user add, edit, reorder, remove, and probe custom direct URLs for that
 *   server, plus reconnect or reset to automatic.
 */
@Composable
internal fun PlexServerAddressesScreen(app: AppSession, route: Route, serverId: String?) {
    val storeKey = if (serverId != null) "settings.plexAddresses.$serverId" else "settings.plexAddresses"
    val store = retainedStore(app, route, storeKey, { app.settings.plexServerAddresses(serverId) }, PlexServerAddressesPage::release) ?: return
    val state by store.state.collectAsState()
    val toasts = remember { SettingsToasts() }
    LaunchedEffect(store) { store.messages.collect(toasts::show) }

    if (serverId == null) {
        PlexServerAddressListContent(app, store, state, toasts)
    } else {
        PlexServerAddressEditorContent(app, store, state, toasts)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PlexServerAddressListContent(
    app: AppSession,
    store: PlexServerAddressesPage,
    state: PlexServerAddressesUiState,
    toasts: SettingsToasts,
) {
    val list = rememberLazyListState()
    val memory = rememberFocusMemory()
    SettingsPageFrame(T.settings.plexServerAddresses, app, hub = false, toasts = toasts, scrolled = { list.canScrollBackward }) {
        SettingsList(state = list) {
            item(key = "intro") { SettingsNote(T.settings.plexServerAddressesSubtitle) }
            if (state.servers.isEmpty()) {
                if (!state.loading) {
                    item(key = "empty") { SettingsNote(T.settings.plexServerAddressesEmpty) }
                }
            } else {
                settingsGroup(
                    "servers",
                    T.settings.networkSection,
                    state.servers.map { ep ->
                        SettingsItem("server.${ep.serverId}") { shape ->
                            val subtitle = "${plexServerModeSummary(ep)}\n${plexServerActiveLine(ep)}"
                            GroupRow(
                                title = ep.name,
                                onClick = { app.navigator.navigate(Route.SettingsPage(SettingsPageId.PLEX_SERVER_ADDRESSES, ep.serverId)) },
                                modifier = Modifier
                                    .rememberFocus(memory, "server.${ep.serverId}")
                                    .layoutProbe("settings.plexAddresses.server.${ep.serverId}"),
                                shape = shape,
                                subtitle = subtitle,
                                icon = SettingIcon.DNS.vector,
                                trailing = { Chevron() },
                            )
                        }
                    },
                )

                // Global Connection Mode (applies across all servers that have custom addresses)
                val modeItems = listOf(
                    SettingsItem("mode.prefer") { shape ->
                        ModeRadioRow(
                            id = "mode.prefer",
                            title = T.settings.plexServerModePreferCustom,
                            subtitle = T.settings.plexServerModePreferCustomDescription,
                            icon = SettingIcon.DNS.vector,
                            selected = state.globalMode == PlexCustomAddressMode.PREFER_CUSTOM,
                            shape = shape,
                            memory = memory,
                            onSelect = { store.setGlobalMode(PlexCustomAddressMode.PREFER_CUSTOM) },
                        )
                    },
                    SettingsItem("mode.only") { shape ->
                        ModeRadioRow(
                            id = "mode.only",
                            title = T.settings.plexServerModeCustomOnly,
                            subtitle = T.settings.plexServerModeCustomOnlyDescription,
                            icon = SettingIcon.LOCK.vector,
                            selected = state.globalMode == PlexCustomAddressMode.CUSTOM_ONLY,
                            shape = shape,
                            memory = memory,
                            onSelect = { store.setGlobalMode(PlexCustomAddressMode.CUSTOM_ONLY) },
                        )
                    },
                    SettingsItem("mode.auto") { shape ->
                        ModeRadioRow(
                            id = "mode.auto",
                            title = T.settings.plexServerModeAutomatic,
                            subtitle = T.settings.plexServerModeAutomaticDescription,
                            icon = SettingIcon.WIFI.vector,
                            selected = state.globalMode == PlexCustomAddressMode.AUTOMATIC,
                            shape = shape,
                            memory = memory,
                            onSelect = { store.setGlobalMode(PlexCustomAddressMode.AUTOMATIC) },
                        )
                    },
                )
                settingsGroup("mode", T.settings.plexServerModeSection, modeItems)

                settingsGroup(
                    "actions",
                    null,
                    listOf(
                        SettingsItem("reconnect_all") { shape ->
                            GroupRow(
                                title = T.settings.reconnectServers,
                                onClick = { if (!state.reconnecting) store.reconnect() },
                                modifier = Modifier
                                    .rememberFocus(memory, "reconnect_all")
                                    .layoutProbe("settings.plexAddresses.reconnectAll"),
                                shape = shape,
                                subtitle = if (state.reconnecting) T.settings.reconnectingServers else T.settings.reconnectServersDescription,
                                icon = SettingIcon.SYNC.vector,
                                trailing = if (state.reconnecting) {
                                    { LoadingIndicator(Modifier.size(20.dp), color = LocalContentColor.current) }
                                } else {
                                    null
                                },
                            )
                        },
                    ),
                )
            }
        }
    }
    RestoreFocus(
        memory,
        ready = state.servers.isNotEmpty() || !state.loading,
        fallback = state.servers.firstOrNull()?.let { "server.${it.serverId}" },
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PlexServerAddressEditorContent(
    app: AppSession,
    store: PlexServerAddressesPage,
    state: PlexServerAddressesUiState,
    toasts: SettingsToasts,
) {
    val list = rememberLazyListState()
    val memory = rememberFocusMemory()
    val addFocus = remember { FocusRequester() }
    val reconnectFocus = remember { FocusRequester() }
    var adding by remember { mutableStateOf(false) }
    var editingUrl by remember { mutableStateOf<String?>(null) }

    val server = state.server
    val title = server?.name ?: T.settings.plexServerAddresses
    val urls = state.urls
    val hasUrls = urls.isNotEmpty()

    // Dismiss edit dialog cleanly if the underlying URL disappeared.
    LaunchedEffect(urls, editingUrl) {
        val current = editingUrl
        if (current != null && urls.none { PlexCustomAddresses.sameUrl(it, current) }) {
            editingUrl = null
        }
    }

    // Scroll a newly produced test banner into view (never on re-entry when a prior banner is already in state).
    var lastSeenBanner by remember { mutableStateOf(state.testBanner) }
    LaunchedEffect(state.testBanner) {
        val current = state.testBanner
        if (current != null && current != lastSeenBanner) {
            withFrameNanos { }
            val lastIndex = list.layoutInfo.totalItemsCount - 1
            if (lastIndex >= 0) list.animateScrollToItem(lastIndex)
        }
        lastSeenBanner = current
    }
    val currentUrls by rememberUpdatedState(urls)
    var pendingDeletedUrl by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(pendingDeletedUrl, editingUrl) {
        val deleted = pendingDeletedUrl ?: return@LaunchedEffect
        if (editingUrl != null) return@LaunchedEffect
        pendingDeletedUrl = null
        withFrameNanos { }
        val targetKey = currentUrls.firstOrNull { !PlexCustomAddresses.sameUrl(it, deleted) }?.let { "addr.$it" }
        if (targetKey == null || !memory.focus(targetKey)) {
            addFocus.requestFocus()
        }
    }

    SettingsPageFrame(title, app, hub = false, toasts = toasts, scrolled = { list.canScrollBackward }) {
        SettingsList(state = list) {
            if (server == null) {
                if (!state.loading) {
                    item(key = "missing") { SettingsNote(T.settings.plexServerAddressesEmpty) }
                }
                return@SettingsList
            }

            item(key = "status") {
                ServerStatusBanner(server)
            }

            // Group 1: Custom Addresses (add / edit / reorder / remove)
            val addressItems = buildList {
                urls.forEachIndexed { index, url ->
                    add(
                        SettingsItem("addr.$url") { shape ->
                            AddressEntryRow(
                                url = url,
                                index = index,
                                count = urls.size,
                                shape = shape,
                                memory = memory,
                                isActiveUrl = server.online && PlexCustomAddresses.sameUrl(server.activeUrl, url),
                                probeResult = state.probeResults[url],
                                onEdit = { editingUrl = url },
                                onMoveUp = { store.moveAddress(index, index - 1) },
                                onMoveDown = { store.moveAddress(index, index + 1) },
                                onRemove = {
                                    // Hand focus off cleanly before the row unmounts so TV focus never escapes to sidebar.
                                    addFocus.requestFocus()
                                    store.removeAddress(index)
                                },
                            )
                        },
                    )
                }
                add(
                    SettingsItem("add_address") { shape ->
                        GroupRow(
                            title = T.settings.plexServerAddressAdd,
                            onClick = { adding = true },
                            modifier = Modifier
                                .focusRequester(addFocus)
                                .rememberFocus(memory, "add_address")
                                .layoutProbe("settings.plexAddresses.add"),
                            shape = shape,
                            subtitle = if (urls.isEmpty()) T.settings.plexServerAddressNone else null,
                            icon = SettingIcon.ADD.vector,
                        )
                    },
                )
            }
            settingsGroup("addresses", T.settings.plexServerAddressSection, addressItems)

            if (hasUrls && state.globalMode == PlexCustomAddressMode.AUTOMATIC) {
                item(key = "auto_mode_notice") {
                    SettingsNote(T.settings.plexServerAutomaticModeNotice)
                }
            }

            // Group 2: Test, Reconnect, and Reset actions
            val actionItems = buildList {
                add(
                    SettingsItem("action.test") { shape ->
                        GroupRow(
                            title = if (state.testing) T.settings.plexServerTestingAddresses else T.settings.plexServerTestAddresses,
                            onClick = { if (hasUrls && !state.testing) store.testAddresses() },
                            modifier = Modifier
                                .rememberFocus(memory, "action.test")
                                .layoutProbe("settings.plexAddresses.test"),
                            shape = shape,
                            subtitle = if (hasUrls) T.settings.plexServerTestAddressesDescription else T.settings.plexServerModeNeedsAddress,
                            icon = SettingIcon.CHECK_CIRCLE.vector,
                            enabled = hasUrls,
                            trailing = if (state.testing) {
                                { LoadingIndicator(Modifier.size(20.dp), color = LocalContentColor.current) }
                            } else {
                                null
                            },
                        )
                    },
                )
                add(
                    SettingsItem("action.reconnect") { shape ->
                        GroupRow(
                            title = if (state.reconnecting) T.settings.reconnectingServers else T.settings.plexServerReconnectOne(server.name),
                            onClick = { if (!state.reconnecting) store.reconnect() },
                            modifier = Modifier
                                .focusRequester(reconnectFocus)
                                .rememberFocus(memory, "action.reconnect")
                                .layoutProbe("settings.plexAddresses.reconnect"),
                            shape = shape,
                            subtitle = T.settings.plexServerReconnectOneDescription,
                            icon = SettingIcon.SYNC.vector,
                            trailing = if (state.reconnecting) {
                                { LoadingIndicator(Modifier.size(20.dp), color = LocalContentColor.current) }
                            } else {
                                null
                            },
                        )
                    },
                )
                if (state.canResetToAutomatic) {
                    add(
                        SettingsItem("action.reset_auto") { shape ->
                            GroupRow(
                                title = T.settings.plexServerResetAutomatic,
                                onClick = {
                                    reconnectFocus.requestFocus()
                                    store.resetToAutomatic()
                                },
                                modifier = Modifier
                                    .rememberFocus(memory, "action.reset_auto")
                                    .layoutProbe("settings.plexAddresses.resetAuto"),
                                shape = shape,
                                subtitle = T.settings.plexServerResetAutomaticDescription,
                                icon = SettingIcon.RESTORE.vector,
                            )
                        },
                    )
                }
            }
            settingsGroup("actions", T.settings.plexServerActionsSection, actionItems)

            state.testBanner?.let { banner ->
                item(key = "test_banner") {
                    TestOutcomeBanner(banner)
                }
            }
        }
    }

    RestoreFocus(
        memory,
        ready = server != null,
        fallback = urls.firstOrNull()?.let { "addr.$it" } ?: "add_address",
    )

    if (adding) {
        AddressInputDialog(
            title = T.settings.plexServerAddressAdd,
            initialValue = "",
            probe = "settings.plexAddresses.addDialog",
            onValidate = store::checkAddressInput,
            onSubmit = store::addAddress,
            onDismiss = { adding = false },
        )
    }

    val editTarget = editingUrl
    val editIdx = editTarget?.let { target -> urls.indexOfFirst { PlexCustomAddresses.sameUrl(it, target) } } ?: -1
    if (editTarget != null && editIdx >= 0) {
        AddressInputDialog(
            title = T.settings.plexServerAddressEdit,
            initialValue = urls[editIdx],
            probe = "settings.plexAddresses.editDialog",
            onValidate = store::checkAddressInput,
            onSubmit = { store.editAddress(editIdx, it) },
            onDelete = {
                pendingDeletedUrl = urls.getOrNull(editIdx)
                store.removeAddress(editIdx)
                editingUrl = null
            },
            onDismiss = { editingUrl = null },
        )
    }
}

@Composable
private fun ServerStatusBanner(server: ServerEndpointSummary) {
    val accent = when {
        !server.online -> PlezyColors.Error
        server.isCustom -> PlezyColors.Primary
        else -> PlezyColors.TextMuted
    }
    val icon = when {
        !server.online -> SettingIcon.SYNC_PROBLEM.vector
        server.isCustom -> SettingIcon.CHECK_CIRCLE.vector
        else -> SettingIcon.DNS.vector
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(BannerShape)
            .background(PlezyColors.SurfaceHigh)
            .border(1.dp, accent.copy(alpha = 0.35f), BannerShape)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp), tint = accent)
        RowText(
            title = plexServerActiveLine(server),
            subtitle = plexServerModeSummary(server),
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun AddressEntryRow(
    url: String,
    index: Int,
    count: Int,
    shape: Shape,
    memory: FocusMemory,
    isActiveUrl: Boolean,
    probeResult: PlexAddressProbeResult?,
    onEdit: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
) {
    val tv = LocalPlezyDimens.current.focusGrows
    val subtitleParts = buildList {
        if (isActiveUrl) add(T.settings.plexServerAddressActive)
        if (probeResult != null) {
            when (probeResult.status) {
                PlexAddressProbeStatus.REACHABLE ->
                    add(T.settings.plexServerProbeConnected((probeResult.latencyMs ?: 0L).toString()))
                PlexAddressProbeStatus.WRONG_SERVER ->
                    add(T.settings.plexServerProbeWrongServer)
                PlexAddressProbeStatus.UNREACHABLE ->
                    add(T.settings.plexServerProbeUnreachable(probeResult.error ?: T.common.unknown))
            }
        }
    }
    val subtitle = subtitleParts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    val iconTint = when {
        probeResult?.status == PlexAddressProbeStatus.REACHABLE -> PlezyColors.Primary
        probeResult?.status == PlexAddressProbeStatus.UNREACHABLE -> PlezyColors.Error
        probeResult?.status == PlexAddressProbeStatus.WRONG_SERVER -> warningTint()
        isActiveUrl -> PlezyColors.Primary
        else -> PlezyColors.MutedContent
    }
    val upFocus = remember { FocusRequester() }
    val downFocus = remember { FocusRequester() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        PlezySurface(
            onClick = onEdit,
            modifier = Modifier
                .rememberFocus(memory, "addr.$url")
                .weight(1f)
                .heightIn(min = if (tv) 48.dp else 56.dp)
                .layoutProbe("settings.plexAddresses.entry.$index"),
            shape = shape,
            grows = false,
            contentAlignment = Alignment.CenterStart,
        ) {
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = if (tv) 8.dp else 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                val contentColor = LocalContentColor.current
                val effectiveIconTint = if (contentColor != PlezyColors.Text) contentColor else iconTint
                Icon(SettingIcon.DNS.vector, contentDescription = null, Modifier.size(22.dp), tint = effectiveIconTint)
                RowText(url, subtitle, Modifier.weight(1f))
            }
        }
        if (count > 1) {
            PlezyIconButton(
                icon = PlezyIcons.ArrowUpward,
                contentDescription = T.libraries.moveUp,
                onClick = {
                    if (index == 1) downFocus.requestFocus()
                    onMoveUp()
                },
                modifier = Modifier.focusRequester(upFocus).layoutProbe("settings.plexAddresses.entry.$index.up"),
                enabled = index > 0,
                style = IconButtonStyle.PLAIN,
            )
            PlezyIconButton(
                icon = PlezyIcons.ArrowDownward,
                contentDescription = T.libraries.moveDown,
                onClick = {
                    if (index == count - 2) upFocus.requestFocus()
                    onMoveDown()
                },
                modifier = Modifier.focusRequester(downFocus).layoutProbe("settings.plexAddresses.entry.$index.down"),
                enabled = index < count - 1,
                style = IconButtonStyle.PLAIN,
            )
        }
        PlezyIconButton(
            icon = SettingSymbols.Delete,
            contentDescription = T.common.delete,
            onClick = onRemove,
            modifier = Modifier.layoutProbe("settings.plexAddresses.entry.$index.delete"),
            style = IconButtonStyle.PLAIN,
        )
    }
}

@Composable
private fun ModeRadioRow(
    id: String,
    title: String,
    subtitle: String,
    icon: ImageVector,
    selected: Boolean,
    shape: Shape,
    memory: FocusMemory,
    onSelect: () -> Unit,
) {
    val tv = LocalPlezyDimens.current.focusGrows
    PlezySurface(
        onClick = onSelect,
        modifier = Modifier
            .rememberFocus(memory, id)
            .fillMaxWidth()
            .heightIn(min = if (tv) 48.dp else 56.dp)
            .layoutProbe("settings.plexAddresses.$id"),
        shape = shape,
        color = if (selected) PlezyColors.AccentRest else PlezyColors.SurfaceHigh,
        role = Role.RadioButton,
        selected = selected,
        grows = false,
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = if (tv) 8.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(
                icon,
                contentDescription = null,
                Modifier.size(22.dp),
                tint = if (selected) LocalContentColor.current else PlezyColors.MutedContent,
            )
            RowText(title, subtitle, Modifier.weight(1f))
            if (selected) {
                Icon(PlezyIcons.Check, contentDescription = null, Modifier.size(22.dp))
            }
        }
    }
}

@Composable
private fun TestOutcomeBanner(banner: PlexTestBanner) {
    val (accent, icon) = when (banner.kind) {
        PlexTestBannerKind.SUCCESS -> PlezyColors.Primary to SettingIcon.CHECK_CIRCLE.vector
        PlexTestBannerKind.WARNING -> warningTint() to SettingsIcons.Warning
        PlexTestBannerKind.FAILURE -> PlezyColors.Error to SettingIcon.SYNC_PROBLEM.vector
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .clip(BannerShape)
            .background(accent.copy(alpha = 0.14f))
            .border(1.dp, accent.copy(alpha = 0.45f), BannerShape)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .layoutProbe("settings.plexAddresses.testBanner", reportsFocus = false),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp), tint = accent)
        Text(
            text = banner.message,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = PlezyColors.Text,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun AddressInputDialog(
    title: String,
    initialValue: String,
    probe: String,
    onValidate: (String) -> String?,
    onSubmit: (String) -> String?,
    onDelete: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val text = remember(initialValue) { TextFieldState(initialValue) }
    var error by remember { mutableStateOf<String?>(null) }
    OnTextChange(text) { error = onValidate(it) }
    TextFieldDialog(
        title = title,
        state = text,
        onSubmit = { value ->
            error = onSubmit(value)
            if (error == null) onDismiss()
        },
        onCancel = onDismiss,
        probe = probe,
        label = T.common.url,
        hint = T.settings.plexServerAddressHint,
        error = error,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
        message = T.settings.plexServerAddressHelper,
        leading = onDelete?.let { deleteAction ->
            {
                PlezyButton(
                    T.common.delete,
                    deleteAction,
                    Modifier.layoutProbe("$probe.delete"),
                    style = ButtonStyle.TEXT,
                )
            }
        },
    )
}
