import AppKit
import SwiftUI

/// The window while the player is up (macOS), as QuickTime Player has it: no toolbar (whose back button and title
/// belong to the screen under the player), the video under the whole window, the title bar transparent and without
/// its title (the player draws the title beside the window's buttons), and those buttons coming and going with the
/// controls. Everything is handed back as it was when the player goes.
///
/// Full screen hides the title bar until the pointer reaches the top edge, where it comes down under the menu bar (the
/// screens keep its buttons shown, `FullScreenWindowButtons`; with the toolbar hidden here they hide as AppKit has them).
/// The player's title row keeps the window's buttons there all the same: copies of them
/// (`NSWindow.standardWindowButton(_:for:)`: they act on the window and grey out while it isn't key, as the title
/// bar's do) where the title bar has them in a window, which the title row hosts (`PlayerWindowButtons`), so they
/// fade with the controls. Minimize is greyed out, as in AppKit's full-screen title bar (a full-screen window can't be
/// minimized); zoom leaves full screen. AppKit draws the buttons' symbols on hover only in its own title bar, so the
/// copies show none. The title bar that comes down in full screen keeps its own buttons: it is opaque (the screens'
/// is see-through, `FullScreenTitleBar`) and covers the title row, copies and all, under the menu bar, so one set shows
/// either way (without them it would come down empty while the controls show). The copies come as the window starts
/// into full screen, under the title bar's own, so the buttons stay through AppKit's transition; they go once the
/// window is out, where the title bar's own sit in the same place: leaving shows no jump.
///
/// It also tells the player when the window enters or leaves full screen, whoever asked (the green button, the View
/// menu, the player's own button), so the store's keymap and full-screen button follow, and where the pointer goes
/// when it leaves the player's views for something that isn't them. Out of the window's frame, the pointer left the
/// player. Still over the window, it is under a window of its own: the app's (a button's tooltip, the zoom button's
/// menu) belong to the controls the pointer was on, so nothing changes; another app's (the menu bar that comes down in
/// full screen) are no part of the controls, which stay and hide on their timer as at rest. A menu AppKit tracks (the
/// controls' menus) is the exception: AppKit reports the pointer leaving the player's area for it only once it has
/// closed, the pointer still where the pick left it, out of the window's frame when the menu hung below the window.
/// The pointer hasn't left the player then, the menu took it there: it is off the controls, which stay up on their
/// timer, so a pick shows in them wherever the menu hung.
struct PlayerWindowChrome: NSViewRepresentable {
    let controlsVisible: Bool
    let onFullscreenChange: (Bool) -> Void
    /// The copies of the window's buttons from the moment the window starts into full screen until it's out, else nil.
    let onWindowButtons: (PlayerWindowButtons?) -> Void
    /// The pointer out of the window's frame.
    let onPointerExit: () -> Void
    /// The pointer moving over the player, over the controls or not; also off the controls but not out of the player:
    /// under another app's window over the window, or where a menu that closed left it. SwiftUI's hover can't tell the
    /// moves: it ends as the pointer hides with the controls (`NSCursor.setHiddenUntilMouseMoves`) and reports none of
    /// the moves after.
    let onPointerMove: () -> Void

    @Environment(\.playerPresence) private var presence

    func makeNSView(context: Context) -> ChromeView {
        let view = ChromeView()
        view.presence = presence
        view.onFullscreenChange = onFullscreenChange
        view.onWindowButtons = onWindowButtons
        view.onPointerExit = onPointerExit
        view.onPointerMove = onPointerMove
        return view
    }

    func updateNSView(_ view: ChromeView, context: Context) {
        view.onFullscreenChange = onFullscreenChange
        view.onWindowButtons = onWindowButtons
        view.onPointerExit = onPointerExit
        view.onPointerMove = onPointerMove
        view.controlsVisible = controlsVisible
    }

    static func dismantleNSView(_ view: ChromeView, coordinator: ()) {
        view.dismantle()
    }

    final class ChromeView: NSView {
        var onFullscreenChange: ((Bool) -> Void)?
        var onWindowButtons: ((PlayerWindowButtons?) -> Void)?
        var onPointerExit: (() -> Void)?
        var onPointerMove: (() -> Void)?
        var controlsVisible = true {
            didSet { if controlsVisible != oldValue { settle() } }
        }
        /// Whether the shell shows the player, whose going hands the window back (`watchPresence`).
        var presence: PlayerPresence? {
            didSet { watchPresence() }
        }

        private static let kinds: [NSWindow.ButtonType] = [.closeButton, .miniaturizeButton, .zoomButton]

