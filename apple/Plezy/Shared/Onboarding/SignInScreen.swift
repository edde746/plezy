import SwiftUI
import PlezyKit

/// The first sign-in (`SignInStore`), an account page under Plezy's logo and name, centred on the logo's orange glow:
/// Sign in with Plex in glass with Show QR Code under it as a text button (none on a TV, where Plex is the QR code:
/// Apple TV has no browser), then "or connect to" between rules over Jellyfin and Emby; Plex's PIN sign-in
/// (`PlexPinPanel`) in their place once started, and the store's notice (why this device was signed out) under them.
struct SignInScreen: View {
    @State private var model: SignInModel?
    @FocusState private var plexFocused: Bool
    /// The welcome entrance has run: once per screen, not again on coming back from a server's form.
    @State private var entered = false

    init(app: AppModel, route: any Route) {
        _model = State(initialValue: SignInModel(app: app, route: route))
    }

    var body: some View {
        if let model {
            let auth = T.shared.auth
            let plex = model.plex.state
            let tv = model.store.tv
            AccountPage(title: "Plezy", centered: true, tint: Palette.brand, entered: entered) {
                PlezyLogo(size: 96, drawn: entered)
            } content: {
                if plex.phase == .idle {
                    // Wider apart on a TV, where focus lifts a button towards its neighbours.
                    let gap: CGFloat = tv ? 24 : 12
                    // Its ids are the actions it starts (the UI tests reach the QR code through `signin.qr`).
                    ActionButton(
                        title: auth.signInWithPlex, id: tv ? "signin.qr" : "signin.plex", enabled: plex.ready,
                        icon: BackendMark(backend: .plex, size: 20)
                    ) { tv ? model.store.plex.startQr() : model.store.plex.startBrowser() }
                    .focused($plexFocused)
                    // In its own container: on tvOS a lone glass button ignores the entrance's fade.
                    .glassGroup(spacing: 0)
                    .padding(.top, 8)
                    // Plex's other way in, under it so it reads as Plex's and not a fourth server.
                    if !tv {
                        ActionButton(
                            title: auth.showQRCode, id: "signin.qr", prominence: .plain, systemImage: "qrcode",
                            enabled: plex.ready
                        ) { model.store.plex.startQr() }
                    }
                    if let error = plex.error {
                        ErrorLine(text: error).accessibilityIdentifier("signin.error")
                    }
                    HStack(spacing: 12) {
                        Rectangle().frame(height: 1).opacity(0.4)
                        Text(auth.connectTo).font(.subheadline).fixedSize()
                        Rectangle().frame(height: 1).opacity(0.4)
                    }
                    .foregroundStyle(Palette.onSurfaceVariant)
                    .padding(.vertical, tv ? 16 : 8)
                    VStack(spacing: gap) {
                        ForEach([MediaBrowserDialect.jellyfin, .emby], id: \.self) { dialect in
                            ActionButton(
                                title: dialect.productName, id: "signin.\(dialect.id)",
                                icon: BackendMark(backend: dialect.backend, size: 20)
                            ) { model.store.connect(dialect: dialect) }
                        }
                    }
                    .glassGroup(spacing: gap)
                } else {
                    PlexPinPanel(state: plex, flow: model.store.plex, tv: tv, centered: true)
                }
                if let notice = model.notice.state {
                    Label(notice, systemImage: "info.circle")
                        .font(.callout)
                        .foregroundStyle(Palette.onSurfaceVariant)
                        .fixedSize(horizontal: false, vertical: true)
                        .announcing(notice)
                        .accessibilityIdentifier("signin.notice")
                }
            }
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("signin.screen")
            .task { await model.observe() }
            .onAppear { entered = true }
            .task(id: plex.ready) {
                // Plex is off until the sign-in service is ready, so tvOS first focused Jellyfin: move it up once on.
                #if os(tvOS)
                guard plex.ready, plex.phase == .idle else { return }
                // The button turns from its bare label to its platter in this same update: focus it once it is in.
                // shortcut: a fixed beat for the focus engine to take the new platter; a yield alone lost the race.
                try? await Task.sleep(for: .milliseconds(150))
                plexFocused = true
                #endif
            }
        }
    }
}

@MainActor
final class SignInModel {
    let store: SignInStore
    let plex: StoreObserver<PlexPinUiState>
    let notice: StoreObserver<String?>

    init?(app: AppModel, route: any Route) {
        guard let store = app.session.signIn(route: route) else { return nil }
        self.store = store
        plex = StoreObserver(store.plex.state)
        notice = StoreObserver(store.notice)
    }

    func observe() async {
        await withDiscardingTaskGroup { group in
            group.addTask { await self.plex.observe() }
            group.addTask { await self.notice.observe() }
        }
    }
}

