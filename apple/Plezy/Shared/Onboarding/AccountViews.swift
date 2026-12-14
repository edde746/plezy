import SwiftUI
import PlezyKit

/// A backend's brand mark (Plex's chevron, Jellyfin's and Emby's logos) in the text colour around it.
struct BackendMark: View {
    let backend: BackendKind
    var size: CGFloat = 20

    var body: some View {
        Image("mark.\(backend.id)")
            .renderingMode(.template)
            .resizable()
            .aspectRatio(contentMode: .fit)
            .frame(width: size, height: size)
            .accessibilityHidden(true)
    }
}

/// Plezy's logo, `size` tall: the play triangle with its two waves cut out, in its orange gradient. Until `drawn` it
/// waits for the welcome entrance (`AccountPage.entered`); then it grows in and its waves draw left to right, the top
/// one first, as a whole triangle wipes off them. With Reduce Motion it only fades in.
struct PlezyLogo: View {
    var size: CGFloat = 120
    var drawn = true

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        ZStack {
            PlezyMark(parts: [PlezyMark.triangle, PlezyMark.upperWave, PlezyMark.lowerWave])
                .fill(Self.gradient, style: FillStyle(eoFill: true))
            PlezyMark(parts: [PlezyMark.triangle])
                .fill(Self.gradient)
                .mask {
                    VStack(spacing: 0) {
                        wipe(delay: 0.55)
                        wipe(delay: 0.75)
                    }
                }
        }
        .frame(width: size * PlezyMark.size.width / PlezyMark.size.height, height: size)
        // One layer, so fading it in doesn't show the waves through the triangle over them.
        .compositingGroup()
        .scaleEffect(drawn || reduceMotion ? 1 : 0.86)
        .opacity(drawn ? 1 : 0)
        .animation(Entrance.arrive(0.8, delay: 0), value: drawn)
        .accessibilityHidden(true)
    }

    /// The triangle left over one wave (each takes half the height), shrinking to the right once drawn.
    private func wipe(delay: Double) -> some View {
        Rectangle()
            // Not quite 0: a singular scale is dropped.
            .scaleEffect(x: drawn || reduceMotion ? 0.001 : 1, y: 1, anchor: .trailing)
            .animation(.timingCurve(0.33, 0, 0.2, 1, duration: 0.9).delay(delay), value: drawn)
    }

    private static let gradient = LinearGradient(
        colors: [Color(rgb: 0xAB543A), Color(rgb: 0xFF7E57)],
        startPoint: UnitPoint(x: 22.67 / PlezyMark.size.width, y: 393.72 / PlezyMark.size.height),
        endPoint: UnitPoint(x: 201.83 / PlezyMark.size.width, y: 83.4 / PlezyMark.size.height)
    )
}

/// The welcome entrance's timing (`AccountPage.entered`): a confident deceleration, `delay` seconds in.
enum Entrance {
    static func arrive(_ duration: Double, delay: Double) -> Animation {
        .timingCurve(0.16, 1, 0.3, 1, duration: duration).delay(delay)
    }
}

/// Plezy's logo's outlines (tools/brand/plezy.svg), in its own 358.32 × 399.86 space, scaled to the frame.
private struct PlezyMark: Shape {
    let parts: [[Segment]]

    enum Segment {
        case move(CGFloat, CGFloat)
        case line(CGFloat, CGFloat)
        case curve(CGFloat, CGFloat, CGFloat, CGFloat, CGFloat, CGFloat)
        case close
    }

    static let size = CGSize(width: 358.32, height: 399.86)

