import XCTest

final class TVInterfaceScaleTests: PlezyUITestCase {
    private let scaleID = "settings.row.tv_ui_scale_percent"
    private let appearanceID = "settings.row.appearance"
    private var steps: LibrarySteps { LibrarySteps(test: self) }

    private func openScale(_ session: String) {
        launchDev(languages: ["en"], arguments: ["--dev-data", session, "--dev-open", "settings"])
        require("settings.screen", "Settings")
        focus(appearanceID)
        XCUIRemote.shared.press(.select)
        require("settings.page.appearance", "Appearance")
        focus(scaleID)
    }

    private func focus(_ id: String) {
        let target = element(id)
        steps.tvFocus([(.down, 14), (.up, 14)]) { self.steps.hasFocus(target) }
    }

    private func expectScale(_ percent: Int) {
        let control = element(scaleID)
        guard waitUntil(5, {
            self.steps.hasFocus(control) && control.value as? String == "\(percent)%"
        }) else { return fail("Expected focused Interface scale at \(percent)%, got \(control.debugDescription)") }
        XCTAssertEqual(control.label, "Interface scale")
    }

    private func move(from start: Int, to end: Int) {
        expectScale(start)
        let step = end > start ? 5 : -5
        var percent = start
        while percent != end {
            XCUIRemote.shared.press(step > 0 ? .right : .left)
            percent += step
            expectScale(percent)
        }
    }

    func testRemoteStepsBoundsFocusAndRelaunch() {
        let session = UUID().uuidString
        openScale(session)
        move(from: 100, to: 50)
        XCUIRemote.shared.press(.left)
        expectScale(50)
        move(from: 50, to: 150)
        XCUIRemote.shared.press(.right)
        expectScale(150)

        XCUIRemote.shared.press(.up)
        XCTAssertTrue(waitUntil(5) { self.steps.hasFocus(self.element("settings.row.theme")) })
        XCUIRemote.shared.press(.down)
        expectScale(150)
        XCUIRemote.shared.press(.menu)
        require("settings.screen", "Menu returned to Settings")
        XCTAssertTrue(waitUntil(5) { self.steps.hasFocus(self.element(self.appearanceID)) })

        app.terminate()
        openScale(session)
        move(from: 150, to: 100)
        app.terminate()
        openScale(session)
        expectScale(100)
    }

    func testFocusedHomeShortcutChangesSize() {
        var baseline: CGFloat = 0
        for percent in [100, 85, 150] {
            launchDev(settings: ["tv_ui_scale_percent=\(percent)"], arguments: ["--dev-open", "home"])
            let chip = require("home.watchTogether", "Home's Watch Together shortcut")
            steps.tvFocus([(.down, 2), (.left, 4)]) { self.steps.hasFocus(chip) }
            XCTAssertFalse(chip.label.isEmpty)
            let width = chip.frame.width
            XCTAssertGreaterThan(width, 0)
            if percent == 100 { baseline = width }
            XCTAssertEqual(width / baseline, CGFloat(percent) / 100, accuracy: 0.075, "focused shortcut at \(percent)%")
            shot("Home shortcut at \(percent) percent")
        }
    }

    func testLibraryGridReflowsAndKeepsRemoteFocus() throws {
        let server = ProcessInfo.processInfo.environment["PLEZY_DEV_SERVER"] ?? ""
        try XCTSkipIf(server.isEmpty, "Set TEST_RUNNER_PLEZY_DEV_SERVER to a library with at least twelve movies")
        var counts: [Int] = []
        for percent in [50, 85, 100, 150] {
            launchDev(settings: ["tv_ui_scale_percent=\(percent)"], arguments: ["--dev-server", server, "--dev-open", "libraries"])
            require("libraries.grid", "the Browse grid")
            guard let first = steps.focusedCard(within: 15) else { return fail("expected focus on a library card") }
            let firstID = first.identifier
            let firstFrame = first.frame
            let window = app.windows.firstMatch.frame
            let frames = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'card.'"))
                .allElementsBoundByIndex.map(\.frame).filter { !$0.isEmpty }
            let row = frames.filter { abs($0.midY - firstFrame.midY) < firstFrame.height / 2 }
            counts.append(row.count)
            XCTAssertTrue(row.allSatisfy { $0.minX >= window.minX && $0.maxX <= window.maxX })
            shot("Library at \(percent) percent")
            XCUIRemote.shared.press(.right)
            XCTAssertTrue(waitUntil(3) { !self.steps.hasFocus(self.element(firstID)) })
            XCUIRemote.shared.press(.left)
            XCTAssertTrue(waitUntil(3) { self.steps.hasFocus(self.element(firstID)) })
        }
        XCTAssertGreaterThan(counts[0], counts[1])
        XCTAssertGreaterThan(counts[1], counts[2])
        XCTAssertGreaterThan(counts[2], counts[3])
    }

    func testPlayerOptionsScaleAndVideoSurfaceFillsWindow() throws {
        let url = ProcessInfo.processInfo.environment["PLEZY_MEDIA_URL"] ?? ""
        try XCTSkipIf(url.isEmpty, "Set TEST_RUNNER_PLEZY_MEDIA_URL to the local video fixture")
        var baseline: CGFloat = 0
        for percent in [100, 50, 85, 150] {
            launchDev(settings: ["tv_ui_scale_percent=\(percent)"], arguments: ["--url", url])
            let state = require("player.state", timeout: 60, "the playback state")
            XCTAssertTrue(waitUntil(60) { (state.value as? String)?.contains("firstFrame=true") == true })
            let now = require("player.nowPlaying", "Now Playing")
            XCTAssertTrue(waitUntil(30) { (now.value as? String)?.contains("state=playing") == true })
            XCUIRemote.shared.press(.playPause)
            XCTAssertTrue(waitUntil(10) { (now.value as? String)?.contains("state=paused") == true })
            let scrub = element("player.scrub")
            if !scrub.exists { XCUIRemote.shared.press(.up) }
            require("player.scrub", "the paused timeline")
            let button = require("player.more", "the Options button")
            XCTAssertFalse(steps.hasFocus(button), "measure Options without a focus effect")
            XCTAssertTrue(button.isHittable)
            let width = button.frame.width
            XCTAssertGreaterThan(width, 0)
            if percent == 100 { baseline = width }
            XCTAssertEqual(width / baseline, CGFloat(percent) / 100, accuracy: 0.075, "Options at \(percent)%")
            let slot = require("player.surface", "the video surface")
            XCTAssertEqual(slot.label, "here")
            let window = app.windows.firstMatch.frame
            let frame = slot.frame
            XCTAssertEqual(frame.minX, window.minX, accuracy: 1)
            XCTAssertEqual(frame.minY, window.minY, accuracy: 1)
            XCTAssertEqual(frame.width, window.width, accuracy: 1)
            XCTAssertEqual(frame.height, window.height, accuracy: 1)
            shot("Paused player at \(percent) percent")
            steps.tvFocus([(.up, 1), (.right, 4)]) { self.steps.hasFocus(button) }
            XCUIRemote.shared.press(.select)
            let menu = require("player.menu", "the Options menu")
            XCTAssertTrue(window.insetBy(dx: -1, dy: -1).contains(menu.frame), "visible menu at \(percent)%: \(menu.frame)")
            shot("Player options at \(percent) percent")
            XCUIRemote.shared.press(.menu)
            XCTAssertTrue(waitUntil(4) { self.steps.hasFocus(button) })
        }
    }
}
