import AppKit
import PlezyKit
import SwiftUI

/// Whether the app's buttons take the keyboard's focus on the Mac: always with the system's keyboard navigation on (System
/// Settings › Keyboard, off by default), whose focus on every control is AppKit's; with it off while the arrows move focus
/// (`ArrowFocus`), from the first arrow until a click or Tab, which stays macOS's: between the text fields and the lists.
@MainActor
@Observable
final class KeyFocus {
    static let shared = KeyFocus()

    /// The system's keyboard navigation, read again as the app comes to the front and with each arrow: ⌃F7 turns it on and
    /// off anywhere.
    fileprivate(set) var system = NSApp.isFullKeyboardAccessEnabled
    /// With it off, the arrows move focus.
    fileprivate(set) var arrows = false

    var active: Bool { system || arrows }

    fileprivate func readSystem() {
        let now = NSApp.isFullKeyboardAccessEnabled
        if system != now { system = now }
    }
}

/// A button or a row the arrows reach with the system's keyboard navigation off (`KeyFocus`), focused with the system's
/// ring as with it on. Space (and so Return, `ArrowFocus`) runs `press`, or clicks the control without one (a menu, a
/// switch).
struct ArrowFocusable: ViewModifier {
    var press: (() -> Void)?

    @Environment(\.isEnabled) private var enabled
    @FocusState private var focused: Bool
    @State private var refocusing = false

    func body(content: Content) -> some View {
        if KeyFocus.shared.system {
            // Not focusable around a button would take the system's focus from it.
            content
        } else {
            content
                .focusable(KeyFocus.shared.arrows && enabled, interactions: .edit)
                .onKeyPress(.space, phases: .down) { _ in
                    if let press { press() } else { ArrowFocus.clickFocused() }
                    return .handled
                }
                .focused($focused)
                .onChange(of: focused) { if focused { DispatchQueue.main.async(execute: keepInLoop) } }
        }
    }

    /// Focus given while the key view loop hasn't taken in this button (its page back from under another, a list's row made
    /// a button) stays with SwiftUI's own view, where the arrows have nothing to go from: given again, once, with the button
    /// in the loop.
    private func keepInLoop() {
        guard focused, !refocusing, let window = NSApp.keyWindow, let holder = window.firstResponder as? NSView, !holder.canBecomeKeyView else {
            refocusing = false
            return
        }
        window.recalculateKeyViewLoop()
        refocusing = true
        focused = false
        DispatchQueue.main.async {
            // Unless another view took it meanwhile.
            if NSApp.keyWindow === window, (window.firstResponder as? NSView)?.canBecomeKeyView != true {
                focused = true
            } else {
                refocusing = false
            }
        }
    }
}

/// The arrows' focus on a button (`arrowFocusButton`): set nearest the button, it leaves its look to the style set around it.
struct ArrowFocusButtonStyle: PrimitiveButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        Button(configuration).modifier(ArrowFocusable(press: configuration.trigger))
    }
}

/// The Mac's arrow keys (and so a controller's D-pad, `GamepadInput`) between the window's focusable views: an arrow
/// that no view in the window took (a text field's caret, a list's selection, the player's seek) comes up the window's
/// responder chain to this responder, which moves the keyboard's focus to the focusable view nearest the focused one that
/// way, as an iPad's keyboard focus does; with nothing focused, into the page (`enterPage`). It picks from the window's
/// key view loop, Tab's order. The view focus lands on, by an arrow or by Tab, scrolls into view: a row of cards follows
/// Tab to its View all card. Return that no view took (no default button, no text) presses the focused control, as Space
/// does: Return selects, as on the other desktops. With the system's keyboard navigation off it brings the app's buttons
/// into the loop itself (`KeyFocus`), and a click leaves no focus on them.
@MainActor
final class ArrowFocus: NSResponder {
    static let shared = ArrowFocus()

    private var observers: [NSObjectProtocol] = []
    private var monitor: Any?
    /// The page's view that had focus last.
    private weak var last: NSView?

    /// The player or Now Playing covers the window, whose keys are its own: the arrows bring no button under it into the
    /// loop, and find no page.
    var covered = false {
        didSet { if covered { endArrows(in: NSApp.keyWindow) } }
    }

