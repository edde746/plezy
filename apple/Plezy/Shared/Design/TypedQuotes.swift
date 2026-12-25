import SwiftUI
#if os(iOS)
import UIKit
#elseif os(macOS)
import AppKit
#endif

extension View {
    /// Straight quotes and double hyphens stay as typed in this text editor or field, whose text is read literally (code,
    /// a pattern, an address, a login), where the system would make them typographic. SwiftUI has no modifier for it, and
    /// turning autocorrection off doesn't: the text view behind this one is found as its editing begins (`Marker`). After
    /// the input's accessibility identifier, which the marker behind it would take too. Apple TV's keyboard makes none.
    func keepsTypedQuotes() -> some View {
        #if os(tvOS)
        self
        #else
        background { TypedQuotes().accessibilityHidden(true) }
        #endif
    }
}

#if os(iOS)
/// The place of a text input, which tells its text view from the app's others.
private struct TypedQuotes: UIViewRepresentable {
    func makeUIView(context: Context) -> Marker { Marker() }
    func updateUIView(_ view: Marker, context: Context) {}

    final class Marker: UIView {
        init() {
            super.init(frame: .zero)
            isUserInteractionEnabled = false
            for began in [UITextView.textDidBeginEditingNotification, UITextField.textDidBeginEditingNotification] {
                NotificationCenter.default.addObserver(self, selector: #selector(editingBegan), name: began, object: nil)
            }
        }

        @available(*, unavailable)
        required init?(coder: NSCoder) { fatalError("init(coder:) is not used") }

        @objc private func editingBegan(_ notification: Notification) {
            guard let input = notification.object as? UIView, let window, input.window === window,
                  input.convert(input.bounds, to: nil).intersects(convert(bounds, to: nil)) else { return }
            if let view = input as? UITextView, view.smartQuotesType != .no || view.smartDashesType != .no {
                view.smartQuotesType = .no
                view.smartDashesType = .no
                view.reloadInputViews()
            } else if let field = input as? UITextField, field.smartQuotesType != .no || field.smartDashesType != .no {
                field.smartQuotesType = .no
                field.smartDashesType = .no
                field.reloadInputViews()
            }
        }
    }
}
#elseif os(macOS)
/// The place of a text input, which tells its text view from the window's others. A field's text view is the window's
/// field editor, which the other fields use too: it gets its own substitutions back as it leaves this one.
private struct TypedQuotes: NSViewRepresentable {
    func makeNSView(context: Context) -> Marker { Marker() }
    func updateNSView(_ view: Marker, context: Context) {}

    final class Marker: NSView {
        private struct Substitutions {
            let quotes: Bool
            let dashes: Bool
        }

        /// The text views a marker holds, each with its own substitutions.
        private static var held: [ObjectIdentifier: Substitutions] = [:]

        private weak var holding: NSTextView?
        private var responder: NSKeyValueObservation?

        override func hitTest(_ point: NSPoint) -> NSView? { nil }

        override func viewWillMove(toWindow newWindow: NSWindow?) {
            super.viewWillMove(toWindow: newWindow)
            letGo()
        }

        override func viewDidMoveToWindow() {
            super.viewDidMoveToWindow()
            let center = NotificationCenter.default
            center.removeObserver(self)
            responder = window?.observe(\.firstResponder) { [weak self] _, _ in
                MainActor.assumeIsolated { self?.follow() }
            }
            // A field editor can become first responder before it is in its field; then its insertion point is placed.
            if window != nil {
                center.addObserver(self, selector: #selector(selectionChanged), name: NSTextView.didChangeSelectionNotification, object: nil)
            }
        }

        @objc private func selectionChanged(_ notification: Notification) {
            if let view = notification.object as? NSTextView, view.window === window { follow() }
        }

        /// Holds the window's first responder while it is the text view in this place.
        private func follow() {
            let view = window?.firstResponder as? NSTextView
            let here = view.map { $0.convert($0.visibleRect, to: nil).intersects(convert(bounds, to: nil)) } ?? false
            if holding !== view || !here { letGo() }
            guard let view, here else { return }
            holding = view
            if Self.held[ObjectIdentifier(view)] == nil {
                Self.held[ObjectIdentifier(view)] = Substitutions(
                    quotes: view.isAutomaticQuoteSubstitutionEnabled, dashes: view.isAutomaticDashSubstitutionEnabled
                )
            }
            view.isAutomaticQuoteSubstitutionEnabled = false
            view.isAutomaticDashSubstitutionEnabled = false
        }

        private func letGo() {
            guard let view = holding else { return }
            holding = nil
            guard let own = Self.held.removeValue(forKey: ObjectIdentifier(view)) else { return }
            view.isAutomaticQuoteSubstitutionEnabled = own.quotes
            view.isAutomaticDashSubstitutionEnabled = own.dashes
        }
    }
}
#endif
