#if os(macOS)
import AppKit
#elseif os(iOS)
import UIKit
#endif
import XCTest

/// What every Plezy UI test shares: launching the app (the product, or a DEBUG `--dev` session), finding controls by
/// accessibility identifier (the Compose UI's probe names: `nav.home`, `home.screen`), and screenshots kept in the
/// result bundle.
@MainActor
class PlezyUITestCase: XCTestCase {
    lazy var app = XCUIApplication()
    private var shots = 0

    /// Where the run's test servers answer: `PLEZY_TEST_HOST`, passed as `TEST_RUNNER_PLEZY_TEST_HOST`, else this machine.
    nonisolated static let testHost = ProcessInfo.processInfo.environment["PLEZY_TEST_HOST"].flatMap { $0.isEmpty ? nil : $0 } ?? "127.0.0.1"
    nonisolated static let testJellyfin = "http://\(testHost):28096"
    nonisolated static let testEmby = "http://\(testHost):28097"
    /// A video played by its address, with no sign-in: the test Jellyfin's Codec Numbered Chapters (420 s).
    nonisolated static let testVideo = "\(testJellyfin)/Videos/53a72229cd0ed5cfd0cb5f9a1b251a35/stream?static=true"
    nonisolated static let testPlex = "http://\(testHost):32400"
    /// The fake Seerr and the fake trackers; `/run/<id>` on each is a run of its own.
    nonisolated static let testSeerr = "http://\(testHost):28099"
    nonisolated static let testTrackers = "http://\(testHost):28100"

    /// The media server a test signs in to, as `--dev-server` takes it (`<kind>=<user>:<password>@<url>`):
    /// `PLEZY_DEV_SERVER`, else the test Jellyfin's administrator.
    nonisolated static let testServer = ProcessInfo.processInfo.environment["PLEZY_DEV_SERVER"].flatMap { $0.isEmpty ? nil : $0 }
        ?? "jellyfin=maestro:maestro@\(testJellyfin)"

    #if os(iOS)
    /// Starts every test with the device upright: the simulator keeps the orientation a test turned it to (the player's
    /// landscape on a phone, an iPad's wide layout) into the tests after it, in its run and the next. On iPad without
    /// XCUIDevice's wait for the apps in front (`turnWithoutWaiting`): the last test's app is still there, and the
    /// animation its turns can leave counted as running made the wait last 60 s. This test's launch replaces that app.
    nonisolated override func setUp() {
        super.setUp()
        MainActor.assumeIsolated {
            if UIDevice.current.userInterfaceIdiom != .pad {
                XCUIDevice.shared.orientation = .portrait
            } else if let problem = Self.turnWithoutWaiting(.portrait) {
                XCTFail(problem)
            }
        }
    }
    #elseif os(macOS)
    /// The crash alerts closed as they came up during the running test (`closeCrashAlertsMidTest`).
    private(set) static var crashAlertsClosed = 0

    /// Closes a crash alert that comes up during the test before the test's next action (`closeCrashAlertsMidTest`):
    /// XCUITest asks its interruption monitors when another app's alert is up as it acts, on the main thread.
    nonisolated override func setUp() {
        super.setUp()
        MainActor.assumeIsolated { Self.crashAlertsClosed = 0 }
        addUIInterruptionMonitor(withDescription: "a crash alert") { _ in MainActor.assumeIsolated { Self.closeCrashAlertsMidTest() } }
    }

    /// Closes the crash alerts on the screen (`closeCrashAlerts`), counting them in `crashAlertsClosed`, and gives the
    /// app under test the front back; whether one was up.
    @discardableResult
    static func closeCrashAlertsMidTest() -> Bool {
        guard closeCrashAlerts() else { return false }
        crashAlertsClosed += 1
        XCUIApplication().activate()
        return true
    }
    #endif

    /// Puts back the test server's watch state of the items the class's launches played (`WatchStateRestore`).
    nonisolated override class func tearDown() {
        MainActor.assumeIsolated {
            for failure in WatchStateRestore.restoreAll() { XCTFail(failure) }
        }
        super.tearDown()
    }

    #if os(macOS)
    /// Drags the window's bottom edge `points` down (up when negative), and waits for the page to lay out again: from
    /// just outside the edge, on it, then from the bottom trailing corner, until one takes.
    func resizeWindow(by points: CGFloat) {
        let window = app.windows.firstMatch
        let before = window.frame.height
        let grips: [(CGVector, CGVector)] = [
            (CGVector(dx: 0.5, dy: 1), CGVector(dx: 0, dy: 2)),
            (CGVector(dx: 0.5, dy: 1), CGVector(dx: 0, dy: -1)),
            (CGVector(dx: 1, dy: 1), CGVector(dx: -6, dy: -6)),
        ]
        for (corner, offset) in grips where abs(window.frame.height - before) < 1 {
            let grip = window.coordinate(withNormalizedOffset: corner).withOffset(offset)
            grip.click(forDuration: 0.5, thenDragTo: grip.withOffset(CGVector(dx: 0, dy: points)), withVelocity: .slow, thenHoldForDuration: 0.5)
            Thread.sleep(forTimeInterval: 1)
        }
        if abs(window.frame.height - before - points) > 40 { fail("the window went from \(before) to \(window.frame.height), not \(points) points") }
    }
    #endif

    /// Launches the product, as a user starts the app.
    func launchProduct() {
        launch([])
    }

    /// Launches a `--dev` session (an in-memory database), with this device's `settings` (`--dev-setting
    /// <key>=<value>`, e.g. `enable_hardware_decoding=false`) after the run's own (`harnessSettings`), in `languages` (most
    /// preferred first: `["fr"]`) where given, else the run's (`languages`), and with `arguments` (DEBUG builds' launch
    /// arguments) last. The test server's watch state of the item it plays (`--dev-play`) starts at `seconds` into the
    /// item (its start by default) in the class's first test, and in any later one that names its `seconds`, and goes
    /// back as it was when the class ends (`WatchStateRestore`).
    func launchDev(settings: [String] = [], languages: [String]? = nil, arguments extra: [String] = [], playFrom seconds: Int = 0) {
        var arguments = ["--dev"]
        for setting in Self.harnessSettings + settings { arguments += ["--dev-setting", setting] }
        if let failure = WatchStateRestore.keep(extra, from: seconds) { fail(failure) }
        launch(arguments + extra, languages: languages)
    }

    /// A new account of the test server (`testServer`, an administrator's), on which nothing is played or picked but
    /// what the test does, deleted as the test ends: tests running at the same time, on other platforms too, share no
    /// state on it.
    func newAccount() throws -> MediaBrowserTestAccount {
        let account = try MediaBrowserTestAccount.create(on: Self.testServer)
        addTeardownBlock { @MainActor in
            // No progress report of the app's, and no watch state written back, once the account is gone.
            self.app.terminate()
            for failure in WatchStateRestore.restoreAll() { XCTFail(failure) }
            try account.remove()
        }
        return account
    }

    /// Launches the app signed in as a new account of the test server (`newAccount`), readied by `prepare`, with
    /// `arguments` after it.
    func launchAsNewAccount(settings: [String] = [], _ arguments: [String], prepare: (MediaBrowserTestAccount) throws -> Void = { _ in }) throws {
        executionTimeAllowance = 600
        let account = try newAccount()
        try prepare(account)
        launchDev(settings: settings, arguments: ["--dev-server", account.spec] + arguments)
    }

    /// Device settings every `--dev` launch of the run starts with: `PLEZY_DEV_SETTINGS` (`enable_hdr=false`, a run
    /// with HDR output off), passed as `TEST_RUNNER_PLEZY_DEV_SETTINGS`, split at spaces. A test's own settings come
    /// after them and win.
    static var harnessSettings: [String] {
        (ProcessInfo.processInfo.environment["PLEZY_DEV_SETTINGS"] ?? "").split(separator: " ").map(String.init)
    }

