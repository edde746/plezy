import SwiftUI
import PlezyKit

/// The running app: the navigation chrome over the shared navigator's back stacks, each route drawn by `RouteView` in a
/// `RouteStack`, the chrome's destinations those the shell shows (`ShellStore`: which show, online or not; a pick goes
/// through `select`).
///
/// The destinations (`TopLevelDestination`) are the system's tabs. Each has a back stack of its own (`NavigationStacks`),
/// which its tab shows in a `NavigationStack` and keeps while another tab shows:
///
/// - iPhone: the tab bar, which names the destination: its screen shows no navigation bar (`destinationChrome`). From
///   iOS 26 Search is the round button at the bar's trailing end (`searchRole`). The bar's last tab is the running
///   profile's (its avatar and name, `profileTabLabel`), whose pick opens the profile menu rather than a screen
///   (`ProfileTabMenu`, `profileMenu`): the destinations the bar leaves to it (Settings, and Downloads while Explore
///   shows), the profiles and Log out. The one picked there shows in the profile's tab, which shows selected
///   (`profileHeld`); picked again it opens the menu again, where the shown destination picked again goes back to its
///   root, as a selected tab picked again does.
/// - iPad: the floating tab bar, Search the magnifying glass at its trailing end (`searchRole`), which opens into a
///   sidebar listing the destinations, then the libraries of Libraries
///   (the visible ones, then Hidden libraries) and at its bottom the running profile (`SidebarBarProfile`). With Always
///   Keep Sidebar Open the sidebar shows from the start and stays where it fits beside the screen (`keepsSidebarShown`).
/// - Mac: the window's sidebar (`NavigationSplitView`, `Sidebar`) with the destinations, the libraries and the running
///   profile at its bottom, whose menu holds Settings (no row of its own), which Always Keep Sidebar Open keeps shown;
///   the toolbar is compact (the window's `unifiedCompact` style) and holds navigation only.
/// - Apple TV: the system sidebar (`sidebarAdaptable`), folded to the shown page's name at its top leading corner: the
///   destinations but Libraries, Search last, then the libraries as iPad's sidebar lists them, each its own page.
///
/// A stack with no top-level destination (the sign-in, the required profile picker, a `--dev-open` start on another
/// screen) shows its screens without the chrome: the root switch between signing in and the running app. Offline, the
/// running profile's item in the chrome carries the offline mark and its menu starts with Reconnect (iPhone's profile tab,
/// the sidebars' `ProfileHeader`; Settings' profile row, which Apple TV and iPad's bar without a sidebar have alone);
/// nothing over the screens moves. The profile picker a return to the app asks for covers all of it (`pickerCover`).
/// While a server refuses the account, a line over the screens says so (`ShellNoticeLine`): on iOS across the top of
/// each tab's stack, whose screens start under it (`tabScreen`). The shell's toasts show in the band at the foot of the
/// screen on top (`ToastRelay`, `RouteStack`), clear of the tab bar, the mini-player and the cast or playback bar, and
/// over the Mac's Now Playing in its own. The menus' destinations (`AppCommands`) go through the shell too. Music: Now
/// Playing is a full-screen cover while it is the top screen; on the Mac the full-window player over the window, with the playback
/// bar and its side panel on the split view while music plays (`MacNowPlaying`). On Apple TV the remote's Play/Pause
/// that no screen takes pauses the music or plays it again (`NowPlayingCenter.remotePlayPause`).
/// Casting (`CastModel`): while this device casts, the cast bar takes the mini-player's place (on Apple TV a Casting
/// tab), its control sheet and notices show over the shell, and the receiver's pairing question over everything.
///
/// The player (`RoutePlayer` on top) shows the app's current playback (`AppModel.playback`) over the chrome: a
/// full-screen cover on iOS and tvOS (on tvOS up at once), an overlay in the Mac window. Dismissing the cover pops the
/// player's route, which ends the playback. A tab picked shows its stack as it was left; the selected tab picked again
/// pops its stack to its root (`PlezyNavigator.pick`). A sidebar (iPad, the Mac) highlights the row the screen on top
/// belongs to, wherever it was pushed from (`highlightedTab`): a movie opened from Home highlights its library, an
/// artist its music library.
struct AppShell: View {
    let app: AppModel

    @State private var music: MusicChromeModel
    /// The shell's toasts, shown in the band of the screen on top.
    @State private var toasts = ToastRelay()
    @Environment(\.displayScale) private var displayScale
    @Environment(\.appActive) private var appActive
    /// The libraries the sidebars list (iPad, the Mac); nil without a Libraries store.
    @State private var libraries: StoreModel<LibrariesScreenStore, LibrariesUiState>?
    /// The tab last picked, until the shell's state follows (`selectionBinding`).
    @State private var pickedTab: ShellTab?
    #if !os(tvOS)
    /// The split view's columns (`splitChrome`): the sidebar shown as each shell starts, a profile switch's new shell
    /// too, which the split view otherwise opened with its sidebar collapsed.
    @State private var columns = NavigationSplitViewVisibility.all
    #endif
    #if os(macOS)
    /// The Mac's music player: the playback bar and its side panel (`MacNowPlaying`).
    @State private var macPlayer: MacPlayerModel?
    /// The sidebar's width, which the playback bar keeps clear of.
    @State private var sidebarWidth: CGFloat = 200
    #endif

    #if !os(macOS)
    /// The player's cover is up.
    @State private var coverShown = false
    /// The player's cover waiting for a sheet over the shell to go (`showCover`).
    @State private var coverWait: Task<Void, Never>?
    /// The window this shell is in, once it is in one.
    @State private var scene: UIWindowScene?
    #endif
    #if os(iOS)
    /// The tabs show as iPad's sidebar (not as a tab bar).
    @State private var sidebarShown = false
    /// The picks of iPhone's profile tab, each of which opens its menu (`ProfileTabMenu`).
    @State private var profileMenuRequest = 0
    /// iPhone's profile tab's image: the running profile's avatar.
    @State private var tabAvatar = TabProfileAvatar()
    #endif
    #if os(tvOS)
    /// The Now Playing tab is the selected one.
    @State private var nowPlayingTab = false
    /// The Casting tab is the selected one.
    @State private var castingTab = false
    /// The libraries picked in the sidebar so far (`sidebarLibraryPicks`).
    @State private var libraryPicks = 0
    /// The tab view's own top safe area (`shellSafeTop`).
    @State private var shellSafeTop: CGFloat = 0
    #endif

    init(app: AppModel) {
        self.app = app
        _music = State(initialValue: MusicChromeModel(session: app.session))
        #if os(macOS)
        _macPlayer = State(initialValue: MacPlayerModel(session: app.session))
        #endif
        _libraries = State(initialValue: StoreModel(app.session.libraries()) { $0.state })
    }

