import SwiftUI
#if os(tvOS)
import UIKit
#endif

/// Focus a screen asks for (a page's first focus, the player's controls) given until it holds or the user moves.
@MainActor
enum FocusRestore {
    /// The user's moves of focus since launch: the focus system's updates with a heading (a press or a swipe on the
    /// remote), not focus the app sets, nor tvOS's own as a screen opens or a focused view goes (`countUserMoves`).
    private(set) static var userMoves = 0

    #if os(tvOS)
    /// Counts the user's moves (`userMoves`) and keeps focus in what is presented (`DialogFocus`) from now on: once,
    /// as the app starts.
    static func countUserMoves() {
        _ = NotificationCenter.default.addObserver(forName: UIFocusSystem.didUpdateNotification, object: nil, queue: .main) { notification in
            // Delivered on the main queue, where it is read.
            nonisolated(unsafe) let notification = notification
            MainActor.assumeIsolated {
                guard let context = notification.userInfo?[UIFocusSystem.focusUpdateContextUserInfoKey] as? UIFocusUpdateContext
                else { return }
                SidebarPickClaim.update(context)
                DialogFocus.update(context)
                if inSidebar(context.nextFocusedItem) {
                    // From the page or from row to row; the system puts focus there only as nothing has it.
                    if context.previouslyFocusedItem != nil { userInSidebar = true }
                } else if context.nextFocusedItem != nil {
                    userInSidebar = false
                }
                guard !context.focusHeading.isEmpty else { return }
                userMoves += 1
            }
        }
    }

    /// Apple TV's sidebar holds focus the user put there: a screen's first focus would pull focus out of it mid-way. The
    /// system's own focus there doesn't count, as it comes where a page has nothing to focus yet: at launch, past a
    /// sign-in, its cards still loading.
    static var chromeHasFocus: Bool {
        userInSidebar && inSidebar(focusedItem)
    }

    /// Focus last came into the sidebar, or moved in it, by the user.
    private static var userInSidebar = false

    /// Something holds focus: nothing does for a moment as a cover goes.
    static var hasFocus: Bool { focusedItem != nil }

    private static var focusedItem: (any UIFocusItem)? {
        let windows = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.flatMap(\.windows)
        guard let window = windows.first(where: \.isKeyWindow) ?? windows.first else { return nil }
        return UIFocusSystem.focusSystem(for: window)?.focusedItem
    }

    /// `item` is a row of Apple TV's sidebar (`TabViewSidebar`).
    static func inSidebar(_ item: (any UIFocusEnvironment)?) -> Bool {
        guard let sidebar = TabViewSidebar.list else { return false }
        var node = item
        while let current = node {
            if current === sidebar { return true }
            node = current.parentFocusEnvironment
        }
        return false
    }

    /// `item` is in a system menu: a context menu (a held Select's), open or closing after a pick, which holds focus
    /// until it has gone.
    static func inSystemMenu(_ item: (any UIFocusItem)?) -> Bool {
        var node: (any UIFocusEnvironment)? = item
        while let current = node {
            if String(describing: type(of: current)).hasPrefix("_UIContextMenu") { return true }
            node = current.parentFocusEnvironment
        }
        return false
    }
    #endif

    /// Whether a cover (the profile picker over the session's screens) is up: a restore asked for `afterCover` waits
    /// for it to go. Set by the running app (`AppModel`).
    static var coverShown: @MainActor () -> Bool = { false }

    /// Moves focus to `target` unless an element of `focus` has it (with `replacing`, unless `target` has it), until one
    /// has held it for `hold` seconds (for up to 4 s), both measured on the clock however late each look comes: a lazily
    /// built card can take a few frames to attach, and at launch the system gives its first focus to the tab bar a
    /// moment after the first frames, so the first focus holds longer. A move of the user's ends it, before it has moved
    /// focus or after: once `userMoves` is past `since` (the moves as the restore was asked for; by default as it
    /// starts), focus stays where the user put it, the tab bar included. With `afterCover` it first waits, however long,
    /// while a cover is up (`coverShown`), and its 4 s and the user's moves count from when it goes: a screen made under
    /// the profile picker gets its first focus once the picker closes. The Compose `RestoreFocus` asks once per frame
    /// the same way, until the user moves, behind its `focusGate`.
    static func restore<Value: Hashable>(
        _ focus: FocusState<Value?>.Binding, to target: Value?, hold: Double = 0.5, since: Int? = nil, replacing: Bool = false,
        afterCover: Bool = false
    ) async {
        await restore(Binding(focus), to: target, hold: hold, since: since, replacing: replacing, afterCover: afterCover)
    }

