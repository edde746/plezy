#if os(iOS)
import UIKit
#elseif os(macOS)
import AppKit
#endif
import XCTest

/// The shell's chrome against the server `PLEZY_DEV_SERVER` names: a destination keeps its screen (its scroll, the
/// screen over its root) while another shows, without its toolbar; on Apple TV the remote's Menu over a screen pushed
/// on Home (which hides the tab bar) pops that screen, and leaves the app only at Home's root.
final class ShellChromeTests: PlezyUITestCase {
    private func server() throws -> String {
        try XCTUnwrap(
            ProcessInfo.processInfo.environment["PLEZY_DEV_SERVER"].flatMap { $0.isEmpty ? nil : $0 },
            "PLEZY_DEV_SERVER names the server"
        )
    }

    private func launch(_ destination: String = "home", settings: [String] = [], extra: [String] = []) throws {
        launchDev(settings: settings, arguments: ["--dev-server", try server(), "--dev-open", destination] + extra)
    }

    #if !os(tvOS)
    /// Home scrolled down, then Search, then Home again: Home is where it was left, not back at its top.
    func testADestinationKeepsItsScreenWhileAnotherShows() throws {
        try launch()
        require("home.screen", timeout: 60, "Home")
        let top = require("hub.continue_watching", timeout: 30, "Continue Watching")
        // Home's rows settle as the rest of its content comes.
        sleep(3)
        for _ in 0..<4 where onScreen(top) { scrollDown() }
        if onScreen(top) { fail("Home didn't scroll past Continue Watching") }
        shot("home scrolled")
        pick("nav.search")
        require("search.screen", "Search")
        pick("nav.home")
        require("home.screen", "Home again")
        // Gives Home time to come back where it was; checked after that it didn't go back to its top.
        sleep(1)
        shot("home again")
        XCTAssertFalse(onScreen(element("hub.continue_watching")), "Home kept its scroll: Continue Watching is still scrolled away")
    }

    /// Home scrolled down, then Movies (its row in the sidebar; Libraries' tab on the iPhone), then Home again: Home comes
    /// back on the row it was left on, at the same height.
    func testHomeComesBackOnTheRowItWasLeftOn() throws {
        #if os(iOS)
        let pad = UIDevice.current.userInterfaceIdiom == .pad
        if pad {
            launchDev(settings: ["always_keep_sidebar_open=true"], arguments: ["--dev-server", try server(), "--dev-open", "home"])
            // The sidebar beside the screens, as on the Mac.
            turn(to: .landscapeLeft)
        } else {
            try launch()
        }
        let movies = pad ? "nav.library.Movies" : "nav.libraries"
        #else
        try launch()
        let movies = "nav.library.Movies"
        #endif
        require("home.screen", timeout: 90, "Home")
        let top = require("hub.continue_watching", timeout: 30, "Continue Watching")
        // Home's rows settle as the rest of its content comes.
        sleep(3)
        for _ in 0..<4 where onScreen(top) { scrollDown() }
        if onScreen(top) { fail("Home didn't scroll past Continue Watching") }
        // Lets the scroll come to rest before the rows are measured.
        sleep(1)
        let left = try XCTUnwrap(firstRowInSight(), "a row of Home's in sight")
        shot("home left")
        pick(movies)
        require("libraries.screen", timeout: 30, "Movies")
        pick("nav.home")
        require("home.screen", "Home again")
        let back = try XCTUnwrap(firstRowInSight(), "a row of Home's in sight again")
        shot("home again")
        XCTAssertEqual(back.id, left.id, "Home comes back on the row it was left on")
        XCTAssertEqual(back.top, left.top, accuracy: 2, "Home's first row in sight comes back at the same height")
    }

    /// The first of Home's rows (its hubs) whose foot is in sight under the window's top bars: its identifier and top.
    private func firstRowInSight() -> (id: String, top: CGFloat)? {
        let sight = app.windows.firstMatch.frame.minY + 80
        let rows = app.descendants(matching: .any).matching(NSPredicate(
            format: "identifier BEGINSWITH 'hub.' AND NOT identifier ENDSWITH '.viewAll' AND NOT (identifier IN %@)",
            ["hub.viewAll", "hub.totalResults"]
        )).allElementsBoundByIndex
        return rows.map { (id: $0.identifier, frame: $0.frame) }
            .filter { !$0.frame.isEmpty && $0.frame.maxY > sight }
            .min { $0.frame.minY < $1.frame.minY }
            .map { (id: $0.id, top: $0.frame.minY) }
    }

