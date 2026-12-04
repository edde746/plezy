import XCTest

/// The Mac's controls under the pointer against the test Jellyfin server (`PLEZY_DEV_SERVER`): a Movies card, Shuffle
/// library in the header row, a sidebar row, then over Maestro Show's detail its Play and a season's chip. Each is shot
/// with the pointer still on it, beside the header row at rest; and the menu bar's View menu open.
final class HoverShots: PlezyUITestCase {
    // The Mac runs reach the test servers through loopback tunnels: the local network needs a prompt answered.
    private static var server: String {
        let value = ProcessInfo.processInfo.environment["PLEZY_DEV_SERVER"] ?? ""
        return value.isEmpty ? "jellyfin=maestro:maestro@http://127.0.0.1:28096" : value
    }

    func testPointerOverControls() {
        launchDev(arguments: ["--dev-server", Self.server, "--dev-open", "libraries"])
        require("libraries.screen", timeout: 60, "Libraries")
        let steps = LibrarySteps(test: self)
        steps.pickLibrary("Movies")
        require("libraries.grid", timeout: 30, "the Movies grid")
        let card = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'card.'")).firstMatch
        if !card.exists(within: 30) { fail("the grid's cards") }
        // Lets the cards' artwork load before the shot; nothing signals it.
        sleep(4)
        shot("movies at rest")
        hovered("a card", card)
        hovered("shuffle library", require("libraries.shuffle", "Shuffle library"))
        hovered("a sidebar row", require("nav.library.Shows", "Shows in the sidebar"))

        steps.pickLibrary("Shows")
        let show = steps.card(prefix: "Maestro Show")
        if !show.exists(within: 30) { fail("the Shows library lists no Maestro Show") }
        show.click()
        require("detail.screen", timeout: 30, "Maestro Show's detail")
        let seasons = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'detail.season.'"))
        if !seasons.firstMatch.exists(within: 30) { fail("Maestro Show's season chips") }
        // Lets the detail's artwork load before the shot; nothing signals it.
        sleep(3)
        hovered("play", require("detail.play", "Play"))
        hovered("a season chip", seasons.element(boundBy: seasons.count - 1))
    }

    /// The menu bar's View menu open over Home.
    func testViewMenu() {
        launchDev(arguments: ["--dev-server", Self.server])
        require("home.screen", timeout: 60, "Home")
        app.menuBars.menuBarItems["View"].click()
        sleep(1)
        shotOfMenu("view menu")
        app.typeKey(.escape, modifierFlags: [])
    }

    /// Shoots the window with the pointer resting on `element`.
    private func hovered(_ name: String, _ element: XCUIElement) {
        element.hover()
        sleep(1)
        shot("\(name) under the pointer", of: app.windows.firstMatch)
    }
}
