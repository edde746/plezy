import AppKit
import XCTest

/// The player's top row and the window's buttons take the pointer's clicks, in a window and in full screen, against the
/// server `PLEZY_DEV_SERVER` names (the default seeded Jellyfin): a show's episode played from its detail, Cast opens
/// the device picker, Picture in Picture takes the video into the system's window and back, Back closes the player.
/// In a window the green button puts the window in full screen. In full screen (entered at Home, before the player
/// opens) the title bar the pointer brings down at the screen's top edge takes the click on its green button, and so
/// does the title row's copy of it; each leaves full screen. A double click on the video enters full screen and a
/// second leaves it. Each control is hovered a moment before the click, as the pointer reaches it.
final class PlayerWindowClicksTests: PlezyUITestCase {

    func testTopButtonsActInAWindow() throws {
        launchDev(arguments: ["--dev-server", Self.testServer])
        require("home.screen", timeout: 60, "Home")
        let window = app.windows.firstMatch.frame
        openEpisode()
        pause()
        shot("window player")
        castAndPictureInPicture("in a window")
        // The window's green button, by its place: the title bar's buttons aren't in the element tree.
        raiseControls()
        pointerClick(at: CGPoint(x: window.minX + 62, y: window.minY + 16))
        if !waitUntil(10, { self.fullScreen }) { return fail("the green button over the player left the window as it was") }
        shot("window green to full screen", settled: true)
        app.typeKey("f", modifierFlags: [])
        if !waitUntil(10, { !self.fullScreen }) { return fail("F didn't take the window out of full screen") }
        sleep(2)
        closePlayer("in a window")
    }

    func testTopButtonsActInFullScreen() throws {
        launchDev(arguments: ["--dev-server", Self.testServer])
        require("home.screen", timeout: 60, "Home")
        let window = app.windows.firstMatch.frame
        pointerClick(at: CGPoint(x: window.minX + 62, y: window.minY + 16))
        if !waitUntil(10, { self.fullScreen }) { return fail("the green button at Home left the window as it was") }
        sleep(2)
        openEpisode()
        pause()
        shot("full screen player")
        castAndPictureInPicture("in full screen")
        // The title bar down from the screen's top edge over the player, and its green button under the menu bar, by
        // its place: AppKit leaves the full-screen title bar's buttons out of the element tree.
        raiseControls()
        let full = app.windows.firstMatch.frame
        pointer(at: CGPoint(x: full.midX, y: full.minY)).hover()
        sleep(2)
        shot("full screen title bar", of: XCUIScreen.main)
        pointerClick(at: CGPoint(x: full.minX + 62, y: full.minY + menuBarHeight + 16))
        if !waitUntil(10, { !self.fullScreen }) { return fail("the title bar's green button left the window in full screen") }
        enterFullScreenAgain()
        // The window's buttons in the title row (copies of the title bar's).
        raiseControls()
        pointerClick(at: CGPoint(x: full.minX + 62, y: full.minY + 16))
        if !waitUntil(10, { !self.fullScreen }) { return fail("the title row's green button left the window in full screen") }
        enterFullScreenAgain()
        closePlayer("in full screen")
    }

