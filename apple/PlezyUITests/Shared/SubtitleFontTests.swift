import XCTest
#if os(iOS)
import UIKit
#endif

/// Subtitle Styling's Font page and subtitles drawn in the font it picks, in `--dev` sessions signed into the test server
/// (`PLEZY_SERVER`, `--dev-server`'s `<kind>=<user>:<password>@<url>`). Each test shoots what it reaches; the subtitles'
/// shots are the evidence of the font, looked at by eye.
/// - `PLEZY_SYSTEM_FONT`: a system family the page lists (on Apple TV, without it, the first one listed).
/// - `PLEZY_FONT_FILE` and `PLEZY_FONT_FAMILY` (iPhone, iPad and Mac): a font file on the Mac running the tests and its
///   family, which Add Font File… imports. The Mac's open dialog goes to the file by its path; on a simulator the file is
///   first copied into On My iPhone, the Files app's own storage in the simulator's data, where the picker finds it.
/// - `PLEZY_SENTENCE_PLAY` (`--dev-play`'s `<server>:<item>`): an English forced SRT track shown by default, with cues
///   at 0:05 to 0:08 at the bottom and 0:15 to 0:18 at the top (Codec Many Tracks).
/// - `PLEZY_SCRIPTS_PLAY`: one forced SRT cue in nine scripts, Chinese, Japanese and Korean among them, from 0:00.5 to
///   0:19.9 (Codec Subtitle Scripts).
final class SubtitleFontTests: PlezyUITestCase {
    private var environment: [String: String] { ProcessInfo.processInfo.environment }

    private func required(_ name: String) throws -> String {
        guard let value = environment["PLEZY_\(name)"]?.removingPercentEncoding, !value.isEmpty else {
            throw XCTSkip("PLEZY_\(name) is not given")
        }
        return value
    }

    // MARK: The page

    /// The page lists Default, the system's families and, but on Apple TV, Add Font File…; a family picked is checked and
    /// shows as Subtitle Styling's Font.
    func testFontPageListsTheSystemFontsAndPicksOne() throws {
        let server = try required("SERVER")
        launchDev(arguments: ["--dev-open", "settings", "--dev-server", server])
        openFontPage()
        shot("font page")
        #if os(tvOS)
        XCTAssertFalse(element("settings.row.add").exists, "Apple TV offers no Add Font File…")
        let imported = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'settings.row.imported.'"))
        XCTAssertEqual(imported.count, 0, "Apple TV lists no imported fonts")
        #else
        XCTAssertTrue(element("settings.row.add").exists, "Add Font File… offered")
        #endif
        let family = try systemFamily()
        let row = "settings.row.system.\(family)"
        pick(row)
        XCTAssertTrue(waitUntil(5) { self.element(row).isSelected }, "\(family) checked once picked")
        shot("font page \(family) picked")
        back(to: "settings.page.subtitle_styling")
        shot("subtitle styling with \(family)")
        let fontRow = element("settings.row.subtitle_font")
        XCTAssertTrue(fontRow.label.contains(family) || (fontRow.value as? String)?.contains(family) == true, "the Font row shows \(family): \(fontRow.label)")
    }

    #if !os(tvOS)
    /// Add Font File… copies the picked file into the app, lists it under Imported Fonts and picks it; its Delete asks
    /// first, and Cancel keeps it.
    func testAddFontFileImportsAndPicksTheFont() throws {
        let server = try required("SERVER")
        let file = try required("FONT_FILE")
        let family = try required("FONT_FAMILY")
        launchDev(arguments: ["--dev-open", "settings", "--dev-server", server])
        openFontPage()
        let imported = "settings.row.imported.\(family)"
        if element(imported).exists {
            // A run before this one imported it: deleted first, so this import is a new one.
            deleteImported(family, confirm: true)
            XCTAssertTrue(element(imported).waitForNonExistence(timeout: 10), "\(family) gone once deleted")
            shot("font page \(family) deleted")
        }
        importFont(file)
        let row = require(imported, timeout: 20, "\(family) under Imported Fonts")
        XCTAssertTrue(waitUntil(5) { row.isSelected }, "\(family) picked once imported")
        shot("font page \(family) imported")
        deleteImported(family, confirm: false)
        XCTAssertTrue(element(imported).exists, "Cancel keeps \(family)")
        shot("font page \(family) kept")
    }
    #endif

