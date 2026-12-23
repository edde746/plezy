import XCTest
#if os(iOS)
import UIKit
#endif

/// Libraries' behaviour against the server `PLEZY_DEV_SERVER` names (the default seeded Jellyfin or Emby, as `maestro`,
/// its administrator): swiping between tabs that keep their scroll position and Browse kept in place as the window's
/// width changes under a pushed screen (iPhone, iPad), pull to refresh, the sort menu's direction, the grid's gutter
/// following the grid spacing setting live, the filter editor committing its edits however it closes (Apple TV: the
/// filters' menu applying each pick), the alphabet index's drag and keys, a folder's Play/Shuffle menu, Manage
/// libraries' admin menu (a scan asked first; none for a user who isn't an administrator), and on Apple TV Up from the
/// first row of Collections, Genres and the folder tree to the header row and Down from the header row to Browse's
/// Retry.
final class LibraryOptionsTests: PlezyUITestCase {
    // MARK: - Tabs

    #if os(iOS)
    /// A swipe moves from Browse to the next tab and back, and Browse is still where it was scrolled to.
    func testTabsSwipeAndKeepTheirScroll() throws {
        try launch()
        steps.pickLibrary("Movies")
        let grid = require("libraries.grid", timeout: 30, "the Browse grid")
        let alpha = steps.card(prefix: "Alpha Archive")
        XCTAssertTrue(alpha.exists(within: 30), "the first title")
        _ = waitUntil(5) { grid.isHittable }
        grid.swipeUp(velocity: .slow)
        _ = waitUntil(5) { !visible(alpha) }
        XCTAssertFalse(visible(alpha), "the grid scrolled")
        swipe(from: 0.9, to: 0.1)
        XCTAssertTrue(waitUntil(10) { viewShown("Collections") }, "a swipe moves to the next tab")
        // Lets the page finish sliding in before the shot.
        sleep(2)
        shot("swiped to collections")
        swipe(from: 0.1, to: 0.9)
        XCTAssertTrue(waitUntil(10) { viewShown("Browse") }, "a swipe back moves to Browse")
        // Gives a stray scroll reset time to show before checking Browse kept its place.
        sleep(2)
        XCTAssertFalse(visible(alpha), "Browse kept its scroll position")
        shot("back on browse")
    }

    /// Shuffle library shows the loading dialog with Cancel while the queue loads, and Cancel closes it with nothing
    /// played. The test's proxy holds the queue's request (Jellyfin and Emby's items, Plex's play queue) until Cancel.
    func testShuffleLibraryShowsItsLoadingDialogAndCancels() throws {
        let spec = try steps.libraryServer()
        guard let upstream = ServerProxy.upstream(of: spec), let proxy = ServerProxy(upstream: upstream) else {
            return fail("no proxy on the loopback in front of \(spec)")
        }
        addTeardownBlock { proxy.stop() }
        try launch(server: proxy.server(for: spec))
        steps.pickLibrary("Movies")
        _ = require("libraries.grid", timeout: 60, "the Browse grid")
        proxy.hold(everyPathContaining: "/Items")
        proxy.hold(everyPathContaining: "/playQueues")
        if !element("libraries.shuffle").exists { steps.press(require("libraries.more", timeout: 10, "the more menu")) }
        steps.press(require("libraries.shuffle", timeout: 10, "Shuffle library"))
        let cancel = require("launching.cancel", timeout: 10, "the loading dialog's Cancel while the queue loads")
        shot("shuffle loading")
        steps.press(cancel)
        XCTAssertTrue(waitUntil(10) { !element("launching.dialog").exists }, "Cancel closes the loading dialog")
        proxy.release()
        XCTAssertFalse(waitUntil(3) { element("player.surface").exists }, "nothing plays once the held request is answered")
        XCTAssertTrue(element("libraries.grid").exists, "Browse is still shown")
        shot("shuffle cancelled")
    }