/// Adds a Plex account from inside the app (`AddPlexAccountStore`): Plex's PIN sign-in alone, on an account page.
struct AddPlexAccountScreen: View {
    let app: AppModel
    @State private var model: StoreModel<AddPlexAccountStore, PlexPinUiState>?

    init(app: AppModel, route: any Route) {
        self.app = app
        _model = State(initialValue: StoreModel(app.session.addPlexAccount(route: route)) { $0.plex.state })
    }

    var body: some View {
        if let model {
            AccountPage(title: T.shared.addServer.addPlexTitle) {
                PlexPinPanel(state: model.state.state, flow: model.store.plex, tv: app.appearance.state.tv)
            }
            .task { await model.state.observe() }
        }
    }
}

/// Plex's PIN sign-in (`PlexPinFlow`). At rest the buttons, disabled until the sign-in service is ready: Sign in with
/// Plex (the browser) and Show QR Code; on a TV Show QR Code first (focused) and Use browser second, none on Apple TV,
/// which has no browser. Waiting on the browser: its progress line with Retry and Cancel. The QR code: how to sign in,
/// the QR code with "plex.tv/link" and the code to enter there (`CodeAndQR`), the waiting line, the last failure (an
/// expired code's alone), Retry and Cancel. Storing the account: its progress line. Elsewhere the last failure under it
/// all. Retry and Cancel are one height: both are bordered.
struct PlexPinPanel: View {
    let state: PlexPinUiState
    let flow: PlexPinFlow
    let tv: Bool
    /// Centred under a centred header (the first sign-in): the QR code, its code and the buttons.
    var centered = false

    @FocusState private var qrFocused: Bool

    var body: some View {
        let auth = T.shared.auth
        VStack(alignment: centered ? .center : .leading, spacing: 12) {
            switch state.phase {
            case .idle:
                VStack(alignment: .leading, spacing: 12) {
                    if tv {
                        qrButton(prominence: .primary)
                        #if !os(tvOS)
                        ActionButton(title: auth.useBrowser, id: "signin.plex", enabled: state.ready) { flow.startBrowser() }
                        #endif
                    } else {
                        ActionButton(
                            title: auth.signInWithPlex, id: "signin.plex", prominence: .primary, enabled: state.ready,
                            icon: BackendMark(backend: .plex, size: 18)
                        ) { flow.startBrowser() }
                        qrButton(prominence: .secondary)
                    }
                }
                .glassGroup(spacing: 12)
            case .browser:
                ProgressLine(text: auth.waitingForAuth)
                retryCancel
            case .qr:
                if !state.expired {
                    Text(T.shared.services.deviceCode.instructions)
                        .fixedSize(horizontal: false, vertical: true)
                        .padding(.bottom, 16)
                    if let url = state.qrUrl, let code = state.code {
                        CodeAndQR(
                            address: "plex.tv/link", addressId: "signin.link", code: code, codeId: "signin.code",
                            qrPayload: url, qrDescription: auth.scanQRToSignIn, qrId: "signin.qrcode"
                        )
                        ProgressLine(text: T.shared.services.deviceCode.waitingForAuthorization)
                            .accessibilityIdentifier("signin.waiting")
                    } else {
                        ProgressLine(text: nil).accessibilityIdentifier("signin.qrcode.loading")
                    }
                }
                errorLine
                retryCancel
            case .registering:
                ProgressLine(text: auth.waitingForAuth)
            }
            if state.phase != .qr { errorLine }
        }
        .multilineTextAlignment(centered ? .center : .leading)
        .frame(maxWidth: centered ? .infinity : nil)
        .task(id: state.ready) {
            #if os(tvOS)
            if state.ready, state.phase == .idle { qrFocused = true }
            #endif
        }
    }

    @ViewBuilder
    private var errorLine: some View {
        if let error = state.error {
            ErrorLine(text: error).accessibilityIdentifier("signin.error")
        }
    }

    private func qrButton(prominence: ButtonProminence) -> some View {
        ActionButton(
            title: T.shared.auth.showQRCode, id: "signin.qr", prominence: prominence, systemImage: "qrcode",
            enabled: state.ready
        ) { flow.startQr() }
        .focused($qrFocused)
    }

    private var retryCancel: some View {
        HStack(spacing: 12) {
            ActionButton(title: T.shared.common.retry, id: "signin.retry", systemImage: "arrow.clockwise", fullWidth: false) { flow.retry() }
            ActionButton(title: T.shared.common.cancel, id: "signin.cancel", systemImage: "xmark", fullWidth: false) { flow.cancel() }
        }
    }
}
