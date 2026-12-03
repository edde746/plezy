import XCTest

/// A card in one of Home's rows is as wide as the card of its shape in the library grid under the same window: Recently
/// Added in Movies' posters against Movies' Browse grid, Latest Albums in Music's squares against Music's, at the default
/// and the most compact library density. Each Home row and each grid kept as a screenshot, the widths printed. (The test
/// server's one library of wide cards, Home Videos, opens on its folders, not a grid.)
final class RowCardSizeTests: PlezyUITestCase {
    #if os(macOS)
    // The Mac runs reach the test servers through loopback tunnels: the local network needs a prompt answered.
    private nonisolated static let host = "127.0.0.1"
    #else
    private nonisolated static let host = "192.168.0.15"
    #endif

    private static var server: String {
        let value = ProcessInfo.processInfo.environment["PLEZY_DEV_SERVER"] ?? ""
        return value.isEmpty ? "jellyfin=maestro:maestro@http://\(host):28096" : value
    }

    /// The test server's libraries, in Home's order, their Home row's hub id, and the shape of their cards.
    private static let libraries: [(name: String, hub: String, shape: String)] = [
        ("Movies", "library.f137a2dd21bbc1b99aa5c0f6bf02a805.recent", "poster"),
        ("Music", "library.7e64e319657a9516ec78490da03edccb.latestalbums", "square"),
    ]

    func testRowCardsAreTheGridsCardsAtTheDefaultDensity() { check(density: 3) }

    func testRowCardsAreTheGridsCardsAtTheMostCompactDensity() { check(density: 1) }

    #if os(macOS)
    func testRowCardsAreTheGridsCardsInForceTvMode() { check(density: 3, settings: ["force_tv_mode=true"]) }
    #endif

    private func check(density: Int, settings: [String] = []) {
        launch("home", density: density, settings: settings)
        require("home.screen", timeout: 60, "Home")
        var rows: [String: CGFloat] = [:]
        // The window each launch has: the rows and the grids compare in windows of one size.
        let homeWindow = windowWidth
        for library in Self.libraries {
            let hub = app.descendants(matching: .any)
                .matching(NSPredicate(format: "identifier BEGINSWITH 'hub.' AND identifier ENDSWITH %@", library.hub)).firstMatch
            for _ in 0..<16 where !shown(hub) { scrollHome() }
            if !shown(hub) { return fail("Home's row of \(library.name)") }
            // Lets the row's cards lay out and their artwork load before the shot; nothing signals it.
            sleep(2)
            guard let width = cardWidth(in: cards(of: hub), shape: library.shape) else { return fail("\(library.name)'s row of \(library.shape) cards") }
            rows[library.name] = width
            shot("home \(library.name) density \(density)")
        }

        app.terminate()
        launch("libraries", density: density, settings: settings)
        require("libraries.screen", timeout: 60, "Libraries")
        let steps = LibrarySteps(test: self)
        for library in Self.libraries {
            steps.pickLibrary(library.name)
            steps.showLibraryTab("browse")
            require("libraries.grid", timeout: 30, "\(library.name)'s Browse grid")
            let grid = cards(of: app)
            // Until the grid shows the library's cards, of its shape: the last library's go first.
            var width: CGFloat?
            _ = waitUntil(30) {
                width = cardWidth(in: grid, shape: library.shape)
                return width != nil
            }
            guard let width, let row = rows[library.name] else { return fail("\(library.name)'s grid of \(library.shape) cards") }
            // Lets the cards' artwork load before the shot; nothing signals it.
            sleep(2)
            shot("\(library.name) grid density \(density)")
            let sizes = "\(row) pt in Home's row (window \(homeWindow) pt), \(width) pt in \(library.name)'s grid (window \(windowWidth) pt)"
            print("density \(density) \(library.shape): \(sizes)")
            XCTAssertEqual(row, width, accuracy: 1, "density \(density): a \(library.shape) card is \(sizes)")
        }
    }

    private var windowWidth: CGFloat {
        app.windows.firstMatch.exists ? app.windows.firstMatch.frame.width : app.frame.width
    }

    private func launch(_ destination: String, density: Int, settings: [String]) {
        launchDev(settings: ["library_density=\(density)"] + settings, arguments: ["--dev-server", Self.server, "--dev-open", destination])
    }

    private func cards(of root: XCUIElement) -> XCUIElementQuery {
        root.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'card.'"))
    }

    /// The width of `cards` of `shape` (their width over their height: a poster's 2:3, a square, a wide 16:9), nil
    /// without one. The narrowest: a focused card grows on Apple TV.
    private func cardWidth(in cards: XCUIElementQuery, shape: String) -> CGFloat? {
        let aspect: CGFloat = shape == "poster" ? 2.0 / 3.0 : shape == "square" ? 1 : 16.0 / 9.0
        let frames = cards.allElementsBoundByIndex.map(\.frame).filter { !$0.isEmpty }
        let shaped = frames.filter { abs($0.width / $0.height - aspect) < 0.08 }
        return shaped.map(\.width).min()
    }

    private func shown(_ element: XCUIElement) -> Bool {
        guard element.exists else { return false }
        let frame = element.frame
        let window = app.windows.firstMatch.exists ? app.windows.firstMatch.frame : app.frame
        return !frame.isEmpty && frame.minY >= window.minY && frame.minY < window.maxY - frame.height / 2
    }

    /// Home a step further down: a scroll on the Mac, a swipe on iPhone and iPad, Down on the remote.
    private func scrollHome() {
        #if os(macOS)
        // Right of the sidebar: Home's own element reaches under it, where it has no hit point.
        app.windows.firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.65, dy: 0.5)).scroll(byDeltaX: 0, deltaY: -240)
        #elseif os(iOS)
        element("home.screen").swipeUp(velocity: .slow)
        #else
        XCUIRemote.shared.press(.down)
        #endif
        // Lets the scroll come to rest before frames are read.
        sleep(1)
    }
}
