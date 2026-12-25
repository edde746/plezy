#if !os(tvOS)
import XCTest

/// A Keep synced rule on a playlist keeps the playlist's name after the app starts again, on iPhone, iPad and the Mac
/// (Apple TV has no downloads), against the dev Jellyfin server: the playlist Binge downloaded and kept synced from its
/// card's menu in Shows' Playlists, then, in the next launch of the same session (`--dev-data`), Downloads' Sync rules
/// names the rule Binge, not the playlist's id. A show is kept synced from its card's menu too. Each step is kept as a
/// screenshot.
final class SyncRuleTitleTests: PlezyUITestCase {
    private static let playlist = "Binge"

    func testPlaylistRuleKeepsItsNameAfterARestart() throws {
        let steps = LibrarySteps(test: self)
        let session = ["--dev-server", Self.testServer, "--dev-data", "syncruletitle\(Int(Date().timeIntervalSince1970))"]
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
        // The Mac asks in menus, whose entries have a title and no label.
        let which = NSPredicate(format: "label == %@ AND title == %@", first.label, first.title)
        // An iPad's popover takes no tap while it still animates in.
        sleep(1)
        press(first)
        let next = app.descendants(matching: .any).matching(identifier: "downloads.dialog.option.0")
            .matching(NSCompoundPredicate(notPredicateWithSubpredicate: which)).firstMatch
        if !next.exists(within: 10) { fail("the download doesn't ask whether to keep it synced") }
        sleep(1)
        press(require("downloads.dialog.option.1", "the download dialog's Keep synced"))
        let confirm = element("downloads.dialog.confirm")
        if confirm.exists(within: 3) { press(confirm) }
        openSyncRules()
        shot("sync rules after creating the rule", settled: true)
        requireRule()
        app.terminate()

        launchDev(arguments: session + ["--dev-open", "downloads"])
        openSyncRules()
        shot("sync rules after a restart", settled: true)
        requireRule()
    }

    /// A show's Download asks which episodes in a form with the Specials switch, then once or kept synced: the second
    /// question stays up as the form goes, and its answer makes the rule.
    func testAShowIsKeptSyncedFromItsMenu() throws {
        let steps = LibrarySteps(test: self)
        let title = "Second Show"
        launchDev(arguments: ["--dev-server", Self.testServer, "--dev-open", "libraries"])
        require("libraries.screen", timeout: 60, "Libraries")
        steps.pickLibrary("Shows")
        let show = steps.card(prefix: title)
        if !show.exists(within: 30) { fail("Shows lists no \(title)") }
        askDownload(of: show)
        press(require("downloads.dialog.option.2", "the form's Next 5 unwatched"))
        if !element("downloads.dialog.switch").waitForNonExistence(timeout: 10) { fail("the form stays after its pick") }
        // The closed form's last report comes with the end of its animation.
        sleep(1)
        press(require("downloads.dialog.option.1", timeout: 5, "the second question's Keep synced"))
        openSyncRules()
        requireRule(title)
        shot("sync rules of a show", settled: true)
    }

    /// A show's download questions follow each other whichever closes them: the episodes form gives way to the number's,
    /// swiping the number's away brings the episodes back, swiping those away ends the download, and the number entered
    /// leads to once or kept synced, which makes the rule.
    func testAShowsDownloadQuestionsFollowEachOther() throws {
        let steps = LibrarySteps(test: self)
        let title = "Second Show"
        launchDev(arguments: ["--dev-server", Self.testServer, "--dev-open", "libraries"])
        require("libraries.screen", timeout: 60, "Libraries")
        steps.pickLibrary("Shows")
        let show = steps.card(prefix: title)
        if !show.exists(within: 30) { fail("Shows lists no \(title)") }
        let form = element("downloads.dialog.switch"), count = element("downloads.dialog.count")

        askDownload(of: show)
        press(require("downloads.dialog.option.4", "the form's Custom amount"))
        stays(count, "the number's question")
        dismissSheet()
        stays(form, "the episodes after the number was swiped away")
        dismissSheet()
        if !form.waitForNonExistence(timeout: 5) { fail("the form stays after a swipe") }
        // The end of the closing, whose report must not bring anything back.
        sleep(1)
        if form.exists || count.exists { fail("a question came back after the last was swiped away") }

        askDownload(of: show)
        press(require("downloads.dialog.option.4", "the form's Custom amount"))
        stays(count, "the number's question")
        press(count)
        count.typeText("3")
        press(require("downloads.dialog.confirm", "the number's Download"))
        if !count.waitForNonExistence(timeout: 5) { fail("the number's question stays after its answer") }
        sleep(1)
        press(require("downloads.dialog.option.1", timeout: 5, "the last question's Keep synced"))
        openSyncRules()
        requireRule(title)
        shot("sync rules after a number", settled: true)
    }

    /// Picks Download in `card`'s menu and waits for the episodes form.
    private func askDownload(of card: XCUIElement) {
        let place = card.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.4))
        #if os(macOS)
        place.rightClick()
        #else
        place.press(forDuration: 1.0)
        #endif
        press(require("menu.download", timeout: 10, "the show's Download"))
        stays(element("downloads.dialog.switch"), "the episodes form")
    }

    /// Waits for `question`, then that it is still up once the sheet before it has closed for good.
    private func stays(_ question: XCUIElement, _ what: String) {
        if !question.exists(within: 10) { return fail("no \(what)") }
        sleep(2)
        if !question.exists { fail("\(what) closed by itself") }
    }

    /// Closes the sheet as a user does: a swipe down from its title, Escape on the Mac.
    private func dismissSheet() {
        #if os(macOS)
        app.typeKey(.escape, modifierFlags: [])
        #else
        let bar = app.navigationBars.containing(.button, identifier: "downloads.dialog.cancel").firstMatch
        if !bar.exists { return fail("the sheet's bar") }
        let top = bar.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        top.press(forDuration: 0.05, thenDragTo: top.withOffset(CGVector(dx: 0, dy: 700)))
        #endif
    }

    /// The one rule's row names `title`.
    private func requireRule(_ title: String = SyncRuleTitleTests.playlist) {
        let rows = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'syncRules.row.' AND label BEGINSWITH %@", title))
        if !rows.firstMatch.exists(within: 20) {
            let shown = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'syncRules.row.'")).allElementsBoundByIndex.map(\.label)
            fail("Sync rules doesn't name the rule \(title): \(shown)")
        }
    }

}
#endif
