import XCTest

/// An item's Show link sheet (`menu.link`) on a phone, opened from its detail's ⋯, against the development Jellyfin
/// server, with a second profile (the sheet's "Open as" switch) and accessibility text, the tallest the sheet's content
/// gets: Copy keeps its size from the moment the sheet shows to five seconds later, and again once the switch swaps in
/// the longer link, and can be reached and tapped. A shot each second.
final class LinkSheetTests: PlezyUITestCase {
    private static var server: String {
        let value = ProcessInfo.processInfo.environment["PLEZY_DEV_SERVER"] ?? ""
        return value.isEmpty ? "jellyfin=maestro:maestro@http://192.168.0.15:28096" : value
    }

    func testCopyKeepsItsSizeWhenTheLinkGetsLonger() {
        let data = ["--dev-data", "linksheet\(Int(Date().timeIntervalSince1970))"]
        launchDev(arguments: ["--dev-server", Self.server, "--dev-open", "settings"] + data)
        require("settings.screen", timeout: 60, "Settings")
        press("settings.row.profiles")
        require("picker.screen", "the profile picker")
        press("picker.add")
        require("addprofile.name", "the new profile's name").tap()
        app.typeText("Guest")
        press("addprofile.continue")
        press("addconnection.option.3")
        press("borrow.option.0")
        require("picker.tile.1", timeout: 30, "the second profile")
        app.terminate()

        launchDev(arguments: ["--dev-server", Self.server, "--dev-open-item", "Maestro_Show",
                              "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityL"] + data)
        require("detail.more", timeout: 60, "the show's ⋯").tap()
        require("menu.show_link", timeout: 10, "the menu's Show link").tap()
        let copy = require("menu.link.copy", timeout: 20, "the link sheet's Copy")
        let size = copy.frame.size
        func watch(_ what: String) {
            for second in 0...5 {
                shot("\(what) \(second) s")
                let now = copy.frame.size
                if abs(now.width - size.width) > 0.5 || abs(now.height - size.height) > 0.5 {
                    fail("Copy went from \(size) to \(now) \(second) s after \(what)")
                }
                if second < 5 { sleep(1) }
            }
        }
        watch("the sheet opened")
        let toggle = require("menu.link.asProfile", "the sheet's Open as switch")
        (toggle.switches.firstMatch.exists ? toggle.switches.firstMatch : toggle).tap()
        watch("the longer link came")
        for _ in 0..<3 where !copy.isHittable { app.swipeUp() }
        copy.tap()
        shot("copied")
    }

    /// Taps `id`, the window scrolled up a third at a time until it shows.
    private func press(_ id: String) {
        let target = element(id)
        for _ in 0..<5 where !(target.exists && target.isHittable) {
            let window = app.windows.firstMatch
            window.coordinate(withNormalizedOffset: CGVector(dx: 0.3, dy: 0.7))
                .press(forDuration: 0.05, thenDragTo: window.coordinate(withNormalizedOffset: CGVector(dx: 0.3, dy: 0.4)), withVelocity: .slow, thenHoldForDuration: 0.3)
        }
        require(id, id).tap()
    }
}
