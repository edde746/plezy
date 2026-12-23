import XCTest

/// Watchlist presses while the trackers are slow to answer: `PLEZY_SLOW_TRACKERS` is the fake tracker server behind a
/// proxy that holds each request a few seconds (skipped without it), `PLEZY_DEV_SERVER` the test server. A catalog
/// card's long press opens its menu at once, View Details first; a movie detail's watchlist button takes a press before
/// its watchlists have loaded, shows it at once and applies it once they have. On every platform the open menu's
/// watchlist entry takes no pick until its watchlist has loaded, then reads right without opening the menu again.
final class WatchlistPressTests: PlezyUITestCase {
    private func launch(open: String) throws {
        guard let trackers = ProcessInfo.processInfo.environment["PLEZY_SLOW_TRACKERS"] else {
            throw XCTSkip("PLEZY_SLOW_TRACKERS names no slow tracker server")
        }
        let server = ProcessInfo.processInfo.environment["PLEZY_DEV_SERVER"] ?? ""
        launchDev(arguments: [
            "--dev-open", open, "--dev-server", server, "--dev-trackers", "\(trackers)/run/\(UUID().uuidString)",
            "--dev-trackers-connected",
        ])
    }

    /// Maestro Movie is on the fake Trakt's watchlist from the start.
    func testCatalogCardMenuCorrectsItsWatchlistEntryWhileOpen() throws {
        try launch(open: "explore")
        checkOpenMenuCorrectsItself()
    }

    #if os(iOS)
    /// The same in a shelf's View All, whose grid is a collection view with menus of its own.
    func testViewAllCardMenuCorrectsItsWatchlistEntryWhileOpen() throws {
        try launch(open: "explore")
        let viewAll = app.descendants(matching: .any)
            .matching(NSPredicate(format: "identifier BEGINSWITH 'hub.explore:' AND identifier ENDSWITH '.viewAll'")).firstMatch
        if !viewAll.exists(within: 120) { return fail("Explore shows no View All") }
        viewAll.tap()
        require("exploreRow.grid", "the shelf's View All")
        checkOpenMenuCorrectsItself(in: element("exploreRow.grid"))
    }
    #endif

    private func checkOpenMenuCorrectsItself(in container: XCUIElement? = nil) {
        let card = (container ?? app).descendants(matching: .any)
            .matching(NSPredicate(format: "identifier BEGINSWITH 'card.' AND label BEGINSWITH 'Maestro Movie'")).firstMatch
        if !card.exists(within: 120) { return fail("no Maestro Movie shows") }
        #if os(macOS)
        card.rightClick()
        #elseif os(iOS)
        card.press(forDuration: 1.0)
        #else
        if !waitUntil(10, { card.hasFocus }) { return fail("Maestro Movie's card has no focus") }
        XCUIRemote.shared.press(.select, forDuration: 1.2)
        #endif
        func entry(_ label: String) -> XCUIElement {
            app.descendants(matching: .any)
                .matching(NSPredicate(format: "identifier CONTAINS '.menu.' AND (label == %@ OR title == %@)", label, label)).firstMatch
        }
        let unknown = entry(T.watchlist)
        if !unknown.exists(within: 5) { return fail("the open menu has no Watchlist entry while its watchlist loads") }
        shot("loading")
        if unknown.isEnabled { fail("the Watchlist entry takes a pick while its watchlist loads") }
        let remove = entry(T.remove)
        let corrected = remove.exists(within: 60)
        shot("loaded")
        if !corrected { return fail("the open menu never offers Remove from Watchlist") }
        if !remove.isEnabled { fail("Remove from Watchlist takes no pick") }
    }

    #if os(iOS)
    func testCatalogCardMenuOpensAtOnce() throws {
        try launch(open: "explore")
        let card = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'card.'")).firstMatch
        if !card.exists(within: 120) { return fail("Explore shows no card") }
        card.press(forDuration: 1.0)
        let details = app.buttons[T.viewDetails]
        let opened = details.exists(within: 2)
        shot("card menu")
        if !opened { fail("the card's menu shows no View Details 2 s after the long press") }
    }

    func testDetailWatchlistPressCountsWhileTheWatchlistsLoad() throws {
        try launch(open: "search")
        let field = requireSearchField("the search field")
        field.tap()
        // The keyboard slides in: keys typed before it settles are lost.
        Thread.sleep(forTimeInterval: 1)
        field.typeText("Subtitled Movie")
        let result = app.descendants(matching: .any)
            .matching(NSPredicate(format: "identifier BEGINSWITH 'search.result.' AND label == 'Subtitled Movie'")).firstMatch
        if !result.exists(within: 30) { return fail("Search lists no Subtitled Movie") }
        // The results list again for the last keys typed: a tap on the first list's row goes nowhere.
        Thread.sleep(forTimeInterval: 2)
        result.tap()
        // A tap while the list settles can go nowhere: once more.
        if !element("detail.screen").exists(within: 10) { result.tap() }
        require("detail.screen", timeout: 30, "Subtitled Movie's detail")
        let button = require("detail.watchlist", timeout: 30, "the detail's watchlist button")
        shot("button as the page opens")
        if !button.isEnabled { return fail("the watchlist button is disabled while its watchlists load") }
        button.tap()
        // Several trackers are connected: the press asks which, at once or once the item's sources are known (the
        // button's spinner meanwhile).
        let busy = waitUntil(1) { (button.value as? String) == T.loading }
        shot("just pressed")
        let simkl = require("detail.watchlist.option.1", timeout: 60, "the watchlist's second source")
        if !busy && !simkl.exists { fail("the press shows nothing at once") }
        simkl.tap()
        shot("Simkl picked")
        if !waitUntil(60, { element("detail.watchlist").label.contains("Remove") }) {
            shot("never applied")
            return fail("the pick before the watchlists loaded never put the movie on a watchlist")
        }
        shot("applied")
    }
    #endif

    private enum T {
        static let watchlist = "Watchlist"
        static let remove = "Remove from Watchlist"
        static let viewDetails = "View Details"
        static let loading = "Loading…"
    }
}
