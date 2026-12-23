import XCTest

#if !os(tvOS)
/// The player as VoiceOver or Switch Control finds it, through the debug builds' stand-in for one running
/// (`-assistiveTechnology YES`; XCUITest can't turn VoiceOver on): the controls stay up while the video plays, and the
/// video is the video, by its title with the position as its value, not a button to show or hide the controls that
/// would do nothing then. `PLEZY_MEDIA_URL` (TEST_ENV MEDIA_URL=…) is the video; else the test Jellyfin's `testVideo`.
final class PlayerAssistiveTests: PlezyUITestCase {
    private var mediaUrl: String {
        ProcessInfo.processInfo.environment["PLEZY_MEDIA_URL"] ?? Self.testVideo
    }

    func testWithVoiceOverTheVideoIsItsTitleAndTheControlsStay() {
        launchDev(arguments: ["--url", mediaUrl, "-assistiveTechnology", "YES"])
        let engine = require("player.engine", timeout: 60, "the player's engine probe")
        // Past the touch screen's five seconds of controls after playback starts.
        if !waitUntil(60, { Self.position(engine) >= 10 }) {
            return fail("the video never played 10 s: \(engine.label)")
        }
        shot("playing with voiceover")
        XCTAssertTrue(element("player.playPause").isHittable, "the controls stay up while VoiceOver runs")
        let video = element("player.video")
        let label = video.label
        XCTAssertFalse(["Show playback controls", "Hide playback controls"].contains(label), "the video isn't named for showing or hiding the controls: '\(label)'")
        XCTAssertFalse(label.isEmpty, "the video has a name")
        XCTAssertNotEqual(video.elementType, .button, "the video is no button: '\(label)'")
    }

    func testWithVoiceOverTheVideosValueIsItsPosition() throws {
        #if os(macOS)
        throw XCTSkip("XCUITest reads the values of controls and texts alone on the Mac, and the video is neither here")
        #else
        launchDev(arguments: ["--url", mediaUrl, "-assistiveTechnology", "YES"])
        let engine = require("player.engine", timeout: 60, "the player's engine probe")
        if !waitUntil(60, { Self.position(engine) >= 1 }) { return fail("the video never played: \(engine.label)") }
        XCTAssertFalse((element("player.video").value as? String ?? "").isEmpty, "the video's value is its position")
        #endif
    }

    /// The engine probe's position in seconds (`position=<s>`), 0 before it has one.
    private static func position(_ engine: XCUIElement) -> Double {
        let reading = engine.label.isEmpty ? (engine.value as? String ?? "") : engine.label
        return reading.split(whereSeparator: { $0 == " " || $0 == ";" })
            .first { $0.hasPrefix("position=") }
            .flatMap { Double($0.dropFirst("position=".count)) } ?? 0
    }
}
#endif
