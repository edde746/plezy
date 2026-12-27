import XCTest

/// A title's director opens their page, as a cast member does: the test Jellyfin's Credits Movie with its actor Rowan
/// Pike made its director by a proxy in front of the server (`ServerProxy.rewriteJSON`). On Apple TV the name is a stop
/// under the rails, which Select opens and Back comes back to; elsewhere a tap or a click on it opens the page.
final class DirectorTests: PlezyUITestCase {
    func testTheDirectorOpensTheirTitles() {
        guard let upstream = ServerProxy.upstream(of: Self.testServer), let proxy = ServerProxy(upstream: upstream) else {
            return fail("no proxy on the loopback in front of \(Self.testServer)")
        }
        addTeardownBlock { proxy.stop() }
        do {
            try proxy.rewriteJSON(#"("Name":"Rowan Pike","Id":"[0-9a-f]+",(?:"Role":"[^"]*",)?"Type":)"Actor""#, with: #"$1"Director""#)
        } catch {
            return fail("the proxy takes no rewrite: \(error)")
        }
        launchDev(arguments: ["--dev-server", proxy.server(for: Self.testServer), "--dev-open-item", "Credits_Movie"])
        require("detail.screen", timeout: 90, "Credits Movie's detail")
        #if os(tvOS)
        let name = "detail.facts.0"
        require(name, timeout: 60, "the director's name under the rails")
        if !focus(name) { return fail("the director's name takes no focus: focus is on \(focusedId)") }
        shot("director focused", settled: true)
        let window = app.windows.firstMatch.frame
        let lines = require("detail.facts", "the studio, directors and rating").staticTexts.allElementsBoundByIndex.map(\.frame)
        for line in lines {
            XCTAssertTrue(window.contains(line), "a line of the information, \(line), is outside the window \(window)")
        }
        pressAndSettle(.select)
        #else
        let director = require("detail.info.0", timeout: 60, "the director's name")
        for _ in 0..<6 where !director.isHittable {
            #if os(macOS)
            app.windows.firstMatch.scroll(byDeltaX: 0, deltaY: -400)
            #else
            app.swipeUp()
            #endif
            Thread.sleep(forTimeInterval: 2)
        }
        shot("director shown", settled: true)
        #if os(macOS)
        director.hover()
        shot("director hovered", settled: true)
        #endif
        press(director)
        #endif
        require("person.screen", "the director's page")
        XCTAssertEqual(element("person.name").label, "Rowan Pike", "the page is the director's")
        let title = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'card.'")).firstMatch
        if !title.exists(within: 30) { fail("the director's page lists no title") }
        shot("director page", settled: true)
        #if os(tvOS)
        pressAndSettle(.menu)
        require("detail.screen", timeout: 10, "Back from the director's page shows the movie's detail")
        if !waitUntil(10, { focused(name) }) { fail("Back puts focus on \(focusedId), not the director's name") }
        shot("back on director", settled: true)
        #endif
    }
}
