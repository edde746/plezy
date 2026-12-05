import XCTest

/// A fling with the keyboard up, which the fling puts away, carries Search's results and Explore's search results under
/// the finger as the same fling with the keyboard down does, and on from where the finger let go, never jumping back.
/// The app's frames (`-scrollTraceFile`, the Debug build's scroll trace: the main scroll view's offset and state each
/// frame) tell how each fling went.
final class ScrollFlingTests: PlezyUITestCase {
    private nonisolated static let host = "192.168.0.15"

    private var server: String {
        let value = ProcessInfo.processInfo.environment["PLEZY_DEV_SERVER"] ?? ""
        return value.isEmpty ? "jellyfin=maestro:maestro@http://\(Self.host):28096" : value
    }

    private let seerrUrl = "\(ProcessInfo.processInfo.environment["PLEZY_SEERR_URL"] ?? "http://\(ScrollFlingTests.host):28099")/run/\(UUID().uuidString)"

    private let trace = (
        (ProcessInfo.processInfo.environment["PLEZY_EXCHANGE"].flatMap { $0.isEmpty ? nil : $0 } ?? NSTemporaryDirectory()) as NSString
    ).appendingPathComponent("scroll-\(UUID().uuidString).trace")

    func testSearchFlingWithTheKeyboardUp() throws {
        launchDev(arguments: ["--dev-open", "search", "--dev-server", server, "-scrollTraceFile", trace])
        let field = requireSearchField("Search's field")
        let hasFocus = { field.value(forKey: "hasKeyboardFocus") as? Bool == true }
        for _ in 0..<3 where !hasFocus() {
            field.tap()
            _ = waitUntil(3, hasFocus)
        }
        field.typeText("a")
        let row = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'search.result.'")).firstMatch
        if !row.exists(within: 30) { return fail("Search lists nothing for a") }
        compareFlings("Search's results")
    }

    func testExploreFlingWithTheKeyboardUp() throws {
        launchDev(arguments: ["--dev-open", "explore", "--dev-seerr", "maestro@plezy.test:maestro@\(seerrUrl)", "-scrollTraceFile", trace])
        require("hub.explore:seerr:popularMovies", timeout: 60, "the Popular Movies shelf")
        let field = require("explore.search", "the search field")
        field.tap()
        field.typeText("a")
        if !element("catalogSearch.results").exists(within: 30) { return fail("Explore's search lists nothing for a") }
        compareFlings("Explore's search results")
    }

    /// A fling up with the keyboard as it is, the page back at its top, the same fling again with the keyboard gone:
    /// the first carries the page under the finger as the second does, and the page goes on from where the finger let
    /// it go, never back behind it. How far each went in all is reported, not compared: a drag held up while the
    /// keyboard goes leaves slower whenever the hold falls in its last moments.
    private func compareFlings(_ page: String) {
        sleep(2)
        let keyboardUp = app.keyboards.firstMatch.exists
        shot("keyboard up")
        fling()
        shot("after the first fling")
        for _ in 0..<4 { app.swipeDown(velocity: .fast) }
        sleep(2)
        fling()
        // The trace's last frames written.
        sleep(1)
        let flings = flingsUp()
        guard flings.count == 2 else { return fail("\(page): the trace holds \(flings.count) flings up, not 2") }
        let (first, second) = (flings[0], flings[1])
        let line = "\(page), keyboard \(keyboardUp ? "up" : "down") then down: under the finger \(Int(first.carried)) and \(Int(second.carried)) pt, "
            + "back behind the finger \(Int(first.back)) and \(Int(second.back)) pt, in all \(Int(first.travel)) and \(Int(second.travel)) pt"
        print("FLING \(line)")
        let report = XCTAttachment(string: line)
        report.name = "flings"
        report.lifetime = .keepAlways
        add(report)
        if first.carried < second.carried * 0.6 { fail("\(page): the page didn't follow the finger with the keyboard up (\(line))") }
        if first.back >= 1 { fail("\(page): the page went back behind the finger with the keyboard up (\(line))") }
    }

    /// A fast fling up from the window's middle, above the keyboard (a drag over its keys types): a third of the
    /// window's height at three windows' heights a second. XCUITest waits for the page to come to rest.
    private func fling() {
        let window = app.windows.firstMatch.frame
        let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        start.press(
            forDuration: 0.03, thenDragTo: start.withOffset(CGVector(dx: 0, dy: -window.height / 3)),
            withVelocity: XCUIGestureVelocity(window.height * 3), thenHoldForDuration: 0
        )
        sleep(4)
    }

    /// The trace's flings up (the offset growing): how far the page went under the finger (to the first frame of its
    /// deceleration), how far back behind that it went while decelerating, and how far it went in all (to its rest).
    private func flingsUp() -> [(carried: Double, back: Double, travel: Double)] {
        guard let data = FileManager.default.contents(atPath: trace) else { return [] }
        let values = data.withUnsafeBytes { Array($0.bindMemory(to: Double.self)) }
        let frames = stride(from: 0, to: values.count - 2, by: 3).map { (y: values[$0 + 1], state: values[$0 + 2]) }
        var flings: [(carried: Double, back: Double, travel: Double)] = []
        var index = 1
        while index < frames.count {
            guard frames[index].state == 1, frames[index - 1].state != 1 else {
                index += 1
                continue
            }
            let start = frames[index - 1].y
            var end = index
            while end < frames.count, frames[end].state == 1 { end += 1 }
            let released = frames[min(end, frames.count - 1)].y
            var lowest = released
            while end < frames.count, frames[end].state == 2 {
                lowest = min(lowest, frames[end].y)
                end += 1
            }
            let rest = frames[min(end, frames.count - 1)].y
            if rest > start { flings.append((carried: released - start, back: released - lowest, travel: rest - start)) }
            index = end
        }
        return flings
    }
}
