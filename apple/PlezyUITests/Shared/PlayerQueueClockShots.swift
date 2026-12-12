import XCTest
#if os(iOS)
import UIKit
#endif

/// The player's episode buttons, its clocks and its queue, shot over Maestro Show's first and second episodes as each
/// start path opens them, and a music playlist's Play beside an album's. Each episode test signs in as a new account of
/// the test server (`PLEZY_SERVER`, `--dev-server`'s `<kind>=<user>:<password>@<url>`, an administrator; the default
/// Jellyfin without it), on which nothing is played but what the test sets, and deletes it as it ends. With
/// `PLEZY_CLOCK=24` the app starts on a 24-hour clock, the device's own setting kept: its locale carries the hour cycle
/// as iOS stores the 24-Hour Time switch (`-AppleLocale en@hours=h23`), plus `-AppleICUForce24HourTime YES`.
///
/// Each player shot is followed by a note of what the controls read: the episode buttons' state, the time left and the
/// time the episode ends at, the player's state and Now Playing probes, and the queue's rows.
final class PlayerQueueClockShots: PlezyUITestCase {
    private var account: MediaBrowserTestAccount?

    private static var server: String {
        let value = ProcessInfo.processInfo.environment["PLEZY_SERVER"] ?? ""
        return value.isEmpty ? "jellyfin=maestro:maestro@http://192.168.0.15:28096" : value
    }

    private static var clock24: Bool { ProcessInfo.processInfo.environment["PLEZY_CLOCK"] == "24" }

    /// The base class's launch, on a 24-hour clock with `PLEZY_CLOCK=24`: the run's first language (English by
    /// default) with the hour cycle h23 as the locale, which the base class would set without it.
    override func launch(_ arguments: [String], languages: [String]? = nil) {
        guard Self.clock24 else { return super.launch(arguments, languages: languages) }
        continueAfterFailure = false
        let languages = languages ?? Self.languages
        var arguments = arguments + [
            "-AppleLanguages", "(\(languages.joined(separator: ",")))",
            "-AppleLocale", languages[0].replacingOccurrences(of: "-", with: "_") + "@hours=h23",
            "-AppleICUForce24HourTime", "YES",
        ]
        if ProcessInfo.processInfo.environment["PLEZY_MUTE"] == "1" { arguments += ["-mpvMute", "YES"] }
        app.launchArguments = arguments
        app.launch()
    }

    nonisolated override func tearDown() {
        MainActor.assumeIsolated {
            // The app stopped first: no progress report of its lands after the account went.
            app.terminate()
            if let account {
                do { try account.remove() } catch { XCTFail("deleting the test account failed: \(error)") }
            }
            account = nil
        }
        super.tearDown()
    }

    /// Signs in as a new account of the server and launches the app as it, with `arguments` after it.
    private func launchAsNewAccount(settings: [String] = [], _ arguments: [String], prepare: (MediaBrowserTestAccount) throws -> Void = { _ in }) throws {
        executionTimeAllowance = 600
        let account = try MediaBrowserTestAccount.create(on: Self.server)
        self.account = account
        try prepare(account)
        launchDev(settings: settings, arguments: ["--dev-server", account.spec] + arguments)
    }

    /// The Live TV guide: its times follow the system's clock (`DateFormatter`'s "j" template), so they show whether
    /// the app took the 24-hour setting.
    func testClockSettingInLiveTvGuide() throws {
        launchDev(arguments: ["--dev-server", Self.server, "--dev-open", "live_tv"])
        require("livetv.screen", timeout: 90, "the Live TV screen")
        require("livetv.guide.channel.0", timeout: 60, "the guide's channels")
        // The guide's programmes and artwork load before the shot; nothing signals it.
        sleep(3)
        shot("live tv guide")
    }

    #if os(iOS)
    /// Maestro Show's Play with nothing played: its first episode, a special (S0E1) before it in the show.
    func testFirstEpisodeFromShowPlay() throws {
        try startFromShowPlay("Maestro Show", "show play")
    }

    /// Maestro Show's first episode's own row on the show's page.
    func testFirstEpisodeFromItsRow() throws {
        try startFromRow("Maestro Show", "Maestro Episode 1", "episode 1 row")
    }

    /// Maestro Show's first episode in Continue Watching (40 s in, played just now), tapped there.
    func testFirstEpisodeFromContinueWatching() throws {
        try startFromContinueWatching("Maestro Show", "Maestro Episode 1", "continue watching")
    }

