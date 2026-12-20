import AppKit

/// The player's full screen, as VLC and IINA have it: the window over the whole screen, the camera housing's band
/// included, above the menu bar and the Dock, which are hidden. macOS's own full screen keeps the window below that band
/// and, with the menu bar set to stay shown, keeps the menu bar and the title bar over the video.
///
/// The window keeps its title bar, which the player makes see-through with its toolbar hidden (`PlayerWindowChrome`):
/// a window without one can't be key and gets no keys (Escape, Space). Its buttons come and go with the controls as in
/// a window, so the pointer at the top brings them; the zoom button leaves this full screen rather than entering macOS's.
/// While picture in picture is up the window drops to its own level, under the PiP window. Everything goes back as it
/// was when it leaves.
@MainActor
enum PlayerFullScreen {
    static let didChange = Notification.Name("PlayerFullScreenDidChange")

    private struct Saved {
        weak var window: NSWindow?
        let frame: NSRect
        let presentation: NSApplication.PresentationOptions
        let level: NSWindow.Level
        let zoomTarget: AnyObject?
        let zoomAction: Selector?
    }

    private static var saved: Saved?
    private static var observers: [NSObjectProtocol] = []
    private static var pictureInPicture = false
    /// Over the menu bar and the Dock.
    private static let overMenuBar = NSWindow.Level(rawValue: NSWindow.Level.mainMenu.rawValue + 1)

    /// Whether `window` is in the player's full screen.
    static func isOn(_ window: NSWindow?) -> Bool {
        guard let window, let saved else { return false }
        return saved.window === window
    }

    static func enter(_ window: NSWindow) {
        guard saved == nil, !window.styleMask.contains(.fullScreen), let screen = window.screen ?? NSScreen.main else { return }
        let zoom = window.standardWindowButton(.zoomButton)
        saved = Saved(
            window: window, frame: window.frame, presentation: NSApp.presentationOptions, level: window.level,
            zoomTarget: zoom?.target, zoomAction: zoom?.action
        )
        NSApp.presentationOptions = [.hideDock, .hideMenuBar]
        override(window)
        zoom?.target = ZoomButton.shared
        zoom?.action = #selector(ZoomButton.leave)
        let center = NotificationCenter.default
        observers = [NSApplication.didBecomeActiveNotification, NSApplication.didResignActiveNotification].map {
            center.addObserver(forName: $0, object: nil, queue: .main) { _ in
                MainActor.assumeIsolated { updateLevel() }
            }
        }
        // AppKit moves the window below the menu bar as it shows (the app inactive) and leaves it there as it hides
        // again: back over the whole screen once the move is done.
        observers += [NSWindow.didMoveNotification, NSWindow.didResizeNotification].map {
            center.addObserver(forName: $0, object: window, queue: .main) { _ in
                MainActor.assumeIsolated { fillScreenSoon() }
            }
        }
        observers.append(center.addObserver(forName: NSApplication.didChangeScreenParametersNotification, object: nil, queue: .main) { _ in
            MainActor.assumeIsolated { fillScreenSoon() }
        })
        updateLevel()
        window.makeKeyAndOrderFront(nil)
        NotificationCenter.default.post(name: didChange, object: window)
    }

    static func leave() {
        guard let saved else { return }
        self.saved = nil
        observers.forEach(NotificationCenter.default.removeObserver)
        observers = []
        NSApp.presentationOptions = saved.presentation
        guard let window = saved.window else { return }
        let zoom = window.standardWindowButton(.zoomButton)
        zoom?.target = saved.zoomTarget
        zoom?.action = saved.zoomAction
        window.level = saved.level
        window.setFrame(saved.frame, display: true)
        window.makeKeyAndOrderFront(nil)
        NotificationCenter.default.post(name: didChange, object: window)
    }

    /// Picture in picture opened or closed (`PictureInPicture`).
    static func pictureInPicture(_ active: Bool) {
        pictureInPicture = active
        updateLevel()
    }