    func testADoubleClickOnTheVideoTogglesFullScreen() throws {
        launchDev(arguments: ["--dev-server", Self.testServer])
        require("home.screen", timeout: 60, "Home")
        openEpisode()
        // Above the middle, clear of the controls.
        element("player.video").coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.3)).doubleClick()
        if !waitUntil(10, { self.fullScreen }) { return fail("a double click on the video left the window as it was") }
        sleep(2)
        shot("double click to full screen")
        element("player.video").coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.3)).doubleClick()
        if !waitUntil(10, { !self.fullScreen }) { return fail("a double click on the video left the window in full screen") }
        sleep(2)
        pause()
        closePlayer("after the double clicks")
    }

    /// The mouse held on the video plays it at 2× until the button comes up, however long after the long-press time.
    func testAHoldOnTheVideoPlaysFasterUntilItLifts() throws {
        launchDev(arguments: ["--dev-server", Self.testServer])
        require("home.screen", timeout: 60, "Home")
        openEpisode()
        let gestures = element("player.gestures")
        let playhead = element("player.livePosition")
        func position() -> Double { Double(playhead.label.dropFirst("position=".count)) ?? 0 }
        let point = element("player.video").coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.3))
        let before = position()
        point.click(forDuration: 4, thenDragTo: point)
        if !waitUntil(10, { gestures.label.contains("holds=1") && gestures.label.contains("after=1.00") }) {
            return fail("the hold never ended: \(gestures.label)")
        }
        let played = position() - before
        shot("after the hold")
        XCTAssertTrue(gestures.label.contains("heldSpeed=2.00"), "the hold plays at 2×: \(gestures.label)")
        XCTAssertGreaterThan(played, 6, "2× lasted as long as the button was down: \(gestures.label)")
        pause()
        closePlayer("after the hold")
    }

    private func enterFullScreenAgain() {
        sleep(2)
        app.typeKey("f", modifierFlags: [])
        if !waitUntil(10, { self.fullScreen }) { return fail("F didn't put the window back in full screen") }
        sleep(2)
    }

    /// The menu bar's height on the main screen, which the full-screen title bar comes down under.
    private var menuBarHeight: CGFloat {
        guard let screen = NSScreen.main else { return 0 }
        return screen.frame.maxY - screen.visibleFrame.maxY
    }

    /// Shows' first show, its Play.
    private func openEpisode() {
        require("nav.library.Shows", timeout: 30, "the sidebar's Shows").click()
        let card = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'card.'")).firstMatch
        if !card.exists(within: 30) { return fail("Shows lists no card") }
        card.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).click()
        require("detail.play", timeout: 30, "the show's Play").click()
        require("player.video", timeout: 60, "the player")
        // The first frame comes; picture in picture waits for it.
        sleep(5)
    }

    /// Paused, the controls stay up: while the video plays they hide 3 s after the pointer rests, which on a busy machine
    /// comes between a control's hover and the click.
    private func pause() {
        app.typeKey(.space, modifierFlags: [])
        if !waitUntil(5, { self.element("player.playPause").label == "Play" }) { fail("Space doesn't pause the video") }
    }

    private func castAndPictureInPicture(_ mode: String) {
        clickControl("player.cast")
        require("cast.picker", timeout: 5, "Cast \(mode) opens the device picker")
        shot("cast picker \(mode)")
        app.typeKey(.escape, modifierFlags: [])
        if !element("cast.picker").waitForNonExistence(timeout: 5) { return fail("Escape left the device picker up") }

        let pip = element("player.pip")
        if !waitUntil(20, { self.raiseControls(); return pip.exists && pip.isEnabled }) {
            return fail("picture in picture never became possible \(mode)")
        }
        clickControl("player.pip")
        require("player.pipPlaceholder", timeout: 10, "Picture in Picture \(mode) takes the video out")
        shot("picture in picture \(mode)")
        clickControl("player.pip")
        if !element("player.pipPlaceholder").waitForNonExistence(timeout: 10) {
            return fail("Picture in Picture \(mode) didn't bring the video back")
        }
    }

    private func closePlayer(_ mode: String) {
        clickControl("player.back")
        if !element("player.video").waitForNonExistence(timeout: 10) { return fail("Back \(mode) left the player up") }
        require("detail.screen", "the show's detail under the player")
        shot("after back \(mode)")
    }

    /// Brings the controls up, then hovers `id`'s middle a moment and clicks there, as the pointer does.
    private func clickControl(_ id: String) {
        raiseControls()
        let target = require(id, timeout: 5, "the player's \(id)")
        pointerClick(at: CGPoint(x: target.frame.midX, y: target.frame.midY))
    }

    /// The controls come up as the pointer moves over the video.
    private func raiseControls() {
        let video = element("player.video")
        video.coordinate(withNormalizedOffset: CGVector(dx: 0.3, dy: 0.4)).hover()
        video.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).hover()
    }

    /// The pointer resting a moment at `point` (screen points from the top left), then a click there.
    private func pointerClick(at point: CGPoint) {
        let target = pointer(at: point)
        target.hover()
        Thread.sleep(forTimeInterval: 1)
        target.click()
    }

    /// The window fills its screen, as it does in full screen.
    private var fullScreen: Bool {
        guard let screen = NSScreen.main else { return false }
        let window = app.windows.firstMatch.frame
        return abs(window.width - screen.frame.width) < 2 && abs(window.height - screen.frame.height) < 2
    }
}
