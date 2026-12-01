#if !os(tvOS)
import XCTest

/// A Keep synced rule on a playlist keeps the playlist's name after the app starts again, on iPhone, iPad and the Mac
/// (Apple TV has no downloads), against the dev Jellyfin server: the playlist Binge downloaded and kept synced from its
/// card's menu in Shows' Playlists, then, in the next launch of the same session (`--dev-data`), Downloads' Sync rules
/// names the rule Binge, not the playlist's id. Each step is kept as a screenshot.
final class SyncRuleTitleTests: PlezyUITestCase {
    private static let playlist = "Binge"

    func testPlaylistRuleKeepsItsNameAfterARestart() throws {
        let steps = LibrarySteps(test: self)
        let session = ["--dev-server", try steps.libraryServer(), "--dev-data", "syncruletitle\(Int(Date().timeIntervalSince1970))"]
        launchDev(arguments: session + ["--dev-open", "libraries"])
        require("libraries.screen", timeout: 60, "Libraries")
        steps.pickLibrary("Shows")
        steps.showLibraryTab("playlists")
        let binge = steps.card(prefix: Self.playlist)
        if !binge.exists(within: 30) { fail("Shows' Playlists shows no \(Self.playlist)") }
        #if os(macOS)
        binge.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.4)).rightClick()
        #else
        binge.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.4)).press(forDuration: 1.0)
        #endif
        press(require("menu.download_playlist", timeout: 10, "the playlist's Download"))
        // The download's questions, each the same dialog with new options: all episodes (the first option), Keep synced
        // (the second), then the pre-flight's Download where it asks.
        let first = require("downloads.dialog.option.0", timeout: 10, "the download dialog's which-episodes options")
        let which = first.label
        // An iPad's popover takes no tap while it still animates in.
        sleep(1)
        press(first)
        let next = element("downloads.dialog.option.0")
        if !waitUntil(10, { next.exists && next.label != which }) { fail("the download doesn't ask whether to keep it synced") }
        sleep(1)
        press(require("downloads.dialog.option.1", "the download dialog's Keep synced"))
        let confirm = element("downloads.dialog.confirm")
        if confirm.exists(within: 3) { press(confirm) }
        openSyncRules()
        // Lets the screen's rows settle before the shot.
        sleep(1)
        shot("sync rules after creating the rule")
        requireRule()
        app.terminate()

        launchDev(arguments: session + ["--dev-open", "downloads"])
        openSyncRules()
        sleep(1)
        shot("sync rules after a restart")
        requireRule()
    }

    /// Opens Downloads' Sync rules: Downloads from the chrome unless it shows (a launch opening on it), then its Sync
    /// rules button, pressed again while the screen still settles and drops it.
    private func openSyncRules() {
        if !element("downloads.screen").exists(within: 10) {
            // iPhone's tab bar holds the tab; iPad's and the Mac's sidebar the row.
            let tab = app.tabBars.buttons.matching(identifier: "nav.downloads").firstMatch
            press(tab.exists(within: 5) ? tab : require("nav.downloads", timeout: 30, "the chrome's Downloads"))
        }
        require("downloads.screen", timeout: 60, "the Downloads screen")
        let button = require("downloads.syncRules", timeout: 20, "Downloads' Sync rules")
        let screen = element("syncRules.screen")
        for _ in 0..<3 where !screen.exists {
            sleep(1)
            press(button)
            _ = screen.exists(within: 5)
        }
        if !screen.exists { fail("Sync rules doesn't open from Downloads") }
    }

    /// The one rule's row names the playlist.
    private func requireRule() {
        let rows = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'syncRules.row.' AND label BEGINSWITH %@", Self.playlist))
        if !rows.firstMatch.exists(within: 20) {
            let shown = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'syncRules.row.'")).allElementsBoundByIndex.map(\.label)
            fail("Sync rules doesn't name the rule \(Self.playlist): \(shown)")
        }
    }

    private func press(_ element: XCUIElement) {
        #if os(macOS)
        element.click()
        #else
        element.tap()
        #endif
    }
}
#endif
