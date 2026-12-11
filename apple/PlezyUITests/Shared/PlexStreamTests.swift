#if !os(tvOS)
import XCTest

/// A Plex server's item plays over the server's HTTPS connection (its `plex.direct` name, whose certificate the player
/// checks against its trusted roots), signed in as a user would on the real plex.tv: Show QR Code, the code at
/// plex.tv/link approved by the harness, the Home user `PLEZY_PLEX_USER` picked and its PIN entered, then the
/// `plezy://play` link `PLEZY_PLEX_PLAY` opened at the quality `PLEZY_PLEX_QUALITY` names (`default_quality_preset`'s
/// value: a transcode) or the original. The run's exchange folder carries the code out (`plex-link-code`) and, once the
/// test asks for it (`plex-pin-wanted`), the PIN in (`plex-pin`, deleted as it is read). Without `PLEZY_PLEX_PLAY` and
/// `PLEZY_PLEX_USER` the tests skip.
final class PlexStreamTests: PlezyUITestCase {
    /// It plays on for `PLEZY_PLEX_SECONDS` (20 by default) while the harness reads the server's session.
    func testAPlexItemPlaysOverTheServersSecureConnection() throws {
        let env = ProcessInfo.processInfo.environment
        guard try signInAndPlay() != nil else { return }
        Thread.sleep(forTimeInterval: env["PLEZY_PLEX_SECONDS"].flatMap(TimeInterval.init) ?? 20)
        XCTAssertFalse(element("player.error").exists, "the player shows an error")
        shot("played on")
    }

    #if os(iOS)
    /// A paused transcode that the server ended while the app was away (Plex ends one idle for three minutes, as while
    /// iOS keeps the app suspended) plays on from Play back in the app, from a new transcode at the position, with no
    /// error. The app stays on the home screen until the harness says the server ended the transcode
    /// (`plex-transcode-ended` in the exchange folder), at most `PLEZY_PLEX_AWAY` seconds (300 by default); then the
    /// video has to play `PLEZY_PLEX_PLAY_ON` seconds (150 by default: past what the player read ahead) within twice
    /// that. Needs `PLEZY_PLEX_QUALITY`.
    func testAPausedTranscodeTheServerEndedPlaysOnFromPlay() throws {
        let env = ProcessInfo.processInfo.environment
        guard env["PLEZY_PLEX_QUALITY"] != nil else { throw XCTSkip("PLEZY_PLEX_QUALITY names no transcode") }
        let away = env["PLEZY_PLEX_AWAY"].flatMap(TimeInterval.init) ?? 300
        let playOn = env["PLEZY_PLEX_PLAY_ON"].flatMap(TimeInterval.init) ?? 150
        executionTimeAllowance = 180 + away + playOn * 2
        guard let exchange = try signInAndPlay() else { return }
        let position = { Double(self.element("player.livePosition").label.replacingOccurrences(of: "position=", with: "")) ?? -1 }
        Thread.sleep(forTimeInterval: 5)
        let playPause = element("player.playPause")
        for _ in 0..<3 where !playPause.isHittable {
            element("player.video").tap()
            _ = waitUntil(3) { playPause.isHittable }
        }
        playPause.tap()
        if !waitUntil(15, { playPause.label == "Play" }) { return fail("the video didn't pause: \(playPause.label)") }
        let pausedAt = position()
        shot("paused")
        let ended = path(exchange, "plex-transcode-ended")
        XCUIDevice.shared.press(.home)
        let endedAway = waitUntil(away, every: 2) { FileManager.default.fileExists(atPath: ended) }
        print("the server ended the transcode while away: \(endedAway)")
        app.activate()
        _ = playPause.exists(within: 10)
        shot("back")
        for _ in 0..<3 where !playPause.isHittable {
            element("player.video").tap()
            _ = waitUntil(3) { playPause.isHittable }
        }
        playPause.tap()
        let played = waitUntil(playOn * 2, every: 1) { position() >= pausedAt + playOn || self.element("player.error").exists }
        shot("after play")
        XCTAssertFalse(element("player.error").exists, "the player shows an error")
        XCTAssertTrue(played && position() >= pausedAt + playOn, "paused at \(pausedAt) s, at \(position()) s \(Int(playOn * 2)) s after Play")
    }
    #endif

    /// Signs in and opens `PLEZY_PLEX_PLAY` until its first frame shows: the exchange folder, or nil after failing the
    /// test.
    private func signInAndPlay() throws -> String? {
        let env = ProcessInfo.processInfo.environment
        guard let play = env["PLEZY_PLEX_PLAY"]?.removingPercentEncoding, let link = URL(string: play) else {
            throw XCTSkip("PLEZY_PLEX_PLAY names no plezy://play link")
        }
        guard let exchange = env["PLEZY_EXCHANGE"], !exchange.isEmpty, let user = env["PLEZY_PLEX_USER"] else {
            throw XCTSkip("no exchange folder or PLEZY_PLEX_USER")
        }
        try FileManager.default.createDirectory(atPath: exchange, withIntermediateDirectories: true)
        let settings = env["PLEZY_PLEX_QUALITY"].map { ["default_quality_preset=\($0)"] } ?? []
        launchDev(settings: settings, arguments: ["--dev-entry", "boot"])
        let qr = require("signin.qr", timeout: 60, "the sign-in's Show QR Code")
        if !waitUntil(20, { qr.isEnabled }) { fail("Show QR Code stays disabled") }
        click(qr)
        let code = Self.text(require("signin.code", timeout: 30, "the code to enter at plex.tv/link"))
        try code.write(toFile: path(exchange, "plex-link-code"), atomically: true, encoding: .utf8)

        let tile = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'picker.tile.' AND label CONTAINS %@", user)).firstMatch
        if !tile.exists(within: 120) {
            shot("no profile picker")
            fail("no \(user) tile in the profile picker 120 s after the code")
            return nil
        }
        shot("picker")
        click(tile)
        if element("pin.dialog").exists(within: 10) {
            try "".write(toFile: path(exchange, "plex-pin-wanted"), atomically: true, encoding: .utf8)
            let pinFile = path(exchange, "plex-pin")
            if !waitUntil(30, { FileManager.default.fileExists(atPath: pinFile) }) {
                fail("no PIN came in")
                return nil
            }
            let pin = try String(contentsOfFile: pinFile, encoding: .utf8).trimmingCharacters(in: .whitespacesAndNewlines)
            try FileManager.default.removeItem(atPath: pinFile)
            for digit in pin { click(element("pin.digit.\(digit)")) }
        }
        let hub = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'hub.'")).firstMatch
        if !hub.exists(within: 90) {
            shot("not signed in")
            fail("Home shows none of the Plex servers' hubs")
            return nil
        }
        shot("signed in")
        openFromOutside(link)
        let state = require("player.state", timeout: 90, "the player opening on \(play)")
        if !waitUntil(90, { Self.text(state).contains("firstFrame=true") }) {
            shot("no first frame")
            fail("the video's first frame never came: \(Self.text(state))")
            return nil
        }
        shot("playing")
        return exchange
    }

    private func path(_ folder: String, _ name: String) -> String { (folder as NSString).appendingPathComponent(name) }

    private func click(_ element: XCUIElement) {
        #if os(macOS)
        element.click()
        #else
        element.tap()
        #endif
    }

    /// A Mac's text reads as its value, elsewhere as its label.
    private static func text(_ element: XCUIElement) -> String {
        element.label.isEmpty ? (element.value as? String ?? "") : element.label
    }
}
#endif
