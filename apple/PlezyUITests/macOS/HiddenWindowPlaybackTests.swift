import IOKit.pwr_mgt
import XCTest

/// A video that starts in a minimized window lets the display sleep until the window is back: `PLEZY_PLAY`
/// (`--dev-play`'s `<server>:<item>`) of `PLEZY_SERVER` (`--dev-server`'s value, a Jellyfin) opens once its item is
/// answered, which `ServerProxy` holds until the window is in the Dock.
final class HiddenWindowPlaybackTests: PlezyUITestCase {
    func testAVideoStartingInAMinimizedWindowLetsTheDisplaySleep() throws {
        let env = ProcessInfo.processInfo.environment
        guard let server = env["PLEZY_SERVER"], let play = env["PLEZY_PLAY"], let item = play.split(separator: ":").last else {
            throw XCTSkip("PLEZY_SERVER and PLEZY_PLAY name the server and the item to play")
        }
        guard let upstream = ServerProxy.upstream(of: server), let proxy = ServerProxy(upstream: upstream) else {
            return fail("no proxy in front of \(server)")
        }
        addTeardownBlock { proxy.stop() }
        proxy.hold(everyPathContaining: "/Items/\(item)")
        launchDev(arguments: ["--dev-server", proxy.server(for: server), "--dev-play", play])
        let pid = try XCTUnwrap(NSRunningApplication.runningApplications(withBundleIdentifier: "com.edde746.plezy.dev").first).processIdentifier
        guard proxy.heldPath(within: 30) != nil else { return fail("the item to play was never asked for") }
        app.typeKey("m", modifierFlags: .command)
        if !waitUntil(15, { !Self.windowOnScreen(of: pid) }) { return fail("the window never went into the Dock") }

        proxy.release()
        var heldUnseen = false
        let started = try waitUntil(30, every: 0.02) {
            heldUnseen = try heldUnseen || Self.keepsDisplayAwake(pid)
            return proxy.log.contains("POST /Sessions/Playing")
        }
        if !started { return fail("the video never started in the minimized window") }
        XCTAssertFalse(Self.windowOnScreen(of: pid), "the window is still in the Dock")
        XCTAssertFalse(try heldUnseen || Self.keepsDisplayAwake(pid), "the video keeps the display awake unseen")

        // A link brings the window back out of the Dock.
        openFromOutside(URL(string: "plezy://open")!)
        XCTAssertTrue(try waitUntil(20) { try Self.keepsDisplayAwake(pid) }, "the video keeps the display awake once the window is back")
        shot("window back")
        app.typeKey(.escape, modifierFlags: [])
        if !waitUntil(2, { !element("player.video").exists }) { app.typeKey(.escape, modifierFlags: []) }
        XCTAssertTrue(try waitUntil(10) { try !Self.keepsDisplayAwake(pid) }, "the display may sleep once the player is closed")
    }

    /// The app has a window on the screen (the menu bar's and other levels aside).
    private static func windowOnScreen(of pid: pid_t) -> Bool {
        let windows = CGWindowListCopyWindowInfo(.optionOnScreenOnly, kCGNullWindowID) as? [[String: Any]] ?? []
        return windows.contains { $0[kCGWindowOwnerPID as String] as? pid_t == pid && $0[kCGWindowLayer as String] as? Int == 0 }
    }

    /// The app holds its assertion against the display's idle sleep.
    private static func keepsDisplayAwake(_ pid: pid_t) throws -> Bool {
        var assertions: Unmanaged<CFDictionary>?
        XCTAssertEqual(IOPMCopyAssertionsByProcess(&assertions), kIOReturnSuccess, "the system's power assertions")
        let byProcess = try XCTUnwrap(assertions?.takeRetainedValue() as? [NSNumber: [[String: Any]]])
        return (byProcess[NSNumber(value: pid)] ?? []).contains { $0[kIOPMAssertionNameKey] as? String == "Plezy is playing a video" }
    }
}
