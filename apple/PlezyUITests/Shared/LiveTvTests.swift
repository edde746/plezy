import XCTest

/// Live TV against the Jellyfin test server (`--dev-server`, its three M3U/XMLTV channels): the guide, a focused
/// program (Apple TV: the remote's presses), the program details sheet, the Recordings tab and its rules, the reorder
/// favourites sheet and a show's schedule, each kept as a screenshot; what a test adds there (favourites, a recording
/// rule) its teardown takes away through the server's API.
final class LiveTvTests: PlezyUITestCase {
    /// Starts a dev session signed in to the test server on Live TV and waits for its guide.
    private func openGuide(_ extra: [String] = []) {
        launchDev(arguments: ["--dev-server", Self.testServer, "--dev-open", "live_tv"] + extra)
        require("livetv.screen", timeout: 90, "the Live TV screen")
        // The guide's channels, then the first channel's blocks.
        require("livetv.guide.channel.0", timeout: 60, "the guide's channels")
        let programs = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'livetv.guide.program.0.'"))
        if !programs.firstMatch.exists(within: 30) { fail("the guide's programs") }
        // The logos come over the network.
        Thread.sleep(forTimeInterval: 3)
    }

    /// The guide shows its spinner alone until its programs are in (the test's proxy holds them), then its grid.
    func testGuideShowsASpinnerUntilItsPrograms() {
        guard let upstream = ServerProxy.upstream(of: Self.testServer), let proxy = ServerProxy(upstream: upstream) else {
            return fail("no proxy on the loopback in front of \(Self.testServer)")
        }
        addTeardownBlock {
            let log = XCTAttachment(string: proxy.log)
            log.name = "proxy requests"
            log.lifetime = .keepAlways
            self.add(log)
            proxy.stop()
        }
        proxy.hold(path: "/LiveTv/Programs")
        launchDev(arguments: ["--dev-server", proxy.server(for: Self.testServer), "--dev-open", "live_tv"])
        if proxy.heldPath(within: 90) == nil { fail("the guide asked for no programs") }
        _ = element("livetv.guide.loading").exists(within: 10)
        shot("livetv loading")
        require("livetv.guide.loading", "the guide's spinner while its programs load")
        XCTAssertFalse(element("livetv.guide.channel.0").exists, "no guide beside the spinner")
        proxy.release()
        require("livetv.guide.channel.0", timeout: 60, "the guide's channels once the programs are in")
        XCTAssertFalse(element("livetv.guide.loading").exists, "the spinner gone with the guide shown")
        #if os(tvOS)
        // Focus lands on the first channel once the programs are in.
        let first = element("livetv.guide.channel.0")
        if !waitUntil(10, { hasFocus(first) }) { fail("the first channel takes no focus once the programs are in") }
        #endif
        // The logos come over the network.
        Thread.sleep(forTimeInterval: 3)
        shot("livetv loaded")
    }

    func testGuideDetailsAndRecordings() {
        openGuide()
        shot("livetv guide")

        #if os(tvOS)
        // The guide takes focus on the first channel once its channels load; Right moves to an airing.
        focus(element("livetv.guide.channel.0"), pressing: .left, limit: 2, "the first channel")
        XCUIRemote.shared.press(.right)
        // Focus on an airing whose block isn't known ahead: the focus animation settles before the shot.
        Thread.sleep(forTimeInterval: 1.5)
        shot("livetv guide focused program")
        // A hold of Select opens the details.
        XCUIRemote.shared.press(.select, forDuration: 1.2)
        require("livetv.details", timeout: 10, "the program details")
        // The sheet's presentation animation.
        Thread.sleep(forTimeInterval: 1)
        shot("livetv program details")
        XCUIRemote.shared.press(.menu)
        XCTAssertTrue(element("livetv.details").waitForNonExistence(timeout: 10), "the details close")

        // The first channel's menu (Select held): View details opens what it airs now, and Back from them gives focus
        // back to the channel, not to the header.
        let channel = element("livetv.guide.channel.0")
        focus(channel, pressing: .left, limit: 3, "the first channel, back from the details")
        XCUIRemote.shared.press(.select, forDuration: 1.5)
        _ = waitUntil(5) { self.element("livetv.guide.details").exists || self.app.buttons["View Details"].exists }
        focus(entry("livetv.guide.details", "View Details"), pressing: .down, "the channel menu's View Details")
        shot("livetv channel menu details focused")
        XCUIRemote.shared.press(.select)
        require("livetv.details", timeout: 10, "the details of what the channel airs")
        // The sheet's presentation animation.
        Thread.sleep(forTimeInterval: 1)
        shot("livetv channel menu details")
        XCUIRemote.shared.press(.menu)
        XCTAssertTrue(element("livetv.details").waitForNonExistence(timeout: 10), "the channel's details close")
        _ = waitUntil(5) { hasFocus(channel) }
        shot("livetv channel menu details closed")
        if !waitUntil(5, { hasFocus(channel) }) { fail("Back from the channel menu's details focuses no channel") }
        #else
        // The first block of the first channel in view (the guide opens at the start of a half hour), clear of
        // the channel column pinned over the blocks that scrolled under it: a tap there tunes the channel.
        let channelEnd = element("livetv.guide.channel.0").frame.maxX
        guard let program = (0..<16).lazy.map({ self.element("livetv.guide.program.0.\($0)") })
            .first(where: { $0.exists && $0.frame.minX >= channelEnd - 1 && $0.isHittable }) else {
            return fail("a program in view")
        }
        activate(program)
        let details = require("livetv.details", timeout: 10, "the program details")
        // The sheet's presentation animation.
        Thread.sleep(forTimeInterval: 1)
        shot("livetv program details")
        XCTAssertTrue(element("livetv.details.title").exists, "the details' title")
        closeSheet("livetv.details.close")
        XCTAssertTrue(details.waitForNonExistence(timeout: 5), "the details close")
        #endif

        let recordings = require("livetv.tab.recordings", timeout: 5, "the Recordings tab")
        #if os(tvOS)
        // Up to the row on the collapsed sidebar label's line, along it to Recordings.
        focusHeader(recordings, "the Recordings chip")
        shot("livetv tab chips focused")
        #endif
        activate(recordings)
        _ = waitUntil(5) { recordings.isSelected || (recordings.value as? NSNumber)?.intValue == 1 }
        // Recordings holds its recordings and rules, or says there are none.
        let lists = element("livetv.recordings")
        let empty = element("livetv.recordings.empty")
        if !waitUntil(10, { lists.exists || empty.exists }) { fail("Recordings shows neither its lists nor that they are empty") }
        shot("livetv recordings")
        // Recordings is the tab picked, and the header keeps both tabs and the actions every tab has.
        XCTAssertTrue(recordings.isSelected || (recordings.value as? NSNumber)?.intValue == 1, "Recordings shows as picked")
        for id in ["livetv.tab.guide", "livetv.tab.recordings", "livetv.action.search", "livetv.action.refresh"] {
            XCTAssertTrue(element(id).exists, "\(id) stays in the header on Recordings")
        }
        #if os(macOS)
        // With something scheduled, its rows start where the header's tabs do, not in a column of their own.
        let firstRow = element("livetv.recordings.grab.0")
        if firstRow.exists {
            XCTAssertEqual(firstRow.frame.minX, element("livetv.tabs").frame.minX, accuracy: 2, "the first scheduled row starts under the tabs")
        } else {
            print("nothing scheduled: the rows' alignment under the tabs isn't checked")
        }
        #endif
    }

