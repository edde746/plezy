import UIKit
import XCTest

/// Where the playing video shows, read from the player's probe `player.surface` (`here`, `here external`, `elsewhere`)
/// with the engine's `player.engine`. `PLEZY_MEDIA_URL` (TEST_ENV MEDIA_URL=…) is the video; else the test Jellyfin's
/// `testVideo`.
final class VideoPlacementTests: PlezyUITestCase {
    private var mediaUrl: String {
        ProcessInfo.processInfo.environment["PLEZY_MEDIA_URL"] ?? Self.testVideo
    }

    /// iPad: a second window of the app (`plezy://dev-new-window`) shows the app, while the video and its engine stay
    /// in the window that plays it.
    func testSecondWindowLeavesTheVideoWhereItPlays() throws {
        try XCTSkipUnless(UIDevice.current.userInterfaceIdiom == .pad, "a second window needs an iPad")
        play()
        let before = position()
        let window = require("player.surface", "the video's place").value as? String
        let first = try XCTUnwrap(window, "the video's window has no id")
        XCTAssertFalse(first.isEmpty, "the video's window has no id")
        openFromOutside(URL(string: "plezy://dev-new-window")!)
        // The new window opens and draws before the shot; nothing on this side signals it.
        sleep(6)
        shot("two windows")
        let surfaces = app.descendants(matching: .any).matching(identifier: "player.surface").allElementsBoundByIndex
        let labels = surfaces.map(\.label)
        let windows = surfaces.map { $0.value as? String ?? "" }
        let report = XCTAttachment(string: "surfaces: \(labels)\nengine: \(reading(element("player.engine")))")
        report.name = "placement"
        report.lifetime = .keepAlways
        add(report)
        XCTAssertEqual(surfaces.count, 2, "both windows show the player: \(labels)")
        XCTAssertFalse(windows.contains(""), "a window has no id: \(windows)")
        XCTAssertEqual(Set(windows).count, 2, "the places are in two windows: \(windows)")
        XCTAssertEqual(zip(labels, windows).filter { $0.0.hasPrefix("here") }.map(\.1), [first], "the first window keeps the video: \(labels)")
        // The position after 3 s more shows the video still advancing.
        sleep(3)
        XCTAssertGreaterThan(position(), before, "the video plays on")
    }

    /// iPhone: with an external screen attached while the video plays (`xcrun simctl io <device> screenConfig
    /// --display=external power on` on the simulator before the run), the video moves there and the controls
    /// stay on the device. Waits up to 150 s for the move. Without an external screen the video plays here.
    func testVideoMovesToTheExternalScreen() throws {
        play()
        let surface = element("player.surface")
        guard let screen = externalScreen else {
            XCTAssertEqual(surface.label, "here", "the video plays on the device")
            throw XCTSkip("no external screen attached")
        }
        if !waitUntil(150, { surface.label == "here external" }) {
            return fail("the video never moved to an external screen: \(surface.label)")
        }
        XCTAssertTrue(waitUntil(60) { self.position() >= 3 }, "the video plays on the external screen")
        // Hidden by themselves first, so the tap always finds them hidden, never on their way out. It goes to the
        // player: the app's first window may be the external screen's.
        let playPause = element("player.playPause")
        if playPause.waitForNonExistence(timeout: 15) { element("player.video").tap() }
        XCTAssertTrue(waitUntil(5) { playPause.isHittable }, "the controls stay on the device")
        shot("device with the video on the external screen")
        shot("external screen during playback", of: screen)
    }