    var body: some View {
        let appearance = app.appearance.state
        let shell = app.shell.state
        let layout = BackStackLayout.companion.of(backStack: app.backStack)
        let screens = layout.screens
        let playerShown = screens.last is RoutePlayer
        let nowPlaying = screens.last is RouteNowPlaying
        // The profile picker a return to the app asked for covers whatever it showed, which stays as it was under it: a
        // player stays up, paused. Over the player and Now Playing it goes in their own cover, which the shell can't
        // draw over.
        let cover = layout.cover
        #if os(macOS)
        let coverInCover = false
        #else
        let coverInCover = playerShown || nowPlaying
        #endif
        // iPhone's, iPad's and Apple TV's Now Playing is a full-screen cover, which the shell can't present over: while it
        // shows, its own hosts present the item menus (its ⋯) and the download flows' questions.
        #if os(macOS)
        let covered = false
        #else
        let covered = nowPlaying
        #endif
        // Read on every pass, so an ended playback's model goes as the playback does (`AppModel.playback`).
        let playback = app.playback
        // The tier the user's visual effects choice picks: the views below read it (`reducedEffects`), the artwork's
        // memory budget follows it (`ArtworkPipeline.use`).
        let reduced = ArtworkScreen.display(scale: displayScale, tv: appearance.tv, visualEffects: appearance.visualEffects).reduced
        // Read with the shell's identity (`SessionShell`): the pass that takes the cover away draws the new screens.
        let profileSession = app.profileSession.state
        let switching = profileSession.covered
        chrome(shell: shell, screens: screens.filter { !($0 is RouteNowPlaying) }, nowPlaying: nowPlaying, cover: coverInCover ? [] : cover)
            #if os(iOS)
            // Under the profile picker nothing takes a touch, a key or VoiceOver.
            .disabled(!cover.isEmpty)
            .accessibilityHidden(!cover.isEmpty)
            .overlay { if !coverInCover { pickerCover(cover) } }
            #endif
            #if !os(macOS)
            .onChange(of: cover.isEmpty) { _, none in if !none { Self.closePresentations(coverStays: coverInCover) } }
            #endif
            #if os(macOS)
            // Under Now Playing, which covers the window, the screens aren't the ones shown.
            .environment(\.screenOnTop, !nowPlaying)
            // Under the player the screens take no keys: Tab and the arrows stay in the player's controls rather than
            // reaching the screen hidden behind it.
            .disabled(playerShown)
            // The player's video had the keyboard: closed, the window's SwiftUI view kept it with nothing focused under
            // it, and took Escape for nothing. The window takes the keys again, so Escape goes back (`WindowBack`).
            .onChange(of: playerShown) { _, shown in
                if !shown { NSApp.keyWindow?.makeFirstResponder(nil) }
            }
            .onChange(of: playerShown || nowPlaying, initial: true) { _, covered in ArrowFocus.shared.covered = covered }
            // The Mac's Now Playing: the full-window player over the window, under the shell's menus, the shell's toasts
            // in its own band.
            .overlay { if nowPlaying { MacFullPlayer(app: app).toastBand(toasts) } }
            .task { await macPlayer?.run() }
            #endif
            // Under the player the screens aren't in use: their artwork timers (the hero's pages, the backdrops'
            // rotation) hold still, as while the app is away.
            .environment(\.appActive, appActive && !playerShown)
            #if os(iOS)
            // iPad's floating tab bar reads the shell's top safe area (`shellTop`); iPhone's shell is as it was.
            .modifier(PadShellTop())
            #elseif os(tvOS)
            .safeAreaInset(edge: .top, spacing: 0) {
                if cover.isEmpty, TopLevelDestination.companion.selectedIn(backStack: screens) != nil { ShellNoticeLine(app: app) }
            }
            // The remote's Play/Pause that no screen takes (the player and the guide take their own) pauses the music or
            // plays it again, on Now Playing too; without music it does nothing.
            .onPlayPauseCommand { AppleAppPlatform.musicNowPlaying.remotePlayPause() }
            #endif
            .environment(\.musicChrome, music)
            // Under every presentation, which the cover's start closes (`closePresentations`) but a PIN asked over it.
            .modifier(SwitchCover(session: profileSession, retry: app.session.retryRestart))
            #if !os(macOS)
            .fullScreenCover(isPresented: nowPlayingBinding(nowPlaying)) {
                NowPlayingScreen(app: app)
                    .disabled(!cover.isEmpty)
                    .environment(\.underPicker, !cover.isEmpty || switching)
                    .overlay { pickerCover(cover) }
                    .modifier(SwitchCover(session: profileSession, retry: app.session.retryRestart))
                    .pinPrompt(app.pin.state, prompter: app.session.onboarding.pin)
                    .environment(\.underPicker, false)
                    #if os(tvOS)
                    .onPlayPauseCommand { AppleAppPlatform.musicNowPlaying.remotePlayPause() }
                    #else
                    .downloadOverlays(app.session.downloads)
                    #endif
                    .mediaMenuHost(app.menu)
                    .toast(app.menu.message?.text, id: "menu.message", isError: app.menu.message?.isError == true, onShown: app.menu.menu.messageShown)
                    .environment(\.musicChrome, music)
                    .environment(\.cast, app.cast)
                    .castNotice(app.cast, shown: true)
                    .formFactorEnvironment(tv: appearance.tv)
                    .environment(\.visualEffects, appearance.visualEffects)
                    .environment(\.reducedEffects, reduced)
            }
            // The reduced tier puts the cover up and takes it down at once.
            .transaction(value: nowPlaying) { if reduced { $0.disablesAnimations = true } }
            #endif
            #if DEBUG
            .modifier(OverlaySample())
            #endif
            #if !os(tvOS)
            // The download flows' questions and a slow deletion's progress, wherever they are asked from.
            .downloadOverlays(app.session.downloads, presenting: !covered)
            #endif
            #if DEBUG && os(tvOS)
            .overlay { TopShelfProbe() }
            #endif
            #if DEBUG && os(macOS)
            .overlay { KeyboardFocusProbe() }
            #endif
            // Items' and playlists' menus, their questions and sheets.
            .mediaMenuHost(app.menu, presenting: !covered)
            .modifier(ShellPrompts(app: app))
            // A sheet route on top of the shown stack (Seerr's request) over its screens; closing it pops it. Under a
            // switch's cover it is held away unanswered (`underPicker`), as every presentation of the screens is.
            .appSheet(item: layout.sheet.map(RouteKey.init), onDismiss: {
                if let sheet = layout.sheet { _ = app.navigator.pop(route: sheet) }
            }) { key in
                RouteView(app: app, route: key.route)
            }
            .modifier(ShellNotices(app: app, toasts: toasts))
            .watchNotices(app, relay: toasts)
            .userMenuNotices(app, relay: toasts)
            // The PIN the picker or a switch asks for stays up over the picker, as the cast prompt below does.
            .environment(\.underPicker, !cover.isEmpty || switching)
            .modifier(ShellPin(app: app, elsewhere: coverInCover))
            .formFactorEnvironment(tv: appearance.tv)
            .environment(\.visualEffects, appearance.visualEffects)
            .environment(\.reducedEffects, reduced)
            .environment(\.openRoute, app.openRoute)
            .onChange(of: appearance.visualEffects, initial: true) { _, effects in ArtworkPipeline.use(visualEffects: effects) }
            .background(Palette.background)
            // Back at the first destination's root (a remote's, a controller's B, the Mac's Escape) arms the exit.
            .toast(shell.exitPrompt ? T.shared.common.pressBackAgainToExit : nil, id: "shell.exitPrompt", in: toasts) {}
            .modifier(ShellMessages(app: app, music: music, toasts: toasts, covered: covered))
            // Casting: the receiver's pairing question over everything, the sender's control sheet (from the cast bar)
            // and its notices, while no cover is up over the shell (the player's and Now Playing's show their own). A
            // switch holds the pairing question until its screens are up.
            .castReceiverPrompt(app.cast, held: switching)
            .castControls(app.cast, presenting: !covered && !playerShown && cover.isEmpty && !switching)
            .castNotice(app.cast, shown: !covered && !playerShown, in: toasts)
            .environment(\.cast, app.cast)
            // Game controllers' menu key and Back (and on the Mac the window's Escape).
            .gamepadInput(app, playerShown: playerShown && cover.isEmpty)
            #if !os(macOS)
            .environment(\.windowScene, scene)
            #endif
            .task { await app.observe() }
            // The start's work that waits for the app's first frame (`afterFirstFrame`): the shell is on screen.
            .onAppear { AfterFirstFrameKt.afterFirstFrame(graph: app.session.graph, platform: app.platform) }
            .task { for await value in app.session.notice { if let value { app.notice = value } } }
            .task { await music.observe() }
            .task { await libraries?.state.observe() }
            .onChange(of: shell.selected) { pickedTab = nil }
            .modifier(LibrarySelectionWatch(libraries: libraries) { pickedTab = nil })
            .onChange(of: highlightedTab(shell, screens: screens)) { pickedTab = nil }
            #if !os(tvOS)
            // The menus' destinations (`AppCommands`), but while the player, the profile picker or a switch's cover is
            // up. The Mac's View menu lists the sidebar's rows, Search aside (its own item, ⌘F, focuses the field): no
            // Libraries, whose libraries are the sidebar's rows, and no Settings, the app menu's.
            .focusedSceneValue(\.destinationPicker, playerShown || !cover.isEmpty || switching ? nil : DestinationPicker(
                session: app.session, destinations: menuDestinations(shell), language: InterfaceLocale.shared.tag.value as String,
                tv: appearance.tv
            ))
            #endif
            #if os(iOS)
            // The Playback menu's player while its cover is up.
            .playbackCommands(playerShown && coverShown && cover.isEmpty ? playback : nil)
            #endif
            #if os(macOS)
            .overlay {
                if playerShown, let playback {
                    playerContent(playback, covered: switching)
                }
            }
            #else
            .fullScreenCover(isPresented: playerBinding) {
                ZStack {
                    Palette.background.ignoresSafeArea()
                        .pinPrompt(app.pin.state, prompter: app.session.onboarding.pin)
                        .formFactorEnvironment(tv: appearance.tv)
                        .environment(\.visualEffects, appearance.visualEffects)
                        .environment(\.reducedEffects, reduced)
                    ZStack {
                        if let playback { playerContent(playback, covered: !cover.isEmpty || switching) }
                        pickerCover(cover)
                            .formFactorEnvironment(tv: appearance.tv)
                            .environment(\.visualEffects, appearance.visualEffects)
                            .environment(\.reducedEffects, reduced)
                    }
                    .modifier(SwitchCover(session: profileSession, retry: app.session.retryRestart))
                }
                // Nothing of the player goes in iOS 27.1's vertical bar, whose column would otherwise take one side's
                // safe area (the iPhone Duo's screens) and push the controls off the screen's centre.
                .verticalBarDisabled()
            }
            .background { SceneReader(scene: $scene).accessibilityHidden(true) }
            .onChange(of: playerShown, initial: true) { _, shown in
                #if os(iOS)
                // Here, not in the player's screen, which a playback replacing another makes anew.
                PlayerOrientation.playerShown(shown)
                #endif
                coverWait?.cancel()
                if shown, sheetUp {
                    coverWait = Task { await showCoverAfterSheets() }
                } else if shown {
                    showCover()
                } else {
                    coverShown = false
                }
            }
            #endif
    }