    /// Apple TV: the day pill names what is in view. It opens on "Now"; walking the airings hours on scrolls now out of
    /// view, and the pill names the day and time the view starts at.
    func testDayPillFollowsTheView() throws {
        #if os(tvOS)
        openGuide()
        let day = element("livetv.guide.day")
        focus(element("livetv.guide.channel.0"), pressing: .left, limit: 2, "the first channel")
        shot("livetv guide pill now")
        XCTAssertEqual(day.label, "Now", "the live window opens showing now")
        for _ in 0..<12 {
            XCUIRemote.shared.press(.right)
            Thread.sleep(forTimeInterval: 0.4)
        }
        // The scroll to the last block settles.
        Thread.sleep(forTimeInterval: 1.5)
        shot("livetv guide pill scrolled")
        if !waitUntil(5, { day.label != "Now" }) { fail("the day pill still says Now with now out of view: \(day.label)") }
        #else
        throw XCTSkip("the remote walks the airings on Apple TV alone")
        #endif
    }

    /// The first channel tuned into the player, on the Mac the next channel zapped to with Shift+N, then back out to the
    /// guide.
    func testTuneAndZap() {
        openGuide()
        let channel = element("livetv.guide.channel.0")
        #if os(tvOS)
        // Focus starts on the first channel's cell.
        focus(channel, pressing: .left, limit: 2, "the first channel")
        #endif
        activate(channel)
        // The video's label names what plays: the channel.
        let video = require("player.video", timeout: 30, "the player")
        let tuned = video.label
        XCTAssertFalse(tuned.isEmpty, "the channel's name on the video")
        // The video's first frames: nothing signals them.
        Thread.sleep(forTimeInterval: 5)
        shot("livetv playing")

        // The next channel: Shift+N (next episode, the next channel live) on the Mac. The controls' Next does the same
        // on every device (Apple TV's walk: PlayerBrokenTests).
        #if os(macOS)
        app.typeKey("n", modifierFlags: [.shift])
        let zapped = NSPredicate(format: "label != %@", tuned)
        XCTAssertEqual(XCTWaiter.wait(for: [expectation(for: zapped, evaluatedWith: video)], timeout: 30), .completed, "the next channel plays")
        Thread.sleep(forTimeInterval: 5)
        shot("livetv zapped")
        #endif

        closePlayer()
        require("livetv.guide.channel.0", timeout: 15, "the guide again")
        shot("livetv back from player")
    }

    /// A channel that already has history asks where to join before its stream opens: from the programme's start, which
    /// has focus on Apple TV and takes Return on the Mac, or live, which Back means too.
    func testAChannelWithHistoryAsksWhereToJoin() {
        openGuide(["--dev-live-history", "10"])
        let channel = element("livetv.guide.channel.0")
        #if os(tvOS)
        focus(channel, pressing: .left, limit: 2, "the first channel")
        #endif
        activate(channel)
        let fromStart = require("player.choice.0", timeout: 30, "the question")
        let live = require("player.choice.1", "the question's second answer")
        // The card's fade in.
        Thread.sleep(forTimeInterval: 1)
        shot("live question")
        #if os(tvOS)
        if !waitUntil(5, { hasFocus(fromStart) }) { fail("the question's first answer takes no focus") }
        XCUIRemote.shared.press(.down)
        if !waitUntil(5, { hasFocus(live) }) { fail("Down doesn't reach the second answer") }
        shot("live question second answer")
        XCUIRemote.shared.press(.menu)
        #elseif os(macOS)
        app.typeKey(.return, modifierFlags: [])
        #else
        live.tap()
        #endif
        XCTAssertTrue(fromStart.waitForNonExistence(timeout: 10), "the question goes with its answer")
        require("player.video", timeout: 30, "the player plays on")
        // The video's first frames: nothing signals them.
        Thread.sleep(forTimeInterval: 5)
        shot("live question answered")
        closePlayer()
    }

