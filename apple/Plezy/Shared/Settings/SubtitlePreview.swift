#if os(tvOS)
import PlezyKit
import SwiftUI
import UIKit

extension EnvironmentValues {
    /// The subtitle style the side pane previews in the icon's place (Subtitle Styling, its Font page and the lists of
    /// values they open), nil on every other page.
    @Entry var previewedSubtitles: StoreObserver<SubtitleStyle>?
}

/// Gives the page, and the sheets it opens, the subtitle style to preview (`previewedSubtitles`), kept up to date.
struct PreviewsSubtitles: ViewModifier {
    @State private var style: StoreObserver<SubtitleStyle>

    init(app: AppModel) {
        _style = State(initialValue: StoreObserver(app.session.settings.subtitleStyle))
    }

    func body(content: Content) -> some View {
        content
            .environment(\.previewedSubtitles, style)
            .task { await style.observe() }
    }
}

/// A sentence of subtitles in `style` over a stand-in picture, its text as large as the player draws it on this screen and
/// its position that share of the way from the top to the bottom: the text is large for the small picture, which a share of
/// the height would take it out of.
struct SubtitlePreview: View {
    let style: SubtitleStyle

    var body: some View {
        Canvas { context, size in
            context.withCGContext { cg in
                UIGraphicsPushContext(cg)
                draw(in: size)
                UIGraphicsPopContext()
            }
        }
        // Taller than a picture, so a large size's wrapped lines fit.
        .aspectRatio(4 / 3, contentMode: .fit)
        // Mid-tones, so light and dark text, outlines and boxes all show.
        .background(LinearGradient(colors: [Color(rgb: 0x6F8FA8), Color(rgb: 0x5E6B57)], startPoint: .top, endPoint: .bottom))
        .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
        .accessibilityElement()
        .accessibilityLabel(T.shared.themeEditor.preview)
        .accessibilityIdentifier("settings.subtitles.preview")
    }

    /// As mpv and libass draw it: an outline around the glyphs, and a box behind the line or a shadow.
    private func draw(in size: CGSize) {
        // mpv's sizes are of a 720-line screen.
        let scale = UIScreen.main.bounds.height / SubtitleStyle.companion.SCALED_HEIGHT
        let font = AppleSubtitleFonts.font(family: style.font ?? BundledSubtitleFontKt.BUNDLED_SUBTITLE_FONT, height: style.fontSize * scale, bold: style.bold, italic: style.italic)
        let paragraph = NSMutableParagraphStyle()
        paragraph.alignment = .center
        func text(_ color: UIColor, stroke: CGFloat = 0, fill: Bool = true) -> NSAttributedString {
            NSAttributedString(string: T.shared.subtitlingStyling.previewText, attributes: [
                .font: font, .paragraphStyle: paragraph, .foregroundColor: color, .strokeColor: color,
                // A percentage of the font's size, centred on the glyph's edge; negative fills the glyph too.
                .strokeWidth: (fill ? -100 : 100) * stroke / font.pointSize,
            ])
        }
        // A family without a bold face (the app's own) is thickened, as libass does.
        let weight = style.bold && !font.fontDescriptor.symbolicTraits.contains(.traitBold) ? font.pointSize / 64 : 0
        let outline = style.outlineSize * scale
        let fill = text(UIColor(hex: style.color), stroke: weight)
        let options: NSStringDrawingOptions = [.usesLineFragmentOrigin, .usesFontLeading]
        let bounds = fill.boundingRect(with: CGSize(width: size.width, height: .greatestFiniteMagnitude), options: options, context: nil)
        let bottom = size.height - SubtitleStyle.companion.MARGIN_Y * scale
        let frame = CGRect(
            x: 0, y: max(0, (bottom - bounds.height) * (1 - style.lift)), width: size.width, height: bounds.height
        )
        let back = UIColor(hex: style.backColor)
        if style.borderStyle == SubtitleStyle.companion.BACKGROUND_BOX {
            back.setFill()
            UIRectFillUsingBlendMode(
                CGRect(x: (size.width - bounds.width) / 2, y: frame.minY, width: bounds.width, height: bounds.height)
                    .insetBy(dx: -outline, dy: -outline),
                .normal
            )
        } else if style.shadowOffset > 0 {
            let offset = style.shadowOffset * scale
            text(back, stroke: weight + 2 * outline).draw(with: frame.offsetBy(dx: offset, dy: offset), options: options, context: nil)
        }
        if outline > 0 {
            UIGraphicsGetCurrentContext()?.setLineJoin(.round)
            text(UIColor(hex: style.outlineColor), stroke: weight + 2 * outline, fill: false).draw(with: frame, options: options, context: nil)
        }
        fill.draw(with: frame, options: options, context: nil)
    }
}

private extension UIColor {
    /// `#RRGGBB` or `#AARRGGBB` (`SettingsHsv`).
    convenience init(hex: String) {
        self.init(SettingsHsv(hex: hex).color)
    }
}
#endif
