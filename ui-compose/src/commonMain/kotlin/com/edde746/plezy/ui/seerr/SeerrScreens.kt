package com.edde746.plezy.ui.seerr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.edde746.plezy.app.AppSession
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.presentation.seerr.SeerrConnectStep
import com.edde746.plezy.presentation.seerr.SeerrCredentialForm
import com.edde746.plezy.presentation.seerr.SeerrConnectUiState
import com.edde746.plezy.presentation.seerr.SeerrCredentialKind
import com.edde746.plezy.ui.components.ButtonStyle
import com.edde746.plezy.ui.components.ConfirmDialog
import com.edde746.plezy.ui.components.GroupRow
import com.edde746.plezy.ui.components.InlineError
import com.edde746.plezy.ui.components.PlezyButton
import com.edde746.plezy.ui.components.RowGroup
import com.edde746.plezy.ui.components.ScreenHeader
import com.edde746.plezy.ui.components.contentColumn
import dev.edde746.focus.FocusInto
import com.edde746.plezy.ui.onboarding.AccountField
import com.edde746.plezy.ui.probe.layoutProbe
import androidx.compose.foundation.layout.widthIn
import com.edde746.plezy.ui.settings.SettingsItem
import com.edde746.plezy.ui.settings.SettingsList
import com.edde746.plezy.ui.settings.SettingsPageFrame
import com.edde746.plezy.ui.settings.SettingsSplit
import com.edde746.plezy.ui.settings.SettingsToasts
import com.edde746.plezy.ui.settings.settingsGroup
import com.edde746.plezy.ui.theme.LocalAppearance
import com.edde746.plezy.ui.theme.LocalPlezyDimens
import com.edde746.plezy.ui.theme.PlezyColors

/** What the Seerr connect screen asks of its store. */
class SeerrConnectIntents(
    val setUrl: (String) -> Unit,
    val probe: () -> Unit,
    val changeServer: () -> Unit,
    val chooseForm: (SeerrCredentialKind) -> Unit,
    val signInWithPlex: () -> Unit,
    val setIdentifier: (String) -> Unit,
    val setPassword: (String) -> Unit,
    val signIn: () -> Unit,
    val startQuickConnect: () -> Unit,
    val cancelQuickConnect: () -> Unit,
)

/** Connecting the profile's Seerr account ([SeerrConnectContent]); the screen closes once connected. */
@Composable
fun SeerrConnectScreen(app: AppSession, modifier: Modifier = Modifier) {
    val store = remember(app) { app.seerrConnect(Route.SeerrConnect) } ?: return
    val state by store.state.collectAsState()
    LaunchedEffect(state.done) { if (state.done) app.navigator.back() }
    val intents = remember(store) {
        SeerrConnectIntents(
            setUrl = store::setUrl,
            probe = store::probe,
            changeServer = store::changeServer,
            chooseForm = store::chooseForm,
            signInWithPlex = store::signInWithPlex,
            setIdentifier = store::setIdentifier,
            setPassword = store::setPassword,
            signIn = store::signIn,
            startQuickConnect = store::startQuickConnect,
            cancelQuickConnect = store::cancelQuickConnect,
        )
    }
    SettingsSplit(app, Route.SeerrConnect) { SeerrConnectContent(state, intents, onBack = { app.navigator.back() }, modifier) }
}

/**
 * The instance's address and Continue, then signing in by a method the instance offers (Plex, a Jellyfin or Emby
 * account, Jellyfin Quick Connect, a local account), or the Quick Connect code while it waits: one step at a time in a
 * centred column (400 dp, 600 on TV) under the screen's heading, as the app's sign-in. The error shows under the step.
 * Harness names: `seerr.connect.*`.
 */
@Composable
fun SeerrConnectContent(state: SeerrConnectUiState, intents: SeerrConnectIntents, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val tv = LocalAppearance.current.tv
    val first = remember { FocusRequester() }
    Column(modifier.fillMaxSize().layoutProbe("seerr.connect", reportsFocus = false)) {
        val scroll = rememberScrollState()
        ScreenHeader(state.title, onBack = if (tv) null else onBack, scrolled = { scroll.canScrollBackward })
        Column(
            Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = LocalPlezyDimens.current.screenPadding, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Column(Modifier.widthIn(max = if (tv) 600.dp else 400.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (val step = state.step) {
                is SeerrConnectStep.Url -> {
                    AccountField(
                        step.url,
                        intents.setUrl,
                        step.label,
                        "seerr.connect.url",
                        Modifier.focusRequester(first),
                        placeholder = step.hint,
                        enabled = !state.busy,
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Done,
                        onSubmit = intents.probe,
                    )
                    Text(step.helper, style = MaterialTheme.typography.bodySmall, color = PlezyColors.TextMuted)
                    BusyButton(step.continueLabel, intents.probe, state.busy, "seerr.connect.continue")
                }
                is SeerrConnectStep.SignIn -> SignIn(step, intents, state.busy, first)
                is SeerrConnectStep.QuickConnect -> {
                    Text(step.code, style = MaterialTheme.typography.displaySmall, modifier = Modifier.layoutProbe("seerr.connect.code"))
                    PlezyButton(step.cancelLabel, intents.cancelQuickConnect, Modifier.focusRequester(first).layoutProbe("seerr.connect.cancel"))
                }
            }
            state.error?.let { InlineError(it, Modifier.layoutProbe("seerr.connect.error")) }
          }
        }
    }
    FocusInto(first, state.step::class)
}

@Composable
private fun SignIn(step: SeerrConnectStep.SignIn, intents: SeerrConnectIntents, busy: Boolean, first: FocusRequester) {
    RowGroup {
        GroupRow(step.instanceLabel, onClick = null, subtitle = step.baseUrl, trailing = {
            PlezyButton(step.changeLabel, intents.changeServer, Modifier.layoutProbe("seerr.connect.change"), style = ButtonStyle.TEXT, enabled = !busy)
        })
    }
    step.plexLabel?.let {
        BusyButton(it, intents.signInWithPlex, busy, "seerr.connect.plex", Modifier.focusRequester(first))
    }
    // The form whose identifier took the focus last, or that was there as the step opened.
    val shownKind = remember { mutableStateOf(step.form?.kind) }
    step.form?.let { Form(it, intents, busy, if (step.plexLabel == null) first else null, shownKind) }
    step.methods.forEachIndexed { index, method ->
        // Keyed: the button of the method just opened must not hand its focus to the next one.
        key(method.kind) {
            PlezyButton(
                method.label,
                { intents.chooseForm(method.kind) },
                Modifier.fillMaxWidth()
                    .then(if (index == 0 && step.plexLabel == null && step.form == null) Modifier.focusRequester(first) else Modifier)
                    .layoutProbe("seerr.connect.method.${method.kind.name.lowercase()}"),
                enabled = !busy,
            )
        }
    }
    step.noMethodsMessage?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = PlezyColors.Error) }
}

