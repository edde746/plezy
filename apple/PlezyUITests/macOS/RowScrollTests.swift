import XCTest

/// A row of cards scrolled by the pointer on the Mac, on Home's longest row against the server `PLEZY_DEV_SERVER` names
/// (the default seeded Jellyfin):
///
/// - Hovered, the row shows › (`row.forward`) and no ‹ (`row.back`) at its start; › scrolls it by about its width, no
///   further, and brings ‹; at its end › goes, and ‹ scrolls it back as › did, to its start, where ‹ goes. With the
///   sidebar shown and hidden.
/// - A press dragged along the row scrolls it and opens no card; a click on a card opens it.
/// - The plain wheel over the row scrolls the page and leaves the row where it is; a sideways scroll, and shift and the
///   wheel, scroll the row.
/// - With the system's scroll bars always shown (System Settings › Appearance, or a mouse connected under Automatically:
///   `AppleShowScrollBars`, given to the app alone), every row in the window shows its cards and no scroll bar of its
///   own.
final class RowScrollTests: PlezyUITestCase {
    func testRowsKeepTheirCardsWithScrollBarsAlwaysShown() throws {
        let server = Self.testServer
        launchDev(arguments: ["--dev-server", server, "-AppleShowScrollBars", "Always"])
        require("home.screen", timeout: 60, "Home")
        let hubs = app.descendants(matching: .any).matching(NSPredicate(
            format: "identifier BEGINSWITH 'hub.' AND NOT (identifier ENDSWITH '.viewAll') AND NOT (identifier ENDSWITH '.totalResults')"
        ))
        if !hubs.firstMatch.exists(within: 60) { fail("Home shows no row") }
        shot("home with scroll bars always shown", settled: true)
        let window = app.windows.firstMatch.frame
        let isCard = NSPredicate(format: "identifier BEGINSWITH 'card.'")
        let rows = hubs.allElementsBoundByIndex.filter { window.contains(CGPoint(x: $0.frame.midX, y: $0.frame.minY + 1)) }
        XCTAssertGreaterThan(rows.count, 1, "rows in the window")
        for row in rows {
            XCTAssertTrue(row.descendants(matching: .any).matching(isCard).firstMatch.exists, "\(row.identifier) at \(row.frame) shows no card")
            XCTAssertFalse(row.scrollBars.firstMatch.exists, "\(row.identifier) shows a scroll bar of its own")
        }
    }

    func testButtonsPageTheRowAndHideAtItsEnds() throws {
        let (row, card) = try homeRow()
        page(row, from: card)
        app.typeKey("s", modifierFlags: [.command, .control])
        if !app.splitters.firstMatch.waitForNonExistence(timeout: 5) { return fail("⌃⌘S leaves the sidebar shown") }
        // The page takes the sidebar's room.
        sleep(2)
        try skipUnlessLonger(row)
        page(row, from: card)
    }

