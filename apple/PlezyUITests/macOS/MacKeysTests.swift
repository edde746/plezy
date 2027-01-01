import AppKit
import XCTest

/// The arrows and Return through the Mac's pages, with the system's keyboard navigation (System Settings → Keyboard) on
/// or off, as the Mac has it: each test holds for both, but where it names one.
final class MacKeysTests: PlezyUITestCase {
    /// Right and Return in the sidebar go into the page, the arrows between its cards and shelves, which scroll into view;
    /// Return opens the card, Escape comes back onto it, and Left past the first card goes back to the sidebar.
    func testArrowsOnHome() {
        launchDev(arguments: ["--dev-server", Self.testServer])
        openInSidebar("nav.home", screen: "home.screen")
        let first = into("Home")
        press(.rightArrow)
        let second = keyboardFocus
        if second == first || !second.hasPrefix("card.") { return fail("Right from \(first) moves focus to \(second)") }
        shot("home focus")
        press(.leftArrow)
        if keyboardFocus != first { fail("Left from \(second) moves focus to \(keyboardFocus), not back to \(first)") }
        press(.leftArrow)
        if keyboardFocus != "AXOutline" { return fail("Left from the first card moves focus to \(keyboardFocus), not the sidebar") }
        press(.return)
        if keyboardFocus != first { fail("Return in the sidebar moves focus to \(keyboardFocus), not the card that had it, \(first)") }

        var lower = first
        for _ in 0..<5 { press(.downArrow) }
        lower = keyboardFocus
        let window = app.windows.firstMatch.frame.insetBy(dx: 0, dy: 24)
        if lower == first || !lower.hasPrefix("card.") { return fail("Down moves focus from \(first) to \(lower)") }
        if !waitUntil(5, { window.contains(self.element(lower).frame) }) {
            fail("Down's \(lower) at \(element(lower).frame) isn't well inside the window: the page didn't scroll to it")
        }
        press(.return)
        require("detail.screen", timeout: 30, "Return opens \(lower)")
        // Lets the page's push finish before Escape.
        sleep(2)
        press(.escape)
        if !waitUntil(10, { self.keyboardFocus == lower }) { return fail("Escape leaves focus on \(keyboardFocus), not on \(lower)") }
        press(.upArrow)
        if keyboardFocus == lower { fail("Up after Escape leaves focus on \(lower)") }
    }

    /// In a library's grid an arrow goes to the card beside or under the focused one; in its list to the row under it.
    func testArrowsInALibrary() {
        launchDev(arguments: ["--dev-server", Self.testServer])
        openInSidebar("nav.library.Movies", screen: "libraries.grid")
        let first = into("Movies")
        let from = element(first).frame
        press(.rightArrow)
        let beside = element(keyboardFocus).frame
        if !(beside.minX >= from.maxX - 1 && abs(beside.midY - from.midY) < 2) { fail("Right from \(from) moves focus to \(keyboardFocus) at \(beside)") }
        press(.downArrow)
        let under = element(keyboardFocus).frame
        if !(under.minY >= beside.maxY - 1 && abs(under.midX - beside.midX) < 2) { fail("Down from \(beside) moves focus to \(keyboardFocus) at \(under)") }
        shot("library focus")
        press(.leftArrow)
        press(.upArrow)
        if keyboardFocus != first { fail("Left and Up move focus to \(keyboardFocus), not back to \(first)") }
        press(.leftArrow)
        if keyboardFocus != "AXOutline" { fail("Left from the first column moves focus to \(keyboardFocus), not the sidebar") }

        launchDev(settings: ["view_mode=list"], arguments: ["--dev-server", Self.testServer])
        openInSidebar("nav.library.Movies", screen: "libraries.screen")
        let row = into("Movies as a list")
        press(.downArrow)
        if element(keyboardFocus).frame.minY < element(row).frame.maxY - 1 { fail("Down from \(row) moves focus to \(keyboardFocus)") }
        press(.return)
        require("detail.screen", timeout: 30, "Return opens the row")
    }

    /// On a show's page the first arrow focuses Play, Right goes along the buttons (Return opens ⋯'s menu) and on to the
    /// episodes, where Down goes from one to the next; Left comes back to the buttons.
    func testArrowsOnAShowsPage() {
        launchDev(arguments: ["--dev-server", Self.testServer])
        openInSidebar("nav.library.Shows", screen: "libraries.grid")
        _ = into("Shows")
        press(.rightArrow)
        press(.return)
        require("detail.play", timeout: 30, "Return opens the show")
        require("detail.episodes", timeout: 30, "the show's episodes")
        sleep(2)
        press(.downArrow)
        if keyboardFocus != "detail.play" { return fail("the page's first arrow focuses \(keyboardFocus), not Play") }
        shot("show play focus")
        for _ in 0..<8 where keyboardFocus != "detail.more" { press(.rightArrow) }
        if keyboardFocus != "detail.more" { return fail("Right never reaches ⋯: focus on \(keyboardFocus)") }
        press(.return)
        let entry = app.menuItems.matching(NSPredicate(format: "identifier BEGINSWITH 'menu.'")).firstMatch
        if !entry.exists(within: 5) { fail("Return on ⋯ opens no menu") }
        app.typeKey(.escape, modifierFlags: [])
        sleep(1)
        press(.rightArrow)
        let episode = keyboardFocus
        if !episode.hasPrefix("detail.episode.") { return fail("Right from ⋯ moves focus to \(episode), not an episode") }
        press(.downArrow)
        let next = keyboardFocus
        if next == episode || !next.hasPrefix("detail.episode.") { fail("Down from \(episode) moves focus to \(next)") }
        shot("show episode focus")
        press(.upArrow)
        press(.leftArrow)
        if !["detail.more", "detail.watched"].contains(keyboardFocus) { fail("Left from the episodes moves focus to \(keyboardFocus)") }
    }

