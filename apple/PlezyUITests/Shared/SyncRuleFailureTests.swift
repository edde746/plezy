#if !os(tvOS)
import XCTest

/// Sync rules says what keeps failing, on iPhone, iPad and the Mac (Apple TV has no downloads), against the dev
/// Jellyfin server: three watched marks the server refuses (`--dev-unsynced-watch 3`) and a rule for a playlist it
/// doesn't have (`--dev-failing-sync-rule`). The rule's row says its last sync failed and why; below the rules, the
/// refused changes with Retry, which says why they still didn't sync, and Discard, which asks first and then removes
/// them. Each step is kept as a screenshot.
final class SyncRuleFailureTests: PlezyUITestCase {
    func testFailuresShowWithRetryAndDiscard() throws {
        let server = try LibrarySteps(test: self).libraryServer()
        launchDev(arguments: ["--dev-server", server, "--dev-open", "downloads", "--dev-unsynced-watch", "3", "--dev-failing-sync-rule"])
        openSyncRules()
        let failed = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'syncRules.row.' AND label CONTAINS %@", "Last sync failed"))
        if !failed.firstMatch.exists(within: 60) { fail("no rule row says its last sync failed") }
        let unsynced = require("syncRules.unsynced", timeout: 30, "the refused watch changes")
        XCTAssertTrue(words(of: unsynced).contains("3 watch changes"), "the group counts the changes: \(words(of: unsynced))")
        sleep(1)
        shot("sync rules with a failed rule and refused watch changes")

        press(require("syncRules.unsynced.retry", "Retry"))
        let message = require("syncRules.message", timeout: 30, "Retry's message")
        XCTAssertTrue(words(of: message).contains("Couldn't sync watch changes"), "Retry says they still didn't sync: \(words(of: message))")
        shot("retry says why they still did not sync")
        XCTAssertTrue(unsynced.exists, "the changes stay after a failed retry")

        press(require("syncRules.unsynced.discard", "Discard"))
        press(require("downloads.dialog.confirm", timeout: 10, "Discard's question"))
        if !waitUntil(20, { !unsynced.exists }) { fail("the refused watch changes stay after Discard") }
        sleep(1)
        shot("discard removed the refused watch changes")
    }

    /// The Mac reports a text's string as its value, the others as its label.
    private func words(of text: XCUIElement) -> String {
        "\(text.label) \(text.value as? String ?? "")"
    }

    /// Opens Downloads' Sync rules from Downloads, pressed again while the screen still settles and drops it.
    private func openSyncRules() {
        if !element("downloads.screen").exists(within: 10) {
            showDownloads()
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

}
#endif
