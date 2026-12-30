import XCTest

/// A server's item through the playback session on Apple TV: a `--dev` session signs into the server
/// `PLEZY_DEV_SERVER` names (`--dev-server`'s `<kind>=<user>:<password>@<url>`) and plays `PLEZY_DEV_PLAY`
/// (`--dev-play`'s `<server>:<item>`). It plays for 32 s, the remote's play/pause pauses it, and Menu leaves the player
/// (the first press may only hide the controls). The server's saved position is the run's to check. The item loops
/// (mpv.conf's `loop-file`), so one shorter than that plays on too, its position starting again at each round.
final class PlayServerTests: PlezyUITestCase {
    func testPlayPauseAndLeave() throws {
        let environment = ProcessInfo.processInfo.environment
        guard let server = environment["PLEZY_DEV_SERVER"], let play = environment["PLEZY_DEV_PLAY"] else {
            throw XCTSkip("needs PLEZY_DEV_SERVER and PLEZY_DEV_PLAY")
        }
        launchDev(settings: ["mpv_config_text=loop-file=inf"], arguments: ["--dev-server", server, "--dev-play", play])
        require("player.video", timeout: 90, "once the server's item opens")
        let engine = require("player.engine", "the player's engine probe")
        // It plays for 32 s before the pause, past 10 s within them: a looping item's position is past 10 s for a
        // while in each round, not at any given moment.
        let start = Date()
        let played = waitUntil(32) { position(engine) > 10 }
        XCTAssertTrue(played, "the item plays: \(reading(engine))")
        sleep(UInt32(max(0, 32 - Date().timeIntervalSince(start))))
        shot("playing")
        // Still playing just before the pause: the position moves (on, or back to the start of the next round).
        let before = position(engine)
        XCTAssertTrue(waitUntil(3) { let now = position(engine); return before >= 0 && now >= 0 && abs(now - before) > 0.4 },
                      "the item still plays: \(reading(engine))")
        XCUIRemote.shared.press(.playPause)
        // The pause lands before the shot; nothing on screen signals it.
        sleep(2)
        shot("paused")
        let paused = position(engine)
        XCTAssertGreaterThanOrEqual(paused, 0, "the paused position: \(reading(engine))")
        sleep(3)
        XCTAssertEqual(position(engine), paused, accuracy: 0.5, "play/pause pauses it: \(reading(engine))")
        XCUIRemote.shared.press(.menu)
        if !element("player.video").waitForNonExistence(timeout: 5) { XCUIRemote.shared.press(.menu) }
        _ = element("player.video").waitForNonExistence(timeout: 10)
        shot("closed")
        XCTAssertFalse(element("player.video").exists, "the player is left")
    }

    /// The engine's position, from `player.engine`'s `position=<s>`.
    private func position(_ engine: XCUIElement) -> Double {
        let field = reading(engine).split(separator: " ").first { $0.hasPrefix("position=") }
        return field.flatMap { Double($0.dropFirst("position=".count)) } ?? -1
    }
}