    // MARK: Playback

    /// A system family picked before the playback draws the subtitles.
    func testSubtitlesDrawInASystemFont() throws {
        let server = try required("SERVER")
        let play = try required("SENTENCE_PLAY")
        let family = try required("SYSTEM_FONT")
        try playSentence(server, play, settings: ["subtitle_font=\(family)"], name: family)
    }

    #if !os(tvOS)
    /// An imported font picked before the playback draws the subtitles.
    func testSubtitlesDrawInAnImportedFont() throws {
        let server = try required("SERVER")
        let play = try required("SENTENCE_PLAY")
        let family = try required("FONT_FAMILY")
        try ensureImported(server: server, family: family)
        try playSentence(server, play, settings: ["subtitle_font=\(family)"], name: family)
    }

    /// The font changed while a subtitle plays: the first cue in the default font, the second after the change (a system
    /// family, then on a second playback an imported one), shot to show when the change shows.
    func testFontChangedWhilePlaying() throws {
        let server = try required("SERVER")
        let play = try required("SENTENCE_PLAY")
        let system = try required("SYSTEM_FONT")
        try playSentence(server, play, settings: [], name: "live \(system)", change: "subtitle_font=\(system)")
        if let family = environment["PLEZY_FONT_FAMILY"], !family.isEmpty {
            try ensureImported(server: server, family: family)
            try playSentence(server, play, settings: [], name: "live \(family)", change: "subtitle_font=\(family)")
        }
    }
    #endif

    /// With Default, a subtitle in Chinese, Japanese and Korean (and six more scripts) draws every line.
    func testChineseJapaneseAndKoreanDrawWithTheDefaultFont() throws {
        let server = try required("SERVER")
        let play = try required("SCRIPTS_PLAY")
        try playAndShoot(server, play, settings: [], windows: [(2.0...8.0, "scripts default font")])
    }

    /// With a Latin family picked (`PLEZY_SYSTEM_FONT`), the scripts it lacks still draw, in the app's own font: picked
    /// before the playback, then on a second playback changed while the cue shows.
    func testChineseJapaneseAndKoreanDrawWithALatinFont() throws {
        let server = try required("SERVER")
        let play = try required("SCRIPTS_PLAY")
        let family = try required("SYSTEM_FONT")
        try playAndShoot(server, play, settings: ["subtitle_font=\(family)"], windows: [(2.0...8.0, "scripts \(family)")])
        try playAndShoot(
            server, play, settings: [], windows: [(2.0...6.0, "scripts live before"), (12.0...18.0, "scripts live \(family)")],
            change: (8.0, "subtitle_font=\(family)")
        )
    }

    // MARK: Steps

    /// Settings → Video Playback → Subtitle Styling → Font.
    private func openFontPage() {
        require("settings.screen", timeout: 90, "the settings hub")
        open("settings.row.playback", page: "settings.page.video_playback")
        open("settings.row.subtitle_styling", page: "settings.page.subtitle_styling")
        open("settings.row.subtitle_font", page: "settings.page.subtitle_font")
        require("settings.row.default", timeout: 20, "the Font page's Default row")
    }