    /// Changes a device setting of the running `--dev` session, as `--dev-setting` sets one at the launch (`spec`,
    /// `<key>=<value>`: `offline=true`): opens `plezy://dev-setting?<spec>` in the app under test (`openFromOutside`),
    /// which applies it at once (DEBUG builds' `AppModel.followDevLink`).
    func changeDevSetting(_ spec: String) {
        guard let query = spec.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed),
              let url = URL(string: "plezy://dev-setting?\(query)") else {
            return fail("no dev-setting link for '\(spec)'")
        }
        openFromOutside(url)
    }

    /// Opens `url` in the running app under test through the system, as a link opened elsewhere (a browser, another
    /// app) reaches it: `XCUIApplication.open` launches the app again with it, which ends a dev session. On the Mac it
    /// goes to the running app's own bundle by path (the latest launched), since a Mac may have other builds registered
    /// for the app's scheme; the tests run the Debug build, whose bundle ID on the Mac is com.edde746.plezy.dev
    /// (project.yml).
    func openFromOutside(_ url: URL) {
        #if os(macOS)
        let running = NSRunningApplication.runningApplications(withBundleIdentifier: "com.edde746.plezy.dev")
            .max { ($0.launchDate ?? .distantPast) < ($1.launchDate ?? .distantPast) }
        guard let bundle = running?.bundleURL else {
            return fail("no running app to send \(url.scheme ?? "the") link to")
        }
        NSWorkspace.shared.open([url], withApplicationAt: bundle, configuration: NSWorkspace.OpenConfiguration())
        #else
        XCUIDevice.shared.system.open(url)
        #endif
    }

    /// The languages the app starts with: `PLEZY_LANGUAGE`'s (a tag, or a list most preferred first such as
    /// en-US,es-US, passed as `TEST_RUNNER_PLEZY_LANGUAGE`), else English: the labels the tests look for are English,
    /// and a simulator takes its languages from the Mac it runs on.
    static var languages: [String] {
        let environment = ProcessInfo.processInfo.environment["PLEZY_LANGUAGE"] ?? ""
        return environment.isEmpty ? ["en"] : environment.split(separator: ",").map(String.init)
    }

    /// Launches the app with `arguments` in `languages` (default: the run's, `Self.languages`), stopping the test at its
    /// first failure. On the Mac, AppKit would take unknown arguments' values for documents to open and open no window,
    /// and would restore the window as the last run left it, so each launch ignores the saved state and opens the window
    /// at `launchWindowFrame`, with no crash alert over it (`closeCrashAlerts`). With `PLEZY_MUTE=1` (passed as
    /// `TEST_RUNNER_PLEZY_MUTE` for a run on the Mac someone works at) the player starts muted (`-mpvMute YES`); with
    /// `PLEZY_CLOCK=24` the app's clock is a 24-hour one, whatever the device's.
    func launch(_ arguments: [String], languages: [String]? = nil) {
        continueAfterFailure = false
        // The app starts with the languages as the system's, its region the first one's. A 24-hour clock is the locale's
        // hour cycle, as the system keeps its 24-Hour Time switch.
        let languages = languages ?? Self.languages
        let clock24 = ProcessInfo.processInfo.environment["PLEZY_CLOCK"] == "24"
        var arguments = arguments + [
            "-AppleLanguages", "(\(languages.joined(separator: ",")))",
            "-AppleLocale", languages[0].replacingOccurrences(of: "-", with: "_") + (clock24 ? "@hours=h23" : ""),
        ]
        if clock24 { arguments += ["-AppleICUForce24HourTime", "YES"] }
        if ProcessInfo.processInfo.environment["PLEZY_MUTE"] == "1" { arguments += ["-mpvMute", "YES"] }
        #if os(macOS)
        Self.closeCrashAlerts()
        app.launchArguments = [
            "-NSTreatUnknownArgumentsAsOpen", "NO", "-ApplePersistenceIgnoreState", "YES",
            "-NSWindow Frame main", Self.launchWindowFrame,
        ] + arguments
        #else
        app.launchArguments = arguments
        #endif
        #if os(iOS)
        let opensPlayer = arguments.contains("--dev-play") || arguments.contains("--url")
        waitForAnimations(!(UIDevice.current.userInterfaceIdiom == .pad && opensPlayer))
        #endif
        app.launch()
    }

    #if os(iOS)
    /// Whether XCTest waits for the app's animations to end before and after each action, besides its main run loop
    /// going idle (`XCUIApplication`'s private `idleAnimationWaitEnabled`, on by default). Off on iPad for a launch that
    /// opens the player as the session starts (`--dev-play`, `--url`): XCTest's first look at the app then falls while
    /// the player's cover comes up, and makes SwiftUI give each of the floating tab bar's tabs its accessibility label
    /// and identifier, for each of which the bar rebuilds its items with an animation. The cover, done meanwhile, takes
    /// the bar out of the window, and those animations never end: nothing moves and the app's main thread is idle, but
    /// XCTest counts them as running and waited 60 s for them before each action. Off too once a long press has opened a
    /// context menu on a row the list also drags (Manage libraries' rows on iPad): the press lifts the row for a drag
    /// first, and the menu taking over leaves UIKit's lift animator paused (`_UIDragSourceLiftEffect`, its animations on
    /// a view of no size outside the window's bounds) until the next touch, which XCTest counts as an animation running.
    /// And off once the iPad has turned (`turn(to:)`): in the turn's animations, now and then one gets
    /// `animationDidStart:` twice and `animationDidStop:finished:` once (a scroll edge effect's, the floating tab bar's,
    /// the sidebar's scroll indicator's, a different one each time), so XCTest counts one animation running for good
    /// though none is. The keyboard's coming up on iPad does the same now and then (a scrolled screen's scroll edge
    /// effect's, the keyboard's own placeholder view's), so it's off too once a tab that shows the keyboard is picked
    /// (Search, in ShellChromeTests). Each test launches the app anew, so this lasts the test. A launch's tests wait for
    /// what they need themselves.
    func waitForAnimations(_ wait: Bool) {
        let setter = NSSelectorFromString("setIdleAnimationWaitEnabled:")
        guard app.responds(to: setter) else {
            return fail("XCUIApplication has no idleAnimationWaitEnabled any more: iPad's player launches wait 60 s per action")
        }
        app.setValue(wait, forKey: "idleAnimationWaitEnabled")
    }

    /// The app's window as wide as the screen: its first window can be an empty one (the iPad's is 0 × 0).
    var screenFrame: CGRect {
        app.windows.allElementsBoundByIndex.map(\.frame).max { $0.width < $1.width } ?? .zero
    }

    /// Turns the device to `orientation`. On iPad XCTest no longer waits for the app's animations after it
    /// (`waitForAnimations`), and the turn goes without the wait XCUIDevice's own turn ends with (`turnWithoutWaiting`):
    /// instead the app's window takes the orientation's shape and the turn's animation (0.4 s) gets its time. A window
    /// held to its orientation (the player's rotation lock) keeps its shape, which the test checks where it matters.
    func turn(to orientation: UIDeviceOrientation) {
        guard UIDevice.current.userInterfaceIdiom == .pad else {
            XCUIDevice.shared.orientation = orientation
            return
        }
        waitForAnimations(false)
        if let problem = Self.turnWithoutWaiting(orientation) { return fail(problem) }
        guard app.state == .runningForeground, orientation.isPortrait || orientation.isLandscape else { return }
        _ = waitUntil(3) { (self.screenFrame.width > self.screenFrame.height) == orientation.isLandscape }
        Thread.sleep(forTimeInterval: 1)
    }

    /// Turns the device to `orientation` as XCUIDevice does, through XCTest's daemon (`deviceEventAndStateInterface`'s
    /// `updateDeviceOrientation:completion:`), but without the wait XCUIDevice's turn ends with: for every app in front
    /// to go idle with its animations ended, whatever their `idleAnimationWaitEnabled`, so the animation an iPad's turn
    /// can leave counted as running (`waitForAnimations`) made the test's next turn, or the next test's `setUp`, wait 60
    /// s. What went wrong, or nil.
    static func turnWithoutWaiting(_ orientation: UIDeviceOrientation) -> String? {
        let device = XCUIDevice.shared
        let getter = NSSelectorFromString("deviceEventAndStateInterface")
        let update = NSSelectorFromString("updateDeviceOrientation:completion:")
        guard device.responds(to: getter), let interface = device.perform(getter)?.takeUnretainedValue() as? NSObject,
              interface.responds(to: update) else {
            return "XCUIDevice has no deviceEventAndStateInterface's updateDeviceOrientation:completion: any more: "
                + "an iPad's turns wait 60 s"
        }
        typealias Completion = @Sendable @convention(block) (Bool, NSError?) -> Void
        typealias Update = @convention(c) (NSObject, Selector, Int, @escaping Completion) -> Void
        let done = XCTestExpectation(description: "the device turned")
        let outcome = TurnOutcome()
        let call = unsafeBitCast(interface.method(for: update), to: Update.self)
        call(interface, update, orientation.rawValue) { turned, error in
            if !turned { outcome.error = error ?? NSError(domain: "turn", code: 0) }
            done.fulfill()
        }
        guard XCTWaiter().wait(for: [done], timeout: 30) == .completed else { return "the device never turned" }
        return outcome.error.map { "the device didn't turn: \($0)" }
    }

    /// What XCTest's daemon answered a turn (`turnWithoutWaiting`), set on the queue it answers on before the waiter
    /// reads it.
    private final class TurnOutcome: @unchecked Sendable {
        var error: NSError?
    }
    #endif

    #if os(macOS)
    /// Closes the "quit unexpectedly" alerts on the Mac's screen, and whether one showed. One that a crashed simulator
    /// app (another run's) or an earlier launch left, or that comes up during a test, covers the window, takes the test's
    /// clicks and shows in its screenshots; it also takes the front from the app, which closes an open menu.
    /// UserNotificationCenter shows a simulator app's, Problem Reporter a Mac app's; launchd starts either again for
    /// the next alert.
    @discardableResult
    static func closeCrashAlerts() -> Bool {
        let alerts = ["com.apple.UserNotificationCenter", "com.apple.ProblemReporter"]
            .flatMap { NSRunningApplication.runningApplications(withBundleIdentifier: $0) }
        let pids = Set(alerts.map(\.processIdentifier))
        let showing = !pids.isDisjoint(with: onScreenWindowOwners())
        alerts.forEach { $0.forceTerminate() }
        // Off the screen before the test goes on, so the front goes back to the app.
        if showing { _ = waitUntil(5) { pids.isDisjoint(with: onScreenWindowOwners()) } }
        return showing
    }

    /// The processes with a window on the screen.
    private static func onScreenWindowOwners() -> Set<pid_t> {
        let windows = CGWindowListCopyWindowInfo(.optionOnScreenOnly, kCGNullWindowID) as? [[String: Any]] ?? []
        return Set(windows.compactMap { $0[kCGWindowOwnerPID as String] as? pid_t })
    }

    /// The window's frame at every launch: the app's size (1280×720, the scene's `defaultSize`) in the middle of the main
    /// display's area for windows. It is the window's saved frame as AppKit writes it (`NSWindow Frame main`, the
    /// window scene's id: x y width height from the display's bottom left, then the display without the menu bar), passed
    /// as an argument, which AppKit reads before the app's saved defaults.
    private static var launchWindowFrame: String {
        let screen = NSScreen.screens[0]
        let visible = screen.visibleFrame
        let display = screen.frame
        return "\(Int(visible.midX - 640)) \(Int(visible.midY - 360)) 1280 720 "
            + "\(Int(display.minX)) \(Int(display.minY)) \(Int(display.width)) \(Int(visible.maxY - display.minY))"
    }
    #endif

    #if os(macOS)
    /// Skips a test of the Mac's keyboard focus unless the system's keyboard navigation is on (System Settings ›
    /// Keyboard › Keyboard navigation, `defaults write -g AppleKeyboardUIMode -int 2`: Tab and the arrows reach every
    /// control). AppKit reads it from the user's global preferences alone, which a test's sandbox can't write.
    func requireKeyboardNavigation() throws {
        guard NSApplication.shared.isFullKeyboardAccessEnabled else {
            throw XCTSkip("the Mac's keyboard navigation is off (defaults write -g AppleKeyboardUIMode -int 2)")
        }
    }

    /// What has the keyboard's focus: its accessibility identifier, else its role (`AXWindow`), else `none`, as the app's
    /// debug probe reads it (`app.keyboardFocus`). XCUITest's `hasKeyboardFocus` can't tell on macOS 27: every row of
    /// the sidebar reports it whatever has focus, and a SwiftUI view made focusable (a card, the player's timeline)
    /// never does.
    var keyboardFocus: String {
        let probe = element("app.keyboardFocus")
        guard probe.exists, probe.label.hasPrefix("focus=") else { return "none" }
        return String(probe.label.dropFirst("focus=".count))
    }
    #endif

    #if os(iOS)
    /// Presses the control `id` (its smallest element of that identifier) 1 pt inside `edge` of Apple's 44 pt touch
    /// target around what it draws (`touchTarget`), so the press lands past the drawn shape. A point that is also inside
    /// the target of one of `neighbours` belongs to both: it is not pressed, and the call returns false. Logged as
    /// "touch target <id>: drawn <frame> target <frame>".
    @discardableResult
    func pressTouchTargetEdge(_ id: String, _ edge: CGRectEdge, neighbours: [String] = []) -> Bool {
        guard let (drawn, target) = touchTarget(id) else { fail("no frame for \(id)"); return false }
        print("touch target \(id): drawn \(drawn) target \(target)")
        let point = switch edge {
        case .minYEdge: CGPoint(x: target.midX, y: target.minY + 1)
        case .maxYEdge: CGPoint(x: target.midX, y: target.maxY - 1)
        case .minXEdge: CGPoint(x: target.minX + 1, y: target.midY)
        case .maxXEdge: CGPoint(x: target.maxX - 1, y: target.midY)
        @unknown default: CGPoint(x: target.midX, y: target.midY)
        }
        if let shared = neighbours.first(where: { element($0).exists && touchTarget($0)?.target.contains(point) == true }) {
            print("touch target \(id): \(point) is in \(shared)'s too, not pressed")
            return false
        }
        app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: point.x, dy: point.y)).tap()
        return true
    }

    /// The frame `id` draws (its smallest element of that identifier) and Apple's 44 pt touch target around it: the
    /// drawn frame grown all round by as much as brings its shorter side to 44 pt (a 36 pt chip's 4 pt, a 32 pt
    /// button's 6 pt).
    func touchTarget(_ id: String) -> (drawn: CGRect, target: CGRect)? {
        require(id, timeout: 30, id)
        let frames = app.descendants(matching: .any).matching(identifier: id).allElementsBoundByIndex.map(\.frame)
            .filter { !$0.isEmpty }
        guard let drawn = frames.min(by: { $0.width * $0.height < $1.width * $1.height }) else { return nil }
        let slop = max(0, (44 - min(drawn.width, drawn.height)) / 2)
        return (drawn, drawn.insetBy(dx: -slop, dy: -slop))
    }
    #endif

    /// The element with accessibility identifier `id`, of any type.
    func element(_ id: String) -> XCUIElement {
        app.descendants(matching: .any).matching(identifier: id).firstMatch
    }

    /// Waits for `id` to exist; fails the test with `what` (and a screenshot and the element tree) when it doesn't.
    @discardableResult
    func require(_ id: String, timeout: TimeInterval = 20, _ what: String) -> XCUIElement {
        let found = element(id)
        if !found.exists(within: timeout) { fail("\(what): no \(id) after \(Int(timeout)) s") }
        return found
    }

    #if os(macOS)
    /// The Mac player's list sheet `name` opens as tall as its rows: up to six show whole between its title and Close.
    /// The rows are in the element tree even while the list has no height to show them in, and reading single elements
    /// lays the sheet out again, so this reads one snapshot, before anything else reads the open sheet.
    func requireRowsShown(_ name: String) {
        var frames: [String: CGRect] = [:]
        func collect(_ node: any XCUIElementSnapshot) {
            if !node.identifier.isEmpty { frames[node.identifier] = node.frame }
            node.children.forEach(collect)
        }
        guard let window = try? app.windows.firstMatch.snapshot() else { return fail("no snapshot of the \(name) sheet's window") }
        collect(window)
        guard let title = frames["player.list.title"], let close = frames["player.menu.close"] else { return fail("the \(name) sheet has no title or no Close") }
        let rows = frames.filter { $0.key.hasPrefix("player.menu.item.") }
        guard rows.count <= 6 else { return }
        let hidden = rows.filter { $0.value.minY < title.maxY - 0.5 || $0.value.maxY > close.minY + 0.5 }.keys.sorted()
        if rows.isEmpty || !hidden.isEmpty {
            fail("the \(name) sheet hides \(hidden) of \(rows.count) rows: its list has \(Int(title.maxY)) to \(Int(close.minY)) pt")
        }
    }
    #endif

    /// Search's result titled `title`. Its label is the title, then the server and the library it is in; an episode's or
    /// a season's is its show's title, then which one it is, and then those two.
    func searchResult(titled title: String) -> XCUIElement {
        let label = NSRegularExpression.escapedPattern(for: title) + "(, [^,]+){0,2}"
        return app.descendants(matching: .any)
            .matching(NSPredicate(format: "identifier BEGINSWITH 'search.result.' AND label MATCHES %@", label)).firstMatch
    }

    #if !os(tvOS)
    /// Waits for Search's field: on iPhone the system's search field (`searchable`), docked in the tab bar while Search's
    /// tab is picked (picked again where the app started on it), elsewhere the header row's `search.field`; fails the
    /// test with `what` when it doesn't show.
    @discardableResult
    func requireSearchField(timeout: TimeInterval = 20, _ what: String = "the search field") -> XCUIElement {
        #if os(iOS)
        if UIDevice.current.userInterfaceIdiom == .phone {
            let field = app.searchFields.firstMatch
            if !field.exists(within: 3), element("nav.search").exists { element("nav.search").tap() }
            if !field.exists(within: timeout) { fail("\(what): no search field after \(Int(timeout)) s") }
            return field
        }
        #endif
        return require("search.field", timeout: timeout, what)
    }
    #endif

    #if !os(tvOS)
    /// Taps (on the Mac clicks) a menu entry `target` once the menu has finished presenting: hittable with the same
    /// frame twice, half a second apart. A tap while the system menu still grows lands on no entry and leaves it open.
    func tapSettled(_ target: XCUIElement) {
        var last = CGRect.null
        let settled = waitUntil(10, every: 0.5) {
            let frame = target.frame
            defer { last = frame }
            return target.isHittable && frame == last
        }
        if !settled { fail("\(target.identifier) never settles hittable: \(target.frame)") }
        #if os(macOS)
        target.click()
        #else
        target.tap()
        #endif
    }
    #endif

    /// Closes the open sheet `sheet` as a user does: its Close (`closeId`) where it shows one (iPad, a full-height sheet,
    /// the Mac), else a drag down from its bar (an iPhone's resizable sheet, which has the grabber and no Close); the
    /// remote's Menu on Apple TV.
    func dismissSheet(_ sheet: XCUIElement, close closeId: String) {
        #if os(tvOS)
        XCUIRemote.shared.press(.menu)
        #else
        let close = element(closeId)
        if close.exists(within: 2), close.isHittable {
            #if os(macOS)
            close.click()
            #else
            close.tap()
            #endif
            return
        }
        #if os(iOS)
        // The sheet's content starts under its bar: 24 pt above it is the bar, which drags the sheet.
        let bar = sheet.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0)).withOffset(CGVector(dx: 0, dy: -24))
        bar.press(forDuration: 0.1, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.98)))
        #else
        fail("the sheet \(sheet.identifier) shows no \(closeId)")
        #endif
        #endif
    }

    /// A screenshot of the app (or of `source`; on the Mac its window), kept in the result bundle as `NN name` (numbered
    /// in the order taken), and beside it the app's element tree as `NN name.tree.txt` (two shots' trees compare their
    /// controls). On iPhone and iPad a landscape screen comes from the simulator in its portrait
    /// pixels: the shot is turned to the device's orientation. A `settled` one is taken once the screen has come to rest
    /// (an animation over, the artwork in): two captures half a second apart alike, or after 5 s of a screen that keeps
    /// moving.
    func shot(_ name: String, of source: (any XCUIScreenshotProviding)? = nil, settled: Bool = false) {
        shots += 1
        #if os(macOS)
        // The pointer off the window's buttons, whose hover popover (the green button's Move & Resize) would cover the
        // shot: parked at the window's foot, mid-width, over no control's chrome.
        if source == nil, app.windows.firstMatch.exists {
            app.windows.firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.6, dy: 0.995)).hover()
            Thread.sleep(forTimeInterval: 0.5)
        }
        let screen: any XCUIScreenshotProviding = source ?? app.windows.firstMatch
        #elseif os(iOS)
        let screen: any XCUIScreenshotProviding = source ?? XCUIScreen.main
        #else
        let screen: any XCUIScreenshotProviding = source ?? app
        #endif
        var screenshot = screen.screenshot()
        if settled {
            let deadline = Date(timeIntervalSinceNow: 5)
            var last: [UInt8]
            var pixels = Self.pixels(of: screenshot)
            repeat {
                last = pixels
                Thread.sleep(forTimeInterval: 0.5)
                screenshot = screen.screenshot()
                pixels = Self.pixels(of: screenshot)
            } while pixels != last && Date.now < deadline
        }
        #if os(iOS)
        let attachment = XCTAttachment(image: Self.upright(screenshot.image))
        #else
        let attachment = XCTAttachment(screenshot: screenshot)
        #endif
        attachment.name = String(format: "%02d %@", shots, name)
        attachment.lifetime = .keepAlways
        add(attachment)
        if app.state == .runningForeground {
            let tree = XCTAttachment(string: app.debugDescription)
            tree.name = String(format: "%02d %@.tree.txt", shots, name)
            tree.lifetime = .keepAlways
            add(tree)
        }
    }

    /// The open menu shot as `name`: on the Mac the screen (a menu is a window of its own, which may reach past the
    /// app's window, and the pointer stays where it is, off the menu's entries), elsewhere as `shot` takes it.
    func shotOfMenu(_ name: String, settled: Bool = false) {
        #if os(macOS)
        shot(name, of: XCUIScreen.main, settled: settled)
        #else
        shot(name, settled: settled)
        #endif
    }

    /// `screenshot`'s pixels drawn at a quarter of their size, to compare; only those in `part` of it (its unit square).
    /// Empty when it can't be read.
    static func pixels(of screenshot: XCUIScreenshot, in part: CGRect = CGRect(x: 0, y: 0, width: 1, height: 1)) -> [UInt8] {
        #if os(macOS)
        let image = screenshot.image.cgImage(forProposedRect: nil, context: nil, hints: nil)
        #else
        let image = screenshot.image.cgImage
        #endif
        guard let image, let crop = image.cropping(to: CGRect(
            x: Int(part.minX * CGFloat(image.width)), y: Int(part.minY * CGFloat(image.height)),
            width: Int(part.width * CGFloat(image.width)), height: Int(part.height * CGFloat(image.height))
        )) else { return [] }
        let width = crop.width / 4, height = crop.height / 4
        var pixels = [UInt8](repeating: 0, count: width * height * 4)
        let drawn = pixels.withUnsafeMutableBytes { buffer -> Bool in
            guard let context = CGContext(
                data: buffer.baseAddress, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width * 4,
                space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
            ) else { return false }
            context.draw(crop, in: CGRect(x: 0, y: 0, width: width, height: height))
            return true
        }
        return drawn ? pixels : []
    }

    #if os(iOS)
    /// The open menu's button `label` (an entry with a second line counts by its first, after a comma), brought into
    /// the menu's view: nil unless it comes within 5 s or the menu's list, scrolled through, holds it.
    func scrolledMenuEntry(_ label: String) -> XCUIElement? {
        // An iPhone's menu holds only the entries it shows, so one not in the tree yet is
        // brought in by dragging the menu's list, the narrowest list on the screen (the screen's own span it), half its
        // view at a time: up, as far as the list's foot (where a drag stops moving its entries), for one below, then
        // down for one above (a menu opened again keeps its scroll, at the foot after a pick there). An iPad's menu
        // holds them all. An entry in the tree but out of the menu's view (a submenu opened scrolled) is dragged to the
        // view's middle. Slow drags held at their end: a swipe flings the list on a
        // page or more, from one end past an entry in the middle (the options' HDR) to the other, or back and forth
        // over it, never stopping with it in view.
        let match = app.buttons.matching(NSPredicate(format: "label == %@ OR label BEGINSWITH %@", label, "\(label),")).firstMatch
        let phone = UIDevice.current.userInterfaceIdiom == .phone
        let found = match.exists(within: 5)
        guard found || phone, let menu = app.collectionViews.allElementsBoundByIndex
            .filter({ $0.exists && $0.frame.width < app.frame.width }).min(by: { $0.frame.width < $1.frame.width }) else {
            return found ? match : nil
        }
        // A phone's menu in landscape shows less than its list's frame says: the list runs on below the menu's platter
        // (a fifth of it on an iPhone 17, a fifteenth on the Duo), and a tap there lands beside the menu and closes it.
        // What shows is the platter: the tallest plain element at the list's top and leading edge, as wide and shorter
        // (over half as tall: not the menu's header). An iPad's menu shows its whole list.
        let list = menu.frame
        var platter = list
        if let tree = try? app.snapshot() {
            var nodes = [tree]
            var tallest = list.height / 2
            while let node = nodes.popLast() {
                nodes += node.children
                let frame = node.frame
                let edge = abs(frame.minX - list.minX) < 0.5 && abs(frame.minY - list.minY) < 0.5 && abs(frame.width - list.width) < 0.5
                if node.elementType == .other, edge, frame.height < list.height, frame.height > tallest {
                    tallest = frame.height
                    platter = frame
                }
            }
        }
        // A list whose entries all lie on the platter doesn't scroll, and a drag across it picks the entry it ends on
        // (a menu takes a press dragged over its entries as a pick, closing it: the iPhone Duo's speed menu): its tree
        // holds every entry, so one not found isn't in the menu.
        var rows: [CGRect] = []
        var nodes = (try? menu.snapshot()).map { [$0] } ?? []
        while let node = nodes.popLast() {
            nodes += node.children
            if node.elementType == .button { rows.append(node.frame) }
        }
        if !rows.isEmpty, rows.allSatisfy({ $0.minY >= platter.minY - 0.5 && $0.maxY <= platter.maxY + 0.5 }) {
            return found ? match : nil
        }
        let view = platter.insetBy(dx: 0, dy: 8)
        // Moves the list's entries up by `distance` points (down for a negative one) from the view's middle.
        func drag(_ distance: CGFloat) {
            let distance = max(-view.height * 0.8, min(view.height * 0.8, distance))
            let start = app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: view.midX, dy: view.midY + distance / 2))
            start.press(forDuration: 0.05, thenDragTo: start.withOffset(CGVector(dx: 0, dy: -distance)), withVelocity: .slow, thenHoldForDuration: 0.3)
            // The list's scroll settles before its entries are compared.
            Thread.sleep(forTimeInterval: 0.5)
        }
        // Where the list's entries lie: the same after a drag its end stopped.
        let entries = { (try? menu.snapshot().children.map(\.frame)) ?? [] }
        var downTheList = true
        for _ in 0..<16 {
            guard match.exists else {
                let before = entries()
                drag(downTheList ? view.height / 2 : -view.height / 2)
                if !match.exists, entries() == before {
                    // The list's end: up the list from here; both ends met, the menu doesn't hold it.
                    if !downTheList { return nil }
                    downTheList = false
                }
                continue
            }
            // In view where it lies whole inside the menu's list (UIKit reports no hittability for an entry scrolled out
            // of the list: asking throws). Read once it holds still: the menu opening moves it.
            var frame = match.frame
            for _ in 0..<10 {
                Thread.sleep(forTimeInterval: 0.2)
                guard match.exists, match.frame != frame else { break }
                frame = match.frame
            }
            if frame.height > 0, frame.minY >= view.minY, frame.maxY <= view.maxY { return match }
            drag(frame.midY - view.midY)
        }
        return match.exists ? match : nil
    }
    #endif

    #if os(iOS)
    /// `image` as the device shows it: a portrait-shaped capture of a landscape screen turned a quarter.
    static func upright(_ image: UIImage) -> UIImage {
        let orientation = XCUIDevice.shared.orientation
        guard orientation.isLandscape, let cgImage = image.cgImage, cgImage.height > cgImage.width else { return image }
        // The capture is the landscape screen turned a quarter counterclockwise (landscape left) or clockwise.
        let turned = UIImage(cgImage: cgImage, scale: image.scale, orientation: orientation == .landscapeLeft ? .left : .right)
        let format = UIGraphicsImageRendererFormat()
        format.scale = image.scale
        return UIGraphicsImageRenderer(size: turned.size, format: format).image { _ in turned.draw(at: .zero) }
    }
    #endif

    /// The system's back button of the page on top (`BackButton`): in its navigation bar, or in the column iOS 27.1
    /// lays along the screen's side (the iPhone Duo), where no navigation bar holds it.
    var backButton: XCUIElement { app.buttons.matching(identifier: "BackButton").firstMatch }

    /// `button` sits in the column iOS 27.1 lays along the screen's trailing side (the iPhone Duo) rather than in a
    /// navigation bar: past the window's middle.
    func inColumn(_ button: XCUIElement) -> Bool { button.frame.minX > app.windows.firstMatch.frame.midX }

    /// The part of the window beside the tabs where they stand one under another along a side (the column iOS 27.1 lays
    /// along the iPhone Duo's screen, which the content runs under; the Mac's and iPad's sidebar), else the whole window:
    /// where a drag or a tap reaches the content. One under another: their middles less than half the narrower apart, as
    /// the Mac's sidebar profile is a little wider than the sidebar's rows.
    var besideVerticalBar: CGRect {
        let window = app.windows.firstMatch.frame
        guard element("nav.home").exists, element(lastTab).exists else { return window }
        let home = element("nav.home").frame, last = element(lastTab).frame
        guard abs(home.midX - last.midX) < min(home.width, last.width) / 2 else { return window }
        let bar = home.union(last)
        return bar.midX > window.midX
            ? CGRect(x: window.minX, y: window.minY, width: bar.minX - window.minX, height: window.height)
            : CGRect(x: bar.maxX, y: window.minY, width: window.maxX - bar.maxX, height: window.height)
    }

    /// The identifier of the tabs' last destination: Settings', on Apple TV Search's, on iPhone the running profile's
    /// tab and on the Mac the sidebar's profile, whose menus hold Settings.
    var lastTab: String {
        #if os(macOS)
        return "nav.profile"
        #elseif os(tvOS)
        return "nav.search"
        #else
        #if os(iOS)
        if UIDevice.current.userInterfaceIdiom == .phone { return "nav.profile" }
        #endif
        return "nav.settings"
        #endif
    }

    #if os(macOS)
    /// Settings picked in the chrome: the sidebar's running profile's menu's entry `label` (Settings' name in the
    /// language the app runs in), the sidebar having no Settings row. AppKit's open menu isn't in the accessibility tree:
    /// the entry is picked by typing its title, as its menus take.
    func pickSettings(_ label: String = "Settings") {
        require("nav.profile", "the sidebar's profile").click()
        sleep(1)
        app.typeText(label)
        app.typeKey(.return, modifierFlags: [])
    }
    #endif

    #if !os(tvOS)
    func showDownloads() { showTab("nav.downloads", "Downloads") }

    /// Shows Downloads or Explore (`id`, named `label`) from the chrome: its tab or sidebar row; beside Live TV, iPhone's
    /// profile menu entry and iPad's sidebar (opened from the floating tab bar), whose bar leaves it out.
    func showTab(_ id: String, _ label: String) {
        let row = element(id)
        #if os(iOS)
        if !(row.exists && row.isHittable) {
            if UIDevice.current.userInterfaceIdiom == .phone {
                return pickProfileEntry(label)
            }
            let sidebar = app.buttons["ToggleSideBar"]
            if sidebar.exists(within: 5) { sidebar.tap() }
        }
        require(id, timeout: 10, "\(label) in the chrome").tap()
        #else
        require(id, timeout: 30, "\(label) in the sidebar").click()
        #endif
    }
    #endif

    /// The running profile's item reads as offline (its value), where its chrome shows it: iPhone's profile tab, the
    /// sidebar's profile (iPad's while its sidebar shows, the Mac's).
    var profileReadsOffline: Bool {
        let profile = element("nav.profile")
        return profile.exists && profile.value as? String == "Offline"
    }

    /// Holds the device offline (`offline=true`) and waits for the offline chrome: Home leaves it, and the running
    /// profile's item, where it shows, reads as offline.
    func goOffline() {
        changeDevSetting("offline=true")
        if !element("nav.home").waitForNonExistence(timeout: 30) { return fail("Home stays in the chrome offline") }
        if element("nav.profile").exists, !waitUntil(10, { self.profileReadsOffline }) { fail("the profile's item doesn't read as offline") }
    }

    /// Lets the device back online and waits for the online chrome: Home back in it, the profile's item no longer
    /// offline.
    func goOnline() {
        changeDevSetting("offline=false")
        require("nav.home", timeout: 30, "Home in the chrome back online")
        if !waitUntil(10, { !self.profileReadsOffline }) { fail("the profile's item still reads as offline back online") }
    }

    #if !os(tvOS)
    /// Opens the running profile's menu: iPhone's profile tab; the sidebar's profile on the Mac, and on iPad, whose
    /// sidebar shows for it where it is hidden. Returns true when it showed iPad's sidebar (`closeProfileSidebar`).
    @discardableResult
    func openProfileMenu() -> Bool {
        #if os(macOS)
        require("nav.profile", "the sidebar's profile").click()
        // Lets the menu open.
        sleep(1)
        return false
        #else
        let profile = element("nav.profile")
        let sidebar = UIDevice.current.userInterfaceIdiom == .pad && !(profile.exists && profile.isHittable)
        if sidebar {
            if !sidebarToggle.exists(within: 5) { fail("the tab bar's sidebar button") }
            sidebarToggle.tap()
        }
        require("nav.profile", timeout: 10, "the running profile's item").tap()
        return sidebar
        #endif
    }

    #if os(iOS)
    /// iPad's floating tab bar's button that shows its sidebar, and the sidebar's that hides it.
    private var sidebarToggle: XCUIElement {
        app.buttons.matching(NSPredicate(format: "label CONTAINS[c] 'sidebar'")).firstMatch
    }
    #endif

    /// Hides iPad's sidebar again where `openProfileMenu` showed it (`shown`).
    func closeProfileSidebar(_ shown: Bool) {
        #if os(iOS)
        if shown, sidebarToggle.exists(within: 5) { sidebarToggle.tap() }
        #endif
    }

    /// Offline: picks Reconnect, the first entry of the running profile's menu (`openProfileMenu`), and waits until the
    /// attempt ends, saying how it went (its message announced: the toast goes again in seconds).
    func reconnectFromProfileMenu() {
        let announcements = require("app.announcements", "the announcements probe")
        let before = announcements.label
        let sidebar = openProfileMenu()
        #if os(macOS)
        // AppKit's open menu isn't in the accessibility tree: its entry is picked by typing its title.
        app.typeText("Reconnect")
        app.typeKey(.return, modifierFlags: [])
        #else
        require("offline.reconnect", timeout: 5, "the profile menu's Reconnect").tap()
        #endif
        if !waitUntil(60, { announcements.label != before }) { fail("Reconnect says nothing of how it went") }
        closeProfileSidebar(sidebar)
    }
    #endif

    #if os(iOS)
    /// Settings picked in the chrome: its tab, on iPhone the profile tab's menu's entry `label` (Settings' name in the
    /// language the app runs in).
    func pickSettings(_ label: String = "Settings") {
        guard UIDevice.current.userInterfaceIdiom == .phone else { return revealTab("nav.settings").tap() }
        pickProfileEntry(label)
    }

    /// Picks iPhone's profile tab's menu's entry `label`.
    private func pickProfileEntry(_ label: String) {
        require("nav.profile", "the profile's tab").tap()
        let entry = app.buttons.matching(NSPredicate(format: "label == %@ AND identifier == ''", label)).firstMatch
        if !entry.exists(within: 5) { return fail("the profile menu has no entry '\(label)'") }
        entry.tap()
    }

    /// The chrome's tab `id` (`nav.home`), shown whole where a tap reaches it. iPad's floating tab bar scrolls when its
    /// tabs don't fit (Explore's or a picked library's tab with the others), past its ends a Previous Page or Next Page
    /// button: these page it until the tab shows clear of both.
    func revealTab(_ id: String) -> XCUIElement {
        let tab = element(id)
        if UIDevice.current.userInterfaceIdiom == .pad {
            let pages = ["Previous Page", "Next Page"].map {
                app.buttons.matching(NSPredicate(format: "label == %@ AND identifier == ''", $0)).firstMatch
            }
            let whole = { tab.exists && tab.isHittable && !pages.contains { $0.exists && $0.frame.intersects(tab.frame) } }
            for page in pages {
                for _ in 0..<4 where !whole() && page.exists && page.isHittable {
                    page.tap()
                    _ = waitUntil(2, whole)
                }
            }
        }
        return require(id, "the chrome's \(id)")
    }

    /// The top of the floating tab bar: its Home button's top edge.
    func tabBarTop() -> CGFloat {
        require("nav.home", "the tab bar").frame.minY
    }

    /// Skips unless the app lays its tabs out as a bar along the foot of the window (Home and the last tab side by side
    /// in its lower half), the premise of the floating tab bar's checks: a vertical rail (iPhone Duo) has no foot to clear.
    func requireBottomTabBar() throws {
        let home = require("nav.home", "the tab bar").frame
        let last = require(lastTab, "the tab bar's last tab").frame
        let window = app.windows.firstMatch.frame
        if abs(home.midY - last.midY) > home.height / 2 || home.midY < window.midY {
            throw XCTSkip("the tabs aren't a bar at the window's foot (Home at \(home), the last tab at \(last))")
        }
    }

    /// Drags along the window at height `y` (the window's points) from `from` to `to` of the width beside the vertical bar
    /// (`besideVerticalBar`): a row scrolled sideways, never a drag that starts on the bar. Held at its end, the row stops
    /// there; `fling` lets it run on.
    func dragSideways(atY y: CGFloat, from: CGFloat, to: CGFloat, fling: Bool = false) {
        let area = besideVerticalBar
        let origin = app.coordinate(withNormalizedOffset: .zero)
        let start = origin.withOffset(CGVector(dx: area.minX + area.width * from, dy: y))
        let end = origin.withOffset(CGVector(dx: area.minX + area.width * to, dy: y))
        start.press(forDuration: 0.05, thenDragTo: end, withVelocity: fling ? .fast : .default, thenHoldForDuration: fling ? 0 : 0.3)
    }

    /// Scrolls `container` to its end, then fails with `what` where a text of it lies under the floating tab bar: a
    /// screen's content ends clear of the bar. The swipes go to `container`: the app's own swipe misses the screen's
    /// scroll in landscape.
    func requireEndClearsTabBar(_ container: XCUIElement, _ what: String) {
        let window = app.windows.firstMatch.frame
        var last: [CGRect] = []
        for _ in 0..<20 {
            let frames = container.staticTexts.allElementsBoundByIndex.map(\.frame)
            if frames == last { break }
            last = frames
            container.swipeUp()
            // The swipe's momentum ends before the frames are compared again.
            Thread.sleep(forTimeInterval: 0.5)
        }
        let top = tabBarTop()
        let under = container.staticTexts.allElementsBoundByIndex.filter { text in
            let frame = text.frame
            return frame.minX < window.maxX && frame.maxX > window.minX && frame.maxY > top + 1 && frame.minY < window.maxY
        }
        if let text = under.first {
            fail("\(what): '\(text.label)' at \(text.frame) lies under the tab bar (its top at \(top)) at the end of the scroll")
        }
    }

    /// Scrolls `container` back to its top, then up until `target` lies wholly in the window above the floating tab
    /// bar, at most `limit` short drags, and returns it; fails with `what` where it never does.
    @discardableResult
    func scrollClearOfTabBar(_ target: XCUIElement, in container: XCUIElement, limit: Int = 12, _ what: String) -> XCUIElement {
        for _ in 0..<6 { container.swipeDown() }
        let window = app.windows.firstMatch.frame
        for _ in 0..<limit {
            let frame = target.frame
            if target.exists, frame.minY >= window.minY, frame.maxY <= tabBarTop() { return target }
            container.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.6))
                .press(forDuration: 0.05, thenDragTo: container.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.45)))
            // The drag's scroll settles before the frame is read again.
            Thread.sleep(forTimeInterval: 0.5)
        }
        fail("\(what): \(target.identifier) at \(target.frame) never comes clear of the tab bar (its top at \(tabBarTop()))")
        return target
    }

    /// Fails with `what` unless the navigation bar is `height` tall (its height at the page's top) and names the page
    /// (`title`) just when the page's hero title (`hero`) has gone under it: a detail page names itself in its hero,
    /// and the system's bar takes its name once the hero's is under the bar; the bar keeps its height at every scroll
    /// position, so nothing under it moves as the page scrolls. A window whose Back is in iOS 27.1's vertical bar (the
    /// iPhone Duo's) has no navigation bar over the page to check.
    func requireSteadyBar(_ title: String, hero: XCUIElement, height: CGFloat, _ what: String) {
        let bar = app.navigationBars.firstMatch
        guard bar.exists, !inColumn(backButton) else { return }
        let named = hero.exists && hero.frame.maxY <= bar.frame.maxY
        if named, !bar.staticTexts[title].exists(within: 3) { fail("\(what): the bar doesn't name the page \(title)") }
        if !named, bar.staticTexts[title].exists { fail("\(what): the bar shows \(title) over the page's own") }
        if abs(bar.frame.height - height) > 0.5 { fail("\(what): the bar is \(bar.frame.height) tall, not \(height)") }
    }

    /// From the page's top, drags the page until its hero title (`hero`) has just gone under the navigation bar and
    /// holds it there: `anchor` (an element under the hero) stays where the drag left it and the bar keeps its height,
    /// naming the page (`title`) once the hero is under it (`requireSteadyBar`). Returns the bar's height.
    @discardableResult
    func requireSteadyScroll(_ title: String, hero: XCUIElement, anchor: XCUIElement, _ what: String) -> CGFloat {
        let bar = app.navigationBars.firstMatch
        let height = bar.exists ? bar.frame.height : 0
        requireSteadyBar(title, hero: hero, height: height, "\(what) at its top")
        let distance = hero.frame.maxY - (bar.exists ? bar.frame.maxY : 0) + 24
        let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.75))
        start.press(forDuration: 0.1, thenDragTo: start.withOffset(CGVector(dx: 0, dy: -distance)), withVelocity: .slow, thenHoldForDuration: 0.5)
        let settled = anchor.frame
        Thread.sleep(forTimeInterval: 1)
        if anchor.frame != settled { fail("\(what): the page moved from \(settled) to \(anchor.frame) past its title") }
        requireSteadyBar(title, hero: hero, height: height, "\(what) past its title")
        return height
    }
    #endif

    /// Every button and menu VoiceOver reaches in `container` (itself where it is one) has a name it reads: letters or
    /// digits, not "button". VoiceOver reads a button as one element, so what XCUITest lists inside one (iOS draws a
    /// `Menu` as a named button around an unnamed one) is part of it, not a button of its own. On iOS the system's
    /// accessibility audit also finds no element without a description on the screen.
    func requireSpokenNames(in container: XCUIElement, _ what: String) {
        #if os(iOS)
        var issues: [String] = []
        do {
            try app.performAccessibilityAudit(for: .sufficientElementDescription) { issue in
                issues.append("\(issue.compactDescription): id '\(issue.element?.identifier ?? "")' at \(issue.element?.frame ?? .zero)")
                return true
            }
        } catch {
            return fail("\(what): the accessibility audit failed: \(error)")
        }
        if !issues.isEmpty { return fail("\(what): \(issues.joined(separator: "; "))") }
        #endif
        guard let root = try? container.snapshot() else { return fail("\(what): no \(container.identifier) to read") }
        var buttons: [any XCUIElementSnapshot] = []
        func collect(_ node: any XCUIElementSnapshot) {
            if node.elementType == .button || node.elementType == .menuButton {
                buttons.append(node)
            } else {
                node.children.forEach(collect)
            }
        }
        collect(root)
        if buttons.isEmpty { return fail("\(what): no buttons") }
        for button in buttons where !button.label.contains(where: { $0.isLetter || $0.isNumber }) || button.label.lowercased() == "button" {
            return fail("\(what): a button VoiceOver can't name: id '\(button.identifier)', label '\(button.label)' at \(button.frame)")
        }
    }

    #if os(tvOS)
    /// Checks that the focused `element`'s title keeps its glyphs apart from the platter under them: at least a
    /// hundredth of the title's pixels differ from its background by a third of the luminance range (white on white:
    /// none; a short code in dark type: some 3 %). The title is the element's first text, else (a button whose text is
    /// its label) the middle of the element itself, away from its corners and whatever shows around its platter.
    func requireReadable(_ element: XCUIElement, _ what: String) {
        let frame = element.frame
        let texts = app.staticTexts.allElementsBoundByIndex.filter { !$0.label.isEmpty && frame.contains($0.frame) }
        let title = texts.min(by: { ($0.frame.minY, $0.frame.minX) < ($1.frame.minY, $1.frame.minX) })
        guard var image = (title ?? element).screenshot().image.cgImage else { return fail("\(what): no screenshot") }
        if title == nil {
            let middle = CGRect(x: image.width / 4, y: image.height / 4, width: image.width / 2, height: image.height / 2)
            image = image.cropping(to: middle) ?? image
        }
        let pixels = Self.luminances(of: image)
        var counts = [Int](repeating: 0, count: 256)
        for pixel in pixels { counts[Int(pixel)] += 1 }
        let background = counts.indices.max { counts[$0] < counts[$1] } ?? 0
        let share = Double(pixels.reduce(0) { $0 + (abs(Int($1) - background) > 85 ? 1 : 0) }) / Double(max(pixels.count, 1))
        XCTAssertGreaterThan(share, 0.01, "\(what)'s title \"\((title ?? element).label)\" readable focused: \(share) of its pixels stand out")
    }

    /// Fails unless focus shows on `focused`, which holds it, beside `resting`, a control of its kind without focus:
    /// their pixels' mean luminances lie at least a quarter of the range apart, as a control the focus turns white
    /// gives (a focus drawn only as a lift and a dark shadow, on a dark screen, moved it by a few hundredths).
    func requireFocusShows(on focused: XCUIElement, beside resting: XCUIElement, _ what: String) {
        guard focused.exists, resting.exists else { return fail("\(what): no element to compare") }
        // The focus look's animation ends first.
        Thread.sleep(forTimeInterval: 0.5)
        let lit = Self.meanLuminance(of: focused), unlit = Self.meanLuminance(of: resting)
        XCTAssertGreaterThan(abs(lit - unlit), 0.25, "\(what) shows its focus: mean luminance \(lit) focused, \(unlit) without")
    }

    /// The mean luminance of `element`'s pixels, 0 (black) to 1 (white).
    private static func meanLuminance(of element: XCUIElement) -> Double {
        guard let image = element.screenshot().image.cgImage else { return 0 }
        let pixels = luminances(of: image)
        return Double(pixels.reduce(0) { $0 + Int($1) }) / Double(max(pixels.count, 1) * 255)
    }

    /// `image`'s pixels' luminances, 0 to 255.
    private static func luminances(of image: CGImage) -> [UInt8] {
        let width = image.width, height = image.height
        var pixels = [UInt8](repeating: 0, count: width * height)
        guard let context = CGContext(
            data: &pixels, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width,
            space: CGColorSpaceCreateDeviceGray(), bitmapInfo: CGImageAlphaInfo.none.rawValue
        ) else { return [] }
        context.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
        return pixels
    }
    #endif

    /// In `place` of the window's shot, the contrast ratio (WCAG's, of relative luminances) of the pixel standing out
    /// most from the place's ground (its most common luminance), kept as `<what> contrast`; nil, failed, without a shot.
    func contrast(in place: CGRect, _ what: String) -> Double? {
        guard let values = luminances(in: place, what) else { return nil }
        var counts = [Int](repeating: 0, count: 256)
        for value in values { counts[Int((value * 255).rounded())] += 1 }
        let ground = Double(counts.indices.max { counts[$0] < counts[$1] } ?? 0) / 255
        let ratio = values.map { (max($0, ground) + 0.05) / (min($0, ground) + 0.05) }.max() ?? 1
        keep(ratio, ground: ground, what)
        return ratio
    }

    /// `ratio` and the `ground` it was taken against, kept as `<what> contrast`.
    func keep(_ ratio: Double, ground: Double, _ what: String) {
        let note = XCTAttachment(string: String(format: "%.2f:1 (ground %.4f)", ratio, ground))
        note.name = "\(what) contrast"
        note.lifetime = .keepAlways
        add(note)
    }

    /// The relative luminances of `place` in the window's shot; nil, failed, without one. The window is the first with a
    /// frame: an iPad can list an empty one first.
    func luminances(in place: CGRect, _ what: String) -> [Double]? {
        let window = app.windows.allElementsBoundByIndex.first { !$0.frame.isEmpty } ?? app.windows.firstMatch
        #if os(macOS)
        let screenshot = window.screenshot().image.cgImage(forProposedRect: nil, context: nil, hints: nil)
        #else
        let screenshot = window.screenshot().image.cgImage
        #endif
        guard let image = screenshot else {
            fail("no shot of the \(what)")
            return nil
        }
        let scale = CGFloat(image.width) / window.frame.width
        let pixels = place.offsetBy(dx: -window.frame.minX, dy: -window.frame.minY)
            .applying(CGAffineTransform(scaleX: scale, y: scale)).integral
        guard let crop = image.cropping(to: pixels) else {
            fail("the \(what)'s place \(place) is off the window")
            return nil
        }
        return Self.relativeLuminances(of: crop)
    }

    /// `image`'s pixels' relative luminances (WCAG's, from sRGB), 0 (black) to 1 (white).
    private static func relativeLuminances(of image: CGImage) -> [Double] {
        let width = image.width, height = image.height
        var bytes = [UInt8](repeating: 0, count: width * height * 4)
        guard let context = CGContext(
            data: &bytes, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width * 4,
            space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
        ) else { return [] }
        context.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
        func linear(_ byte: UInt8) -> Double {
            let value = Double(byte) / 255
            return value <= 0.04045 ? value / 12.92 : pow((value + 0.055) / 1.055, 2.4)
        }
        return stride(from: 0, to: bytes.count, by: 4).map {
            0.2126 * linear(bytes[$0]) + 0.7152 * linear(bytes[$0 + 1]) + 0.0722 * linear(bytes[$0 + 2])
        }
    }

    /// A text's words: a Mac's text reads as its value, elsewhere as its label.
    func text(_ element: XCUIElement) -> String {
        element.label.isEmpty ? (element.value as? String ?? "") : element.label
    }

    #if !os(tvOS)
    /// Opens Downloads' Sync rules: Downloads from the chrome unless it shows, then its Sync rules button, pressed again
    /// while the screen still settles and drops it.
    func openSyncRules() {
        if !element("downloads.screen").exists(within: 10) { showDownloads() }
        require("downloads.screen", timeout: 60, "the Downloads screen")
        let button = require("downloads.syncRules", timeout: 20, "Downloads' Sync rules")
        let screen = element("syncRules.screen")
        for _ in 0..<3 where !screen.exists {
            sleep(1)
            press(button)
            _ = screen.exists(within: 5)
        }
        if !screen.exists { fail("Sync rules doesn't open from Downloads") }
    }
    #endif

    // MARK: - The player's probes

    /// A probe's reading: its value, else (the Mac reports no plain element's value) its label.
    func reading(_ probe: XCUIElement) -> String {
        guard let found = try? probe.snapshot() else { return "absent" }
        if let value = found.value as? String, !value.isEmpty { return value }
        return found.label
    }

    /// The player's state probe (`player.state`: `firstFrame=…; performance=…; zoom=…; sleep=…; extend=…; osd=…`).
    var stateReading: String { reading(element("player.state")) }

    /// The state probe's field `key`.
    func state(_ key: String) -> String {
        stateReading.components(separatedBy: "; ").first { $0.hasPrefix("\(key)=") }.map { String($0.dropFirst(key.count + 1)) } ?? ""
    }

    /// The player's position in seconds (`player.livePosition`: `position=12.3`).
    func livePosition() -> Double {
        Double(reading(element("player.livePosition")).dropFirst("position=".count)) ?? -1
    }

    #if os(macOS)
    /// The player's controls brought up by the pointer moving over the video (a hover where it already rests is no move).
    func hoverControls() {
        let video = element("player.video")
        for _ in 0..<3 where state("controls") == "false" || !element("player.playPause").exists {
            video.coordinate(withNormalizedOffset: CGVector(dx: 0.3, dy: 0.3)).hover()
            video.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).hover()
            _ = waitUntil(3) { state("controls") == "true" && element("player.playPause").exists }
        }
    }

    /// The pointer's place at `point` of the screen, in the app's window.
    func pointer(at point: CGPoint) -> XCUICoordinate {
        let window = app.windows.firstMatch
        return window.coordinate(withNormalizedOffset: .zero)
            .withOffset(CGVector(dx: point.x - window.frame.minX, dy: point.y - window.frame.minY))
    }
    #endif

    // MARK: - Presses and focus

    /// Clicks `element` on macOS, taps it on iOS.
    func press(_ element: XCUIElement) {
        #if os(macOS)
        element.click()
        #elseif os(iOS)
        element.tap()
        #endif
    }

    #if os(tvOS)
    /// The element that has focus.
    var focusedElement: XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "hasFocus == true")).firstMatch
    }

    var focusedId: String { (try? focusedElement.snapshot())?.identifier ?? "nothing" }

    /// Presses the remote's `button`, then waits for the focus engine to settle (the focused frame read the same twice).
    func pressAndSettle(_ button: XCUIRemote.Button) {
        XCUIRemote.shared.press(button)
        var last: CGRect??
        _ = waitUntil(3) {
            let frame = (try? focusedElement.snapshot())?.frame
            defer { last = .some(frame) }
            return last == .some(frame)
        }
    }

    /// Presses `button` until the focused element matches `found`, at most `limit` times.
    func moveFocus(with button: XCUIRemote.Button, limit: Int, _ what: String, found: (XCUIElement) -> Bool) {
        for _ in 0..<limit {
            if focusedElement.exists, found(focusedElement) { return }
            XCUIRemote.shared.press(button)
            // Paces the presses so the focus engine doesn't coalesce them.
            usleep(600_000)
        }
        if focusedElement.exists, found(focusedElement) { return }
        fail("\(what): focus is on \(focusedId)")
    }

    /// Moves focus with the remote until `id` has it: down first, then up; false when it never does.
    @discardableResult
    func focus(_ id: String, presses: Int = 60) -> Bool {
        // tvOS 27 starts an app with focus in the sidebar, which the page takes a moment later; a press before keeps it
        // there.
        if !id.hasPrefix("nav."), sidebarFocused { _ = waitUntil(10) { !sidebarFocused } }
        for direction in [XCUIRemote.Button.down, .up] {
            for _ in 0..<presses {
                if focused(id) { return true }
                XCUIRemote.shared.press(direction)
                _ = waitUntil(0.25) { focused(id) }
            }
        }
        if focused(id) { return true }
        let tree = XCTAttachment(string: app.debugDescription)
        tree.name = "element tree: no focus on \(id)"
        tree.lifetime = .keepAlways
        add(tree)
        return false
    }

    /// Whether the element `id` has focus, or the focused element holds it (a form's row: its cell takes focus).
    func focused(_ id: String) -> Bool {
        let all = app.descendants(matching: .any)
        if all.matching(NSPredicate(format: "identifier == %@ AND hasFocus == true", id)).count > 0 { return true }
        let focusedElement = all.matching(NSPredicate(format: "hasFocus == true")).firstMatch
        return focusedElement.exists && focusedElement.descendants(matching: .any).matching(identifier: id).count > 0
    }

    /// Signed in to the Plex `server` through its sign-in, on Home, whose cards take focus as they come.
    func launchSignedInToPlex(server: String = testPlex, settings: [String] = []) {
        launchToHomePastPlexSignIn(server: server, settings: settings)
        expectFocusOnFirstCard()
    }

    /// Home's first card has focus within seconds of showing.
    func expectFocusOnFirstCard() {
        let card = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'card.'")).firstMatch
        if !card.exists(within: 60) { return fail("Home shows no card") }
        if !waitUntil(4, { self.focusedId == card.identifier }) { fail("focus is on \(focusedId), not on the first card, \(card.identifier)") }
    }

    /// Signs in to the Plex `server` through its sign-in by the remote, off its button and back before Select, up to Home,
    /// whatever it shows yet.
    func launchToHomePastPlexSignIn(server: String, settings: [String] = []) {
        launchDev(settings: settings, arguments: ["--dev-entry", "boot", "--dev-plex", server])
        let qr = require("signin.qr", timeout: 60, "the sign-in's Plex button")
        if !waitUntil(20, { qr.isEnabled }) { fail("the Plex sign-in stays disabled") }
        XCUIRemote.shared.press(.down)
        if !focus("signin.qr", presses: 6) { fail("no focus on the Plex sign-in") }
        XCUIRemote.shared.press(.select)
        require("home.screen", timeout: 90, "Home after the Plex sign-in")
    }

    /// A row of the sidebar (`nav.<name>`, `nav.library.<title>`) has focus.
    var sidebarFocused: Bool {
        app.collectionViews["Sidebar"].cells.matching(NSPredicate(format: "hasFocus == true")).firstMatch.exists
    }

    /// Walks focus onto `target`: each press the way it lies from the focused element (down while it isn't drawn yet),
    /// across that way where the last press moved nothing, and out of the sidebar first. `what` names it in a failure.
    func walkFocus(to target: XCUIElement, _ what: String? = nil) {
        let steps = LibrarySteps(test: self)
        let place = { (try? self.focusedElement.snapshot())?.frame ?? .zero }
        var stuck: Set<XCUIRemote.Button> = []
        for _ in 0..<40 {
            if steps.hasFocus(target) { return }
            let from = place()
            let to = (try? target.snapshot())?.frame ?? CGRect(x: from.midX, y: .greatestFiniteMagnitude, width: 0, height: 0)
            let along: XCUIRemote.Button = to.midX > from.midX ? .right : .left
            let across: XCUIRemote.Button = to.midY > from.midY ? .down : .up
            let sameLine = to.minY < from.maxY - 1 && to.maxY > from.minY + 1
            let ways = sidebarFocused ? [.right] : sameLine ? [along, across] : [across, along]
            let way = ways.first { !stuck.contains($0) } ?? ways[0]
            XCUIRemote.shared.press(way)
            if waitUntil(1, { steps.hasFocus(target) || place() != from }) { stuck = [] } else { stuck.insert(way) }
        }
        fail("focus never reached \(what ?? target.identifier): it is on \(focusedId)")
    }

    /// Opens the sidebar with Menu from a destination's page: again while it stays shut, as a press while the page still
    /// comes up goes nowhere.
    func openSidebar() {
        for _ in 0..<3 where !sidebarFocused {
            // A press before the page holds focus goes nowhere.
            _ = focusedElement.waitForExistence(timeout: 10)
            XCUIRemote.shared.press(.menu)
            _ = waitUntil(4) { self.sidebarFocused }
        }
        if !sidebarFocused { fail("Menu doesn't open the sidebar") }
    }

    /// Opens the sidebar and picks its row `id` (`nav.search`, `nav.library.<title>`): up or down toward it, a press at
    /// a time once the last has moved focus (a press past the last row leaves the sidebar).
    func pickInSidebar(_ id: String) {
        if !focusInSidebar(id) { return }
        XCUIRemote.shared.press(.select)
    }

    /// Opens the sidebar and moves focus onto its row `id`; false, failed, where it never gets there.
    @discardableResult
    func focusInSidebar(_ id: String) -> Bool {
        openSidebar()
        let rows = app.collectionViews["Sidebar"].cells
        let target = rows.matching(identifier: id).firstMatch
        let here = { (try? rows.matching(NSPredicate(format: "hasFocus == true")).firstMatch.snapshot())?.frame }
        for _ in 0..<20 where !focused(id) {
            // A page still coming up takes focus from the sidebar: opened again.
            if !sidebarFocused { openSidebar() }
            guard let from = here(), target.exists else { continue }
            XCUIRemote.shared.press(target.frame.midY > from.midY ? .down : .up)
            _ = waitUntil(2) { here() != from }
        }
        if !focused(id) { fail("focus never reaches \(id) in the sidebar"); return false }
        return true
    }

    /// The collapsed sidebar label reading `name`, at the page's top leading corner.
    func collapsedLabel(_ name: String) -> XCUIElement? {
        app.staticTexts.matching(NSPredicate(format: "label == %@", name)).allElementsBoundByIndex
            .first { $0.frame.height > 0 && $0.frame.minY < 120 && $0.frame.minX < 300 }
    }

    /// The open sidebar's rows' identifiers, top to bottom.
    func sidebarRows() -> [String] {
        let cells = app.cells.matching(NSPredicate(format: "identifier BEGINSWITH 'nav.'"))
        let snapshots = (0..<cells.count).compactMap { try? cells.element(boundBy: $0).snapshot() }
        return snapshots.sorted { $0.frame.minY < $1.frame.minY }.map(\.identifier)
    }
    #endif

    /// Fails the test with `message`, keeping a screenshot and the app's element tree for the run's report. On the Mac
    /// the message counts the crash alerts closed during the test (`crashAlertsClosed`): each took the front from the
    /// app as it came up.
    func fail(_ message: String, file: StaticString = #filePath, line: UInt = #line) {
        let tree = XCTAttachment(string: app.debugDescription)
        tree.name = "element tree"
        tree.lifetime = .keepAlways
        add(tree)
        shot("failure")
        #if os(macOS)
        let message = Self.crashAlertsClosed == 0 ? message : "\(message) (crash alerts of other apps closed during the test: \(Self.crashAlertsClosed))"
        #endif
        XCTFail(message, file: file, line: line)
    }
}

/// Whether `condition` holds within `timeout` seconds, looked at every `interval` seconds and once more at the end.
@MainActor
func waitUntil(_ timeout: TimeInterval, every interval: TimeInterval = 0.25, _ condition: () throws -> Bool) rethrows -> Bool {
    let end = Date().addingTimeInterval(timeout)
    while Date() < end {
        if try condition() { return true }
        Thread.sleep(forTimeInterval: interval)
    }
    return try condition()
}

@MainActor
extension XCUIElement {
    /// Whether the element exists now or comes within `timeout`. XCUITest's `waitForExistence` looks first a second
    /// after it starts, even for an element already there; `exists` answers at once, so the wait starts only for an
    /// element that isn't there yet. Use this, not `waitForExistence`.
    func exists(within timeout: TimeInterval) -> Bool {
        exists || waitForExistence(timeout: timeout)
    }
}