        private weak var styled: NSWindow?
        /// The window's own chrome while this view styles it, shared with a player that replaces this one in place.
        private var chrome: StyledWindow?
        /// The player is gone: the back stack dropped it, or SwiftUI took the view away for good.
        private var left = false
        /// A `settle` is on its way.
        private var settling = false
        private var observers: [NSObjectProtocol] = []
        private var titleBarButtons: [NSButton] { chrome?.titleBarButtons ?? [] }
        /// The copies, from the moment the window starts into full screen until it is out of it.
        private var copies: PlayerWindowButtons?
        private var phase = Phase.window
        /// Where the pointer was when the app's last menu closed, until the next exit (`mouseExited`).
        private var menuLeftPointer: NSPoint?
        /// AppKit's full-screen title bar windows while the window is full screen (`passClicksUnderTheTitleBar`), with
        /// what tells their moves and fades.
        private var titleBarWindows: [NSWindow] = []
        private var titleBarWindowMoves: [NSObjectProtocol] = []
        private var titleBarWindowFades: [NSKeyValueObservation] = []
        /// The window's title shown again while the player is up: SwiftUI shows it for the screen under the player as
        /// that screen's title comes back (Watch Together's room past its lobby), over the player's own title row.
        private var titleShown: NSKeyValueObservation?

        /// The window in and out of full screen, as its notifications tell.
        private enum Phase {
            case window, entering, fullScreen, leaving
        }

        // Clicks belong to the player above.
        override func hitTest(_ point: NSPoint) -> NSView? { nil }

        override func viewDidMoveToWindow() {
            super.viewDidMoveToWindow()
            if trackingAreas.isEmpty {
                // The player's whole area, which lies under the whole window, the title bar included.
                let options: NSTrackingArea.Options = [.mouseEnteredAndExited, .mouseMoved, .activeAlways, .inVisibleRect]
                addTrackingArea(NSTrackingArea(rect: .zero, options: options, owner: self, userInfo: nil))
            }
            settle()
        }

        func dismantle() {
            left = true
            settle()
        }

        /// Hands the window back as the shell stops showing the player (its route dropped from the back stack, or its
        /// playback ended or replaced), before SwiftUI's update takes the player away, so the screen under it comes with
        /// its own chrome in the frame the player goes. Observation tells of the change as the new values are mirrored
        /// for the views, when the navigator and the session have them already (`PlayerPresence.now`). A window that goes
        /// with the player (closed) is handed back as SwiftUI takes the view away.
        private func watchPresence() {
            guard let presence else { return }
            withObservationTracking {
                _ = presence.observed()
            } onChange: { [weak self] in
                MainActor.assumeIsolated { self?.presenceChanging() }
            }
        }

        private func presenceChanging() {
            guard let presence, !left else { return }
            if presence.now() {
                watchPresence()
            } else {
                left = true
                restore()
            }
        }

        /// The window styled as the view's place has it (in a window, out of it, taken away) and the title bar's buttons
        /// with the controls, once SwiftUI's update is done: SwiftUI moves the view into and out of its window, takes it
        /// away and passes it the controls in the middle of the window's layout, where a change to the window's toolbar,
        /// title bar or buttons starts that layout over.
        private func settle() {
            guard !settling else { return }
            settling = true
            DispatchQueue.main.async { [self] in
                MainActor.assumeIsolated {
                    settling = false
                    if !left, let window { style(window) } else { restore() }
                    updateTitleBarButtons()
                }
            }
        }

        // The tracking area's own events stay here: the responder chain above is SwiftUI's, with tracking of its own.
        override func mouseEntered(with event: NSEvent) {}

        override func mouseMoved(with event: NSEvent) {
            onPointerMove?()
        }

        override func mouseExited(with event: NSEvent) {
            guard let window else { return }
            let location = NSEvent.mouseLocation
            let menuLeftPointer = self.menuLeftPointer
            self.menuLeftPointer = nil
            if location == menuLeftPointer {
                // The exit for a menu that has closed, the pointer not moved since: off the controls.
                onPointerMove?()
                return
            }
            // A pointer location is a pixel's corner, so the frame is taken as `NSMouseInRect` does, its top edge in
            // (the pointer pushed against the screen's top edge in full screen sits on it), unlike `contains`.
            if !NSMouseInRect(location, window.frame, false) {
                onPointerExit?()
            } else if NSApp.window(withWindowNumber: NSWindow.windowNumber(at: location, belowWindowWithWindowNumber: 0)) == nil {
                onPointerMove?()
            }
        }