    private func playerContent(_ playback: PlayerModel, covered: Bool) -> some View {
        PlayerScreen(playback: playback).id(ObjectIdentifier(playback))
            .disabled(covered)
            #if !os(tvOS)
            .castPlayerPicker(app.cast)
            #endif
            .environment(\.underPicker, covered)
            .castNotice(app.cast, shown: true)
            .environment(\.cast, app.cast)
            #if os(macOS)
            .environment(\.playerPresence, PlayerPresence(observed: { [app] in app.playerShown }, now: { [app] in app.playerShownNow }))
            #endif
    }

    #if !os(macOS)
    /// The profile picker a return to the app asked for (`BackStackLayout.cover`) and the screens opened from it, in a
    /// stack of their own. No Back leaves the picker: in the player's and Now Playing's cover the remote's would close
    /// that.
    @ViewBuilder
    private func pickerCover(_ cover: [any Route]) -> some View {
        if !cover.isEmpty {
            RouteStack(app: app, stack: cover, toasts: nil)
                .background(Palette.background.ignoresSafeArea())
                #if os(tvOS)
                .onExitCommand(perform: cover.count == 1 ? {} : nil)
                .onKeyPress(.escape) { cover.count == 1 ? .handled : .ignored }
                #endif
                .environment(\.underPicker, false)
        }
    }
    #endif

