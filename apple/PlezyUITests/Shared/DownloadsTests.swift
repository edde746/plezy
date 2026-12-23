#if !os(tvOS)
import XCTest

/// Downloads on iPhone, iPad and the Mac (Apple TV has none), each step kept as a screenshot of the result bundle:
/// - the Downloads destination of a `--dev` session with nothing downloaded: Manage's empty tree, the content
///   tabs' empty states (picked from the header row's `downloads.tab` menu), the Movies grouping menu and the Active
///   sync rules screen;
/// - Downloads opened as the app starts signed in to a server: titled, it answers its menus, and iPad's and the Mac's
///   sidebar has its row; Home's Downloads chip opens it (on iPhone its tab, in the bar from the start, selected then);
///   Libraries' view menu lists no Downloads; a session started offline lands on it;
/// - a movie and a season downloaded from the test Jellyfin server (`--dev-download`; `_` stands for a space in its
///   titles) shown completed in Manage's tree, the show opened down to its episodes, and in the Movies and TV Shows
///   tabs (TV Shows also grouped by Episodes), whose filters Cancel drops and Apply applies; then the device offline (the
///   session's `offline` switch: the network reported gone and every request of the app failing) with its downloads
///   still there, its episodes, and back online;
/// - an album downloaded, its header in the Music tab opening its screen;
/// - a codec sample downloaded, then played offline, its timeline previewed from the thumbnails saved with it (iPhone,
///   iPad);
/// - Settings' Downloads section: the Mac's location row and its dialog, no location row on iPhone and iPad.
final class DownloadsTests: PlezyUITestCase {
    /// The movie (a 30-s film) and the season (three episodes) the download test takes from the dev server.
    private let movie = "Maestro Movie"
    private let show = "Maestro Show"
    private let season = "Season 1"

    /// Waits for the Downloads screen; on the Mac brings its window to the front, which then takes the clicks, and shows
    /// its sidebar where the window came back with it collapsed (the running profile, offline's menu, sits at its foot).
    private func opened() {
        require("downloads.screen", timeout: 60, "the Downloads screen")
        #if os(macOS)
        app.activate()
        let show = app.buttons.matching(NSPredicate(format: "label == 'Show Sidebar'")).firstMatch
        if show.exists {
            show.click()
            require("nav.home", timeout: 10, "the sidebar")
        }
        #endif
    }

    func testDownloadsScreen() {
        launchDev(arguments: ["--dev-open", "downloads"])
        opened()
        require("downloads.tree.empty", "Manage's empty tree")
        shot("downloads manage empty")
        #if os(iOS)
        // The header row's glass menus (the tab, its filters) each read as one named button.
        requireSpokenNames(in: element("downloads.screen"), "Downloads")
        #endif

        show("TV Shows")
        require("downloads.empty", "TV Shows' empty state")
        shot("downloads tv shows empty")

        show("Movies")
        require("downloads.empty", "Movies' empty state")
        let tab = require("downloads.tab", "the Downloads tab menu"), grouping = require("downloads.grouping", "the grouping menu")
        XCTAssertLessThanOrEqual(tab.frame.maxX, grouping.frame.minX + 1, "the tab menu's frame \(tab.frame) ends before the grouping menu's \(grouping.frame)")
        press(grouping)
        let groupingOption = option("downloads.grouping")
        if !groupingOption.exists(within: 5) { fail("the grouping menu's options") }
        // Lets the menu's opening animation finish before the screenshot.
        Thread.sleep(forTimeInterval: 1)
        shot("downloads movies grouping")
        dismissMenu()
        if !groupingOption.waitForNonExistence(timeout: 5) { fail("the grouping menu stays open") }

        show("Music")
        require("downloads.empty", "Music's empty state")
        shot("downloads music empty")

        press(element("downloads.syncRules"))
        require("syncRules.empty", "the empty sync rules")
        shot("downloads sync rules empty")
    }

