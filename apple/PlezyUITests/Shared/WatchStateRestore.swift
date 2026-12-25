import XCTest

/// The test server's watch state of the item a test class's `--dev` launches play, put back as it was when the class
/// ends. A test that plays a shared item (`--dev-play`, Maestro Episode 2) moves its resume point and its last played
/// date, and the Continue Watching tests need it where the server's seed leaves it (70 s, in progress).
///
/// For a Jellyfin `--dev-server` (`jellyfin=<user>:<password>@<url>`) and a `--dev-play` naming that kind and an item
/// id (`jellyfin:<32 hex digits>`); other servers and plays by title are left as they are. The class's first launch of
/// the item reads its state (`UserData`) and sets its resume point to the launch's start (the item's start unless the
/// test names another), so the class starts there whatever other runs left (a player test resumed at 70 s has 20 s to
/// play); its later tests find the item as the last one left it, unless one names a start of its own, where it starts
/// again (unwatched). The class's teardown (`PlezyUITestCase.tearDown()`) stops the app, so that no progress report of
/// its comes after, and writes each state back.
@MainActor
enum WatchStateRestore {
    /// The items whose state goes back as the class ends, by `--dev-server` and item (a new account's watch state is
    /// its own): the server, signed in, and the state to write.
    private static var pending: [String: (item: String, server: Server, state: Data)] = [:]

    /// Keeps the state of the item `arguments` play, its resume point set to `seconds`; the failure to report, if any.
    static func keep(_ arguments: [String], from seconds: Int = 0) -> String? {
        guard let spec = value(after: "--dev-server", in: arguments), spec.hasPrefix("jellyfin="),
              let play = value(after: "--dev-play", in: arguments)?.removingPercentEncoding,
              play.hasPrefix("jellyfin:") else { return nil }
        let item = String(play.dropFirst("jellyfin:".count))
        guard item.count == 32, item.allSatisfy(\.isHexDigit),
              let start = try? JSONSerialization.data(withJSONObject: ["PlaybackPositionTicks": seconds * 10_000_000, "Played": false]) else {
            return nil
        }
        let key = "\(spec) \(item)"
        if let kept = pending[key] {
            guard seconds > 0 else { return nil }
            return kept.server.setUserData(item, start) ? nil : "setting the resume point of \(item) failed"
        }
        guard let server = Server(spec: spec) else { return "the test server's sign-in for \(spec) failed" }
        guard let state = server.userData(item) else { return "the test server has no watch state for \(item)" }
        var restored: [String: Any] = [
            "PlaybackPositionTicks": state["PlaybackPositionTicks"] ?? 0,
            "Played": state["Played"] ?? false,
            "PlayCount": state["PlayCount"] ?? 0,
        ]
        if let date = state["LastPlayedDate"] { restored["LastPlayedDate"] = date }
        guard let body = try? JSONSerialization.data(withJSONObject: restored) else { return "no JSON for \(state)" }
        guard server.setUserData(item, start) else { return "setting the resume point of \(item) failed" }
        pending[key] = (item, server, body)
        return nil
    }

    /// The test server's watch state (`UserData`) of `item`, kept by `keep`, as it is now; nil when it can't be read.
    static func current(_ item: String) -> [String: Any]? {
        pending.values.first { $0.item == item }?.server.userData(item)
    }

    /// Stops the app and writes every kept state back; the failures to report.
    static func restoreAll() -> [String] {
        guard !pending.isEmpty else { return [] }
        XCUIApplication().terminate()
        // A report the app sent just before it stopped lands first.
        Thread.sleep(forTimeInterval: 1)
        let failures = pending.values.compactMap { kept in
            kept.server.setUserData(kept.item, kept.state) ? nil : "putting back the watch state of \(kept.item) failed"
        }
        pending = [:]
        return failures
    }

    private static func value(after option: String, in arguments: [String]) -> String? {
        guard let index = arguments.firstIndex(of: option), index + 1 < arguments.count else { return nil }
        return arguments[index + 1]
    }

    /// A Jellyfin test server, signed in as the spec's user.
    private struct Server {
        let url: String
        let token: String
        let userId: String
        private let client = MediaBrowserTestAccount.makeClient()

        /// `jellyfin=<user>:<password>@<url>`; nil when the sign-in fails.
        init?(spec: String) {
            guard let at = spec.lastIndex(of: "@") else { return nil }
            let credentials = spec[spec.index(spec.startIndex, offsetBy: "jellyfin=".count)..<at]
                .split(separator: ":", maxSplits: 1).map(String.init)
            url = String(spec[spec.index(after: at)...])
            let signIn = try? JSONSerialization.data(withJSONObject: [
                "Username": credentials.first ?? "", "Pw": credentials.count > 1 ? credentials[1] : "",
            ])
            guard let auth = Self.call(url, client, "/Users/AuthenticateByName", method: "POST", token: nil, body: signIn),
                  let token = auth["AccessToken"] as? String,
                  let userId = (auth["User"] as? [String: Any])?["Id"] as? String else { return nil }
            self.token = token
            self.userId = userId
        }

        func userData(_ item: String) -> [String: Any]? {
            Self.call(url, client, "/UserItems/\(item)/UserData?userId=\(userId)", method: "GET", token: token, body: nil)
        }

        func setUserData(_ item: String, _ body: Data) -> Bool {
            Self.call(url, client, "/UserItems/\(item)/UserData?userId=\(userId)", method: "POST", token: token, body: body) != nil
        }

        /// `method` `path` on the server, waited for; its JSON answer (an empty one for none), nil when it failed.
        private static func call(_ base: String, _ client: String, _ path: String, method: String, token: String?, body: Data?) -> [String: Any]? {
            let payload = body.flatMap { try? JSONSerialization.jsonObject(with: $0) as? [String: Any] }
            return try? MediaBrowserTestAccount.call(
                method, base + path,
                client: client,
                token: token, body: payload
            )
        }
    }
}