    @ViewBuilder
    private func chrome(shell: ShellUiState, screens: [any Route], nowPlaying: Bool, cover: [any Route]) -> some View {
        #if os(tvOS)
        // In the shell's place, as at the start: focus can't reach the sidebar, and Back at the picker leaves the app.
        let gate = !cover.isEmpty ? cover : TopLevelDestination.companion.selectedIn(backStack: screens) == nil ? screens : nil
        #else
        let gate = TopLevelDestination.companion.selectedIn(backStack: screens) == nil ? screens : nil
        #endif
        if let gate {
            // Signing in, the required profile pick: no chrome.
            RouteStack(app: app, stack: gate, toasts: toasts)
                .environment(\.underPicker, false)
        } else {
            #if os(macOS)
            // The Mac's own sidebar: a `TabView`'s sidebar rows carry no accessibility identifiers there, and the
            // player's overlay loses the keyboard to it.
            splitChrome(shell: shell, screens: screens, nowPlaying: nowPlaying)
            #elseif os(tvOS)
            // The shown destination's pages push over the tab view, its sidebar's collapsed label with it.
            RouteStack(app: app, stack: screens, toasts: toasts, tabView: AnyView(tabs(shell: shell, screens: screens)))
            #else
            if #available(iOS 18, *) {
                tabs(shell: shell, screens: screens)
            } else {
                legacyChrome(shell: shell, screens: screens)
            }
            #endif
        }
    }

    #if !os(tvOS)
    /// The destinations the menus list (`AppCommands`): the Mac's View menu its sidebar's rows (`Sidebar.rows`) but
    /// Search, which has its own item; iPad's all of them.
    private func menuDestinations(_ shell: ShellUiState) -> [TopLevelDestination] {
        #if os(macOS)
        Sidebar.rows(shell.destinations, librariesListed: libraries != nil).filter { $0 != .search }
        #else
        shell.destinations
        #endif
    }

    /// The sidebar (`Sidebar`) beside the shown destination's stack: the Mac, and iPad before iOS 18. With Always Keep
    /// Sidebar Open the sidebar stays shown: no toggle, and a collapse (View → Hide Sidebar, the divider dragged) is
    /// undone at once. On the Mac the music's playback bar floats over the detail and its side panel opens beside it
    /// (`macMusicPlayer`); while Now Playing (`nowPlaying`, on top of the stack) covers the window the toolbar hides.
    private func splitChrome(shell: ShellUiState, screens: [any Route], nowPlaying: Bool = false) -> some View {
        let keep = app.appearance.state.alwaysKeepSidebarOpen
        #if os(macOS)
        let covered = screens.last is RoutePlayer
        #else
        let covered = false
        #endif
        return NavigationSplitView(columnVisibility: $columns) {
            Sidebar(
                app: app, destinations: shell.destinations, libraries: libraries, selection: selectionBinding(shell, screens: screens),
                covered: covered
            )
            .toolbar(removing: keep ? .sidebarToggle : nil)
            #if os(macOS)
            .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { sidebarWidth = $0 }
            // Wide enough for a library name of a dozen letters beside its symbol; a longer one shows whole on hover.
            .navigationSplitViewColumnWidth(min: 180, ideal: 230)
            #endif
        } detail: {
            RouteStack(app: app, stack: screens, toasts: toasts)
        }
        #if os(macOS)
        .macMusicPlayer(macPlayer, chrome: music, sidebarWidth: columns == .detailOnly ? 0 : sidebarWidth, nowPlaying: nowPlaying)
        .toolbar(nowPlaying ? .hidden : .visible, for: .windowToolbar)
        // In full screen the screens come down with the title bar the pointer brings down at the screen's top edge.
        .fullScreenTitleBarDrop()
        #endif
        .onChange(of: keep, initial: true) { if keep { columns = .all } }
        // Not within the change: the split view is still collapsing.
        .onChange(of: columns) { if keep, columns != .all { DispatchQueue.main.async { columns = .all } } }
    }
    #endif

    #if os(iOS)
    /// Before iOS 18: the split view on iPad, a tab bar elsewhere.
    @ViewBuilder
    private func legacyChrome(shell: ShellUiState, screens: [any Route]) -> some View {
        if UIDevice.current.userInterfaceIdiom == .pad {
            splitChrome(shell: shell, screens: screens)
        } else {
            legacyTabs(shell: shell, screens: screens)
        }
    }

    /// iPhone's tab bar before iOS 18: Search a tab like the others, the profile's tab as from iOS 18 (`profileHeld`).
    private func legacyTabs(shell: ShellUiState, screens: [any Route]) -> some View {
        let held = profileHeld(shell)
        let sidebarOnly = sidebarOnly(shell)
        let selection = selectionBinding(shell, screens: screens)
        return TabView(selection: selection) {
            ForEach(shell.destinations.filter { !held.contains($0) }, id: \.self) { destination in
                tabScreen(destination, shell: shell, screens: screens)
                    .modifier(profileMenu(held, shell: shell))
                    .tabItem {
                        Label(destination.label, systemImage: destination.systemImage)
                            .accessibilityIdentifier(destination.accessibilityId)
                    }
                    .tag(ShellTab.destination(destination))
            }
            if let first = held.first {
                tabScreen(held.contains(shell.selected) ? shell.selected : first, shell: shell, screens: screens, tab: .profile)
                    .modifier(profileMenu(held, shell: shell))
                    .tabItem {
                        profileTabLabel(selected: selection.wrappedValue == .profile, offline: shell.offline)
                            .accessibilityLabel(T.shared.navigation.profileMenu(name: profileTitle))
                            .accessibilityValue(shell.offline ? T.shared.downloads.syncRuleOffline : "")
                            .accessibilityIdentifier("nav.profile")
                    }
                    .tag(ShellTab.profile)
            }
        }
        .task(id: app.userMenu.now.active?.avatarUrl) { await tabAvatar.load(app.userMenu.now.active?.avatarUrl) }
    }

    /// The profile tab's title: the running profile's name (Profiles without one). The store's value itself, as the
    /// tab's label: the tab bar a sign-in shows draws before this store's mirror has the profile.
    private var profileTitle: String { app.userMenu.now.active?.name ?? T.shared.profiles.sectionTitle }

    /// The profile tab's label: the running profile's name over its avatar (`TabProfileAvatar`, ringed while
    /// `selected`, the offline mark on it while `offline`), the person symbol without a profile.
    @ViewBuilder
    private func profileTabLabel(selected: Bool, offline: Bool) -> some View {
        if let active = app.userMenu.now.active,
           let image = tabAvatar.image(
               name: active.name, url: active.avatarUrl, selected: selected, offline: offline, tint: Palette.primary, scale: displayScale
           ) {
            Label {
                Text(active.name)
            } icon: {
                Image(uiImage: image)
            }
        } else {
            Label(profileTitle, systemImage: "person.crop.circle")
        }
    }

    /// The profile menu on a tab's screen (`ProfileTabMenu`), one list: Reconnect while offline (`OfflineMenuEntry`'s,
    /// apart from the rest; identifier `offline.reconnect`), the destinations `held` but Settings (the shown one
    /// checked; a pick shows it), Settings, the other profiles (a lock where a PIN guards one) with Manage profiles, and
    /// Log out (`UserMenuStore`, which asks first). None while the bar has no profile tab.
    private func profileMenu(_ held: [TopLevelDestination], shell: ShellUiState) -> ProfileTabMenu {
        guard !held.isEmpty else { return ProfileTabMenu(menu: nil, title: profileTitle, request: profileMenuRequest) }
        let state = app.userMenu.state
        let store = app.session.userMenu
        let shown = shell.selected
        let destinations = held.filter { $0 != .settings }.map { destination in
            UIAction(title: destination.label, image: UIImage(systemName: destination.systemImage), state: destination == shown ? .on : .off) { _ in
                app.session.shell.select(destination: destination)
            }
        }
        func entry(_ action: UserMenuAction) -> UIAction {
            UIAction(
                title: action.label,
                image: UIImage(systemName: ProfileHeader.entry(action).symbol),
                attributes: action == .logout ? .destructive : [],
                state: action == .settings && shown == .settings ? .on : .off
            ) { _ in store.act(action: action) }
        }
        let profiles = state.profiles.map { profile in
            UIAction(title: profile.name, image: UIImage(systemName: profile.locked ? "lock.fill" : "person.crop.circle")) { _ in
                store.switchTo(id: profile.id)
            }
        }
        var offline: [UIMenuElement] = []
        if shell.offline {
            let reconnecting = app.reconnect.state.reconnecting
            let reconnect = UIAction(
                title: reconnecting ? T.shared.watchTogether.reconnecting : T.shared.common.reconnect,
                subtitle: T.shared.downloads.syncRuleOffline,
                image: UIImage(systemName: "arrow.clockwise"),
                attributes: reconnecting ? .disabled : []
            ) { _ in app.session.reconnect.reconnect() }
            reconnect.accessibilityIdentifier = "offline.reconnect"
            offline = [UIMenu(options: .displayInline, children: [reconnect])]
        }
        // One list without dividers in the store's order (Settings, the profiles, Manage profiles, Log out): the menu
        // is short. Offline's Reconnect heads it, apart.
        let entries: [UIMenuElement] = offline + destinations + state.leadingActions.map(entry) + profiles + state.trailingActions.map(entry)
        return ProfileTabMenu(menu: UIMenu(children: entries), title: profileTitle, request: profileMenuRequest)
    }
    #endif

    /// The destinations iPhone's tab bar leaves to its last tab, the running profile's, whose menu holds them
    /// (`NavigationTabs.profileMenuHeld`: Settings, then Downloads and Explore past four others). From iOS 17.4, which opens a menu
    /// from code (`ProfileTabMenu`); before it none: Settings keeps its tab, and past five tabs UIKit's compact tab bar
    /// makes a More list of its own. None on iPad, the Mac and Apple TV.
    private func profileHeld(_ shell: ShellUiState) -> [TopLevelDestination] {
        #if os(iOS)
        guard #available(iOS 17.4, *), UIDevice.current.userInterfaceIdiom == .phone else { return [] }
        return NavigationTabs.shared.profileMenuHeld(visible: shell.destinations)
        #else
        return []
        #endif
    }

    /// The destinations iPad's floating tab bar leaves to its sidebar, as iPhone's leaves them to the profile's menu
    /// (`NavigationTabs.profileMenuHeld` but Settings: Downloads, then Explore, past four others), so the bar's tabs fit
    /// it unpaged. None elsewhere.
    private func sidebarOnly(_ shell: ShellUiState) -> [TopLevelDestination] {
        #if os(iOS)
        guard UIDevice.current.userInterfaceIdiom == .pad else { return [] }
        return NavigationTabs.shared.profileMenuHeld(visible: shell.destinations).filter { $0 != .settings }
        #else
        return []
        #endif
    }

    #if !os(macOS)
    /// The destinations as the system's tabs, a `Tab` carrying its accessibility identifier to the bar's button
    /// (`nav.home`). iPad's sidebar adds the libraries, which the bars leave out, and the destinations its bar has no
    /// room for (`sidebarOnly`). On iPhone and iPad Search is the button apart from the others (`searchRole`), declared
    /// last (`destinationTab`), and the profile's tab ends the bar's others (`profileHeld`).
    @available(iOS 18, *)
    private func tabs(shell: ShellUiState, screens: [any Route]) -> some View {
        // In iPad's sidebar the row the screen on top belongs to is the selected tab: its tab shows the shown stack.
        #if os(iOS)
        let host = sidebarShown ? highlightedTab(shell, screens: screens) : nil
        #else
        let host: ShellTab? = nil
        #endif
        let searchRole = Self.searchRole
        let held = profileHeld(shell)
        let sidebarOnly = sidebarOnly(shell)
        let selection = selectionBinding(shell, screens: screens)
        // The search role's tab is declared last (`destinationTab`), as Apple TV's is, the bar's trailing end.
        #if os(tvOS)
        let searchAtEnd = true
        #else
        let searchAtEnd = searchRole != nil
        #endif
        let searchLast = searchAtEnd && shell.destinations.contains(.search) && !held.contains(.search)
        #if os(tvOS)
        // Apple TV's sidebar lists the libraries themselves (`librarySections`): no Libraries row.
        let rows = shell.destinations.filter { $0 != .libraries }
        #else
        let rows = shell.destinations
        #endif
        return TabView(selection: selection) {
            ForEach(rows.filter { !held.contains($0) && !(searchLast && $0 == .search) }, id: \.self) { destination in
                destinationTab(destination, role: nil, shell: shell, screens: screens, host: host, held: held, sidebarOnly: sidebarOnly)
            }
            #if os(iOS)
            if let first = held.first {
                Tab(value: ShellTab.profile) {
                    tabPage(held.contains(shell.selected) ? shell.selected : first, shell: shell, screens: screens, host: host, tab: .profile, held: held)
                } label: {
                    profileTabLabel(selected: selection.wrappedValue == .profile, offline: shell.offline)
                }
                .accessibilityIdentifier("nav.profile")
                .accessibilityLabel(Text(T.shared.navigation.profileMenu(name: profileTitle)))
                .accessibilityValue(Text(shell.offline ? T.shared.downloads.syncRuleOffline : ""))
            }
            #endif
            #if os(tvOS)
            // A TV has no mini-player: while music plays, a Now Playing tab, whose page opens Now Playing.
            if music.state.state.railItem {
                Tab(value: ShellTab.nowPlaying) {
                    NowPlayingTabPage(music: music)
                } label: {
                    Label(T.shared.music.nowPlaying, systemImage: "waveform")
                }
                .accessibilityIdentifier("nav.nowPlaying")
            }
            // A TV has no cast bar: while this device casts, a Casting tab with the controls.
            if app.cast.senderState.state.casting {
                Tab(value: ShellTab.casting) {
                    CastTabPage(cast: app.cast)
                } label: {
                    Label(T.shared.cast.title, systemImage: "airplayvideo")
                }
                .accessibilityIdentifier("nav.casting")
            }
            #endif
            if searchLast {
                destinationTab(.search, role: searchRole, shell: shell, screens: screens, host: host, held: held, sidebarOnly: sidebarOnly)
            }
            #if os(iOS)
            // iPad's sidebar alone: iPhone's bar leaves what it has no place for to the profile's tab.
            if let libraries, shell.destinations.contains(.libraries), UIDevice.current.userInterfaceIdiom == .pad {
                librarySections(libraries.state.state, shell: shell, screens: screens, host: host)
            }
            #elseif os(tvOS)
            if let libraries, shell.destinations.contains(.libraries) {
                librarySections(libraries.state.state, shell: shell, screens: screens, host: host)
            }
            #endif
        }
        #if os(iOS)
        // iPhone: the tab bar. iPad: the floating tab bar, which opens into the sidebar, the running profile at its
        // bottom.
        .tabViewStyle(.sidebarAdaptable)
        .tabViewSidebarBottomBar { SidebarBarProfile(app: app) }
        // The mini-player over the tab bar while music plays.
        .musicMiniPlayerAccessory(music, cast: app.cast)
        // iPhone: Search's tab is the system's search field, docked in the bar; beside the vertical bar Search's page
        // holds it (`PageSearchField`).
        .modifier(TabBarSearch(app: app, selected: shell.selected == .search))
        .task(id: app.userMenu.now.active?.avatarUrl) { await tabAvatar.load(app.userMenu.now.active?.avatarUrl) }
        .tint(sidebarShown ? Palette.onSurfaceVariant : Palette.primary)
        #endif
        #if os(tvOS)
        .tabViewStyle(.sidebarAdaptable)
        .modifier(EnabledForPages())
        .environment(\.sidebarLibraryPicks, libraryPicks)
        .environment(\.shellSafeTop, shellSafeTop)
        .onGeometryChange(for: CGFloat.self) { $0.safeAreaInsets.top } action: { shellSafeTop = $0 }
        #endif
        // Made anew when the destinations change (offline, online again, Explore turned on): the bar's buttons for tabs
        // added to a shown tab view carry no accessibility identifiers, and Apple TV's bar kept its selection by index,
        // its pill behind no tab or behind another tab than the one shown.
        .id(shell.destinations)
    }

    /// A tab's screen (`tabScreen`) with the bar's buttons' identifiers, and what each tab's carries on iOS: the bar's
    /// placement, the profile tab's identifier while there is one (`held`), the kept sidebar and the profile menu.
    @available(iOS 18, *)
    private func tabPage(
        _ destination: TopLevelDestination, shell: ShellUiState, screens: [any Route], host: ShellTab?, tab: ShellTab,
        held: [TopLevelDestination]
    ) -> some View {
        #if os(iOS)
        var ids = Dictionary(shell.destinations.map { ($0.label, $0.accessibilityId) }) { first, _ in first }
        if !held.isEmpty { ids[profileTitle] = "nav.profile" }
        return tabScreen(destination, shell: shell, screens: screens, host: host, tab: tab)
            .modifier(TabBarPlacementReader { sidebarShown = $0 == .sidebar })
            .tabBarIdentifiers(ids)
            .keepsSidebarShown(app.appearance.state.alwaysKeepSidebarOpen, shown: sidebarShown)
            .modifier(profileMenu(held, shell: shell))
        #else
        return tabScreen(destination, shell: shell, screens: screens, host: host, tab: tab)
            .tabBarIdentifiers(sidebarIds(shell))
        #endif
    }

    #if os(tvOS)
    /// The sidebar's rows' identifiers by their titles: the destinations', Now Playing's and Casting's, then the
    /// libraries' (`nav.library.<title>`).
    private func sidebarIds(_ shell: ShellUiState) -> [String: String] {
        var ids = Dictionary(shell.destinations.map { ($0.label, $0.accessibilityId) }) { first, _ in first }
        ids[T.shared.music.nowPlaying] = "nav.nowPlaying"
        ids[T.shared.cast.title] = "nav.casting"
        if let state = libraries?.state.state {
            let rows = state.railSections(hiddenOnes: false).flatMap(\.rows) + state.railEntries(hiddenOnes: true).compactMap(\.libraryRow)
            for row in rows where ids[row.library.title] == nil {
                ids[row.library.title] = "nav.library.\(row.library.title)"
            }
        }
        return ids
    }
    #endif

    /// The role of Search's tab: on iPhone from iOS 26 the round button at the tab bar's trailing end, apart from the
    /// other tabs, where the system's search field (Search's `searchable`) docks in the bar as the tab shows. Before
    /// iOS 26 the search tab is a tab like the others. On iPad the magnifying glass alone at the floating bar's trailing
    /// end, and the sidebar's last destination; Search's page keeps its own field (`SystemSearchField.shown`). None on
    /// Apple TV, whose Search is declared last all the same (`tabs`).
    @available(iOS 18, *)
    private static var searchRole: TabRole? {
        #if os(iOS)
        return .search
        #else
        return nil
        #endif
    }
    #endif

    #if !os(macOS)
    /// iPad's and Apple TV's sidebar's libraries: the visible ones (under their servers' names where the list groups them
    /// by server, `railSections`), then Hidden libraries; each shows Libraries with it selected.
    @available(iOS 18, *)
    @TabContentBuilder<ShellTab>
    private func librarySections(_ state: LibrariesUiState, shell: ShellUiState, screens: [any Route], host: ShellTab?) -> some TabContent<ShellTab> {
        ForEach(Array(state.railSections(hiddenOnes: false).enumerated()), id: \.offset) { _, section in
            TabSection(section.heading ?? T.shared.libraries.title) {
                ForEach(section.rows, id: \.library.globalKey) { row in
                    libraryTab(row, shell: shell, screens: screens, host: host)
                }
            }
            .tabPlacement(.sidebarOnly)
        }
        if !state.hidden.isEmpty {
            TabSection(T.shared.libraries.hiddenLibrariesCount(count: String(state.hidden.count))) {
                ForEach(state.railEntries(hiddenOnes: true).compactMap(\.libraryRow), id: \.library.globalKey) { row in
                    libraryTab(row, shell: shell, screens: screens, host: host)
                }
            }
            .tabPlacement(.sidebarOnly)
        }
    }

    @available(iOS 18, *)
    private func libraryTab(_ row: LibraryListEntryRow, shell: ShellUiState, screens: [any Route], host: ShellTab?) -> some TabContent<ShellTab> {
        Tab(value: ShellTab.library(row.library.globalKey)) {
            #if os(tvOS)
            tabScreen(.libraries, shell: shell, screens: screens, host: host, tab: .library(row.library.globalKey))
                .tabBarIdentifiers(sidebarIds(shell))
            #else
            tabScreen(.libraries, shell: shell, screens: screens, host: host, tab: .library(row.library.globalKey))
            #endif
        } label: {
            Label(row.library.title, systemImage: row.library.kind.librarySymbol)
        }
        #if os(iOS)
        .defaultVisibility(.hidden, for: .tabBar)
        #endif
        .accessibilityIdentifier("nav.library.\(row.library.title)")
    }
    #endif

    #if !os(macOS)
    /// `destination`'s tab, in `role`.
    ///
    /// The search role's tab is declared after all the others, the profile's too, where the system places it (the bar's
    /// trailing end): declared before the profile's, the tabs' order in the bar differed from their declared order, and
    /// as SwiftUI set the tabs again (as a screen's content changes, rows landing mid-scroll among them) the tab bar
    /// kept the selected tab by its index, landing on its neighbour and coming back: the shown screen left the window
    /// for a moment and the scroll under the finger stopped.
    @available(iOS 18, *)
    private func destinationTab(
        _ destination: TopLevelDestination, role: TabRole?, shell: ShellUiState, screens: [any Route], host: ShellTab?,
        held: [TopLevelDestination], sidebarOnly: [TopLevelDestination]
    ) -> some TabContent<ShellTab> {
        Tab(value: ShellTab.destination(destination), role: role) {
            tabPage(destination, shell: shell, screens: screens, host: host, tab: .destination(destination), held: held)
        } label: {
            // The sidebar lays a row out as its image column, then its title: a bare Text (or a bare Image) leaves the
            // column empty and starts at the row's edge.
            Label(destination.label, systemImage: destination.systemImage)
        }
        .accessibilityIdentifier(destination.accessibilityId)
        #if os(iOS)
        .tabPlacement(sidebarOnly.contains(destination) ? .sidebarOnly : .automatic)
        #endif
    }
    #endif

    /// The screen of the tab `tab` of `destination`: the shown stack (`screens`) while `destination` is the shown one, its
    /// kept stack while another is, its root alone before it first shows. In iPad's sidebar the highlighted row's tab
    /// (`host`, `highlightedTab`) shows the shown stack instead, and the shown destination's own tab its root meanwhile.
    /// Each tab keeps its screens while another shows. One `RouteStack` throughout: a stand-in replaced by the stack as
    /// the tab showed took Apple TV's focus from the tab bar into the screen. On iOS the refused-account line
    /// (`ShellNoticeLine`) goes above the stack, which starts under it, its navigation bar and its screens' header rows
    /// too: as an inset of the tab view (or of the stack) it drew over them (iPad's navigation bar kept its line under it).
    /// The shown tab's stack holds the shell's toasts.
    private func tabScreen(
        _ destination: TopLevelDestination, shell: ShellUiState, screens: [any Route], host: ShellTab? = nil, tab: ShellTab? = nil
    ) -> some View {
        let hosting = host != nil && host == tab
        let shown = hosting || (host == nil && destination == shell.selected)
        let stack = shown ? screens : destination == shell.selected ? [] : app.stacks.state.stack(destination: destination) ?? []
        #if os(tvOS)
        // The tab's root alone: its pages push over the tab view (`chrome`).
        let routes = RouteStack(app: app, stack: [stack.first ?? destination.route], toasts: shown ? toasts : nil, rootOnly: true)
        #else
        let routes = RouteStack(app: app, stack: stack.isEmpty ? [destination.route] : stack, toasts: shown ? toasts : nil)
        #endif
        #if os(iOS)
        return VStack(spacing: 0) {
            ShellNoticeLine(app: app)
            routes
        }
        #elseif os(tvOS)
        return routes.modifier(EnabledAsShell())
        #else
        return routes
        #endif
    }

    /// The chrome's selection: the shown destination (iPhone's profile tab while it is one the profile menu holds,
    /// `profileHeld`), or in a sidebar the row the screen on top belongs to (`highlightedTab`), else the library selected
    /// in Libraries while it shows. A pick (the selected one too) goes through the shell (`ShellStore.select`); a library
    /// picks Libraries with it selected; the profile's tab opens its menu and leaves the selection as it was. The picked
    /// tab holds until the shell's state follows (`pickedTab`): handed the old selection meanwhile, Apple TV's tab bar
    /// switched back and forth and its focus fell into the new tab's screen.
    private func selectionBinding(_ shell: ShellUiState, screens: [any Route]) -> Binding<ShellTab> {
        Binding(
            get: {
                if let pickedTab { return pickedTab }
                #if os(tvOS)
                // Apple TV's Now Playing and Casting tabs, while there, before the destination or library under them.
                if nowPlayingTab, music.state.state.railItem { return .nowPlaying }
                if castingTab, app.cast.senderState.state.casting { return .casting }
                #endif
                #if os(iOS)
                let sidebar = sidebarShown
                #else
                let sidebar = true
                #endif
                if sidebar, let highlighted = highlightedTab(shell, screens: screens) { return highlighted }
                if sidebar, shell.selected == .libraries,
                   let key = libraries?.state.state.selected?.globalKey {
                    return .library(key)
                }
                if profileHeld(shell).contains(shell.selected) { return .profile }
                return .destination(shell.selected)
            },
            set: { tab in
                #if os(tvOS)
                nowPlayingTab = tab == .nowPlaying
                castingTab = tab == .casting
                #endif
                // A pick the shell doesn't follow (Now Playing, Casting, the profile's menu) drops the last one's hold.
                pickedTab = tab != .nowPlaying && tab != .casting && tab != .profile ? tab : nil
                switch tab {
                case .destination(let destination):
                    app.session.shell.select(destination: destination)
                case .library(let key):
                    app.session.pickLibrary(globalKey: key)
                    #if os(tvOS)
                    SidebarPickClaim.pick(library: key)
                    libraryPicks += 1
                    #endif
                case .profile:
                    #if os(iOS)
                    profileMenuRequest += 1
                    #else
                    break
                    #endif
                case .nowPlaying, .casting:
                    break
                }
            }
        )
    }

    /// The row the screen on top of `screens` belongs to (`TopLevelDestination.highlightedIn`): under Libraries the
    /// library it stands for (`highlightedLibrary`: the library a title was opened under or belongs to, an artist's,
    /// album's or playlist's music library, Libraries' selected one), else its destination where that isn't the shown
    /// one; nil where the shown destination's row is the one, and on Apple TV, whose sidebar shows only over a
    /// destination's root.
    private func highlightedTab(_ shell: ShellUiState, screens: [any Route]) -> ShellTab? {
        #if os(tvOS)
        return nil
        #else
        let companion = TopLevelDestination.companion
        guard let destination = companion.highlightedIn(screens: screens, shown: shell.destinations) else { return nil }
        if destination == .libraries,
           let library = companion.highlightedLibrary(
               screens: screens,
               shown: shell.destinations,
               libraries: libraries?.state.state.libraries ?? [],
               placed: app.stacks.state.libraries,
               selected: libraries?.state.state.selected
           ) {
            return .library(library.globalKey)
        }
        return destination == shell.selected ? nil : .destination(destination)
        #endif
    }

    /// Now Playing's cover (the Mac's sheet) while it is the top screen; dismissing it pops it.
    private func nowPlayingBinding(_ shown: Bool) -> Binding<Bool> {
        Binding(get: { shown }, set: { if !$0 { _ = app.navigator.pop(route: RouteNowPlaying.shared) } })
    }

    #if !os(macOS)
    /// The player's cover: dismissed by the system (a swipe, the remote's Menu), it pops the player's route.
    private var playerBinding: Binding<Bool> {
        Binding(get: { coverShown }, set: { shown in
            guard !shown else { return }
            coverShown = false
            _ = app.navigator.pop(route: RoutePlayer.shared)
        })
    }

    /// Closes what is still presented as the profile picker covers the app: the system's menus and popovers, which don't
    /// follow `underPicker`; `coverStays`: but the player's or Now Playing's cover, which the picker lies in.
    private static func closePresentations(coverStays: Bool) {
        let root = UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.keyWindow?.rootViewController }.first
        let base = coverStays ? root?.presentedViewController : root
        if base?.presentedViewController != nil { base?.dismiss(animated: false) }
    }

    /// Puts the player's cover up: on tvOS at once, as the system player comes up.
    private func showCover() {
        #if os(tvOS)
        withTransaction(\.disablesAnimations, true) { coverShown = true }
        #else
        coverShown = true
        #endif
    }

    /// Puts the player's cover up once no sheet is over the shell: a presentation can't come from a view that is
    /// already presenting, and SwiftUI drops it rather than waiting (the play queue's loading sheet is still up as its
    /// playback starts).
    private func showCoverAfterSheets() async {
        while sheetUp {
            try? await Task.sleep(for: .milliseconds(50))
            if Task.isCancelled { return }
        }
        showCover()
    }

    /// A sheet, alert or cover is presented over this shell's window; the player's in another window doesn't count.
    private var sheetUp: Bool { scene?.keyWindow?.rootViewController?.presentedViewController != nil }
    #endif
}

