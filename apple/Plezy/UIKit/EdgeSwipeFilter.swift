#if os(iOS)
import SwiftUI
import UIKit

extension View {
    /// The edge swipe back of the navigation stack this view is in takes only touches that begin at the screen's leading
    /// edge (`EdgeSwipeFilter`).
    func edgeSwipeFromEdgeOnly() -> some View {
        background(EdgeSwipeFilterProbe())
    }
}

/// Puts an `EdgeSwipeFilter` between the navigation controller the view is in and its edge swipe back, once; it takes
/// no touch of its own.
private struct EdgeSwipeFilterProbe: UIViewRepresentable {
    func makeUIView(context: Context) -> Probe {
        let probe = Probe()
        probe.isUserInteractionEnabled = false
        return probe
    }

    func updateUIView(_ view: Probe, context: Context) {}

    final class Probe: UIView {
        override func didMoveToWindow() {
            super.didMoveToWindow()
            var responder = next
            while let current = responder, !(current is UINavigationController) { responder = current.next }
            guard let edgeSwipe = (responder as? UINavigationController)?.interactivePopGestureRecognizer,
                  !(edgeSwipe.delegate is EdgeSwipeFilter)
            else { return }
            let filter = EdgeSwipeFilter(edgeSwipe.delegate)
            // The recognizer holds its delegate weakly.
            objc_setAssociatedObject(edgeSwipe, &EdgeSwipeFilter.key, filter, .OBJC_ASSOCIATION_RETAIN_NONATOMIC)
            edgeSwipe.delegate = filter
        }
    }
}

/// The delegate of a navigation controller's edge swipe back: it keeps from the edge swipe each touch that begins away
/// from the screen's leading edge, where no edge swipe starts, and leaves everything else to the navigation controller's
/// own delegate. Given such a touch, the edge swipe stayed undecided while the finger rested on the screen's bottom edge
/// (the iPhone Duo's last 6 points), and a context menu waits for it, so a hold there opened no menu and its lift tapped
/// what it held (an episode row played).
private final class EdgeSwipeFilter: NSObject, UIGestureRecognizerDelegate {
    nonisolated(unsafe) static var key = 0
    /// How far from the leading edge an edge swipe may start.
    private static let edge: CGFloat = 44
    // Read by NSObject's message forwarding, which isn't isolated; set once, on the main thread.
    private nonisolated(unsafe) weak var system: UIGestureRecognizerDelegate?

    init(_ system: UIGestureRecognizerDelegate?) {
        self.system = system
    }

    func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldReceive touch: UITouch) -> Bool {
        if let view = gestureRecognizer.view {
            let x = touch.location(in: view).x
            let fromEdge = view.effectiveUserInterfaceLayoutDirection == .rightToLeft ? view.bounds.width - x : x
            if fromEdge > Self.edge { return false }
        }
        return system?.gestureRecognizer?(gestureRecognizer, shouldReceive: touch) ?? true
    }

    nonisolated override func responds(to selector: Selector!) -> Bool {
        super.responds(to: selector) || system?.responds(to: selector) == true
    }

    nonisolated override func forwardingTarget(for selector: Selector!) -> Any? {
        system?.responds(to: selector) == true ? system : nil
    }
}
#endif