    /// Over the menu bar while the app is in front and no PiP window is up; else at the window's own level, so other
    /// apps' windows and the PiP window go over it.
    private static func updateLevel() {
        guard let saved, let window = saved.window else { return }
        let level = NSApp.isActive && !pictureInPicture ? overMenuBar : saved.level
        if window.level != level { window.level = level }
        fillScreenSoon()
    }

    /// Over the whole screen while the app is in front, on the next pass: AppKit hides the menu bar, and moves the
    /// window, after the change that called this.
    private static func fillScreenSoon() {
        DispatchQueue.main.async {
            MainActor.assumeIsolated {
                guard let saved, let window = saved.window, NSApp.isActive, !pictureInPicture,
                      let screen = window.screen ?? NSScreen.main, window.frame != screen.frame
                else { return }
                window.setFrame(screen.frame, display: true)
            }
        }
    }

    /// The window the player is up in (`PlayerWindowChrome`), whose full screen is the player's.
    private static weak var playerWindow: NSWindow?
    private static var overridden: Set<ObjectIdentifier> = []

    /// The player is up in `window`, or no longer (nil): while it is, the window's own full screen (the green button,
    /// View → Enter Full Screen, Globe-F) is the player's.
    static func player(in window: NSWindow?) {
        if let window {
            playerWindow = window
            override(window)
        } else {
            playerWindow = nil
        }
    }

    /// Two of AppKit's own behaviours give way to the player's full screen, on the window's class, once per class; every
    /// other window keeps them. No public API changes either: `toggleFullScreen`, which the green button and the menu
    /// send, enters and leaves the player's full screen while the player is up; and `constrainFrameRect`, which keeps a
    /// titled window's title bar below the menu bar and the camera housing even with the menu bar hidden, lets the player's
    /// full screen frame stand (a window without a title bar can't be key).
    private static func override(_ window: NSWindow) {
        guard let cls = object_getClass(window), overridden.insert(ObjectIdentifier(cls)).inserted else { return }

        let toggle = #selector(NSWindow.toggleFullScreen(_:))
        if let method = class_getInstanceMethod(cls, toggle) {
            typealias Toggle = @convention(c) (NSWindow, Selector, Any?) -> Void
            let original = unsafeBitCast(method_getImplementation(method), to: Toggle.self)
            let block: @convention(block) (NSWindow, Any?) -> Void = { window, sender in
                let handled = MainActor.assumeIsolated { () -> Bool in
                    // macOS's own full screen, if the window is in it, is left as macOS's.
                    guard window === playerWindow, !window.styleMask.contains(.fullScreen) else { return false }
                    if isOn(window) { leave() } else { enter(window) }
                    return true
                }
                if !handled { original(window, toggle, sender) }
            }
            replace(method, on: cls, toggle, with: imp_implementationWithBlock(block))
        }

        let constrain = #selector(NSWindow.constrainFrameRect(_:to:))
        if let method = class_getInstanceMethod(cls, constrain) {
            typealias Constrain = @convention(c) (NSWindow, Selector, NSRect, NSScreen?) -> NSRect
            let original = unsafeBitCast(method_getImplementation(method), to: Constrain.self)
            let block: @convention(block) (NSWindow, NSRect, NSScreen?) -> NSRect = { window, rect, screen in
                MainActor.assumeIsolated { isOn(window) } ? rect : original(window, constrain, rect, screen)
            }
            replace(method, on: cls, constrain, with: imp_implementationWithBlock(block))
        }
    }

    /// An override on the class itself, or in place of the one it has.
    private static func replace(_ method: Method, on cls: AnyClass, _ selector: Selector, with implementation: IMP) {
        if !class_addMethod(cls, selector, implementation, method_getTypeEncoding(method)) {
            method_setImplementation(method, implementation)
        }
    }

    @MainActor
    private final class ZoomButton: NSObject {
        static let shared = ZoomButton()

        @objc func leave() {
            PlayerFullScreen.leave()
        }
    }
}