    /// The day picker (the system's menu, whose days are submenus of their time slots), a channel made a favourite (and
    /// back) through its context menu, the guide search and, on Apple TV, Back out of the guide: up to Live TV's own tab
    /// in the tab bar.
    func testMenuFavoriteSearchAndTabBar() {
        openGuide()
        let channel = element("livetv.guide.channel.0")
        let day = element("livetv.guide.day")

        // The day picker, closed with "Now"; on Apple TV first Tomorrow's Morning from its submenu.
        #if os(tvOS)
        focusHeader(day, "the day chip")
        #endif
        activate(day)
        let now = require("livetv.guide.menu.0", timeout: 10, "the day picker")
        // The menu's opening animation.
        Thread.sleep(forTimeInterval: 1)
        shot("livetv day picker")
        #if os(tvOS)
        let tomorrow = element("livetv.guide.menu.2")
        focus(tomorrow, pressing: .down, limit: 4, "Tomorrow")
        activate(tomorrow)
        let morning = require("livetv.guide.menu.2.2", timeout: 10, "Tomorrow's time slots")
        // The submenu's opening animation.
        Thread.sleep(forTimeInterval: 1)
        shot("livetv day slots")
        focus(morning, pressing: .down, limit: 4, "Morning")
        activate(morning)
        XCTAssertTrue(morning.waitForNonExistence(timeout: 5), "the slots close")
        let tomorrowShown = NSPredicate(format: "label BEGINSWITH 'Tomorrow'")
        if XCTWaiter.wait(for: [expectation(for: tomorrowShown, evaluatedWith: day)], timeout: 10) != .completed {
            fail("the guide shows no Tomorrow: \(day.label)")
        }
        focus(day, pressing: .up, limit: 2, "the day chip, back from its menu")
        activate(day)
        require("livetv.guide.menu.0", timeout: 10, "the day picker again")
        focus(now, pressing: .up, limit: 3, "Now")
        #endif
        activate(now)
        XCTAssertTrue(now.waitForNonExistence(timeout: 5), "the day picker closes")
        _ = waitUntil(5) { channel.isHittable }

        // The first channel's context menu adds it to the favourites: its star shows. Again takes it off.
        let favorites = "Favorites"
        #if os(tvOS)
        // Focus is back on the day chip: down to the grid, left to the first channel.
        XCUIRemote.shared.press(.down)
        _ = waitUntil(5) { !hasFocus(day) }
        focus(channel, pressing: .left, limit: 4, "the first channel")
        #endif
        toggleFavorite(channel)
        let starred = NSPredicate(format: "value == %@", favorites)
        if XCTWaiter.wait(for: [expectation(for: starred, evaluatedWith: channel)], timeout: 10) != .completed {
            fail("the first channel's star")
        }
        shot("livetv favorite channel")
        toggleFavorite(channel)
        let plain = NSPredicate(format: "value != %@", favorites)
        XCTAssertEqual(XCTWaiter.wait(for: [expectation(for: plain, evaluatedWith: channel)], timeout: 10), .completed, "the star goes")

        #if os(tvOS)
        // Back from the guide: Live TV is a destination of its own, Menu goes up to its tab, the screen staying.
        let tab = element("nav.live_tv")
        for _ in 0..<3 where !hasFocus(tab) {
            XCUIRemote.shared.press(.menu)
            _ = waitUntil(1.5) { hasFocus(tab) }
        }
        shot("livetv back to tab bar")
        XCTAssertTrue(element("livetv.screen").exists, "Live TV stays under its tab")
        XCTAssertTrue(hasFocus(tab), "Live TV's tab has focus")
        #else
        // The search: "tone" finds the channels and the airings.
        activate(element("livetv.action.search"))
        require("livetv.search", timeout: 10, "the search sheet")
        let field = app.searchFields.firstMatch
        if !field.exists(within: 10) { fail("the search field") }
        activate(field)
        // The field can take a stray key while the keyboard comes up (a run left "Ftone"): typed again until it holds
        // just the query.
        for _ in 0..<3 {
            field.typeText("tone")
            if (field.value as? String) == "tone" { break }
            let clear = field.buttons.firstMatch
            if clear.exists { clear.tap() }
        }
        XCTAssertEqual(field.value as? String, "tone", "the search field holds the query")
        let result = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'livetv.search.program.'")).firstMatch
        if !result.exists(within: 15) { fail("a program found") }
        // More results fill in after the first: the list settles before the shot.
        Thread.sleep(forTimeInterval: 1)
        shot("livetv search tone")
        #endif
    }

    /// Two channels made favourites, the favourites filter on, Reorder favorites: the first moved below the second
    /// (the remote picks it up and moves it on Apple TV, the list's reorder control or a drag elsewhere); the guide and
    /// the reopened sheet keep the new order; both removed in the sheet, which closes with the last, then all channels
    /// shown again.
    func testReorderFavorites() throws {
        let api = try JellyfinApi(server: Self.testServer)
        let favoritesBefore = try api.favoriteChannels()
        addTeardownBlock {
            XCTAssertNoThrow(try api.favoriteChannels().subtracting(favoritesBefore).forEach { try api.setFavorite($0, false) }, "the favourites taken off")
        }
        openGuide()
        let first = element("livetv.guide.channel.0")
        let second = element("livetv.guide.channel.1")
        let names = (first.label, second.label)
        XCTAssertNotEqual(names.0, names.1, "two channels")

        // Each channel's context menu makes it a favourite.
        let starred = NSPredicate(format: "value == %@", "Favorites")
        for (index, channel) in [first, second].enumerated() {
            #if os(tvOS)
            focus(channel, pressing: index == 0 ? .left : .down, limit: 3, "channel \(index)")
            #endif
            toggleFavorite(channel)
            if XCTWaiter.wait(for: [expectation(for: starred, evaluatedWith: channel)], timeout: 10) != .completed {
                fail("channel \(index) made a favourite")
            }
        }

        // The favourites filter on: Reorder favorites shows beside its star.
        let filter = element("livetv.action.favorites")
        _ = waitUntil(5) { filter.isHittable }
        focusHeader(filter, "the favourites filter")
        activate(filter)
        let reorder = require("livetv.action.reorder", timeout: 10, "Reorder favorites with the filter on")
        _ = waitUntil(5) { !self.element("livetv.guide.channel.2").exists && self.element("livetv.guide.channel.0").label == names.0 }
        shot("livetv favorites filter")
        XCTAssertEqual(element("livetv.guide.channel.0").label, names.0, "the first favourite first")
        XCTAssertFalse(element("livetv.guide.channel.2").exists, "only the favourites in the guide")

        openReorder(reorder)
        let row0 = require("livetv.reorder.row.0", timeout: 10, "the first favourite's row")
        let row1 = require("livetv.reorder.row.1", timeout: 5, "the second favourite's row")
        if !(shows(row0, names.0) && shows(row1, names.1)) { fail("the favourites in their order: \(row0.debugDescription)") }
        shot("livetv reorder favorites")
        #if os(tvOS)
        // Select picks the first row up, Down moves it, Select puts it down.
        focus(row0, pressing: .up, "the first row")
        XCUIRemote.shared.press(.select)
        // The row's pick-up animation: nothing signals it.
        Thread.sleep(forTimeInterval: 1)
        shot("livetv reorder picked up")
        XCUIRemote.shared.press(.down)
        // A gap between the presses so the focus engine takes both.
        Thread.sleep(forTimeInterval: 1)
        XCUIRemote.shared.press(.select)
        #elseif os(macOS)
        // The row dragged, slowly, held over the lower half of the second row until it moves.
        row0.coordinate(withNormalizedOffset: CGVector(dx: 0.3, dy: 0.5))
            .click(forDuration: 0.6, thenDragTo: row1.coordinate(withNormalizedOffset: CGVector(dx: 0.3, dy: 0.9)), withVelocity: .slow, thenHoldForDuration: 1)
        #else
        // By the list's reorder control at the row's trailing end, held over the lower half of the second row.
        let cell0 = app.cells.containing(.any, identifier: "livetv.reorder.row.0").firstMatch
        let cell1 = app.cells.containing(.any, identifier: "livetv.reorder.row.1").firstMatch
        cell0.coordinate(withNormalizedOffset: CGVector(dx: 0.96, dy: 0.5))
            .press(forDuration: 0.6, thenDragTo: cell1.coordinate(withNormalizedOffset: CGVector(dx: 0.96, dy: 0.9)), withVelocity: .slow, thenHoldForDuration: 1)
        #endif
        _ = waitUntil(10) { shows(element("livetv.reorder.row.0"), names.1) }
        if !shows(element("livetv.reorder.row.0"), names.1) { fail("the second favourite moved first") }
        XCTAssertTrue(shows(element("livetv.reorder.row.1"), names.0), "the first favourite second")
        // The rows' move animation.
        Thread.sleep(forTimeInterval: 1)
        shot("livetv reorder moved")

        // Closed, the guide lists the favourites in the new order; reopened, so does the sheet.
        closeSheet("livetv.reorder.close")
        XCTAssertTrue(element("livetv.reorder").waitForNonExistence(timeout: 10), "the reorder sheet closes")
        let guideFirst = NSPredicate(format: "label == %@", names.1)
        XCTAssertEqual(XCTWaiter.wait(for: [expectation(for: guideFirst, evaluatedWith: element("livetv.guide.channel.0"))], timeout: 10), .completed, "the guide in the new order")
        shot("livetv guide reordered")
        openReorder(reorder)
        XCTAssertTrue(shows(require("livetv.reorder.row.0", timeout: 10, "the reopened sheet"), names.1), "the new order kept")
        shot("livetv reorder reopened")

        // Remove takes a favourite off (on Apple TV the row's context menu, Select held); the last one removed closes
        // the sheet.
        removeFavorite(0)
        XCTAssertTrue(element("livetv.reorder.row.1").waitForNonExistence(timeout: 10), "one favourite left")
        XCTAssertTrue(shows(element("livetv.reorder.row.0"), names.0), "the other favourite left")
        shot("livetv reorder removed one")
        removeFavorite(0)
        XCTAssertTrue(element("livetv.reorder").waitForNonExistence(timeout: 10), "the sheet closes with the last favourite")
        let showAll = require("livetv.favorites.showAll", timeout: 10, "no favourites left")
        shot("livetv no favorites")
        XCTAssertTrue(try api.favoriteChannels().subtracting(favoritesBefore).isEmpty, "the server's favourites removed")
        #if os(tvOS)
        focus(showAll, pressing: .down, "Show all channels")
        #endif
        activate(showAll)
        require("livetv.guide.channel.2", timeout: 10, "every channel again")
    }