    #if os(macOS)
    /// A short window: the sidebar's list scrolls above its pinned footer (the running profile), which no row draws
    /// under.
    func testShortWindowSidebarListEndsAboveItsFooter() throws {
        try launch()
        require("home.screen", timeout: 60, "Home")
        let library = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'nav.library.'")).firstMatch
        XCTAssertTrue(library.exists(within: 30), "the sidebar's libraries")
        resizeWindow(by: -440)
        sleep(1)
        shot("short window sidebar")
        let profile = require("nav.profile", "the sidebar's profile")
        let list = app.outlines.containing(.any, identifier: "nav.home").firstMatch
        XCTAssertTrue(list.exists, "the sidebar's list")
        // The footer's ground, above and below the profile, shows no row: one colour, where a row's name drew before.
        let window = app.windows.firstMatch
        let image = window.screenshot().image
        let cg = try XCTUnwrap(image.cgImage(forProposedRect: nil, context: nil, hints: nil))
        let bitmap = NSBitmapImageRep(cgImage: cg)
        let scale = CGFloat(cg.width) / window.frame.width
        let xs = (list.frame.minX + 8)...(list.frame.maxX - 24)
        // Clear of the profile's edge and of the window's bottom edge, its border drawn there; a band with no room left
        // (the profile's row reaching that edge) isn't read.
        let bands = [(list.frame.maxY + 1, profile.frame.minY - 1), (profile.frame.maxY + 4, window.frame.maxY - 8)]
        for band in bands.filter({ $0.0 < $0.1 }).map({ $0.0...$0.1 }) {
            var lightest: CGFloat = 0, darkest: CGFloat = 1
            for y in stride(from: band.lowerBound, through: band.upperBound, by: 1) {
                for x in stride(from: xs.lowerBound, through: xs.upperBound, by: 1) {
                    let px = Int((x - window.frame.minX) * scale), py = Int((y - window.frame.minY) * scale)
                    guard let colour = bitmap.colorAt(x: px, y: py)?.usingColorSpace(.deviceRGB) else { continue }
                    lightest = max(lightest, colour.brightnessComponent)
                    darkest = min(darkest, colour.brightnessComponent)
                }
            }
            XCTAssertLessThan(lightest - darkest, 0.2, "a row draws in the sidebar's footer between y \(band.lowerBound) and \(band.upperBound)")
        }
        resizeWindow(by: 440)
    }
    #endif

    /// A hidden destination's screen keeps its place on its stack and shows none of its controls: Home's View all (its
    /// sort in its title row), then Search, then Home again, on View all.
    func testAHiddenDestinationKeepsItsStackWithoutItsToolbar() throws {
        try launch()
        require("home.screen", timeout: 60, "Home")
        let viewAll = app.descendants(matching: .any)
            .matching(NSPredicate(format: "identifier BEGINSWITH 'hub.' AND identifier ENDSWITH '.viewAll'")).firstMatch
        XCTAssertTrue(viewAll.exists(within: 30), "a hub's View all")
        // Clear of the tab bar at the foot, which would take the press; a bar along the side (`besideVerticalBar`) leaves
        // the foot free.
        let window = app.windows.firstMatch.frame
        let foot: CGFloat = besideVerticalBar.width < window.width ? 40 : 160
        for _ in 0..<8 where !(onScreen(viewAll) && viewAll.frame.maxY < window.maxY - foot) { scrollDown() }
        hit(viewAll)
        require("hubDetail.sort", timeout: 20, "View all's sort")
        pick("nav.search")
        require("search.screen", "Search")
        shot("search over a hidden view all")
        let sort = element("hubDetail.sort")
        XCTAssertFalse(sort.exists && sort.isHittable, "Search shows without View all's sort")
        pick("nav.home")
        require("hubDetail", "Home again, still on View all")
    }

    /// A movie open over Home and Settings on its General page: switching between them (three times) shows each on its
    /// page as it was left. A stack the sidebar replaces empties its path as it goes; taken for a Back, it left the
    /// next destination on its root, under the page the navigator still had on top (Home without the movie; Settings'
    /// hub drawn before its General page).
    func testDestinationsComeBackOnTheirPages() throws {
        #if os(iOS)
        if UIDevice.current.userInterfaceIdiom == .pad {
            launchDev(settings: ["always_keep_sidebar_open=true"], arguments: ["--dev-server", try server(), "--dev-open", "home"])
            // The sidebar beside the screens, as on the Mac: in portrait it overlays Home, and a tap on a card only
            // closes it.
            turn(to: .landscapeLeft)
        } else {
            try launch()
        }
        #else
        try launch()
        #endif
        require("home.screen", timeout: 90, "Home")
        openMovie("Two Versions")
        pick("nav.settings")
        require("settings.screen", timeout: 30, "Settings")
        // The rows settle first: Support Plezy's row comes in above General as the store answers.
        sleep(2)
        hit(require("settings.row.general", "Settings' General row"))
        require("settings.page.general", "General")
        for round in 1...3 {
            pick("nav.home")
            if !element("detail.screen").exists(within: 10) { fail("Home lost the movie open over it (return \(round))") }
            pick("nav.settings")
            if !element("settings.page.general").exists(within: 10) { fail("Settings lost its General page (return \(round))") }
        }
        shot("settings still on general")
        pick("nav.home")
        require("detail.screen", "Home still on the movie")
        shot("home still on the movie")
    }

    /// Opens `title`'s card on Home, scrolling down to it.
    private func openMovie(_ title: String) {
        let card = app.descendants(matching: .any)
            .matching(NSPredicate(format: "identifier BEGINSWITH 'card.' AND label BEGINSWITH %@", title)).firstMatch
        if !card.exists(within: 60) { fail("no \(title) card on Home") }
        // Home's rows settle as the rest of its content comes.
        sleep(3)
        for _ in 0..<8 where !onScreen(card) {
            #if os(macOS)
            element("home.screen").scroll(byDeltaX: 0, deltaY: -300)
            #else
            element("home.screen").swipeUp()
            #endif
            _ = waitUntil(1) { onScreen(card) }
        }
        hit(card)
        require("detail.screen", timeout: 30, "\(title)'s detail over Home")
        // Lets the detail's push finish before the next pick.
        sleep(2)
    }

