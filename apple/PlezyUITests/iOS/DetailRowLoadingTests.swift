import XCTest

/// A movie's detail behind a slow server (`PLEZY_SLOW_SERVER`, a server whose requests for extras are held longer than
/// the item's): its action row comes in whole with its trailer button, never without it to re-centre as it lands.
final class DetailRowLoadingTests: PlezyUITestCase {
    func testTheActionRowComesInWithItsTrailer() throws {
        let server = ProcessInfo.processInfo.environment["PLEZY_SLOW_SERVER"] ?? ""
        try XCTSkipIf(server.isEmpty, "needs PLEZY_SLOW_SERVER: a server behind a proxy that holds the extras' requests")
        launchDev(arguments: ["--dev-server", server, "--dev-open-item", "Credits_Movie"])
        let play = require("detail.play", timeout: 90, "the movie's Play")
        let trailer = element("detail.trailer")
        let withTrailer = trailer.exists
        let frame = play.frame
        shot("row shown")
        _ = require("detail.trailer", timeout: 90, "the movie's trailer button")
        shot("trailer shown")
        XCTAssertTrue(withTrailer, "the row came in without its trailer button")
        XCTAssertEqual(play.frame, frame, "Play moved as the trailer button came in")
    }
}
