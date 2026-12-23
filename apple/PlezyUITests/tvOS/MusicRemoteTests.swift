import XCTest

/// The Siri Remote's Play/Pause where no player owns it: a dev session plays two tracks of the test Jellyfin server
/// (`--dev-music-url`), Now Playing is closed, and on Home each press of Play/Pause pauses the music or plays it again,
/// once per press (the app's probe of what the music published to Now Playing, `music.nowPlaying`).
final class MusicRemoteTests: PlezyUITestCase {
    /// Low Hum and High Whistle of the test Jellyfin's Sine Album, whose audio streams need no sign-in.
    private static let tracks = [
        "\(testJellyfin)/Audio/f0eca0b26388cedb10f17f4fedd66ebd/stream.flac?static=true",
        "\(testJellyfin)/Audio/5199472644a8440d91ce31322f29da4e/stream.flac?static=true",
    ]

    func testPlayPauseOffThePlayerTogglesTheMusic() {
        launchDev(arguments: ["--dev-open", "home", "--dev-music-url", Self.tracks.joined(separator: ",")])
        let probe = require("music.nowPlaying", timeout: 60, "the music probe")
        expect(probe, "playing", "the music never played")
        // Playing opens Now Playing on a TV: Menu closes it, the music playing on.
        if element("music.np.screen").exists(within: 10) {
            XCUIRemote.shared.press(.menu)
            if !element("music.np.screen").waitForNonExistence(timeout: 10) { fail("Menu didn't close Now Playing") }
        }
        require("home.screen", timeout: 30, "Home under Now Playing")
        // The music has to keep playing for a while after Now Playing closes, not just at the moment it closes.
        sleep(2)
        expect(probe, "playing", "closing Now Playing stopped the music")
        shot("home music playing")

        XCUIRemote.shared.press(.playPause)
        expect(probe, "paused", "Play/Pause on Home didn't pause the music")
        // One press is one toggle: the music stays paused.
        sleep(2)
        expect(probe, "paused", "one Play/Pause paused the music and played it again")
        shot("home music paused")

        XCUIRemote.shared.press(.playPause)
        expect(probe, "playing", "a second Play/Pause on Home didn't play the music again")
        // The music stays playing: no second toggle follows.
        sleep(2)
        expect(probe, "playing", "one Play/Pause played the music and paused it again")
    }

    /// Now Playing's second row with the remote alone: focus starts on Play/Pause, Down reaches the row under the
    /// transport, where Lyrics, Queue and the sleep timer follow one another. Queue opens the queue's panel with its
    /// Shuffle, Repeat and Clear (each a round button, filled while on) over the tracks; Menu closes it.
    func testDownFromPlayReachesLyricsQueueAndSleep() {
        launchDev(arguments: ["--dev-open", "home", "--dev-music-url", Self.tracks.joined(separator: ",")])
        let probe = require("music.nowPlaying", timeout: 60, "the music probe")
        expect(probe, "playing", "the music never played")
        if !element("music.np.screen").exists(within: 10) {
            // Not opened with the music: the sidebar's Now Playing, then its page's button. With no server the sidebar
            // has no libraries and its rows are the system's buttons, without identifiers: the row by its name.
            let row = app.buttons.matching(NSPredicate(format: "label == 'Now Playing'")).allElementsBoundByIndex
                .first { $0.frame.minX < 400 }
            guard let row else { return fail("no Now Playing row in the sidebar") }
            let rows: Set = ["Home", "Settings", "Now Playing", "Search"]
            let inPage = {
                let focused = self.app.descendants(matching: .any).matching(NSPredicate(format: "hasFocus == true")).firstMatch
                guard let here = try? focused.snapshot() else { return false }
                return !(here.frame.minX < 400 && rows.contains(here.label))
            }
            if inPage() {
                XCUIRemote.shared.press(.menu)
                if !waitUntil(5, { !inPage() }) { return fail("Menu doesn't open the sidebar") }
            }
            for _ in 0..<6 where !row.hasFocus {
                XCUIRemote.shared.press(.down)
                _ = waitUntil(2) { row.hasFocus }
            }
            if !row.hasFocus { return fail("focus never reaches the sidebar's Now Playing") }
            XCUIRemote.shared.press(.select)
            let open = require("nowPlaying.open", "the Now Playing tab's button")
            for _ in 0..<3 where !focused(open) {
                XCUIRemote.shared.press(.down)
                _ = waitUntil(0.5) { focused(open) }
            }
            XCUIRemote.shared.press(.select)
        }
        require("music.np.screen", timeout: 30, "Now Playing")
        let play = require("music.playPause", "Play/Pause")
        let lyrics = element("music.np.lyrics"), queue = element("music.np.queue"), sleepTimer = element("music.np.sleep")
        waitForFocus(play, "Play/Pause has focus as Now Playing opens")
        XCUIRemote.shared.press(.down)
        let row = [lyrics, queue, sleepTimer]
        _ = waitUntil(3) { row.contains(where: focused) }
        if !row.contains(where: focused) { return fail("Down from Play/Pause reached none of Lyrics, Queue, Sleep timer") }
        for _ in 0..<2 where !focused(lyrics) {
            XCUIRemote.shared.press(.left)
            _ = waitUntil(0.5) { focused(lyrics) }
        }
        waitForFocus(lyrics, "Lyrics leads the row")
        shot("np row lyrics")
        XCUIRemote.shared.press(.right)
        waitForFocus(queue, "Right from Lyrics reaches Queue")
        XCUIRemote.shared.press(.right)
        waitForFocus(sleepTimer, "Right from Queue reaches the sleep timer")
        shot("np row sleep")
        XCUIRemote.shared.press(.left)
        waitForFocus(queue, "Left from the sleep timer reaches Queue")
        XCUIRemote.shared.press(.select)
        for id in ["music.queue.shuffle", "music.queue.repeat", "music.queue.clear", "music.queue.0"] {
            require(id, timeout: 10, "the queue panel's \(id)")
        }
        // The panel's slide-in animation finishes before the screenshot; no element signals its end.
        Thread.sleep(forTimeInterval: 1)
        shot("queue panel")
        XCUIRemote.shared.press(.menu)
        if !element("music.queue.shuffle").waitForNonExistence(timeout: 10) { fail("Menu didn't close the queue panel") }
        require("music.np.screen", "Now Playing under the queue panel")
    }

    /// `element` has focus: itself, or (a menu's button) an element inside it.
    private func focused(_ element: XCUIElement) -> Bool {
        element.hasFocus || element.descendants(matching: .any).matching(NSPredicate(format: "hasFocus == true")).firstMatch.exists
    }

    private func waitForFocus(_ element: XCUIElement, _ what: String) {
        _ = waitUntil(5) { focused(element) }
        if !focused(element) { fail(what) }
    }

    /// Waits until the probe reads `state=<state>`; fails with `what` and the probe's label when it doesn't.
    private func expect(_ probe: XCUIElement, _ state: String, _ what: String) {
        let predicate = NSPredicate(format: "label CONTAINS %@", "state=\(state)")
        if XCTWaiter().wait(for: [expectation(for: predicate, evaluatedWith: probe)], timeout: 30) != .completed {
            fail("\(what): \(probe.label)")
        }
    }
}
