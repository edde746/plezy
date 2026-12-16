import XCTest

/// A sensor housing in a corner of the screen that the safe area gives as a whole edge (the iPhone Duo's cover in
/// landscape: its camera, an 82 pt safe area across the edge its corner is on), read from the player's probe
/// `player.screenCorners`: the bar along that edge stays along it and keeps clear of the housing at its side. The video
/// is `PLEZY_MEDIA_URL` (TEST_ENV MEDIA_URL=…), else Apple's public HLS sample. Skipped where the screen has no such
/// housing.
final class PlayerCornerHousingTests: PlezyUITestCase {
    private var mediaUrl: String {
        ProcessInfo.processInfo.environment["PLEZY_MEDIA_URL"]
            ?? "https://devstreaming-cdn.apple.com/videos/streaming/examples/img_bipbop_adv_example_fmp4/master.m3u8"
    }

    func testBarsKeepClearOfACornerHousingAlongTheirEdge() throws {
        launchDev(arguments: ["--url", mediaUrl])
        let engine = require("player.engine", timeout: 60, "the player's engine probe")
        if !waitUntil(60, { Self.reading(engine).contains("ao=") && !Self.reading(engine).contains("ao=none") }) {
            return fail("the video never started: \(Self.reading(engine))")
        }
        // Paused, the controls stay up.
        let playPause = element("player.playPause")
        for _ in 0..<3 where !(playPause.exists && playPause.isHittable) {
            element("player.video").tap()
            _ = waitUntil(3) { playPause.exists && playPause.isHittable }
        }
        playPause.tap()
        let probe = require("player.screenCorners", "the player's screen corners probe")
        guard let housings = housings(Self.reading(probe)) else {
            return fail("no safe area and corners in the probe: \(Self.reading(probe))")
        }
        try XCTSkipIf(housings.isEmpty, "no sensor housing in a corner: \(Self.reading(probe))")
        let top = require("player.bar.top", "the top bar")
        let bottom = require("player.bar.bottom", "the bottom bar")
        shot("controls beside the housing")
        for housing in housings {
            let bar = housing.onTop ? top : bottom
            // The bar's own elements: its frame as reported can take in its padding.
            let parts = bar.descendants(matching: .any).allElementsBoundByIndex.filter { !$0.frame.isEmpty }
            guard !parts.isEmpty else { return fail("\(bar.identifier) holds nothing") }
            for part in parts {
                XCTAssertFalse(part.frame.intersects(housing.frame), "\(part.identifier) \(part.frame) clear of the housing \(housing.frame)")
            }
            let drawn = parts.map(\.frame).reduce(CGRect.null) { $0.union($1) }
            let alongEdge = housing.onTop ? drawn.minY < housing.frame.maxY : drawn.maxY > housing.frame.minY
            XCTAssertTrue(alongEdge, "\(bar.identifier) \(drawn) along its edge beside the housing \(housing.frame), not past it")
        }
    }

    /// The screen's corners that reach as far in as their edge's safe area, from the probe's reading (the safe area's
    /// top, leading, bottom and trailing insets, then each corner's width and height: top leading, top trailing, bottom
    /// leading, bottom trailing), as frames on the screen; nil for a reading without the corners.
    private func housings(_ reading: String) -> [(frame: CGRect, onTop: Bool)]? {
        let values = reading.split(separator: " ").compactMap { Double($0) }
        guard values.count == 12 else { return nil }
        let screen = app.windows.firstMatch.frame
        var found: [(frame: CGRect, onTop: Bool)] = []
        for corner in 0..<4 {
            let onTop = corner < 2
            let edge = onTop ? values[0] : values[2]
            let (width, height) = (values[4 + corner * 2], values[5 + corner * 2])
            guard edge > 0, height >= edge else { continue }
            let x = corner % 2 == 0 ? screen.minX : screen.maxX - width
            let y = onTop ? screen.minY : screen.maxY - height
            found.append((CGRect(x: x, y: y, width: width, height: height), onTop))
        }
        return found
    }

    private static func reading(_ probe: XCUIElement) -> String {
        probe.label.isEmpty ? (probe.value as? String ?? "") : probe.label
    }
}
