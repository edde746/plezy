import XCTest

/// The Siri Remote over the app's chrome, the system's sidebar: Menu from a destination's page opens the sidebar on its
/// row, one press moves focus one row, and Menu in the sidebar on Home leaves the app for the Apple TV's home screen,
/// while Menu anywhere else stays in the app.
final class RemoteNavigationTests: PlezyUITestCase {
    /// At the app's start the first card takes focus out of the sidebar, which the system opens by itself.
    func testHomesFirstCardHasFocusAtTheStart() {
        launchDev(arguments: ["--dev-server", Self.testServer])
        require("home.screen", timeout: 90, "Home")
        expectFocusOnFirstCard()
        // Past the sidebar's own closing.
        Thread.sleep(forTimeInterval: 10)
        expectFocusOnFirstCard()
        shot("home at the start")
    }

    func testOnePressIsOneRowAndMenuOnHomesRowGoesToTheHomeScreen() {
        launchSignedInToPlex()
        settle()
        XCUIRemote.shared.press(.menu)
        expectFocus("nav.home", "Menu from Home's page opens the sidebar, on Home")
        let rows = sidebarRows()
        if rows.count < 2 { fail("the sidebar shows \(rows)") }
        XCUIRemote.shared.press(.down)
        expectFocus(rows[1], "one press down is one row on")
        XCUIRemote.shared.press(.up)
        expectFocus("nav.home", "one press up is one row back")
        shot("sidebar on home")
        XCUIRemote.shared.press(.menu)
        if !app.wait(for: .runningBackground, timeout: 10) {
            fail("Menu on Home's row left the app in \(app.state.rawValue), not for the home screen")
        }
    }

    func testMenuOffTheRootStaysInTheApp() {
        launchSignedInToPlex()
        settle()
        openSidebar()
        guard let library = sidebarRows().first(where: { $0.hasPrefix("nav.library.") }) else { return fail("no library in the sidebar") }
        pickInSidebar(library)
        require("libraries.screen", timeout: 30, "the library's page")
        settle()
        // From the library's page to its row: the app keeps Menu.
        XCUIRemote.shared.press(.menu)
        expectFocus(library, "Menu from the library's page goes to its row")
        if app.state != .runningForeground { fail("Menu off the root left the app") }
        shot("library row")
    }

    /// Menu on a card shelves down Home brings focus back to Home's first card, shown at the top; Menu from there opens
    /// the sidebar on Home, as Menu at the top does.
    func testMenuFromALowerShelfGoesToTheFirstCardThenTheSidebar() {
        launchDev(arguments: ["--dev-server", Self.testServer])
        require("home.screen", timeout: 90, "Home")
        let focusedCard = app.descendants(matching: .any).matching(NSPredicate(format: "hasFocus == true AND identifier BEGINSWITH 'card.'")).firstMatch
        if !waitUntil(60, { focusedCard.exists }) { return fail("no card of Home takes focus") }
        settle()
        guard let first = try? focusedCard.snapshot() else { return fail("Home's first card lost focus") }
        // At a viewer's pace: each press once the last move has settled.
        for _ in 0..<3 {
            pressAndSettle(.down)
            Thread.sleep(forTimeInterval: 1)
        }
        let onFirst = { (try? focusedCard.snapshot()).map { $0.identifier == first.identifier && abs($0.frame.minY - first.frame.minY) < 2 } ?? false }
        if !focusedCard.exists || onFirst() { return fail("three presses down leave focus on \(focusedId), not a card of a lower shelf") }
        shot("home lower shelf")
        XCUIRemote.shared.press(.menu)
        _ = waitUntil(5, onFirst)
        shot("home menu from a lower shelf")
        if !onFirst() {
            return fail("Menu from a lower shelf leaves focus on \(focusedId) at \(String(describing: (try? focusedElement.snapshot())?.frame)), not the first card at \(first.frame)")
        }
        // Down to a lower shelf's card, its page and back: focus comes back to that card, not the first one again.
        for _ in 0..<2 {
            pressAndSettle(.down)
            Thread.sleep(forTimeInterval: 1)
        }
        guard let opener = try? focusedCard.snapshot(), !onFirst() else { return fail("two presses down leave focus on \(focusedId)") }
        XCUIRemote.shared.press(.select)
        require("detail.screen", timeout: 30, "the card's page")
        settle()
        XCUIRemote.shared.press(.menu)
        let backOnOpener = { (try? focusedCard.snapshot())?.identifier == opener.identifier }
        _ = waitUntil(5, backOnOpener)
        // Past any focus a stale request would still give.
        Thread.sleep(forTimeInterval: 2)
        if !backOnOpener() { return fail("back from the card's page, focus is on \(focusedId), not \(opener.identifier)") }
        XCUIRemote.shared.press(.menu)
        if !waitUntil(5, onFirst) { return fail("Menu again leaves focus on \(focusedId), not the first card") }
        settle()
        XCUIRemote.shared.press(.menu)
        expectFocus("nav.home", "Menu from the first card opens the sidebar, on Home")
        if app.state != .runningForeground { fail("Menu from the first card left the app") }
    }

    /// Lets the first focus land before the next press: a press while the screen still appears goes nowhere.
    private func settle() {
        Thread.sleep(forTimeInterval: 3)
    }

    /// Waits up to 5 s for the element `id` to have focus; fails with `what` and where focus is otherwise.
    private func expectFocus(_ id: String, _ what: String) {
        if !waitUntil(5, { self.focused(id) }) {
            let here = focusedElement
            fail("\(what): focus is on \((try? here.snapshot())?.identifier ?? "nothing"), not \(id)")
        }
    }
}