    /// Maestro Show's second episode's own row on the show's page: an episode with one before and one after it.
    func testMiddleEpisodeFromItsRow() throws {
        try startFromRow("Maestro Show", "Maestro Episode 2", "episode 2 row")
    }

    /// Yume Anime's Play with nothing played: its first episode, which nothing comes before (the show has no specials).
    func testAnimeFirstEpisodeFromShowPlay() throws {
        try startFromShowPlay("Yume Anime", "anime show play")
    }

    /// Yume Anime's first episode's own row.
    func testAnimeFirstEpisodeFromItsRow() throws {
        try startFromRow("Yume Anime", "Yume Dawn", "anime episode 1 row")
    }

    /// Yume Anime's first episode in Continue Watching.
    func testAnimeFirstEpisodeFromContinueWatching() throws {
        try startFromContinueWatching("Yume Anime", "Yume Dawn", "anime continue watching")
    }

    private func startFromShowPlay(_ show: String, _ name: String) throws {
        try launchAsNewAccount(["--dev-open", "search"])
        openShow(show)
        let play = require("detail.play", timeout: 30, "the show's Play")
        // The show page's artwork loads before the shot.
        sleep(2)
        shot("\(name) show page")
        play.tap()
        capturePlayer(name)
    }

    private func startFromRow(_ show: String, _ episode: String, _ name: String) throws {
        try launchAsNewAccount(["--dev-open", "search"])
        openShow(show)
        tapEpisodeRow(episode)
        capturePlayer(name)
    }

