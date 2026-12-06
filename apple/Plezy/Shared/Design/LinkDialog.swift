import SwiftUI
import PlezyKit

/// A `plezy://` link (an item's Show link, a profile's Show profile link) as a `SheetPage` for an `appSheet`: a QR
/// code and the text, what opening it does (`hint`) and, where there is a clipboard, Copy (`onCopied` says so); Close
/// in the bar (on Apple TV a button under the text, and the remote's Menu). A nil `link` is still loading: a spinner in
/// the code's place and Copy disabled. The text keeps at least the room of four lines, so nothing under it moves as a
/// link of up to four lines comes. Identifiers: `id`, with `<id>.qr` (`<id>.loading` while it loads), `<id>.text`,
/// `<id>.copy` and `<id>.close` (Close). `toggle`, where given, is a switch under the hint (Show link's "Open as
/// {profile}", `<id>.asProfile`).
struct LinkDialog: View {
    let link: String?
    let hint: String
    let id: String
    let onCopied: () -> Void
    let onClose: () -> Void
    var toggle: (label: String, isOn: Binding<Bool>)? = nil

    @Environment(\.dimens) private var dimens

    var body: some View {
        let unit = dimens.unit
        SheetPage(id: id, title: T.shared.deepLinks.dialogTitle, close: SheetAction(title: T.shared.common.close, id: "\(id).close", action: onClose)) {
            #if os(iOS)
            // Scrolls when the sheet is shorter than its content (large text, a long link), so the link and the hint
            // show whole and Copy keeps its size instead of the column squeezing them.
            ScrollView {
                content(unit: unit)
            }
            .scrollBounceBehavior(.basedOnSize)
            #else
            // A Mac sheet takes its content's ideal size, which a scroll view doesn't have; a TV panel has room.
            content(unit: unit).frame(maxHeight: .infinity, alignment: .top)
            #endif
        }
    }

    private func content(unit: CGFloat) -> some View {
        VStack(spacing: 16 * unit) {
            if let link {
                QRCodeImage(payload: link, description: T.shared.deepLinks.dialogTitle, size: dimens.qrSize)
                    .clipShape(RoundedRectangle(cornerRadius: 8 * unit, style: .continuous))
                    .frame(width: dimens.qrSize, height: dimens.qrSize)
                    .accessibilityIdentifier("\(id).qr")
            } else {
                ProgressView()
                    .largeSpinner()
                    .frame(width: dimens.qrSize, height: dimens.qrSize)
                    .accessibilityIdentifier("\(id).loading")
            }
            ZStack {
                // Four lines' room, which the link fills as it comes.
                Text(" ").lineLimit(4, reservesSpace: true).hidden()
                Text(link ?? "")
                    .multilineTextAlignment(.center)
                    .fixedSize(horizontal: false, vertical: true)
                    #if !os(tvOS)
                    .textSelection(.enabled)
                    #endif
                    .accessibilityIdentifier("\(id).text")
            }
            .font(.subheadline.monospaced())
            .frame(maxWidth: .infinity)
            Text(hint)
                .font(.subheadline)
                .foregroundStyle(Palette.onSurfaceVariant)
                .multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)
            if let toggle {
                Toggle(toggle.label, isOn: toggle.isOn)
                    .accessibilityIdentifier("\(id).asProfile")
            }
            #if os(tvOS)
            // Something to focus in the panel; the remote's Menu closes it too.
            Button(T.shared.common.close, action: onClose)
                .buttonProminence(.primary)
                .accessibilityIdentifier("\(id).close")
            #else
            Button(T.shared.deepLinks.copyText) {
                guard let link else { return }
                Pasteboard.copy(link)
                onCopied()
            }
            .buttonProminence(.secondary)
            .disabled(link == nil)
            .accessibilityIdentifier("\(id).copy")
            #endif
        }
        .padding(24 * unit)
        .frame(maxWidth: .infinity, alignment: .top)
    }
}