    /// The same for a focus that isn't a `FocusState`'s: `focus` reads what has it and moves it (a collection view's
    /// cards, `CardCollectionModel`).
    static func restore<Value: Hashable>(
        _ focus: Binding<Value?>, to target: Value?, hold: Double = 0.5, since: Int? = nil, replacing: Bool = false, afterCover: Bool = false
    ) async {
        guard let target else { return }
        var since = since ?? userMoves
        if afterCover, coverShown() {
            while coverShown() {
                if Task.isCancelled { return }
                try? await Task.sleep(for: .milliseconds(100))
            }
            since = userMoves
        }
        let clock = ContinuousClock()
        let giveUp = clock.now + .seconds(4)
        var heldSince = clock.now
        while clock.now < giveUp {
            if Task.isCancelled || userMoves != since { return }
            #if os(tvOS)
            if chromeHasFocus { return }
            #endif
            if replacing ? focus.wrappedValue != target : focus.wrappedValue == nil {
                focus.wrappedValue = target
                heldSince = clock.now
            } else if heldSince.duration(to: clock.now) >= .seconds(hold) {
                return
            }
            try? await Task.sleep(for: .milliseconds(100))
        }
    }
}

extension Binding {
    /// A focus state's value as a binding: reads what has focus, moves it as it is set.
    @MainActor
    init<Wrapped: Hashable>(_ focus: FocusState<Wrapped?>.Binding) where Value == Wrapped? {
        self.init(get: { focus.wrappedValue }, set: { focus.wrappedValue = $0 })
    }
}

#if os(tvOS)
/// Focus back in what is presented (the system's dialog: a menu's entries, a question; a cover: a panel) that lost it: as
/// it has shown, tvOS 26.5 now and then leaves focus on the page behind it, where the remote then moves instead. The
/// window is asked for its focus again, which is the presented one's; asked of a dialog, which holds no focus, UIKit
/// does nothing.
@MainActor
enum DialogFocus {
    /// What was last helped: each is once, so an update that leaves focus on the page brings no other.
    private static weak var helped: UIViewController?

    static func update(_ context: UIFocusUpdateContext) {
        guard let next = context.nextFocusedItem, let top = shown, top !== helped, isBehind(next, top) else { return }
        helped = top
        // Past the update that took it.
        Task { @MainActor in
            guard top === shown, let window = top.view.window,
                  let focused = UIFocusSystem.focusSystem(for: window)?.focusedItem, isBehind(focused, top) else { return }
            window.setNeedsFocusUpdate()
            window.updateFocusIfNeeded()
        }
    }

    /// What is on top, neither opening nor closing. Not a dialog with a field, whose keyboard takes focus out of it.
    private static var shown: UIViewController? {
        guard stack.count > 1, let top = stack.last, !top.isBeingPresented, !top.isBeingDismissed,
              (top as? UIAlertController)?.textFields?.isEmpty ?? true else { return nil }
        return top
    }

    /// `item` is on a page behind `top`: neither in it nor in something of the system's own (a field's keyboard, an open
    /// context menu).
    private static func isBehind(_ item: any UIFocusItem, _ top: UIViewController) -> Bool {
        !holds(top, item) && !FocusRestore.inSystemMenu(item) && stack.dropLast().contains { holds($0, item) }
    }

    /// The dialog up, opening, closing or under its field's keyboard.
    static var up: UIAlertController? { stack.lazy.compactMap { $0 as? UIAlertController }.first }

    /// The key window's root and what is presented over it, bottom first.
    private static var stack: [UIViewController] {
        let windows = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.flatMap(\.windows)
        guard let root = windows.first(where: \.isKeyWindow)?.rootViewController else { return [] }
        return Array(sequence(first: root, next: \.presentedViewController))
    }

    private static func holds(_ controller: UIViewController, _ item: any UIFocusItem) -> Bool {
        var node: (any UIFocusEnvironment)? = item
        while let current = node {
            if current === controller { return true }
            node = current.parentFocusEnvironment
        }
        return false
    }
}

/// A library picked in the sidebar: its page puts focus on its first item once that item exists. Dropped as the user
/// moves focus on the page or back into the sidebar.
@MainActor
enum SidebarPickClaim {
    /// The library whose pick's focus is still to give.
    private(set) static var library: String?

    static func pick(library key: String) {
        library = key
    }

    static func given() {
        library = nil
    }

