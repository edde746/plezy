import XCTest

/// A game controller on iPad (`gamepad`), whose keyboard focus the D-pad moves.
final class PadGamepadTests: PlezyUITestCase {
    private lazy var steps = LibrarySteps(test: self)

    /// X opens the menu of the library grid's focused card; with a second window in front, where no card has focus, it
    /// opens none.
    func testXOpensTheFocusedCardsMenuInTheWindowInUse() throws {
        try XCTSkipUnless(UIDevice.current.userInterfaceIdiom == .pad, "keyboard focus and a second window need an iPad")
        launchDev(arguments: ["--dev-server", Self.testServer, "--dev-open", "libraries"])
        require("libraries.screen", timeout: 60, "Libraries")
        steps.pickLibrary("Movies")
        require("libraries.grid", timeout: 30, "the grid")
        let entry = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'menu.'")).firstMatch
        // A keyboard's key wakes the focus system, which an iPad has with a keyboard alone; the presses then reach the grid.
        app.typeKey(.tab, modifierFlags: [])
        for _ in 0..<6 where !entry.exists {
            gamepad("press=dpadDown")
            gamepad("press=x")
        }
        shot("controller menu")
        guard entry.exists else { return fail("X opens no card's menu") }
        app.windows.firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.02)).tap()
        XCTAssertTrue(entry.waitForNonExistence(timeout: 5), "the menu closes")

        openFromOutside(URL(string: "plezy://dev-new-window")!)
        // The new window opens; nothing on this side signals it.
        sleep(6)
        gamepad("press=x")
        shot("controller in a second window")
        XCTAssertFalse(entry.exists, "X opens the menu of a card in the window behind")
    }
}