        private func style(_ window: NSWindow) {
            guard styled !== window else { return }
            restore()
            styled = window
            chrome = StyledWindow.take(window, for: self)
            PlayerFullScreen.player(in: window)
            titleShown = window.observe(\.titleVisibility) { [weak self] window, _ in
                // Once SwiftUI's update is done: SwiftUI shows the title again in the middle of the window's layout.
                DispatchQueue.main.async { [weak self, weak window] in
                    MainActor.assumeIsolated {
                        guard let self, let window, !self.left, self.styled === window, let chrome = self.chrome,
                              window.titleVisibility != .hidden
                        else { return }
                        // Hidden again; what SwiftUI asked for goes back with the rest as the player goes.
                        chrome.titleVisibility = window.titleVisibility
                        window.titleVisibility = .hidden
                    }
                }
            }
            let center = NotificationCenter.default
            let names = [
                NSWindow.willEnterFullScreenNotification, NSWindow.didEnterFullScreenNotification,
                NSWindow.willExitFullScreenNotification, NSWindow.didExitFullScreenNotification,
            ]
            observers = names.map {
                center.addObserver(forName: $0, object: window, queue: .main) { [weak self] notification in
                    let name = notification.name
                    MainActor.assumeIsolated { self?.fullScreenChanged(name) }
                }
            }
            observers.append(center.addObserver(forName: PlayerFullScreen.didChange, object: window, queue: .main) { [weak self] _ in
                MainActor.assumeIsolated {
                    self?.reportFullscreen()
                    self?.updateTitleBarButtons()
                }
            })
            // Any of the app's menus, posted on the main thread: taken as it comes, before the exit AppKit reports
            // after it.
            observers.append(center.addObserver(forName: NSMenu.didEndTrackingNotification, object: nil, queue: nil) { [weak self] _ in
                MainActor.assumeIsolated { self?.menuLeftPointer = NSEvent.mouseLocation }
            })
            // Zoomed (maximized) or not: the buttons stay with a zoomed window (`updateTitleBarButtons`).
            observers.append(center.addObserver(forName: NSWindow.didResizeNotification, object: window, queue: .main) { [weak self] _ in
                MainActor.assumeIsolated { self?.updateTitleBarButtons() }
            })
            phase = window.styleMask.contains(.fullScreen) ? .fullScreen : .window
            reportFullscreen()
            if phase == .fullScreen {
                showCopies()
                passClicksUnderTheTitleBar()
            }
            updateTitleBarButtons()
        }

        /// Hands the window back as it was.
        func restore() {
            // The last player out takes the window out of the player's full screen before its chrome goes back; a
            // player replacing this one in place keeps it.
            if let chrome, chrome.isLast(self) {
                PlayerFullScreen.leave()
                PlayerFullScreen.player(in: nil)
            }
            observers.forEach(NotificationCenter.default.removeObserver)
            observers = []
            titleShown = nil
            let titleBars = titleBarWindows
            releaseTitleBarWindows(handBack: false)
            if let copies {
                copies.view.removeFromSuperview()
                self.copies = nil
                publishCopies()
            }
            phase = .window
            guard let window = styled, let chrome else { return }
            // The last player out gives AppKit's full-screen title bar its clicks back; a player replacing this one
            // still lets them through to its own title row.
            if chrome.give(window, from: self) { titleBars.forEach { $0.ignoresMouseEvents = false } }
            styled = nil
            self.chrome = nil
        }

        private func reportFullscreen() {
            guard let window = styled else { return }
            onFullscreenChange?(window.styleMask.contains(.fullScreen) || PlayerFullScreen.isOn(window))
        }

        private func fullScreenChanged(_ name: NSNotification.Name) {
            switch name {
            case NSWindow.willEnterFullScreenNotification:
                phase = .entering
                showCopies()
            case NSWindow.didEnterFullScreenNotification:
                phase = .fullScreen
                reportFullscreen()
                showCopies()
                passClicksUnderTheTitleBar()
            case NSWindow.willExitFullScreenNotification:
                phase = .leaving
            default:
                phase = .window
                releaseTitleBarWindows(handBack: true)
                // Gone in the same pass as the title bar's own come back in their place.
                copies?.view.removeFromSuperview()
                copies = nil
                publishCopies()
                reportFullscreen()
                // Taken again, should AppKit have made new ones for the window.
                if let window = styled { chrome?.titleBarButtons = Self.kinds.compactMap { window.standardWindowButton($0) } }
            }
            updateTitleBarButtons()
        }

