import XCTest

/// Apple TV's sidebar, signed in to the lab Plex: its rows, a picked library's page with its row of controls on the
/// collapsed label's line, and Search's field under that label.
final class SidebarTests: PlezyUITestCase {
    func testSidebarListsTheDestinationsThenTheLibraries() {
        launchSignedInToPlex()
        openSidebar()
        shot("sidebar")
        let rows = sidebarRows()
        XCTAssertEqual(rows.first, "nav.home", "Home first: \(rows)")
        XCTAssertFalse(rows.contains("nav.libraries"), "no Libraries row: \(rows)")
        guard let search = rows.firstIndex(of: "nav.search"),
              let library = rows.firstIndex(where: { $0.hasPrefix("nav.library.") }) else {
            return fail("no Search or no library in the sidebar: \(rows)")
        }
        XCTAssertLessThan(search, library, "the libraries after Search: \(rows)")
        XCTAssertTrue(rows[library...].allSatisfy { $0.hasPrefix("nav.library.") }, "the libraries last: \(rows)")
    }

    func testAPickedLibraryPutsFocusOnItsFirstTitle() {
        launchSignedInToPlex()
        pickFirstLibrary()
        guard let first = topRow().first else { return fail("the library shows no titles") }
        if !waitUntil(10, { self.focusedCard() == first.identifier }) {
            fail("focus is on \(focusedCard() ?? "no card"), not the first title \(first.identifier)")
        }
        shot("library")
    }

    func testAPickedLibraryShownAsAListPutsFocusOnItsFirstTitle() {
        launchSignedInToPlex(settings: ["view_mode=list"])
        pickFirstLibrary()
        let row = topRow()
        // A list holds one title per row.
        guard row.count == 1, let first = row.first else { return fail("the library's first row holds \(row.count) titles, not a list's one") }
        if !waitUntil(10, { self.focusedCard() == first.identifier }) {
            fail("focus is on \(focusedCard() ?? "no card"), not the first title \(first.identifier)")
        }
        shot("library as a list")
    }

    /// Signed in to two servers, the sidebar holds more libraries than fit: each row focused on the way to the last
    /// library and back up to Home carries its identifier, and the last library, picked, puts focus on its first title.
    func testRowsKeepTheirIdentifiersAsTheSidebarScrolls() throws {
        let env = ProcessInfo.processInfo.environment
        guard let first = env["PLEZY_DEV_SERVER"].flatMap({ $0.isEmpty ? nil : $0 }),
              let second = env["PLEZY_SECOND_SERVER"].flatMap({ $0.isEmpty ? nil : $0 }) else {
            throw XCTSkip("PLEZY_DEV_SERVER and PLEZY_SECOND_SERVER name no two servers")
        }
        launchDev(arguments: ["--dev-server", first, "--dev-server", second, "--dev-open", "home"])
        require("home.screen", timeout: 60, "Home")
        openSidebar()
        guard let down = walkSidebar(.down) else { return }
        XCTAssertTrue(down.last?.hasPrefix("nav.library.") == true, "the last row a library: \(down)")
        let list = app.collectionViews["Sidebar"]
        let home = list.cells.matching(identifier: "nav.home").firstMatch
        if home.exists, home.frame.minY >= list.frame.minY {
            return fail("the sidebar doesn't scroll: Home stays at \(home.frame) with \(down.count) rows")
        }
        shot("sidebar at its last library")
        guard let up = walkSidebar(.up) else { return }
        XCTAssertEqual(up.last, "nav.home", "back up at Home: \(up)")
        guard walkSidebar(.down) != nil else { return }
        XCUIRemote.shared.press(.select)
        require("libraries.screen", timeout: 30, "the last library's page")
        if !waitUntil(30, { !self.topRow().isEmpty }) { return fail("the last library shows no titles") }
        guard let title = topRow().first?.identifier else { return fail("the last library shows no titles") }
        if !waitUntil(10, { self.focusedCard() == title }) {
            fail("focus is on \(focusedCard() ?? "no card"), not the last library's first title \(title)")
        }
    }

