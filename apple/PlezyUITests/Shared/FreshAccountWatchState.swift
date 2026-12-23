import Foundation
import XCTest

/// A new account on a test server comes with no watch records of its own, yet on the lab's Jellyfin it can start with
/// the records of accounts removed before it (Maestro Episode 2 played, left by the test that last made and removed an
/// account). The tests that make their own account blank it right after making it, so each starts from nothing watched,
/// started or played lately, and then sets what it needs.
enum FreshAccountWatchState {
    /// What the server's API answers a call: `method` `url` with a JSON `body`, signed in as the new account.
    typealias Call = (_ method: String, _ url: String, _ body: [String: Any]?) throws -> [String: Any]

    /// The played date a blanked item keeps: the API can't clear one, and a date this old is out of every Next Up and
    /// Continue Watching cutoff.
    private static let longAgo = "2001-01-01T00:00:00.0000000Z"

    /// Sets every video and track of `user`'s libraries that is played, started or played since 2001 back to unplayed,
    /// at its start, played in 2001. `kind` is `jellyfin` or `emby` (their user-data endpoints differ).
    static func blank(kind: String, base: String, user: String, call: Call) throws {
        let found = try call("GET", "\(base)/Users/\(user)/Items?Recursive=true&IncludeItemTypes=Movie,Episode,Video,MusicVideo,Audio&Fields=UserData&EnableImages=false", nil)
        for item in found["Items"] as? [[String: Any]] ?? [] {
            guard let id = item["Id"] as? String, let data = item["UserData"] as? [String: Any] else { continue }
            let played = data["Played"] as? Bool ?? false
            let position = data["PlaybackPositionTicks"] as? Int ?? 0
            let lastPlayed = data["LastPlayedDate"] as? String ?? ""
            guard played || position > 0 || lastPlayed.prefix(4) > "2001" else { continue }
            let path = kind == "jellyfin" ? "/UserItems/\(id)/UserData?userId=\(user)" : "/Users/\(user)/Items/\(id)/UserData"
            _ = try call("POST", base + path, ["Played": false, "PlaybackPositionTicks": 0, "PlayCount": 0, "LastPlayedDate": longAgo])
        }
    }
}

/// Shared Jellyfin/Emby test-server HTTP helper and throwaway account lifecycle for UI tests.
struct MediaBrowserTestAccount {
    struct Failure: LocalizedError, CustomStringConvertible {
        let description: String
        var errorDescription: String? { description }
    }

    let spec: String
    let kind: String
    let base: String
    let adminToken: String
    let token: String
    let user: String
    let client: String

    static let defaultClient = makeClient()

    /// A new device: Jellyfin signs out a user's earlier sign-in on the same one, another run's too.
    static func makeClient() -> String {
        "MediaBrowser Client=\"Plezy UI tests\", Device=\"ui-tests\", DeviceId=\"plezy-ui-tests-\(UUID().uuidString)\", Version=\"1\""
    }

    static func create(
        on server: String,
        allowedKinds: Set<String> = ["jellyfin", "emby"],
        skipReason: ((String) -> String)? = nil
    ) throws -> MediaBrowserTestAccount {
        guard let equals = server.firstIndex(of: "="), let at = server.lastIndex(of: "@") else {
            throw Failure(description: "no <kind>=<user>:<password>@<url> in \(server)")
        }
        let kind = String(server[..<equals])
        guard allowedKinds.contains(kind) else {
            throw XCTSkip(skipReason?(kind) ?? "\(kind) has no account API here")
        }
        let credentials = server[server.index(after: equals)..<at].split(separator: ":", maxSplits: 1, omittingEmptySubsequences: false).map(String.init)
        let base = String(server[server.index(after: at)...])
        let client = makeClient()
        let admin = try call("POST", "\(base)/Users/AuthenticateByName", client: client, token: nil, body: ["Username": credentials[0], "Pw": credentials.count > 1 ? credentials[1] : ""])
        guard let adminToken = admin["AccessToken"] as? String else { throw Failure(description: "the administrator's sign-in answered no token") }
        let name = "ui-tests-\(UUID().uuidString.prefix(8).lowercased())"
        let created = try call("POST", "\(base)/Users/New", client: client, token: adminToken, body: ["Name": name])
        let createdId = created["Id"] as? String
        let auth: [String: Any]
        do {
            auth = try call("POST", "\(base)/Users/AuthenticateByName", client: client, token: nil, body: ["Username": name, "Pw": ""])
        } catch {
            if let createdId { _ = try? call("DELETE", "\(base)/Users/\(createdId)", client: client, token: adminToken) }
            throw error
        }
        guard let token = auth["AccessToken"] as? String, let user = (auth["User"] as? [String: Any])?["Id"] as? String ?? createdId else {
            if let createdId { _ = try? call("DELETE", "\(base)/Users/\(createdId)", client: client, token: adminToken) }
            throw Failure(description: "the new account's sign-in answered no token")
        }
        let account = MediaBrowserTestAccount(spec: "\(kind)=\(name):@\(base)", kind: kind, base: base, adminToken: adminToken, token: token, user: user, client: client)
        do {
            try FreshAccountWatchState.blank(kind: kind, base: base, user: user) { try call($0, $1, client: client, token: token, body: $2) }
        } catch {
            try? account.remove()
            throw error
        }
        return account
    }

