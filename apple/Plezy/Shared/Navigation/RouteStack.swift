import SwiftUI
import PlezyKit

/// The screens of `stack` in a `NavigationStack`: its root is the stack's bottom (a destination's route; a development
/// session's first screen), the routes above it are the path, the player and Now Playing excepted (Now Playing shows
/// over the chrome, `AppShell`). Popping the path (the back button, swipe-back, the remote's Back) pops the navigator;
/// the stack shows the shortened path until the navigator's state, which reaches the view a moment later, follows
/// (`poppedTo`). A stack another root replaces (the sidebar switched destinations) may empty its path as it goes, after
/// the navigator shows the next destination, whose stack doesn't hold the page (a screen is on one stack at a time):
/// no pop, and taken for one it left the stack's next root drawn without its pages for a moment (Settings' hub before
/// its General page). Every page is in the path, none pushed by a screen on its own: the Mac's split view keeps such a
/// page in its detail column after the sidebar has switched destinations. On iOS the music mini-player docks at its
/// foot where the tab view doesn't hold it; on the Mac each screen clears the playback bar floating over its foot
/// (`musicBarRoom`). The screen on top holds the band of `toasts` (the shell's, `toastBand`), above that bar. Its pages'
/// rows take the cards of a grid across the page's content (`Dimens.rows`), so a row's card is its View all grid's.
struct RouteStack: View {
    let app: AppModel
    let stack: [any Route]
    let toasts: ToastRelay?
    #if os(tvOS)
    /// The tab view in the root's place, the stack's pages pushed over it, sidebar and all (`AppShell`).
    var tabView: AnyView?
    /// The root alone, without a stack of its own: a tab of the tab view a shell's stack pushes over.
    var rootOnly = false
    #endif

    /// How many pages SwiftUI left when it last shortened the path, until the pages follow.
    @State private var poppedTo: Int?
    #if os(iOS)
    /// The stack's top safe area, its navigation bar's not in it (`stackTop`).
    @State private var stackTop: CGFloat?
    #endif
    @Environment(\.dimens) private var dimens
    @Environment(\.screenSides) private var sides
    @Environment(\.screenOnTop) private var onTop
    #if os(tvOS)
    @Environment(\.shellSafeTop) private var shellSafeTop
    /// The stack's top safe area: the tab view's and the collapsed sidebar label's line.
    @State private var stackSafeTop: CGFloat = 0
    #endif

    var body: some View {
        let root = stack[0]
        let pages = stack.dropFirst().filter { !($0 is RoutePlayer || $0 is RouteNowPlaying) }.map(RouteKey.init)
        let shown = poppedTo.map { Array(pages.prefix($0)) } ?? pages
        #if os(tvOS)
        Group {
            if rootOnly {
                rootPage(root, covered: false)
            } else {
                NavigationStack(path: pathBinding(pages, shown: shown)) {
                    rootPage(root, covered: !shown.isEmpty)
                        .navigationDestination(for: RouteKey.self) { key in
                            page(key.route)
                                .environment(\.screenOnTop, onTop && key == shown.last)
                                .toastBand(key == shown.last ? toasts : nil)
                        }
                }
            }
        }
        // The system search field lays out from the tab view's top, under the collapsed sidebar label: Search's stack
        // starts under the label's line.
        .padding(.top, tabView == nil && root is RouteSearch ? max(stackSafeTop - shellSafeTop, 0) : 0)
        .background { Color.clear.onGeometryChange(for: CGFloat.self) { $0.safeAreaInsets.top } action: { stackSafeTop = $0 } }
        // A stack of its own per root; the tab view's one stack keeps it through every destination.
        .id(tabView == nil ? AnyHashable(RouteKey(route: root)) : AnyHashable("tabs"))
        .onChange(of: pages) { poppedTo = nil }
        #else
        NavigationStack(path: pathBinding(pages, shown: shown)) {
            page(root)
                .environment(\.screenOnTop, onTop && shown.isEmpty)
                .toastBand(shown.isEmpty ? toasts : nil)
                // The chrome names the destination: no second title while its screen is on top.
                .destinationChrome(TopLevelDestination.companion.of(route: root), onTop: shown.isEmpty)
                // Outside the chrome, which narrows the top safe area: the whole band.
                .windowToolbarBand()
                #if os(iOS)
                .edgeSwipeFromEdgeOnly()
                #endif
                #if os(macOS)
                .musicBarRoom()
                #endif
                .navigationDestination(for: RouteKey.self) { key in
                    page(key.route)
                        .environment(\.screenOnTop, onTop && key == shown.last)
                        .toastBand(key == shown.last ? toasts : nil)
                        .windowToolbarBand()
                        #if os(macOS)
                        .musicBarRoom()
                        #endif
                }
        }
        #if os(iOS)
        .onGeometryChange(for: CGFloat.self) { $0.safeAreaInsets.top } action: { stackTop = $0 }
        .environment(\.stackTop, stackTop)
        #endif
        // A stack of its own per root: a destination the sidebar switches to (the Mac's one detail column) starts on a
        // new stack rather than the previous destination's.
        .id(RouteKey(route: root))
        .onChange(of: pages) { poppedTo = nil }
        #if os(iOS)
        .musicMiniPlayer()
        #endif
        #endif
    }