    /// Puts the responder after each app window as it becomes key (and the key window now), and follows Tab and clicks:
    /// once, as the app starts.
    static func install() {
        shared.observers = [
            shared.followAppWindows(),
            NotificationCenter.default.addObserver(forName: NSApplication.didBecomeActiveNotification, object: nil, queue: .main) { _ in
                MainActor.assumeIsolated { KeyFocus.shared.readSystem() }
            },
            NotificationCenter.default.addObserver(forName: NSWindow.didBecomeKeyNotification, object: nil, queue: .main) { notification in
                // Delivered on the main queue.
                nonisolated(unsafe) let window = notification.object as? NSWindow
                MainActor.assumeIsolated {
                    if window?.sheetParent != nil { shared.endArrows(in: window) }
                }
            },
        ]
        shared.monitor = NSEvent.addLocalMonitorForEvents(matching: [.keyDown, .leftMouseDown]) { event in
            // On the main thread, before the event goes to its window, which moves focus on Tab: the focused view is
            // revealed once it has.
            nonisolated(unsafe) let event = event
            MainActor.assumeIsolated {
                if event.type == .leftMouseDown {
                    shared.clicked(event)
                } else if event.keyCode == tab, event.modifierFlags.isDisjoint(with: [.command, .control, .option]) {
                    shared.endArrows(in: event.window)
                    DispatchQueue.main.async { MainActor.assumeIsolated { revealFocus() } }
                }
            }
            return event
        }
    }

    private static let tab: UInt16 = 48

    /// The key window's focused view scrolled into view.
    private static func revealFocus() {
        guard let window = NSApp.keyWindow, let focused = window.firstResponder as? NSView,
              focused !== window.contentView else { return }
        reveal(focused, in: window)
    }

    override func keyDown(with event: NSEvent) {
        if event.keyCode == Self.return, event.modifierFlags.isDisjoint(with: [.command, .control, .option, .shift]),
           let window = event.window, let focused = window.firstResponder as? NSView, focused !== window.contentView,
           !(focused is NSText) {
            if !event.isARepeat {
                MacKey.space.post(down: true)
                MacKey.space.post(down: false)
            }
            return
        }
        guard let key = Self.arrow(event), let window = event.window, move(key, in: window) else {
            return super.keyDown(with: event)
        }
    }

    private static let `return`: UInt16 = 36

    /// Clicks the control under the focused view: AppKit's own (a switch, a pop-up menu), else as the mouse does, past the
    /// event monitors (`clicked`). Once the key press is over, as a menu keeps the click until it closes, and only while the
    /// view still has focus.
    static func clickFocused() {
        guard let window = NSApp.keyWindow, let focused = window.firstResponder as? NSView, focused.canBecomeKeyView else { return }
        DispatchQueue.main.async {
            guard NSApp.keyWindow === window, window.firstResponder === focused else { return }
            click(focused, in: window)
        }
    }

    private static func click(_ view: NSView, in window: NSWindow) {
        guard let content = window.contentView, let root = content.superview else { return }
        let place = frame(of: view, beside: sidebar(in: content))
        let middle = NSPoint(x: place.midX, y: content.bounds.height - place.midY)
        if let control = content.hitTest(root.convert(middle, from: nil)) as? NSControl {
            control.performClick(nil)
            return
        }
        for type in [NSEvent.EventType.leftMouseDown, .leftMouseUp] {
            let event = NSEvent.mouseEvent(
                with: type, location: middle, modifierFlags: [], timestamp: ProcessInfo.processInfo.systemUptime,
                windowNumber: window.windowNumber, context: nil, eventNumber: 0, clickCount: 1, pressure: 1
            )
            if let event { window.sendEvent(event) }
        }
    }

    /// An arrow key without ⌘, ⌃, ⌥ or ⇧ (its numeric pad and function flags are the arrows' own).
    private static func arrow(_ event: NSEvent) -> InputKey? {
        guard event.modifierFlags.isDisjoint(with: [.command, .control, .option, .shift]) else { return nil }
        return switch event.keyCode {
        case 126: .up
        case 125: .down
        case 123: .left
        case 124: .right
        default: nil
        }
    }