    /// Pages `row` by its buttons to its end and back to its start, where its first `card` rests.
    private func page(_ row: XCUIElement, from card: XCUIElement) {
        let start = card.frame.minX
        row.hover()
        let forward = row.descendants(matching: .any)["row.forward"]
        let back = row.descendants(matching: .any)["row.back"]
        if !forward.exists(within: 5) { return fail("hovering \(row.identifier) at its start shows no › button") }
        if back.exists { fail("hovering \(row.identifier) at its start shows ‹") }
        // The window's shot, which leaves the pointer over the row.
        shot("hovered at the start", of: app.windows.firstMatch)

        // The row shows its cards from the sidebar to the window's edge. Its scroll view's own frame says otherwise: XCUITest
        // takes the sidebar's width off it twice.
        let window = app.windows.firstMatch.frame
        let splitter = app.splitters.firstMatch
        let left = splitter.exists ? splitter.frame.maxX : window.minX
        let width = window.maxX - left
        let cards = row.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'card.'"))
        /// Clicks `button`, which scrolls the row by about its width: a card at the end it scrolls towards (`edge`), which
        /// the row keeps, moves by `sign` times as far.
        func turn(_ button: XCUIElement, _ name: String, _ sign: CGFloat, edge: XCUIElement?) {
            guard let edge else { return fail("no card of \(row.identifier) lies past the end \(name) scrolls towards") }
            // By its identifier: the row makes and drops cards as it scrolls, which moves the others' places in it.
            let moving = row.descendants(matching: .any)[edge.identifier]
            let from = moving.frame.minX
            var last = from
            button.click()
            let rests = waitUntil(5) {
                let now = moving.frame.minX
                defer { last = now }
                return now != from && now == last
            }
            if !rests { return fail("\(name) didn't scroll \(row.identifier) and come to rest") }
            let paged = sign * (last - from)
            // Less at the row's end, where the button goes.
            if paged > width || button.exists && paged < width * 0.75 { fail("\(name) scrolled \(row.identifier) \(paged) pt, not about its width \(width)") }
        }
        turn(forward, "›", -1, edge: cards.allElementsBoundByIndex.first { $0.frame.maxX > window.maxX })
        if !back.exists(within: 3) { fail("‹ doesn't show once \(row.identifier) is scrolled from its start") }
        shot("after one page", of: app.windows.firstMatch)

        var pages = 1
        while forward.exists, pages < 40 {
            forward.click()
            pages += 1
            // The page's scroll comes to rest before the button is looked for again.
            sleep(1)
        }
        if forward.exists { return fail("› still shows after \(pages) pages of \(row.identifier)") }
        if !back.exists { fail("‹ doesn't show at the end of \(row.identifier)") }
        shot("at the end", of: app.windows.firstMatch)

        turn(back, "‹", 1, edge: cards.allElementsBoundByIndex.last { $0.frame.minX < left })
        var backs = 1
        while back.exists, backs < pages + 2 {
            back.click()
            backs += 1
            sleep(1)
        }
        if back.exists { return fail("‹ still shows after \(backs) pages back along \(row.identifier)") }
        if abs(card.frame.minX - start) > 2 { fail("‹ brought the first card to x \(card.frame.minX), not back to \(start)") }
        if !forward.exists { fail("› doesn't show at the start of \(row.identifier) again") }
        shot("back at the start", of: app.windows.firstMatch)
    }

