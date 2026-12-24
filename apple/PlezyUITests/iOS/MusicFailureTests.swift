import XCTest

/// A music queue whose tracks fail, on iPhone: a dev session plays three tracks the test Jellyfin server doesn't have,
/// then one it has (`--dev-music-url`). After three failures in a row the session stays on the third: with Now Playing
/// closed the mini-player says the track couldn't play and offers Retry, and the failure shows as a toast; Now Playing
/// opened from it says so too, and its Next plays the track the queue kept after it, the title where it was.
final class MusicFailureTests: PlezyUITestCase {
    /// Items the test Jellyfin doesn't have, then Low Hum of its Sine Album; its audio streams need no sign-in.
    private static let tracks = (1...3).map { "\(testJellyfin)/Audio/\(String(repeating: "0", count: 31))\($0)/stream.flac?static=true" } + [
        "\(testJellyfin)/Audio/f0eca0b26388cedb10f17f4fedd66ebd/stream.flac?static=true",
    ]

    func testAQueueThatFailsStaysOnTheMiniPlayerWithRetry() {
        launchDev(arguments: ["--dev-music-url", Self.tracks.joined(separator: ",")])
        let card = require("music.mini.open", timeout: 60, "the mini-player")
        let failed = NSPredicate(format: "value == %@", "Couldn't play this track")
        if XCTWaiter().wait(for: [expectation(for: failed, evaluatedWith: card)], timeout: 60) != .completed {
            fail("the mini-player never said the track failed: \(String(describing: card.value))")
        }
        XCTAssertTrue(element("music.message").exists(within: 5), "the failure's toast")
        shot("failed")
        XCTAssertEqual(require("music.mini.playPause", "Play/Pause").label, "Retry")
        XCTAssertTrue(require("music.mini.next", "Next").isEnabled, "Next: the queue is kept")

        card.tap()
        let title = require("music.np.title", "Now Playing's title")
        let failedTitle = title.frame
        shot("now playing failed")

        require("music.np.next", "Now Playing's Next").tap()
        let probe = require("music.nowPlaying", timeout: 60, "the music probe")
        let playing = NSPredicate(format: "label CONTAINS 'state=playing'")
        if XCTWaiter().wait(for: [expectation(for: playing, evaluatedWith: probe)], timeout: 60) != .completed {
            fail("Next never played the kept track: \(probe.label)")
        }
        XCTAssertEqual(title.frame, failedTitle, "the title stays where it was as the failure line goes")
        shot("now playing next")

        require("music.np.close", "Now Playing's Close").tap()
        _ = require("music.mini.open", "the mini-player")
        shot("mini next")
    }
}