    /// Focus into the key window's page, from the sidebar (Right, Return) or from nowhere: onto the view that had it last,
    /// else the first one of the leading column (a page's Play before its episodes), of those on screen in what the page
    /// scrolls (its header's controls are above). False where the page has none.
    func enterPage() -> Bool {
        guard let window = NSApp.keyWindow, let content = window.contentView else { return false }
        beginArrows(in: window)
        let sidebar = Self.sidebar(in: content)
        let all = Self.focusable(in: content).filter { view in !(sidebar.map(view.isDescendant) ?? false) }
        let scrolled = all.filter { $0.enclosingScrollView != nil }
        let page = Self.page(in: content, beside: sidebar)
        let shown = (scrolled.isEmpty ? all : scrolled).map { (view: $0, frame: Self.frame(of: $0, beside: sidebar)) }
            .filter { $0.frame.intersects(page) }
        let whole = shown.filter { page.contains($0.frame) }
        let mirrored = InterfaceLocale.shared.isRightToLeft(tag: T.shared.locale)
        let first = (whole.isEmpty ? shown : whole).min { a, b in
            let (near, far) = mirrored ? (b.frame.maxX, a.frame.maxX) : (a.frame.minX, b.frame.minX)
            return abs(near - far) > 1 ? near < far : a.frame.minY < b.frame.minY
        }
        guard let target = shown.first(where: { $0.view === last }) ?? first else { return false }
        return focus(target.view, in: window)
    }

    /// The window beside the sidebar, its y down from the top.
    private static func page(in content: NSView, beside sidebar: NSView?) -> CGRect {
        guard let sidebar else { return content.bounds }
        let side = frame(of: sidebar, beside: nil)
        let (start, end) = side.midX < content.bounds.midX ? (side.maxX, content.bounds.maxX) : (0, side.minX)
        return CGRect(x: start, y: 0, width: end - start, height: content.bounds.height)
    }

    private func focus(_ view: NSView, in window: NSWindow) -> Bool {
        guard window.makeFirstResponder(view) else { return false }
        Self.reveal(view, in: window)
        if let content = window.contentView, !(Self.sidebar(in: content).map(view.isDescendant) ?? false) { last = view }
        return true
    }

    /// The sidebar beside the page, while it shows.
    private static func sidebar(in view: NSView) -> NSView? {
        let items = ((view as? NSSplitView)?.delegate as? NSSplitViewController)?.splitViewItems ?? []
        if let item = items.first(where: { $0.behavior == .sidebar }) { return item.isCollapsed ? nil : item.viewController.view }
        return view.subviews.lazy.compactMap(sidebar).first
    }

    private static func focusable(in view: NSView) -> [NSView] {
        view.isHidden ? [] : (view.canBecomeKeyView ? [view] : []) + view.subviews.flatMap(focusable)
    }

    /// The key view loop takes in the page's buttons, those made since the last key too (AppKit does so by itself only for
    /// Tab); with the system's keyboard navigation off they take focus from here on.
    private func beginArrows(in window: NSWindow) {
        KeyFocus.shared.readSystem()
        if !KeyFocus.shared.active {
            KeyFocus.shared.arrows = true
            window.contentView?.layoutSubtreeIfNeeded()
        }
        window.recalculateKeyViewLoop()
    }

    /// The buttons take no focus from here on, before an event at hand reaches `window`: a click, Tab, a sheet opening, the
    /// page covered.
    private func endArrows(in window: NSWindow?) {
        guard KeyFocus.shared.arrows else { return }
        KeyFocus.shared.arrows = false
        window?.contentView?.layoutSubtreeIfNeeded()
    }

    /// A click takes the arrows' focus off the button that had it, and one on the page takes the sidebar's, where the page
    /// (a text field) takes none itself: the arrows then move on the page.
    private func clicked(_ event: NSEvent) {
        guard !covered, let window = event.window, window.sheetParent == nil, let content = window.contentView else { return }
        if KeyFocus.shared.arrows {
            if window.firstResponder is NSView, !(window.firstResponder is NSText) { window.makeFirstResponder(nil) }
            endArrows(in: window)
        } else if let sidebar = Self.sidebar(in: content), !sidebar.bounds.contains(sidebar.convert(event.locationInWindow, from: nil)) {
            DispatchQueue.main.async {
                guard let focused = window.firstResponder as? NSView, focused.isDescendant(of: sidebar) else { return }
                window.makeFirstResponder(nil)
            }
        }
    }