    /// A series rule recorded from a show's schedule (Record show → Record series, at its time of day only), then in the
    /// Recordings tab: Edit changes a setting and saves ("Recording rule updated", the server's rule changed), Delete
    /// asks and removes it ("Recording rule deleted", gone from the server). The show is one not on now, so that the
    /// rule starts no recording, and one no rule records yet, so that Recordings lists its rule alone under its title.
    func testEditRule() throws {
        let api = try JellyfinApi(server: Self.testServer)
        let show = try api.claimSeriesToRecord()
        let rulesBefore = try api.seriesTimers().map(\.id)
        let added: @Sendable () throws -> [JellyfinApi.SeriesTimer] = {
            try api.seriesTimers().filter { !rulesBefore.contains($0.id) && $0.name == show }
        }
        addTeardownBlock {
            XCTAssertNoThrow(try added().forEach { try api.deleteSeriesTimer($0.id) }, "the rule deleted")
            // One left keeps its claim, by which a later run deletes it.
            if try added().isEmpty { try api.releaseSeries(show) } else { XCTFail("a rule is left on the server") }
        }
        launchDev(arguments: ["--dev-server", Self.testServer, "--dev-open", "live_tv", "--dev-open-show-schedule", show])
        let record = require("livetv.schedule.record", timeout: 90, "Record show in the schedule of \(show)")
        // The airings come in and take focus.
        require("livetv.schedule.row.0", timeout: 30, "the schedule's airings")
        // Their focus lands with no signal across platforms; Record show is reached after it.
        Thread.sleep(forTimeInterval: 2.5)
        #if os(tvOS)
        focus(record, pressing: .up, "Record show")
        #endif
        activate(record)
        require("livetv.record.save", timeout: 15, "the Record Options sheet")
        let series = require("livetv.record.entry.1", timeout: 10, "the Record series entry")
        #if os(tvOS)
        focus(series, pressing: .down, "Record series")
        #endif
        activate(series)
        _ = waitUntil(5) {
            self.element("livetv.record.setting.RecordNewOnly").exists || self.element("livetv.record.setting.RecordAnyTime").exists
        }
        // At its time of day only: a handful of scheduled airings above the rule in Recordings, not one per airing.
        let anyTime = element("livetv.record.setting.RecordAnyTime")
        #if os(tvOS)
        // Down through the settings, which scroll it into view.
        focus(anyTime, pressing: .down, limit: 15, "Record at any time")
        #else
        // Further down the settings, scrolled into view a few rows at a time, so that on a short screen (the iPhone
        // Duo's cover, whose sheet opens at half height and lists none of the rows below yet) the row isn't passed.
        // Dragged at the form's left edge, clear of its switches and fields.
        for _ in 0..<8 where !(anyTime.exists && anyTime.isHittable) {
            #if os(macOS)
            let newOnlyRow = element("livetv.record.setting.RecordNewOnly")
            guard newOnlyRow.exists else { break }
            newOnlyRow.scroll(byDeltaX: 0, deltaY: -300)
            #else
            let visible = element("livetv.record").frame.intersection(app.windows.firstMatch.frame)
            let start = app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: visible.minX + 30, dy: visible.maxY - 40))
            start.press(forDuration: 0.05, thenDragTo: start.withOffset(CGVector(dx: 0, dy: -min(150, visible.height / 2))))
            #endif
            _ = waitUntil(0.5) { anyTime.exists && anyTime.isHittable }
        }
        if !anyTime.exists { fail("the rule's Record at any time") }
        #endif
        activate(anyTime)
        // The switch's animation.
        Thread.sleep(forTimeInterval: 1)
        shot("livetv record series")
        saveRecordOptions()
        _ = waitUntil(20, every: 1) { (try? added().first) != nil }
        guard let rule = try added().first else { return fail("no series rule on the server") }
        XCTAssertEqual(rule.name, show, "the rule records the show")

        // Back to Live TV, its Recordings tab: the rule.
        goBack()
        let tab = require("livetv.tab.recordings", timeout: 15, "the Live TV screen under the schedule")
        #if os(tvOS)
        focusHeader(tab, "the Recordings chip")
        #endif
        activate(tab)
        // The show's rule (the server may hold others), once the reload the tab starts as it's selected brings it.
        guard let ruleRow = recordingRule(show) else { return fail("the rule of \(show) in Recordings") }
        // The list's scroll to the row settles before the shot.
        Thread.sleep(forTimeInterval: 1)
        shot("livetv recordings rule")

        // Edit: Record new only flipped and saved.
        openRuleMenu(ruleRow)
        let edit = entry("livetv.recordings.ruleMenu.0", "Edit")
        shot("livetv rule menu")
        #if os(tvOS)
        if !edit.hasFocus { focus(edit, pressing: .up, limit: 3, "the rule's Edit") }
        #endif
        activate(edit)
        require("livetv.record.save", timeout: 15, "the Edit rule sheet")
        let newOnly = require("livetv.record.setting.RecordNewOnly", timeout: 10, "the rule's Record new only")
        #if os(tvOS)
        focus(newOnly, pressing: .down, "Record new only")
        #endif
        activate(newOnly)
        // The switch's animation.
        Thread.sleep(forTimeInterval: 1)
        shot("livetv edit rule")
        saveRecordOptions()
        waitForMessage("Recording rule updated")
        shot("livetv rule updated")
        let edited = try api.seriesTimers().first { $0.id == rule.id }
        XCTAssertEqual(edited?.recordNewOnly, !rule.recordNewOnly, "the server's rule changed")

        // Delete: confirmed, the rule goes.
        guard let deleteRow = recordingRule(show) else { return fail("the edited rule of \(show) in Recordings") }
        openRuleMenu(deleteRow)
        let delete = entry("livetv.recordings.ruleMenu.1", "Delete")
        #if os(tvOS)
        focus(delete, pressing: .down, "the rule's Delete")
        #endif
        activate(delete)
        let confirm = entry("livetv.confirm", "Delete rule")
        if !confirm.exists(within: 10) { fail("the delete confirmation") }
        shot("livetv delete rule confirm")
        #if os(tvOS)
        // The dialog's buttons side by side, Cancel focused first; the focus is on the button around the identified one.
        let focusable = app.buttons.matching(NSPredicate(format: "label == %@", "Delete rule")).firstMatch
        focus(focusable, pressing: .right, limit: 3, "the confirmation's Delete")
        #endif
        activate(confirm)
        waitForMessage("Recording rule deleted")
        shot("livetv rule deleted")
        let left = try api.seriesTimers().map(\.id)
        XCTAssertFalse(left.contains(rule.id), "the server's rule deleted")
    }

    /// Record on a later airing's details, then Record in its Record Options sheet, each show a spinner while its
    /// request runs (the test's proxy holds it): Record's in its symbol's place (its value "Loading…") until the
    /// recording defaults come and the sheet opens, the sheet's Record beside its title until the server has the rule.
    func testRecordShowsItsWaits() throws {
        #if os(tvOS)
        throw XCTSkip("the guide's later airings are reached by taps here; the stores' tests cover the waits")
        #else
        let api = try JellyfinApi(server: Self.testServer)
        let timersBefore = try api.timers()
        let rulesBefore = try api.seriesTimers().map(\.id)
        addTeardownBlock {
            XCTAssertNoThrow(try api.timers().filter { !timersBefore.contains($0) }.forEach { try api.deleteTimer($0) }, "the recording cancelled")
            XCTAssertNoThrow(try api.seriesTimers().filter { !rulesBefore.contains($0.id) }.forEach { try api.deleteSeriesTimer($0.id) }, "the rule deleted")
        }
        guard let upstream = ServerProxy.upstream(of: Self.testServer), let proxy = ServerProxy(upstream: upstream) else {
            return fail("no proxy on the loopback in front of \(Self.testServer)")
        }
        addTeardownBlock { proxy.stop() }
        launchDev(arguments: ["--dev-server", proxy.server(for: Self.testServer), "--dev-open", "live_tv"])
        require("livetv.guide.channel.0", timeout: 90, "the guide's channels")
        let programs = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'livetv.guide.program.0.'"))
        if !programs.firstMatch.exists(within: 30) { fail("the guide's programs") }
        // An airing of the first channel still to start, clear of the channel column: its details offer Watch Channel
        // and Record (one on now offers Play, and its recording would start at once and leave a file on the server; one
        // that ended offers no Record). A block past the window's edge can't be asked whether it is hittable.
        let channelEnd = element("livetv.guide.channel.0").frame.maxX
        let window = app.windows.firstMatch.frame
        let inView = Array((0..<16).lazy.map { self.element("livetv.guide.program.0.\($0)") }
            .filter { $0.exists && $0.frame.minX >= channelEnd - 1 && window.contains(CGPoint(x: $0.frame.midX, y: $0.frame.midY)) && $0.isHittable })
        let details = element("livetv.details")
        var later = false
        for program in inView where !later {
            activate(program)
            require("livetv.details", timeout: 10, "the program details")
            later = element("livetv.details.action.watch").exists(within: 5) && element("livetv.details.action.record").exists(within: 5)
            if !later {
                closeSheet("livetv.details.close")
                _ = details.waitForNonExistence(timeout: 5)
            }
        }
        guard later else { return fail("an airing still to start in view") }
        let record = require("livetv.details.action.record", timeout: 10, "Record on a later airing")
        // The sheet's presentation animation.
        Thread.sleep(forTimeInterval: 1)

        proxy.hold(path: "/LiveTv/Timers/Defaults")
        activate(record)
        if proxy.heldPath(within: 10) == nil { fail("Record asked for no recording defaults") }
        shot("livetv record waiting")
        XCTAssertEqual(record.value as? String, "Loading…", "Record says it waits for the recording defaults")
        proxy.release()
        let save = require("livetv.record.save", timeout: 15, "the Record Options sheet once the defaults are in")
        // The sheet's presentation animation.
        Thread.sleep(forTimeInterval: 1)

        proxy.hold(path: "/LiveTv/Timers")
        proxy.hold(path: "/LiveTv/SeriesTimers")
        activate(save)
        if proxy.heldPath(within: 10) == nil { fail("the sheet's Record sent no rule") }
        shot("livetv record saving")
        XCTAssertTrue(app.activityIndicators.firstMatch.exists, "the sheet's Record shows a spinner while the rule saves")
        proxy.release()
        XCTAssertTrue(save.waitForNonExistence(timeout: 15), "the sheet closes once the rule is saved")
        shot("livetv record saved")
        #endif
    }

    /// The guide whose airings couldn't load (`--dev-fail-live-tv guide`: its first request fails as an unreachable
    /// server) says so with Retry in the grid's place; Retry loads the guide.
    func testGuideFailureOffersRetry() {
        launchDev(arguments: ["--dev-server", Self.testServer, "--dev-open", "live_tv", "--dev-fail-live-tv", "guide"])
        // The error is the guide's only content on iPhone and iPad, where it takes the guide's identifier.
        require("state.retry", timeout: 90, "the guide's error with Retry")
        XCTAssertTrue(element("livetv.guide").staticTexts[Self.unreachable].exists, "the guide says the server is unreachable")
        XCTAssertFalse(element("livetv.guide.channel.0").exists, "no grid beside the error")
        shot("livetv guide error")
        pressRetry()
        require("livetv.guide.channel.0", timeout: 60, "the guide's channels after Retry")
        XCTAssertFalse(element("state.retry").exists, "the error gone with the guide")
        Thread.sleep(forTimeInterval: 3)
        shot("livetv guide after retry")
    }

    /// A show's schedule that couldn't load (`--dev-fail-live-tv schedule`) says so with Retry, not that nothing airs;
    /// Retry loads the airings.
    func testShowScheduleFailureOffersRetry() throws {
        let show = try JellyfinApi(server: Self.testServer).seriesAiringNow()
        launchDev(arguments: ["--dev-server", Self.testServer, "--dev-open", "live_tv", "--dev-open-show-schedule", show, "--dev-fail-live-tv", "schedule"])
        require("state.retry", timeout: 90, "the schedule's error with Retry")
        XCTAssertTrue(element("livetv.schedule").staticTexts[Self.unreachable].exists, "the schedule says the server is unreachable")
        XCTAssertFalse(element("livetv.schedule.empty").exists, "not the empty state")
        shot("livetv schedule error")
        pressRetry()
        require("livetv.schedule.row.0", timeout: 60, "the schedule's airings after Retry")
        XCTAssertFalse(element("state.retry").exists, "the error gone with the airings")
        shot("livetv schedule after retry")
    }

    /// The failure `--dev-fail-live-tv` causes, as the app words it.
    private static let unreachable = "Unable to connect to media server"

    /// Presses the error state's Retry: on Apple TV with the remote, once focus is on it.
    private func pressRetry() {
        let retry = element("state.retry")
        #if os(tvOS)
        if !waitUntil(5, { hasFocus(retry) }) { XCUIRemote.shared.press(.down) }
        if !waitUntil(5, { hasFocus(retry) }) { fail("Retry takes no focus") }
        XCUIRemote.shared.press(.select)
        #elseif os(macOS)
        retry.click()
        #else
        retry.tap()
        #endif
    }

    /// A show's schedule (`--dev-open-show-schedule`, a series on now): its title and airings, Record show reached and
    /// its sheet cancelled, a later airing's details, the airing on now tuned into the player, then Back to Live TV.
    func testShowSchedule() throws {
        let show = try JellyfinApi(server: Self.testServer).seriesAiringNow()
        launchDev(arguments: ["--dev-server", Self.testServer, "--dev-open", "live_tv", "--dev-open-show-schedule", show])
        require("livetv.schedule.row.0", timeout: 90, "the schedule's airings of \(show)")
        XCTAssertTrue(app.staticTexts[show].exists, "the show's title")
        let onNow = NSPredicate(format: "identifier BEGINSWITH 'livetv.schedule.row.' AND label CONTAINS 'min left'")
        _ = app.descendants(matching: .any).matching(onNow).firstMatch.exists(within: 5)
        shot("livetv show schedule")
        let rows = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'livetv.schedule.row.'"))
        let labels = (0..<rows.count).map { element("livetv.schedule.row.\($0)").label }
        guard let live = labels.firstIndex(where: { $0.contains("min left") }) else { return fail("an airing on now in \(labels)") }
        guard let later = labels.indices.first(where: { $0 > live }) else { return fail("a later airing in \(labels)") }

        // Record show opens the Record Options sheet; Cancel closes it.
        let record = require("livetv.schedule.record", timeout: 5, "Record show")
        #if os(tvOS)
        focus(record, pressing: .up, "Record show")
        shot("livetv schedule record focused")
        #endif
        activate(record)
        let sheet = require("livetv.record.save", timeout: 15, "the Record Options sheet")
        // The sheet's presentation animation.
        Thread.sleep(forTimeInterval: 1)
        shot("livetv schedule record options")
        #if os(tvOS)
        XCUIRemote.shared.press(.menu)
        #else
        activate(element("livetv.record.cancel"))
        #endif
        XCTAssertTrue(sheet.waitForNonExistence(timeout: 10), "the sheet cancelled")

        // A later airing opens its details.
        let laterRow = element("livetv.schedule.row.\(later)")
        #if os(tvOS)
        focus(laterRow, pressing: .down, "the later airing")
        #endif
        activate(laterRow)
        let details = require("livetv.details", timeout: 10, "the later airing's details")
        // The sheet's presentation animation.
        Thread.sleep(forTimeInterval: 1)
        shot("livetv schedule details")
        closeSheet("livetv.details.close")
        XCTAssertTrue(details.waitForNonExistence(timeout: 10), "the details close")

        // The airing on now tunes its channel.
        let liveRow = element("livetv.schedule.row.\(live)")
        #if os(tvOS)
        focus(liveRow, pressing: .up, "the airing on now")
        #endif
        activate(liveRow)
        require("player.video", timeout: 30, "the player")
        // The video's first frames: nothing signals them.
        Thread.sleep(forTimeInterval: 5)
        shot("livetv schedule playing")
        closePlayer()
        require("livetv.schedule.row.0", timeout: 15, "the schedule again")

        // Back pops the schedule to Live TV.
        goBack()
        XCTAssertTrue(element("livetv.schedule").waitForNonExistence(timeout: 10), "the schedule pops")
        require("livetv.screen", timeout: 10, "Live TV under the schedule")
        shot("livetv schedule popped")
    }

    // MARK: Steps

    /// Presses or clicks `target`; on Apple TV Select on what has focus, which the test has put on `target`.
    private func activate(_ target: XCUIElement) {
        #if os(tvOS)
        XCUIRemote.shared.press(.select)
        #elseif os(macOS)
        target.click()
        #else
        target.tap()
        #endif
        // Lets the press land before the next one, which the focus engine would otherwise drop.
        Thread.sleep(forTimeInterval: 0.5)
    }

    #if os(tvOS)
    /// Presses `direction` until `target` has focus, at most `limit` times, `pause` seconds apart.
    private func focus(
        _ target: XCUIElement, pressing direction: XCUIRemote.Button, limit: Int = 8, pause: TimeInterval = 0.8, _ what: String
    ) {
        if hasFocus(target) { return }
        for _ in 0..<limit {
            XCUIRemote.shared.press(direction)
            if waitUntil(pause, { hasFocus(target) }) { return }
        }
        fail("\(what) takes no focus")
    }

    /// Whether `target` has focus, or the list row (cell) it sits in does, as a list's and a form's rows take it, or a
    /// view inside it does (a list row's menu, the system's element in a menu or a menu's entry).
    private func hasFocus(_ target: XCUIElement) -> Bool {
        guard target.exists else { return false }
        if target.hasFocus || LibrarySteps(test: self).inside(target) { return true }
        if target.descendants(matching: .any).matching(NSPredicate(format: "hasFocus == true")).firstMatch.exists { return true }
        let cell = app.cells.containing(.any, identifier: target.identifier).firstMatch
        return cell.exists && cell.hasFocus
    }
    #endif

    /// On Apple TV, focus on `target` in the header row (a tab chip, an action): up to the row, then along it, right
    /// first, then left.
    private func focusHeader(_ target: XCUIElement, _ what: String) {
        #if os(tvOS)
        // Every control of the row on the collapsed sidebar label's line.
        let header = ["livetv.tab.guide", "livetv.tab.recordings", "livetv.guide.earlier", "livetv.guide.day", "livetv.guide.later",
                      "livetv.action.search", "livetv.action.favorites", "livetv.action.reorder", "livetv.action.rules", "livetv.action.refresh"]
            .map(element)
        for _ in 0..<5 where !header.contains(where: hasFocus) {
            XCUIRemote.shared.press(.up)
            _ = waitUntil(0.8) { header.contains(where: hasFocus) }
        }
        for _ in 0..<6 where !hasFocus(target) {
            XCUIRemote.shared.press(.right)
            _ = waitUntil(0.8) { hasFocus(target) }
        }
        focus(target, pressing: .left, what)
        #endif
    }

    /// Removes the favourite at `index` in the reorder sheet: its remove button; on Apple TV the row's context menu.
    private func removeFavorite(_ index: Int) {
        #if os(tvOS)
        focus(element("livetv.reorder.row.\(index)"), pressing: .up, "the row \(index)")
        XCUIRemote.shared.press(.select, forDuration: 1.5)
        // The context menu opens with no signal on its Remove: the next Select would otherwise be dropped.
        Thread.sleep(forTimeInterval: 1)
        XCUIRemote.shared.press(.select)
        #else
        activate(element("livetv.reorder.remove.\(index)"))
        #endif
    }

    /// An entry of a menu or a dialog: by its identifier, else (where the system's menus and dialogs drop it) by its
    /// label.
    private func entry(_ id: String, _ label: String) -> XCUIElement {
        let byId = element(id)
        if byId.exists(within: 3) { return byId }
        #if os(macOS)
        let item = app.menuItems[label].firstMatch
        if item.exists { return item }
        #endif
        let menuButton = app.collectionViews.buttons[label].firstMatch
        if menuButton.exists { return menuButton }
        return app.buttons.matching(NSPredicate(format: "label == %@", label)).allElementsBoundByIndex.last ?? byId
    }

    /// The channel `channel` added to the favourites or taken off through its context menu's Favorite (after Watch
    /// Channel); on Apple TV it has focus.
    private func toggleFavorite(_ channel: XCUIElement) {
        #if os(tvOS)
        XCUIRemote.shared.press(.select, forDuration: 1.5)
        _ = waitUntil(5) { self.element("livetv.guide.favorite").exists || self.app.buttons["Favorite"].exists }
        focus(entry("livetv.guide.favorite", "Favorite"), pressing: .down, "the menu's Favorite")
        XCUIRemote.shared.press(.select)
        #elseif os(macOS)
        channel.rightClick()
        entry("livetv.guide.favorite", "Favorite").click()
        #else
        channel.press(forDuration: 1.2)
        entry("livetv.guide.favorite", "Favorite").tap()
        #endif
    }

    /// Closes the sheet up: the remote's Menu, Escape on the Mac, its Close where it has one on touch, else a tap above
    /// it (a resizable sheet has no Close).
    private func closeSheet(_ closeId: String) {
        #if os(tvOS)
        XCUIRemote.shared.press(.menu)
        #elseif os(macOS)
        app.typeKey(.escape, modifierFlags: [])
        #else
        let close = element(closeId)
        if close.exists && close.isHittable {
            close.tap()
        } else {
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.08)).tap()
        }
        #endif
    }

    /// Back: the remote's Menu, the window's back button on the Mac, the navigation bar's back button on touch.
    private func goBack() {
        #if os(tvOS)
        XCUIRemote.shared.press(.menu)
        #elseif os(macOS)
        app.buttons.matching(identifier: "chevron.backward").firstMatch.click()
        #else
        backButton.tap()
        #endif
    }

    /// The reorder favourites sheet from its action (`reorder`).
    private func openReorder(_ reorder: XCUIElement) {
        focusHeader(reorder, "Reorder favorites")
        activate(reorder)
        require("livetv.reorder", timeout: 10, "the reorder favourites sheet")
    }

    /// The Edit / Delete menu of the recording rule `row`.
    private func openRuleMenu(_ row: XCUIElement) {
        #if os(tvOS)
        // Down past the scheduled recordings, other rules' included.
        focus(row, pressing: .down, limit: 30, pause: 0.5, "the rule")
        #endif
        activate(row)
        _ = waitUntil(5) { self.element("livetv.recordings.ruleMenu.0").exists || self.app.buttons["Edit"].exists }
    }

    /// The Recordings tab's row of the rule recording `name`, once the tab shows it: selecting the tab reloads it, over
    /// the lists it loaded before, without a rule made since. Under the scheduled recordings, the row may be past the
    /// list's end: it scrolls into view (Apple TV's focus moves to it, `openRuleMenu`).
    private func recordingRule(_ name: String) -> XCUIElement? {
        let rows = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'livetv.recordings.rule.'"))
        let named = [
            // The Mac reports the row's lines as menu buttons titled with them.
            rows.matching(NSPredicate(format: "label CONTAINS %@ OR title CONTAINS %@", name, name)).firstMatch,
            rows.containing(NSPredicate(format: "label == %@", name)).firstMatch,
        ]
        let list = element("livetv.recordings")
        for _ in 0..<20 {
            if let row = named.first(where: \.exists) {
                #if os(tvOS)
                return row
                #else
                if row.isHittable { return row }
                #endif
            }
            #if os(iOS)
            if list.exists { list.swipeUp() }
            #elseif os(macOS)
            if list.exists { list.scroll(byDeltaX: 0, deltaY: -300) }
            #endif
            _ = waitUntil(1) { named.contains { $0.exists && $0.isHittable } }
        }
        return nil
    }

    /// Record (or Save) in the Record Options sheet; the sheet closes.
    private func saveRecordOptions() {
        let save = element("livetv.record.save")
        #if os(tvOS)
        focus(save, pressing: .down, limit: 20, "the sheet's save")
        #endif
        activate(save)
        XCTAssertTrue(save.waitForNonExistence(timeout: 15), "the sheet closes on save")
    }

    /// Whether the row `row` (a favourite, a rule) names `name`.
    private func shows(_ row: XCUIElement, _ name: String) -> Bool {
        // The Mac reports a dragged row as text whose value is what it says.
        [row.label, row.title, row.value as? String ?? ""].contains { $0.contains(name) } || row.staticTexts[name].exists
    }

    /// Waits for the snackbar to have said `text` (the app's announcements: the snackbar announces what it shows).
    private func waitForMessage(_ text: String) {
        let said = NSPredicate(format: "label CONTAINS %@", text)
        if XCTWaiter.wait(for: [expectation(for: said, evaluatedWith: element("app.announcements"))], timeout: 15) != .completed {
            fail("the message \"\(text)\"")
        }
    }

    /// Out of the player: the remote's Menu, Escape on the Mac, its close button on touch.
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
        XCTAssertTrue(element("player.video").waitForNonExistence(timeout: 15), "the player closes")
    }
}