    /// iPhone: with an external screen attached (as above), locking the device leaves the video playing there. Two
    /// captures of the external screen 4 s apart, compared byte for byte, tell a playing picture from a frozen one (the
    /// stream's timecode, burned into the picture, moves; subtitles are off, so nothing else there does): they differ
    /// with the device open, and must while it is locked, the engine's position (`player.engine`, kept up while
    /// locked) going on meanwhile. The device locks by XCUIDevice's private lock button and opens again by two Home
    /// presses (`openDevice`), SpringBoard's lock screen showing each took. The simulator has no picture in picture,
    /// so auto picture in picture, with which the playback stays alone as the app leaves, is off. Waits up to 150 s for
    /// the move; skipped without an external screen, and on the iPhone Duo (`locksWithoutLockScreen`).
    func testVideoKeepsPlayingOnTheExternalScreenWhileLocked() throws {
        guard let screen = externalScreen else { throw XCTSkip("no external screen attached") }
        try XCTSkipIf(locksWithoutLockScreen, "the iPhone Duo locks without a lock screen to wait for")
        let lock = NSSelectorFromString("pressLockButton")
        guard XCUIDevice.shared.responds(to: lock) else {
            return fail("XCUIDevice has no pressLockButton any more: nothing locks the device")
        }
        play(arguments: ["-mpvOption", "sub-visibility=no"])
        let surface = element("player.surface")
        if !waitUntil(150, { surface.label == "here external" }) {
            return fail("the video never moved to an external screen: \(surface.label)")
        }
        _ = waitUntil(60) { self.position() >= 3 }
        // Watched again while the stream still stops to buffer.
        var open = watch(screen)
        _ = waitUntil(60) {
            if open.played >= 3 { return true }
            open = self.watch(screen)
            return open.played >= 3
        }
        if open.first.pngRepresentation == open.later.pngRepresentation || open.played < 3 {
            return fail("the video doesn't play on the external screen with the device open either: \(open.played) s")
        }
        XCUIDevice.shared.perform(lock)
        addTeardownBlock { if self.lockScreen.exists { _ = self.openDevice() } }
        if !lockScreen.waitForExistence(timeout: 10) { return fail("the device didn't lock: no lock screen") }
        // The device's screen goes dark after the lock; nothing on this side signals it.
        sleep(2)
        let locked = watch(screen)
        // The two captures compared, rather than `shot`'s own.
        for (name, picture) in [("external screen locked", locked.first), ("external screen 4 s later", locked.later)] {
            let attachment = XCTAttachment(screenshot: picture)
            attachment.name = name
            attachment.lifetime = .keepAlways
            add(attachment)
        }
        let frozen = locked.first.pngRepresentation == locked.later.pngRepresentation
        let report = XCTAttachment(string: """
            open: played \(open.played) s in 4 s
            locked: played \(locked.played) s in 4 s, picture \(frozen ? "frozen" : "moving")
            engine: \(reading(element("player.engine")))
            """)
        report.name = "playback while locked"
        report.lifetime = .keepAlways
        add(report)
        if !openDevice() { return fail("the device didn't open again: its lock screen stayed") }
        XCTAssertFalse(
            frozen, "the external screen shows the video playing while the device is locked, not its last frame"
        )
        XCTAssertGreaterThanOrEqual(locked.played, 3, "the playback goes on while the device is locked")
    }

    /// iPhone: an external screen that goes while the device is locked with the video on it (as above) leaves the video
    /// paused rather than playing on in a locked device nobody looks at, and back in the app it plays again. The
    /// external screen goes as a file `external-display-off` in the run's exchange folder (`PLEZY_EXCHANGE`) asks the
    /// harness that attached it to power it off, which is for good: this test sorts after the others that need it.
    /// Skipped without an external screen or an exchange folder, and on the iPhone Duo (`locksWithoutLockScreen`).
    func testVideoPausesWhenTheExternalScreenGoesWhileLocked() throws {
        guard externalScreen != nil else { throw XCTSkip("no external screen attached") }
        try XCTSkipIf(locksWithoutLockScreen, "the iPhone Duo locks without a lock screen to wait for")
        guard let exchange = ProcessInfo.processInfo.environment["PLEZY_EXCHANGE"], !exchange.isEmpty else {
            throw XCTSkip("no exchange folder: nothing powers the external screen off")
        }
        let lock = NSSelectorFromString("pressLockButton")
        guard XCUIDevice.shared.responds(to: lock) else {
            return fail("XCUIDevice has no pressLockButton any more: nothing locks the device")
        }
        play()
        let surface = element("player.surface")
        if !waitUntil(150, { surface.label == "here external" }) {
            return fail("the video never moved to an external screen: \(surface.label)")
        }
        _ = waitUntil(60) { self.position() >= 3 }
        XCUIDevice.shared.perform(lock)
        addTeardownBlock { if self.lockScreen.exists { _ = self.openDevice() } }
        if !lockScreen.waitForExistence(timeout: 10) { return fail("the device didn't lock: no lock screen") }
        let locked = position()
        sleep(4)
        if position() - locked < 3 { return fail("the video doesn't play on the external screen while locked") }
        FileManager.default.createFile(atPath: exchange + "/external-display-off", contents: nil)
        if !waitUntil(30, { surface.label == "here" }) {
            return fail("the video never came back from the external screen: \(surface.label)")
        }
        // The pause follows the move; nothing on this side signals it.
        sleep(2)
        let start = position()
        sleep(4)
        let played = position() - start
        let report = XCTAttachment(string: "after the screen went: played \(played) s in 4 s\nengine: \(reading(element("player.engine")))")
        report.name = "playback after the external screen went"
        report.lifetime = .keepAlways
        add(report)
        if !openDevice() { return fail("the device didn't open again: its lock screen stayed") }
        XCTAssertLessThan(played, 0.5, "the video pauses once the external screen goes while the device is locked")
        let back = position()
        XCTAssertTrue(waitUntil(15) { self.position() > back + 1 }, "back in the app the video plays again")
    }