/// A row of the chrome: a destination, or in iPad's and the Mac's sidebars a library of Libraries (its global key).
enum ShellTab: Hashable {
    case destination(TopLevelDestination)
    case library(String)
    /// iPhone's profile tab, which opens the profile menu and shows the destination its menu picked (`ProfileTabMenu`).
    case profile
    /// Apple TV's Now Playing tab, while music plays.
    case nowPlaying
    /// Apple TV's Casting tab, while this device casts (`CastTabPage`).
    case casting
}

/// The rating sheet an item menu's Rate opened, and an item's metadata questions. Their own view, so a prompt coming or
/// going doesn't rebuild the shell.
private struct ShellPrompts: ViewModifier {
    let app: AppModel

    func body(content: Content) -> some View {
        content
            .ratingSheet(store: app.ratingSheet.state?.store, backend: app.ratingSheet.state?.backend ?? .plex) {
                app.session.closeRatingSheet()
            }
            .metadataMenuOverlays(app.session.metadata)
    }
}

/// The PIN the profiles ask for, over every screen, the sign-in's and the picker; the player's and Now Playing's covers,
/// which the shell can't present over, ask for it themselves (`elsewhere`).
private struct ShellPin: ViewModifier {
    let app: AppModel
    let elsewhere: Bool

    func body(content: Content) -> some View {
        content.pinPrompt(elsewhere ? nil : app.pin.state, prompter: app.session.onboarding.pin)
    }
}

