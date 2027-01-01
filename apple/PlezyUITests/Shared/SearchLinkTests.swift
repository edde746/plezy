import XCTest

/// `plezy://search` links opened from outside the app over the test server.
final class SearchLinkTests: PlezyUITestCase {
    private static let link = "plezy://search?query="

    /// Each link shows its text in Search's field and what it finds, whatever the field held; one without text empties
    /// the field and puts the focus in it.
    func testLinksReplaceTheSearch() {
        launchDev(arguments: ["--dev-server", Self.testServer])
        continueAfterFailure = true
        let hub = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'hub.'")).firstMatch
        if !hub.exists(within: 60) { return fail("Home shows none of the server's hubs") }

        open(Self.link + "maestro+show")
        if !searchResult(titled: "Maestro Show").exists(within: 30) { return fail("the link finds no Maestro Show") }
        shot("link from Home", settled: true)
        XCTAssertEqual(fieldText, "maestro show")
        #if os(tvOS)
        XCTAssertTrue(waitUntil(5) { self.focusedId.hasPrefix("search.result.") }, "the focus is on \(focusedId), not the first result")
        #endif

        open(Self.link + "K%C3%B6che%20%26%20Am%C3%A9lie%20%2B%20100%25")
        require("search.empty", timeout: 30, "nothing found for a title no server has")
        shot("special characters", settled: true)
        XCTAssertEqual(fieldText, "Köche & Amélie + 100%")

        open(Self.link + "credits%20movie")
        if !searchResult(titled: "Credits Movie").exists(within: 30) { return fail("the third link finds no Credits Movie") }
        shot("link over a search", settled: true)
        XCTAssertEqual(fieldText, "credits movie")
        #if os(tvOS)
        XCTAssertTrue(waitUntil(5) { self.focusedId.hasPrefix("search.result.") }, "the focus is on \(focusedId), not the first result")
        #endif

        #if os(iOS)
        // iPhone's field put away: the link brings it back.
        let close = app.buttons["Close"]
        if close.exists { close.tap() }
        #endif
        open("plezy://search")
        require("search.prompt", timeout: 10, "an empty Search")
        XCTAssertTrue(waitUntil(5) { self.fieldText.isEmpty }, "the field holds \(fieldText)")
        XCTAssertTrue(waitUntil(5) { self.fieldHasFocus }, "the field has no focus")
        shot("link without text", settled: true)
    }

    /// A link without text from Home opens Search with the focus in its field.
    func testALinkWithoutTextFocusesTheField() {
        launchDev(arguments: ["--dev-server", Self.testServer])
        let hub = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'hub.'")).firstMatch
        if !hub.exists(within: 60) { return fail("Home shows none of the server's hubs") }
        open("plezy://search")
        require("search.prompt", timeout: 10, "an empty Search")
        XCTAssertTrue(waitUntil(5) { self.fieldHasFocus }, "the field has no focus")
        shot("link without text from Home", settled: true)
    }

    /// A link while a video plays closes the player and shows what it finds.
    func testALinkEndsTheVideo() {
        launchDev(arguments: ["--dev-server", Self.testServer, "--dev-play", "jellyfin:53a72229cd0ed5cfd0cb5f9a1b251a35"])
        require("player.video", timeout: 90, "the player")
        open(Self.link + "maestro+show")
        if !searchResult(titled: "Maestro Show").exists(within: 30) { return fail("the link finds no Maestro Show") }
        XCTAssertTrue(element("player.video").waitForNonExistence(timeout: 10), "the player stays")
        shot("link over the player", settled: true)
        XCTAssertEqual(fieldText, "maestro show")
    }

    private func open(_ link: String) {
        guard let url = URL(string: link) else { return fail("\(link) is no URL") }
        // The same link again within 2 s is one delivery.
        openFromOutside(url)
    }

    /// Search's field takes the keys: on Apple TV the focus is on its keyboard.
    private var fieldHasFocus: Bool {
        #if os(tvOS)
        app.keyboards.firstMatch.hasFocus
        #else
        // XCUITest's own attribute, which its API doesn't name.
        let focused = NSPredicate(format: "hasKeyboardFocus == 1")
        return app.searchFields.matching(focused).count + app.textFields.matching(focused).count > 0
        #endif
    }

    /// The text in Search's field, the system's on iPhone and Apple TV, elsewhere the header row's. With its keyboard
    /// focused, Apple TV's field adds how to change keyboards to its value.
    private var fieldText: String {
        let own = element("search.field")
        let field = own.exists ? own : app.searchFields.firstMatch
        let value = field.exists ? (field.value as? String) ?? "" : "no field"
        let text = value.components(separatedBy: ", Press ")[0]
        return text == field.placeholderValue ? "" : text
    }
}