    func path(in rect: CGRect) -> Path {
        let sx = rect.width / Self.size.width, sy = rect.height / Self.size.height
        func p(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: rect.minX + x * sx, y: rect.minY + y * sy) }
        var path = Path()
        for segment in parts.joined() {
            switch segment {
            case let .move(x, y): path.move(to: p(x, y))
            case let .line(x, y): path.addLine(to: p(x, y))
            case let .curve(x1, y1, x2, y2, x, y): path.addCurve(to: p(x, y), control1: p(x1, y1), control2: p(x2, y2))
            case .close: path.closeSubpath()
            }
        }
        return path
    }

    static let triangle: [Segment] = [
        .move(335.65, 160.66),
        .line(68.01, 6.14),
        .curve(37.78, -11.31, 0, 10.5, 0, 45.41),
        .line(0, 354.45),
        .curve(0, 389.36, 37.78, 411.17, 68.01, 393.72),
        .line(335.65, 239.2),
        .curve(365.88, 221.75, 365.88, 178.12, 335.65, 160.66),
        .close,
    ]
    static let lowerWave: [Segment] = [
        .move(255.53, 244.8),
        .curve(236.43, 262.46, 216.78, 271.29, 197.13, 271.29),
        .curve(177.48, 271.29, 157.84, 262.46, 138.74, 244.8),
        .curve(124.35, 231.5, 110.19, 224.75, 96.63, 224.75),
        .curve(83.07, 224.75, 68.91, 231.5, 54.53, 244.8),
        .curve(49.66, 249.3, 42.07, 249, 37.57, 244.13),
        .curve(33.07, 239.27, 33.37, 231.68, 38.24, 227.18),
        .curve(76.44, 191.85, 116.83, 191.85, 155.03, 227.18),
        .curve(169.41, 240.48, 183.58, 247.22, 197.13, 247.22),
        .curve(210.68, 247.22, 224.85, 240.48, 239.24, 227.18),
        .curve(244.1, 222.68, 251.7, 222.97, 256.19, 227.84),
        .curve(260.69, 232.71, 260.4, 240.3, 255.53, 244.8),
        .close,
    ]
    static let upperWave: [Segment] = [
        .move(255.53, 172.04),
        .curve(236.43, 189.71, 216.78, 198.54, 197.13, 198.54),
        .curve(177.48, 198.54, 157.84, 189.71, 138.74, 172.04),
        .curve(124.35, 158.74, 110.19, 152, 96.63, 152),
        .curve(83.07, 152, 68.91, 158.74, 54.53, 172.04),
        .curve(49.66, 176.54, 42.07, 176.25, 37.57, 171.38),
        .curve(33.07, 166.51, 33.37, 158.92, 38.24, 154.42),
        .curve(76.44, 119.1, 116.83, 119.1, 155.03, 154.42),
        .curve(169.41, 167.72, 183.58, 174.47, 197.13, 174.47),
        .curve(210.68, 174.47, 224.85, 167.72, 239.24, 154.42),
        .curve(244.1, 149.92, 251.7, 150.22, 256.19, 155.09),
        .curve(260.69, 159.95, 260.4, 167.54, 255.53, 172.04),
        .close,
    ]
}

/// A profile's round avatar: its picture where it has one, else its initial on a colour of its own.
struct ProfileAvatar: View {
    let name: String
    let url: String?
    var size: CGFloat = 48

    var body: some View {
        ZStack {
            Circle().fill(AvatarInitialKt.avatarColorOf(name: name).map { Color(rgb: UInt32(truncatingIfNeeded: $0.int64Value & 0xFFFFFF)) } ?? Palette.primary)
            Text(AvatarInitialKt.initialOf(name: name))
                .font(.system(size: size * 0.42, weight: .semibold))
                .foregroundStyle(.white)
            if let url {
                RemoteImage(url: url).clipShape(Circle())
            }
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }
}

/// An account screen: one centred column, no wider than a phone's (a room's width on TV), of `header` (the logo),
/// the `title` (a large title), the `intro` and `content`, scrolling when tall. Short pages sit in the middle of the
/// window. `centered` centres the header and title; `tint` glows from the top of the background. `entered` false
/// holds back the welcome entrance (`Entrance`): on `true` the glow spreads down from the top, then the title fades in
/// and the content rises in under it, while the header (`PlezyLogo`) runs its own; with Reduce Motion all only fade.
struct AccountPage<Header: View, Content: View>: View {
    let title: String
    var intro: String?
    var centered = false
    var tint: Color?
    var entered = true
    @ViewBuilder var header: () -> Header
    @ViewBuilder var content: () -> Content