    /// iPhone: an external screen attached (as above) gets the app's own black scene while nothing plays, rather than a
    /// mirror of the device: the app's window offers it from the launch on (`display.external`). Waits up to 30 s for
    /// the scene.
    func testExternalScreenGetsTheAppsSceneOutsidePlayback() throws {
        launchDev(arguments: ["--dev-open", "settings", "-probeExternalScreen", "YES"])
        require("settings.row.appearance", timeout: 60, "Settings' Appearance row")
        let probe = require("display.external", "the external screen probe")
        guard let screen = externalScreen else { throw XCTSkip("no external screen attached") }
        let connected = waitUntil(30) { probe.label == "connected" }
        shot("external screen outside playback", of: screen)
        shot("device outside playback", of: XCUIScreen.main)
        if !connected { fail("the external screen has no scene of the app: \(probe.label)") }
    }

    /// The simulator's external screen (TVOut), which draws at scale 1; the iPhone Duo's second screen is its own,
    /// Retina.
    private var externalScreen: XCUIScreen? {
        XCUIScreen.screens.first { $0 != XCUIScreen.main && $0.screenshot().image.scale < 2 }
    }

    /// The iPhone Duo, whose second screen is its own (Retina): its lock button darkens both screens, but SpringBoard
    /// shows no lock screen there (its windows the same locked as open).
    private var locksWithoutLockScreen: Bool {
        XCUIScreen.screens.contains { $0 != XCUIScreen.main && $0.screenshot().image.scale >= 2 }
    }

    private func play(arguments: [String] = []) {
        launchDev(arguments: ["--url", mediaUrl] + arguments)
        let probe = require("player.engine", timeout: 60, "the player's engine probe")
        if !waitUntil(60, { reading(probe).contains("ao=") && !reading(probe).contains("ao=none") }) {
            return fail("the video never started: \(reading(probe))")
        }
    }

    /// Two captures of `screen` 4 s apart, and how far the engine's position went meanwhile.
    private func watch(_ screen: XCUIScreen) -> (first: XCUIScreenshot, later: XCUIScreenshot, played: Double) {
        let start = position()
        let first = screen.screenshot()
        sleep(4)
        let later = screen.screenshot()
        return (first, later, position() - start)
    }

    /// SpringBoard's lock screen, there while the device is locked.
    private var lockScreen: XCUIElement {
        XCUIApplication(bundleIdentifier: "com.apple.springboard").windows["SBCoverSheetWindow"]
    }

    /// Opens the locked device: the first Home press wakes its lock screen, the next opens it (the simulator has no
    /// passcode). Whether it opened: the lock screen gone within 10 s.
    private func openDevice() -> Bool {
        XCUIDevice.shared.press(.home)
        // The lock screen takes the next press once it's awake; nothing on this side signals it.
        sleep(2)
        XCUIDevice.shared.press(.home)
        return waitUntil(10) { !self.lockScreen.exists }
    }

    /// The engine's position, from `player.engine`'s `position=<s>`.
    private func position() -> Double {
        let value = reading(element("player.engine"))
        guard let field = value.split(separator: " ").first(where: { $0.hasPrefix("position=") }) else { return -1 }
        return Double(field.dropFirst("position=".count)) ?? -1
    }
}
