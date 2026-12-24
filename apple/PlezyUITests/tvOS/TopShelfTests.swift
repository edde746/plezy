import XCTest

/// The Top Shelf's payload from a server's Continue Watching on Apple TV: a `--dev` session signs into the server
/// `PLEZY_DEV_SERVER` names (`--dev-server`'s `<kind>=<user>:<password>@<url>`, its local profile "Dev"), the app
/// publishes the profile's Continue Watching with its posters to the App Group, and the extension's reading of it
/// (`app.topShelf`, the `TopShelfProbe` over `TopShelfContent`, the code the extension runs, here in the app's process)
/// shows an owner, items and their posters as files on disk, none as a remote URL. The extension itself and the system's
/// shelf are not driven: the Home button's screenshot is for the eye only.
final class TopShelfTests: PlezyUITestCase {
    func testContinueWatchingPayloadHasLocalPosters() throws {
        launchDev(arguments: ["--dev-server", Self.testServer])
        requireShelf()
        let label = element("app.topShelf").label
        XCTAssertTrue(label.contains(" remote=0 "), "every poster is a file: \(label)")
        // A device lets the app write only under its containers' Library/Caches.
        XCTAssertTrue(label.hasSuffix(" root=Library/Caches/SystemShelfArtwork"), "the posters sit in the App Group's caches: \(label)")
        shot("app")
        XCUIRemote.shared.press(.home)
        // Lets the system's home screen come in before the shot, which is for the eye only.
        sleep(4)
        shot("home", of: XCUIScreen.main)
    }

    /// Deleting the active profile ends its session: the shelf's payload has no owner and no item within a few seconds,
    /// and nothing the profile's write had under way brings its shelf back.
    func testRemovingTheProfileClearsTheShelf() throws {
        launchDev(arguments: ["--dev-server", Self.testServer, "--dev-open", "settings"])
        requireShelf()
        require("settings.row.manage_libraries", timeout: 60, "Settings once the launch's sign-in has ended")
        activate("settings.row.profiles", "Settings → Profiles")
        require("picker.tile.0", timeout: 20, "the picker's profile")
        activate("picker.tile.0.manage", "the profile's Manage")
        activate("profile.delete", "Delete profile")
        require("confirm.ok", timeout: 10, "Delete profile asks first")
        activate("confirm.ok", "Delete")
        let probe = element("app.topShelf")
        let cleared = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in probe.label.hasPrefix("owner=no items=0 ") }, object: nil)
        if XCTWaiter().wait(for: [cleared], timeout: 6) != .completed {
            fail("the Top Shelf still shows the deleted profile's shelf: \(probe.exists ? probe.label : "no probe")")
        }
        shot("cleared")
        // A write the profile had under way would land within its 8 s of downloads.
        sleep(10)
        if !probe.label.hasPrefix("owner=no items=0 ") { fail("the deleted profile's shelf came back: \(probe.label)") }
    }

    /// Walks the remote's focus to `id` and presses Select.
    private func activate(_ id: String, _ what: String) {
        walkFocus(to: require(id, what), what)
        pressAndSettle(.select)
    }

    /// Waits for the profile's shelf: an owner, an item and a poster on disk.
    private func requireShelf() {
        let probe = element("app.topShelf")
        let shown = NSPredicate { _, _ in
            let label = probe.label
            return label.hasPrefix("owner=yes") && !label.contains(" shelf=0 ") && !label.contains(" images=0 ")
        }
        let wait = XCTNSPredicateExpectation(predicate: shown, object: nil)
        if XCTWaiter().wait(for: [wait], timeout: 90) != .completed {
            fail("the Top Shelf shows no item with a poster: \(probe.exists ? probe.label : "no probe")")
        }
    }
}
