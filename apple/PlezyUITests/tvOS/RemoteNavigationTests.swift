import XCTest

/// The Siri Remote over the app's chrome, the system's sidebar: Menu from a destination's page opens the sidebar on its
/// row, one press moves focus one row, and Menu in the sidebar on Home leaves the app for the Apple TV's home screen,
/// while Menu anywhere else stays in the app.
final class RemoteNavigationTests: PlezyUITestCase {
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

    /// Lets the first focus land before the next press: a press while the screen still appears goes nowhere.
    private func settle() {
        Thread.sleep(forTimeInterval: 3)
    }

    /// Waits up to 5 s for the element `id` to have focus; fails with `what` and where focus is otherwise.
    private func expectFocus(_ id: String, _ what: String) {
        if !waitUntil(5, { self.focused(id) }) {
            let here = app.descendants(matching: .any).matching(NSPredicate(format: "hasFocus == true")).firstMatch
            fail("\(what): focus is on \((try? here.snapshot())?.identifier ?? "nothing"), not \(id)")
        }
    }
}
