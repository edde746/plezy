#if os(iOS)
import QuartzCore
import UIKit

/// Debug builds, with `-scrollTraceFile <path>`: every frame, the screen's main vertical scroll view's offset and
/// state, appended to that file twice a second as triples of little-endian doubles (`CADisplayLink.timestamp`, the
/// content offset's y, and 0 at rest, 1 under the finger, 2 decelerating), so a UI test measures how far a fling
/// carried the page from the frames the app drew.
@MainActor
final class ScrollTraceProbe: NSObject {
    private static var running: ScrollTraceProbe?

    private let file: FileHandle
    private var values: [Double] = []
    private var lastFlush = CACurrentMediaTime()
    private var lastLookup = 0.0
    private weak var scroller: UIScrollView?

    private init(file: FileHandle) {
        self.file = file
    }

    static func start() {
        guard running == nil, let path = UserDefaults.standard.string(forKey: "scrollTraceFile"), !path.isEmpty else { return }
        FileManager.default.createFile(atPath: path, contents: nil)
        guard let file = FileHandle(forWritingAtPath: path) else { return }
        let probe = ScrollTraceProbe(file: file)
        let link = CADisplayLink(target: probe, selector: #selector(tick))
        link.add(to: .main, forMode: .common)
        running = probe
    }

    @objc private func tick(_ link: CADisplayLink) {
        // The scroll view looked up again at rest only, twice a second: the lookup walks the window's views.
        let moving = scroller.map { $0.isTracking || $0.isDragging || $0.isDecelerating } ?? false
        if !moving, link.timestamp - lastLookup > 0.5 {
            lastLookup = link.timestamp
            scroller = Self.mainScroller()
        }
        let state: Double = scroller.map { $0.isTracking ? 1 : $0.isDecelerating ? 2 : 0 } ?? 0
        values.append(contentsOf: [link.timestamp, scroller?.contentOffset.y ?? 0, state])
        guard link.timestamp - lastFlush >= 0.5 else { return }
        lastFlush = link.timestamp
        file.seekToEndOfFile()
        values.withUnsafeBytes { file.write(Data($0)) }
        values.removeAll(keepingCapacity: true)
    }

    /// The vertical scroll view that shows most of itself in the key window, on top there (a hit at its middle lands in
    /// it), with more content than room.
    private static func mainScroller() -> UIScrollView? {
        guard let window = UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene }).flatMap(\.windows).first(where: \.isKeyWindow)
        else { return nil }
        var best: (UIScrollView, CGFloat)?
        var stack: [UIView] = [window]
        while let view = stack.popLast() {
            stack.append(contentsOf: view.subviews)
            guard let scroller = view as? UIScrollView, !scroller.isHidden, scroller.window != nil,
                  scroller.contentSize.height > scroller.bounds.height + 1 else { continue }
            let shown = scroller.convert(scroller.bounds, to: window).intersection(window.bounds)
            guard !shown.isNull, window.hitTest(CGPoint(x: shown.midX, y: shown.midY), with: nil)?.isDescendant(of: scroller) == true
            else { continue }
            let area = shown.width * shown.height
            if area > (best?.1 ?? 0) { best = (scroller, area) }
        }
        return best?.0
    }
}
#endif