    func testDragScrollsTheRowAndOpensNoCard() throws {
        let (row, card) = try homeRow()
        let start = card.frame.minX
        let area = row.scrollViews.firstMatch
        let from = area.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.4))
        // Held still before letting go, so the row stops where the drag does.
        from.click(forDuration: 0.2, thenDragTo: from.withOffset(CGVector(dx: -300, dy: 0)), withVelocity: .slow, thenHoldForDuration: 0.3)
        _ = waitUntil(3) { card.frame.minX < start - 200 }
        if card.frame.minX > start - 200 { fail("a drag of 300 pt to the left moved \(row.identifier)'s card from x \(start) to \(card.frame.minX)") }
        if element("detail.screen").exists(within: 3) { fail("the drag opened the card it started on") }
        shot("after a drag")

        // Dragged back to its start, the row's first card takes a click.
        let back = area.coordinate(withNormalizedOffset: CGVector(dx: 0.2, dy: 0.4))
        back.click(forDuration: 0.2, thenDragTo: back.withOffset(CGVector(dx: 600, dy: 0)), withVelocity: .slow, thenHoldForDuration: 0.3)
        _ = waitUntil(3) { abs(card.frame.minX - start) < 2 }
        if abs(card.frame.minX - start) > 2 { fail("a drag back to the right left the card at x \(card.frame.minX), not \(start)") }
        if element("detail.screen").exists(within: 3) { fail("the drag back opened the card it started on") }
        let name = row.identifier
        card.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.3)).click()
        require("detail.screen", timeout: 30, "a click on \(name)'s card opens its detail")
        shot("a click opens the card")
    }

    func testPlainWheelScrollsThePageAndSidewaysScrollsTheRow() throws {
        let (row, card) = try homeRow()
        let area = row.scrollViews.firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        let start = card.frame.minX
        let top = card.frame.minY
        // Either way: the page may stand at its top or its end.
        for deltaY: CGFloat in [-80, 80] where abs(card.frame.minY - top) < 10 {
            area.scroll(byDeltaX: 0, deltaY: deltaY)
            sleep(1)
        }
        if abs(card.frame.minY - top) < 10 { fail("the wheel over \(row.identifier) left the page where it was") }
        if abs(card.frame.minX - start) > 1 { fail("the wheel over \(row.identifier) moved it from x \(start) to \(card.frame.minX)") }
        shot("after the wheel over the row")

        area.scroll(byDeltaX: -200, deltaY: 0)
        _ = waitUntil(3) { card.frame.minX < start - 50 }
        if card.frame.minX > start - 50 { fail("a sideways scroll over \(row.identifier) left its card at x \(card.frame.minX)") }
        shot("after a sideways scroll")

        // The pointer rests on the row first, as a user's does: the row takes shift and the wheel while hovered.
        area.hover()
        sleep(1)
        let sideways = card.frame.minX
        XCUIElement.perform(withKeyModifiers: .shift) { area.scroll(byDeltaX: 0, deltaY: 200) }
        _ = waitUntil(3) { abs(card.frame.minX - sideways) > 50 }
        if abs(card.frame.minX - sideways) < 50 { fail("shift and the wheel over \(row.identifier) left its card at x \(card.frame.minX)") }
        shot("after shift and the wheel")
    }

    // MARK: - Steps

    /// Home's row with the most cards but Continue Watching (whose cards play), and its first card, the page scrolled
    /// until the card is wholly in the window. The row must reach past the window.
    private func homeRow() throws -> (XCUIElement, XCUIElement) {
        let server = Self.testServer
        launchDev(arguments: ["--dev-server", server])
        require("home.screen", timeout: 60, "Home")
        let hubs = app.descendants(matching: .any).matching(NSPredicate(
            format: "identifier BEGINSWITH 'hub.' AND identifier != 'hub.continue_watching' AND NOT (identifier ENDSWITH '.viewAll')"
        ))
        if !hubs.firstMatch.exists(within: 60) { fail("Home shows no row but Continue Watching") }
        // Home's rows settle as the rest of its content comes.
        sleep(3)
        let isCard = NSPredicate(format: "identifier BEGINSWITH 'card.'")
        let rows = (0..<min(hubs.count, 10)).map { hubs.element(boundBy: $0) }
        let row = try XCTUnwrap(rows.max {
            $0.descendants(matching: .any).matching(isCard).count < $1.descendants(matching: .any).matching(isCard).count
        }, "Home shows no row")
        let card = row.descendants(matching: .any).matching(isCard).firstMatch
        if !card.exists(within: 30) { fail("\(row.identifier) shows no card") }
        let window = app.windows.firstMatch.frame.insetBy(dx: 0, dy: 60)
        // The scroll's sign is the page's: flipped once a scroll moves the card the wrong way.
        var delta: CGFloat = -200
        for _ in 0..<12 where !window.contains(card.frame) {
            let before = card.frame.minY
            let up = card.frame.maxY > window.maxY
            app.windows.firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.6, dy: 0.5))
                .scroll(byDeltaX: 0, deltaY: up ? delta : -delta)
            // Lets the scroll come to rest before the move is measured.
            sleep(1)
            let moved = card.frame.minY - before
            if (up && moved > 0) || (!up && moved < 0) { delta = -delta }
        }
        if !window.contains(card.frame) { fail("\(card.identifier) never came wholly into the window") }
        // Kept in the window a moment: Home's rows still loading can take the page back to its top.
        sleep(1)
        try skipUnlessLonger(row)
        return (row, card)
    }

    private func skipUnlessLonger(_ row: XCUIElement) throws {
        let cards = row.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'card.'"))
        let last = cards.element(boundBy: cards.count - 1)
        try XCTSkipUnless(last.frame.maxX > app.windows.firstMatch.frame.maxX, "\(row.identifier) fits in the window: nothing to scroll")
    }
}