    @Environment(\.formFactor) private var formFactor
    @Environment(\.screenSides) private var sides
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        GeometryReader { proxy in
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    VStack(alignment: centered ? .center : .leading, spacing: 8) {
                        header()
                        Text(title)
                            .font(.largeTitle.bold())
                            .fixedSize(horizontal: false, vertical: true)
                            .accessibilityAddTraits(.isHeader)
                            .opacity(entered ? 1 : 0)
                            .animation(Entrance.arrive(0.6, delay: 1.3), value: entered)
                        if let intro {
                            Text(intro)
                                .foregroundStyle(Palette.onSurfaceVariant)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                    }
                    .multilineTextAlignment(centered ? .center : .leading)
                    .frame(maxWidth: .infinity, alignment: centered ? .center : .leading)
                    .padding(.bottom, 12)
                    Group { content() }
                        .opacity(entered ? 1 : 0)
                        .offset(y: entered || reduceMotion ? 0 : 12)
                        .animation(Entrance.arrive(0.8, delay: 1.45), value: entered)
                }
                .frame(maxWidth: columnWidth, alignment: .leading)
                .padding(sides.insets)
                .padding(.vertical, 56)
                .frame(maxWidth: .infinity, minHeight: proxy.size.height)
            }
            .scrollBounceBehavior(.basedOnSize)
        }
        .background {
            ZStack {
                Palette.background
                if let tint {
                    EllipticalGradient(colors: [tint.opacity(0.35), tint.opacity(0)], center: .top, endRadiusFraction: 0.9)
                        // Down only: narrowed, its sides would show as edges.
                        .scaleEffect(x: 1, y: entered || reduceMotion ? 1 : 0.25, anchor: .top)
                        .opacity(entered ? 1 : 0)
                        .animation(Entrance.arrive(1.4, delay: 0.9), value: entered)
                }
            }
            .ignoresSafeArea()
        }
    }

    /// A phone's column: narrow enough to read at a glance on any window, a room's width on TV.
    private var columnWidth: CGFloat {
        switch formFactor {
        case .compact: 480
        case .regular: 440
        case .tv: 880
        }
    }
}

extension AccountPage where Header == EmptyView {
    init(title: String, intro: String? = nil, @ViewBuilder content: @escaping () -> Content) {
        self.init(title: title, intro: intro, header: { EmptyView() }, content: content)
    }
}

/// A short code to read out or type elsewhere (`ABCD-EFGH`), large and monospaced, on one line (smaller where the
/// width beside a QR code is short, as on the Mac). `id` is its accessibility identifier.
struct CodeText: View {
    let code: String
    let id: String

    var body: some View {
        Text(code)
            .speechSpellsOutCharacters()
            .font(.system(.largeTitle, design: .monospaced).weight(.semibold))
            .tracking(4)
            .lineLimit(1)
            .minimumScaleFactor(0.5)
            #if !os(tvOS)
            .textSelection(.enabled)
            #endif
            .accessibilityIdentifier(id)
    }
}

/// A code to enter at `address` (over the code) beside its QR code on wide layouts, under it on phones; `codeId` is the
/// code's accessibility identifier, `addressId` the address's and `qrId` the QR code's.
struct CodeAndQR: View {
    let address: String
    let addressId: String
    let code: String
    let codeId: String
    let qrPayload: String
    let qrDescription: String
    let qrId: String

    @Environment(\.formFactor) private var formFactor
    @Environment(\.dimens) private var dimens
    @Environment(\.multilineTextAlignment) private var textAlignment