    /// Mostly vertical drags on Browse's grid, a little sideways (40 to 60 points across 400 up or down, slow and fast;
    /// straight, and bent as a thumb's that starts aslant, `TouchPath`), scroll the grid alone: the pager
    /// (`libraries.pager`, the probe of its place) never leaves Browse's page, during the drags or after them.
    func testADiagonalDragScrollsTheGridAlone() throws {
        try launch()
        steps.pickLibrary("Movies")
        let grid = require("libraries.grid", timeout: 30, "the Browse grid")
        let alpha = steps.card(prefix: "Alpha Archive")
        XCTAssertTrue(alpha.exists(within: 30), "the first title")
        _ = waitUntil(5) { grid.isHittable }
        let start = pagerPlace()
        let drags: [(dx: CGFloat, dy: CGFloat, velocity: XCUIGestureVelocity)] = [
            (40, -400, .slow), (60, -400, .fast), (-50, 400, .slow), (-60, 400, .fast),
            (50, -400, .default), (-40, 400, .default),
        ]
        for drag in drags {
            let from = grid.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: drag.dy < 0 ? 0.8 : 0.25))
            from.press(forDuration: 0.05, thenDragTo: from.withOffset(CGVector(dx: drag.dx, dy: drag.dy)), withVelocity: drag.velocity, thenHoldForDuration: 0)
            // Lets the grid's momentum and any page settling end before the next drag.
            sleep(2)
            print("drag \(drag.dx) by \(drag.dy): \(pagerPlace()), first title shows \(visible(alpha))")
        }
        let frame = grid.frame
        let top = CGPoint(x: frame.midX, y: frame.minY + frame.height * 0.25)
        let foot = CGPoint(x: frame.midX, y: frame.minY + frame.height * 0.8)
        let bents: [(name: String, from: CGPoint, by: CGVector, lead: CGVector, seconds: TimeInterval)] = [
            ("up, starting aslant, quick", foot, CGVector(dx: 50, dy: -400), CGVector(dx: 12, dy: -8), 0.25),
            ("down, starting aslant, quick", top, CGVector(dx: -50, dy: 400), CGVector(dx: -12, dy: 8), 0.25),
            ("up, starting aslant, slow", foot, CGVector(dx: 40, dy: -400), CGVector(dx: 10, dy: -7), 0.8),
            ("down, starting aslant, slow", top, CGVector(dx: -40, dy: 400), CGVector(dx: -10, dy: 7), 0.8),
            ("up, starting at a third across", foot, CGVector(dx: 60, dy: -400), CGVector(dx: 15, dy: -8), 0.35),
            ("down, starting at a third across", top, CGVector(dx: -60, dy: 400), CGVector(dx: -15, dy: 8), 0.35),
        ]
        for bent in bents {
            TouchPath.drag(TouchPath.bent(from: bent.from, by: bent.by, lead: bent.lead, seconds: bent.seconds))
            // Lets the grid's momentum and any page settling end before the next drag.
            sleep(2)
            print("\(bent.name): \(pagerPlace()), first title shows \(visible(alpha))")
            if bent.by.dy < 0 { XCTAssertFalse(visible(alpha), "the grid scrolls up: \(bent.name)") }
        }
        let end = pagerPlace()
        XCTAssertTrue(viewShown("Browse"), "the drags leave Browse shown")
        XCTAssertLessThanOrEqual(end.drift, 0.5, "the pager moved off Browse's page during the drags: \(end)")
        XCTAssertEqual(end.offset, start.offset, accuracy: 0.5, "the pager is back on Browse's page: \(start) then \(end)")
        shot("browse after the drags")
    }

    /// Whatever moves it, the pager comes to rest on a page: a swipe held halfway and let go, a diagonal flick, drags as
    /// much across as down, a drag up then across, swipes that bend up or down (`TouchPath`), two swipes in quick
    /// succession, a swipe over the grid's momentum, a short flick across, a long press then a drag across, and a turn of
    /// the phone between them.
    func testThePagerComesToRestOnAPage() throws {
        // A dozen moves, each left to settle; an iPad's tree is slow to read.
        executionTimeAllowance = 600
        try launch()
        steps.pickLibrary("Movies")
        let grid = require("libraries.grid", timeout: 30, "the Browse grid")
        XCTAssertTrue(steps.card(prefix: "Alpha Archive").exists(within: 30), "the first title")
        _ = waitUntil(5) { grid.isHittable }
        let screen = element("libraries.screen")
        func at(_ x: CGFloat, _ y: CGFloat) -> XCUICoordinate { screen.coordinate(withNormalizedOffset: CGVector(dx: x, dy: y)) }
        func drag(_ from: XCUICoordinate, _ to: XCUICoordinate, _ velocity: XCUIGestureVelocity, hold: TimeInterval = 0) {
            from.press(forDuration: 0.05, thenDragTo: to, withVelocity: velocity, thenHoldForDuration: hold)
        }
        func point(_ x: CGFloat, _ y: CGFloat) -> CGPoint {
            CGPoint(x: screen.frame.minX + screen.frame.width * x, y: screen.frame.minY + screen.frame.height * y)
        }
        func bent(_ x: CGFloat, _ y: CGFloat, by: CGVector, lead: CGVector, seconds: TimeInterval) {
            TouchPath.drag(TouchPath.bent(from: point(x, y), by: by, lead: lead, seconds: seconds))
        }
        let moves: [(String, () -> Void)] = [
            ("half a swipe held", { drag(at(0.8, 0.6), at(0.4, 0.6), .slow, hold: 1) }),
            ("half a swipe back held", { drag(at(0.2, 0.6), at(0.65, 0.6), .slow, hold: 1) }),
            ("a diagonal flick", { drag(at(0.7, 0.8), at(0.4, 0.4), .fast) }),
            ("a slow drag as much across as up", { drag(at(0.7, 0.7), at(0.35, 0.5), .slow) }),
            ("a slow drag as much across as down", { drag(at(0.3, 0.4), at(0.65, 0.6), .slow) }),
            ("a drag up then across", { drag(at(0.5, 0.8), at(0.5, 0.5), .slow); drag(at(0.5, 0.5), at(0.2, 0.5), .fast) }),
            ("a swipe across that bends up", { bent(0.7, 0.8, by: CGVector(dx: -80, dy: -350), lead: CGVector(dx: -30, dy: -3), seconds: 0.3) }),
            ("a swipe across that bends down", { bent(0.3, 0.3, by: CGVector(dx: 80, dy: 350), lead: CGVector(dx: 30, dy: 3), seconds: 0.3) }),
            ("a slow swipe across that bends up", { bent(0.6, 0.8, by: CGVector(dx: -120, dy: -300), lead: CGVector(dx: -40, dy: -5), seconds: 1) }),
            ("two swipes in quick succession", { drag(at(0.8, 0.6), at(0.2, 0.6), .fast); drag(at(0.2, 0.6), at(0.8, 0.6), .fast) }),
            ("a swipe over the grid's momentum", { drag(at(0.5, 0.85), at(0.5, 0.2), .fast); drag(at(0.8, 0.5), at(0.3, 0.5), .fast) }),
            ("a short flick across", { drag(at(0.6, 0.5), at(0.5, 0.5), .fast) }),
            ("a long press then a drag across", {
                at(0.3, 0.5).press(forDuration: 0.8, thenDragTo: at(0.75, 0.5), withVelocity: .default, thenHoldForDuration: 0)
                // Closes the card's menu if the press opened one: a tap on the dimmed screen away from it.
                if self.steps.prefixed("menu.").exists { at(0.9, 0.5).tap() }
            }),
            ("a turn to landscape", { XCUIDevice.shared.orientation = .landscapeLeft }),
            ("a diagonal drag in landscape", { drag(at(0.6, 0.8), at(0.5, 0.2), .default) }),
            ("a turn back", { XCUIDevice.shared.orientation = .portrait }),
        ]
        var stuck: [String] = []
        for (name, move) in moves {
            move()
            // Lets the pager's paging and the grid's momentum end.
            sleep(3)
            let place = pagerPlace()
            print("\(name): \(place), view \(element("libraries.view").label)")
            if !(place.width > 0) || abs(place.offset - (place.offset / place.width).rounded() * place.width) > 0.5 {
                stuck.append("\(name): \(place)")
                shot("stuck after \(name)")
            }
        }
        XCUIDevice.shared.orientation = .portrait
        XCTAssertTrue(stuck.isEmpty, "the pager came to rest between pages: \(stuck.joined(separator: "; "))")
    }

    /// A card's menu that opens over the header row (a card at the foot of Browse) runs the entry where it covers the
    /// row's glass, which doesn't take the tap while a menu is open (`OpenItemMenu`); the mark is undone after. Where no
    /// entry reaches the row the test skips: iPhone's and iPad's one-line rows sit above the menus' entries, a menu's
    /// title alone over them.
    func testCardMenuEntryOverTheHeaderRowRuns() throws {
        try launch()
        steps.pickLibrary("Movies")
        require("libraries.grid", timeout: 30, "the Browse grid")
        XCTAssertTrue(steps.card(prefix: "Alpha Archive").exists(within: 30), "the first title")
        // Lets the grid finish laying out before the cards' frames are read.
        sleep(2)
        let header = ["libraries.library", "libraries.view", "libraries.grouping", "libraries.sort", "libraries.filters", "libraries.shuffle", "libraries.more"]
        guard let entry = menuEntryOverGlass(header, pressing: NSPredicate(format: "identifier BEGINSWITH 'card.'")) else {
            throw XCTSkip("no card's menu opens over the header row")
        }
        shot("\(entry.id) over \(entry.glass)")
        tap(at: entry.point)
        if !element(entry.id).waitForNonExistence(timeout: 5) {
            fail("\(entry.id) over \(entry.glass) doesn't run: the menu stays open")
        }
        shot("after \(entry.id)")
        // The mark undone, its other entry tapped clear of the glass.
        let undo = ["menu.watch": "menu.unwatch", "menu.unwatch": "menu.watch"][entry.id]
        if let undo {
            require("menu.message", timeout: 15, "the mark's message")
            element(entry.target).coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).press(forDuration: 1.0)
            require(undo, timeout: 10, "the reopened menu offering \(undo)").coordinate(withNormalizedOffset: CGVector(dx: 0.9, dy: 0.5)).tap()
            require("menu.message", timeout: 15, "the undone mark's message")
        }
    }

    #if os(iOS)
    /// The header row's ⋯ and, on a phone, Sort & Filter take presses over Apple's 44 pt touch target: a press 5 pt past
    /// each edge of their glass opens the menu, but where the point is in a neighbour's target too (8 pt between glass).
    func testHeaderMenusTakePressesPastTheirGlass() throws {
        try launch()
        steps.pickLibrary("Movies")
        require("libraries.grid", timeout: 30, "the Browse grid")
        XCTAssertTrue(steps.card(prefix: "Alpha Archive").exists(within: 30), "the first title")
        shot("header at rest")
        let header = ["libraries.library", "libraries.view", "libraries.options", "libraries.shuffle", "libraries.more"]
        var menus = [("libraries.more", "libraries.refresh")]
        if UIDevice.current.userInterfaceIdiom == .phone { menus.append(("libraries.options", "libraries.sort")) }
        for (id, entry) in menus {
            for (name, edge) in [("leading", CGRectEdge.minXEdge), ("trailing", .maxXEdge), ("top", .minYEdge), ("bottom", .maxYEdge)] {
                guard pressTouchTargetEdge(id, edge, neighbours: header.filter { $0 != id }) else { continue }
                require(entry, timeout: 10, "\(id)'s menu from a press past its glass's \(name) edge")
                shotOfMenu("\(id) from past its \(name) edge")
                app.coordinate(withNormalizedOffset: CGVector(dx: 0.02, dy: 0.5)).tap()
                if !element(entry).waitForNonExistence(timeout: 5) { fail("\(id)'s menu stays open") }
            }
        }
    }
    #endif

    /// The window's width changing under a pushed screen (turned either way; iPad's sidebar hidden is the same
    /// change) leaves Browse in place when the screen pops: its first card starts at the chip row's leading edge.
    func testBrowseKeepsItsPlaceAcrossAWidthChange() throws {
        try launch()
        steps.pickLibrary("Movies")
        require("libraries.grid", timeout: 30, "the Browse grid")
        let alpha = steps.card(prefix: "Alpha Archive")
        XCTAssertTrue(alpha.exists(within: 30), "the first title")
        _ = waitUntil(5) { alpha.isHittable }
        defer { turn(to: .portrait) }
        var widths: Set<CGFloat> = []
        for (orientation, name) in [(UIDeviceOrientation.landscapeLeft, "landscape"), (.portrait, "portrait")] {
            steps.press(alpha)
            require("detail.screen", timeout: 20, "Alpha Archive's detail")
            turn(to: orientation)
            // Lets the rotation finish before the window's width is read; nothing signals its end.
            sleep(2)
            widths.insert(app.windows.firstMatch.frame.width)
            backButton.tap()
            XCTAssertTrue(alpha.exists(within: 10), "back on Browse")
            _ = waitUntil(5) { abs(alpha.frame.minX - element("libraries.library").frame.minX) < 1 }
            shot("browse turned to \(name)")
            XCTAssertEqual(alpha.frame.minX, element("libraries.library").frame.minX, accuracy: 1, "\(name): the first card starts under the first chip")
        }
        if widths.count < 2 { throw XCTSkip("the window keeps its width (\(widths)) as the device turns: no width change here") }
    }

    /// A pull reloads Recommended (Recently Added scrolled along shows its first card again) and the folder
    /// tree's root (an expanded folder comes back collapsed).
    func testPullToRefresh() throws {
        try launch()
        steps.pickLibrary("Movies")
        steps.showLibraryTab("recommended")
        let rows = require("libraries.recommended", timeout: 30, "Recommended's rows")
        // Recently Added: a row long enough to scroll whatever else (Continue Watching) the server lists first.
        let recent = rows.descendants(matching: .any).matching(NSPredicate(format: "identifier ENDSWITH '.recent'")).firstMatch
        XCTAssertTrue(recent.exists(within: 30), "Recommended's Recently Added")
        let card = recent.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'card.'")).firstMatch
        XCTAssertTrue(card.exists(within: 30), "Recently Added's first card")
        // That card itself, not whichever comes first once the row scrolls.
        let first = recent.descendants(matching: .any).matching(identifier: card.identifier).firstMatch
        _ = waitUntil(5) { first.isHittable }
        first.swipeLeft(velocity: .fast)
        _ = waitUntil(5) { !visible(first) }
        XCTAssertFalse(visible(first), "the hub row scrolled along")
        pull(rows)
        XCTAssertTrue(waitUntil(30) { visible(first) }, "the pull reloads Recommended")
        shot("recommended refreshed")

        steps.pickLibrary("Home Videos")
        steps.showLibraryTab("browse")
        let folders = require("libraries.folders", timeout: 30, "the folder tree")
        steps.press(require("libraries.folder.Holiday 2026", timeout: 30, "the Holiday 2026 folder"))
        let child = require("libraries.folder.Beach Day", timeout: 20, "the folder's items")
        // Lets the folder finish expanding before the pull.
        sleep(1)
        pull(folders)
        XCTAssertTrue(child.waitForNonExistence(timeout: 30), "the pull reloads the tree's root")
        require("libraries.folder.Holiday 2026", timeout: 30, "the tree back after the pull")
        shot("folders refreshed")
    }

    /// In each kind of library (films, shows, music, home videos) every type and every view keeps the header
    /// row's library menu, view menu, type (on Browse) and ⋯, and the first type and Browse come back from the others.
    /// The type shows one symbol whatever the type, never one the library menu or the view menu shows; on a phone the
    /// view menu, its symbol alone, shows one symbol whatever the view; the library menu shows its symbol in every type
    /// and view of a library or in none.
    func testHeaderKeepsItsControlsThroughEveryTypeAndView() throws {
        executionTimeAllowance = 900
        try launch()
        steps.pickLibrary("Movies")
        // A phone's type is an entry of its Sort & Filter menu: no symbol of its own in the row.
        let folds = steps.foldsOptions
        var types: Set<[String]> = []
        var views: Set<[String]> = []
        for library in ["Movies", "Shows", "Music", "Home Videos"] {
            var forms: Set<Bool> = []
            steps.pickLibrary(library)
            steps.showLibraryTab("browse")
            requireHeader("\(library) on Browse", type: true)
            forms.insert(!symbols(of: "libraries.library").isEmpty)
            let count = optionCount("libraries.grouping")
            XCTAssertGreaterThan(count, 1, "\(library) offers types")
            for index in Array(1..<count) + [0] {
                let picked = pickOption("libraries.grouping", index)
                let label = folds ? picked : element("libraries.grouping").label
                requireHeader("\(library) as \(label)", type: true)
                shot("\(library) as \(label)")
                forms.insert(!symbols(of: "libraries.library").isEmpty)
                if folds { continue }
                let type = symbols(of: "libraries.grouping")
                XCTAssertFalse(type.isEmpty, "\(library) as \(label): the type shows a symbol")
                XCTAssertTrue(Set(type).isDisjoint(with: symbols(of: "libraries.library")), "\(library) as \(label): the type's symbol \(type) isn't the library menu's")
                types.insert(type)
            }
            XCTAssertTrue(waitUntil(30) { element("libraries.grid").exists }, "\(library): the first type shows the grid again")
            let labels = viewLabels()
            XCTAssertFalse(labels.contains("Downloads"), "\(library): the view menu lists no Downloads, a destination of its own")
            for (index, label) in labels.enumerated() {
                pickOption("libraries.view", index)
                XCTAssertTrue(waitUntil(10) { viewShown(label) }, "\(library): the view menu shows \(label)")
                requireHeader("\(library) on \(label)", type: label == "Browse")
                let view = symbols(of: "libraries.view")
                if !view.isEmpty {
                    XCTAssertTrue(Set(view).isDisjoint(with: types.first ?? []), "\(library) on \(label): the view menu's symbol \(view) isn't the type's")
                    views.insert(view)
                }
                forms.insert(!symbols(of: "libraries.library").isEmpty)
            }
            steps.showLibraryTab("browse")
            requireHeader("\(library) back on Browse", type: true)
            XCTAssertEqual(forms.count, 1, "\(library): the library menu shows its symbol in some types and views only")
        }
        XCTAssertEqual(types.count, folds ? 0 : 1, "one symbol for every type: \(types)")
        XCTAssertLessThanOrEqual(views.count, 1, "one symbol for every view: \(views)")
    }

    /// The header row's library menu, view menu and ⋯ (and on Browse the type), each drawn where it can be pressed.
    private func requireHeader(_ when: String, type: Bool) {
        for id in ["libraries.library", "libraries.view", "libraries.more"] + (type ? [typeControl] : []) {
            let control = element(id)
            XCTAssertTrue(waitUntil(20) { control.exists && control.isHittable }, "\(when): \(id) in the header row")
        }
    }

    /// How many options the filter menu `id` offers: opened, counted, closed.
    private func optionCount(_ id: String) -> Int {
        steps.openFilterMenu(id)
        #if os(iOS)
        // Lets a submenu finish replacing its parent's entries.
        sleep(1)
        let count = LibrarySteps.inOptionsMenu.contains(id) && steps.foldsOptions
            ? steps.submenuEntries().count
            : app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH %@", "\(id).option.")).count
        #else
        let count = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH %@", "\(id).option.")).count
        #endif
        steps.dismissMenu()
        return count
    }

    /// The view menu's options' labels, in order.
    private func viewLabels() -> [String] {
        steps.openFilterMenu("libraries.view")
        let options = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'libraries.view.option.'"))
        let labels = (0..<options.count).map { steps.prefixed("libraries.view.option.\($0)").label }
        steps.dismissMenu()
        return labels
    }

    /// Picks the filter menu `id`'s option `index`, then lets the tab load; returns the option's label.
    @discardableResult
    private func pickOption(_ id: String, _ index: Int) -> String {
        steps.openFilterMenu(id)
        var entry = steps.prefixed("\(id).option.\(index)")
        #if os(iOS)
        if LibrarySteps.inOptionsMenu.contains(id), steps.foldsOptions {
            // Lets the submenu finish replacing its parent's entries.
            sleep(1)
            let entries = steps.submenuEntries()
            guard entries.indices.contains(index) else {
                fail("\(id)'s submenu has no option \(index): \(entries.map(\.label))")
                return ""
            }
            entry = entries[index]
        }
        #endif
        let label = entry.label
        steps.pressOption(entry)
        #if os(iOS)
        // A submenu's entry is found by its place, which the content under a closed menu may hold.
        let closed = steps.foldsOptions && LibrarySteps.inOptionsMenu.contains(id)
            ? waitUntil(10) { steps.submenuEntries().isEmpty }
            : entry.waitForNonExistence(timeout: 10)
        #else
        let closed = entry.waitForNonExistence(timeout: 10)
        #endif
        XCTAssertTrue(closed, "\(id)'s menu closes on option \(index)")
        // Lets the tab's content load before the callers' shots; nothing signals it.
        sleep(2)
        return label
    }

    /// The symbols a header control draws (its chevron aside), by their identifiers and labels.
    private func symbols(of id: String) -> [String] {
        element(id).images.allElementsBoundByIndex
            .filter { !$0.identifier.contains("chevron") }
            .map { "\($0.identifier)|\($0.label)" }.sorted()
    }
    #endif

    // MARK: - Sort

    #if !os(macOS)
    /// Ascending and Descending turn the field shown round; another field keeps the direction.
    func testSortDirection() throws {
        // Five picks, each reached by the remote on Apple TV.
        executionTimeAllowance = 600
        try launch()
        steps.pickLibrary("Movies")
        require("libraries.grid", timeout: 30, "the Browse grid")
        steps.openFilterMenu("libraries.sort")
        // Lets the menu finish opening before the shot.
        sleep(1)
        shot("sort menu default")
        steps.pickOption("libraries.sort", label: "Descending")
        XCTAssertTrue(firstCard(is: "Zulu"), "the server's order, Title, turned round")
        shot("title descending")

        steps.openFilterMenu("libraries.sort")
        steps.pickOption("libraries.sort", label: "Date Added")
        steps.openFilterMenu("libraries.sort")
        steps.pickOption("libraries.sort", label: "Title")
        XCTAssertTrue(firstCard(is: "Zulu"), "Title keeps Descending through another field")

        steps.openFilterMenu("libraries.sort")
        steps.pickOption("libraries.sort", label: "Ascending")
        XCTAssertTrue(firstCard(is: "Alpha Archive"), "Title ascending")
        shot("title ascending")
        steps.openFilterMenu("libraries.sort")
        steps.pickOption("libraries.sort", label: "Clear")
    }
    #endif

    /// The sort's options are Clear (while a sort is picked), Ascending and Descending, then
    /// under Sort By the fields; the field and the direction in effect are marked, the others not. With no sort picked,
    /// the server's own order (title ascending) is the one marked, and a field picked takes its own direction (Date Added
    /// newest first). The marks are read from the options' identifiers (`<id>.option.<i>.selected`, a direction's
    /// `.arrow.up` or `.arrow.down` after it), as a menu's checks can't be.
    func testSortMenuMarksActiveSortAndDirection() throws {
        let id = "libraries.sort"
        // Four picks, each reached by the remote on Apple TV.
        executionTimeAllowance = 600
        try launch()
        steps.pickLibrary("Movies")
        require("libraries.grid", timeout: 30, "the Browse grid")
        // A phone's sort is a Sort & Filter submenu, whose entries iOS gives no identifiers: there the marks are their
        // checks (selected) and the order their places.
        let folds = steps.foldsOptions
        func marked(_ label: String, _ arrow: String = "") -> Bool {
            let entry = steps.option(id, label: label)
            return folds ? entry.isSelected : entry.identifier.hasSuffix(".selected\(arrow)")
        }
        func position(_ label: String) -> Int? {
            #if os(iOS)
            if folds { return steps.submenuEntries().firstIndex { $0.label.hasPrefix(label) } }
            #endif
            return Int(steps.option(id, label: label).identifier.dropFirst("\(id).option.".count).prefix { $0.isNumber })
        }
        steps.openFilterMenu(id)
        let title = steps.option(id, label: "Title")
        _ = waitUntil(10) { title.exists }
        // Lets the menu finish opening before the shot.
        sleep(1)
        shot("sort menu default")
        XCTAssertFalse(steps.option(id, label: "Clear").exists, "no Clear with no sort picked")
        XCTAssertEqual(position("Ascending"), 0, "Ascending first")
        XCTAssertTrue(waitUntil(10) { marked("Ascending", ".arrow.up") }, "with no sort picked, ascending marked")
        XCTAssertTrue(waitUntil(10) { marked("Title") }, "with no sort picked, Title marked")
        XCTAssertFalse(marked("Date Added"), "Date Added unmarked")
        steps.pickOption(id, label: "Date Added")

        steps.openFilterMenu(id)
        _ = waitUntil(10) { steps.option(id, label: "Clear").exists }
        XCTAssertEqual(position("Clear"), 0, "Clear first once a sort is picked")
        XCTAssertEqual(position("Ascending"), 1, "Ascending after Clear")
        XCTAssertFalse(marked("Ascending"), "Ascending unmarked")
        XCTAssertTrue(waitUntil(10) { marked("Date Added") }, "Date Added marked")
        XCTAssertTrue(marked("Descending", ".arrow.down"), "Date Added from the unsorted state: its own direction, newest first")
        XCTAssertFalse(marked("Title"), "Title unmarked")
        // Lets the menu finish opening before the shot.
        sleep(1)
        shot("sort menu descending")
        steps.pickOption(id, label: "Ascending")

        steps.openFilterMenu(id)
        XCTAssertTrue(waitUntil(10) { marked("Ascending", ".arrow.up") }, "Ascending marked")
        XCTAssertFalse(marked("Descending"), "Descending unmarked")
        XCTAssertTrue(marked("Date Added"), "Date Added still marked")
        // Lets the menu finish opening before the shot.
        sleep(1)
        shot("sort menu ascending")
        steps.pickOption(id, label: "Clear")
    }

    #if !os(tvOS)
    /// Every option of Browse's sort is in reach however many the type has (Shows › Seasons on Jellyfin: 14, Random
    /// last, after Clear and the directions), on iPad in portrait and landscape too, where a system menu cut off the last
    /// two (iPhone and iPad: a popover list, which scrolls; the Mac: its menu); the first, Clear, clears the sort.
    func testEverySortOptionIsInReach() throws {
        try launch()
        steps.pickLibrary("Shows")
        require("libraries.grid", timeout: 30, "the Browse grid")
        steps.openFilterMenu("libraries.grouping")
        steps.pickOption("libraries.grouping", label: "Seasons")
        steps.openFilterMenu("libraries.sort")
        steps.pickOption("libraries.sort", label: "Date Added")
        #if os(iOS)
        addTeardownBlock { self.turn(to: .portrait) }
        turn(to: .portrait)
        // Lets the rotation finish; nothing signals its end.
        sleep(2)
        reachEverySort("portrait", then: false)
        turn(to: .landscapeLeft)
        // Lets the rotation finish; nothing signals its end.
        sleep(2)
        reachEverySort("landscape", then: true)
        #else
        reachEverySort("window", then: true)
        #endif
        if steps.foldsOptions {
            // A phone's sort is in its Sort & Filter menu: Clear shows there while a sort is picked.
            steps.openFilterMenu("libraries.sort")
            XCTAssertFalse(steps.option("libraries.sort", label: "Clear").exists, "Clear cleared the sort")
            steps.dismissMenu()
        } else {
            XCTAssertTrue(waitUntil(10) { !element("libraries.sort").isSelected }, "Clear cleared the sort")
        }
        shot("sort cleared")
    }

    /// Opens the sort, finds its first option, Clear, in reach, then brings its last, Random, into reach (iPhone and
    /// iPad: scrolling its list); then picks Clear (scrolled back to it) where `clears`, else closes it.
    private func reachEverySort(_ name: String, then clears: Bool) {
        steps.openFilterMenu("libraries.sort")
        // Lets the menu finish opening before the shot and the reach checks.
        sleep(1)
        shot("sort options \(name)")
        let random = steps.option("libraries.sort", label: "Random")
        let clear = steps.option("libraries.sort", label: "Clear")
        XCTAssertTrue(clear.exists && clear.isHittable, "Clear is in reach, first (\(name))")
        #if os(iOS)
        // A phone's: the Sort & Filter submenu's list, the one under its entries; else the sort's popover.
        var list = app.popovers.firstMatch
        if steps.foldsOptions, let entry = steps.submenuEntries().first?.frame {
            let middle = CGPoint(x: entry.midX, y: entry.midY)
            list = app.collectionViews.allElementsBoundByIndex.first { $0.frame.contains(middle) } ?? app.collectionViews.firstMatch
        }
        func drag(up: Bool) { up ? list.swipeUp(velocity: .slow) : list.swipeDown(velocity: .slow) }
        for _ in 0..<4 where !(random.exists && random.isHittable) { drag(up: true) }
        #endif
        XCTAssertTrue(random.exists && random.isHittable, "Random is in reach (\(name))")
        shot("sort options end \(name)")
        if clears {
            #if os(iOS)
            for _ in 0..<4 where !(clear.exists && clear.isHittable) { drag(up: false) }
            #endif
            steps.pickOption("libraries.sort", label: "Clear")
        } else {
            steps.dismissMenu()
        }
    }
    #endif

    // MARK: - Grid spacing

    #if !os(tvOS)
    /// The gutter between Browse's cards follows Settings › Appearance › Grid spacing, the grid laid out again
    /// as the setting changes: tight (the default off TV) 6 apart, spacious 12 more.
    func testGridSpacingFollowsTheSetting() throws {
        try launch()
        steps.pickLibrary("Movies")
        steps.showLibraryTab("browse")
        require("libraries.grid", timeout: 30, "the Browse grid")
        // Lets the grid finish laying out before the gap is measured.
        sleep(2)
        let tight = cardGap()
        shot("grid spacing tight")
        XCTAssertEqual(tight, 6, accuracy: 1, "tight cards stand 6 apart")
        changeDevSetting("grid_spacing=spacious")
        if !waitUntil(10, { abs(cardGap() - tight - 12) < 1 }) {
            fail("spacious cards stand \(cardGap()) apart, tight ones \(tight)")
        }
        shot("grid spacing spacious")
    }

    /// The gap between the grid's first card and the one beside it.
    private func cardGap() -> CGFloat {
        let cards = app.descendants(matching: .any)
            .matching(NSPredicate(format: "identifier BEGINSWITH 'card.' AND NOT identifier ENDSWITH '.menu'"))
        let first = cards.element(boundBy: 0).frame
        for index in 1..<min(cards.count, 12) {
            let next = cards.element(boundBy: index).frame
            if abs(next.minY - first.minY) < 1, next.minX > first.maxX { return next.minX - first.maxX }
        }
        fail("no card beside the first")
        return 0
    }
    #endif

    // MARK: - Opening

    /// With Settings' episode action Play, an episode picked in a show library grouped by Episodes plays, as one picked
    /// anywhere else does, rather than opening its show.
    func testAnEpisodeInTheGridFollowsTheEpisodeAction() throws {
        launchDev(settings: ["episode_action=play"], arguments: ["--dev-server", try steps.libraryServer(), "--dev-open", "libraries"])
        require("libraries.screen", timeout: 60, "Libraries")
        steps.pickLibrary("Shows")
        steps.openFilterMenu("libraries.grouping")
        steps.pickOption("libraries.grouping", label: "Episodes")
        // An episode's card is named by its show: Maestro Show's six episodes, where its show was one card.
        let shows = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'card.' AND label == 'Maestro Show'"))
        XCTAssertTrue(waitUntil(30) { shows.count > 1 }, "the Shows library's episodes")
        let episode = shows.element(boundBy: 0)
        // Lets the episodes' artwork load before the shot.
        sleep(2)
        shot("shows by episodes")
        #if os(tvOS)
        steps.tvFocus([(.down, 3)]) { steps.focusedCard(within: 1) != nil }
        XCUIRemote.shared.press(.select)
        #else
        steps.press(episode)
        #endif
        // The player's state probe, there on every platform (the Mac's video is `player.video`, not `player.surface`).
        XCTAssertTrue(element("player.state").exists(within: 30), "the episode plays")
        XCTAssertFalse(element("detail.screen").exists, "no detail opens")
        shot("episode playing")
    }

    // MARK: - Filters

    #if os(tvOS)
    /// On Apple TV the filters' menu applies each pick at once: a yes/no field's submenu picks Yes; a value list opens
    /// its page of values, whose picks apply as Menu closes it; Clear all clears them both.
    func testFilterMenuAppliesEachPick() throws {
        try launch()
        steps.pickLibrary("Movies")
        require("libraries.grid", timeout: 30, "the Browse grid")

        openFilters()
        // Lets the menu finish opening before the shot.
        sleep(1)
        shot("filters menu")
        steps.tvSelect(require("libraries.filter.unwatched", "the Unwatched field"))
        XCTAssertTrue(steps.option("libraries.filter.unwatched").exists(within: 10), "the Unwatched submenu")
        // Lets the submenu finish opening before the shot.
        sleep(1)
        shot("unwatched submenu")
        steps.pickOption("libraries.filter.unwatched", label: "Yes")
        XCTAssertTrue(waitUntil(10) { filtersLabel().contains("(1)") }, "Yes applied at once: \(filtersLabel())")

        openFilters()
        steps.tvSelect(require("libraries.filter.genre", "the Genre field"))
        let test = require("libraries.value.Test", "the Genre page's Test")
        XCTAssertFalse(steps.option("libraries.filter.genre").exists, "the Genre field opens its page, not a submenu")
        steps.tvSelect(test)
        XCTAssertTrue(waitUntil(5) { test.isSelected }, "Test checked on the page")
        // Lets the check draw before the shot.
        sleep(1)
        shot("genre page")
        XCUIRemote.shared.press(.menu)
        XCTAssertTrue(test.waitForNonExistence(timeout: 10), "Menu closes the page")
        XCTAssertTrue(waitUntil(10) { filtersLabel().contains("(2)") }, "Test applied as the page closed: \(filtersLabel())")

        openFilters()
        steps.tvSelect(require("libraries.filters.clear", "Clear all"))
        XCTAssertTrue(waitUntil(10) { !filtersLabel().contains("(") }, "Clear all applied: \(filtersLabel())")
        shot("filters cleared")
    }
    #else
    /// A filter edit commits when the editor closes by a swipe, Apply or Escape; a yes/no
    /// field steps Any, Yes, No (the Mac: a menu). Mac: a field's page opens in the popover and Back returns to the
    /// fields, its pick staged with the others.
    func testFilterEditsCommitOnDismissal() throws {
        try launch()
        steps.pickLibrary("Movies")
        require("libraries.grid", timeout: 30, "the Browse grid")

        openFilters()
        let unwatched = require("libraries.filter.unwatched", "the Unwatched field")
        #if os(macOS)
        steps.press(unwatched)
        let yes = app.menuItems["Yes"]
        XCTAssertTrue(yes.exists(within: 5), "the Unwatched menu's Yes")
        yes.click()
        XCTAssertTrue(waitUntil(5) { (unwatched.value as? String) == "Yes" }, "the menu picks Yes")
        #else
        steps.press(unwatched)
        XCTAssertTrue(waitUntil(5) { (unwatched.value as? String) == "Yes" }, "a press steps Any to Yes")
        #endif
        // Lets the field's change draw before the shot.
        sleep(1)
        shot("filter staged")
        #if os(macOS)
        steps.press(require("libraries.filter.genre", "the Genre field"))
        steps.press(require("libraries.value.Test", "the Genre page's Test"))
        sleep(1)
        shot("filter genre page")
        steps.press(require("libraries.filters.back", "the page's Back"))
        XCTAssertTrue(unwatched.exists(within: 5), "Back returns to the fields")
        let committed = "(2)"
        #else
        let committed = "(1)"
        #endif
        closeEditor(unwatched, swipe: true)
        XCTAssertTrue(waitUntil(10) { filtersLabel().contains(committed) }, "the edits committed as the editor closed")
        shot("filter committed")

        openFilters()
        let clear = require("libraries.filters.clear", "Clear all")
        steps.press(clear)
        closeEditor(unwatched, swipe: false)
        XCTAssertTrue(waitUntil(10) { !filtersLabel().contains("(") }, "clearing committed as the editor closed")
    }
    #endif

    // MARK: - Alphabet

    /// The alphabet index. iPhone, Apple TV: it sits in the grid's trailing margin, taking no lane: the cards run to the
    /// screen's side (Apple TV: its safe area; beside iOS 27.1's vertical bar, the iPhone Duo, up to the index, which
    /// ends at the content's side by the bar's column) and never under the index. iPad: its margin, wider than the index, gives it
    /// 8 pt from the cards and from the screen's side, the grid giving way. The Mac: it sits a
    /// whole side (24 pt) in from the window's edge and its bottom, clear of the rounded corner, the cards a side before
    /// it. iPhone and iPad: a drag down it ends on the letter under the finger. Mac: Down after a letter moves to the
    /// next one. Apple TV: Back from the index goes to the grid. iPhone, iPad and the Mac: a letter no title starts with
    /// (Jellyfin) leaves a message naming it beside the index, the letter marked, and picked again it clears.
    func testAlphabetIndex() throws {
        try launch()
        steps.pickLibrary("Movies")
        require("libraries.grid", timeout: 30, "the Browse grid")
        let z = require("libraries.alpha.Z", timeout: 20, "the index's Z")
        let zulu = steps.card(prefix: "Zulu")
        let index = element("libraries.alpha").frame
        let window = app.windows.firstMatch.frame
        let rowEnd = firstRowEnd()
        XCTAssertGreaterThanOrEqual(index.minX, rowEnd - 1, "the index clears the first row's last card")
        #if os(macOS)
        XCTAssertGreaterThanOrEqual(window.maxX - index.maxX, 23, "the index a side in from the window's edge")
        XCTAssertGreaterThanOrEqual(window.maxY - index.maxY, 23, "the index a side above the window's bottom")
        XCTAssertGreaterThanOrEqual(index.minX - rowEnd, 23, "the cards a side before the index")
        #elseif os(iOS)
        if UIDevice.current.userInterfaceIdiom == .pad {
            XCTAssertGreaterThanOrEqual(index.minX - rowEnd, 7, "the cards 8 pt before the index")
            XCTAssertLessThanOrEqual(index.minX - rowEnd, 10, "the cards run up to the index's 8 pt")
            XCTAssertGreaterThanOrEqual(window.maxX - index.maxX, 7, "the index 8 pt in from the screen's side")
        } else if besideVerticalBar.width < window.width {
            XCTAssertLessThanOrEqual(index.minX - rowEnd, 1, "the cards run up to the index")
            XCTAssertLessThanOrEqual(besideVerticalBar.maxX - index.maxX, 16, "the index ends by the vertical bar's column")
        } else {
            XCTAssertLessThanOrEqual(window.maxX - rowEnd, 26, "the cards run to the screen's side")
        }
        #else
        XCTAssertLessThanOrEqual(window.maxX - rowEnd, 82, "the cards run to the safe area's side")
        #endif
        shot("alphabet index in the margin")
        #if os(iOS)
        let m = require("libraries.alpha.M", "the index's M")
        m.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).press(forDuration: 0.1, thenDragTo: z.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)))
        XCTAssertTrue(zulu.exists(within: 15), "the drag ends on Z")
        shot("alphabet dragged to Z")
        #elseif os(macOS)
        require("libraries.alpha.Y", "the index's Y").coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).click()
        sleep(2)
        app.typeKey(.downArrow, modifierFlags: [])
        XCTAssertTrue(zulu.exists(within: 15), "Down moves from Y to Z")
        shot("alphabet key down to Z")
        #else
        steps.tvFocus([(.down, 2), (.right, 12)]) { steps.focused(prefix: "libraries.alpha.") }
        steps.tvFocus([(.down, 30)]) { z.hasFocus }
        XCTAssertTrue(zulu.exists(within: 15), "the Z titles")
        // The focus engine drops a press made while the grid still reloads under Z.
        sleep(2)
        XCUIRemote.shared.press(.menu)
        XCTAssertNotNil(steps.focusedCard(within: 5), "Back from the index goes to the grid")
        XCTAssertTrue(element("libraries.screen").exists, "Back stays in Libraries")
        shot("back from the index")
        #endif
        #if !os(tvOS)
        let hash = require("libraries.alpha.#", "the index's #")
        #if os(macOS)
        hash.click()
        #else
        hash.tap()
        #endif
        XCTAssertTrue(app.staticTexts["No titles start with #"].exists(within: 15), "the message names the letter")
        XCTAssertTrue(element("libraries.alpha").exists, "the index stays")
        XCTAssertTrue(hash.isSelected, "# is marked")
        let named = require("libraries.letterFilter", timeout: 10, "'Starting with # · Clear' over the grid")
        XCTAssertTrue(named.label.hasPrefix("Starting with #"), "it names the letter: \(named.label)")
        shot("alphabet letter with no titles")
        #if os(macOS)
        hash.click()
        #else
        hash.tap()
        #endif
        XCTAssertTrue(steps.card(prefix: "Alpha Archive").exists(within: 30), "# picked again clears it")
        shot("alphabet letter cleared")
        XCTAssertTrue(element("libraries.letterFilter").waitForNonExistence(timeout: 10), "no letter control once cleared")
        #if os(macOS)
        hash.click()
        #else
        hash.tap()
        #endif
        let clear = require("libraries.letterFilter", timeout: 15, "'Starting with # · Clear' again")
        #if os(macOS)
        clear.click()
        #else
        clear.tap()
        #endif
        XCTAssertTrue(steps.card(prefix: "Alpha Archive").exists(within: 30), "its Clear lists everything again")
        XCTAssertFalse(hash.isSelected, "# no longer marked")
        shot("alphabet letter cleared by its control")
        #endif
    }

    #if os(iOS)
    /// An index too short for a 20 pt row per letter (a landscape phone) draws some letters and a dot for each
    /// run between them, every row at least 20 pt; a drag ending in a run's row on one of its letters picks it, the row
    /// showing it marked, no row moved; a tap on that row picks it again and clears it. iPhone only: an iPad's index
    /// has a row for every letter either way up (its landscape window is over 1000 pt tall), so there the test would
    /// only turn the iPad to find nothing to drag.
    func testAShortIndexReachesTheLettersItDoesNotDraw() throws {
        guard UIDevice.current.userInterfaceIdiom == .phone else {
            throw XCTSkip("an iPad's index has a row for every letter")
        }
        try launch()
        turn(to: .landscapeLeft)
        addTeardownBlock { self.turn(to: .portrait) }
        steps.pickLibrary("Movies")
        require("libraries.grid", timeout: 30, "the Browse grid")
        require("libraries.alpha.Z", timeout: 20, "the index's Z")
        // Lets the index lay out again after the rotation before its rows' frames are read.
        sleep(2)
        let rows = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'libraries.alpha.'")).allElementsBoundByIndex
        guard let run = rows.first(where: { $0.identifier.contains("-") }) else {
            throw XCTSkip("the index has a row for every letter here")
        }
        shot("short index")
        // A row's element is its letter's frame; the rows' pitch is their height.
        let middles = rows.map(\.frame.midY)
        let frames = rows.map { "\($0.identifier) \($0.frame)" }.joined(separator: "; ")
        for (above, below) in zip(middles, middles.dropFirst()) {
            XCTAssertGreaterThanOrEqual(below - above, 19.5, "rows at least 20 pt apart: \(frames)")
        }
        let alphabet = ["#"] + (UnicodeScalar("A").value...UnicodeScalar("Z").value).map { String(UnicodeScalar($0)!) }
        let ends = run.identifier.dropFirst("libraries.alpha.".count).split(separator: "-").map(String.init)
        let letters = Array(alphabet[alphabet.firstIndex(of: ends[0])!...alphabet.firstIndex(of: ends[1])!])
        let target = letters.count / 2
        let pitch = middles[1] - middles[0]
        let origin = app.coordinate(withNormalizedOffset: .zero)
        let start = origin.withOffset(CGVector(dx: rows[0].frame.midX, dy: middles[0]))
        let y = run.frame.midY - pitch / 2 + (CGFloat(target) + 0.5) / CGFloat(letters.count) * pitch
        let end = origin.withOffset(CGVector(dx: run.frame.midX, dy: y))
        start.press(forDuration: 0.1, thenDragTo: end)
        XCTAssertTrue(waitUntil(15) { run.isSelected }, "\(letters[target]) marked in its run's row")
        let after = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'libraries.alpha.'")).allElementsBoundByIndex
        XCTAssertEqual(after.map(\.identifier), rows.map(\.identifier), "no row moved")
        shot("short index letter picked")
        run.tap()
        XCTAssertTrue(steps.card(prefix: "Alpha Archive").exists(within: 30), "\(letters[target]) picked again clears it")
        shot("short index letter cleared")
    }
    #endif

    // MARK: - Folders

    /// A plain folder's menu (a long press, a right click; Apple TV: a held Select) offers Play and Shuffle.
    func testFolderMenu() throws {
        try launch()
        steps.pickLibrary("Home Videos")
        require("libraries.folders", timeout: 30, "the folder tree")
        let row = require("libraries.folder.Holiday 2026", timeout: 20, "a folder row")
        // Lets the rows finish drawing before the shot.
        sleep(1)
        shot("folder rows")
        #if os(macOS)
        row.rightClick()
        #elseif os(iOS)
        row.press(forDuration: 1.0)
        #else
        steps.tvFocus([(.down, 3)]) { row.hasFocus }
        XCUIRemote.shared.press(.select, forDuration: 1.2)
        #endif
        require("libraries.folder.menu.play", timeout: 10, "the folder menu's Play")
        require("libraries.folder.menu.shuffle", "the folder menu's Shuffle")
        shot("folder menu")
        steps.dismissMenu()
        XCTAssertTrue(element("libraries.folder.menu.play").waitForNonExistence(timeout: 10), "the menu closes")
    }

    #if os(iOS)
    /// A folder row reads as its title with "Collapsed" or "Expanded" as its value, never its chevron's symbol name.
    func testFolderRowsSayWhetherTheyAreOpen() throws {
        try launch()
        steps.pickLibrary("Home Videos")
        require("libraries.folders", timeout: 30, "the folder tree")
        let row = require("libraries.folder.Holiday 2026", timeout: 20, "a folder row")
        XCTAssertEqual(row.label, "Holiday 2026", "the closed folder's label")
        XCTAssertEqual(row.value as? String, "Collapsed", "the closed folder's value")
        steps.press(row)
        require("libraries.folder.Beach Day", timeout: 20, "the folder's subfolder")
        XCTAssertTrue(waitUntil(10) { row.value as? String == "Expanded" }, "the open folder's value: \(row.value ?? "")")
        XCTAssertEqual(row.label, "Holiday 2026", "the open folder's label")
    }
    #endif

    #if !os(tvOS)
    /// A home video's row in the folder tree opens the item's menu (a long press, a right click), which offers Download;
    /// picked, the video downloads, and the menu offers Delete download.
    func testHomeVideoRowMenuDownloads() throws {
        try launch()
        steps.pickLibrary("Home Videos")
        require("libraries.folders", timeout: 30, "the folder tree")
        let row = require("libraries.folder.Birthday 2025", timeout: 20, "a home video's row")
        // Lets the rows finish drawing before the shot.
        sleep(1)
        shot("home video rows")
        openRowMenu(row)
        let download = require("menu.download", timeout: 10, "the home video's menu offers Download")
        shotOfMenu("home video menu")
        steps.press(download)
        pickOriginalQuality()
        let deletable = waitUntil(180, every: 5) {
            self.openRowMenu(row)
            let deletes = self.element("menu.delete_download").exists(within: 5)
            if !deletes { self.steps.dismissMenu() }
            return deletes
        }
        if !deletable { fail("the downloaded home video's menu never offers Delete download") }
        shotOfMenu("home video downloaded")
        steps.dismissMenu()
    }

    /// A home video opened from its row shows its detail, whose Download downloads it: the button then deletes the
    /// download.
    func testHomeVideoDetailDownloads() throws {
        try launch()
        steps.pickLibrary("Home Videos")
        require("libraries.folders", timeout: 30, "the folder tree")
        steps.press(require("libraries.folder.Birthday 2025", timeout: 20, "a home video's row"))
        let button = require("detail.download", timeout: 30, "the home video's detail and its Download")
        // Lets the detail's artwork load before the shot.
        sleep(2)
        shot("home video detail")
        steps.press(button)
        if element("menu.download").exists(within: 5) { steps.press(element("menu.download")) }
        pickOriginalQuality()
        if !waitUntil(180, every: 1, { button.label == "Delete Download" }) {
            fail("the downloaded home video's Download never turns to Delete Download: \(button.label)")
        }
        shot("home video detail downloaded")
    }

    /// Jellyfin asks a download's quality: the original file.
    private func pickOriginalQuality() {
        let original = require("downloads.dialog.option.0", timeout: 10, "the download's quality choice")
        // Settle: the choice finishes presenting before its screenshot.
        sleep(1)
        shotOfMenu("download quality")
        steps.press(original)
    }
    #endif

    /// Browse grouped by folders keeps the header row's view menu and type, a folder opened too; from there the
    /// type groups the films again and the view menu still switches views.
    func testFoldersKeepTheViewMenuAndType() throws {
        executionTimeAllowance = 600
        try launch()
        steps.pickLibrary("Movies")
        require("libraries.grid", timeout: 30, "the Browse grid")
        // Lets the grid's artwork load before the shot; nothing signals it.
        sleep(2)
        shot("movies browse")
        let type = typeControl
        steps.openFilterMenu("libraries.grouping")
        steps.pickOption("libraries.grouping", label: "Folders")
        require("libraries.folders", timeout: 30, "Movies' folder tree")
        // Lets the tree finish drawing before the shot.
        sleep(2)
        shot("movies by folders")
        requireViewMenuAndType("Movies by folders")
        steps.openFilterMenu("libraries.grouping")
        steps.pickOption("libraries.grouping", label: "Movies")
        XCTAssertTrue(steps.card(prefix: "Alpha Archive").exists(within: 30), "the type groups the films again")
        shot("movies by movies")

        steps.pickLibrary("Home Videos")
        steps.showLibraryTab("browse")
        let folder = require("libraries.folder.Holiday 2026", timeout: 30, "the Holiday 2026 folder")
        #if os(tvOS)
        steps.tvFocus([(.down, 3)]) { folder.hasFocus }
        XCUIRemote.shared.press(.select)
        #else
        steps.press(folder)
        #endif
        require("libraries.folder.Beach Day", timeout: 20, "the folder's subfolder")
        // Lets the folder finish expanding before the shot.
        sleep(1)
        shot("a folder open")
        requireViewMenuAndType("a folder open")
        steps.showLibraryTab("collections")
        XCTAssertTrue(waitUntil(20) { viewMenuNames("Collections") }, "the view menu shows Collections")
        XCTAssertTrue(element(type).waitForNonExistence(timeout: 20), "the type leaves with Browse")
        shot("collections from folders")
        steps.showLibraryTab("browse")
        XCTAssertTrue(waitUntil(20) { viewMenuNames("Browse") }, "the view menu shows Browse again")
        requireViewMenuAndType("back on Browse")
        require("libraries.folder.Holiday 2026", timeout: 30, "the folders again")
        shot("back on browse")
    }

    /// The view menu names `view` (iOS and Apple TV in its label, the Mac in its title).
    private func viewMenuNames(_ view: String) -> Bool {
        let menu = element("libraries.view")
        return menu.label.contains(view) || menu.title.contains(view)
    }

    /// The header row's type: on a phone its Sort & Filter menu, which holds it.
    private var typeControl: String { steps.foldsOptions ? "libraries.options" : "libraries.grouping" }

    /// The header row holds the view menu and the type, each drawn (but on Apple TV, where focus reaches them) where it
    /// can be pressed.
    private func requireViewMenuAndType(_ when: String) {
        for id in ["libraries.view", typeControl] {
            let control = element(id)
            #if os(tvOS)
            let shown = { control.exists && !control.frame.isEmpty }
            #else
            let shown = { control.exists && control.isHittable }
            #endif
            XCTAssertTrue(waitUntil(10, shown), "\(when): \(id) in the header row")
        }
    }

    // MARK: - Manage libraries

    /// Manage libraries (Libraries' ⋯; Apple TV: the header row's button): an administrator's library menu
    /// offers its admin actions; Scan asks first, then runs.
    func testAdminScanAsksFirst() throws {
        try launch()
        steps.openManageLibraries()
        let row = libraryRow("Movies")
        XCTAssertTrue(row.exists(within: 20), "Movies' row")
        shot("manage libraries admin")
        openRowMenu(row)
        let scan = require("\(row.identifier).scan", timeout: 10, "Scan library files")
        shot("admin menu")
        #if os(tvOS)
        steps.tvFocus { steps.hasFocus(scan) }
        XCUIRemote.shared.press(.select)
        #else
        steps.press(scan)
        #endif
        let confirm = require("libraries.admin.confirm", timeout: 10, "the scan's confirmation")
        shot("admin confirm")
        #if os(tvOS)
        steps.tvFocus { steps.hasFocus(confirm) }
        XCUIRemote.shared.press(.select)
        #else
        steps.press(confirm)
        #endif
        XCTAssertTrue(confirm.waitForNonExistence(timeout: 10), "confirming closes the question")
        // Lets the question finish closing before the shot.
        sleep(1)
        shot("scan started")
    }

    /// A user who doesn't administer the server gets no admin actions.
    func testNoAdminMenuForAGuest() throws {
        try launch(server: try steps.libraryServer().replacingOccurrences(of: "maestro:maestro@", with: "guest:guest@"))
        steps.openManageLibraries()
        let row = libraryRow("Guest Movies")
        XCTAssertTrue(row.exists(within: 20), "the guest's library")
        openRowMenu(row)
        // Gives admin entries time to show before checking there are none.
        sleep(1)
        shot("manage libraries guest")
        XCTAssertFalse(element("\(row.identifier).scan").exists, "no admin actions")
        steps.dismissMenu()
    }

    #if os(macOS)
    /// Manage libraries' list reorders by a drag on the Mac, whose form has no drag of its own: the first library's
    /// handle dragged onto the second library's row puts it in the second place, and the second library moves up to the
    /// first.
    func testDragReordersLibraries() throws {
        try launch()
        steps.openManageLibraries()
        let first = element("settings.libraries.row.0")
        let second = element("settings.libraries.row.1")
        XCTAssertTrue(second.exists(within: 20), "two libraries")
        let names = (first.label, second.label)
        let handle = require("settings.libraries.row.0.handle", timeout: 5, "the first library's drag handle")
        let onto = element("settings.page.manage_libraries").staticTexts[names.1].firstMatch
        XCTAssertTrue(onto.exists, "the second library's name")
        // Lets the page finish pushing in before the shot.
        sleep(1)
        shot("manage libraries before the drag")
        handle.click(forDuration: 0.5, thenDragTo: onto, withVelocity: .slow, thenHoldForDuration: 0.5)
        let moved = waitUntil(10) { self.element("settings.libraries.row.0").label == names.1 }
        // The rows' move animation.
        sleep(1)
        shot("manage libraries after the drag")
        XCTAssertTrue(moved, "\(names.1) first after the drag, not \(element("settings.libraries.row.0").label)")
        XCTAssertEqual(element("settings.libraries.row.1").label, names.0, "\(names.0) second after the drag")
    }
    #endif

    #if os(macOS) || os(tvOS)
    /// A collection's page names itself in its heading; the window's toolbar (Apple TV's bar) shows no second title.
    func testCollectionTitleOnce() throws {
        try launch()
        steps.pickLibrary("Movies")
        steps.showLibraryTab("collections")
        let picks = steps.card(prefix: "Plezy Picks")
        XCTAssertTrue(picks.exists(within: 30), "the collection Plezy Picks")
        steps.press(picks)
        require("collection.screen", timeout: 30, "Plezy Picks' screen")
        XCTAssertTrue(app.staticTexts["Plezy Picks"].exists(within: 30), "the page's heading")
        // Gives a toolbar title time to show before counting titles; the shot waits for artwork too.
        sleep(3)
        shot("collection top")
        let titles = app.descendants(matching: .any).matching(NSPredicate(format: "label == 'Plezy Picks' OR value == 'Plezy Picks'"))
        XCTAssertEqual(titles.count, 1, "the heading alone names the page, no title in the toolbar")
    }
    #endif

    #if os(tvOS)
    /// Up from the first row of Collections, Genres and the folder tree goes to the header row.
    func testUpFromTheFirstRowToTheHeader() throws {
        try launch()
        steps.pickLibrary("Movies")
        steps.showLibraryTab("collections")
        let picks = steps.card(prefix: "Plezy Picks")
        XCTAssertTrue(picks.exists(within: 30), "the collection Plezy Picks")
        steps.tvFocus([(.down, 2)]) { picks.hasFocus }
        XCUIRemote.shared.press(.up)
        XCTAssertTrue(waitUntil(5) { steps.headerFocused }, "Up from Collections' first row reaches the header row")
        shot("collections up to the header")

        steps.showLibraryTab("genres")
        let genre = steps.prefixed("libraries.genre.")
        XCTAssertTrue(genre.exists(within: 30), "a genre tile")
        steps.tvFocus([(.down, 2)]) { steps.focused(prefix: "libraries.genre.") }
        XCUIRemote.shared.press(.up)
        XCTAssertTrue(waitUntil(5) { steps.headerFocused }, "Up from Genres' first row reaches the header row")
        shot("genres up to the header")

        steps.pickLibrary("Home Videos")
        steps.showLibraryTab("browse")
        let folder = require("libraries.folder.Holiday 2026", timeout: 30, "the folder tree's first row")
        steps.tvFocus([(.down, 3)]) { folder.hasFocus }
        XCUIRemote.shared.press(.up)
        XCTAssertTrue(waitUntil(5) { steps.headerFocused }, "Up from the folder tree's first row reaches the header row")
        shot("folders up to the header")
    }

    /// Down from the row above a short last row lands on its last card, and Down from a last row stays
    /// on it: Browse (Codec Samples' 16 films, a last row shorter than the others), Genres' one row, the folder tree.
    func testDownFromAShortLastRow() throws {
        try launch()
        steps.pickLibrary("Codec Samples")
        XCTAssertTrue(steps.card(prefix: "Codec ASS Subtitles").exists(within: 30), "the first film")
        // Opened on Browse, no tab switch moves focus into the grid: from the header, Down enters it.
        steps.tvFocus([(.down, 2)]) { focusedCard()?.hasPrefix("Codec ASS Subtitles") == true }
        XCTAssertTrue(waitUntil(15) { focusedCard()?.hasPrefix("Codec ASS Subtitles") == true }, "focus on the first film")
        var columns = 1
        while columns < 12, move(.right) { columns += 1 }
        XCTAssertNotEqual(16 % columns, 0, "the last row is short (\(columns) columns)")
        var rows = 1
        while rows < 8, move(.down) { rows += 1 }
        XCTAssertEqual(rows, (16 + columns - 1) / columns, "Down goes row by row to the last")
        XCTAssertEqual(focusedCard()?.hasPrefix("Codec TrueHD"), true, "Down from the last column lands on the short last row's last card")
        shot("down to the short last row")
        XCUIRemote.shared.press(.down)
        // Gives a stray focus move time to show before checking focus stayed.
        sleep(1)
        XCTAssertEqual(focusedCard()?.hasPrefix("Codec TrueHD"), true, "Down from the last row stays on it")

        steps.pickLibrary("Movies")
        steps.showLibraryTab("genres")
        XCTAssertTrue(steps.prefixed("libraries.genre.").exists(within: 30), "a genre tile")
        steps.tvFocus([(.down, 2)]) { steps.focused(prefix: "libraries.genre.") }
        XCUIRemote.shared.press(.down)
        // Gives a stray focus move time to show before checking focus stayed.
        sleep(1)
        XCTAssertTrue(steps.focused(prefix: "libraries.genre."), "Down from Genres' only row stays on its tiles")
        shot("genres down from the last row")

        steps.pickLibrary("Home Videos")
        steps.showLibraryTab("browse")
        let folder = require("libraries.folder.Holiday 2026", timeout: 30, "the folder tree's first row")
        steps.tvFocus([(.down, 3)]) { folder.hasFocus }
        for _ in 0..<4 {
            XCUIRemote.shared.press(.down)
            // Paces the presses so the focus engine doesn't coalesce them.
            usleep(500_000)
        }
        XCTAssertTrue(steps.focused(prefix: "libraries.folder."), "Down from the folder tree's last row stays on its rows")
        shot("folders down from the last row")
    }

    /// Menu on the last row goes back to the first card, in a grid a screen tall and in a longer one, and then opens the
    /// sidebar.
    func testMenuOnTheLastRowGoesBackToTheTop() throws {
        try launch()
        for (library, first) in [("Codec Samples", "Codec ASS Subtitles"), ("Movies", "Alpha Archive")] {
            steps.pickLibrary(library)
            XCTAssertTrue(waitUntil(30) { focusedCard()?.hasPrefix(first) == true }, "focus on \(library)' first film")
            while move(.down) {}
            XCTAssertNotEqual(focusedCard()?.hasPrefix(first), true, "focus on \(library)' last row")
            XCUIRemote.shared.press(.menu)
            XCTAssertTrue(waitUntil(5) { focusedCard()?.hasPrefix(first) == true }, "Menu goes back to \(library)' first film")
            shot("\(library) back at the top")
            XCUIRemote.shared.press(.menu)
            XCTAssertTrue(waitUntil(5) { steps.sidebarFocused }, "Menu at \(library)' top opens the sidebar")
        }
    }

    /// Menu on the alphabet index while its letter's films load goes to them once they are in.
    func testMenuOnTheIndexWhileItsLetterLoads() throws {
        let server = try steps.libraryServer()
        guard let upstream = ServerProxy.upstream(of: server), let proxy = ServerProxy(upstream: upstream) else {
            return fail("no proxy on the loopback in front of \(server)")
        }
        addTeardownBlock { proxy.stop() }
        try launch(server: proxy.server(for: server))
        steps.pickLibrary("Movies")
        require("libraries.alpha.Z", timeout: 30, "the alphabet index")
        steps.tvFocus([(.down, 2), (.right, 12)]) { steps.focused(prefix: "libraries.alpha.") }
        proxy.hold(everyPathContaining: "/Items")
        XCUIRemote.shared.press(.down)
        XCTAssertNotNil(proxy.heldPath(within: 10), "the letter's films asked for")
        XCUIRemote.shared.press(.menu)
        // Gives a stray focus move time to show before the films come in.
        sleep(1)
        XCTAssertTrue(steps.focused(prefix: "libraries.alpha."), "focus stays on the index while the films load")
        proxy.release()
        XCTAssertNotNil(steps.focusedCard(within: 10), "focus on a film once they are in")
    }

    /// An item that a later page lists again shows and takes focus in both places. The proxy gives the last film the first
    /// one's id, read in a launch before.
    func testAnItemListedTwiceShowsInBothPlaces() throws {
        let server = try steps.libraryServer()
        guard let upstream = ServerProxy.upstream(of: server), let proxy = ServerProxy(upstream: upstream) else {
            return fail("no proxy on the loopback in front of \(server)")
        }
        addTeardownBlock { proxy.stop() }
        try launch(server: proxy.server(for: server))
        steps.pickLibrary("Movies")
        let first = steps.card(prefix: "Alpha Archive")
        XCTAssertTrue(first.exists(within: 30), "the first film")
        let identifier = first.identifier
        let id = try XCTUnwrap(identifier.split(separator: ":").last, "the first film's id")
        try proxy.rewriteJSON(#""Name":"Zulu Zone 4"([^{}]*?)"Id":"[^"]+""#, with: #""Name":"Zulu Zone 4"$1"Id":"\#(id)""#)
        try launch(server: proxy.server(for: server))
        steps.pickLibrary("Movies")
        XCTAssertTrue(waitUntil(30) { focusedCard()?.hasPrefix("Alpha Archive") == true }, "focus on the first film")
        while move(.down) {}
        while focusedCard()?.hasPrefix("Zulu Zone 4") != true, move(.right) {}
        XCTAssertEqual(focusedCard()?.hasPrefix("Zulu Zone 4"), true, "focus on the last film, listed under the first one's id")
        let focused = app.descendants(matching: .any).matching(NSPredicate(format: "hasFocus == true AND identifier BEGINSWITH 'card.'")).firstMatch
        XCTAssertEqual(focused.identifier, identifier, "the last film listed under the first one's id")
        shot("the item's second place")
        XCUIRemote.shared.press(.menu)
        XCTAssertTrue(waitUntil(5) { focusedCard()?.hasPrefix("Alpha Archive") == true }, "Menu goes back to its first place")
    }

    /// Right on the alphabet index, the last thing on the screen, stays on its letter, with no card left lifted.
    func testRightStaysOnTheAlphabetIndex() throws {
        try launch()
        steps.pickLibrary("Movies")
        require("libraries.alpha.Z", timeout: 30, "the alphabet index")
        steps.tvFocus([(.down, 2), (.right, 12)]) { steps.focused(prefix: "libraries.alpha.") }
        XCUIRemote.shared.press(.right)
        // Gives a stray focus move time to show before checking focus stayed.
        sleep(1)
        XCTAssertTrue(steps.focused(prefix: "libraries.alpha."), "Right stays on the index")
        let widths = Set(element("libraries.grid").descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'card.'"))
            .allElementsBoundByIndex.map { Int($0.frame.width.rounded()) })
        XCTAssertLessThanOrEqual((widths.max() ?? 0) - (widths.min() ?? 0), 1, "every card at rest: \(widths)")
    }

    /// A film deleted from its own menu hands focus to the one that takes its place. The proxy answers the deletion, so
    /// the server keeps the film.
    func testDeletingACardFocusesTheNext() throws {
        let server = try steps.libraryServer()
        guard let upstream = ServerProxy.upstream(of: server), let proxy = ServerProxy(upstream: upstream) else {
            return fail("no proxy on the loopback in front of \(server)")
        }
        addTeardownBlock { proxy.stop() }
        proxy.respondNoContent(method: "DELETE", pathContaining: "/Items/")
        try launch(server: proxy.server(for: server))
        steps.pickLibrary("Movies")
        XCTAssertTrue(waitUntil(30) { focusedCard()?.hasPrefix("Alpha Archive") == true }, "focus on the first film")
        for _ in 0..<3 { XCTAssertTrue(move(.down), "a row further down") }
        XCTAssertTrue(move(.right), "the film after it")
        let next = focusedCard()
        XCTAssertTrue(move(.left), "back to the film")
        let deleted = focusedCard()
        XCUIRemote.shared.press(.select, forDuration: 1.5)
        XCTAssertTrue(steps.prefixed("menu.").exists(within: 10), "the film's menu")
        steps.tvSelect(element("menu.delete_media"))
        let ok = require("menu.confirm.ok", "Delete's confirmation")
        XCTAssertTrue(waitUntil(20) { ok.isEnabled }, "Delete once the server's checks are in")
        steps.tvFocus([(.right, 2), (.left, 2)]) { steps.hasFocus(ok) }
        XCUIRemote.shared.press(.select)
        XCTAssertTrue(waitUntil(20) { proxy.log.contains("DELETE /Items/") }, "the deletion sent")
        XCTAssertTrue(waitUntil(10) { focusedCard() == next }, "focus goes from \(deleted ?? "nothing") to \(next ?? "nothing")")
        shot("after a deletion")
    }

    /// A live refetch that moves the focused card's item keeps focus on the item. The test server sorts an
    /// earlier film last (its sort title put back after); its push reaches the app about 30 s later, and the refetch
    /// moves every later film one place back, the focused one with them. The server holds its pushes while a library
    /// refreshes (another test's scan), so the test starts once none does.
    func testFocusFollowsItsItemAcrossALiveRefetch() throws {
        let server = try ServerAdmin(devServer: steps.libraryServer())
        XCTAssertTrue(server.idle(within: 300), "the test server's libraries done refreshing")
        let moved = try XCTUnwrap(server.itemId(named: "Codec AV1 HDR10"), "the test server's Codec AV1 HDR10")
        XCTAssertTrue(server.setSortTitle(moved, "Codec AV1 HDR10"), "its sort title as seeded")
        addTeardownBlock { _ = server.setSortTitle(moved, "Codec AV1 HDR10") }
        try launch()
        steps.pickLibrary("Codec Samples")
        let second = steps.card(prefix: "Codec AV1 HDR10")
        let third = steps.card(prefix: "Codec Dolby Vision P5")
        XCTAssertTrue(third.exists(within: 30), "the films")
        // Opened on Browse, no tab switch moves focus into the grid: from the header, Down enters it.
        steps.tvFocus([(.down, 2)]) { focusedCard()?.hasPrefix("Codec ASS Subtitles") == true }
        XCTAssertTrue(waitUntil(15) { focusedCard()?.hasPrefix("Codec ASS Subtitles") == true }, "focus on the first film")
        // Whichever film the second row's second card is (the columns follow the screen), it sorts after Codec AV1 HDR10.
        XCTAssertTrue(move(.down) && move(.right), "focus moves into the second row")
        let focused = try XCTUnwrap(focusedCard(), "a film focused in the second row")
        XCTAssertFalse(focused.hasPrefix("Codec ASS Subtitles") || focused.hasPrefix("Codec AV1 HDR10"), "focus on a film after Codec AV1 HDR10: \(focused)")
        let secondX = second.frame.minX
        XCTAssertTrue(server.setSortTitle(moved, "zzz Codec AV1 HDR10"), "the server sorts Codec AV1 HDR10 last")
        // The server pushes the change about 30 s later; the tab refetches at most every 2 minutes, counted from its load.
        XCTAssertTrue(waitUntil(210) { abs(third.frame.minX - secondX) < 2 }, "the live refetch moves the films after it back")
        // Gives a stray focus jump after the refetch time to show before checking focus stayed.
        sleep(2)
        XCTAssertEqual(focusedCard(), focused, "focus stays on \(focused), now a place earlier")
        shot("focus after the live refetch")
    }

    /// Down from the header row, from either end, reaches Browse's error state's Retry, and Retry loads the items again:
    /// a proxy answers the items 404 until the error shows.
    func testDownFromTheHeaderReachesBrowsesRetry() throws {
        let spec = try steps.libraryServer()
        guard let upstream = ServerProxy.upstream(of: spec), let proxy = ServerProxy(upstream: upstream) else {
            return fail("no proxy on the loopback in front of \(spec)")
        }
        addTeardownBlock { proxy.stop() }
        proxy.respondNotFound(pathContaining: "/Items")
        try launch(server: proxy.server(for: spec))
        steps.pickLibrary("Movies")
        let retry = require("state.retry", timeout: 30, "Browse's error state")
        proxy.clearRules()
        for (id, what) in [("libraries.view", "the view menu"), ("libraries.refresh", "Refresh")] {
            steps.tvFocusHeader(require(id, what))
            shot("browse error, focus on \(id)")
            XCUIRemote.shared.press(.down)
            XCTAssertTrue(waitUntil(5) { retry.hasFocus }, "Down from \(what) reaches Retry")
            shot("down from \(id)")
        }
        XCUIRemote.shared.press(.select)
        XCTAssertTrue(steps.card(prefix: "Alpha Archive").exists(within: 30), "Retry loads the films")
        XCTAssertFalse(retry.exists, "the error state gone")
        shot("browse after retry")
    }

    /// The label of the card holding focus.
    private func focusedCard() -> String? {
        let card = app.descendants(matching: .any).matching(NSPredicate(format: "hasFocus == true AND identifier BEGINSWITH 'card.'")).firstMatch
        return card.exists ? card.label : nil
    }

    /// Presses `button`; whether focus moved to another card.
    private func move(_ button: XCUIRemote.Button) -> Bool {
        let before = focusedCard()
        XCUIRemote.shared.press(button)
        return waitUntil(2) { focusedCard().map { $0 != before } ?? false }
    }
    #endif

    // MARK: - Steps

    private var steps: LibrarySteps { LibrarySteps(test: self) }

    #if os(iOS)
    // MARK: - Failures

    /// A page after the first that fails (`--dev-fail-library pages`: its first request fails as an unreachable server,
    /// asking again goes through) says so over the grid's foot with Retry, and Retry fills it.
    func testAFailedPageSaysSoAndRetryFillsIt() throws {
        launchDev(arguments: ["--dev-server", try steps.libraryServer(), "--dev-open", "libraries", "--dev-fail-library", "pages"])
        require("libraries.screen", timeout: 60, "Libraries")
        steps.pickLibrary("Movies")
        let grid = require("libraries.grid", timeout: 30, "the Browse grid")
        XCTAssertTrue(steps.card(prefix: "Alpha Archive").exists(within: 30), "the first title")
        let retry = element("grid.retry")
        for _ in 0..<8 where !retry.exists {
            grid.swipeUp(velocity: .fast)
            _ = retry.exists(within: 2)
        }
        XCTAssertTrue(retry.exists(within: 10), "the failed page's Retry")
        shot("page failed")
        steps.press(retry)
        XCTAssertTrue(waitUntil(15) { !retry.exists && !element("grid.retrying").exists }, "Retry loaded the page")
        shot("page retried")
    }

    /// Filter fields that fail to load (`--dev-fail-library filters`) say so in the Filters sheet with Retry, and Retry
    /// brings them.
    func testFailedFiltersSaySoAndRetryLoadsThem() throws {
        launchDev(arguments: ["--dev-server", try steps.libraryServer(), "--dev-open", "libraries", "--dev-fail-library", "filters"])
        require("libraries.screen", timeout: 60, "Libraries")
        steps.pickLibrary("Movies")
        require("libraries.grid", timeout: 30, "the Browse grid")
        steps.pressInHeader("libraries.filters", "the Filters capsule")
        let retry = require("libraries.filters.retry", "the filters' Retry")
        // Lets the sheet settle before the shot.
        sleep(1)
        shot("filters failed")
        steps.press(retry)
        require("libraries.filter.unwatched", "the Unwatched field after Retry")
        XCTAssertFalse(retry.exists, "Retry left with the failure")
        shot("filters retried")
    }
    #endif

    private func launch(server: String? = nil) throws {
        launchDev(arguments: ["--dev-server", try server ?? steps.libraryServer(), "--dev-open", "libraries"])
        require("libraries.screen", timeout: 60, "Libraries")
    }

    private func openFilters() {
        steps.pressInHeader("libraries.filters", "the Filters capsule")
        XCTAssertTrue(steps.prefixed("libraries.filter.").exists(within: 10), "the filter editor")
    }

    #if !os(tvOS)
    /// Closes the filter editor: a swipe down or its Apply (iPhone, iPad), Escape (the Mac).
    private func closeEditor(_ inside: XCUIElement, swipe: Bool) {
        #if os(iOS)
        if swipe {
            element("libraries.filters.sheet").swipeDown(velocity: .fast)
        } else {
            steps.press(require("libraries.filters.apply", "the sheet's Apply"))
        }
        #else
        app.typeKey(.escape, modifierFlags: [])
        #endif
        XCTAssertTrue(inside.waitForNonExistence(timeout: 10), "the editor closed")
        // Lets the editor finish closing; a press during it is dropped.
        sleep(1)
    }
    #endif

    /// The Filters capsule's label ("Filters: Filters (1)").
    private func filtersLabel() -> String {
        steps.headerLabel("libraries.filters")
    }

    /// Whether the card first in the grid is `title`'s.
    private func firstCard(is title: String) -> Bool {
        waitUntil(30) {
            let first = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'card.'")).firstMatch
            return first.exists && first.label.hasPrefix(title)
        }
    }

    /// Where the grid's first row ends: its last card's trailing edge, once the cards have loaded.
    private func firstRowEnd() -> CGFloat {
        let cards = element("libraries.grid").descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'card.'"))
        XCTAssertTrue(cards.firstMatch.exists(within: 30), "the grid's cards")
        // Lets the first row fill in before its frames are read; no count marks it full.
        sleep(1)
        let first = cards.firstMatch.frame
        return cards.allElementsBoundByIndex.map(\.frame).filter { abs($0.midY - first.midY) < first.height / 2 }.map(\.maxX).max() ?? first.maxX
    }

    /// Manage libraries' row of `library`.
    private func libraryRow(_ library: String) -> XCUIElement {
        app.descendants(matching: .any)
            .matching(NSPredicate(format: "identifier BEGINSWITH 'settings.libraries.row.' AND NOT (identifier CONTAINS '.up') AND label BEGINSWITH %@", library))
            .firstMatch
    }

    /// The row's context menu: a long press, a right click, a held Select. On iPhone and iPad XCTest stops waiting for
    /// the app's animations first: the press lifts the row for the list's drag, and the lift's animator stays paused
    /// under the menu (`waitForAnimations`).
    private func openRowMenu(_ row: XCUIElement) {
        #if os(macOS)
        row.rightClick()
        #elseif os(iOS)
        waitForAnimations(false)
        row.press(forDuration: 1.0)
        #else
        steps.tvFocus([(.down, 12), (.up, 12)]) { steps.hasFocus(row) }
        XCUIRemote.shared.press(.select, forDuration: 1.2)
        #endif
    }

    #if os(iOS)
    /// The view menu names `label` as the view shown.
    private func viewShown(_ label: String) -> Bool {
        element("libraries.view").label.hasSuffix(label)
    }

    private func visible(_ element: XCUIElement) -> Bool {
        steps.onScreen(element) && element.isHittable
    }

    /// A horizontal swipe across the content, from and to those fractions of its width.
    private func swipe(from start: CGFloat, to end: CGFloat) {
        let screen = element("libraries.screen")
        screen.coordinate(withNormalizedOffset: CGVector(dx: start, dy: 0.6))
            .press(forDuration: 0.05, thenDragTo: screen.coordinate(withNormalizedOffset: CGVector(dx: end, dy: 0.6)))
    }

    /// The pager's place as its probe (`libraries.pager`) reads: its offset across, its page's width, and the farthest a
    /// touch has moved it from a page.
    private func pagerPlace() -> (offset: CGFloat, width: CGFloat, drift: CGFloat) {
        let label = require("libraries.pager", "the pager's probe").label
        var values: [String: CGFloat] = [:]
        for part in label.split(separator: ";") {
            let pair = part.split(separator: "=").map { $0.trimmingCharacters(in: .whitespaces) }
            if pair.count == 2, let value = Double(pair[1]) { values[pair[0]] = CGFloat(value) }
        }
        return (values["offset"] ?? .nan, values["width"] ?? .nan, values["drift"] ?? .nan)
    }

    /// A pull down from the content, far past the refresh threshold, let go at once.
    private func pull(_ element: XCUIElement) {
        let start = element.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.2))
        start.press(forDuration: 0.05, thenDragTo: start.withOffset(CGVector(dx: 0, dy: 600)), withVelocity: XCUIGestureVelocity(1200), thenHoldForDuration: 0.3)
    }
    #endif
}