        /// In a window, and on the way into full screen (the copies under them), the title bar's buttons come and go
        /// with the controls, and stay while the window is zoomed (maximized). In full screen they stay with the title
        /// bar, which shows only when it comes down; on the way out the copies alone, until the window is out.
        private func updateTitleBarButtons() {
            let hidden = switch phase {
            // Over the whole screen in the player's full screen the window may count as zoomed; the buttons still go.
            case .window, .entering: !controlsVisible && (styled?.isZoomed != true || PlayerFullScreen.isOn(styled))
            case .fullScreen: false
            case .leaving: copies != nil
            }
            for button in titleBarButtons where button.isHidden != hidden { button.isHidden = hidden }
        }

        /// In full screen AppKit keeps the title bar in a window of its own (`NSToolbarFullScreenWindow`) that comes down
        /// under the menu bar when the pointer reaches the top edge. When the window went full screen with its toolbar
        /// (the screens', which hides under the player; the player opened in full screen, or the toolbar hidden but
        /// there as the window went in), that window stays over the top of the window while up, see-through, and takes
        /// every click there, the player's title row's included. So while it isn't down under the menu bar and faded in
        /// (`FullScreenTitleBarPlacement`), it lets clicks through to the player.
        private func passClicksUnderTheTitleBar() {
            guard let kind = NSClassFromString("NSToolbarFullScreenWindow") else { return }
            let center = NotificationCenter.default
            for titleBar in NSApp.windows where titleBar.isKind(of: kind) && !titleBarWindows.contains(titleBar) {
                titleBarWindows.append(titleBar)
                titleBarWindowMoves.append(center.addObserver(forName: NSWindow.didMoveNotification, object: titleBar, queue: .main) { [weak self] _ in
                    MainActor.assumeIsolated { self?.updateTitleBarWindows() }
                })
                titleBarWindowFades.append(titleBar.observe(\.alphaValue) { [weak self] _, _ in
                    MainActor.assumeIsolated { self?.updateTitleBarWindows() }
                })
            }
            updateTitleBarWindows()
        }

        private func updateTitleBarWindows() {
            guard let window = styled else { return }
            for titleBar in titleBarWindows {
                let down = FullScreenTitleBarPlacement.isDown(titleBar: titleBar.frame, alpha: titleBar.alphaValue, window: window.frame)
                if titleBar.ignoresMouseEvents == down { titleBar.ignoresMouseEvents = !down }
            }
        }

        /// Stops following AppKit's full-screen title bar windows; `handBack` gives them their clicks back.
        private func releaseTitleBarWindows(handBack: Bool) {
            titleBarWindowMoves.forEach(NotificationCenter.default.removeObserver)
            titleBarWindowMoves = []
            titleBarWindowFades = []
            if handBack { titleBarWindows.forEach { $0.ignoresMouseEvents = false } }
            titleBarWindows = []
        }

        /// Copies of the title bar's buttons where it has them: in the window as it starts into full screen, or (the
        /// player opened in full screen) in the full-screen title bar, which has them in the same place.
        private func showCopies() {
            guard copies == nil, let window = styled, titleBarButtons.count == Self.kinds.count,
                let titleBar = titleBarButtons[0].superview
            else { return }
            let buttons = Self.kinds.compactMap { NSWindow.standardWindowButton($0, for: window.styleMask) }
            guard buttons.count == Self.kinds.count else { return }
            buttons[1].isEnabled = false
            let close = titleBarButtons[0]
            let own = close.convert(close.bounds, to: titleBar)
            let spacing = titleBarButtons[1].frame.minX - close.frame.minX
            let size = buttons[0].frame.size
            let view = NSView(frame: NSRect(x: 0, y: 0, width: 2 * spacing + size.width, height: size.height))
            for (index, button) in buttons.enumerated() {
                button.setFrameOrigin(NSPoint(x: CGFloat(index) * spacing, y: 0))
                view.addSubview(button)
            }
            let top = titleBar.isFlipped ? own.minY : titleBar.bounds.height - own.maxY
            copies = PlayerWindowButtons(
                view: view,
                origin: CGPoint(x: close.convert(close.bounds, to: nil).minX, y: top + (own.height - size.height) / 2),
                rowHeight: titleBar.bounds.height
            )
            publishCopies()
        }

        private func publishCopies() {
            onWindowButtons?(copies)
        }
    }
}

/// The copies of the window's buttons from the moment the window starts into full screen until it's out
/// (`PlayerWindowChrome`), for the player's title row to host (`PlayerWindowButtonsHost`).
struct PlayerWindowButtons: Equatable {
    /// Close, minimize and zoom, laid out side by side.
    let view: NSView
    /// Where `view` goes: from the window's leading edge and its top.
    let origin: CGPoint
    /// The title bar's height, which the title row keeps in full screen.
    let rowHeight: CGFloat

