import XCTest

#if os(iOS)
/// Dynamic Type where text had fixed sizes or was cut short: at the accessibility size L (AX3, the app's own content
/// size at launch, `UIPreferredContentSizeCategoryName`) Search's result rows and a movie's tracks line on its detail
/// ("90p · H.264 · Off") are drawn larger than at the default size, as the text around them is, Home's hub headings
/// show whole beside a whole View all, and the player's title and times grow past AX1. At AX5 the detail keeps its
/// tracks line and its title grows.
final class LargeTextTests: PlezyUITestCase {
    private static let movie = "Maestro Movie"

    private static var server: String {
        let value = ProcessInfo.processInfo.environment["PLEZY_DEV_SERVER"] ?? ""
        return value.isEmpty ? "jellyfin=maestro:maestro@http://192.168.0.15:28096" : value
    }

    func testSearchRowsAndTheTracksLineFollowTheTextSize() throws {
        guard UIDevice.current.userInterfaceIdiom == .phone else {
            throw XCTSkip("typing into Search ends the app on the iPad simulator; the phones cover the rows")
        }
        let normal = heights(largeText: false)
        let large = heights(largeText: true)
        // The artwork keeps its size: the text grows the row past it.
        XCTAssertGreaterThan(large.row, normal.row + 4, "the movie's result row at AX3 (\(large.row)) against the default size (\(normal.row))")
        XCTAssertGreaterThan(large.tracks, normal.tracks * 1.5, "the tracks line at AX3 (\(large.tracks)) against the default size (\(normal.tracks))")
    }

    /// The player's title and times grow past the first accessibility size (AX1) to AX3, the times staying whole and
    /// clear of the timeline.
    func testPlayerTitleAndTimesGrowPastTheFirstAccessibilitySize() throws {
        guard UIDevice.current.userInterfaceIdiom == .phone else { throw XCTSkip("the phones' accessibility sizes") }
        let normal = playerFrames(size: nil, name: "default")
        let ax1 = playerFrames(size: "UICTContentSizeCategoryAccessibilityM", name: "ax1")
        let ax3 = playerFrames(size: "UICTContentSizeCategoryAccessibilityL", name: "ax3")
        XCTAssertGreaterThan(ax1.remaining.height, normal.remaining.height, "the time left at AX1 against the default size")
        XCTAssertGreaterThan(ax3.remaining.height, ax1.remaining.height + 4, "the time left at AX3 (\(ax3.remaining)) against AX1 (\(ax1.remaining))")
        XCTAssertGreaterThan(ax3.title.height, ax1.title.height + 4, "the title at AX3 (\(ax3.title)) against AX1 (\(ax1.title))")
        for frames in [normal, ax1, ax3] {
            for time in [frames.position, frames.remaining] {
                XCTAssertTrue(frames.window.contains(time), "the time \(time) whole in the window \(frames.window)")
                XCTAssertFalse(time.intersects(frames.scrub), "the time \(time) clear of the timeline \(frames.scrub)")
            }
        }
    }

    /// At the largest text size (AX5) a movie's detail keeps its tracks line, on lines of their own where one doesn't
    /// fit, and its title grows past its size at the default text size.
    func testDetailTitleAndTracksLineAtTheLargestTextSize() throws {
        guard UIDevice.current.userInterfaceIdiom == .phone else { throw XCTSkip("the phones' accessibility sizes") }
        let normal = detailFrames(size: nil, name: "default")
        _ = detailFrames(size: "UICTContentSizeCategoryAccessibilityL", name: "ax3")
        let ax5 = detailFrames(size: "UICTContentSizeCategoryAccessibilityXXXL", name: "ax5")
        XCTAssertGreaterThan(ax5.title.height, normal.title.height * 1.5, "the title at AX5 (\(ax5.title)) against the default size (\(normal.title))")
        guard let tracks = ax5.tracks else { return fail("no tracks line at AX5") }
        XCTAssertGreaterThan(tracks.height, (normal.tracks?.height ?? 0) * 1.5, "the tracks line at AX5 (\(tracks)) against the default size")
        // The page scrolls: whole across the window, wherever it is down the page.
        for (frame, what) in [(tracks, "the tracks line"), (ax5.title, "the title")] {
            XCTAssertTrue(frame.minX >= ax5.window.minX && frame.maxX <= ax5.window.maxX, "\(what) \(frame) across the window \(ax5.window)")
        }
    }

    private func textSize(_ size: String?) -> [String] {
        size.map { ["-UIPreferredContentSizeCategoryName", $0] } ?? []
    }