    func testUpFromEachOfTheFirstColumnsReachesTheRow() {
        launchSignedInToPlex()
        pickFirstLibrary()
        let row = topRow()
        guard row.count >= 3 else { return fail("the library's first row has \(row.count) titles") }
        for column in 0..<3 {
            focusCard(row[column].identifier)
            XCUIRemote.shared.press(.up)
            if !waitUntil(3, { self.rowControlFocused }) { fail("Up from column \(column + 1) doesn't reach the row") }
            if column == 0 { shot("up from the first title") }
            XCUIRemote.shared.press(.down)
            _ = waitUntil(3) { self.focusedCard() != nil }
        }
    }

    /// Up from a title of the first row past the first reaches the row, and Down from there lands on that title again,
    /// not on the title under the row's control.
    func testDownFromTheRowReturnsToTheTitleItCameFrom() {
        launchSignedInToPlex()
        pickFirstLibrary()
        let row = topRow()
        guard row.count >= 3 else { return fail("the library's first row has \(row.count) titles") }
        for column in 1..<row.count {
            let title = row[column].identifier
            focusCard(title)
            if column == 1 { shot("second title focused") }
            XCUIRemote.shared.press(.up)
            if !waitUntil(3, { self.rowControlFocused }) { return fail("Up from column \(column + 1) doesn't reach the row") }
            if column == 1 { shot("up from the second title") }
            XCUIRemote.shared.press(.down)
            let back = waitUntil(3) { self.focusedCard() == title }
            if column == 1 { shot("down from the row") }
            if !back { return fail("Down from the row lands on \(focusedCard() ?? "no title"), not \(title) of column \(column + 1)") }
        }
    }

    func testMenuFromTheRowOpensTheSidebar() {
        launchSignedInToPlex()
        pickFirstLibrary()
        XCUIRemote.shared.press(.up)
        if !waitUntil(3, { self.rowControlFocused }) { return fail("Up from the first title doesn't reach the row") }
        XCUIRemote.shared.press(.menu)
        if !waitUntil(5, { self.sidebarFocused }) { fail("Menu from the row doesn't open the sidebar") }
        shot("sidebar from the row")
    }

    func testAPushedPageCoversTheSidebarAndBackReturnsToTheTitle() {
        launchSignedInToPlex()
        pickFirstLibrary()
        guard let title = topRow().first?.identifier else { return fail("the library shows no titles") }
        if !waitUntil(10, { self.focusedCard() == title }) { return fail("focus isn't on the first title") }
        let library = app.staticTexts.allElementsBoundByIndex
            .first { $0.frame.height > 0 && $0.frame.minY < 120 && $0.frame.minX < 300 && !$0.label.isEmpty }?.label ?? ""
        XCUIRemote.shared.press(.select)
        require("detail.screen", timeout: 30, "the title's page")
        if !waitUntil(10, { self.collapsedLabel(library) == nil }) { fail("the collapsed label \(library) shows over the title's page") }
        shot("pushed page")
        XCUIRemote.shared.press(.menu)
        if !waitUntil(10, { self.focusedCard() == title }) { fail("Back leaves focus on \(focusedCard() ?? "no title"), not \(title)") }
        XCTAssertNotNil(collapsedLabel(library), "the library's page names itself again")
    }

    func testAnAlbumFromTheMusicLibraryCoversTheSidebar() {
        launchSignedInToPlex()
        pickInSidebar("nav.library.Music")
        require("libraries.screen", timeout: 30, "Music's page")
        // Music's first card, an artist's page's first album when it opens on artists.
        let album = element("music.album")
        for _ in 0..<2 where !album.exists {
            if !waitUntil(30, { self.focusedCard() != nil }) { return fail("no card holds focus") }
            XCUIRemote.shared.press(.select)
            _ = album.waitForExistence(timeout: 15)
        }
        if !album.exists { return fail("no album opens from Music") }
        XCTAssertNil(collapsedLabel("Music"), "no collapsed label over the album's page")
        shot("album page")
    }

    func testSearchFieldIsClearOfTheCollapsedLabel() {
        launchSignedInToPlex()
        pickInSidebar("nav.search")
        require("search.screen", timeout: 30, "Search")
        let field = app.searchFields.firstMatch
        if !field.waitForExistence(timeout: 20) { return fail("Search shows no field") }
        guard let label = collapsedLabel("Search") else { return fail("no collapsed label named Search") }
        shot("search")
        XCTAssertGreaterThanOrEqual(field.frame.minY, label.frame.maxY, "the field (\(field.frame)) under the label (\(label.frame))")
    }

