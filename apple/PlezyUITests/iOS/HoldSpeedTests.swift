import XCTest

/// A finger held on the playing video: 2× while it is held, the speed it had once it lifts, and no loading spinner at
/// either change, read from the player's probes (`player.gestures`, `player.engine`). The video is `PLEZY_PLAY`
/// (`--dev-play`'s `<server>:<item>`, percent-encoded) on `PLEZY_SERVER` (`--dev-server`'s value) when both are set,
/// else `PLEZY_MEDIA_URL` (TEST_ENV MEDIA_URL=…), else Apple's public HLS sample.
final class HoldSpeedTests: PlezyUITestCase {
    private var mediaUrl: String {
        ProcessInfo.processInfo.environment["PLEZY_MEDIA_URL"]
            ?? "https://devstreaming-cdn.apple.com/videos/streaming/examples/img_bipbop_adv_example_fmp4/master.m3u8"
    }

    private var playArguments: [String] {
        let env = ProcessInfo.processInfo.environment
        if let server = env["PLEZY_SERVER"], let play = env["PLEZY_PLAY"]?.removingPercentEncoding {
            return ["--dev-server", server, "--dev-play", play]
        }
        return ["--url", mediaUrl]
    }

    func testHoldPlaysAtTwiceTheSpeedWithoutASpinner() {
        launchDev(arguments: playArguments)
        let engine = require("player.engine", timeout: 60, "the player's engine probe")
        let gestures = require("player.gestures", timeout: 10, "the player's gestures probe")
        if !waitUntil(60, { Self.field("position", engine).flatMap(Double.init) ?? 0 >= 3 }) {
            return fail("the video never played: \(Self.reading(engine))")
        }
        // The controls hide while it plays, so the press lands on the video alone.
        _ = waitUntil(10) { !self.element("player.playPause").isHittable }
        shot("playing")
        for hold in 1...2 {
            element("player.video").coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.4)).press(forDuration: 3)
            _ = waitUntil(10) { Self.field("holds", gestures) == String(hold) && Self.field("after", gestures) == "1.00" }
            shot("after hold \(hold)")
            let reading = Self.reading(gestures)
            XCTAssertEqual(Self.field("holds", gestures), String(hold), "the press counts as hold \(hold): \(reading)")
            XCTAssertEqual(Self.field("held", gestures), "2×", "the hold shows 2×: \(reading)")
            XCTAssertEqual(Self.field("heldSpeed", gestures), "2.00", "the video plays at 2× while held: \(reading)")
            XCTAssertEqual(Self.field("after", gestures), "1.00", "the speed is back at 1× once it lifts: \(reading)")
            XCTAssertEqual(Self.field("spinners", gestures), "0", "no loading spinner at the speed changes: \(reading)")
        }
    }

    /// A seek, then playback on past it: the speed changes of a hold go on from where the playback is, not back to where
    /// the seek went.
    func testHoldAfterASeekPlaysOnFromWhereItWas() {
        launchDev(arguments: playArguments)
        let engine = require("player.engine", timeout: 60, "the player's engine probe")
        let gestures = require("player.gestures", timeout: 10, "the player's gestures probe")
        func position() -> Double { Self.field("position", engine).flatMap(Double.init) ?? 0 }
        if !waitUntil(60, { position() >= 3 }) { return fail("the video never played: \(Self.reading(engine))") }

        if !element("player.playPause").isHittable { element("player.video").tap() }
        let scrub = require("player.scrub", timeout: 5, "the timeline")
        let total = (scrub.value as? String ?? "").split(separator: "/").last.map(Self.seconds) ?? 0
        if total < 120 { return fail("the video is too short to seek in: \(scrub.value ?? "none")") }
        let target = total / 2
        scrub.coordinate(withNormalizedOffset: CGVector(dx: position() / total, dy: 0.5))
            .press(forDuration: 0.4, thenDragTo: scrub.coordinate(withNormalizedOffset: CGVector(dx: target / total, dy: 0.5)))
        if !waitUntil(30, { abs(position() - target) <= 10 }) { return fail("the seek never landed near \(target) s: \(Self.reading(engine))") }
        let landed = position()
        if !waitUntil(30, { position() >= landed + 8 }) { return fail("the video never played on after the seek: \(Self.reading(engine))") }
        _ = waitUntil(10) { !self.element("player.playPause").isHittable }
        let before = position()
        shot("played on after the seek")

        element("player.video").coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.4)).press(forDuration: 3)
        _ = waitUntil(10) { Self.field("holds", gestures) == "1" && Self.field("after", gestures) == "1.00" }
        // The speed changes' seeks land within a second or two.
        _ = waitUntil(5) { position() >= before + 3 }
        shot("after the hold")
        XCTAssertGreaterThanOrEqual(
            position(), before,
            "the hold plays on from \(before) s, not back near the seek's \(landed) s: \(Self.reading(engine))"
        )
    }

    /// Seconds in an `m:ss` or `h:mm:ss` label.
    private static func seconds(_ label: Substring) -> Double {
        label.trimmingCharacters(in: .whitespaces).split(separator: ":").reduce(0) { $0 * 60 + (Double($1) ?? 0) }
    }

    private static func reading(_ probe: XCUIElement) -> String {
        probe.label.isEmpty ? (probe.value as? String ?? "") : probe.label
    }

    /// `name`'s value in a probe's reading: `name=value`, separated by spaces or `; `.
    private static func field(_ name: String, _ probe: XCUIElement) -> String? {
        reading(probe).split(whereSeparator: { $0 == " " || $0 == ";" })
            .first { $0.hasPrefix("\(name)=") }
            .map { String($0.dropFirst(name.count + 1)) }
    }
}