    /// The movie playing, paused with the controls up: their frames, shot as `name`.
    private func playerFrames(size: String?, name: String) -> (window: CGRect, title: CGRect, position: CGRect, remaining: CGRect, scrub: CGRect) {
        // The player holds landscape on a phone: the device turned to match, so the shots come out upright.
        turn(to: .landscapeLeft)
        addTeardownBlock { self.turn(to: .portrait) }
        launchDev(arguments: ["--dev-server", Self.server, "--dev-play", "jellyfin:\(Self.movie)"] + textSize(size))
        require("player.video", timeout: 90, "the player opening on \(Self.movie)")
        let playPause = element("player.playPause")
        for _ in 0..<3 where !playPause.isHittable {
            element("player.video").tap()
            _ = waitUntil(3) { playPause.isHittable }
        }
        if !playPause.isHittable { fail("no controls over \(Self.movie)") }
        playPause.tap()
        // The pause settles the frame and the times.
        Thread.sleep(forTimeInterval: 2)
        if !element("player.remaining").exists { element("player.video").tap() }
        let remaining = require("player.remaining", timeout: 5, "the time left")
        shot("\(name) player")
        return (screenFrame, require("player.title", "the title").frame, element("player.position").frame, remaining.frame,
                element("player.scrub").frame)
    }

    /// The movie's detail: its title's and tracks line's frames, shot as `name`.
    private func detailFrames(size: String?, name: String) -> (window: CGRect, title: CGRect, tracks: CGRect?) {
        launchDev(arguments: ["--dev-server", Self.server, "--dev-open-item", Self.movie] + textSize(size))
        let title = require("detail.title", timeout: 60, "\(Self.movie)'s detail")
        let tracks = element("detail.tracks")
        _ = tracks.exists(within: 30)
        // The artwork comes over the network.
        Thread.sleep(forTimeInterval: 3)
        shot("\(name) detail")
        return (screenFrame, title.frame, tracks.exists ? tracks.frame : nil)
    }

    /// At AX3 Home's hub headings show their titles whole, over more lines: each heading's View all stays whole on
    /// screen and clear of every other control. The View all card that ends a row's cards with a keyboard connected (the
    /// simulator's: `hub.viewAll`) scrolls sideways with them, off screen like them, and isn't a heading's.
    func testHomeHeadingsKeepTheirControlsWholeAtLargeText() throws {
        guard UIDevice.current.userInterfaceIdiom == .phone else { throw XCTSkip("the phones' accessibility sizes") }
        launchDev(arguments: ["--dev-server", Self.server, "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityL"])
        require("home.screen", timeout: 90, "Home")
        let headingViewAlls = app.buttons.matching(NSPredicate(format: "identifier ENDSWITH '.viewAll' AND identifier != 'hub.viewAll'"))
        _ = headingViewAlls.firstMatch.exists(within: 10)
        let window = app.windows.firstMatch.frame
        for _ in 0..<3 {
            shot("ax3 home")
            let buttons = app.buttons.allElementsBoundByIndex.map(\.frame).filter { !$0.isEmpty && window.intersects($0) }
            let viewAlls = headingViewAlls.allElementsBoundByIndex.map(\.frame)
            for frame in viewAlls where window.intersects(frame) && frame.maxY < window.maxY - 120 {
                XCTAssertTrue(window.contains(frame), "View all \(frame) whole in the window \(window)")
                for other in buttons where other != frame && !other.contains(frame) && !frame.contains(other) {
                    XCTAssertFalse(other.intersects(frame.insetBy(dx: 0.5, dy: 0.5)), "View all \(frame) clear of \(other)")
                }
            }
            app.swipeUp()
            // Lets the swipe's momentum settle before the next frames are read: nothing signals its end.
            Thread.sleep(forTimeInterval: 2)
        }
    }

    /// The movie's Search result row's height and its detail's tracks line's, at AX3 or the default text size.
    private func heights(largeText: Bool) -> (row: CGFloat, tracks: CGFloat) {
        let size = largeText ? ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityL"] : []
        let name = largeText ? "ax3" : "default"
        launchDev(arguments: ["--dev-open", "search", "--dev-server", Self.server] + size)
        require("search.screen", timeout: 90, "the Search screen")
        let field = requireSearchField("the search field")
        // XCUITest's own attribute, which its API doesn't name: the field takes the keys only once it has the focus.
        let hasFocus = { field.value(forKey: "hasKeyboardFocus") as? Bool == true }
        for _ in 0..<3 where !hasFocus() {
            field.tap()
            _ = waitUntil(1, hasFocus)
        }
        field.typeText(Self.movie)
        let result = app.descendants(matching: .any)
            .matching(NSPredicate(format: "identifier BEGINSWITH 'search.result.' AND label == %@", Self.movie)).firstMatch
        if !result.exists(within: 30) { fail("typing \(Self.movie) lists no \(Self.movie)") }
        _ = waitUntil(5) { result.isHittable }
        shot("\(name) search")
        let row = result.frame.height
        result.tap()
        require("detail.title", timeout: 30, "\(Self.movie)'s detail")
        let tracks = require("detail.tracks", timeout: 30, "\(Self.movie)'s tracks line")
        // The artwork comes over the network.
        Thread.sleep(forTimeInterval: 3)
        shot("\(name) detail")
        return (row, tracks.frame.height)
    }
}
#endif
