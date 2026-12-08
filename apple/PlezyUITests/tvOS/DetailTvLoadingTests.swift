import XCTest

/// The TV detail of a show behind a slow server (`PLEZY_SLOW_SERVER`, a server whose every request is held a few
/// seconds): its action row shows, Play focused, as soon as the item and the row's buttons are in, ahead of the
/// episodes, which come in under it without moving it.
final class DetailTvLoadingTests: PlezyUITestCase {
    func testPlayShowsFocusedAheadOfTheEpisodesWhichComeInUnderIt() throws {
        let server = ProcessInfo.processInfo.environment["PLEZY_SLOW_SERVER"] ?? ""
        try XCTSkipIf(server.isEmpty, "needs PLEZY_SLOW_SERVER: a server behind a proxy that holds each request")
        launchDev(arguments: ["--dev-server", server, "--dev-open-item", "Maestro_Show"])
        let play = require("detail.play", timeout: 90, "the show's Play")
        shot("play shown")
        XCTAssertFalse(element("detail.episodes").exists, "the episodes came in with Play: nothing showed ahead of them")
        XCTAssertTrue(waitUntil(10) { play.hasFocus }, "Play has no focus as it shows")
        let frame = play.frame
        _ = require("detail.episodes", timeout: 90, "the show's episodes")
        shot("episodes in")
        XCTAssertEqual(play.frame, frame, "Play moved as the episodes came in")
        XCTAssertTrue(play.hasFocus, "Play lost focus as the episodes came in")
    }
}