/// The test server's Jellyfin API, signed in as the tests' account: what the tests set up there and take away again.
private struct JellyfinApi: Sendable {
    struct SeriesTimer {
        let id: String
        let name: String
        let recordNewOnly: Bool
    }

    struct Failure: Error, CustomStringConvertible {
        let description: String
    }

    private let url: String
    private let token: String
    private let userId: String

    /// `server`: `jellyfin=<user>:<password>@<url>`.
    init(server: String) throws {
        let value = server.drop { $0 != "=" }.dropFirst()
        guard let at = value.range(of: "@http") else { throw Failure(description: "no url in \(server)") }
        let account = value[..<at.lowerBound].split(separator: ":", maxSplits: 1).map(String.init)
        guard account.count == 2 else { throw Failure(description: "no account in \(server)") }
        let url = String(value[value.index(after: at.lowerBound)...])
        let auth = try Self.call(url, nil, "POST", "/Users/AuthenticateByName", body: ["Username": account[0], "Pw": account[1]])
        guard let token = auth?["AccessToken"] as? String, let user = auth?["User"] as? [String: Any], let id = user["Id"] as? String else {
            throw Failure(description: "no sign-in to \(url)")
        }
        self.url = url
        self.token = token
        userId = id
    }

    /// The ids of the channels that are the account's favourites.
    func favoriteChannels() throws -> Set<String> {
        let items = try call("GET", "/LiveTv/Channels?UserId=\(userId)")?["Items"] as? [[String: Any]] ?? []
        return Set(items.compactMap { item in
            (item["UserData"] as? [String: Any])?["IsFavorite"] as? Bool == true ? item["Id"] as? String : nil
        })
    }

