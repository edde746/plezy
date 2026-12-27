import XCTest

/// A profile switch held by a server that takes the connection and never answers (`--dev-second-profile` on a proxy
/// that holds every request), opened by a `plezy://open?profile=` link: "Switching profile…" (`app.switching`) covers
/// the app and takes no input (Back, the remote's Menu, Escape, a tap or click), then the switch goes on once the
/// other server of the profile has answered, onto that profile's Home.
final class ProfileSwitchTests: PlezyUITestCase {
    func testAHeldSwitchTakesNoInputThenShowsTheNewProfilesHome() throws {
        guard let upstream = ServerProxy.upstream(of: Self.testServer), let silent = ServerProxy(upstream: upstream) else {
            return fail("no silent server on the loopback")
        }
        addTeardownBlock { silent.stop() }
        silent.hold(everyPathContaining: "/")
        launchDev(arguments: ["--dev-server", Self.testServer, "--dev-second-profile", silent.url])
        let hub = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'hub.'")).firstMatch
        if !hub.exists(within: 60) { return fail("Home shows none of the server's hubs") }
        // The second profile is added once the sign-in is done, as Home fills in.
        sleep(2)
        shot("before the switch")

        openFromOutside(try XCTUnwrap(URL(string: "plezy://open?profile=dev-second")))
        let cover = require("app.switching", timeout: 10, "the switch's cover")
        shot("switch cover")
        #if os(tvOS)
        XCUIRemote.shared.press(.menu)
        XCUIRemote.shared.press(.left)
        XCUIRemote.shared.press(.select)
        #elseif os(macOS)
        app.typeKey(XCUIKeyboardKey.escape, modifierFlags: [])
        cover.click()
        #else
        cover.tap()
        // Back on iPhone and iPad: the swipe from the leading edge.
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.01, dy: 0.5)).press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.8, dy: 0.5)))
        #endif
        XCTAssertEqual(app.state, .runningForeground, "an input under the cover left the app")
        XCTAssertTrue(cover.exists, "an input under the cover took it away")
        XCTAssertFalse(element("shell.exitPrompt").exists, "Back reached the screens under the cover")
        shot("switch cover after input")

        if !cover.waitForNonExistence(timeout: 30) { return fail("the switch's cover stays") }
        shot("first frame after the cover")
        if !hub.exists(within: 30) { return fail("the second profile's Home shows none of the server's hubs") }
        XCTAssertFalse(element("shell.exitPrompt").exists, "Back under the cover armed the exit")
        #if os(tvOS)
        let focused = focusedId
        XCTAssertNotEqual(focused, "nothing", "nothing has focus on the new Home")
        print("focus after the switch: \(focused)")
        #endif
        shot("after the switch")
    }
}