#if os(tvOS)
private extension EnvironmentValues {
    /// The shell takes input (`isEnabled` around its tab view).
    @Entry var shellEnabled = true
}

/// Hands the shell's own `isEnabled` to its tabs' pages (`EnabledAsShell`), past the tab view.
private struct EnabledForPages: ViewModifier {
    @Environment(\.isEnabled) private var isEnabled

    func body(content: Content) -> some View {
        content.environment(\.shellEnabled, isEnabled)
    }
}

/// A tab's page takes input whenever the shell does. tvOS 27.2.1's tab view opens its sidebar for the first 8 s and disables
/// its pages meanwhile: no card could take its first focus, which went to whatever the system picked on the page as the
/// sidebar closed.
private struct EnabledAsShell: ViewModifier {
    @Environment(\.shellEnabled) private var shellEnabled

    func body(content: Content) -> some View {
        content.environment(\.isEnabled, shellEnabled)
    }
}
#endif

/// "Switching profile…" over the screens from a profile switch's commit until the next profile's, or after a rollback
/// the restored one's, are drawn (`ProfileSession.covered`), opaque: nothing under it takes a touch, a key, a controller,
/// focus or VoiceOver. What the screens present is held away meanwhile, unanswered (`underPicker`, set with it); the
/// PIN a switch asks is presented over it. When the screens' restart failed (`ProfileSession.failed`) it offers Retry
/// (`app.switching.retry`) in place of the spinner. On Apple TV it holds focus, and the remote's Menu does nothing.
/// Identifier `app.switching`.
private struct SwitchCover: ViewModifier {
    let session: ProfileSession
    let retry: () -> Void

