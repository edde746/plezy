import XCTest

/// The top of every top-level screen against the test servers, in the dark theme, each kept as a screenshot at rest and
/// scrolled: Home, Libraries (Movies, Shows, Music, Home Videos, each in Browse), Discover, Live TV, Downloads, Search.
/// Library's header row lies whole on the screen, no control over another; its type is the row's last filter and shows
/// its symbol and the type shown (a phone's last is Sort & Filter, which holds it), read by VoiceOver with its name;
/// where iOS 27.1's vertical bar shows (the iPhone Duo), Library's Shuffle and ⋯ are in the bar's column, beside the
/// tabs, not in the row; and Home's and Discover's content scrolled up under the top of the window
/// fades there into the screen's black. Without Live TV on any server (Emby's lists no channels
/// without Emby Premiere) the chrome has no Live TV destination. The library picker names the library, Movies' and Music's
/// whole on iOS, and Movies' and Music's Shuffle is in the row or the ⋯ menu; where the vertical bar shows, nothing of
/// the content (Home's and Discover's shelves, Live TV's guide) runs on under its column.
final class ScreenTopsTests: PlezyUITestCase {
    private static let emby = "emby=maestro:maestro@\(testEmby)"

    private let seerrUrl = "\(testSeerr)/run/\(UUID().uuidString)"

    private func open(_ destination: String, screen: String, server: String = ScreenTopsTests.testServer, extra: [String] = []) {
        launchDev(settings: ["theme_mode=dark"], arguments: ["--dev-server", server, "--dev-open", destination] + extra)
        require(screen, timeout: 90, "the \(destination) screen")
        // The artwork comes over the network.
        sleep(5)
    }

    func testHome() {
        open("home", screen: "home.screen")
        shot("home")
        requireNothingUnderBar("Home's shelves")
        require("nav.live_tv", timeout: 30, "Live TV's destination (the Jellyfin server has Live TV)")
        XCTAssertFalse(element("home.liveTv").exists || element("home.downloads").exists, "Home's chips hold neither Live TV nor Downloads")
        scrollDown()
        shot("home scrolled")
        requireNothingUnderBar("Home's shelves scrolled")
        #if os(iOS)
        requireCardUnderTheTop("Home")
        let brightness = topBrightness()
        XCTAssertLessThan(brightness, 0.1, "Home's shelves fade into the black under the top of the window (brightness \(brightness))")
        #endif
    }

    func testHomeWithoutLiveTv() {
        open("home", screen: "home.screen", server: Self.emby)
        shot("home emby")
        XCTAssertFalse(element("nav.live_tv").exists(within: 10), "no Live TV destination with no server having it")
    }

    func testLibraryMovies() {
        library("Movies")
        requireLibraryNamed("Movies", whole: true)
        requireShuffleReachable()
        #if os(iOS)
        // A phone's Sort & Filter: one system menu of Sort By, the type and Filters.
        if element("libraries.options").exists {
            let steps = LibrarySteps(test: self)
            steps.pressInHeader("libraries.options", "Sort & Filter")
            for id in ["libraries.sort", "libraries.grouping", "libraries.filters"] {
                XCTAssertTrue(element(id).exists(within: 5), "Sort & Filter holds \(id)")
            }
            shot("sort and filter menu")
            steps.press(element("libraries.sort"))
            _ = steps.option("libraries.sort").exists(within: 5)
            shot("sort and filter sort by")
            XCTAssertTrue(steps.option("libraries.sort").exists, "Sort By opens the sort's options")
            steps.dismissMenu()
        }
        #endif
    }

    func testLibraryShows() {
        library("Shows")
        requireTypeLast()
        requireActionsWhereThePlatformPutsThem()
    }

    func testLibraryMusic() {
        library("Music")
        requireLibraryNamed("Music", whole: true)
        requireShuffleReachable()
    }

    func testLibraryHomeVideos() {
        library("Home Videos")
        requireLibraryNamed("Home Videos")
    }

    func testLibraryCodecSamples() {
        library("Codec Samples")
        requireLibraryNamed("Codec Samples", whole: true)
    }

