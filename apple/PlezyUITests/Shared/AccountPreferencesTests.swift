import XCTest

/// Account preferences over a server that is slow to save: a switch flipped while another's change is still being
/// written stays as the user set it, and both changes reach the server. The test's proxy holds the account's
/// configuration writes; the test flips both switches back at the end.
final class AccountPreferencesTests: PlezyUITestCase {
    #if os(iOS)
    private static var server: String {
        let value = ProcessInfo.processInfo.environment["PLEZY_DEV_SERVER"] ?? ""
        return value.isEmpty ? "jellyfin=maestro:maestro@http://192.168.0.15:28096" : value
    }

    func testASwitchFlippedWhileAnotherSavesKeepsItsValue() {
        guard let upstream = ServerProxy.upstream(of: Self.server), let proxy = ServerProxy(upstream: upstream) else {
            return fail("no proxy on the loopback in front of \(Self.server)")
        }
        addTeardownBlock {
            let log = XCTAttachment(string: proxy.log)
            log.name = "proxy requests"
            log.lifetime = .keepAlways
            self.add(log)
            proxy.stop()
        }
        launchDev(arguments: ["--dev-server", proxy.server(for: Self.server), "--dev-open", "settings"])
        require("settings.screen", timeout: 30, "Settings")
        let row = element("settings.row.account_preferences")
        // The server's Account preferences row comes last in the hub, below the fold.
        for _ in 0..<10 where !row.exists(within: 2) || !row.isHittable { app.swipeUp() }
        tapWhenHittable(row)
        require("settings.row.PREFERRED_AUDIO_LANGUAGE", timeout: 30, "the account's preferences")
        let hide = element("settings.row.HIDE_PLAYED_IN_LATEST")
        let missing = element("settings.row.DISPLAY_MISSING_EPISODES")
        // The library rows sit below the audio and subtitle ones; missing episodes comes just above hide played.
        for _ in 0..<6 where !(hide.exists && hide.isHittable && missing.exists && missing.isHittable) { app.swipeUp() }
        let hideBefore = value(of: hide)
        let missingBefore = value(of: missing)
        let writes = { proxy.log.components(separatedBy: "\n").filter { $0.hasPrefix("POST ") && $0.hasSuffix("/Configuration") }.count }

        proxy.hold(everyPathContaining: "/Configuration")
        tapWhenHittable(hide)
        if !waitUntil(10, { writes() == 1 }) { fail("flipping the hide played switch sends no write") }
        tapWhenHittable(missing)
        shot("second switch flipped while the first saves")
        XCTAssertNotEqual(value(of: hide), hideBefore, "the first switch shows its new value while it saves")
        if waitUntil(3, { self.value(of: missing) == missingBefore }) {
            fail("the switch flipped while another saves snaps back")
        }

        proxy.release()
        if !waitUntil(20, { writes() == 2 }) { fail("the second change never reaches the server") }
        // Both stay as set once the writes are answered.
        XCTAssertFalse(waitUntil(3, { self.value(of: hide) == hideBefore || self.value(of: missing) == missingBefore }), "a saved change reverts")
        shot("both changes saved")

        tapWhenHittable(hide)
        tapWhenHittable(missing)
        if !waitUntil(20, { writes() == 4 && self.value(of: hide) == hideBefore && self.value(of: missing) == missingBefore }) {
            fail("flipping both back does not save")
        }
    }

    private func value(of toggle: XCUIElement) -> String { toggle.value as? String ?? "" }

    private func tapWhenHittable(_ target: XCUIElement) {
        if !waitUntil(10, { target.isHittable }) { fail("\(target.identifier) can't be tapped") }
        target.tap()
    }
    #endif
}