    func remove() throws {
        _ = try Self.call("DELETE", "\(base)/Users/\(user)", client: client, token: adminToken)
    }

    func call(_ method: String, _ path: String, body: [String: Any]? = nil) throws -> [String: Any] {
        try Self.call(method, base + path, client: client, token: token, body: body)
    }

    /// The episode `title` of `show` `seconds` in, unwatched, played just now: in Continue Watching.
    func setResume(_ show: String, _ title: String, seconds: Int) throws {
        let query = show.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? show
        let found = try call("GET", "/Users/\(user)/Items?Recursive=true&IncludeItemTypes=Series&SearchTerm=\(query)")
        guard let showId = (found["Items"] as? [[String: Any]])?.first(where: { $0["Name"] as? String == show })?["Id"] as? String else {
            throw Failure(description: "the test server has no show \(show)")
        }
        let episodes = try call("GET", "/Shows/\(showId)/Episodes?UserId=\(user)")
        guard let id = ((episodes["Items"] as? [[String: Any]]) ?? []).first(where: { $0["Name"] as? String == title })?["Id"] as? String else {
            throw Failure(description: "the test server has no \(title)")
        }
        let date = ISO8601DateFormatter().string(from: Date())
        let path = kind == "jellyfin" ? "/UserItems/\(id)/UserData?userId=\(user)" : "/Users/\(user)/Items/\(id)/UserData"
        _ = try call("POST", path, body: ["PlaybackPositionTicks": seconds * 10_000_000, "Played": false, "LastPlayedDate": date])
    }

    static func call(
        _ method: String,
        _ url: String,
        client: String = defaultClient,
        token: String?,
        body: [String: Any]? = nil,
        wrapArray: Bool = false
    ) throws -> [String: Any] {
        guard let endpoint = URL(string: url) else { throw Failure(description: "bad url \(url)") }
        var request = URLRequest(url: endpoint, timeoutInterval: 15)
        request.httpMethod = method
        request.setValue(client, forHTTPHeaderField: "X-Emby-Authorization")
        if let token { request.setValue(token, forHTTPHeaderField: "X-Emby-Token") }
        if let body {
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.httpBody = try JSONSerialization.data(withJSONObject: body)
        }
        let done = DispatchSemaphore(value: 0)
        nonisolated(unsafe) var answer: Result<[String: Any], any Error> = .failure(Failure(description: "\(method) \(url) never answered"))
        URLSession.shared.dataTask(with: request) { data, response, error in
            defer { done.signal() }
            if let error { answer = .failure(error); return }
            let status = (response as? HTTPURLResponse)?.statusCode ?? 0
            guard (200..<300).contains(status) else { answer = .failure(Failure(description: "\(method) \(url) answered \(status)")); return }
            let json = data.flatMap { try? JSONSerialization.jsonObject(with: $0) }
            if wrapArray, let list = json as? [Any] {
                answer = .success(["list": list])
            } else {
                answer = .success(json as? [String: Any] ?? [:])
            }
        }.resume()
        done.wait()
        return try answer.get()
    }
}