    func setFavorite(_ id: String, _ favorite: Bool) throws {
        _ = try call(favorite ? "POST" : "DELETE", "/UserFavoriteItems/\(id)?userId=\(userId)")
    }

    /// The title of a series on now (the guide's series air again later).
    func seriesAiringNow() throws -> String {
        guard let name = try seriesNames(airing: true).min() else { throw Failure(description: "no series on now") }
        return name
    }

    /// The title of a series on later but not now, which no rule records, claimed for this test's rule: another run at
    /// the same time takes another. The rules of runs that ended without deleting theirs (their claim is older than a
    /// test may run) go first.
    func claimSeriesToRecord() throws -> String {
        var claims = try seriesClaims()
        let over = claims.filter { Date().timeIntervalSince1970 - (Double($0.value) ?? 0) > 300 }
        for rule in try seriesTimers() where over[rule.name] != nil { try deleteSeriesTimer(rule.id) }
        for name in over.keys { claims[name] = nil }
        let show = try seriesNotAiringNow(excluding: Set(seriesTimers().map(\.name)).union(claims.keys))
        claims[show] = String(Date().timeIntervalSince1970)
        try setSeriesClaims(claims)
        return show
    }

    func releaseSeries(_ show: String) throws {
        var claims = try seriesClaims()
        claims[show] = nil
        try setSeriesClaims(claims)
    }

