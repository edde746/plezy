import XCTest

/// The TV detail's studio, directors and rating under its rails: nothing in them takes focus without a director's page
/// to open, and focus on the last rail brings the page down to them, whole on screen.
final class DetailTvFactsTests: PlezyUITestCase {
    func testTheLastRailShowsTheFactsWhole() {
        launchDev(arguments: ["--dev-server", Self.testServer, "--dev-open-item", "Chapters_Movie"])
        require("detail.play", timeout: 90, "Chapters Movie's Play")
        let facts = require("detail.facts", timeout: 60, "the studio and the rating under the rails")
        // Down until focus stops moving: the last rail.
        var last = ""
        for _ in 0..<12 {
            pressAndSettle(.down)
            if focusedId == last { break }
            last = focusedId
        }
        XCTAssertFalse(last.hasPrefix("detail.facts"), "focus went into the facts: \(last)")
        shot("last rail", settled: true)
        let window = app.windows.firstMatch.frame
        let lines = facts.staticTexts.allElementsBoundByIndex.map(\.frame)
        XCTAssertFalse(lines.isEmpty, "the facts hold no line")
        for line in lines {
            XCTAssertTrue(window.contains(line), "a line of the facts, \(line), is outside the window \(window)")
        }
    }
}