    #if os(iOS)
    /// Library's header buttons take a press past their 32 pt glass, over Apple's 44 pt touch target: 4 pt under the
    /// sort's glass opens its options. A phone's row holds menus alone beside Shuffle, which take presses in their glass.
    func testLibraryHeaderControlsTakePressesPastTheirGlass() throws {
        open("libraries", screen: "libraries.screen")
        let steps = LibrarySteps(test: self)
        steps.pickLibrary("Movies")
        steps.showLibraryTab("browse")
        if steps.foldsOptions { throw XCTSkip("a phone's header row has no sort of its own") }
        pressPast("libraries.sort", below: true)
        XCTAssertTrue(steps.option("libraries.sort").exists(within: 5), "a press 4 pt under the sort's glass opens its options")
        shot("sort pressed under its glass")
        steps.dismissMenu()
    }

    /// Presses 4 pt past the glass of the header control `id` (its smallest element of that identifier), under it or
    /// over it, at its middle across.
    private func pressPast(_ id: String, below: Bool) {
        require(id, timeout: 30, id)
        let frames = app.descendants(matching: .any).matching(identifier: id).allElementsBoundByIndex.map(\.frame)
            .filter { !$0.isEmpty && $0.height < 100 }
        guard let glass = frames.min(by: { $0.width * $0.height < $1.width * $1.height }) else { return fail("no frame for \(id)") }
        let y = below ? glass.maxY + 4 : glass.minY - 4
        app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: glass.midX, dy: y)).tap()
    }

    /// iPhone's Libraries tab tapped again while it shows: Movies' grid, scrolled down past its first row, comes back to
    /// its top, its first card on the screen again.
    func testLibrariesTabReselectedScrollsToTheTop() throws {
        try XCTSkipIf(UIDevice.current.userInterfaceIdiom == .pad, "iPad's sidebar has no Libraries row to tap again")
        open("libraries", screen: "libraries.screen")
        let steps = LibrarySteps(test: self)
        steps.pickLibrary("Movies")
        steps.showLibraryTab("browse")
        let first = steps.prefixed("card.")
        if !first.exists(within: 30) { return fail("Movies' grid shows no card") }
        let id = first.identifier
        let card = element(id)
        for _ in 0..<3 { drag(from: 0.8, to: 0.2) }
        if steps.onScreen(card) { return fail("Movies' first card (\(id)) still shows after three drags down the grid") }
        shot("libraries scrolled")
        let tab = app.tabBars.buttons.matching(identifier: "nav.libraries").firstMatch
        (tab.exists(within: 5) ? tab : require("nav.libraries", "the Libraries tab")).tap()
        _ = waitUntil(5) { steps.onScreen(card) }
        shot("libraries tab tapped again")
        XCTAssertTrue(steps.onScreen(card), "the Libraries tab tapped again brings Movies' grid back to its first card (\(id))")
    }
    #endif

    func testExplore() {
        open("explore", screen: "explore.screen", extra: ["--dev-seerr", "maestro@plezy.test:maestro@\(seerrUrl)"])
        require("hub.explore:seerr:trending", timeout: 30, "Discover's Trending shelf")
        shot("explore", settled: true)
        requireNothingUnderBar("Discover's shelves")
        scrollDown()
        scrollDown()
        shot("explore scrolled")
        #if !os(tvOS)
        requireCardUnderTheTop("Discover")
        let brightness = topBrightness()
        XCTAssertLessThan(brightness, 0.1, "Discover's shelves fade into the black under the top of the window (brightness \(brightness))")
        #endif
    }

    func testLiveTv() {
        open("live_tv", screen: "livetv.screen")
        require("livetv.guide.channel.0", timeout: 60, "the guide's channels")
        shot("live tv", settled: true)
        requireNoOverlap(["livetv.tab.guide", "livetv.tab.whatsOn", "livetv.tab.recordings", "livetv.action.search", "livetv.action.refresh"])
        #if !os(tvOS)
        // The header row: the tabs' switch, the time navigation and the actions; another tab leaves the switch and the
        // row's trailing end (its right-most action: the tab's own come and go before it) where they were, the time
        // navigation gone with the guide.
        require("livetv.tabs", "livetv.tabs in the header row")
        // The switch's place is its first segment's: the control's own frame can span the row around it (beside the
        // vertical bar, where the switch is the row's one control on Scheduled).
        let switcher = require("livetv.tab.guide", "the switch's Guide segment")
        let actions = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'livetv.action.'"))
        let trailing = { actions.allElementsBoundByIndex.map(\.frame).filter { !$0.isEmpty }.max { $0.maxX < $1.maxX } ?? .null }
        let before = (switcher.frame, trailing())
        requireNoOverlap(["livetv.tabs", "livetv.action.search", "livetv.action.refresh", "livetv.guide.earlier", "livetv.guide.day", "livetv.guide.later"])
        XCTAssertTrue(element("livetv.guide.day").exists, "the guide's day picker in the header row")
        hit(require("livetv.tab.recordings", "Scheduled's segment"))
        XCTAssertTrue(element("livetv.guide.day").waitForNonExistence(timeout: 10), "the time navigation goes with the guide")
        shot("live tv scheduled", settled: true)
        let after = (switcher.frame, trailing())
        XCTAssertEqual(after.0.minX, before.0.minX, accuracy: 1, "the switch stays put across the tabs")
        XCTAssertEqual(after.0.minY, before.0.minY, accuracy: 1, "the switch stays put across the tabs")
        #if os(iOS)
        // The Mac's actions are the window toolbar's, which lays out its trailing items itself.
        XCTAssertEqual(after.1.maxX, before.1.maxX, accuracy: 1, "the row's last action stays put across the tabs")
        XCTAssertEqual(after.1.minY, before.1.minY, accuracy: 1, "the row's last action stays put across the tabs")
        #endif
        hit(require("livetv.tab.guide", "Guide's segment"))
        require("livetv.guide.day", timeout: 10, "the time navigation back with the guide")
        #endif
        let channel = require("livetv.guide.channel.0", "the first channel").frame
        let window = app.windows.firstMatch.frame
        requireNothingUnderBar(
            "the first channel's airings", top: (channel.minY - window.minY) / window.height, bottom: (channel.maxY - window.minY) / window.height
        )
        #if os(iOS)
        // Part of a half hour on: the time scrolled past the channel column held whole beside it.
        dragSideways(atY: channel.midY - window.minY, from: 0.7, to: 0.6)
        shot("live tv scrolled")
        #endif
    }

    #if !os(tvOS)
    func testDownloads() {
        open("downloads", screen: "downloads.screen")
        shot("downloads")
    }
    #endif

    func testSearch() {
        open("search", screen: "search.screen")
        shot("search")
    }

    #if os(iOS)
    /// The system's search field is Search's alone: no other destination shows it, nor Settings' page pushed over the
    /// hub, upright or turned (beside the iPhone Duo's vertical bar too), and Search still has it.
    func testSearchFieldOnSearchAlone() {
        let screens = [
            ("home", "home.screen"), ("libraries", "libraries.screen"), ("live_tv", "livetv.screen"),
            ("downloads", "downloads.screen"), ("settings", "settings.screen"),
        ]
        for orientation in [UIDeviceOrientation.portrait, .landscapeLeft] {
            let posture = orientation == .portrait ? "portrait" : "landscape"
            for (destination, screen) in screens {
                open(destination, screen: screen)
                // Every screen checked and shot, whichever shows the field (the launch stops at a first failure).
                continueAfterFailure = true
                turn(to: orientation)
                shot("\(destination) \(posture)")
                XCTAssertFalse(app.searchFields.firstMatch.exists, "\(destination) (\(posture)) shows no search field")
            }
            hit(require("settings.row.appearance", "Settings' Appearance row"))
            require("settings.page.appearance", "the Appearance page")
            shot("settings appearance \(posture)", settled: true)
            XCTAssertFalse(app.searchFields.firstMatch.exists, "Settings' Appearance page (\(posture)) shows no search field")
        }
        turn(to: .portrait)
        open("search", screen: "search.screen")
        requireSearchField("Search's system search field")
        shot("search")
    }
    #endif

    /// The library `title` in Browse, shot at rest and scrolled; its header row's controls each whole on the screen
    /// (beside the vertical bar, where it shows) and none over another.
    private func library(_ title: String) {
        open("libraries", screen: "libraries.screen")
        let steps = LibrarySteps(test: self)
        steps.pickLibrary(title)
        steps.showLibraryTab("browse")
        shot("libraries \(title)", settled: true)
        requireHeaderUnclipped()
        scrollDown()
        shot("libraries \(title) scrolled")
    }

    /// Library's header row: its filters lie whole inside the content area, and they, Shuffle and ⋯ lie side by side.
    /// A control's frame is its smallest element of that identifier, and no bar: iPad's toolbar carries its items' too.
    private func requireHeaderUnclipped() {
        let row = ["libraries.library", "libraries.view", "libraries.options", "libraries.sort", "libraries.filters", "libraries.grouping"]
        #if os(tvOS)
        // Apple TV's sidebar picks the library: the row starts with the view menu.
        require("libraries.view", timeout: 30, "Library's view menu")
        #else
        require("libraries.library", timeout: 30, "Library's library menu")
        #endif
        let frames = (row + ["libraries.shuffle", "libraries.more"]).compactMap { id -> (String, CGRect)? in
            let matches = app.descendants(matching: .any).matching(identifier: id).allElementsBoundByIndex.map(\.frame)
                .filter { !$0.isEmpty && $0.height < 100 }
            return matches.min { $0.width * $0.height < $1.width * $1.height }.map { (id, $0) }
        }
        let area = besideVerticalBar.insetBy(dx: -1, dy: -1)
        for (id, frame) in frames where row.contains(id) {
            XCTAssertTrue(area.contains(frame), "\(id) \(frame) is cut off by the edge of \(area)")
        }
        for (i, a) in frames.enumerated() {
            for b in frames.dropFirst(i + 1) {
                XCTAssertFalse(a.1.insetBy(dx: 1, dy: 1).intersects(b.1.insetBy(dx: 1, dy: 1)), "\(a.0) \(a.1) overlaps \(b.0) \(b.1)")
            }
        }
    }

    /// Library's type is the header row's last filter, its symbol before the type shown, read with its name; on a phone
    /// the last is Sort & Filter, which holds the type, its symbol alone.
    private func requireTypeLast() {
        if element("libraries.options").exists(within: 10) {
            let options = element("libraries.options")
            XCTAssertFalse(element("libraries.grouping").exists, "a phone's type is in Sort & Filter")
            XCTAssertLessThan(element("libraries.view").frame.midX, options.frame.midX, "the view comes before Sort & Filter")
            XCTAssertLessThan(options.frame.width, options.frame.height * 1.5, "Sort & Filter shows its symbol alone (\(options.frame.size))")
            return
        }
        let type = require("libraries.grouping", timeout: 30, "Library's type")
        // A Mac menu button carries its label as its title.
        let spoken = type.label.isEmpty ? type.title : type.label
        XCTAssertTrue(spoken.contains(":"), "the type reads its name and pick (\(spoken))")
        for other in ["libraries.view", "libraries.sort", "libraries.filters"] {
            let control = element(other)
            guard control.exists else { continue }
            XCTAssertLessThan(control.frame.midX, type.frame.midX, "\(other) comes before the type")
        }
        XCTAssertGreaterThan(type.frame.width, type.frame.height * 1.5, "the type names the type shown (\(type.frame.size))")
    }

    /// Where iOS 27.1's vertical bar shows, Library's ⋯ is in its column, beside the tabs, not in the header row.
    private func requireActionsWhereThePlatformPutsThem() {
        #if os(iOS)
        let tabs = require("nav.home", "the tabs").frame
        let settings = require(lastTab, "the tabs' last").frame
        guard abs(tabs.midX - settings.midX) < 1 else { return }
        let more = app.buttons.matching(NSPredicate(format: "label == %@", "Options")).firstMatch
        XCTAssertTrue(more.exists(within: 10), "Library's ⋯ shows")
        XCTAssertEqual(more.frame.midX, tabs.midX, accuracy: tabs.width, "Library's ⋯ is in the vertical bar's column")
        #endif
    }

    #if !os(tvOS)
    /// A tap (a click on the Mac) on `target`.
    private func hit(_ target: XCUIElement) {
        #if os(macOS)
        target.click()
        #else
        target.tap()
        #endif
    }
    #endif

    /// The controls `ids` that show lie side by side, none over another.
    private func requireNoOverlap(_ ids: [String]) {
        let frames = ids.map(element).filter(\.exists).map(\.frame)
        for (i, a) in frames.enumerated() {
            for b in frames.dropFirst(i + 1) {
                XCTAssertFalse(a.insetBy(dx: 1, dy: 1).intersects(b.insetBy(dx: 1, dy: 1)), "\(a) overlaps \(b)")
            }
        }
    }

    /// The library picker names the library `title` in the header row, which stays at the top as the grid scrolls:
    /// wider than the type, which shows its symbol alone; where `whole`, at least as wide as it takes to show all of
    /// `title` (`pickerWidth`), not cut short. A control's frame is its widest element of that identifier in the row's
    /// height (iPad's toolbar carries its items' too). On iOS: the Mac's menus report their labels' text alone.
    private func requireLibraryNamed(_ title: String, whole: Bool = false) {
        #if os(iOS)
        require("libraries.library", timeout: 30, "the library picker")
        func frame(_ id: String) -> CGRect? {
            app.descendants(matching: .any).matching(identifier: id).allElementsBoundByIndex.map(\.frame)
                .filter { !$0.isEmpty && $0.height < 100 }
                .max { $0.width < $1.width }
        }
        // Beside a phone's Sort & Filter, its symbol alone (iPad's and the Mac's type names the type shown).
        guard let picker = frame("libraries.library"), let type = frame("libraries.options") else { return }
        XCTAssertGreaterThan(picker.width, type.width + 16, "the library picker names \(title) (\(picker.size) beside the type's \(type.size))")
        if whole {
            let needed = pickerWidth(showing: title)
            XCTAssertGreaterThanOrEqual(picker.width, needed - 1, "the library picker shows \(title) whole (\(picker.width) of \(needed) pt)")
        }
        #endif
    }

    #if os(iOS)
    /// The narrowest the library picker shows `title` whole: the text in the row's font (subheadline, medium), the
    /// capsule's 12 pt insets, then the 6 pt gap and the chevron (caption, bold) after it. Cut short it is narrower by
    /// at least the cut letters' width less an ellipsis'.
    private func pickerWidth(showing title: String) -> CGFloat {
        let font = UIFont.systemFont(ofSize: UIFont.preferredFont(forTextStyle: .subheadline).pointSize, weight: .medium)
        let text = (title as NSString).size(withAttributes: [.font: font]).width
        let chevronFont = UIFont.systemFont(ofSize: UIFont.preferredFont(forTextStyle: .caption1).pointSize, weight: .bold)
        let chevron = UIImage(systemName: "chevron.down", withConfiguration: UIImage.SymbolConfiguration(font: chevronFont))?.size.width ?? 0
        return ceil(text) + 2 * 12 + 6 + chevron
    }
    #endif

    /// Library's Shuffle is in the header row (or the bar), else the ⋯ menu's first entry. The Mac leaves an open menu
    /// out of the element tree: on iOS.
    private func requireShuffleReachable() {
        #if os(iOS)
        let inRow = element("libraries.shuffle").exists(within: 5)
        // iPad's row has the room: it moves no action into the menu.
        if UIDevice.current.userInterfaceIdiom == .pad { XCTAssertTrue(inRow, "Shuffle in iPad's header row") }
        guard !inRow else { return }
        let steps = LibrarySteps(test: self)
        let more = require("libraries.more", timeout: 10, "the ⋯ menu")
        let glyph = more.images["ellipsis"]
        (glyph.exists ? glyph : more).coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        XCTAssertTrue(element("libraries.shuffle").exists(within: 10), "Shuffle in the ⋯ menu, which the row has no room for")
        shot("libraries shuffle in more")
        steps.dismissMenu()
        #endif
    }

    /// Where iOS 27.1's vertical bar shows (`besideVerticalBar`), the gap between the content's safe area and the
    /// bar's column from `top` to `bottom` (of the window's height; by default its upper part, beside the clock and the
    /// bar's first buttons) shows the screen's background alone: nothing of the content (a shelf's cards, the guide's
    /// airings) runs on under the column.
    private func requireNothingUnderBar(_ what: String, top: CGFloat = 0.1, bottom: CGFloat = 0.45) {
        #if os(iOS)
        let window = app.windows.firstMatch.frame
        let area = besideVerticalBar
        guard area != window else { return }
        let x = area.maxX < window.maxX ? area.maxX - 12 : area.minX + 2
        let strip = CGRect(x: x - window.minX, y: window.height * top, width: 10, height: window.height * (bottom - top))
        // Nothing brighter than the background (the strip's median): the bar's own glass darkens its edge, a card or a
        // title runs brighter.
        let pixels = pixelBrightness(of: strip).sorted()
        let background = pixels.isEmpty ? 0 : pixels[pixels.count / 2], brightest = pixels.last ?? 1
        XCTAssertLessThan(brightest - background, 0.05, "\(what) run on under the vertical bar's column (brightness \(brightest) over the background's \(background) at \(strip))")
        #endif
    }

    private func scrollDown() { drag(from: 0.7, to: 0.35) }

    /// The content moved by part of the window, without a fling (the Mac: a scroll over it), then left to settle.
    private func drag(from: CGFloat, to: CGFloat) {
        #if os(tvOS)
        for _ in 0..<3 { XCUIRemote.shared.press(to > from ? .up : .down) }
        #elseif os(macOS)
        app.windows.firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.6, dy: 0.6)).scroll(byDeltaX: 0, deltaY: (to - from) * 700)
        #else
        let area = besideVerticalBar
        let window = app.windows.firstMatch.frame
        let x = (area.midX - window.minX) / window.width
        let start = app.coordinate(withNormalizedOffset: CGVector(dx: x, dy: from))
        start.press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: x, dy: to)), withVelocity: .slow, thenHoldForDuration: 0.3)
        #endif
        // Lets the scroll come to rest before a shot or a brightness reading.
        sleep(2)
    }

    /// The mean brightness (0 black to 1 white) of a strip across the window's top, mid-width.
    private func topBrightness() -> Double { brightness(of: topStrip) }

    private var topStrip: CGRect {
        let width = app.windows.firstMatch.frame.width
        return CGRect(x: width * 0.35, y: 2, width: width * 0.3, height: 4)
    }

    /// `page` scrolled on, by a few steps at most, until a card lies under the window's top strip: with none there, black
    /// says nothing of a fade.
    private func requireCardUnderTheTop(_ page: String) {
        let origin = app.windows.firstMatch.frame.origin
        let strip = topStrip.offsetBy(dx: origin.x, dy: origin.y)
        let cards = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'card.'"))
        let under = { cards.allElementsBoundByIndex.contains { $0.exists && $0.frame.intersects(strip) } }
        for _ in 0..<8 where !under() { drag(from: 0.6, to: 0.5) }
        XCTAssertTrue(under(), "\(page): no card lies under the top of the window after scrolling")
    }

    /// The mean brightness (0 black to 1 white) of `strip`, in points from the window's top leading corner.
    private func brightness(of strip: CGRect) -> Double {
        let pixels = pixelBrightness(of: strip)
        return pixels.isEmpty ? 1 : pixels.reduce(0, +) / Double(pixels.count)
    }

    /// The brightness (0 black to 1 white) of each pixel of `strip`, in points from the window's top leading corner;
    /// none where the screenshot can't be read.
    private func pixelBrightness(of strip: CGRect) -> [Double] {
        let window = app.windows.firstMatch
        let frame = window.frame
        let shot = window.screenshot()
        #if os(macOS)
        guard let image = shot.image.cgImage(forProposedRect: nil, context: nil, hints: nil) else { return [] }
        #else
        guard let image = shot.image.cgImage else { return [] }
        #endif
        let scale = CGFloat(image.width) / frame.width
        let crop = CGRect(x: strip.minX * scale, y: strip.minY * scale, width: strip.width * scale, height: strip.height * scale).integral
        guard let part = image.cropping(to: crop) else { return [] }
        let width = part.width, height = part.height
        var pixels = [UInt8](repeating: 0, count: width * height * 4)
        let drawn = pixels.withUnsafeMutableBytes { bytes in
            CGContext(
                data: bytes.baseAddress, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width * 4,
                space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
            ).map { $0.draw(part, in: CGRect(x: 0, y: 0, width: width, height: height)); return true } ?? false
        }
        guard drawn else { return [] }
        return (0..<(width * height)).map { pixel in
            Double(Int(pixels[pixel * 4]) + Int(pixels[pixel * 4 + 1]) + Int(pixels[pixel * 4 + 2])) / (3 * 255)
        }
    }
}