    /// The claimed series' titles, each with when (Unix seconds), in display preferences of the tests' own on the server.
    private static let claims = "/DisplayPreferences/recorded-series?client=plezy-ui-tests&userId="
    private static let claimKey = "series:"

    private func seriesClaims() throws -> [String: String] {
        let all = try call("GET", Self.claims + userId)?["CustomPrefs"] as? [String: Any] ?? [:]
        return all.reduce(into: [:]) { claims, entry in
            if entry.key.hasPrefix(Self.claimKey) { claims[String(entry.key.dropFirst(Self.claimKey.count))] = entry.value as? String }
        }
    }

    private func setSeriesClaims(_ claims: [String: String]) throws {
        var preferences = try call("GET", Self.claims + userId) ?? [:]
        preferences["CustomPrefs"] = Dictionary(uniqueKeysWithValues: claims.map { (Self.claimKey + $0.key, $0.value) })
        _ = try Self.call(url, token, "POST", Self.claims + userId, body: preferences)
    }

    /// The title of a series on later but not now, none of `excluding`.
    private func seriesNotAiringNow(excluding: Set<String>) throws -> String {
        let later = try seriesNames(airing: false).subtracting(seriesNames(airing: true)).subtracting(excluding)
        guard let name = later.max() else { throw Failure(description: "no series on later but not now, none of \(excluding)") }
        return name
    }

