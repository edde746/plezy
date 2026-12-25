import XCTest

/// The TV detail of a show behind a slow server (`PLEZY_SLOW_SERVER`, a server whose every request is held a few
/// seconds): its information block shows first, unlit, then its action row shows, Play focused, as soon as the item and
/// the row's buttons are in, ahead of the episodes, which come in under it without moving it.
final class DetailTvLoadingTests: PlezyUITestCase {
    func testPlayShowsFocusedAheadOfTheEpisodesWhichComeInUnderIt() throws {
        let server = ProcessInfo.processInfo.environment["PLEZY_SLOW_SERVER"] ?? ""
        try XCTSkipIf(server.isEmpty, "needs PLEZY_SLOW_SERVER: a server behind a proxy that holds each request")
        launchDev(arguments: ["--dev-server", server, "--dev-open-item", "Maestro_Show"])
        let info = require("detail.info", timeout: 90, "the show's information block")
        let play = element("detail.play")
        // The block holds focus while the row loads (so Menu goes back), unlit: nothing on the page is lit before Play.
        if waitUntil(90, { info.hasFocus || play.exists }), !play.exists {
            shot("information in")
            let lit = blockFill(info)
            XCTAssertLessThan(lit, 1.1, "the information block is lit while Play loads (\(lit):1 against beside it)")
        }
        _ = require("detail.play", timeout: 90, "the show's Play")
        shot("play shown")
        XCTAssertFalse(element("detail.episodes").exists, "the episodes came in with Play: nothing showed ahead of them")
        XCTAssertTrue(waitUntil(10) { play.hasFocus }, "Play has no focus as it shows")
        let frame = play.frame
        _ = require("detail.episodes", timeout: 90, "the show's episodes")
        shot("episodes in")
        XCTAssertEqual(play.frame, frame, "Play moved as the episodes came in")
        XCTAssertTrue(play.hasFocus, "Play lost focus as the episodes came in")
    }

    /// A show whose seasons fail to load says so once, with one Retry, which loads them and their episodes.
    func testSeasonsThatFailSaySoOnce() throws {
        let spec = Self.testServer
        guard let upstream = ServerProxy.upstream(of: spec), let proxy = ServerProxy(upstream: upstream) else {
            return fail("no proxy on the loopback in front of \(spec)")
        }
        addTeardownBlock { proxy.stop() }
        for path in ["/Seasons", "/Episodes"] { proxy.respondNotFound(pathContaining: path) }
        // The show's children, asked for where it has no seasons: a limit the server refuses.
        proxy.rewriteQuery(path: "/Items", "Limit=500", to: "Limit=none")
        launchDev(arguments: ["--dev-server", proxy.server(for: spec), "--dev-open-item", "Maestro_Show"])
        let retries = app.descendants(matching: .button).matching(NSPredicate(format: "label == 'Retry'"))
        XCTAssertTrue(retries.firstMatch.exists(within: 60), "the seasons' Retry")
        // Gives a second message time to come.
        sleep(3)
        shot("seasons failed")
        XCTAssertEqual(retries.count, 1, "one Retry for the seasons that failed")
    }

    /// The contrast ratio (WCAG's) of a strip just inside the block's empty trailing edge against one just past it, at
    /// the same height (the backdrop darkens downwards), kept as `block fill contrast`: its focus fill, where it has
    /// one.
    private func blockFill(_ block: XCUIElement) -> Double {
        let frame = block.frame
        let inside = CGRect(x: frame.maxX - 30, y: frame.maxY - 60, width: 24, height: 50)
        let beside = inside.offsetBy(dx: 36, dy: 0)
        func mean(_ place: CGRect, _ what: String) -> Double {
            let values = luminances(in: place, what) ?? []
            return values.reduce(0, +) / Double(max(values.count, 1))
        }
        let fill = mean(inside, "the block's edge"), ground = mean(beside, "the strip beside the block")
        let ratio = (fill + 0.05) / (ground + 0.05)
        keep(ratio, ground: ground, "block fill")
        return ratio
    }
}