    #if os(tvOS)
    /// The root's screen, or the tab view in its place; `covered` while a page is pushed over it.
    @ViewBuilder
    private func rootPage(_ root: any Route, covered: Bool) -> some View {
        if let tabView {
            // The tabs' pages hold the toasts and name themselves (the collapsed sidebar label).
            tabView
                .toolbar(.hidden, for: .navigationBar)
                .environment(\.screenOnTop, onTop && !covered)
        } else {
            page(root)
                .environment(\.screenOnTop, onTop && !covered)
                .toastBand(covered ? nil : toasts)
        }
    }
    #endif

    /// `route`'s screen, its rows' cards the cards of a grid across its content (`Dimens.rows`): its width inside the
    /// safe area, less the screen's sides, as the screen's own grids measure it; on the Mac less the alphabet index's
    /// lane too, the Mac's grids taking these cards (`Dimens.grid`). A screen whose field sits at its top over its
    /// results (`keyboardOver`) keeps its height as the keyboard comes and goes.
    private func page(_ route: any Route) -> some View {
        GeometryReader { proxy in
            #if os(macOS)
            let width = proxy.size.width - sides.horizontal - AlphabetIndex.lane(side: sides.trailing)
            #else
            let width = proxy.size.width - sides.horizontal
            #endif
            RouteView(app: app, route: route)
                .environment(\.dimens, dimens.rows(width: width, appearance: app.appearance.state))
                // Centred in the reader, as the stack places a screen that doesn't fill it.
                .frame(width: proxy.size.width, height: proxy.size.height)
                // Not drawn while the stack has no width yet (a split view's first passes): its cards would be drawn
                // at no width, then grow to the page's as it gets one.
                .opacity(width > 0 ? 1 : 0)
        }
        .ignoresSafeArea(.keyboard, edges: Self.keyboardOver(route) ? .bottom : [])
    }

    /// Search, Explore and a catalog search, whose field sits at the top over their results: the keyboard lies over the
    /// page rather than shortening it. A scroll puts the keyboard away (`dismissesKeyboard`), and the page growing back
    /// under the drag that did so lost the drag: the results left the finger, or jumped back to their top as the fling
    /// went on. Every other page keeps its fields above the keyboard.
    private static func keyboardOver(_ route: any Route) -> Bool {
        switch onEnum(of: route) {
        case .search, .explore, .catalogSearch: true
        default: false
        }
    }

    /// The stack's path: `shown`, the start of `pages` while a pop hasn't reached them yet.
    private func pathBinding(_ pages: [RouteKey], shown: [RouteKey]) -> Binding<[RouteKey]> {
        Binding(
            get: { shown },
            set: { newPath in
                // SwiftUI only shortens the path (pushes go through the navigator): undo the first page it dropped,
                // where the shown stack holds it.
                guard newPath.count < shown.count, app.navigator.pop(route: pages[newPath.count].route) else { return }
                poppedTo = newPath.count
            }
        )
    }
}

extension EnvironmentValues {
    /// The view's screen is the one shown: no page is pushed over it (a covered page stays in its stack, laid out where
    /// it was) and, on the Mac, Now Playing doesn't cover the window.
    @Entry var screenOnTop = true
}

/// A route as a `NavigationStack` path element: routes are Kotlin values, equal and hashed as Kotlin compares them.
struct RouteKey: Hashable {
    let route: any Route

    static func == (lhs: RouteKey, rhs: RouteKey) -> Bool {
        (lhs.route as AnyObject).isEqual(rhs.route)
    }

    func hash(into hasher: inout Hasher) {
        hasher.combine((route as AnyObject).hash)
    }
}
