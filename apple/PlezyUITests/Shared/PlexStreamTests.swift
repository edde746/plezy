#if !os(tvOS)
import XCTest

/// A Plex server's item plays over the server's HTTPS connection (its `plex.direct` name, whose certificate the player
/// checks against its trusted roots), signed in as a user would on the real plex.tv: Show QR Code, the code at
/// plex.tv/link approved by the harness, the Home user `PLEZY_PLEX_USER` picked and its PIN entered, then the
/// `plezy://play` link `PLEZY_PLEX_PLAY` opened at the quality `PLEZY_PLEX_QUALITY` names (`default_quality_preset`'s
/// value: a transcode) or the original. It plays on for `PLEZY_PLEX_SECONDS` (20 by default) while the harness reads
/// the server's session. The run's exchange folder carries the code out (`plex-link-code`) and, once the test asks for
/// it (`plex-pin-wanted`), the PIN in (`plex-pin`, deleted as it is read). Without `PLEZY_PLEX_PLAY` and
/// `PLEZY_PLEX_USER` it skips.
final class PlexStreamTests: PlezyUITestCase {
    func testAPlexItemPlaysOverTheServersSecureConnection() throws {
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
            return fail("no \(user) tile in the profile picker 120 s after the code")
        }
        shot("picker")
        click(tile)
        if element("pin.dialog").exists(within: 10) {
            try "".write(toFile: path(exchange, "plex-pin-wanted"), atomically: true, encoding: .utf8)
            let pinFile = path(exchange, "plex-pin")
            if !waitUntil(30, { FileManager.default.fileExists(atPath: pinFile) }) { return fail("no PIN came in") }
            let pin = try String(contentsOfFile: pinFile, encoding: .utf8).trimmingCharacters(in: .whitespacesAndNewlines)
            try FileManager.default.removeItem(atPath: pinFile)
            for digit in pin { click(element("pin.digit.\(digit)")) }
        }
        let hub = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'hub.'")).firstMatch
        if !hub.exists(within: 90) {
            shot("not signed in")
            return fail("Home shows none of the Plex servers' hubs")
        }
        shot("signed in")
        openFromOutside(link)
        let state = require("player.state", timeout: 90, "the player opening on \(play)")
        let reading = { Self.text(state) }
        if !waitUntil(90, { reading().contains("firstFrame=true") }) {
            shot("no first frame")
            return fail("the video's first frame never came: \(reading())")
        }
        shot("playing")
        Thread.sleep(forTimeInterval: env["PLEZY_PLEX_SECONDS"].flatMap(TimeInterval.init) ?? 20)
        XCTAssertFalse(element("player.error").exists, "the player shows an error")
        shot("played on")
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