    /// Focus onto the key view loop's view nearest the focused view toward `key`; false where there is none. A view
    /// out of sight in a scrolled row or page counts: focused, it scrolls into view, as with Tab. With nothing focused,
    /// into the page.
    private func move(_ key: InputKey, in window: NSWindow) -> Bool {
        if !covered { beginArrows(in: window) }
        // A page whose focused button went leaves the keys in SwiftUI's own view, which takes no focus.
        guard let focused = window.firstResponder as? NSView, focused.canBecomeKeyView else {
            return !covered && enterPage()
        }
        let sidebar = window.contentView.flatMap(Self.sidebar)
        let inSidebar = { (view: NSView) in sidebar.map(view.isDescendant) ?? false }
        let from = Self.frame(of: focused, beside: sidebar)
        var loop: [NSView] = []
        var next = focused.nextValidKeyView
        while let view = next, view !== focused, loop.count < 1000 {
            loop.append(view)
            next = view.nextValidKeyView
        }
        let toward = loop.compactMap { view -> (view: NSView, frame: CGRect, distance: CGFloat)? in
            let to = Self.frame(of: view, beside: sidebar)
            guard !to.isEmpty, let distance = key.focusDistance(from: from, to: to) else { return nil }
            return (view, to, distance)
        }
        let nearest: (NSView, CGRect, CGFloat)?
        if key == .left || key == .right, !inSidebar(focused), let content = window.contentView {
            // Along the row, else to a column beside this one (a show's episodes and its Play), else, on its side, into the
            // sidebar.
            let page = Self.page(in: content, beside: sidebar)
            let beside = toward.filter { !inSidebar($0.view) }
            nearest = beside.filter { $0.frame.minY < from.maxY && $0.frame.maxY > from.minY }.min { $0.distance < $1.distance }
                ?? beside.filter { page.contains($0.frame) }.min { $0.distance < $1.distance }
            if nearest == nil, !covered, let sidebar, (page.minX > 0) == (key == .left), let list = Self.focusable(in: sidebar).first {
                return focus(list, in: window)
            }
        } else {
            nearest = toward.min { $0.distance < $1.distance }
        }
        guard let target = nearest?.0 else { return false }
        return focus(target, in: window)
    }

    /// Scrolls every scroll view whose content holds the view's place (a row of cards, then the page) to show it whole,
    /// with room around it for its focus ring and what goes with it (a card's title under its artwork), and its width
    /// again to each side: a lazy row makes its next card only once that card comes into view, and Tab and the arrows
    /// reach only the cards it has made.
    private static func reveal(_ view: NSView, in window: NSWindow) {
        guard let content = window.contentView else { return }
        let rect = view.convert(view.bounds, to: nil)
        var found: [NSScrollView] = []
        Self.scrollViews(in: content, into: &found)
        for scroll in found {
            guard let document = scroll.documentView else { continue }
            let place = document.convert(rect, from: nil)
            guard document.bounds.contains(place) else { continue }
            let room = place.insetBy(dx: -(place.width + revealMargin), dy: -revealMargin)
            document.scrollToVisible(room.intersection(document.bounds))
        }
    }

    private static let revealMargin: CGFloat = 48

    private static func scrollViews(in view: NSView, into found: inout [NSScrollView]) {
        if let scroll = view as? NSScrollView { found.append(scroll) }
        for subview in view.subviews where !subview.isHidden {
            scrollViews(in: subview, into: &found)
        }
    }

    /// The view's frame in the window, its y down from the top as the screen reads. A page's scroll view that reaches under
    /// the sidebar with no inset for it lays its content beside the sidebar, but SwiftUI's focusable views in it as though
    /// it started under it: these are moved over as far.
    private static func frame(of view: NSView, beside sidebar: NSView?) -> CGRect {
        var rect = view.convert(view.bounds, to: nil)
        let window = view.window?.contentView?.bounds ?? .zero
        if let sidebar, !view.isDescendant(of: sidebar), let clip = view.superview as? NSClipView, clip.contentInsets.left == 0 {
            let side = sidebar.convert(sidebar.bounds, to: nil)
            let start = clip.convert(clip.bounds, to: nil).minX
            if side.midX < window.midX, start < side.maxX { rect.origin.x += side.maxX - start }
        }
        return CGRect(x: rect.minX, y: window.height - rect.maxY, width: rect.width, height: rect.height)
    }
}