    /// Drops the claim on a focus update that isn't the sidebar closing: a move of the user's on the page, or focus back
    /// in the sidebar.
    static func update(_ context: UIFocusUpdateContext) {
        guard library != nil else { return }
        let fromSidebar = FocusRestore.inSidebar(context.previouslyFocusedItem)
        if FocusRestore.inSidebar(context.nextFocusedItem) || (!fromSidebar && !context.focusHeading.isEmpty) {
            library = nil
        }
    }
}

extension View {
    /// After a sidebar pick (`SidebarPickClaim`), focus onto `first`: on the pick, as `first` arrives, and on each focus
    /// update until focus is on it (the sidebar closing moves focus after the pick).
    func sidebarPickFocus<Value: Hashable>(_ focus: FocusState<Value?>.Binding, first: Value?, active: Bool) -> some View {
        sidebarPickFocus(Binding(focus), first: first, active: active)
    }

    /// The same for a focus that isn't a `FocusState`'s (`FocusRestore.restore`).
    func sidebarPickFocus<Value: Hashable>(_ focus: Binding<Value?>, first: Value?, active: Bool) -> some View {
        modifier(SidebarPickFocus(focus: focus, first: first, active: active))
    }
}

private struct SidebarPickFocus<Value: Hashable>: ViewModifier {
    let focus: Binding<Value?>
    let first: Value?
    let active: Bool

    @Environment(\.sidebarLibraryPicks) private var picks
    @Environment(\.shownLibrary) private var shownLibrary

    func body(content: Content) -> some View {
        content
            .onAppear(perform: claim)
            .onChange(of: picks) { claim() }
            .onChange(of: first) { claim() }
            .onChange(of: active) { claim() }
            // After the app-wide observer has dropped a claim a move ended (`countUserMoves`).
            .onReceive(NotificationCenter.default.publisher(for: UIFocusSystem.didUpdateNotification)) { _ in claim() }
    }

    private func claim() {
        guard let library = SidebarPickClaim.library, library == shownLibrary, active, let first else { return }
        if focus.wrappedValue == first {
            SidebarPickClaim.given()
        } else {
            focus.wrappedValue = first
        }
    }
}

extension View {
    /// Focus moving into `self` from outside it (Down from the row on the collapsed sidebar label's line,
    /// `collapsedLabelRow`) lands on the element of `focus` that had it last, not on the one nearest the control it left.
    func returnsFocus<Value: Hashable>(_ focus: FocusState<Value?>.Binding) -> some View {
        modifier(ReturnsFocus(focus: focus))
    }
}

private struct ReturnsFocus<Value: Hashable>: ViewModifier {
    let focus: FocusState<Value?>.Binding

    /// The element of `focus` that had focus last.
    @State private var last: Value?

    func body(content: Content) -> some View {
        content
            .defaultFocus(focus, last, priority: .userInitiated)
            .onChange(of: focus.wrappedValue) { _, now in
                if let now { last = now }
            }
    }
}

extension View {
    /// A screen's or a sheet's first focus on `target`, decided as it first draws: the system's default focus
    /// (`defaultFocus`), which the system gives as the screen comes on top (its push or presentation done), and asked of
    /// it once more (`resetFocus`) where `target` comes after the screen (its content loading) or focus stayed elsewhere
    /// (the hidden tab bar under a pushed screen, which no focus state reaches). Given once, until the user moves focus: then
    /// no longer the default, so a list's first row doesn't pull focus as rows move.
    func firstFocus<Value: Hashable>(_ focus: FocusState<Value?>.Binding, to target: Value?) -> some View {
        modifier(FirstFocus(focus: focus, target: target))
    }
}

private struct FirstFocus<Value: Hashable>: ViewModifier {
    let focus: FocusState<Value?>.Binding
    let target: Value?

    @Namespace private var scope
    @Environment(\.resetFocus) private var resetFocus

    /// The first focus has been given, or the user moved focus first.
    @State private var done = false
    /// The user's moves (`FocusRestore.userMoves`) as the view appeared.
    @State private var moves = 0

    func body(content: Content) -> some View {
        content
            .defaultFocus(focus, done ? nil : target)
            .onAppear {
                moves = FocusRestore.userMoves
                give()
            }
            .onChange(of: target) { give() }
            .onChange(of: focus.wrappedValue) { _, now in
                if now != nil, now == target || FocusRestore.userMoves != moves { done = true }
            }
            .focusScope(scope)
    }

    private func give() {
        guard !done, let target, focus.wrappedValue != target else { return }
        guard FocusRestore.userMoves == moves else { return done = true }
        focus.wrappedValue = target
        resetFocus(in: scope)
    }
}
#endif
