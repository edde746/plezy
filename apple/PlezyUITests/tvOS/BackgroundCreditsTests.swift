import XCTest

/// Apple TV leaving Plezy for the Home screen with an episode playing: one in its credits closes, counted as watched,
/// and Plezy comes back on the page under the player; one midway stays in the player.
final class BackgroundCreditsTests: PlezyUITestCase {
    private static var server: String {
        let value = ProcessInfo.processInfo.environment["PLEZY_DEV_SERVER"] ?? ""
        return value.isEmpty ? "jellyfin=maestro:maestro@http://192.168.0.15:28096" : value
    }

    /// Pattern Report's Part 21 (1751 s, Part 22 after it) and Weather Loop's Part 33 (312 s: the server keeps a resume
    /// point only in items of 5 minutes or more) on the test server.
    private static let part21 = "37004f2a0f04984c4f8f8874f62fa2b8"
    private static let part33 = "5c7da8863a30a38327014ba09bbd3158"

    func testAnEpisodeLeftInItsCreditsClosesAsWatched() {
        play(Self.part21, of: "Pattern_Report", from: 1650, "the episode playing in its credits")
        shot("playing in the credits")
        leaveForHome()
        app.activate()
        require("detail.screen", timeout: 20, "the show's page")
        if !element("player.video").waitForNonExistence(timeout: 10) { fail("the player is still there after Home") }
        shot("back on the show")
        let played = waitUntil(30, every: 1) { WatchStateRestore.current(Self.part21)?["Played"] as? Bool == true }
        XCTAssertTrue(played, "the server has the episode watched: \(WatchStateRestore.current(Self.part21) ?? [:])")
    }

    func testAnEpisodeLeftMidwayStaysInThePlayer() {
        play(Self.part33, of: "Weather_Loop", from: 120, "the episode playing midway")
        shot("playing midway")
        leaveForHome()
        app.activate()
        require("player.video", timeout: 20, "the player after Home")
        sleep(3)
        shot("back in the player")
        let state = WatchStateRestore.current(Self.part33) ?? [:]
        XCTAssertNotEqual(state["Played"] as? Bool, true, "the episode isn't watched: \(state)")
        XCTAssertGreaterThan(state["PlaybackPositionTicks"] as? Int ?? 0, 120 * 10_000_000, "it keeps its resume point: \(state)")
    }

    /// Opens the page of `show`, then plays `item` from `seconds` over it, for 8 s.
    private func play(_ item: String, of show: String, from seconds: Int, _ what: String) {
        launchDev(
            arguments: ["--dev-server", Self.server, "--dev-open-item", show, "--dev-play", "jellyfin:\(item)"],
            playFrom: seconds
        )
        require("player.video", timeout: 90, what)
        sleep(8)
    }

    /// The remote's Home: the Home screen comes up, and Plezy stays in the background 6 s.
    private func leaveForHome() {
        XCUIRemote.shared.press(.home)
        sleep(6)
        shot("home screen")
    }
}
