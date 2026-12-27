import XCTest

#if os(iOS)
/// Error wording reads at least 4.5:1 in the light and the dark theme: the sign-in form's error line on its row, and an
/// error toast's text on its red (Home's failed Refresh, every request answered 404 by the test's proxy).
final class ErrorContrastTests: PlezyUITestCase {

    func testSignInErrorReadsInTheLightTheme() { requireSignInErrorReads("light") }
    func testSignInErrorReadsInTheDarkTheme() { requireSignInErrorReads("dark") }
    func testErrorToastReadsInTheLightTheme() { requireErrorToastReads("light") }
    func testErrorToastReadsInTheDarkTheme() { requireErrorToastReads("dark") }

    private func requireSignInErrorReads(_ theme: String) {
        launchDev(settings: ["theme_mode=\(theme)"], arguments: ["--dev-entry", "boot"])
        require("signin.jellyfin", timeout: 60, "Connect to Jellyfin").tap()
        type(Self.testJellyfin + "\n", into: "addserver.url")
        if !element("addserver.username").exists(within: 30) {
            if element("addserver.find").exists { element("addserver.find").tap() }
            if !element("addserver.username").exists(within: 30) { return fail("Find server finds no server") }
        }
        type("maestro", into: "addserver.username")
        type("wrong password", into: "addserver.password")
        require("addserver.signin", "Sign in").tap()
        let error = require("addserver.error", timeout: 60, "the failed sign-in's error")
        shot("sign-in error \(theme)", settled: true)
        guard let ratio = contrast(in: error.frame, "sign-in error \(theme)") else { return }
        XCTAssertGreaterThanOrEqual(ratio, 4.5, "the sign-in error in the \(theme) theme reads \(ratio):1")
    }

    private func requireErrorToastReads(_ theme: String) {
        guard let upstream = ServerProxy.upstream(of: Self.testServer), let proxy = ServerProxy(upstream: upstream) else {
            return fail("no proxy on the loopback in front of \(Self.testServer)")
        }
        addTeardownBlock { proxy.stop() }
        launchDev(settings: ["theme_mode=\(theme)"], arguments: ["--dev-server", proxy.server(for: Self.testServer)])
        let hub = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'hub.'")).firstMatch
        if !hub.exists(within: 60) { return fail("Home shows none of the server's hubs") }
        proxy.respondNotFound(pathContaining: "/")
        // The error toast goes after 4 s. On iPad XCTest waits for the app's animations after the pull until the
        // refresh's spinner stops, seconds of the toast's time: it stops waiting for them (`waitForAnimations`).
        if UIDevice.current.userInterfaceIdiom == .pad { waitForAnimations(false) }
        // Pull to refresh, again while a pull lands on a refresh still going.
        let window = app.windows.firstMatch
        let message = element("home.message")
        for _ in 0..<3 {
            window.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.3))
                .press(forDuration: 0.05, thenDragTo: window.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.85)))
            if message.exists(within: 20) { break }
        }
        let toast = require("home.message", timeout: 20, "the failed Refresh's toast")
        // The toast's slide in ends first.
        Thread.sleep(forTimeInterval: 0.6)
        // Its capsule's middle, clear of the rounded ends where the screen under it shows; read before the shot, which
        // takes most of a second on iPad.
        let frame = toast.frame
        let ratio = contrast(in: frame.insetBy(dx: frame.height / 2, dy: 2), "error toast \(theme)")
        shot("error toast \(theme)")
        guard let ratio else { return }
        XCTAssertGreaterThanOrEqual(ratio, 4.5, "the error toast in the \(theme) theme reads \(ratio):1")
    }

    private func type(_ text: String, into id: String) {
        let field = require(id, id)
        // XCUITest's own attribute, which its API doesn't name: the field takes the keys only once it has the focus.
        let focused = { field.value(forKey: "hasKeyboardFocus") as? Bool == true }
        for _ in 0..<3 where !focused() {
            field.tap()
            _ = waitUntil(3, focused)
        }
        if !focused() { return fail("\(id) doesn't take the keyboard focus") }
        field.typeText(text)
    }
}
#endif
