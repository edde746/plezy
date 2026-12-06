import XCTest

/// A show's detail page under the system's navigation bar, against the development Jellyfin server, in the dark and the
/// light theme: at rest the bar shows Back and the cast button alone over the art, its title hidden while the page's
/// own shows; scrolled until the page's title has gone under the bar, the bar names the page. Beside iOS 27.1's
/// vertical bar (the iPhone Duo), whose column holds Back, the system shows no bar title, as in Settings there; a page
/// that fits its window (iPad's wide layout) doesn't scroll. On a phone also on its side. Each state is kept as a
/// screenshot.
final class DetailTopBarTests: PlezyUITestCase {
    private static var server: String {
        let value = ProcessInfo.processInfo.environment["PLEZY_DEV_SERVER"] ?? ""
        return value.isEmpty ? "jellyfin=maestro:maestro@http://192.168.0.15:28096" : value
    }

    func testBarNamesThePageOnceItsTitleHasScrolledUnderIt() {
        for theme in ["dark", "light"] {
            launchDev(settings: ["theme_mode=\(theme)"], arguments: ["--dev-server", Self.server, "--dev-open-item", "Maestro_Show"])
            let heading = require("detail.title", timeout: 60, "Maestro Show's title")
            // The backdrop loads over the network.
            sleep(3)
            let barTitle = app.navigationBars.staticTexts["Maestro Show"]
            if barTitle.exists { fail("the bar names the page while its own title shows") }
            shot("\(theme) at rest")
            scroll(by: 0.15)
            shot("\(theme) scrolled a little")
            for _ in 0..<4 where heading.frame.maxY > 0 && !barTitle.exists { scroll(by: 0.25) }
            shot("\(theme) scrolled")
            let back = require("BackButton", "Back")
            let column = back.frame.minX > app.windows.firstMatch.frame.midX
            if !column, heading.frame.maxY < back.frame.minY, !barTitle.exists(within: 3) {
                fail("the bar doesn't name the page once its title has scrolled under it: \(heading.frame)")
            }
            if UIDevice.current.userInterfaceIdiom == .phone {
                XCUIDevice.shared.orientation = .landscapeLeft
                // The turn's layout settles before the shot; nothing on this side signals it.
                sleep(3)
                shot("\(theme) scrolled landscape")
                XCUIDevice.shared.orientation = .portrait
                sleep(2)
            }
        }
    }

    /// Drags the page up by `fraction` of the window, slowly enough not to fling, and lets it settle.
    private func scroll(by fraction: CGFloat) {
        let window = app.windows.firstMatch
        window.coordinate(withNormalizedOffset: CGVector(dx: 0.4, dy: 0.7))
            .press(forDuration: 0.05, thenDragTo: window.coordinate(withNormalizedOffset: CGVector(dx: 0.4, dy: 0.7 - fraction)),
                   withVelocity: .slow, thenHoldForDuration: 0.3)
        sleep(1)
    }
}
