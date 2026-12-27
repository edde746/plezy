#if !os(macOS)
import SwiftUI
import UIKit

extension EnvironmentValues {
    /// The window the app's shell around is in (`SceneReader`), nil until it is in one.
    @Entry var windowScene: UIWindowScene?
}

/// Behind a view, reads the window scene it is in: SwiftUI doesn't say which of an iPad's windows a view is in.
struct SceneReader: UIViewRepresentable {
    @Binding var scene: UIWindowScene?

    func makeUIView(context: Context) -> Reader {
        let view = Reader()
        view.isUserInteractionEnabled = false
        // Past the view update that adds it to its window.
        view.found = { found in Task { @MainActor in scene = found } }
        return view
    }

    func updateUIView(_ view: Reader, context: Context) {}

    final class Reader: UIView {
        var found: (UIWindowScene) -> Void = { _ in }

        override func didMoveToWindow() {
            super.didMoveToWindow()
            if let scene = window?.windowScene { found(scene) }
        }
    }
}
#endif