    @FocusState private var retryFocused: Bool

    func body(content: Content) -> some View {
        let shown = session.covered
        content
            .disabled(shown)
            .accessibilityHidden(shown)
            .overlay {
                if shown {
                    ZStack {
                        Palette.background.ignoresSafeArea()
                        if session.failed {
                            VStack(spacing: 16) {
                                Text(T.shared.profiles.switchingProfile)
                                Button(T.shared.common.retry, systemImage: "arrow.clockwise", action: retry)
                                    .accessibilityIdentifier("app.switching.retry")
                                    // The cover had focus: on Apple TV it passes to Retry, which the remote then reaches.
                                    .focused($retryFocused)
                                    .onAppear { retryFocused = true }
                            }
                        } else {
                            ProgressView(T.shared.profiles.switchingProfile)
                        }
                    }
                    .accessibilityElement(children: session.failed ? .contain : .combine)
                    .accessibilityIdentifier("app.switching")
                    #if os(tvOS)
                    .focusable(!session.failed)
                    .onExitCommand {}
                    #endif
                }
            }
    }
}

/// A message from a sheet that closed itself, or from the session (an edit saved or failed), and a link's message, over
/// the screen they were on. Their own view, so a message doesn't rebuild the shell.
private struct ShellNotices: ViewModifier {
    let app: AppModel
    let toasts: ToastRelay