    /// Settings' rows: Return opens a page and turns a switch, and Escape goes back onto the row.
    func testArrowsInSettings() {
        launchDev(arguments: ["--dev-open", "settings", "--dev-server", Self.testServer])
        require("settings.screen", timeout: 60, "Settings")
        sleep(3)
        for _ in 0..<8 where keyboardFocus != "settings.row.general" { press(.downArrow) }
        if keyboardFocus != "settings.row.general" { return fail("Down never reaches General: focus on \(keyboardFocus)") }
        press(.return)
        let toggle = require("settings.row.start_in_fullscreen", timeout: 10, "General's switch")
        sleep(1)
        press(.downArrow)
        if keyboardFocus != "settings.row.language" { fail("General's first arrow focuses \(keyboardFocus), not Language") }
        shot("settings focus")
        // With it on the system's pop-up buttons, above the switch, open on Down.
        if !NSApplication.shared.isFullKeyboardAccessEnabled {
            for _ in 0..<5 where keyboardFocus != "settings.row.start_in_fullscreen" { press(.downArrow) }
            if keyboardFocus != "settings.row.start_in_fullscreen" { return fail("Down never reaches the switch: focus on \(keyboardFocus)") }
            let was = "\(toggle.value ?? "")"
            press(.return)
            if !waitUntil(5, { "\(toggle.value ?? "")" != was }) { fail("Return leaves the switch at \(was)") }
        }
        press(.escape)
        if !waitUntil(10, { self.keyboardFocus == "settings.row.general" }) { fail("Escape leaves focus on \(keyboardFocus), not General") }
    }

    /// A click leaves no focus: on the page it takes the keys from the sidebar, whose next arrow stays on the page.
    func testAClickOnAPageTakesTheKeysFromTheSidebar() {
        launchDev(arguments: ["--dev-server", Self.testServer])
        openInSidebar("nav.library.Movies", screen: "libraries.grid")
        let card = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'card.'")).firstMatch
        if !card.exists(within: 30) { return fail("Movies lists no card") }
        card.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).click()
        require("detail.screen", timeout: 30, "the clicked film")
        sleep(2)
        press(.downArrow)
        if !element("detail.screen").exists { return fail("Down on a film opened by a click left its page") }
        if keyboardFocus != "detail.play" { fail("Down on a film opened by a click focuses \(keyboardFocus), not Play") }
        shot("film play focus")
    }

    /// With the system's keyboard navigation off a click takes the arrows' focus away with its ring, and Tab goes to the
    /// sidebar, not from button to button.
    func testClicksAndTabKeepTheirWaysWithNavigationOff() throws {
        try XCTSkipIf(NSApplication.shared.isFullKeyboardAccessEnabled, "the Mac's keyboard navigation is on")
        launchDev(arguments: ["--dev-server", Self.testServer])
        openInSidebar("nav.home", screen: "home.screen")
        _ = into("Home")
        // The page's foot, under its cards.
        app.windows.firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.6, dy: 0.985)).click()
        if !waitUntil(3, { !self.keyboardFocus.hasPrefix("card.") }) { fail("a click leaves focus on \(keyboardFocus)") }
        press(.downArrow)
        if !keyboardFocus.hasPrefix("card.") { fail("an arrow after the click focuses \(keyboardFocus), no card") }
        press(.tab)
        if keyboardFocus != "AXOutline" { fail("Tab from a card moves focus to \(keyboardFocus), not the sidebar") }
    }

    // MARK: - Steps

    private func openInSidebar(_ id: String, screen: String) {
        let row = require(id, timeout: 60, "the sidebar's \(id)")
        // The sidebar and the page settle as the session's content comes.
        sleep(3)
        row.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).click()
        require(screen, timeout: 30, "\(screen) after a click on \(id)")
        sleep(3)
    }

    /// Right from the sidebar: the card it focuses.
    private func into(_ page: String) -> String {
        press(.rightArrow)
        let card = keyboardFocus
        if !card.hasPrefix("card.") { fail("Right in the sidebar moves focus to \(card), not to a card of \(page)") }
        return card
    }

    /// Presses a key and gives the focus probe, which looks four times a second, time to see what it did.
    private func press(_ key: XCUIKeyboardKey) {
        app.typeKey(key, modifierFlags: [])
        Thread.sleep(forTimeInterval: 0.9)
    }
}