/// The test server's API as the development session's account (`--dev-server`'s `<kind>=<user>:<password>@<url>`):
/// a film's sort title set and put back. Jellyfin and Emby take the same calls.
private struct ServerAdmin: Sendable {
    let base: String
    let token: String
    let user: String

    init(devServer: String) throws {
        let spec = devServer.split(separator: "=", maxSplits: 1).last.map(String.init) ?? devServer
        let at = try XCTUnwrap(spec.lastIndex(of: "@"), "an account in \(devServer)")
        let account = spec[..<at].split(separator: ":", maxSplits: 1).map(String.init)
        base = String(spec[spec.index(after: at)...])
        let auth = try XCTUnwrap(
            Self.call(base, nil, "POST", "/Users/AuthenticateByName", ["Username": account.first ?? "", "Pw": account.last ?? ""]),
            "a sign-in to \(base)"
        )
        token = try XCTUnwrap(auth["AccessToken"] as? String, "a token")
        user = try XCTUnwrap((auth["User"] as? [String: Any])?["Id"] as? String, "a user id")
    }

    /// Whether every library is done refreshing within `seconds`, looked at every 5 seconds.
    func idle(within seconds: Int) -> Bool {
        for _ in 0..<(seconds / 5) {
            let folders = Self.call(base, token, "GET", "/Library/VirtualFolders", nil)?["list"] as? [[String: Any]] ?? []
            if !folders.isEmpty, folders.allSatisfy({ ($0["RefreshStatus"] as? String ?? "Idle") == "Idle" && $0["RefreshProgress"] == nil }) {
                return true
            }
            // Polls the server's API, off the main actor, at its own pace.
            Thread.sleep(forTimeInterval: 5)
        }
        return false
    }

