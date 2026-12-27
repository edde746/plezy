import XCTest

/// A finger held on the playing video: 2× while it is held, the speed it had once it lifts, and no loading spinner at
/// either change, read from the player's probes (`player.gestures`, `player.engine`). The video is `PLEZY_PLAY`
/// (`--dev-play`'s `<server>:<item>`, percent-encoded) on the test server where it is set,
/// else `PLEZY_MEDIA_URL` (TEST_ENV MEDIA_URL=…), else the test Jellyfin's `testVideo`.
final class HoldSpeedTests: PlezyUITestCase {
    private var mediaUrl: String {
        ProcessInfo.processInfo.environment["PLEZY_MEDIA_URL"] ?? Self.testVideo
    }

    private var playArguments: [String] {
        let env = ProcessInfo.processInfo.environment
        if let play = env["PLEZY_PLAY"]?.removingPercentEncoding {
            return ["--dev-server", Self.testServer, "--dev-play", play]
        }
        return ["--url", mediaUrl]
    }

    func testHoldPlaysAtTwiceTheSpeedWithoutASpinner() {
        launchDev(arguments: playArguments)
        let engine = require("player.engine", timeout: 60, "the player's engine probe")
        let gestures = require("player.gestures", timeout: 10, "the player's gestures probe")
        if !waitUntil(60, { field("position", engine).flatMap(Double.init) ?? 0 >= 3 }) {
            return fail("the video never played: \(reading(engine))")
        }
        // The controls hide while it plays, so the press lands on the video alone.
        _ = waitUntil(10) { !self.element("player.playPause").isHittable }
        shot("playing")
        for hold in 1...2 {
            element("player.video").coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.4)).press(forDuration: 3)
            _ = waitUntil(10) { field("holds", gestures) == String(hold) && field("after", gestures) == "1.00" }
            shot("after hold \(hold)")
            let reading = self.reading(gestures)
            XCTAssertEqual(field("holds", gestures), String(hold), "the press counts as hold \(hold): \(reading)")
            XCTAssertEqual(field("held", gestures), "2×", "the hold shows 2×: \(reading)")
            XCTAssertEqual(field("heldSpeed", gestures), "2.00", "the video plays at 2× while held: \(reading)")
            XCTAssertEqual(field("after", gestures), "1.00", "the speed is back at 1× once it lifts: \(reading)")
            XCTAssertEqual(field("spinners", gestures), "0", "no loading spinner at the speed changes: \(reading)")
        }
    }

    /// A seek, then playback on past it: the speed changes of a hold go on from where the playback is, not back to where
    /// the seek went. Over `testVideo`, long enough to seek in.
    func testHoldAfterASeekPlaysOnFromWhereItWas() {
        launchDev(arguments: ["--url", Self.testVideo])
        let engine = require("player.engine", timeout: 60, "the player's engine probe")
        let gestures = require("player.gestures", timeout: 10, "the player's gestures probe")
        func position() -> Double { field("position", engine).flatMap(Double.init) ?? 0 }
        if !waitUntil(60, { position() >= 3 }) { return fail("the video never played: \(reading(engine))") }

        // Paused for the seek: a tap in the middle pauses once the controls are down, and brings them up to stay, where
        // over a playing video they hide within seconds.
        if !waitUntil(15, { field("controls", element("player.state")) == "false" }) { return fail("the controls never hid") }
        element("player.video").tap()
        let scrub = require("player.scrub", timeout: 5, "the timeline")
        let total = (scrub.value as? String ?? "").split(separator: "/").last.map(Self.seconds) ?? 0
        if total < 120 { return fail("the timeline shows no length to seek in: \(scrub.value ?? "none")") }
        let target = total / 2
        scrub.coordinate(withNormalizedOffset: CGVector(dx: position() / total, dy: 0.5))
            .press(forDuration: 0.4, thenDragTo: scrub.coordinate(withNormalizedOffset: CGVector(dx: target / total, dy: 0.5)))
        if !waitUntil(30, { abs(position() - target) <= 10 }) { return fail("the seek never landed near \(target) s: \(reading(engine))") }
        let landed = position()
        require("player.playPause", timeout: 5, "Play").tap()
        if !waitUntil(30, { position() >= landed + 8 }) { return fail("the video never played on after the seek: \(reading(engine))") }
        _ = waitUntil(10) { !self.element("player.playPause").isHittable }
        let before = position()
        shot("played on after the seek")

        element("player.video").coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.4)).press(forDuration: 3)
        // At once: playing on would soon make up for a jump back.
        let released = position()
        XCTAssertGreaterThanOrEqual(
            released, before,
            "the hold plays on from \(before) s, not back near the seek's \(landed) s: \(reading(engine))"
        )
        if !waitUntil(10, { field("holds", gestures) == "1" && field("heldSpeed", gestures) == "2.00" && field("after", gestures) == "1.00" }) {
            return fail("the press held no 2× speed: \(reading(gestures))")
        }
        // The speed changes' seeks land within a second or two.
        _ = waitUntil(5) { position() >= before + 3 }
        shot("after the hold")
        XCTAssertGreaterThanOrEqual(
            position(), before,
            "the hold plays on from \(before) s, not back near the seek's \(landed) s: \(reading(engine))"
        )
    }

    /// Seconds in an `m:ss` or `h:mm:ss` label.
    private static func seconds(_ label: Substring) -> Double {
        label.trimmingCharacters(in: .whitespaces).split(separator: ":").reduce(0) { $0 * 60 + (Double($1) ?? 0) }
    }

    /// `name`'s value in a probe's reading: `name=value`, separated by spaces or `; `.
    private func field(_ name: String, _ probe: XCUIElement) -> String? {
        reading(probe).split(whereSeparator: { $0 == " " || $0 == ";" })
            .first { $0.hasPrefix("\(name)=") }
            .map { String($0.dropFirst(name.count + 1)) }
    }
}
