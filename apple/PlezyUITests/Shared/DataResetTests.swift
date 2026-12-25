import SQLite3
import XCTest

/// The product's starts that fail. Over a database an unreleased build changed in place (a column this version has, gone): the
/// startup failure screen says the saved data can't be read and offers Reset app data; confirmed, the app starts over
/// at the sign-in.
final class DataResetTests: PlezyUITestCase {
    /// The earlier releases' database on this device is damaged: the failure screen opens on Retry and offers to start
    /// without that data, which asks first; the question closes again, and confirmed, the app starts at the sign-in.
    func testAFailedImportCanBeLeftBehind() throws {
        #if os(macOS)
        throw XCTSkip("the Mac's earlier releases kept their data outside what the runner may write")
        #else
        // The first launch installs the app and makes its container; this one opens no database of the product's.
        launchDev()
        app.terminate()
        let database = try databasePath()
        #if os(tvOS)
        let earlier = "Library/Caches/Documents/plezy_downloads.db"
        // A start keeps a recovery copy of the database in the user defaults, which brings back that the import ran.
        if FileManager.default.fileExists(atPath: database) { throw XCTSkip("the app has run on this simulator before") }
        #else
        let earlier = "Documents/plezy_downloads.db"
        #endif
        for suffix in ["", "-wal", "-shm"] { try? FileManager.default.removeItem(atPath: database + suffix) }
        let damaged = URL(fileURLWithPath: try containerPath(earlier))
        XCTAssertFalse(damaged.path.contains("/none/"), "the app has no container yet")
        try FileManager.default.createDirectory(at: damaged.deletingLastPathComponent(), withIntermediateDirectories: true)
        try Data(repeating: 0x55, count: 4096).write(to: damaged)
        addTeardownBlock { try? FileManager.default.removeItem(at: damaged) }

        launchProduct()
        let skip = require("startup.skipImport", timeout: 60, "the start over the damaged database")
        #if os(tvOS)
        let retry = require("startup.retry", "Retry")
        XCTAssertTrue(waitUntil(3) { retry.hasFocus || self.focusedElement.frame == retry.frame }, "the screen opens on Retry")
        #endif
        shot("failed-import")
        activate(skip)
        let cancel = require("startup.skipImportConfirm.cancel", "the question")
        #if os(tvOS)
        let confirm = element("startup.skipImportConfirm.confirm")
        XCTAssertTrue(waitUntil(5) { cancel.hasFocus || self.focusedElement.frame == cancel.frame }, "the question opens on Cancel")
        // It takes no press while it still animates in: it does once the focus moves.
        XCTAssertTrue(waitUntil(5) {
            XCUIRemote.shared.press(.up)
            return confirm.hasFocus || self.focusedElement.frame == confirm.frame
        }, "the question takes the remote")
        #endif
        shot("skip-question")
        #if os(tvOS)
        XCUIRemote.shared.press(.menu)
        #else
        cancel.tap()
        #endif
        XCTAssertTrue(waitUntil(5) { !cancel.exists }, "the question closes")
        XCTAssertTrue(skip.exists, "the failure screen stays")
        activate(skip)
        activate(require("startup.skipImportConfirm.confirm", "the question again"))
        require("signin.screen", timeout: 60, "the start without the old data")
        #endif
    }

    func testUnreadableDataOffersAResetThatStartsOver() throws {
        let database = try databasePath()
        // A first start: the app's own database, whatever an earlier run left.
        for suffix in ["", "-wal", "-shm"] { try? FileManager.default.removeItem(atPath: database + suffix) }
        launchProduct()
        require("signin.screen", timeout: 60, "the first start")
        app.terminate()

        try execute("ALTER TABLE downloaded_media DROP COLUMN transcode_quality", in: try databasePath())
        launchProduct()
        let reset = require("startup.reset", timeout: 60, "the start over the changed database")
        shot("unreadable")
        activate(reset)
        let confirm = require("startup.resetConfirm.confirm", "the reset's confirmation")
        shot("confirm")
        activate(confirm)
        require("signin.screen", timeout: 60, "the start after the reset")
        shot("after-reset")
    }

    /// Taps (clicks; on Apple TV, focuses and selects) `target`.
    private func activate(_ target: XCUIElement) {
        #if os(tvOS)
        // The screen or the question takes no press while it still animates in; paced presses, which the focus
        // engine would otherwise coalesce. The question opens on Cancel, Reset beside it.
        Thread.sleep(forTimeInterval: 1)
        // A question's button carries its identifier on an inner element; the focus is on the button around it.
        let focused = { self.focusedElement }
        let onTarget = { target.hasFocus || focused().frame == target.frame }
        for button in [XCUIRemote.Button.right, .right, .down, .down, .down, .up, .up, .up, .up, .up, .up] where !onTarget() {
            XCUIRemote.shared.press(button)
            _ = waitUntil(0.8) { onTarget() }
        }
        if !onTarget() { fail("\(target.identifier) never takes focus") }
        XCUIRemote.shared.press(.select)
        #elseif os(macOS)
        target.click()
        #else
        target.tap()
        #endif
    }

    /// The product's database: the Mac app's under its bundle ID (the runner's sandbox may write there, its
    /// entitlements), else in the app's data container beside the runner's in the simulator (Caches on Apple TV).
    private func databasePath() throws -> String {
        #if os(macOS)
        let home = String(cString: try XCTUnwrap(getpwuid(getuid())).pointee.pw_dir)
        return home + "/Library/Application Support/com.edde746.plezy.dev/databases/plezy.db"
        #else
        #if os(tvOS)
        let relative = "Library/Caches/databases/plezy.db"
        #else
        let relative = "Library/Application Support/databases/plezy.db"
        #endif
        return try containerPath(relative)
        #endif
    }

    #if !os(macOS)
    /// `relative` in the app's data container, which stands beside the runner's in the simulator.
    private func containerPath(_ relative: String) throws -> String {
        let containers = URL(fileURLWithPath: NSHomeDirectory()).deletingLastPathComponent()
        for container in try FileManager.default.contentsOfDirectory(at: containers, includingPropertiesForKeys: nil) {
            let metadata = NSDictionary(contentsOf: container.appending(path: ".com.apple.mobile_container_manager.metadata.plist"))
            if metadata?["MCMMetadataIdentifier"] as? String == "com.edde746.plezy" { return container.appending(path: relative).path }
        }
        // Not installed yet: no database to remove.
        return containers.appending(path: "none/\(relative)").path
    }
    #endif

    private func execute(_ sql: String, in path: String) throws {
        var db: OpaquePointer?
        guard sqlite3_open_v2(path, &db, SQLITE_OPEN_READWRITE, nil) == SQLITE_OK else {
            defer { sqlite3_close(db) }
            return fail("can't open \(path): \(String(cString: sqlite3_errmsg(db)))")
        }
        defer { sqlite3_close(db) }
        if sqlite3_exec(db, sql, nil, nil, nil) != SQLITE_OK { fail("\(sql): \(String(cString: sqlite3_errmsg(db)))") }
    }
}
