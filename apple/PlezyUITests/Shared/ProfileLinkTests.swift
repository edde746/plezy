import XCTest

/// Show profile link: a `--dev` session signed in to the test server (`--dev-server`, its local profile "Dev"),
/// Settings → Manage profiles, the tile's context menu (a long press, a right click on the Mac, a long press of Select
/// on Apple TV), Show profile link: the link sheet (`picker.link`) with its code, the link and what opening it does.
final class ProfileLinkTests: PlezyUITestCase {
    func testShowProfileLink() {
        launchDev(arguments: ["--dev-server", Self.testServer, "--dev-open", "settings"])
        // The hub fills in as the session loads, rows coming in above Manage profiles: the server's Account preferences
        // comes last; a click while rows move goes nowhere.
        require("settings.row.account_preferences", timeout: 30, "Settings' Account preferences row")
        activate("settings.row.profiles", "Settings → Manage profiles")
        let tile = require("picker.tile.0", timeout: 20, "the picker's profile")
        #if os(tvOS)
        _ = tile
        walkFocus(to: element("picker.tile.0"), "the picker's profile")
        XCUIRemote.shared.press(.select, forDuration: 1.5)
        #elseif os(macOS)
        tile.rightClick()
        #else
        tile.press(forDuration: 1.2)
        #endif
        // A menu item reads its words as its title on the Mac, as its label elsewhere.
        let entry = app.descendants(matching: .any).matching(NSPredicate(
            format: "identifier BEGINSWITH 'picker.tile.0.menu.' AND (label == 'Show profile link' OR title == 'Show profile link')"
        )).firstMatch
        if !entry.exists(within: 10) { fail("no Show profile link in the profile's context menu") }
        #if os(tvOS)
        // The context menu's focus starts on its first entry, Show profile link (Manage is the button under the tile).
        pressAndSettle(.select)
        #else
        activate(entry.identifier, "Show profile link")
        #endif
        require("picker.link", timeout: 10, "the profile's link sheet")
        require("picker.link.qr", timeout: 10, "the link's QR code")
        let text = require("picker.link.text", "the link as text")
        // A selectable text reads as its value on the Mac, as its label elsewhere.
        let link = text.label.isEmpty ? ((text.value as? String) ?? "") : text.label
        if !link.hasPrefix("plezy://") { fail("the sheet's link is '\(link)', not a plezy:// link") }
        let hint = app.staticTexts["Opening this link switches to this profile."]
        if !hint.exists(within: 5) { fail("the sheet doesn't say what opening the link does") }
        shot("profile link")
    }

    /// Presses `id` as each platform does: a tap, a click, or the remote's focus walked there and Select.
    private func activate(_ id: String, _ what: String) {
        let target = require(id, what)
        #if os(tvOS)
        walkFocus(to: target, what)
        pressAndSettle(.select)
        #elseif os(macOS)
        if !waitUntil(10, { target.isHittable }) { fail("\(what): \(id) can't be clicked") }
        target.click()
        #else
        if !waitUntil(10, { target.isHittable }) { fail("\(what): \(id) can't be tapped") }
        target.tap()
        #endif
    }

}