    /// Downloads asked for as the app starts signed in to a server: the screen shows, its header row under no title,
    /// and answers its menus; iPad's and the Mac's sidebar has its row, after Home and before Search, highlighted.
    func testOpensOverTheServersLibraries() {
        #if os(iOS)
        let pad = UIDevice.current.userInterfaceIdiom == .pad
        if pad {
            // Landscape, where the kept sidebar sits beside the screen.
            turn(to: .landscapeLeft)
            addTeardownBlock { self.turn(to: .portrait) }
        }
        #else
        let pad = true
        #endif
        launchDev(
            settings: pad ? ["always_keep_sidebar_open=true"] : [],
            arguments: ["--dev-open", "downloads", "--dev-server", Self.testServer]
        )
        opened()
        XCTAssertFalse(element("downloads.title").exists, "the page's header row starts with its view menu, under no title")
        require("downloads.tab", "the Downloads tab menu")
        require("downloads.tree.empty", "Manage's empty tree")
        if pad {
            let row = require("nav.downloads", timeout: 30, "the sidebar's Downloads row")
            // The sidebar lists its rows again as the session's libraries come in: its selection and its rows' places
            // are read once they have settled.
            if !waitUntil(10, { row.isSelected }) { fail("Downloads' row isn't highlighted") }
            let home = require("nav.home", timeout: 10, "the sidebar's Home row")
            let search = require("nav.search", timeout: 10, "the sidebar's Search row")
            let ordered = waitUntil(10) { home.frame.minY < row.frame.minY && row.frame.minY < search.frame.minY }
            if !ordered { fail("Downloads' row isn't between Home's and Search's: \(home.frame), \(row.frame), \(search.frame)") }
            // Lets the sidebar's highlight settle before the shot.
            Thread.sleep(forTimeInterval: 1)
            shot("downloads sidebar")
        }
        show("Movies")
        require("downloads.empty", "Movies' empty state")
    }

    /// Libraries' view menu lists the library's tabs alone: Downloads is a destination of its own.
    func testLibrariesViewMenuHasNoDownloads() {
        launchDev(arguments: ["--dev-open", "libraries", "--dev-server", Self.testServer])
        require("libraries.screen", timeout: 60, "Libraries")
        let steps = LibrarySteps(test: self)
        steps.pickLibrary("Movies")
        require("libraries.view", timeout: 30, "the view menu")
        steps.openFilterMenu("libraries.view")
        let options = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'libraries.view.option.'"))
        if !options.firstMatch.exists(within: 10) { fail("the view menu's options") }
        let labels = (0..<options.count).compactMap { try? options.element(boundBy: $0).snapshot() }
            .map { $0.title.isEmpty ? $0.label : $0.title }
        XCTAssertFalse(labels.contains { $0.hasPrefix("Downloads") }, "the view menu lists Downloads: \(labels)")
        steps.dismissMenu()
    }

    /// A session started offline shows Downloads, the first of the destinations that show (Downloads, Settings).
    func testOfflineStartLandsOnDownloads() {
        launchDev(settings: ["offline=true"])
        opened()
        XCTAssertFalse(element("nav.home").exists, "no Home offline")
        XCTAssertFalse(element("nav.libraries").exists, "no Libraries offline")
        // Lets the offline chrome settle before the shot.
        Thread.sleep(forTimeInterval: 1)
        shot("downloads offline start")
    }

    /// Settings → Downloads: on the Mac the location row opens its dialog (Select folder, Cancel); iPhone and iPad keep
    /// downloads in the app's container and show no location row, only the section's switches.
    func testLocationSettings() {
        launchDev(arguments: ["--dev-open", "settings"])
        require("settings.screen", timeout: 60, "Settings")
        let autoRemove = element("settings.row.auto_remove_watched_downloads")
        for _ in 0..<8 where !autoRemove.isHittable {
            #if os(macOS)
            app.windows.firstMatch.scroll(byDeltaX: 0, deltaY: -300)
            #else
            app.swipeUp()
            #endif
        }
        require("settings.row.auto_remove_watched_downloads", "Downloads' Auto-remove watched downloads")
        shot("settings downloads")
        #if os(macOS)
        press(require("settings.row.download_location", "Downloads' location row"))
        require("settings.downloads.location.select", "the location dialog's Select folder")
        shot("settings downloads location dialog")
        let cancel = require("settings.downloads.location.cancel", "the location dialog's Cancel")
        press(cancel)
        if !cancel.waitForNonExistence(timeout: 5) { fail("the location dialog stays after its Cancel") }
        if element("settings.row.download_on_wifi_only").exists { fail("the Mac, which has no cellular data, shows Download on Wi-Fi only") }
        #else
        require("settings.row.download_on_wifi_only", "Downloads' Download on Wi-Fi only")
        if element("settings.row.download_location").exists { fail("iPhone and iPad show a download location row") }
        #endif
    }

