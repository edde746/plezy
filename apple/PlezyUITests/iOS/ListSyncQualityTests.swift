import XCTest

/// A video playlist kept synced at a picked quality, against the server `PLEZY_SERVER` names (`--dev-server`'s
/// `<kind>=<user>:<password>@<url>`, an administrator; the default Jellyfin without it): a new account's playlist Road
/// Trip (Codec Remux, then Two Versions; its name ends in a run's own code, as the server lists other accounts'
/// playlists too) from Movies' Playlists tab, its menu's Download, All episodes, Keep synced, then the quality question
/// asked on the playlist's first video (Codec Remux, one version, so no version question): Original first, then the
/// caps that make it smaller, with no sizes (the playlist's videos differ). Picking 320p makes the sync rule. The
/// account and its playlist go as the test ends, by their Ids.
final class ListSyncQualityTests: PlezyUITestCase {
    private var account: PlaylistTestAccount?

    private static var server: String {
        let value = ProcessInfo.processInfo.environment["PLEZY_SERVER"] ?? ""
        return value.isEmpty ? "jellyfin=maestro:maestro@http://192.168.0.15:28096" : value
    }

    nonisolated override func tearDown() {
        MainActor.assumeIsolated {
            app.terminate()
            if let account {
                do { try account.remove() } catch { XCTFail("deleting the test account failed: \(error)") }
            }
            account = nil
        }
        super.tearDown()
    }

    func testKeepingAPlaylistSyncedAsksItsQuality() throws {
        executionTimeAllowance = 300
        let account = try PlaylistTestAccount.create(on: Self.server)
        self.account = account
        let name = "Road Trip \(UUID().uuidString.prefix(4))"
        _ = try account.makeVideoPlaylist(name, of: ["Codec Remux", "Two Versions"])

        launchDev(arguments: ["--dev-open", "libraries", "--dev-server", account.spec])
        let steps = LibrarySteps(test: self)
        require("libraries.screen", timeout: 60, "Libraries")
        steps.pickLibrary("Movies")
        steps.showLibraryTab("playlists")
        let card = steps.card(prefix: name)
        if !card.exists(within: 30) { return fail("Movies' Playlists tab lists no \(name)") }
        // The artwork comes over the network; nothing signals it.
        sleep(2)
        shot("playlists")

        card.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.4)).press(forDuration: 1.0)
        let download = require("menu.download_playlist", timeout: 10, "the playlist's Download")
        shotOfMenu("playlist menu")
        download.tap()
        answer(0, "All episodes", "the first question")
        answer(1, "Keep synced", "the second question")

        let original = require("downloads.dialog.option.0", timeout: 30, "the quality question")
        XCTAssertTrue(original.label.hasPrefix("Original"), "Original comes first: \(original.label)")
        let rows = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'downloads.dialog.option.'")).allElementsBoundByIndex
        let labels = rows.map(\.label)
        XCTAssertFalse(labels.contains { $0.contains("GB") || $0.contains("MB") }, "a playlist's qualities show no sizes: \(labels)")
        guard let low = rows.first(where: { $0.label.hasPrefix("320p") }) else { return fail("no 320p quality: \(labels)") }
        shot("quality")
        low.tap()

        let message = require("menu.message", timeout: 30, "the sync rule's message")
        XCTAssertTrue(message.label.localizedCaseInsensitiveContains("sync"), "the message tells of the sync rule: \(message.label)")
        shot("rule created")
    }

    /// Picks row `index` of the open download question, which says `label`.
    private func answer(_ index: Int, _ label: String, _ what: String) {
        let row = require("downloads.dialog.option.\(index)", timeout: 30, what)
        XCTAssertEqual(row.label, label, "\(what)'s row \(index)")
        row.tap()
    }
}
