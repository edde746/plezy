#if os(iOS)
import SwiftUI

/// Debug builds: the library's tab pager (`LibrariesScreen`) as the label of `libraries.pager`, which the UI tests read:
/// `offset=<x>; width=<w>; drift=<most>`, its content offset across, its page's width, and the farthest the offset has
/// been from a page's while a touch or its momentum moved the pager (not as the pager is placed on a page from code).
/// iOS 18 and later; before, the pager reads `offset=0; width=0; drift=0`.
struct LibraryPagerProbe: ViewModifier {
    private struct Place: Equatable {
        var offset: CGFloat = 0
        var width: CGFloat = 0

        /// How far the offset is from the nearest page's.
        var drift: CGFloat {
            guard width > 0 else { return 0 }
            return abs(offset - (offset / width).rounded() * width)
        }
    }

    @State private var place = Place()
    @State private var drift: CGFloat = 0
    @State private var touched = false

    func body(content: Content) -> some View {
        observed(content)
            .overlay(alignment: .topLeading) {
                let reading = String(format: "offset=%.2f; width=%.2f; drift=%.2f", place.offset, place.width, drift)
                Color.clear
                    .frame(width: 1, height: 1)
                    .accessibilityElement()
                    .accessibilityLabel(Text(verbatim: reading))
                    .accessibilityIdentifier("libraries.pager")
                    .allowsHitTesting(false)
            }
    }

    @ViewBuilder
    private func observed(_ content: Content) -> some View {
        if #available(iOS 18, *) {
            content
                .onScrollPhaseChange { _, phase in
                    touched = phase == .tracking || phase == .interacting || phase == .decelerating
                }
                .onScrollGeometryChange(for: Place.self) { Place(offset: $0.contentOffset.x, width: $0.containerSize.width) } action: { _, place in
                    self.place = place
                    if touched { drift = max(drift, place.drift) }
                }
        } else {
            content
        }
    }
}
#endif
