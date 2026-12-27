import XCTest

/// A `plezy://play` link opened from outside the app, as a browser or another app opens it.
final class PlayLinkTests: PlezyUITestCase {
    /// A link to an item whose server no longer answers (the test server behind a proxy of the test's own, stopped once
    /// Home has loaded) says that the server couldn't be reached, and opens no player; so does one to a server the
    /// session never reached (the test Emby's, which it never signed in to), once the link has waited for it.
    func testALinkToAnUnreachableServerSaysSo() throws {
        let server = Self.testServer
        guard let upstream = ServerProxy.upstream(of: server), let proxy = ServerProxy(upstream: upstream) else {
            return fail("no proxy in front of the test server")
        }
        addTeardownBlock { proxy.stop() }
        let info = try JSONSerialization.jsonObject(with: Data(contentsOf: upstream.appendingPathComponent("System/Info/Public")))
        let serverId = try XCTUnwrap((info as? [String: Any])?["Id"] as? String, "the test server's id")
        launchDev(arguments: ["--dev-server", proxy.server(for: server)])
        let hub = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'hub.'")).firstMatch
        if !hub.exists(within: 60) { return fail("Home shows none of the server's hubs") }
        proxy.stop()
        let link = try XCTUnwrap(URL(string: "plezy://play?server=\(serverId)&id=53a72229cd0ed5cfd0cb5f9a1b251a35"))
        let opened = Date()
        openFromOutside(link)
        let message = element("app.linkMessage")
        let shown = message.exists(within: 40)
        let after = Date().timeIntervalSince(opened)
        let said = shown ? text(message) : ""
        shot("unreachable server link")
        XCTAssertTrue(shown, "no message within 40 s of the link")
        if shown {
            XCTAssertEqual(said, "Couldn't reach the server for this link.")
            print("the message showed \(Int(after)) s after the link")
        }
        XCTAssertFalse(element("player.video").exists, "a player opened")
        XCTAssertTrue(message.waitForNonExistence(timeout: 10), "the first message stays")

        let emby = try JSONSerialization.jsonObject(with: Data(contentsOf: try XCTUnwrap(URL(string: "\(Self.testEmby)/System/Info/Public"))))
        let embyId = try XCTUnwrap((emby as? [String: Any])?["Id"] as? String, "the test Emby's id")
        let unreached = Date()
        openFromOutside(try XCTUnwrap(URL(string: "plezy://play?server=\(embyId)&id=1")))
        let again = message.exists(within: 40)
        let waited = Date().timeIntervalSince(unreached)
        let saidAgain = again ? text(message) : ""
        shot("never reached server link")
        XCTAssertTrue(again, "no message within 40 s of the link to a server never reached")
        if again {
            XCTAssertEqual(saidAgain, "Couldn't reach the server for this link.")
            print("the message showed \(Int(waited)) s after the link to a server never reached")
        }
        XCTAssertFalse(element("player.video").exists, "a player opened")
    }
}