    /// The family `PLEZY_SYSTEM_FONT` names; on Apple TV without it, the first one the page lists.
    private func systemFamily() throws -> String {
        if let family = environment["PLEZY_SYSTEM_FONT"]?.removingPercentEncoding, !family.isEmpty { return family }
        #if os(tvOS)
        let first = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'settings.row.system.'")).firstMatch
        guard first.exists(within: 10) else { throw XCTSkip("the page lists no system font") }
        return String(first.identifier.dropFirst("settings.row.system.".count))
        #else
        throw XCTSkip("PLEZY_SYSTEM_FONT is not given")
        #endif
    }

    #if !os(tvOS)
    /// Imports `family` through the Font page unless it is there already (a session of its own, which ends).
    private func ensureImported(server: String, family: String) throws {
        launchDev(arguments: ["--dev-open", "settings", "--dev-server", server])
        openFontPage()
        if !element("settings.row.imported.\(family)").exists {
            importFont(try required("FONT_FILE"))
            require("settings.row.imported.\(family)", timeout: 20, "\(family) under Imported Fonts")
        }
        app.terminate()
    }

    /// Add Font File…, then the file at `path` picked in the system's open dialog.
    private func importFont(_ path: String) {
        let add = reveal("settings.row.add")
        #if os(iOS)
        let name = placeOnMyIPhone(path)
        add.tap()
        pickInDocumentPicker(name)
        #else
        add.click()
        // The open panel (another process's window, which may not show in the app's tree), its Go to Folder field, the
        // path, then Open.
        _ = waitUntil(5) { self.app.sheets.firstMatch.exists || self.app.dialogs.firstMatch.exists }
        Thread.sleep(forTimeInterval: 1)
        shot("open dialog")
        app.typeKey("g", modifierFlags: [.command, .shift])
        Thread.sleep(forTimeInterval: 1)
        app.typeText(path)
        Thread.sleep(forTimeInterval: 0.5)
        app.typeKey(.return, modifierFlags: [])
        Thread.sleep(forTimeInterval: 1.5)
        app.typeKey(.return, modifierFlags: [])
        #endif
    }

    /// Delete on the imported `family`'s row, then the question's Delete (`confirm`) or Cancel.
    private func deleteImported(_ family: String, confirm: Bool) {
        let remove = reveal("settings.row.imported.\(family).remove")
        guard remove.exists else { return fail("no Delete on \(family)") }
        press(remove)
        let button = app.buttons[confirm ? "Delete" : "Cancel"].firstMatch
        guard button.exists(within: 10) else { return fail("no \(confirm ? "Delete" : "Cancel") in the question") }
        Thread.sleep(forTimeInterval: 1)
        shot("delete \(family) asked")
        press(button)
        Thread.sleep(forTimeInterval: 1)
    }
    #endif

    #if os(iOS)
    /// Copies the file at `path` (on the Mac) into On My iPhone: the File Provider Storage folder of the simulator's
    /// `group.com.apple.FileProvider.LocalStorage` app group, beside this runner's container (each group's container
    /// names its group in its metadata). Returns the file's name.
    private func placeOnMyIPhone(_ path: String) -> String {
        let source = URL(fileURLWithPath: path)
        let files = FileManager.default
        // The runner's home is <simulator>/data/Containers/Data/Application/<id>.
        let containers = URL(fileURLWithPath: NSHomeDirectory()).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        let groups = (try? files.contentsOfDirectory(at: containers.appendingPathComponent("Shared/AppGroup"), includingPropertiesForKeys: nil)) ?? []
        let local = groups.first { group in
            let metadata = NSDictionary(contentsOf: group.appendingPathComponent(".com.apple.mobile_container_manager.metadata.plist"))
            return metadata?["MCMMetadataIdentifier"] as? String == "group.com.apple.FileProvider.LocalStorage"
        }
        guard let storage = local?.appendingPathComponent("File Provider Storage"), files.fileExists(atPath: storage.path) else {
            fail("no On My iPhone storage in \(containers.path)")
            return source.lastPathComponent
        }
        let target = storage.appendingPathComponent(source.lastPathComponent)
        try? files.removeItem(at: target)
        do {
            try files.copyItem(at: source, to: target)
        } catch {
            fail("couldn't copy \(path) to \(target.path): \(error)")
        }
        return source.lastPathComponent
    }

