import UIKit
import XCTest

/// Where the playing video shows, read from the player's probe `player.surface` (`here`, `here external`, `elsewhere`)
/// with the engine's `player.engine`. `PLEZY_MEDIA_URL` (TEST_ENV MEDIA_URL=…) is the video; else Apple's public HLS
/// sample.
final class VideoPlacementTests: PlezyUITestCase {
    private var mediaUrl: String {
        ProcessInfo.processInfo.environment["PLEZY_MEDIA_URL"]
            ?? "https://devstreaming-cdn.apple.com/videos/streaming/examples/img_bipbop_adv_example_fmp4/master.m3u8"
    }

    /// iPad: a second window of the app (`plezy://dev-new-window`) shows the app, while the video and its engine stay
    /// in the window that plays it.
    func testSecondWindowLeavesTheVideoWhereItPlays() throws {
        try XCTSkipUnless(UIDevice.current.userInterfaceIdiom == .pad, "a second window needs an iPad")
        play()
        let before = position()
        openFromOutside(URL(string: "plezy://dev-new-window")!)
        // The new window opens and draws before the shot; nothing on this side signals it.
        sleep(6)
        shot("two windows")
        let surfaces = app.descendants(matching: .any).matching(identifier: "player.surface").allElementsBoundByIndex
        let labels = surfaces.map(\.label)
        let report = XCTAttachment(string: "surfaces: \(labels)\nengine: \(reading(element("player.engine")))")
        report.name = "placement"
        report.lifetime = .keepAlways
        add(report)
        XCTAssertEqual(labels.filter { $0.hasPrefix("here") }.count, 1, "one window has the video: \(labels)")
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
        _ = waitUntil(60) { self.position() >= 3 }
        let playPause = element("player.playPause")
        if !(playPause.exists && playPause.isHittable) { app.windows.firstMatch.tap() }
        _ = waitUntil(5) { playPause.isHittable }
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
    /// the move; skipped without an external screen.
    func testVideoKeepsPlayingOnTheExternalScreenWhileLocked() throws {
        guard let screen = externalScreen else { throw XCTSkip("no external screen attached") }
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
        let open = watch(screen)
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

    private func reading(_ probe: XCUIElement) -> String {
        probe.label.isEmpty ? (probe.value as? String ?? "") : probe.label
    }
}
