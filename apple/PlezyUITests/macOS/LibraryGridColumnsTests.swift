import XCTest

/// The Mac's library grid at the compact, default and roomiest density settings against the test Jellyfin server: as few
/// columns as keep each poster at most 140, 210 and 280 points wide, the grid's width over that width with a gap after
/// it, rounded up. Each density kept as a screenshot.
final class LibraryGridColumnsTests: PlezyUITestCase {
    // The Mac runs reach the test servers through loopback tunnels: the local network needs a prompt answered.
    private static var server: String {
        let value = ProcessInfo.processInfo.environment["PLEZY_DEV_SERVER"] ?? ""
        return value.isEmpty ? "jellyfin=maestro:maestro@http://127.0.0.1:28096" : value
    }

    func testDensityOne() { check(density: 1, most: 140) }

    func testDensityThree() { check(density: 3, most: 210) }

    func testDensityFive() { check(density: 5, most: 280) }

    private func check(density: Int, most: CGFloat) {
        launchDev(settings: ["library_density=\(density)"], arguments: ["--dev-server", Self.server, "--dev-open", "libraries"])
        require("libraries.screen", timeout: 60, "Libraries")
        let steps = LibrarySteps(test: self)
        steps.pickLibrary("Movies")
        steps.showLibraryTab("browse")
        require("libraries.grid", timeout: 30, "the Browse grid")
        let cards = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'card.'"))
        if !cards.firstMatch.exists(within: 30) { fail("the grid's cards") }
        // Lets the cards' artwork load before the shot; nothing signals it.
        sleep(4)
        shot("density \(density)")
        let frames = cards.allElementsBoundByIndex.map(\.frame).filter { !$0.isEmpty }
        guard let top = frames.map(\.minY).min() else { return fail("no card frames") }
        let row = frames.filter { abs($0.minY - top) < 1 }.sorted { $0.minX < $1.minX }
        guard row.count > 1, let first = row.first, let last = row.last else { return fail("one card in the first row") }
        let gap = row[1].minX - first.maxX
        let width = last.maxX - first.minX
        let expected = Int((width / (most + gap)).rounded(.up))
        print("density \(density): \(row.count) columns across \(width) pt, cells \(first.width) pt, gap \(gap) pt")
        XCTAssertEqual(row.count, expected, "density \(density): \(row.count) columns across \(width) pt")
    }
}