    /// The film titled `name`.
    func itemId(named name: String) -> String? {
        let term = name.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? name
        let found = Self.call(base, token, "GET", "/Users/\(user)/Items?Recursive=true&IncludeItemTypes=Movie&SearchTerm=\(term)", nil)
        return (found?["Items"] as? [[String: Any]])?.first { $0["Name"] as? String == name }?["Id"] as? String
    }

    /// Sets the item's sort title (the server's push of the change follows); whether the server took it.
    func setSortTitle(_ id: String, _ title: String) -> Bool {
        guard let item = Self.call(base, token, "GET", "/Users/\(user)/Items/\(id)?Fields=Genres,Tags,People,Studios,ProviderIds,LockedFields,Taglines", nil) else {
            return false
        }
        var body: [String: Any] = ["Id": id, "ForcedSortName": title]
        for key in ["Name", "Overview", "ProductionYear", "PremiereDate", "OfficialRating"] { body[key] = item[key] }
        for key in ["Genres", "Tags", "People", "Studios", "LockedFields", "Taglines"] { body[key] = item[key] ?? [Any]() }
        body["ProviderIds"] = item["ProviderIds"] ?? [String: Any]()
        return Self.call(base, token, "POST", "/Items/\(id)", body) != nil
    }

    /// `method` `path` waited for: its JSON answer (empty for none; an array as `list`), nil when it failed.
    private static func call(_ base: String, _ token: String?, _ method: String, _ path: String, _ body: [String: Any]?) -> [String: Any]? {
        try? MediaBrowserTestAccount.call(method, base + path, client: MediaBrowserTestAccount.makeClient("plezy-ui-tests-libraries"), token: token, body: body, wrapArray: true)
    }
}