    /// Picks the file `name` in On My iPhone in the document picker.
    private func pickInDocumentPicker(_ name: String) {
        let browse = app.buttons["Browse"].firstMatch
        guard browse.exists(within: 15) else { return fail("no document picker after Add Font File…") }
        Thread.sleep(forTimeInterval: 1)
        shot("document picker")
        browse.tap()
        let location = app.cells.containing(.staticText, identifier: "On My iPhone").firstMatch
        if location.exists(within: 5) { location.tap() } else { app.staticTexts["On My iPhone"].firstMatch.tap() }
        let stem = (name as NSString).deletingPathExtension
        let file = app.cells.containing(NSPredicate(format: "label BEGINSWITH %@", stem)).firstMatch
        guard file.exists(within: 15) else { return fail("no \(name) in On My iPhone") }
        shot("document picker on my iphone")
        file.tap()
    }
    #endif

    /// Plays `play` with `settings` and shoots its two cues; with `change`, the setting changed between them.
    private func playSentence(_ server: String, _ play: String, settings: [String], name: String, change: String? = nil) throws {
        try playAndShoot(server, play, settings: settings, windows: [(5.4...7.6, "\(name) cue 1"), (15.4...17.6, "\(name) cue 2")], change: change.map { (10.0, $0) })
    }