/**
 * The open credential form; one opened later than the step ([shownKind]) starts with empty fields, its identifier
 * focused, as the store empties them.
 * While [busy] the fields can't be edited or submitted.
 */
@Composable
private fun Form(form: SeerrCredentialForm, intents: SeerrConnectIntents, busy: Boolean, first: FocusRequester?, shownKind: MutableState<SeerrCredentialKind?>) {
    val identifier = remember { FocusRequester() }
    LaunchedEffect(form.kind) {
        if (form.kind == shownKind.value) return@LaunchedEffect
        shownKind.value = form.kind
        identifier.requestFocus()
    }
    // Keyed by the form: the fields keep their own text, which another form must not inherit.
    key(form.kind) {
        AccountField(
            form.identifier,
            intents.setIdentifier,
            form.identifierLabel,
            "seerr.connect.identifier",
            Modifier.focusRequester(identifier).then(if (first != null) Modifier.focusRequester(first) else Modifier),
            error = form.identifierError,
            enabled = !busy,
            keyboardType = if (form.identifierIsEmail) KeyboardType.Email else KeyboardType.Text,
        )
        AccountField(
            form.password,
            intents.setPassword,
            form.passwordLabel,
            "seerr.connect.password",
            error = form.passwordError,
            enabled = !busy,
            keyboardType = KeyboardType.Password,
            imeAction = ImeAction.Done,
            secure = true,
            onSubmit = intents.signIn,
        )
    }
    BusyButton(form.signInLabel, intents.signIn, busy, "seerr.connect.signIn")
    form.quickConnectLabel?.let {
        PlezyButton(it, intents.startQuickConnect, Modifier.fillMaxWidth().layoutProbe("seerr.connect.quickConnect"), enabled = !busy)
    }
}

/** The step's main button, a spinner beside it while [busy]. It stays enabled, so a remote's focus stays on it; the store ignores a second press. */
@Composable
private fun BusyButton(label: String, onClick: () -> Unit, busy: Boolean, probe: String, modifier: Modifier = Modifier) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PlezyButton(label, onClick, modifier.weight(1f).layoutProbe(probe), style = ButtonStyle.PRIMARY)
        if (busy) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
    }
}

/**
 * The profile's Seerr account: who is signed in and how, the instance, and Disconnect (asked first). The screen closes
 * once there is no account. Harness names: `seerr.settings.*`.
 */
@Composable
fun SeerrSettingsScreen(app: AppSession, modifier: Modifier = Modifier) {
    val store = remember(app) { app.seerrSettings(Route.SeerrSettings) } ?: return
    val state by store.state.collectAsState()
    LaunchedEffect(state.closed) { if (state.closed) app.navigator.back() }
    val first = remember { FocusRequester() }
    val list = rememberLazyListState()
    SettingsSplit(app, Route.SeerrSettings) {
        SettingsPageFrame(state.title, app, hub = false, toasts = remember { SettingsToasts() }, modifier = modifier.layoutProbe("seerr.settings", reportsFocus = false), scrolled = { list.canScrollBackward }) {
            SettingsList(state = list) {
                settingsGroup(
                    "account",
                    null,
                    listOf(
                        SettingsItem("connectedAs") { shape -> GroupRow(state.connectedAs, onClick = null, shape = shape, subtitle = state.method) },
                        SettingsItem("instance") { shape -> GroupRow(state.instanceLabel, onClick = null, shape = shape, subtitle = state.baseUrl) },
                    ),
                )
                settingsGroup(
                    "disconnect",
                    null,
                    listOf(
                        SettingsItem("disconnect") { shape ->
                            GroupRow(
                                state.disconnectLabel,
                                onClick = store::requestDisconnect,
                                modifier = Modifier.focusRequester(first).layoutProbe("seerr.settings.disconnect"),
                                shape = shape,
                                destructive = true,
                            )
                        },
                    ),
                )
            }
        }
    }
    state.confirm?.let { confirm ->
        ConfirmDialog(
            confirm.title,
            confirm.message,
            confirm.confirmLabel,
            onConfirm = store::confirmDisconnect,
            onCancel = store::cancelDisconnect,
            probe = "seerr.settings",
            cancelLabel = confirm.cancelLabel,
        )
    }
    FocusInto(first, Unit)
}
