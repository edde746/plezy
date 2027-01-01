import XCTest

/// `plezy://open` links to titles and `plezy://play` links to playlists, opened from outside the app over the test server.
final class OpenLinkTests: PlezyUITestCase {
    private static let film = "53a72229cd0ed5cfd0cb5f9a1b251a35"
    private static let movie = "1b0e5283d5d44afb97fb043e603c067a"
    private static let show = "5b74bc608d2c17bbdaca20722f5552e9"
    private static let episode = "dd7d821691e4c6d51961a8d25845beb1"
    private static let album = "88e4472138cedd83e984684f0c20e86e"

    /// From Home a movie's link opens its page; from there an episode's link opens its show's page at that episode, and
    /// Back returns to the movie's. A link to an album says it isn't valid.
    func testLinksOpenTheTitlesPages() throws {
        launchDev(arguments: ["--dev-server", Self.testServer])
        continueAfterFailure = true
        let hub = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'hub.'")).firstMatch
        if !hub.exists(within: 60) { return fail("Home shows none of the server's hubs") }

        try open(Self.movie)
        requirePage("Maestro Movie")
        shot("movie", settled: true)

        try open(Self.episode)
        requirePage("Maestro Show")
        let episode = app.descendants(matching: .any)
            .matching(NSPredicate(format: "identifier BEGINSWITH 'detail.episode.' AND label CONTAINS 'Maestro Episode 3'")).firstMatch
        XCTAssertTrue(episode.exists(within: 20), "the show's page lists no Maestro Episode 3")
        shot("episode", settled: true)
        #if !os(tvOS)
        XCTAssertTrue(waitUntil(5) { episode.isHittable }, "Maestro Episode 3 is off the screen")
        #endif

        try open(Self.album)
        let message = element("app.linkMessage")
        XCTAssertTrue(message.exists(within: 20), "no message for a link to an album")
        if message.exists { XCTAssertEqual(text(message), "This Plezy link isn't valid.") }
        shot("album")
    }

    /// A link while a video plays closes the player and shows the title's page.
    func testALinkEndsTheVideo() throws {
        launchDev(arguments: ["--dev-server", Self.testServer, "--dev-play", "jellyfin:\(Self.film)"])
        require("player.video", timeout: 90, "the player")
        try open(Self.show)
        requirePage("Maestro Show")
        XCTAssertTrue(element("player.video").waitForNonExistence(timeout: 10), "the player stays")
        shot("link over the player", settled: true)
        #if os(tvOS)
        XCTAssertTrue(waitUntil(5) { self.focusedId == "detail.play" }, "the focus is on \(focusedId), not Play")
        #endif
    }

    /// A playlist's link plays it by its title; a music playlist's plays it in the music player and ends the video.
    func testLinksPlayPlaylists() throws {
        launchDev(arguments: ["--dev-server", Self.testServer])
        let hub = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'hub.'")).firstMatch
        if !hub.exists(within: 60) { return fail("Home shows none of the server's hubs") }

        openFromOutside(try XCTUnwrap(URL(string: "plezy://play?type=playlist&title=binge")))
        require("player.video", timeout: 60, "the player")
        shot("playlist")

        openFromOutside(try XCTUnwrap(URL(string: "plezy://play?type=playlist&title=Plezy+Mix")))
        XCTAssertTrue(element("player.video").waitForNonExistence(timeout: 30), "the video's player stays")
        #if os(tvOS)
        require("music.np.screen", timeout: 20, "Now Playing")
        #endif
        shot("music playlist", settled: true)
    }

    #if !os(macOS)
    /// A link that starts the app opens the title's page once the app is in.
    func testALinkStartsTheApp() throws {
        app.launchArguments = ["--dev", "--dev-server", Self.testServer, "-AppleLanguages", "(en)", "-mpvMute", "YES"]
        app.open(try link(to: Self.show))
        requirePage("Maestro Show")
        shot("started by a link", settled: true)
        #if os(tvOS)
        XCTAssertTrue(waitUntil(5) { self.focusedId == "detail.play" }, "the focus is on \(focusedId), not Play")
        #endif
    }
    #endif

    private func requirePage(_ title: String) {
        let shown = app.descendants(matching: .any).matching(NSPredicate(
            format: "identifier == 'detail.title' AND (label CONTAINS %@ OR value CONTAINS %@)", title, title
        )).firstMatch
        if !shown.exists(within: 60) { fail("no page of \(title)") }
    }

    private func open(_ item: String) throws {
        openFromOutside(try link(to: item))
    }

    private func link(to item: String) throws -> URL {
        let address = try XCTUnwrap(ServerProxy.upstream(of: Self.testServer), "the test server's address")
        let info = try JSONSerialization.jsonObject(with: Data(contentsOf: address.appendingPathComponent("System/Info/Public")))
        let server = try XCTUnwrap((info as? [String: Any])?["Id"] as? String, "the test server's id")
        return try XCTUnwrap(URL(string: "plezy://open?server=\(server)&id=\(item)"))
    }
}