    func testDownloadedThenOffline() {
        launchDev(arguments: [
            "--dev-open", "downloads",
            "--dev-server", Self.testServer,
            "--dev-download", movie.replacingOccurrences(of: " ", with: "_"),
            "--dev-download", "\(show)/\(season)".replacingOccurrences(of: " ", with: "_"),
        ])
        opened()

        let movieRow = row(movie)
        if !movieRow.exists(within: 180) { fail("no Manage row of \(movie) after 180 s") }
        let showRow = row(show)
        if !showRow.exists(within: 180) { fail("no Manage row of \(show) after 180 s") }
        // A completed download offers Delete; one still running offers Pause or Cancel.
        if !waitUntil(300, every: 5, { offers(movieRow, "delete") }) { fail("\(movie) didn't complete within 300 s") }
        if !waitUntil(600, every: 5, { !offers(showRow, "pauseAll") }) { fail("\(show) was still downloading after 600 s") }
        shot("downloads manage completed")
        // A film's row, one line of title, is as tall as a show's, its title over its summary.
        XCTAssertEqual(movieRow.frame.height, showRow.frame.height, accuracy: 1, "\(movie)'s row \(movieRow.frame.size) is as tall as \(show)'s \(showRow.frame.size)")

        press(showRow)
        let seasonRow = row(season)
        if !seasonRow.exists(within: 10) { fail("\(show) opened no \(season) row") }
        press(seasonRow)
        let episodes = app.descendants(matching: .any)
            .matching(NSPredicate(format: "identifier BEGINSWITH 'downloads.row.' AND identifier ENDSWITH '.menu'"))
        if !waitUntil(10, { episodes.count >= 4 }) { fail("\(show)'s season opened no episodes") }
        shot("downloads manage show open")

        show("TV Shows")
        require("downloads.items", "the TV Shows tab's titles")
        // The titles' artwork comes over the network before the screenshot; nothing signals it.
        Thread.sleep(forTimeInterval: 2)
        shot("downloads tv shows")

        // The Episodes grouping: each episode on its own still, as the library's episode lists show it.
        pickGrouping("Episodes")
        Thread.sleep(forTimeInterval: 2)
        shot("downloads episodes")

        show("Movies")
        require("downloads.items", "the Movies tab's titles")
        // The titles' artwork comes over the network before the screenshot; nothing signals it.
        Thread.sleep(forTimeInterval: 2)
        shot("downloads movies")

        // Unwatched set to No (watched movies only): stepped Any → Yes → No, on the Mac picked from its menu; Clear all
        // shows while a filter is on. Mac: the popover stages the edit until it closes; Escape on the Library page steps
        // back to the fields, then closes.
        press(require("downloads.filters", "the Filters capsule"))
        let sheet = require("downloads.filtersSheet", "the filters sheet")
        let unwatched = require("downloads.filters.unwatched", "the filters' Unwatched")
        press(unwatched)
        #if os(macOS)
        let no = app.menuItems["No"]
        if !no.exists(within: 5) { fail("the Unwatched menu has no No") }
        no.click()
        if !waitUntil(5, { (unwatched.value as? String) == "No" }) { fail("the Unwatched menu didn't pick No") }
        #else
        press(unwatched)
        // Let the stepped filter and the sheet settle before the screenshot.
        Thread.sleep(forTimeInterval: 1)
        shot("downloads movies filters edited")
        press(require("downloads.filters.library", "the filters' Library"))
        require("downloads.filters.all", "the Library page's All")
        Thread.sleep(forTimeInterval: 1)
        shot("downloads movies filters library page")
        app.navigationBars.buttons.firstMatch.tap()
        // Cancel drops the edits; the tab behind the sheet hasn't changed.
        press(require("downloads.filters.cancel", "the filters' Cancel"))
        if !sheet.waitForNonExistence(timeout: 5) { fail("the filters sheet stays after Cancel") }
        if element("downloads.filters").label.contains("1") { fail("Cancel applied the Unwatched filter") }
        press(element("downloads.filters"))
        press(require("downloads.filters.unwatched", "the filters' Unwatched"))
        press(unwatched)
        #endif
        let clearAll = require("downloads.filters.clearAll", "the filters' Clear all")
        // Lets the stepped filter and the sheet settle before the screenshot.
        Thread.sleep(forTimeInterval: 1)
        shot("downloads movies filters")
        #if os(macOS)
        press(require("downloads.filters.library", "the filters' Library"))
        require("downloads.filters.all", "the Library page's All")
        Thread.sleep(forTimeInterval: 1)
        shot("downloads movies filters library page")
        app.typeKey(.escape, modifierFlags: [])
        if !unwatched.exists(within: 5) { fail("Escape on the Library page didn't step back to the fields") }
        if !sheet.exists { fail("Escape on the Library page closed the popover") }
        #endif
        closeSheet()
        if !sheet.waitForNonExistence(timeout: 5) { fail("the filters sheet stays after closing") }
        if !waitUntil(5, { element("downloads.filters").label.contains("1") }) { fail("the Unwatched filter didn't apply") }
        shot("downloads movies filtered")
        press(require("downloads.filters", "the Filters capsule"))
        press(require("downloads.filters.clearAll", "the filters' Clear all"))
        #if os(macOS)
        // The popover's Clear all stays, disabled while nothing is set.
        if !waitUntil(5, { !clearAll.isEnabled }) { fail("Clear all stays enabled after clearing the filters") }
        #else
        if !clearAll.waitForNonExistence(timeout: 5) { fail("Clear all stays after clearing the filters") }
        #endif
        #if os(macOS)
        // A click outside the popover closes it too.
        app.windows.firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.8, dy: 0.8)).click()
        #else
        closeSheet()
        #endif
        if !sheet.waitForNonExistence(timeout: 5) { fail("the filters sheet stays after closing") }
        if !waitUntil(5, { !element("downloads.filters").label.contains("1") }) { fail("Clear all didn't apply") }
        #if os(macOS)
        checkTabSwitchUnderFilters()
        #endif

        goOffline()
        reconnectFromProfileMenu()
        shot("downloads offline")
        show("TV Shows")
        require("downloads.items", "the TV Shows tab's episodes offline")
        Thread.sleep(forTimeInterval: 2)
        shot("downloads episodes offline")
        goOnline()
        // The page reloads over the network before the screenshot; nothing signals it.
        Thread.sleep(forTimeInterval: 2)
        shot("downloads online again")
    }

    /// A downloaded album in the Music tab, its header over its tracks: the header opens the album's screen.
    func testDownloadedAlbumOpensItsScreen() {
        let album = "Sine Album"
        launchDev(arguments: [
            "--dev-open", "downloads",
            "--dev-server", Self.testServer,
            "--dev-download", album.replacingOccurrences(of: " ", with: "_"),
        ])
        opened()
        let albumRow = row(album)
        if !albumRow.exists(within: 180) { fail("no Manage row of \(album) after 180 s") }
        if !waitUntil(300, every: 5, { !offers(albumRow, "pauseAll") }) { fail("\(album) was still downloading after 300 s") }
        show("Music")
        let header = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'downloads.album.'")).firstMatch
        if !header.exists(within: 10) { fail("the Music tab lists no \(album)") }
        // The album's artwork loads before the screenshot; nothing signals it.
        Thread.sleep(forTimeInterval: 2)
        shot("downloads music")
        press(header)
        require("music.album", timeout: 30, "\(album)'s screen")
        Thread.sleep(forTimeInterval: 2)
        shot("downloads album opened")
    }

    /// A downloaded movie's detail opened offline shows its downloaded poster, the server out of reach: the band above
    /// its title holds the poster's colour bars, not the grey placeholder.
    func testOfflineDetailShowsDownloadedArtwork() {
        launchDev(arguments: [
            "--dev-open", "downloads",
            "--dev-server", Self.testServer,
            "--dev-download", movie.replacingOccurrences(of: " ", with: "_"),
        ])
        opened()
        let movieRow = row(movie)
        if !movieRow.exists(within: 180) { fail("no Manage row of \(movie) after 180 s") }
        if !waitUntil(300, every: 5, { offers(movieRow, "delete") }) { fail("\(movie) didn't complete within 300 s") }
        goOffline()
        reconnectFromProfileMenu()
        show("Movies")
        let card = require("downloads.items", "the Movies tab's titles")
            .descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'card.'")).firstMatch
        if !card.exists(within: 10) { fail("the Movies tab lists no \(movie)") }
        #if os(macOS)
        // The card's own frame: the right-click catcher over it hides its activation point.
        card.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).click()
        #else
        card.tap()
        #endif
        let title = require("detail.title", timeout: 30, "\(movie)'s offline detail")
        _ = waitUntil(5) {
            self.colourfulShare(band: CGRect(
                x: self.element("detail.screen").frame.minX, y: title.frame.minY - 150,
                width: self.element("detail.screen").frame.width, height: 110
            )) > 0.04
        }
        shot("offline detail")
        let share = colourfulShare(band: CGRect(
            x: element("detail.screen").frame.minX, y: title.frame.minY - 150,
            width: element("detail.screen").frame.width, height: 110
        ))
        XCTAssertGreaterThan(share, 0.04, "the offline detail draws no downloaded poster above its title")
    }

    #if os(iOS)
    /// A download played offline previews its timeline from the thumbnails saved with it (the place at 40 %,
    /// `-timelinePreview`: a touch screen has no pointer to rest on the bar), the server out of reach. Shot for the eye:
    /// the sample's thumbnail over the controls.
    func testOfflineDownloadPreviewsItsTimeline() {
        let sample = "Codec H264 SDR"
        launchDev(arguments: [
            "--dev-open", "downloads",
            "--dev-server", Self.testServer,
            "--dev-download", sample.replacingOccurrences(of: " ", with: "_"),
            "-timelinePreview", "0.4",
        ])
        opened()
        let sampleRow = row(sample)
        if !sampleRow.exists(within: 180) { return fail("no Manage row of \(sample) after 180 s") }
        if !waitUntil(300, every: 5, { offers(sampleRow, "delete") }) { return fail("\(sample) didn't complete within 300 s") }
        goOffline()
        reconnectFromProfileMenu()
        show("Movies")
        let card = require("downloads.items", "the Movies tab's titles")
            .descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'card.'")).firstMatch
        if !card.exists(within: 10) { return fail("the Movies tab lists no \(sample)") }
        card.tap()
        press(require("detail.play", timeout: 30, "\(sample)'s offline Play"))
        // The player holds landscape on a phone: the device turned to match, so the shot comes out upright.
        if UIDevice.current.userInterfaceIdiom == .phone { turn(to: .landscapeLeft) }
        let video = require("player.video", timeout: 30, "the player opening offline")
        // The saved thumbnails load after the first frame; nothing signals them.
        sleep(3)
        if !element("player.bar.bottom").exists { video.tap() }
        if !element("player.bar.bottom").exists(within: 3) { return fail("no controls to show the preview over") }
        shot("offline timeline preview")
    }
    #endif

    /// The share (0–1) of strongly coloured pixels (the poster's colour bars; the page, its placeholder and its text
    /// are greys) in `band`, a rectangle of the app's screen (the Mac: its window) in points.
    private func colourfulShare(band: CGRect) -> Double {
        #if os(macOS)
        let window = app.windows.firstMatch
        let origin = window.frame.origin
        guard let image = window.screenshot().image.cgImage(forProposedRect: nil, context: nil, hints: nil) else { return -1 }
        let scale = CGFloat(image.width) / window.frame.width
        #else
        let origin = CGPoint.zero
        guard let image = app.screenshot().image.cgImage else { return -1 }
        let scale = CGFloat(image.width) / app.frame.width
        #endif
        let rect = CGRect(
            x: (band.minX - origin.x) * scale, y: (band.minY - origin.y) * scale, width: band.width * scale, height: band.height * scale
        )
        guard let crop = image.cropping(to: rect) else { return -1 }
        let width = 64, height = 16
        var pixels = [UInt8](repeating: 0, count: width * height * 4)
        let drawn = pixels.withUnsafeMutableBytes { buffer -> Bool in
            guard let context = CGContext(
                data: buffer.baseAddress, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width * 4,
                space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
            ) else { return false }
            context.draw(crop, in: CGRect(x: 0, y: 0, width: width, height: height))
            return true
        }
        guard drawn else { return -1 }
        var colourful = 0
        for pixel in 0..<(width * height) {
            let channels = pixels[(pixel * 4)..<(pixel * 4 + 3)]
            if Int(channels.max()!) - Int(channels.min()!) > 100 { colourful += 1 }
        }
        return Double(colourful) / Double(width * height)
    }

    /// Taps `element` on touch, clicks it on the Mac.

    /// The Manage tree's row titled `title`.
    private func row(_ title: String) -> XCUIElement {
        app.descendants(matching: .any)
            .matching(NSPredicate(format: "identifier BEGINSWITH 'downloads.row.' AND label CONTAINS %@", title))
            .firstMatch
    }

    /// Shows the Downloads tab `label` from the header row's menu.
    private func show(_ label: String) {
        press(require("downloads.tab", "the Downloads tab menu"))
        let entry = option("downloads.tab", label: label)
        if !entry.exists(within: 5) { fail("\(label) in the Downloads tab menu") }
        LibrarySteps(test: self).pressOption(entry)
    }

    /// Picks the grouping `label` from the header row's grouping menu.
    private func pickGrouping(_ label: String) {
        press(require("downloads.grouping", "the grouping menu"))
        let entry = option("downloads.grouping", label: label)
        if !entry.exists(within: 5) { fail("\(label) in the grouping menu") }
        LibrarySteps(test: self).pressOption(entry)
    }

    /// The filter menu `id`'s option whose label (a Mac menu item's title) starts with `label`, or any of its options.
    private func option(_ id: String, label: String? = nil) -> XCUIElement {
        LibrarySteps(test: self).option(id, label: label)
    }

    /// Closes an open menu without a pick: a tap below it, over the content (iOS; a tap on the status bar doesn't reach
    /// the menu's dimming), Escape (the Mac).
    private func dismissMenu() {
        #if os(macOS)
        app.typeKey(.escape, modifierFlags: [])
        #else
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.8)).tap()
        #endif
        // The menu's closing animation: a press during it lands on the menu; nothing generic signals its end.
        Thread.sleep(forTimeInterval: 1)
    }

    #if os(macOS)
    /// A controller's shoulder button changes the tab under the open popover, to another content tab and to Manage,
    /// which has no filters: the popover closes, and its edits are on the tab it opened on alone.
    private func checkTabSwitchUnderFilters() {
        for (tab, next) in [("Movies", "TV Shows"), ("TV Shows", "Manage")] {
            show(tab)
            press(require("downloads.filters", "\(tab)' Filters capsule"))
            press(require("downloads.filters.unwatched", "the filters' Unwatched"))
            let no = app.menuItems["No"]
            if !no.exists(within: 5) { fail("the Unwatched menu has no No") }
            no.click()
            if !waitUntil(5, { element("downloads.filters.unwatched").value as? String == "No" }) { fail("the Unwatched menu didn't pick No") }
            gamepad("press=leftShoulder")
            if !waitUntil(5, { element("downloads.tab").label.contains(next) }) { fail("the shoulder button didn't show \(next)") }
            let sheet = element("downloads.filtersSheet")
            if !sheet.waitForNonExistence(timeout: 5) { fail("\(tab)' filters stay over \(next)") }
            let filters = element("downloads.filters")
            if filters.exists && filters.label.contains("1") { fail("\(tab)' filters applied to \(next)") }
            gamepad("press=rightShoulder")
            if !waitUntil(5, { filters.exists && filters.label.contains("1") }) { fail("\(tab)' filters are lost with the tab") }
            if sheet.exists { fail("\(tab)' filters opened again") }
            press(filters)
            press(require("downloads.filters.clearAll", "the filters' Clear all"))
            closeSheet()
            if !waitUntil(5, { !filters.label.contains("1") }) { fail("Clear all didn't apply on \(tab)") }
        }
        gamepad("disconnect")
    }
    #endif

    /// Closes the open filters, applying them: Apply on iPhone and iPad, Escape on the Mac.
    private func closeSheet() {
        #if os(macOS)
        app.typeKey(.escape, modifierFlags: [])
        #else
        press(require("downloads.filters.apply", "the filters' Apply"))
        #endif
    }

    /// Whether the Manage row `row`'s ⋯ menu offers `action` (`delete`, `pauseAll`), the menu closed again.
    private func offers(_ row: XCUIElement, _ action: String) -> Bool {
        press(element("\(row.identifier).menu"))
        let offered = element("\(row.identifier).\(action)").exists(within: 2)
        dismissMenu()
        return offered
    }
}
#endif
