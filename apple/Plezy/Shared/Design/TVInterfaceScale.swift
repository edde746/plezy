import SwiftUI

#if os(tvOS)
extension EnvironmentValues {
    @Entry var tvInterfaceScale: CGFloat = 1
}

extension View {
    /// Apply once to app content in each presentation, inside the system's navigation or player cover.
    func tvInterfaceScaled() -> some View {
        modifier(TVInterfaceScale())
    }
}

private struct TVInterfaceScale: ViewModifier {
    @Environment(\.tvInterfaceScale) private var scale

    func body(content: Content) -> some View {
        ScaledLayout(scale: scale) {
            ZStack { content }
                .environment(\.artworkPointScale, scale)
                .scaleEffect(scale)
        }
    }
}

/// Measure in logical points and report the resulting physical size to the parent. An unspecified
/// dimension stays unspecified, so a banner or HUD can still take its content's ideal height.
private struct ScaledLayout: Layout {
    let scale: CGFloat

    private func logical(_ proposal: ProposedViewSize) -> ProposedViewSize {
        ProposedViewSize(width: proposal.width.map { $0 / scale }, height: proposal.height.map { $0 / scale })
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let size = subviews[0].sizeThatFits(logical(proposal))
        return CGSize(width: size.width * scale, height: size.height * scale)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        subviews[0].place(at: CGPoint(x: bounds.midX, y: bounds.midY), anchor: .center, proposal: logical(proposal))
    }
}
#endif