    var body: some View {
        let layout = formFactor == .compact
            ? AnyLayout(VStackLayout(alignment: textAlignment == .center ? .center : .leading, spacing: 16))
            : AnyLayout(HStackLayout(alignment: .center, spacing: 32))
        layout {
            QRCodeImage(payload: qrPayload, description: qrDescription, size: dimens.qrSize)
                .accessibilityIdentifier(qrId)
                .clipShape(RoundedRectangle(cornerRadius: Radius.medium, style: .continuous))
            VStack(alignment: .leading, spacing: 4) {
                Text(address).font(.headline).accessibilityIdentifier(addressId)
                // Beside the QR code at its own size: the stack scaled the code down to its minimum (iPad).
                CodeText(code: code, id: codeId).fixedSize(horizontal: formFactor != .compact, vertical: formFactor != .compact)
            }
        }
    }
}

/// A row of the account forms that opens something: a leading mark or symbol, a title and subtitle, a chevron.
struct AccountOptionRow<Leading: View>: View {
    let title: String
    var subtitle: String?
    /// A short state before the chevron ("Added").
    var detail: String?
    var enabled = true
    let id: String
    @ViewBuilder let leading: () -> Leading
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 16) {
                leading().frame(width: 32)
                SettingsRowText(title: title, subtitle: subtitle)
                    .frame(maxWidth: .infinity, alignment: .leading)
                if let detail {
                    Text(detail).font(.subheadline).mutedForeground()
                }
                Image(systemName: "chevron.forward")
                    .font(.footnote.weight(.semibold))
                    .foregroundStyle(.tertiary)
                    .accessibilityHidden(true)
            }
            .contentShape(Rectangle())
        }
        .formRowButtonStyle()
        .disabled(!enabled)
        .accessibilityIdentifier(id)
    }
}


/// A text field over a store's text (`value`, changed through `send`): the field edits text of its own, so typing never
/// waits for the store's state to come back (it comes a moment later, and a field bound to it straight dropped the
/// keys typed meanwhile). Each value the store echoes back is one the field sent and is let go; any other is the
/// store's own change (the URLs a probe settled on, a form cleared), which the field then shows. The field's binding
/// sends each edit as it is made, so a Return's `onSubmit` acts on all that was typed (an `onChange` could run after it).
struct StoreText<Content: View>: View {
    let value: String
    let send: (String) -> Void
    @ViewBuilder let content: (Binding<String>) -> Content

    @State private var text: String
    /// What the field sent that the store hasn't echoed yet, oldest first.
    @State private var pending: [String] = []

    init(value: String, send: @escaping (String) -> Void, @ViewBuilder content: @escaping (Binding<String>) -> Content) {
        self.value = value
        self.send = send
        self.content = content
        _text = State(initialValue: value)
    }

    var body: some View {
        content(Binding(get: { text }, set: { new in
            text = new
            guard new != (pending.last ?? value) else { return }
            pending.append(new)
            send(new)
        }))
            .onChange(of: value) { _, new in
                if let index = pending.firstIndex(of: new) {
                    pending.removeFirst(index + 1)
                } else {
                    pending = []
                    text = new
                }
            }
    }
}

extension Binding<String> {
    /// This binding, each edit also passed to `send` as it is made (an unchanged value is not), before any `onSubmit`
    /// of the field reads the store: an `onChange` can run after the Return that ends the typing, losing its last key.
    /// Values set on the underlying state directly (the store's own) are not sent.
    func sending(_ send: @escaping (String) -> Void) -> Binding<String> {
        Binding(get: { wrappedValue }, set: { new in
            guard new != wrappedValue else { return }
            wrappedValue = new
            send(new)
        })
    }
}

extension ConfirmUi {
    /// The store's question in the system alert (`confirmation`), its answers `confirm.ok` and `confirm.cancel`, and
    /// where it has a switch, `confirm.toggle`: the confirm with the switch on.
    var dialog: Confirmation {
        Confirmation(
            title: title, message: message, confirmLabel: confirmLabel, cancelLabel: T.shared.common.cancel,
            confirmId: "confirm.ok", cancelId: "confirm.cancel",
            toggle: toggle.map { ConfirmationToggle(label: $0.title, description: $0.description_, id: "confirm.toggle") }
        )
    }
}
