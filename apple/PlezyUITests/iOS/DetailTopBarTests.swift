import XCTest

/// A show's detail page under the system's navigation bar, against the development Jellyfin server, in the dark and the
/// light theme: at rest the bar shows Back and the cast button alone over the art, its title hidden while the page's
/// own shows; scrolled until the page's title has gone under the bar, the bar names the page. Beside iOS 27.1's
/// vertical bar (the iPhone Duo), whose column holds Back, there is no bar: the page keeps its own title at every scroll
/// position, as a bar coming with the title would push the page down by its height. A page that fits its window (iPad's
/// wide layout) doesn't scroll. On a phone also on its side. Each state is kept as a screenshot.
final class DetailTopBarTests: PlezyUITestCase {
    func testBarNamesThePageOnceItsTitleHasScrolledUnderIt() {
        for theme in ["dark", "light"] {
            launchDev(settings: ["theme_mode=\(theme)"], arguments: ["--dev-server", Self.testServer, "--dev-open-item", "Maestro_Show"])
            let heading = require("detail.title", timeout: 60, "Maestro Show's title")
            // The backdrop loads over the network.
            sleep(3)
            let barTitle = app.navigationBars.staticTexts["Maestro Show"]
            if barTitle.exists { fail("the bar names the page while its own title shows") }
            shot("\(theme) at rest")
            scroll(by: 0.15)
            shot("\(theme) scrolled a little")
            for _ in 0..<4 where heading.frame.maxY > 0 && !barTitle.exists { scroll(by: 0.25) }
            shot("\(theme) scrolled")
            let back = require("BackButton", "Back")
            let column = inColumn(back)
            if !column, heading.frame.maxY < back.frame.minY, !barTitle.exists(within: 3) {
                fail("the bar doesn't name the page once its title has scrolled under it: \(heading.frame)")
            }
            if column, barTitle.exists { fail("the bar names the page beside the vertical bar") }
            if UIDevice.current.userInterfaceIdiom == .phone {
                XCUIDevice.shared.orientation = .landscapeLeft
                shot("\(theme) scrolled landscape", settled: true)
                XCUIDevice.shared.orientation = .portrait
                sleep(2)
            }
        }
    }

    /// Dragged a little at a time until the page's title has gone well under the bar, then back, the page moves with each
    /// drag alone: its title going under the bar, the bar naming the page or giving the name back, moves nothing on the
    /// page (beside iOS 27.1's vertical bar a bar coming with the title would push it down by its 58 points). Read from
    /// the window's shots, as the page is drawn. An iPad's page scrolls its details beside its episodes, each column on
    /// its own: there the details' column, at the largest text size, which it fits at the default one.
    func testPageMovesOnlyWithTheDragPastItsTitle() {
        let pad = UIDevice.current.userInterfaceIdiom == .pad
        let largeText = ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        launchDev(arguments: ["--dev-server", Self.testServer, "--dev-open-item", "Maestro_Show"] + (pad ? largeText : []))
        let heading = require("detail.title", timeout: 60, "Maestro Show's title")
        // The backdrop loads over the network.
        sleep(3)
        var area = besideVerticalBar
        let title = CGPoint(x: heading.frame.midX, y: heading.frame.midY)
        if pad, let column = app.scrollViews.allElementsBoundByIndex.map(\.frame).filter({ $0.contains(title) }).min(by: { $0.width < $1.width }) {
            area = area.intersection(column)
        }
        let strip = CGRect(x: area.minX, y: area.minY, width: area.width * 0.7, height: area.height).integral
        let step: CGFloat = 24
        var moves: [Int] = []
        var last = greys(of: strip)
        // A slow drag held still at its end, so the page stops where the finger does.
        func drag(_ by: CGFloat) {
            let start = CGPoint(x: area.midX, y: area.midY + 60)
            let path = TouchPath.bent(from: start, by: CGVector(dx: 0, dy: -by), lead: CGVector(dx: 0, dy: -by / 4), seconds: 0.5)
            TouchPath.drag(path + [(CGPoint(x: start.x, y: start.y - by), 1.1)])
            let now = greys(of: strip)
            moves.append(Self.rise(from: last, to: now, width: Int(strip.width)))
            last = now
        }
        while heading.frame.maxY > -step, moves.count < 40 { drag(step) }
        let down = moves.count
        if heading.frame.maxY > -step { return fail("\(down) drags of \(step) pt left the title at \(heading.frame): \(moves)") }
        // One drag short of the top, where the page would stretch past its edge.
        for _ in 1..<down { drag(-step) }
        // A drag can lose a few points at its start to the touch's slack.
        let typical = moves.map(abs).sorted()[moves.count / 2]
        for (index, move) in moves.enumerated() where abs(abs(move) - typical) > 5 || (move > 0) != (index < down) {
            fail("drag \(index + 1) of \(step) pt moved the page up \(move) pt, the others \(typical): \(moves)")
        }
    }

    /// `strip` of the window's shot in grey, a pixel per point, row by row.
    private func greys(of strip: CGRect) -> [UInt8] {
        let window = app.windows.firstMatch
        let width = Int(strip.width), height = Int(strip.height)
        var pixels = [UInt8](repeating: 0, count: width * height)
        guard let image = window.screenshot().image.cgImage else {
            fail("no shot of the page")
            return pixels
        }
        let scale = CGFloat(image.width) / window.frame.width
        guard let crop = image.cropping(to: strip.applying(CGAffineTransform(scaleX: scale, y: scale))) else {
            fail("the strip \(strip) is off the window")
            return pixels
        }
        pixels.withUnsafeMutableBytes { buffer in
            CGContext(
                data: buffer.baseAddress, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width,
                space: CGColorSpaceCreateDeviceGray(), bitmapInfo: CGImageAlphaInfo.none.rawValue
            )?.draw(crop, in: CGRect(x: 0, y: 0, width: width, height: height))
        }
        return pixels
    }

    /// How far the page rose from `before` to `after` (`greys(of:)`, `width` wide), in points: the offset at which the
    /// middle of `after` matches `before` best.
    private static func rise(from before: [UInt8], to after: [UInt8], width: Int) -> Int {
        let height = after.count / width
        let band = height * 3 / 10 ..< height * 7 / 10, reach = height / 5
        var best = (offset: 0, difference: Int.max)
        for offset in -reach ... reach {
            var difference = 0
            for row in band {
                for column in stride(from: 0, to: width, by: 2) {
                    difference += abs(Int(after[row * width + column]) - Int(before[(row + offset) * width + column]))
                }
            }
            if difference < best.difference { best = (offset, difference) }
        }
        return best.offset
    }

    /// Drags the page up by `fraction` of the window, slowly enough not to fling, and lets it settle.
    private func scroll(by fraction: CGFloat) {
        let window = app.windows.firstMatch
        window.coordinate(withNormalizedOffset: CGVector(dx: 0.4, dy: 0.7))
            .press(forDuration: 0.05, thenDragTo: window.coordinate(withNormalizedOffset: CGVector(dx: 0.4, dy: 0.7 - fraction)),
                   withVelocity: .slow, thenHoldForDuration: 0.3)
        sleep(1)
    }
}