    /// The destinations' tabs (the bar's buttons, the Mac's sidebar rows) carry their identifiers and their names
    /// (VoiceOver reads them) from launch, and again after the shell goes offline (Downloads and Settings alone; on iPhone
    /// and the Mac the profile, whose menu holds Settings) and comes back online; each picked then shows its screen.
    func testTabsKeepTheirNamesThroughOffline() throws {
        try launch()
        require("home.screen", timeout: 60, "Home")
        requireTabs("at launch")
        goOffline()
        let settings = require(settingsTab.id, timeout: 20, "Settings' tab while offline")
        XCTAssertEqual(name(of: settings), settingsTab.name, "Settings' tab keeps its name while offline")
        let downloads = require("nav.downloads", timeout: 20, "Downloads' tab while offline")
        XCTAssertEqual(name(of: downloads), "Downloads", "Downloads' tab reads as Downloads while offline")
        XCTAssertFalse(element("nav.libraries").exists, "no Libraries tab while offline")
        goOnline()
        requireTabs("back online")
        for (id, screen) in [("nav.search", "search.screen"), ("nav.settings", "settings.screen"), ("nav.home", "home.screen")] {
            pick(id)
            require(screen, "\(id) shows \(screen)")
        }
        shot("tabs back online")
    }

    /// Downloads, shown on and off the network, stays put: going offline and back online moves nothing on it (its
    /// controls' frames as they were online). Offline the running profile's item carries the offline mark (it reads as
    /// offline) and its menu starts with Reconnect; back online the mark goes.
    func testDownloadsStaysPutThroughOffline() throws {
        try launch("downloads")
        require("downloads.screen", timeout: 60, "Downloads")
        #if os(macOS)
        app.activate()
        #endif
        // Lets the screen settle before its frames are read.
        sleep(3)
        let online = downloadsFrames()
        shot("downloads online")
        goOffline()
        // Lets the chrome settle before the frames are read.
        sleep(1)
        shot("downloads offline")
        requireSameFrames(online, "offline")
        let sidebar = openProfileMenu()
        #if os(macOS)
        shotOfMenu("profile menu offline")
        app.typeKey(.escape, modifierFlags: [])
        #else
        let reconnect = require("offline.reconnect", timeout: 5, "the profile menu's Reconnect")
        XCTAssertTrue(reconnect.isEnabled, "Reconnect can be picked")
        shotOfMenu("profile menu offline")
        // Off the system's menu, which opens by the profile at the bar's end or the sidebar's foot.
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.98, dy: 0.3)).tap()
        if !reconnect.waitForNonExistence(timeout: 5) { fail("the profile menu didn't close") }
        #endif
        closeProfileSidebar(sidebar)
        goOnline()
        sleep(1)
        shot("downloads online again")
        requireSameFrames(online, "back online")
    }

    /// The frames of Downloads' screen and of its controls (`downloads.` identifiers).
    private func downloadsFrames() -> [String: CGRect] {
        let controls = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'downloads.'")).allElementsBoundByIndex
        return Dictionary(controls.map { ($0.identifier, $0.frame) }) { first, _ in first }
    }

    /// Downloads' screen and every control of `before` still shown are where they were.
    private func requireSameFrames(_ before: [String: CGRect], _ when: String) {
        let now = downloadsFrames()
        XCTAssertNotNil(now["downloads.screen"], "Downloads shows \(when)")
        for (id, frame) in before {
            guard let moved = now[id] else { continue }
            XCTAssertEqual(moved, frame, "\(id) stays put \(when)")
        }
    }

    #if os(macOS)
    /// The Mac's sidebar has no Settings row: the running profile's menu at its foot holds Settings, and the profile
    /// shows selected while Settings or a page of it shows, not while another destination does.
    func testSidebarProfileHoldsSettings() throws {
        try launch()
        require("home.screen", timeout: 60, "Home")
        XCTAssertFalse(element("nav.settings").exists, "no Settings row in the sidebar")
        let profile = require("nav.profile", "the sidebar's profile")
        XCTAssertFalse(profile.isSelected, "the profile isn't selected on Home")
        // Lets the sidebar's avatar load before the shot.
        sleep(2)
        shot("home")
        profile.click()
        // The open menu shows to the eye but not to the accessibility tree: shot from the screen.
        sleep(1)
        shot("profile menu", of: XCUIScreen.main)
        app.typeText("Settings")
        app.typeKey(.return, modifierFlags: [])
        require("settings.screen", timeout: 20, "Settings from the profile's menu")
        _ = waitUntil(5) { self.element("nav.profile").isSelected }
        XCTAssertTrue(element("nav.profile").isSelected, "the profile is selected while Settings shows")
        sleep(1)
        shot("settings")
        hit(require("settings.row.general", timeout: 20, "Settings' General row"))
        require("settings.page.general", "General")
        XCTAssertTrue(element("nav.profile").isSelected, "the profile is selected on a page of Settings")
        pick("nav.home")
        require("home.screen", "Home picked")
        XCTAssertFalse(element("nav.profile").isSelected, "the profile isn't selected once Home shows")
    }
    #endif

    /// Home, Libraries, Live TV (where the server has it), Downloads, Search and Settings' tabs (on iPhone and the Mac
    /// the profile's in Settings' place), each with its identifier and its name; the Mac's sidebar has no Libraries row
    /// online, its libraries standing for it. iPhone's bar holds five, Search as its search tab: from iOS 26 the round
    /// button past the profile's; with Live TV its profile menu holds Downloads, as iPad's sidebar does.
    private func requireTabs(_ when: String) {
        let liveTv = element("nav.live_tv").exists(within: 10)
        #if os(iOS)
        // Beside Live TV iPhone's profile menu and iPad's sidebar hold Downloads.
        let downloadsInBar = !liveTv
        #else
        let downloadsInBar = true
        #endif
        var tabs = [("nav.home", "Home"), ("nav.search", "Search"), settingsTab]
        if liveTv { tabs.append(("nav.live_tv", "Live TV")) }
        if downloadsInBar { tabs.append(("nav.downloads", "Downloads")) }
        #if os(macOS)
        XCTAssertFalse(element("nav.libraries").exists, "no Libraries row beside the libraries \(when)")
        XCTAssertFalse(element("nav.settings").exists, "no Settings row: the profile's menu holds it \(when)")
        #else
        tabs.insert(("nav.libraries", "Libraries"), at: 1)
        #endif
        for (id, name) in tabs {
            let tab = require(id, "\(name)'s tab \(when)")
            XCTAssertEqual(self.name(of: tab), name, "\(id) reads as \(name) \(when)")
        }
        #if os(iOS)
        if phone {
            XCTAssertEqual(barTabCount, 5, "iPhone's bar holds five tabs \(when)")
            XCTAssertFalse(element("nav.settings").exists, "no Settings tab on iPhone: the profile's menu holds it \(when)")
            requireSearchPastProfile(when)
        }
        #endif
    }

    /// Settings' tab and the name it reads as: on iPhone the profile's tab (read as the profile menu) and on the Mac the
    /// sidebar's profile (read as its name), whose menus hold Settings.
    private var settingsTab: (id: String, name: String) {
        #if os(macOS)
        return ("nav.profile", profileUser)
        #else
        #if os(iOS)
        if phone { return ("nav.profile", profileMenuName) }
        #endif
        return ("nav.settings", "Settings")
        #endif
    }

    /// The running profile's name: the local profile a dev session names after its account, `PLEZY_DEV_SERVER`'s user.
    private var profileUser: String {
        let spec = (try? server()) ?? ""
        return spec.split(separator: "=", maxSplits: 1).last?.split(separator: ":").first.map(String.init) ?? ""
    }

    #if os(iOS)
    private var phone: Bool { UIDevice.current.userInterfaceIdiom == .phone }

    /// What iPhone's profile tab reads as: the running profile's name and that it is the profile menu.
    private var profileMenuName: String { "\(profileUser), profile menu" }

    /// The fake Seerr (`PLEZY_SEERR_URL`, else the lab's), a run of its own: connected, it shows Explore.
    private let seerrUrl = "\(ProcessInfo.processInfo.environment["PLEZY_SEERR_URL"] ?? "http://192.168.0.15:28099")/run/\(UUID().uuidString)"

    /// iPhone with Live TV (the server has it) and Explore shown (a Seerr connected), seven destinations: the bar holds
    /// Home, Libraries, Live TV and the profile's tab beside Search; its menu lists Downloads, Explore, then Settings,
    /// then the profiles and Log out, and each destination picked there shows with the profile's tab selected, checked in
    /// the menu opened again. Without Explore the menu holds Downloads and Settings of the destinations.
    func testLiveTvAndExploreLeaveTheirOverflowToTheProfileMenu() throws {
        guard phone else { throw XCTSkip("the profile's tab is iPhone's bar's") }
        try launch(extra: ["--dev-seerr", "maestro@plezy.test:maestro@\(seerrUrl)"])
        require("home.screen", timeout: 60, "Home")
        require("nav.live_tv", timeout: 30, "Live TV's tab (the server has Live TV)")
        for (id, name) in [("nav.home", "Home"), ("nav.libraries", "Libraries"), ("nav.live_tv", "Live TV"), ("nav.profile", profileMenuName), ("nav.search", "Search")] {
            XCTAssertEqual(self.name(of: require(id, "\(name)'s tab with Explore")), name, "\(id) reads as \(name)")
        }
        XCTAssertEqual(barTabCount, 5, "the bar holds five tabs with Live TV and Explore")
        XCTAssertFalse(element("nav.explore").exists, "no Explore tab beside Live TV: the profile's menu holds it")
        XCTAssertFalse(element("nav.downloads").exists, "no Downloads tab with Explore: the profile's menu holds it")
        XCTAssertFalse(element("nav.settings").exists, "no Settings tab: the profile's menu holds it")
        requireSearchPastProfile("with Explore")
        // The avatar's picture loads before the shot; nothing signals it.
        sleep(3)
        shot("home with explore")

        for (label, screen) in [("Downloads", "downloads.screen"), ("Explore", "explore.screen"), ("Settings", "settings.screen")] {
            hit(element("nav.profile"))
            let entry = menuEntry(label)
            if label == "Downloads" {
                shot("profile menu with explore")
                XCTAssertLessThan(entry.frame.minY, menuEntry("Explore").frame.minY, "Downloads lists above Explore")
                XCTAssertLessThan(menuEntry("Explore").frame.minY, menuEntry("Settings").frame.minY, "Explore lists above Settings")
                XCTAssertLessThan(menuEntry("Settings").frame.minY, menuEntry("Manage profiles").frame.minY, "Settings lists above the profiles")
                XCTAssertLessThan(menuEntry("Manage profiles").frame.minY, menuEntry("Log out").frame.minY, "Log out lists last")
            }
            XCTAssertFalse(entry.isSelected, "\(label) isn't checked while it doesn't show")
            entry.tap()
            require(screen, "the profile menu's \(label) shows \(screen)")
            _ = waitUntil(5) { element("nav.profile").isSelected }
            XCTAssertTrue(element("nav.profile").isSelected, "the profile's tab is selected while \(label) shows")
            XCTAssertFalse(element("nav.home").isSelected, "Home isn't selected while \(label) shows")
            shot("\(label.lowercased()) from the profile menu")
        }
        hit(element("nav.profile"))
        XCTAssertTrue(menuEntry("Settings").isSelected, "the menu opened again over Settings checks Settings")
        XCTAssertFalse(menuEntry("Downloads").isSelected, "and not Downloads")
        menuEntry("Downloads").tap()
        require("downloads.screen", "Downloads from the menu opened over Settings")
        XCTAssertEqual(barTabCount, 5, "the bar keeps its five tabs after the profile's menus")
        pick("nav.home")
        require("home.screen", "Home picked after the profile menu's destinations")
        XCTAssertFalse(element("nav.profile").isSelected, "the profile's tab isn't selected while Home shows")

        try launch()
        require("home.screen", timeout: 60, "Home without Explore")
        requireTabs("without Explore")
        hit(element("nav.profile"))
        menuEntry("Settings")
        menuEntry("Downloads")
        XCTAssertFalse(app.buttons.matching(NSPredicate(format: "label == 'Explore' AND identifier == ''")).firstMatch.exists, "no Explore in the menu without it")
        shot("profile menu without explore")
    }

    /// The open profile menu's entry `label` (the system menu's entries carry no identifiers: not Home's Downloads
    /// shortcut, which has one).
    @discardableResult
    private func menuEntry(_ label: String) -> XCUIElement {
        let entry = app.buttons.matching(NSPredicate(format: "label == %@ AND identifier == ''", label)).firstMatch
        if !entry.exists(within: 5) { fail("the profile menu has no entry '\(label)'") }
        return entry
    }

    /// iPhone's profile tab in the dark theme and the light one, as the account of `PLEZY_DEV_SERVER` runs: its avatar
    /// (the picture, else the initial) over the profile's name, read as the profile menu, unselected on Home; its pick
    /// opens the profile menu (Settings, Manage profiles, Log out) over Home rather than a screen, and Settings picked
    /// there shows Settings with the profile's tab selected.
    func testProfileTabOpensTheProfileMenu() throws {
        guard phone else { throw XCTSkip("the profile's tab is iPhone's bar's") }
        for theme in ["dark", "light"] {
            try launch(settings: ["theme_mode=\(theme)"])
            require("home.screen", timeout: 60, "Home in the \(theme) theme")
            let tab = require("nav.profile", timeout: 20, "the profile's tab in the \(theme) theme")
            XCTAssertEqual(name(of: tab), profileMenuName, "the profile's tab reads as the profile menu in the \(theme) theme")
            XCTAssertFalse(tab.isSelected, "the profile's tab isn't selected on Home in the \(theme) theme")
            // The avatar's picture loads before the shot; nothing signals it.
            sleep(3)
            shot("home \(theme)")
            hit(tab)
            let settings = menuEntry("Settings")
            menuEntry("Manage profiles")
            menuEntry("Log out")
            XCTAssertTrue(element("home.screen").exists, "Home still shows under the profile menu in the \(theme) theme")
            XCTAssertFalse(element("nav.profile").isSelected, "the profile's pick doesn't select it in the \(theme) theme")
            shot("profile menu \(theme)")
            settings.tap()
            require("settings.screen", "Settings from the profile menu in the \(theme) theme")
            _ = waitUntil(5) { self.element("nav.profile").isSelected }
            XCTAssertTrue(element("nav.profile").isSelected, "the profile's tab is selected on Settings in the \(theme) theme")
            // Lets the tab's selection settle before the shot.
            sleep(1)
            shot("settings \(theme)")
            app.terminate()
        }
    }
    #endif

    /// An artist opened over Home, the sidebar shown (iPad, the Mac): its server's Music library is the highlighted row,
    /// not Home, and every destination keeps its row; Home picked then goes back to its root, highlighted again. On an
    /// iPad in portrait the sidebar lies over the screen and the pick hides it: the floating tab bar then shows Home
    /// selected, with no Music tab to highlight.
    func testAnArtistOverHomeHighlightsItsMusicLibrary() throws {
        #if os(iOS)
        try XCTSkipUnless(UIDevice.current.userInterfaceIdiom == .pad, "the iPhone's tab bar has no library rows")
        launchDev(settings: ["always_keep_sidebar_open=true"], arguments: ["--dev-server", try server(), "--dev-open-music", "artist=Plezy Test Artist"])
        #else
        launchDev(arguments: ["--dev-server", try server(), "--dev-open-music", "artist=Plezy Test Artist"])
        #endif
        require("music.artist", timeout: 90, "the artist")
        require("nav.library.Music", timeout: 30, "the sidebar's Music row")
        require("nav.home", "Home's row")
        if !waitUntil(10, { selected("nav.library.Music") }) { fail("the artist over Home leaves Music's row unhighlighted") }
        XCTAssertFalse(selected("nav.home"), "Home's row isn't highlighted over the artist")
        requireTabs("over the artist")
        // Lets the highlight's animation finish before the shot.
        sleep(2)
        shot("artist over home highlights music")
        pick("nav.home")
        require("home.screen", "Home's root once Home is picked")
        let music = element("nav.library.Music")
        if !waitUntil(10, { selected("nav.home") && !(music.exists && music.isSelected) }) { fail("Home's row isn't highlighted at Home's root") }
        shot("home highlighted again")
    }

    /// A movie opened from its card on Home, the sidebar shown (iPad, the Mac): its own library, Movies, is the
    /// highlighted row, not Home nor another library.
    func testAMovieOpenedFromHomeHighlightsItsLibrary() throws {
        #if os(iOS)
        try XCTSkipUnless(UIDevice.current.userInterfaceIdiom == .pad, "the iPhone's tab bar has no library rows")
        launchDev(settings: ["always_keep_sidebar_open=true"], arguments: ["--dev-server", try server(), "--dev-open", "home"])
        // In portrait the sidebar overlays Home, and a tap on a card only closes it.
        turn(to: .landscapeLeft)
        #else
        launchDev(arguments: ["--dev-server", try server(), "--dev-open", "home"])
        #endif
        require("home.screen", timeout: 90, "Home")
        require("nav.library.Movies", timeout: 30, "the sidebar's Movies row")
        openMovie("Two Versions")
        if !waitUntil(10, { selected("nav.library.Movies") }) { fail("the movie over Home leaves Movies' row unhighlighted") }
        XCTAssertFalse(selected("nav.home"), "Home's row isn't highlighted over the movie")
        requireTabs("over the movie")
        // Lets the highlight's animation finish before the shot.
        sleep(2)
        shot("movie over home highlights movies")
    }

    /// Downloads shown, the sidebar shown (iPad, the Mac): its own row is highlighted, no library's, not even the one
    /// Libraries has selected.
    func testDownloadsHighlightNoLibrary() throws {
        #if os(iOS)
        try XCTSkipUnless(UIDevice.current.userInterfaceIdiom == .pad, "the iPhone's tab bar has no library rows")
        launchDev(settings: ["always_keep_sidebar_open=true"], arguments: ["--dev-server", try server(), "--dev-open", "downloads"])
        turn(to: .landscapeLeft)
        #else
        launchDev(arguments: ["--dev-server", try server(), "--dev-open", "downloads"])
        #endif
        require("downloads.screen", timeout: 90, "the Downloads screen")
        require("nav.library.Movies", timeout: 30, "the sidebar's Movies row")
        // The libraries' section selects its first library meanwhile.
        sleep(3)
        let rows = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'nav.library.'")).allElementsBoundByIndex
        let highlighted = rows.map(\.identifier).filter(selected)
        XCTAssertEqual(highlighted, [], "a library's row is highlighted over the downloads")
        XCTAssertTrue(selected("nav.downloads"), "Downloads' row is highlighted over the downloads")
        shot("downloads highlight no library")
    }

    /// Movies, then Shows and its Maestro Show, then Home, then Movies again, the sidebar shown (iPad, the Mac): Movies
    /// shows its grid with its row highlighted, not the show left open under Shows (with Shows highlighted again).
    func testALibraryPickedOverATitleLeftOpenInAnotherShowsItsGrid() throws {
        #if os(iOS)
        try XCTSkipUnless(UIDevice.current.userInterfaceIdiom == .pad, "the iPhone's tab bar has no library rows")
        launchDev(settings: ["always_keep_sidebar_open=true"], arguments: ["--dev-server", try server(), "--dev-open", "home"])
        turn(to: .landscapeLeft)
        #else
        try launch()
        #endif
        require("home.screen", timeout: 90, "Home")
        require("nav.library.Movies", timeout: 30, "the sidebar's Movies row")
        pick("nav.library.Movies")
        require("libraries.grid", timeout: 30, "Movies' grid")
        pick("nav.library.Shows")
        let show = app.descendants(matching: .any)
            .matching(NSPredicate(format: "identifier BEGINSWITH 'card.' AND label BEGINSWITH 'Maestro Show'")).firstMatch
        if !show.exists(within: 30) { fail("no Maestro Show card in Shows") }
        _ = waitUntil(5) { show.isHittable }
        hit(show)
        require("detail.screen", timeout: 30, "Maestro Show's detail")
        pick("nav.home")
        require("home.screen", "Home")
        pick("nav.library.Movies")
        require("libraries.grid", timeout: 20, "Movies' grid again")
        // The show came back from about half a second after the click and stayed.
        sleep(2)
        shot("movies again")
        XCTAssertFalse(element("detail.screen").exists, "Movies shows its grid, not the show left open under Shows")
        let header = element("libraries.library")
        let named = [header.label, header.title, (header.value as? String) ?? ""].joined(separator: " ")
        XCTAssertTrue(named.contains("Movies"), "the grid is Movies', not that of \(named)")
        XCTAssertTrue(selected("nav.library.Movies"), "Movies' row is highlighted")
        XCTAssertFalse(selected("nav.library.Shows"), "Shows' row isn't highlighted")
    }

    /// Whether the sidebar row `id` names is the selected one (on the Mac the row's button, which the list's own
    /// selection never is).
    private func selected(_ id: String) -> Bool {
        element(id).isSelected
    }

    /// A tab's name as VoiceOver reads it: the bar button's label, or on the Mac the profile's menu button's title or
    /// the sidebar row's text (its value); the profile's value says whether it is offline.
    private func name(of tab: XCUIElement) -> String {
        #if os(macOS)
        if !tab.label.isEmpty { return tab.label }
        if !tab.title.isEmpty { return tab.title }
        return tab.value as? String ?? ""
        #else
        tab.label
        #endif
    }
    #endif

    /// Settings' profile row, the running profile's item where the chrome has none (Apple TV, iPad's bar without its
    /// sidebar): offline it carries the offline mark (it reads as offline) and asks, under Offline, Reconnect (which tries
    /// and says how that went) or Switch Profile; back online the mark goes.
    func testSettingsProfileRowReconnectsOffline() throws {
        try launch("settings")
        let row = require("settings.profile.switch", timeout: 60, "Settings' profile row")
        let announcements = require("app.announcements", "the announcements probe")
        goOffline()
        if !waitUntil(10, { row.value as? String == "Offline" }) { fail("Settings' profile row doesn't read as offline") }
        shot("settings offline")
        #if os(tvOS)
        // The focus starts on the rows under it, and takes the form's row around the button.
        let rowFocused = {
            let focused = self.app.descendants(matching: .any).matching(NSPredicate(format: "hasFocus == true")).firstMatch
            guard let here = try? focused.snapshot(), let target = try? row.snapshot() else { return false }
            return here.frame.insetBy(dx: -4, dy: -4).contains(target.frame)
        }
        for _ in 0..<4 where !rowFocused() {
            XCUIRemote.shared.press(.up)
            // Paces the presses so the focus engine takes each one.
            sleep(1)
        }
        XCTAssertTrue(rowFocused(), "the profile row takes the focus")
        XCUIRemote.shared.press(.select)
        let reconnect = require("offline.reconnect", timeout: 10, "the row's Reconnect")
        _ = waitUntil(5) { reconnect.hasFocus }
        shot("settings profile menu offline")
        #elseif os(macOS)
        row.click()
        // Lets the menu open.
        sleep(1)
        shotOfMenu("settings profile menu offline")
        #else
        row.tap()
        require("offline.reconnect", timeout: 10, "the row's Reconnect")
        shotOfMenu("settings profile menu offline")
        #endif
        let before = announcements.label
        #if os(tvOS)
        XCUIRemote.shared.press(.select)
        #elseif os(macOS)
        app.typeText("Reconnect")
        app.typeKey(.return, modifierFlags: [])
        #else
        element("offline.reconnect").tap()
        #endif
        if !waitUntil(60, { announcements.label != before }) { fail("Reconnect says nothing of how it went") }
        goOnline()
        if !waitUntil(10, { row.value as? String != "Offline" }) { fail("Settings' profile row still reads as offline back online") }
        shot("settings online again")
    }

    #if os(tvOS)
    /// The tab bar holds the shell's tabs alone, its selection on the tab shown, through offline and back: on Settings,
    /// offline the bar holds Settings alone (Apple TV has no Downloads), selected, and nothing else; back online every
    /// tab is back and Settings, still shown, is the selected one.
    func testTabBarFollowsTheShownTabThroughOffline() throws {
        try launch("settings")
        require("settings.screen", timeout: 60, "Settings")
        _ = waitUntil(20) { self.tabBar().selected == ["nav.settings"] }
        let online = tabBar()
        XCTAssertTrue(online.tabs.contains("nav.home"), "Home's tab online, in \(online.tabs)")
        XCTAssertEqual(online.selected, ["nav.settings"], "Settings' tab selected online")
        goOffline()
        requireTabBar(tabs: ["nav.settings"], "offline")
        shot("tab bar offline")
        goOnline()
        requireTabBar(tabs: online.tabs, "back online")
        shot("tab bar online again")
    }

    /// The tab bar's tabs (its buttons' identifiers, leading to trailing; a button without a name as "unnamed") and the
    /// tab each selection pill in it sits behind ("none" for a pill behind no tab).
    private func tabBar() -> (tabs: [String], selected: [String]) {
        guard let bar = try? app.tabBars.firstMatch.snapshot() else { return ([], []) }
        var buttons: [XCUIElementSnapshot] = [], pills: [CGRect] = []
        func walk(_ element: XCUIElementSnapshot) {
            if element.elementType == .button {
                buttons.append(element)
            } else if element.elementType == .other, element.frame.height < bar.frame.height - 4 {
                pills.append(element.frame)
            }
            element.children.forEach(walk)
        }
        walk(bar)
        let tabs = buttons.map { $0.label.isEmpty ? "unnamed" : $0.identifier }
        let selected = pills.map { pill in
            buttons.first { pill.contains(CGPoint(x: $0.frame.midX, y: $0.frame.midY)) }?.identifier ?? "none"
        }
        return (tabs, selected)
    }

    /// The tab bar holds `tabs` and one selection pill, behind Settings' tab (`tabBar`).
    private func requireTabBar(tabs: [String], _ when: String) {
        _ = waitUntil(10) { let bar = self.tabBar(); return bar.tabs == tabs && bar.selected == ["nav.settings"] }
        let bar = tabBar()
        XCTAssertEqual(bar.tabs, tabs, "the tab bar's tabs \(when)")
        XCTAssertEqual(bar.selected, ["nav.settings"], "the tab bar's selection, behind Settings' tab alone, \(when)")
    }

    /// Over a screen on Home, Menu pops the screen and stays in the app; at Home's root it leaves.
    func testMenuOverAScreenPopsIt() throws {
        try launch()
        require("home.screen", timeout: 60, "Home")
        // Home's rows settle and take the focus as its content comes.
        sleep(4)
        // Below Continue Watching (whose cards play) and Home's shortcuts, a hub's card opens its detail.
        XCUIRemote.shared.press(.down)
        // Paces the presses so the focus engine takes each one.
        sleep(1)
        XCUIRemote.shared.press(.down)
        sleep(1)
        XCUIRemote.shared.press(.select)
        require("detail.play", timeout: 30, "the card's detail")
        _ = waitUntil(5) { !app.tabBars.firstMatch.isHittable }
        XCTAssertFalse(app.tabBars.firstMatch.isHittable, "a pushed detail hides the tab bar")
        shot("detail without tab bar")
        XCUIRemote.shared.press(.menu)
        _ = waitUntil(5) { !element("detail.play").exists }
        XCTAssertEqual(app.state, .runningForeground, "Menu over the detail stays in the app")
        XCTAssertFalse(element("detail.play").exists, "and pops the detail")
        require("home.screen", "Home")
        for _ in 0..<2 where app.state == .runningForeground {
            // Paces the presses so each Menu lands after the last one's transition.
            sleep(2)
            XCUIRemote.shared.press(.menu)
        }
        if !app.wait(for: .runningBackground, timeout: 10) { fail("Menu at Home's root didn't leave for the home screen") }
    }

    #else
    /// `element` shows whole on the screen, clear of the status bar at the window's top and of its foot; beside iOS
    /// 27.1's vertical bar (`besideVerticalBar`), whose column holds the status bar, from the window's top.
    private func onScreen(_ element: XCUIElement) -> Bool {
        guard element.exists else { return false }
        let frame = element.frame, window = app.windows.firstMatch.frame
        #if os(iOS)
        let top: CGFloat = besideVerticalBar.width < window.width ? 0 : 40
        #else
        let top: CGFloat = 40
        #endif
        return !frame.isEmpty && CGRect(x: window.minX, y: window.minY + top, width: window.width, height: window.height - top - 40).contains(frame)
    }

    #if os(iOS)
    /// The tabs in the bar: iPhone's tab bar's buttons, or the tabs in iOS 27.1's vertical bar, which holds them in a
    /// toolbar of the window's rather than a tab bar (the iPhone Duo).
    private var barTabCount: Int {
        if app.tabBars.firstMatch.exists { return app.tabBars.buttons.count }
        return app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'nav.'")).count
    }

    /// From iOS 26 Search ends the bar, past the profile's tab: iPhone's round button at its trailing end, the last tab
    /// down iOS 27.1's vertical bar.
    private func requireSearchPastProfile(_ when: String) {
        guard #available(iOS 26, *) else { return }
        let search = element("nav.search").frame, profile = element("nav.profile").frame
        if besideVerticalBar.width < app.windows.firstMatch.frame.width {
            XCTAssertGreaterThan(search.midY, profile.midY, "Search is the vertical bar's last tab, under the profile's \(when)")
        } else {
            XCTAssertGreaterThan(search.minX, profile.maxX, "Search is the round button past the profile's tab \(when)")
        }
    }
    #endif

    /// A destination of the chrome picked: its tab, or its row in the Mac's sidebar; Settings on iPhone and the Mac from
    /// the profile's menu. On iPhone Search's keyboard covers the tab bar: dragged away first. On iPad, Search's field
    /// takes the focus as it shows and the keyboard comes up, so XCTest stops waiting for the app's animations from then
    /// on (`waitForAnimations`).
    private func pick(_ id: String) {
        #if os(macOS)
        if id == "nav.settings" {
            pickSettings()
            sleep(1)
            return
        }
        #endif
        #if os(iOS)
        // On Search, a tap off the field (its empty prompt) puts the keyboard away, as in the system's apps.
        if element("search.screen").exists, app.keyboards.count > 0 {
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.35)).tap()
            _ = waitUntil(3) { app.keyboards.count == 0 }
        }
        // iPhone's Settings is in the profile's tab's menu.
        if id == "nav.settings", phone {
            hit(element("nav.profile"))
            menuEntry("Settings").tap()
            sleep(1)
            return
        }
        if id == "nav.search", UIDevice.current.userInterfaceIdiom == .pad { waitForAnimations(false) }
        #endif
        hit(element(id))
    }

    private func hit(_ target: XCUIElement) {
        #if os(macOS)
        target.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).click()
        #else
        target.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        #endif
        // Paces the taps on the chrome so each lands after the last one's transition.
        sleep(1)
    }

    private func scrollDown() {
        #if os(macOS)
        element("home.screen").scroll(byDeltaX: 0, deltaY: -400)
        #else
        // On the window: a gesture not aimed at an element can miss the app on the iPhone Duo, whose screens are two.
        app.windows.firstMatch.swipeUp()
        #endif
        // Lets the scroll come to rest before what's on screen is read.
        sleep(1)
    }
    #endif
}