    private func startFromContinueWatching(_ show: String, _ episode: String, _ name: String) throws {
        try launchAsNewAccount([]) { try $0.setResume(show, episode, seconds: 40) }
        let hub = require("hub.continue_watching", timeout: 60, "Continue Watching")
        let card = hub.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'card.'")).firstMatch
        if !card.exists(within: 30) { return fail("Continue Watching holds no card") }
        // The row's layout and artwork settle before the scroll and the shot; nothing signals it.
        sleep(2)
        let screen = app.windows.firstMatch.frame
        for _ in 0..<6 where !screen.contains(card.frame) {
            let towardsEnd = card.frame.maxX > screen.maxX
            let from = hub.coordinate(withNormalizedOffset: CGVector(dx: towardsEnd ? 0.7 : 0.3, dy: 0.5))
            let to = hub.coordinate(withNormalizedOffset: CGVector(dx: towardsEnd ? 0.37 : 0.63, dy: 0.5))
            from.press(forDuration: 0.05, thenDragTo: to, withVelocity: .slow, thenHoldForDuration: 0.3)
            _ = waitUntil(1) { screen.contains(card.frame) }
        }
        shot("\(name) home")
        record("\(name) card: \(card.label) / \(card.value as? String ?? "")")
        card.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.4)).tap()
        capturePlayer(name)
    }

    /// Music → Playlists → Plezy Mix → Play, then an album's Play: which player each opens. The server's own account,
    /// which holds the playlist.
    func testMusicPlaylistPlayAndAlbumPlay() throws {
        launchDev(arguments: ["--dev-server", Self.server])
        require("nav.libraries", timeout: 90, "the Libraries tab")
        let tab = app.tabBars.buttons.matching(identifier: "nav.libraries").firstMatch
        (tab.exists(within: 5) ? tab : element("nav.libraries")).tap()
        _ = element("libraries.screen").exists(within: 5)
        let steps = LibrarySteps(test: self)
        steps.pickLibrary("Music")
        steps.showLibraryTab("playlists")
        let mix = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "Plezy Mix")).firstMatch
        if !mix.exists(within: 30) { return fail("Music's playlists list no Plezy Mix") }
        shot("music playlists")
        mix.tap()
        let play = require("music.play", timeout: 30, "Plezy Mix's Play")
        // The playlist's artwork loads before the shot.
        sleep(2)
        shot("plezy mix")
        play.tap()
        _ = waitUntil(10) { self.element("player.video").exists || self.element("music.mini").exists || self.element("music.np.screen").exists }
        shot("plezy mix play")
        record("after Plezy Mix's Play: " + openedPlayer())
        if element("player.video").exists {
            raiseControls()
            shot("plezy mix play controls")
        }

        app.terminate()
        launchDev(arguments: ["--dev-server", Self.server, "--dev-open-music", "album=Sine Album"])
        let albumPlay = require("music.play", timeout: 90, "Sine Album's Play")
        // The album's artwork loads before the shot.
        sleep(3)
        shot("sine album")
        albumPlay.tap()
        _ = waitUntil(10) { self.element("player.video").exists || self.element("music.mini").exists || self.element("music.np.screen").exists }
        shot("sine album play")
        record("after Sine Album's Play: " + openedPlayer())
    }

    /// Search → `show` → its page.
    private func openShow(_ show: String) {
        let field = requireSearchField(timeout: 90, "Search's field")
        let hasFocus = { field.value(forKey: "hasKeyboardFocus") as? Bool == true }
        for _ in 0..<3 where !hasFocus() {
            field.tap()
            _ = waitUntil(2, hasFocus)
        }
        field.typeText(show)
        let result = app.descendants(matching: .any)
            .matching(NSPredicate(format: "identifier BEGINSWITH 'search.result.' AND label == %@", show)).firstMatch
        if !result.exists(within: 30) { return fail("typing \(show) lists no \(show)") }
        _ = waitUntil(5) { result.isHittable }
        result.tap()
        require("detail.title", timeout: 30, "\(show)'s title")
    }

    /// Season 1 picked where the show has season chips (one with a single season has none), then the row of `title`
    /// tapped.
    private func tapEpisodeRow(_ title: String) {
        let season = element("detail.season.1")
        let row = app.descendants(matching: .any)
            .matching(NSPredicate(format: "identifier BEGINSWITH 'detail.episode.' AND NOT (identifier ENDSWITH '.menu') AND label CONTAINS %@", title)).firstMatch
        if season.exists(within: 10), !season.isSelected { season.tap() }
        if !row.exists(within: 20) { return fail("Season 1 lists no \(title)") }
        _ = waitUntil(5) { row.isHittable }
        for _ in 0..<6 where !row.isHittable { app.swipeUp() }
        shot("show page \(title)")
        row.tap()
    }

    /// The player as it opened: paused with its controls up (shot), then its queue sheet (shot), each with a note.
    private func capturePlayer(_ name: String) {
        if UIDevice.current.userInterfaceIdiom == .phone { turn(to: .landscapeLeft) }
        require("player.video", timeout: 90, "the player")
        if !waitUntil(30, { self.state("firstFrame") == "true" }) { fail("no first frame: \(stateReading)") }
        // The episode plays a few seconds before the pause.
        sleep(4)
        raiseControls()
        tapControl("player.playPause")
        if !waitUntil(5, { self.element("player.playPause").label == "Play" }) { record("the video didn't pause: \(stateReading)") }
        raiseControls()
        shot("\(name) controls")
        record("\(name) controls: " + controlsReading())
        raiseControls()
        guard element("player.queue").exists(within: 3) else {
            record("\(name): no queue button")
            return shot("\(name) no queue button")
        }
        // The controls can go down between the look and the tap, which then lands on the video: tapped again.
        let sheet = element("player.queue.sheet")
        for _ in 0..<3 where !sheet.exists {
            tapControl("player.queue")
            _ = sheet.exists(within: 5)
        }
        if !sheet.exists { return fail("the queue button opens no sheet: \(stateReading)") }
        _ = element("player.menu.item.0").exists(within: 5)
        shot("\(name) queue")
        let rows = (0..<60).map { element("player.menu.item.\($0)") }.prefix { $0.exists }
        record("\(name) queue: " + rows.enumerated().map { "\($0.offset): \($0.element.label)\($0.element.isSelected ? " [playing]" : "")" }.joined(separator: " | "))
        dismissSheet(sheet, close: "player.menu.close")
    }

    private func raiseControls() {
        for _ in 0..<3 where state("controls") == "false" || !element("player.playPause").exists {
            if state("controls") == "false" { element("player.video").tap() }
            _ = waitUntil(3) { self.state("controls") == "true" && self.element("player.playPause").exists }
        }
    }

    /// A control tapped where it shows. While the video plays the controls hide on their timer, and a tap as it runs out
    /// lands on controls going away: they are let go down first and brought up anew, so the tap comes early in the timer.
    private func tapControl(_ id: String) {
        for _ in 0..<3 {
            if element("player.nowPlaying").label.contains("state=playing") {
                _ = waitUntil(6) { self.state("controls") == "false" }
            }
            raiseControls()
            if let frame = try? element(id).snapshot().frame {
                app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: frame.midX, dy: frame.midY)).tap()
                return
            }
        }
        fail("no \(id) to tap: \(stateReading)")
    }
    #endif

    #if os(tvOS)
    /// The first episode opened directly (`--dev-play` by title), its controls up and paused, then its panel's queue tab.
    func testFirstEpisodeOnTv() throws {
        try launchAsNewAccount(["--dev-play", "\(Self.kind):Maestro Episode 1"])
        captureTvPlayer("episode 1")
    }

    /// The second episode opened directly.
    func testMiddleEpisodeOnTv() throws {
        try launchAsNewAccount(["--dev-play", "\(Self.kind):Maestro Episode 2"])
        captureTvPlayer("episode 2")
    }

    /// Yume Anime's first episode opened directly: nothing comes before it in its show.
    func testAnimeFirstEpisodeOnTv() throws {
        try launchAsNewAccount(["--dev-play", "\(Self.kind):Yume Dawn"])
        captureTvPlayer("anime episode 1")
    }

    private func captureTvPlayer(_ name: String) {
        require("player.video", timeout: 90, "the player")
        if !waitUntil(30, { self.state("firstFrame") == "true" }) { fail("no first frame: \(stateReading)") }
        // The episode plays a few seconds before the pause.
        sleep(4)
        for _ in 0..<3 where !element("player.scrub").exists {
            XCUIRemote.shared.press(.up)
            _ = element("player.scrub").exists(within: 3)
        }
        XCUIRemote.shared.press(.playPause)
        // The pause lands before the controls are raised; nothing signals it.
        sleep(2)
        for _ in 0..<3 where !element("player.scrub").exists {
            XCUIRemote.shared.press(.up)
            _ = element("player.scrub").exists(within: 3)
        }
        shot("\(name) controls")
        record("\(name) controls: " + tvReading())
        XCUIRemote.shared.press(.down)
        let tabs = ["chapters", "queue", "info"].map { "player.panel.\($0)" }
        guard waitUntil(5, { tabs.contains { self.element($0).exists } }) else {
            shot("\(name) no panel")
            return record("\(name): Down opened no panel")
        }
        // The panel's slide-in ends before the shot.
        sleep(1)
        shot("\(name) panel")
        // Up from a card to the tabs, then along them to Queue.
        let shown = tabs.filter { element($0).exists }
        for _ in 0..<8 where focusedId != "player.panel.queue" {
            if let from = shown.firstIndex(of: focusedId), let to = shown.firstIndex(of: "player.panel.queue") {
                XCUIRemote.shared.press(to > from ? .right : .left)
            } else {
                XCUIRemote.shared.press(.up)
            }
            _ = waitUntil(1) { self.focusedId == "player.panel.queue" }
        }
        _ = element("player.menu.item.0").exists(within: 5)
        shot("\(name) panel queue")
        let rows = (0..<60).map { element("player.menu.item.\($0)") }.prefix { $0.exists }
        record("\(name) queue (focus \(focusedId)): " + rows.enumerated().map { "\($0.offset): \($0.element.label)\($0.element.isSelected ? " [playing]" : "")" }.joined(separator: " | "))
    }

    private var focusedId: String {
        let focused = app.descendants(matching: .any).matching(NSPredicate(format: "hasFocus == true")).firstMatch
        return (try? focused.snapshot())?.identifier ?? "nothing"
    }

    private func tvReading() -> String {
        ["player.title", "player.previous", "player.next", "player.position", "player.remaining"].map { id in
            let found = element(id)
            return found.exists ? "\(id)=\(found.label) enabled=\(found.isEnabled)" : "\(id)=absent"
        }.joined(separator: "; ") + "\nstate: \(stateReading)"
    }
    #endif

    #if os(macOS)
    /// The first episode opened directly (`--dev-play` by title), its controls up and paused, then its queue sheet.
    func testFirstEpisodeOnMac() throws {
        try launchAsNewAccount(["--dev-play", "\(Self.kind):Maestro Episode 1"])
        captureMacPlayer("episode 1")
    }

    /// Yume Anime's first episode opened directly: nothing comes before it in its show.
    func testAnimeFirstEpisodeOnMac() throws {
        try launchAsNewAccount(["--dev-play", "\(Self.kind):Yume Dawn"])
        captureMacPlayer("anime episode 1")
    }

    /// Plezy Mix (`--dev-playlist`, the server's own account, which holds it) and its Play: which player opens.
    func testMusicPlaylistPlayOnMac() throws {
        launchDev(arguments: ["--dev-server", Self.server, "--dev-playlist", "\(Self.kind):Plezy Mix"])
        let play = require("music.play", timeout: 60, "Plezy Mix's Play")
        sleep(2)
        shot("plezy mix")
        play.click()
        sleep(8)
        shot("plezy mix play")
        record("after Plezy Mix's Play: " + openedPlayer())
    }

    /// The player as it opened: paused with its controls up (shot), then its queue sheet (shot), each with a note. A
    /// click on the video toggles playback here, so the controls come up on the pointer moving over it.
    private func captureMacPlayer(_ name: String) {
        require("player.video", timeout: 90, "the player")
        if !waitUntil(30, { self.state("firstFrame") == "true" }) { fail("no first frame: \(stateReading)") }
        sleep(4)
        clickControl("player.playPause")
        if !waitUntil(5, { self.element("player.playPause").label == "Play" }) { record("the video didn't pause: \(stateReading)") }
        hoverControls()
        shot("\(name) controls")
        record("\(name) controls: " + controlsReading())
        hoverControls()
        guard element("player.queue").exists(within: 3) else {
            record("\(name): no queue button")
            return shot("\(name) no queue button")
        }
        let sheet = element("player.queue.sheet")
        for _ in 0..<3 where !sheet.exists {
            clickControl("player.queue")
            _ = sheet.exists(within: 5)
        }
        if !sheet.exists { return fail("the queue button opens no sheet: \(stateReading)") }
        sleep(2)
        shot("\(name) queue")
        let rows = (0..<60).map { element("player.menu.item.\($0)") }.prefix { $0.exists }
        record("\(name) queue: " + rows.enumerated().map { "\($0.offset): \($0.element.label)\($0.element.isSelected ? " [playing]" : "")" }.joined(separator: " | "))
        dismissSheet(sheet, close: "player.menu.close")
    }

    /// The controls brought up by the pointer moving over the video (a hover where it already rests is no move).
    private func hoverControls() {
        let video = element("player.video")
        for _ in 0..<3 where state("controls") == "false" || !element("player.playPause").exists {
            video.coordinate(withNormalizedOffset: CGVector(dx: 0.3, dy: 0.3)).hover()
            video.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).hover()
            _ = waitUntil(3) { self.state("controls") == "true" && self.element("player.playPause").exists }
        }
    }

    /// A control clicked, the controls brought up first (they hide on their timer).
    private func clickControl(_ id: String) {
        hoverControls()
        let control = element(id)
        guard control.exists(within: 3) else { return fail("no \(id) to click: \(stateReading)") }
        control.click()
    }
    #endif

    #if !os(tvOS)
    private func openedPlayer() -> String {
        "video player (player.video): \(element("player.video").exists); mini player (music.mini): \(element("music.mini").exists); "
            + "Mac music bar (music.bar): \(element("music.bar").exists); Now Playing (music.np.screen): \(element("music.np.screen").exists)"
    }

    private func controlsReading() -> String {
        func read(_ id: String) -> String {
            guard let found = try? element(id).snapshot() else { return "\(id)=absent" }
            let value = found.value as? String ?? ""
            return "\(id)=\(found.label)\(value.isEmpty ? "" : " (\(value))") enabled=\(found.isEnabled)"
        }
        let probe = element("player.nowPlaying")
        return ["player.title", "player.previous", "player.next", "player.position", "player.remaining"].map(read).joined(separator: "; ")
            + "\nstate: \(stateReading)\nnowPlaying: \(probe.exists ? (probe.value as? String ?? probe.label) : "absent")"
    }
    #endif

    #if !os(iOS)
    private static var kind: String { String(server.prefix { $0 != "=" }) }
    #endif

    private var stateReading: String {
        let probe = element("player.state")
        guard probe.exists else { return "" }
        if let value = probe.value as? String, !value.isEmpty { return value }
        return probe.label
    }

    private func state(_ key: String) -> String {
        stateReading.components(separatedBy: "; ").first { $0.hasPrefix("\(key)=") }.map { String($0.dropFirst(key.count + 1)) } ?? ""
    }

    private func record(_ text: String) {
        let note = XCTAttachment(string: text)
        note.name = "note \(text.prefix { $0 != ":" })"
        note.lifetime = .keepAlways
        add(note)
    }
}
