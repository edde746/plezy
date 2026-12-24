import XCTest

/// Back on a show's page or Home from its episode played into the credits, the next episode is offered: the page's Play
/// names it, Home's Continue Watching holds it. Each test signs in as an account of its own (`newAccount`).
final class ShowNextEpisodeTests: PlezyUITestCase {
    /// Pattern Report's Part 21 (1751 s, Part 22 after it) on the test server.
    private static let part21 = "37004f2a0f04984c4f8f8874f62fa2b8"
    private static let part22 = "f7f960f7ef6d8a66ecebe429d8b0c9d3"

    func testBackFromTheCreditsOffersTheNextEpisode() throws {
        try playCredits(["--dev-open-item", "Pattern_Report"])
        shot("playing in the credits")
        closePlayer()
        let play = require("detail.play", timeout: 20, "the show's Play button")
        shot("the player closed")
        let next = waitUntil(20) { (play.value as? String) == "S1 E22" }
        shot("back on the show")
        XCTAssertTrue(next, "Play names the next episode: \(play.value ?? "none")")
    }

    /// Back on Home from an episode played into the credits, Continue Watching offers the show's next episode.
    func testHomeAfterTheCreditsOffersTheNextEpisode() throws {
        try playCredits()
        shot("playing in the credits")
        closePlayer()
        require("home.screen", timeout: 20, "Home")
        shot("the player closed")
        // By its item: the Mac's tree has no caption for a card.
        let next = element("hub.continue_watching").descendants(matching: .any)
            .matching(NSPredicate(format: "identifier BEGINSWITH 'card.' AND identifier ENDSWITH %@", ":\(Self.part22)")).firstMatch
        let offered = next.exists(within: 20)
        shot("back on home")
        XCTAssertTrue(offered, "Continue Watching offers the show's next episode")
        #if !os(macOS)
        XCTAssertEqual(next.label, "Pattern Report", "the card names the show")
        XCTAssertTrue((next.value as? String ?? "").contains("S1 E22 · Part 22"), "the card names the episode: \(next.value ?? "none")")
        #endif
    }

    /// Plays Part 21 as a new account, launched with `arguments`, for some seconds of its credits: counted from its
    /// first frame, however long it took to open.
    private func playCredits(_ arguments: [String] = []) throws {
        try launchDev(arguments: ["--dev-server", newAccount().spec] + arguments + ["--dev-play", "jellyfin:\(Self.part21)"], playFrom: 1650)
        require("player.video", timeout: 90, "the episode's player")
        let shown = app.descendants(matching: .any).matching(NSPredicate(
            format: "identifier == 'player.state' AND (label CONTAINS %@ OR value CONTAINS %@)", "firstFrame=true", "firstFrame=true"
        )).firstMatch
        if !shown.exists(within: 60) { fail("the episode shows no frame") }
        sleep(8)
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