    /// Moves focus along the open sidebar to its row at the end `direction` (`.down`: its last; `.up`: Home, its first);
    /// the identifiers of the rows focused on the way, or nil, failed, at a focused row without one.
    private func walkSidebar(_ direction: XCUIRemote.Button) -> [String]? {
        let list = app.collectionViews["Sidebar"]
        let focusedRow = list.cells.matching(NSPredicate(format: "hasFocus == true")).firstMatch
        var seen: [String] = []
        for _ in 0..<40 {
            guard let here = try? focusedRow.snapshot() else { fail("no sidebar row has focus after \(seen)"); return nil }
            guard here.identifier.hasPrefix("nav.") else {
                fail("the focused row \(here.label) has no identifier, after \(seen)")
                return nil
            }
            seen.append(here.identifier)
            // A press past the end leaves the sidebar: none at Home, or once no row comes below this one. The list makes
            // the rows above only as it scrolls up to them.
            if direction == .up, here.identifier == "nav.home" { return seen }
            let rows = { (try? list.snapshot())?.children.filter { $0.elementType == .cell } ?? [] }
            if direction == .down, !waitUntil(1, { rows().contains { $0.frame.minY >= here.frame.maxY - 1 } }) { return seen }
            // Focus moved: the focused row or, where the list scrolls under a focus held in place, the rows moved.
            let layout = { rows().map { "\($0.identifier) \($0.frame) \($0.hasFocus)" } }
            let before = layout()
            XCUIRemote.shared.press(direction)
            if !waitUntil(3, { layout() != before }) {
                fail("\(direction) from \(here.identifier) doesn't move focus in the sidebar")
                return nil
            }
        }
        fail("the sidebar never ends: \(seen)")
        return nil
    }

    /// Opens the sidebar and picks its first library; waits for the library's titles.
    private func pickFirstLibrary() {
        openSidebar()
        guard let library = sidebarRows().first(where: { $0.hasPrefix("nav.library.") }) else {
            return fail("no library in the sidebar")
        }
        pickInSidebar(library)
        require("libraries.screen", timeout: 30, "the library's page")
        if !waitUntil(30, { !self.topRow().isEmpty }) { fail("the library shows no titles") }
    }

    /// The titles of the library's first row, leading to trailing.
    private func topRow() -> [any XCUIElementSnapshot] {
        let cards = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'card.'"))
        let shown = (0..<cards.count).compactMap { try? cards.element(boundBy: $0).snapshot() }
            .filter { $0.frame.width > 0 && $0.frame.minY > 0 && $0.frame.maxY < 1080 }
        // The focused card is drawn larger: the row's cards by their centres.
        guard let top = shown.min(by: { $0.frame.minY < $1.frame.minY })?.frame else { return [] }
        return shown.filter { abs($0.frame.midY - top.midY) < top.height / 2 }.sorted { $0.frame.minX < $1.frame.minX }
    }

    private func focusedCard() -> String? {
        let card = app.descendants(matching: .any).matching(NSPredicate(format: "hasFocus == true AND identifier BEGINSWITH 'card.'")).firstMatch
        return (try? card.snapshot())?.identifier
    }

    /// A control of the library's row, on the collapsed label's line, has focus: a menu's focus is the system's element
    /// inside it, without identity, so by where it lies (past the label, above the titles).
    private var rowControlFocused: Bool {
        let focused = app.descendants(matching: .any).matching(NSPredicate(format: "hasFocus == true")).firstMatch
        guard let snapshot = try? focused.snapshot() else { return false }
        return snapshot.frame.minY < 120 && snapshot.frame.minX > 300
    }

    /// Moves focus along the first row to the card `id`.
    private func focusCard(_ id: String) {
        for _ in 0..<8 {
            guard let here = focusedCard(), here != id,
                  let from = topRow().first(where: { $0.identifier == here }),
                  let to = topRow().first(where: { $0.identifier == id }) else { break }
            XCUIRemote.shared.press(from.frame.minX < to.frame.minX ? .right : .left)
            _ = waitUntil(2) { self.focusedCard() != here }
        }
        if focusedCard() != id { fail("focus never reaches \(id): it is on \(focusedCard() ?? "no card")") }
    }
}
