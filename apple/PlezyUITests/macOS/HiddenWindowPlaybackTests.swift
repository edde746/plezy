import IOKit.pwr_mgt
import XCTest

/// A video that starts in a window nobody sees lets the display sleep until the window is back: the session's sign-in
/// waits (`ServerProxy`) while the window is minimized, then `PLEZY_PLAY` (`--dev-play`'s `<server>:<item>`) of
/// `PLEZY_SERVER` (`--dev-server`'s value) opens in it.
final class HiddenWindowPlaybackTests: PlezyUITestCase {
    func testAVideoStartingInAMinimizedWindowLetsTheDisplaySleep() throws {
        let env = ProcessInfo.processInfo.environment
        guard let server = env["PLEZY_SERVER"], let play = env["PLEZY_PLAY"] else {
            throw XCTSkip("PLEZY_SERVER and PLEZY_PLAY name the server and the item to play")
        }
        guard let upstream = ServerProxy.upstream(of: server), let proxy = ServerProxy(upstream: upstream) else {
            return fail("no proxy in front of \(server)")
        }
        proxy.hold(everyPathContaining: "/System/Info")
        launchDev(arguments: ["--dev-server", proxy.server(for: server), "--dev-play", play])
        app.typeKey("m", modifierFlags: .command)
        // The window's way into the Dock.
        sleep(2)
        proxy.release()
        // The video is up within a few seconds; a player just opened may hold the display until its view is in the window.
        sleep(15)
        XCTAssertFalse(Self.keepsDisplayAwake, "the video keeps the display awake unseen")
        // A link brings the window back out of the Dock.
        openFromOutside(URL(string: "plezy://open")!)
        XCTAssertTrue(waitUntil(20) { Self.keepsDisplayAwake }, "the video keeps the display awake once the window is back")
        shot("window back")
    }

    /// Plezy holds its assertion against the display's idle sleep.
    private static var keepsDisplayAwake: Bool {
        var assertions: Unmanaged<CFDictionary>?
        guard IOPMCopyAssertionsByProcess(&assertions) == kIOReturnSuccess,
              let byProcess = assertions?.takeRetainedValue() as? [NSNumber: [[String: Any]]] else { return false }
        return byProcess.values.joined().contains { $0[kIOPMAssertionNameKey] as? String == "Plezy is playing a video" }
    }
}