    /// Plays `play` with this device's `settings` and shoots the screen once in each of `windows` (seconds of the video)
    /// while the controls are down; `change` (`<key>=<value>` at a position) is applied once the video passes it. An
    /// iPhone plays it landscape, and is upright again after.
    private func playAndShoot(_ server: String, _ play: String, settings: [String], windows: [(ClosedRange<Double>, String)], change: (at: Double, spec: String)? = nil) throws {
        #if os(iOS)
        let phone = UIDevice.current.userInterfaceIdiom == .phone
        if phone { XCUIDevice.shared.orientation = .landscapeLeft }
        defer { if phone { XCUIDevice.shared.orientation = .portrait } }
        #endif
        launchDev(settings: settings, arguments: ["--dev-server", server, "--dev-play", play])
        require("player.video", timeout: 90, "the player opening on \(play)")
        guard waitUntil(30, { self.state("firstFrame") == "true" }) else { return fail("no first frame on \(play): \(stateReading)") }
        #if os(macOS)
        // The pointer off the window: over it the controls come up.
        app.windows.firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 1)).withOffset(CGVector(dx: 0, dy: 60)).hover()
        #endif
        var pending = windows
        var changed = change == nil
        // When the controls were last seen up: they fade out for a moment after they report going down.
        var controlsSeen = Date()
        let end = (windows.map(\.0.upperBound).max() ?? 0) + 1
        let deadline = Date().addingTimeInterval(end + 30)
        while Date() < deadline, !pending.isEmpty {
            let at = position()
            if at > end { break }
            if !changed, let change, at > change.at {
                changeDevSetting(change.spec)
                changed = true
                continue
            }
            guard state("controls") == "false" else {
                controlsSeen = Date()
                continue
            }
            guard Date().timeIntervalSince(controlsSeen) > 1, let index = pending.firstIndex(where: { $0.0.contains(at) }) else { continue }
            #if os(macOS)
            shot(pending[index].1, of: app.windows.firstMatch)
            #else
            shot(pending[index].1)
            #endif
            pending.remove(at: index)
        }
        for missed in pending { fail("no shot of \(missed.1) with the controls down in \(missed.0) s") }
        app.terminate()
    }

    // MARK: Moving around

    /// Opens `row`'s page and waits for `page`.
    private func open(_ row: String, page: String) {
        pick(row)
        require(page, "\(page) from \(row)")
        // The page's transition ends with nothing to wait on.
        Thread.sleep(forTimeInterval: 1.5)
    }

    /// Activates `row`: on Apple TV focused with the remote and selected, elsewhere scrolled into view and pressed.
    private func pick(_ row: String) {
        #if os(tvOS)
        guard focus(row) else { return fail("no focus on \(row)") }
        XCUIRemote.shared.press(.select)
        #else
        let found = reveal(row)
        guard found.exists else { return fail("no \(row)") }
        press(found)
        #endif
    }

    /// Back a page, to `page`.
    private func back(to page: String) {
        #if os(tvOS)
        XCUIRemote.shared.press(.menu)
        #elseif os(iOS)
        backButton.tap()
        #else
        let back = app.toolbars.buttons["chevron.backward"].firstMatch
        if back.exists { back.click() } else { app.typeKey("[", modifierFlags: .command) }
        #endif
        require(page, timeout: 10, "\(page) after Back")
        Thread.sleep(forTimeInterval: 1)
    }

    #if os(tvOS)
    /// Moves the focus down, then up, until `id` has it.
    private func focus(_ id: String, presses: Int = 60) -> Bool {
        for direction in [XCUIRemote.Button.down, .up] {
            for _ in 0..<presses {
                if focused(id) { return true }
                XCUIRemote.shared.press(direction)
                _ = waitUntil(0.25) { self.focused(id) }
            }
        }
        return focused(id)
    }

    private func focused(_ id: String) -> Bool {
        let all = app.descendants(matching: .any)
        if all.matching(NSPredicate(format: "identifier == %@ AND hasFocus == true", id)).count > 0 { return true }
        let focusedElement = all.matching(NSPredicate(format: "hasFocus == true")).firstMatch
        return focusedElement.exists && focusedElement.descendants(matching: .any).matching(identifier: id).count > 0
    }
    #else
    private func press(_ target: XCUIElement) {
        #if os(macOS)
        target.click()
        #else
        target.tap()
        #endif
    }

    /// `id` scrolled into view (down, then up), or as it is when it never shows.
    private func reveal(_ id: String) -> XCUIElement {
        let target = element(id)
        for scroll in [scrollDown, scrollUp] {
            for _ in 0..<25 {
                if target.exists, target.isHittable, onScreen(target) { return target }
                scroll()
            }
        }
        return target
    }

    private func onScreen(_ target: XCUIElement) -> Bool {
        let window = app.windows.firstMatch.frame
        let frame = target.frame
        return frame.minY >= window.minY + 60 && frame.maxY <= window.maxY - 60
    }

    private func scrollDown() {
        #if os(iOS)
        app.swipeUp(velocity: .slow)
        #else
        app.windows.firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.6, dy: 0.5)).scroll(byDeltaX: 0, deltaY: -300)
        #endif
        Thread.sleep(forTimeInterval: 0.5)
    }

    private func scrollUp() {
        #if os(iOS)
        app.swipeDown(velocity: .slow)
        #else
        app.windows.firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.6, dy: 0.5)).scroll(byDeltaX: 0, deltaY: 300)
        #endif
        Thread.sleep(forTimeInterval: 0.5)
    }
    #endif

    // MARK: The player's readings

    private func reading(_ probe: XCUIElement) -> String {
        guard let found = try? probe.snapshot() else { return "absent" }
        if let value = found.value as? String, !value.isEmpty { return value }
        return found.label
    }

    private var stateReading: String { reading(element("player.state")) }

    private func state(_ key: String) -> String {
        stateReading.components(separatedBy: "; ").first { $0.hasPrefix("\(key)=") }.map { String($0.dropFirst(key.count + 1)) } ?? ""
    }

    /// The position in seconds (`player.livePosition`: `position=12.3`).
    private func position() -> Double {
        Double(reading(element("player.livePosition")).dropFirst("position=".count)) ?? -1
    }
}