    /// A title bar's height without a toolbar: the title row's in full screen should the copies not be there yet.
    @MainActor static var titleBarHeight: CGFloat { NSWindow.frameRect(forContentRect: .zero, styleMask: .titled).height }
}

/// Hosts `PlayerWindowButtons`' view, at its size. A host on its way out (the controls fading) gives the view up to
/// the next one.
struct PlayerWindowButtonsHost: NSViewRepresentable {
    let buttons: PlayerWindowButtons

    func makeNSView(context: Context) -> NSView {
        NSView()
    }

    func updateNSView(_ host: NSView, context: Context) {
        guard buttons.view.superview !== host else { return }
        buttons.view.setFrameOrigin(.zero)
        host.addSubview(buttons.view)
    }
}

/// The window's own chrome while players style it (`PlayerWindowChrome`): taken as the first player styles the window
/// and handed back as the last one lets it go. A player that replaces another in place (the next episode, whose new
/// playback gets a view of its own) takes the window over as the other left it, whichever of the two SwiftUI handles
/// first, so neither saves the other's styling as the window's own nor puts the window back under the other.
@MainActor
private final class StyledWindow {
    private static var styled: [ObjectIdentifier: StyledWindow] = [:]

    var titleVisibility: NSWindow.TitleVisibility
    private let transparent: Bool
    private let fullSizeContent: Bool
    private let toolbar: Bool?
    /// The title bar's own buttons, taken before there are copies: while the copies are in the window,
    /// `standardWindowButton` returns them instead.
    var titleBarButtons: [NSButton]
    private var players: Set<ObjectIdentifier> = []

    private init(_ window: NSWindow) {
        titleVisibility = window.titleVisibility
        transparent = window.titlebarAppearsTransparent
        fullSizeContent = window.styleMask.contains(.fullSizeContentView)
        toolbar = window.toolbar?.isVisible
        titleBarButtons = [.closeButton, .miniaturizeButton, .zoomButton].compactMap { window.standardWindowButton($0) }
    }

    /// `window` styled for `player`, by the first player alone. The toolbar goes (the screens' back button and title
    /// under the player); the title bar stays for the window's buttons, without its title, opaque in full screen
    /// (`FullScreenTitleBar`, which follows the toolbar), where it comes down over the title row.
    static func take(_ window: NSWindow, for player: AnyObject) -> StyledWindow {
        let key = ObjectIdentifier(window)
        let chrome: StyledWindow
        if let taken = styled[key] {
            chrome = taken
        } else {
            chrome = StyledWindow(window)
            styled[key] = chrome
            window.toolbar?.isVisible = false
            window.titleVisibility = .hidden
            window.titlebarAppearsTransparent = true
            window.styleMask.insert(.fullSizeContentView)
            FullScreenTitleBar.toolbarChanged(in: window)
        }
        chrome.players.insert(ObjectIdentifier(player))
        return chrome
    }

    /// Whether `player` is the only one holding the window.
    func isLast(_ player: AnyObject) -> Bool {
        players == [ObjectIdentifier(player)]
    }

    /// `player` lets `window` go; the last one hands it back as it was. Whether `player` was the last.
    func give(_ window: NSWindow, from player: AnyObject) -> Bool {
        players.remove(ObjectIdentifier(player))
        guard players.isEmpty else { return false }
        Self.styled[ObjectIdentifier(window)] = nil
        titleBarButtons.forEach { $0.isHidden = false }
        window.titleVisibility = titleVisibility
        window.titlebarAppearsTransparent = transparent
        if !fullSizeContent { window.styleMask.remove(.fullSizeContentView) }
        if let toolbar { window.toolbar?.isVisible = toolbar }
        FullScreenTitleBar.toolbarChanged(in: window)
        return true
    }
}

extension EnvironmentValues {
    /// The window's buttons for the player's title row in full screen (`PlayerWindowChrome`).
    @Entry var playerWindowButtons: PlayerWindowButtons? = nil
    /// Whether the shell shows the player, for the player's window chrome (`PlayerWindowChrome`).
    @Entry var playerPresence: PlayerPresence? = nil
}

/// Whether the shell shows the player (`AppModel.playerShown`): `observed` reads it as the views do, so an observation of
/// it hears of each change; `now` reads it as the navigator and the session have it, ahead of the views while it
/// changes.
struct PlayerPresence {
    let observed: @MainActor () -> Bool
    let now: @MainActor () -> Bool
}
