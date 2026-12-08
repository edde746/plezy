import XCTest

/// Back on a show's page or Home from its episode played into the credits, the next episode is offered: the page's Play
/// names it, Home's Continue Watching holds it.
final class ShowNextEpisodeTests: PlezyUITestCase {
    private static var server: String {
        let value = ProcessInfo.processInfo.environment["PLEZY_DEV_SERVER"] ?? ""
        guard value.isEmpty else { return value }
        #if os(macOS)
        return "jellyfin=maestro:maestro@http://127.0.0.1:28096"
        #else
        return "jellyfin=maestro:maestro@http://192.168.0.15:28096"
        #endif
    }

    /// Pattern Report's Part 21 (1751 s, Part 22 after it) on the test server.
    private static let part21 = "37004f2a0f04984c4f8f8874f62fa2b8"

    func testBackFromTheCreditsOffersTheNextEpisode() {
        launchDev(
            arguments: ["--dev-server", Self.server, "--dev-open-item", "Pattern_Report", "--dev-play", "jellyfin:\(Self.part21)"],
            playFrom: 1650
        )
        require("player.video", timeout: 90, "the episode playing in its credits")
        sleep(8)
        shot("playing in the credits")
        closePlayer()
        let play = require("detail.play", timeout: 20, "the show's Play button")
        shot("the player closed")
        let next = waitUntil(20) { (play.value as? String) == "S1 E22" }
        shot("back on the show")
        XCTAssertTrue(next, "Play names the next episode: \(play.value ?? "none")")
    }

    /// Back on Home from an episode played into the credits, Continue Watching offers the show's next episode.
    func testHomeAfterTheCreditsOffersTheNextEpisode() {
        launchDev(arguments: ["--dev-server", Self.server, "--dev-play", "jellyfin:\(Self.part21)"], playFrom: 1650)
        require("player.video", timeout: 90, "the episode playing in its credits")
        sleep(8)
        shot("playing in the credits")
        closePlayer()
        require("home.screen", timeout: 20, "Home")
        shot("the player closed")
        let next = waitUntil(20) { continueWatching().contains("Pattern Report: S1 E22 · Part 22") }
        shot("back on home")
        XCTAssertTrue(next, "Continue Watching offers the show's next episode: \(continueWatching())")
    }

    /// Continue Watching's cards, left to right: `<title>: <caption>`.
    private func continueWatching() -> [String] {
        let cards = element("hub.continue_watching").descendants(matching: .any)
            .matching(NSPredicate(format: "identifier BEGINSWITH 'card.' AND NOT identifier ENDSWITH '.menu'")).allElementsBoundByIndex
        var seen = Set<String>()
        return cards.filter { seen.insert($0.identifier).inserted }.sorted { $0.frame.minX < $1.frame.minX }.map { "\($0.label): \($0.value as? String ?? "")" }
    }

    private func closePlayer() {
        #if os(tvOS)
        XCUIRemote.shared.press(.menu)
        _ = element("player.video").waitForNonExistence(timeout: 2)
        if element("player.video").exists { XCUIRemote.shared.press(.menu) }
        #elseif os(macOS)
        app.typeKey(.escape, modifierFlags: [])
        Thread.sleep(forTimeInterval: 1)
        if element("player.video").exists { app.typeKey(.escape, modifierFlags: []) }
        #else
        let close = element("player.back")
        if !close.exists { app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap() }
        if close.exists(within: 5) { close.tap() }
        #endif
        if !element("player.video").waitForNonExistence(timeout: 15) { fail("the player is still there after Back") }
    }
}
