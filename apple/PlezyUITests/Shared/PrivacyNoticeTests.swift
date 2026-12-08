import XCTest

/// Settings › Crash Reporting says what a report holds (iPhone).
final class PrivacyNoticeTests: PlezyUITestCase {
    #if os(iOS)
    func testCrashReportingSaysWhatItSends() {
        launchDev(arguments: ["--dev-server", "jellyfin=maestro:maestro@http://192.168.0.15:28096", "--dev-open", "settings"])
        require("settings.screen", timeout: 30, "Settings")
        let crash = element("settings.row.crash_reporting")
        for _ in 0..<10 where !(crash.exists && crash.isHittable) { app.swipeUp() }
        let says = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", "Sends crashes and errors")).firstMatch
        if !says.exists(within: 5) { fail("Crash Reporting doesn't say what a report holds") }
        // A shot once the scroll has settled.
        Thread.sleep(forTimeInterval: 1)
        shot("crash reporting")
    }
    #endif
}
