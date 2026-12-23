import XCTest

/// The player's orientation on an iPhone held upright, with the rotation lock on (its default) and off. The videos are Codec
/// samples of the test server `PLEZY_SERVER` (`--dev-server`'s value): `PLEZY_PLAY` (`--dev-play`'s `<server>:<item>`,
/// percent-encoded) plays first, and `PLEZY_REPLACE` (a `plezy://play` link, percent-encoded) replaces it.
final class PlayerOrientationTests: PlezyUITestCase {
    /// A link opened over a playing video replaces it: the player stays in landscape, and leaving it turns the app back.
    func testAReplacedPlaybackKeepsThePlayerInLandscape() throws {
        try XCTSkipUnless(UIDevice.current.userInterfaceIdiom == .phone, "an iPad's window keeps its shape")
        let env = ProcessInfo.processInfo.environment
        guard let server = env["PLEZY_SERVER"], let play = env["PLEZY_PLAY"]?.removingPercentEncoding,
              let link = env["PLEZY_REPLACE"]?.removingPercentEncoding.flatMap(URL.init(string:)) else {
            throw XCTSkip("PLEZY_SERVER, PLEZY_PLAY and PLEZY_REPLACE name the server and the two videos")
        }
        launchDev(arguments: ["--dev-server", server, "--dev-play", play])
        let engine = require("player.engine", timeout: 60, "the player's engine probe")
        if !waitUntil(60, { Self.position(engine) >= 6 }) { return fail("the first video never played: \(engine.value ?? "")") }
        XCTAssertTrue(landscape, "the player opens in landscape: \(screenFrame)")
        shot("first video")

        openFromOutside(link)
        if !waitUntil(30, { Self.position(engine) < 1 }) { return fail("the link's video never replaced the first") }
        if !waitUntil(60, { Self.position(engine) >= 2 }) { return fail("the second video never played: \(engine.value ?? "")") }
        // A turn the replacement started has its half second.
        _ = waitUntil(3) { !self.landscape }
        shot("second video")
        XCTAssertTrue(landscape, "the replacing video plays in landscape: \(screenFrame)")

        closePlayer()
        XCTAssertTrue(waitUntil(10) { !self.landscape }, "leaving the player turns the app back upright: \(screenFrame)")
        shot("after the player")
    }

    /// With the rotation lock off the player follows the phone, held upright: opening, replaced by a link's video or
    /// closed, it never turns to landscape.
    func testAnUnlockedPlayerStaysUpright() throws {
        try XCTSkipUnless(UIDevice.current.userInterfaceIdiom == .phone, "an iPad's window keeps its shape")
        let env = ProcessInfo.processInfo.environment
        guard let server = env["PLEZY_SERVER"], let play = env["PLEZY_PLAY"]?.removingPercentEncoding,
              let link = env["PLEZY_REPLACE"]?.removingPercentEncoding.flatMap(URL.init(string:)) else {
            throw XCTSkip("PLEZY_SERVER, PLEZY_PLAY and PLEZY_REPLACE name the server and the two videos")
        }
        launchDev(arguments: ["--dev-setting", "rotation_locked=false", "--dev-server", server, "--dev-play", play])
        let engine = element("player.engine")
        var turned = false
        let watched: (() -> Bool) -> Bool = { done in
            turned = turned || self.landscape
            return done()
        }
        if !waitUntil(60, { watched { Self.position(engine) >= 6 } }) { return fail("the first video never played") }
        shot("unlocked first video")
        XCTAssertFalse(turned, "the player opens upright: \(screenFrame)")

        openFromOutside(link)
        if !waitUntil(30, { watched { Self.position(engine) < 1 } }) { return fail("the link's video never replaced the first") }
        if !waitUntil(60, { watched { Self.position(engine) >= 4 } }) { return fail("the second video never played: \(engine.value ?? "")") }
        shot("unlocked second video")
        XCTAssertFalse(turned, "the replacing video plays upright: \(screenFrame)")

        closePlayer()
        XCTAssertFalse(waitUntil(3) { self.landscape }, "leaving the player keeps the app upright: \(screenFrame)")
    }

    private func closePlayer() {
        // The controls hide while the video plays.
        _ = waitUntil(10) { !self.element("player.back").exists }
        element("player.video").tap()
        press(require("player.back", timeout: 5, "the player's close button"))
    }

    private var landscape: Bool { screenFrame.width > screenFrame.height }

    private static func position(_ engine: XCUIElement) -> Double {
        guard engine.exists, let reading = engine.value as? String else { return 0 }
        return reading.split(separator: " ").first { $0.hasPrefix("position=") }.flatMap { Double($0.dropFirst(9)) } ?? 0
    }
}
