import XCTest

/// Deleting episodes on Apple TV's show page: the page stays, and focus goes to the episode taking the deleted one's
/// place, else the row's last, else Play once the row is empty. A refused deletion brings the episode back with focus
/// still on the page. The test's proxy answers the deletions itself, passing none on to the server.
final class DetailTvDeletionTests: PlezyUITestCase {
    private static var server: String {
        let value = ProcessInfo.processInfo.environment["PLEZY_DEV_SERVER"] ?? ""
        return value.isEmpty ? "jellyfin=maestro:maestro@http://192.168.0.15:28096" : value
    }

    func testFocusStaysInTheRowThenOnPlayAsEpisodesAreDeleted() throws {
        let proxy = try proxiedShow()
        proxy.respondNoContent(method: "DELETE", pathContaining: "/Items/")
        var left = episodes()
        XCTAssertGreaterThan(left.count, 1, "the season lists no two episodes")
        // From the row's first episode: each deletion leaves focus on the next one.
        while focusedId != left[0] {
            let before = focusedId
            press(.left)
            if focusedId == before { fail("Left never reaches the row's first episode from \(before)") }
        }
        while !left.isEmpty {
            // The last two go from the row's end: the one before takes focus.
            if left.count == 2 { press(.right) }
            let gone = focusedId
            let index = try XCTUnwrap(left.firstIndex(of: gone), "focus is on \(gone), not an episode")
            left.remove(at: index)
            let next = left.isEmpty ? "detail.play" : left[min(index, left.count - 1)]
            deleteFocusedEpisode()
            if !waitUntil(20, { self.episodes() == left }) { fail("the row still lists \(gone)") }
            if !waitUntil(10, { self.focusedId == next }) { fail("focus is on \(focusedId), not \(next), after a deletion") }
            // Over the proxy's answer: focus stays there.
            Thread.sleep(forTimeInterval: 2)
            XCTAssertEqual(focusedId, next, "focus left again after a deletion")
            shot("\(left.count) episodes left")
        }
        XCTAssertTrue(element("detail.screen").exists, "the show's page left")
    }

    func testARefusedDeletionKeepsFocusOnThePage() throws {
        let proxy = try proxiedShow()
        proxy.respondNotFound(method: "DELETE", pathContaining: "/Items/")
        let all = episodes()
        deleteFocusedEpisode()
        if !waitUntil(20, { proxy.log.contains("DELETE /Items/") }) { fail("confirming sends no deletion") }
        if !waitUntil(20, { self.episodes() == all }) { fail("the refused episode doesn't come back") }
        if !waitUntil(10, { all.contains(self.focusedId) }) { fail("focus is on \(focusedId), not an episode") }
        shot("refused")
    }

    /// Maestro Show's page through a proxy, focus on an episode.
    private func proxiedShow() throws -> ServerProxy {
        let upstream = try XCTUnwrap(ServerProxy.upstream(of: Self.testServer))
        let proxy = try XCTUnwrap(ServerProxy(upstream: upstream), "no proxy on the loopback in front of \(Self.testServer)")
        addTeardownBlock { proxy.stop() }
        launchDev(arguments: ["--dev-server", proxy.server(for: Self.testServer), "--dev-open-item", "Maestro_Show"])
        require("detail.play", timeout: 90, "the show's Play")
        if !waitUntil(40, { !self.episodes().isEmpty }) { fail("the show lists no episode") }
        if !waitUntil(10, { self.focusedId == "detail.play" }) { fail("Play has no focus as the page shows") }
        for _ in 0..<4 where !focusedId.hasPrefix("detail.episode.") { press(.down) }
        XCTAssertTrue(focusedId.hasPrefix("detail.episode."), "Down never reaches the episodes")
        return proxy
    }

    /// The focused episode's menu, its Delete and the question's Delete.
    private func deleteFocusedEpisode() {
        XCUIRemote.shared.press(.select, forDuration: 1.5)
        XCTAssertTrue(LibrarySteps(test: self).prefixed("menu.").exists(within: 20), "the episode's menu")
        // The system's menu: its focused entry has no identifier of its own, so by its place. From tvOS 27 an entry past
        // the menu's foot isn't there until focus nears it.
        let entry = element("menu.delete_media")
        for _ in 0..<16 where !(entry.exists && focusIsOn(entry)) { press(.down) }
        XCTAssertTrue(focusIsOn(entry), "Down never reaches Delete")
        press(.select)
        let ok = require("menu.confirm.ok", "Delete's confirmation")
        if !waitUntil(20, { ok.isEnabled }) { fail("Delete stays disabled once the server's checks are in") }
        // The alert's focused button, as the menu's entry, tells itself by its label alone.
        let label = ok.label
        for direction in [XCUIRemote.Button.left, .right, .right, .down, .up] where focusedElement.label != label { press(direction) }
        XCTAssertEqual(focusedElement.label, label, "focus never reaches the question's Delete")
        press(.select)
        if !ok.waitForNonExistence(timeout: 20) { fail("the confirmation stays up") }
    }

    /// The identifiers of the episode cards, in the row's order (tvOS 27 lists the focused one first).
    private func episodes() -> [String] {
        app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'detail.episode.'"))
            .allElementsBoundByIndex.compactMap { try? $0.snapshot() }.sorted { $0.frame.minX < $1.frame.minX }
            .map(\.identifier).reduce(into: []) { if !$0.contains($1) { $0.append($1) } }
    }

    private func focusIsOn(_ target: XCUIElement) -> Bool {
        guard let focused = try? focusedElement.snapshot(), let frame = try? target.snapshot().frame else { return false }
        return focused.frame.intersects(frame.insetBy(dx: 0, dy: frame.height / 3))
    }

    private func press(_ button: XCUIRemote.Button) {
        XCUIRemote.shared.press(button)
        // Paces the presses: the focus engine drops presses that come too close together.
        usleep(700_000)
    }
}