    /// The titles of the series on now (`airing`), else of those still to end.
    private func seriesNames(airing: Bool) throws -> Set<String> {
        let filter = airing ? "IsAiring=true" : "HasAired=false"
        let items = try call("GET", "/LiveTv/Programs?UserId=\(userId)&\(filter)&IsSeries=true")?["Items"] as? [[String: Any]] ?? []
        return Set(items.compactMap { $0["Name"] as? String })
    }

    /// The ids of the account's one-off recordings.
    func timers() throws -> [String] {
        let items = try call("GET", "/LiveTv/Timers")?["Items"] as? [[String: Any]] ?? []
        return items.compactMap { $0["Id"] as? String }
    }

    func deleteTimer(_ id: String) throws {
        _ = try call("DELETE", "/LiveTv/Timers/\(id)")
    }

    func seriesTimers() throws -> [SeriesTimer] {
        let items = try call("GET", "/LiveTv/SeriesTimers")?["Items"] as? [[String: Any]] ?? []
        return items.compactMap { item in
            guard let id = item["Id"] as? String else { return nil }
            return SeriesTimer(id: id, name: item["Name"] as? String ?? "", recordNewOnly: item["RecordNewOnly"] as? Bool ?? false)
        }
    }

    func deleteSeriesTimer(_ id: String) throws {
        _ = try call("DELETE", "/LiveTv/SeriesTimers/\(id)")
    }

    private func call(_ method: String, _ path: String) throws -> [String: Any]? {
        try Self.call(url, token, method, path, body: nil)
    }

    private static let client = MediaBrowserTestAccount.makeClient()

    /// One request, waited for: the tests' steps are synchronous.
    private static func call(_ url: String, _ token: String?, _ method: String, _ path: String, body: [String: Any]?) throws -> [String: Any]? {
        try MediaBrowserTestAccount.call(method, url + path, client: client, token: token, body: body)
    }
}