    func body(content: Content) -> some View {
        content
            .toast(app.notice?.text, id: "app.notice", isError: app.notice?.isError == true, in: toasts) {
                app.notice = nil
                app.session.noticeShown()
            }
            .toast(app.linkMessage.state, id: "app.linkMessage", in: toasts) {
                if let shown = app.linkMessage.state { app.session.links.dismissMessage(shown: shown) }
            }
    }
}

/// The menus', the reconnection's and the music's messages; the menus' while no cover is up (`covered`: Now Playing's
/// shows its own). Their own view, so a message doesn't rebuild the shell.
private struct ShellMessages: ViewModifier {
    let app: AppModel
    let music: MusicChromeModel
    let toasts: ToastRelay
    let covered: Bool

    func body(content: Content) -> some View {
        content
            .toast(
                covered ? nil : app.menu.message?.text, id: "menu.message", isError: app.menu.message?.isError == true, in: toasts,
                onShown: app.menu.menu.messageShown
            )
            .toast(app.reconnect.state.message, id: "shell.reconnect.message", in: toasts) { app.session.reconnect.messageShown() }
            .toast(music.message?.text, id: "music.message", isError: music.message?.error == true, in: toasts) { music.message = nil }
    }
}

/// Calls `changed` as the library selected in Libraries changes, reading the selection in a view of its own.
private struct LibrarySelectionWatch: ViewModifier {
    let libraries: StoreModel<LibrariesScreenStore, LibrariesUiState>?
    let changed: () -> Void

    func body(content: Content) -> some View {
        content.onChange(of: libraries?.state.state.selected?.globalKey) { changed() }
    }
}

#if os(tvOS)
/// Apple TV's Now Playing tab: the track playing and a button that opens Now Playing.
private struct NowPlayingTabPage: View {
    let music: MusicChromeModel

    var body: some View {
        let state = music.state.state
        VStack(spacing: 24) {
            if let track = state.track {
                Text(track.title).font(.title2.weight(.semibold))
            }
            Button(T.shared.music.nowPlaying, systemImage: "waveform", action: music.store.open)
                .accessibilityIdentifier("nowPlaying.open")
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}
#endif

extension LibraryListEntry {
    /// The library row this entry is, nil for a server's header.
    var libraryRow: LibraryListEntryRow? { self as? LibraryListEntryRow }
}

extension LibrariesUiState {
    /// The sidebars' sections of the rail's libraries (`railEntries`, the libraries menu's grouping): a server's name
    /// over its libraries where the list groups them by server (several servers), else one section without a name.
    func railSections(hiddenOnes: Bool) -> [(heading: String?, rows: [LibraryListEntryRow])] {
        var sections: [(heading: String?, rows: [LibraryListEntryRow])] = []
        for entry in railEntries(hiddenOnes: hiddenOnes) {
            if let header = entry as? LibraryListEntryHeader {
                sections.append((header.serverName, []))
            } else if let row = entry.libraryRow {
                if sections.isEmpty { sections.append((nil, [])) }
                sections[sections.count - 1].rows.append(row)
            }
        }
        return sections
    }
}

extension TopLevelDestination {
    /// This destination's SF Symbol in the tab bar and the sidebar.
    var systemImage: String {
        switch self {
        case .home: "house"
        case .libraries: "books.vertical"
        case .liveTv: "tv"
        case .downloads: "arrow.down.circle"
        case .explore: "safari"
        case .search: "magnifyingglass"
        case .settings: "gearshape"
        }
    }

    /// This destination's accessibility identifier in the tab bar and the sidebar (`nav.home`).
    var accessibilityId: String { "nav.\(name.lowercased())" }
}
