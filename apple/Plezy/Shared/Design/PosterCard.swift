import SwiftUI
import PlezyKit

/// A media item's card (`MediaCardUi`) in a shelf or a grid: the artwork at `shape`'s aspect (a circle for an artist)
/// with its badges, then the title and the caption, one line each (the title a grid's lines, two at the compact
/// densities) so every card of a row has the same height (the
/// caption's line kept when there is none); the title and the caption's lead open their details where the card links
/// them (`CardLinkText`, `LinkedCaption`). With `caption` false the artwork alone (the TV's full-card layout), but on
/// tvOS the focused card still shows its caption, in room every card of the row keeps for it, so the row doesn't move
/// as focus does. `width` is the card's; `Dimens.cardWidth(shape)` when nil (a shelf's card), where an accessibility
/// text size widens the card to its title's longest word, so no word is broken.
///
/// One button: the tvOS card style lifts the artwork on focus; elsewhere it dims while pressed and shows the focus ring
/// on keyboard focus. With `onOpen` a tap, a click or Select opens it; without, it is focusable and opens nothing.
/// `menu`, when not empty, is its item menu (`itemMenu`); `onMenu`, where given, opens the shared item menu instead
/// (`mediaMenuTrigger`). `focus` puts it in a screen's focus state. To accessibility it is one element, `card.<id>`:
/// the title, the caption and its state.
struct PosterCard: View {
    let card: MediaCardUi
    let shape: CardShape_
    var width: CGFloat?
    var caption = true
    var focus: CardFocus?
    var onOpen: (() -> Void)?
    var menu: [ItemMenuEntry] = []
    var onMenu: (() -> Void)?
    /// iOS: false where the card's container shows its context menu and opens it for a controller itself
    /// (`mediaMenuTrigger`'s `systemMenu`, `opener`).
    var systemMenu = true
    /// Where the card sits in a grid ("Row 2 of 5, column 3 of 4"), read after its state.
    var position: String?

    @Environment(\.dimens) private var dimens
    /// Between the artwork and the caption: a grid's (`GridCells.titleGap`), else a row's (`captionGap`).
    @Environment(\.cardTitleGap) private var titleGap
    @Environment(\.cardTitleLines) private var titleLines
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @Environment(\.openRoute) private var openRoute
    #if os(tvOS)
    /// The card's button has focus.
    @State private var focused = false
    #endif
    /// The title's longest word at the current text size.
    @State private var wordWidth: CGFloat = 0

    static let titleFont = Font.subheadline.weight(.semibold)

    var body: some View {
        let artworkWidth = width ?? dimens.cardWidth(shape)
        let height = artworkWidth / CGFloat(shape.aspect)
        VStack(alignment: .leading, spacing: Self.titleGap(titleGap, artworkHeight: height)) {
            button(width: artworkWidth, height: height)
            if keepsCaptionRoom { captionLabel }
        }
        .frame(width: widensToWords ? max(artworkWidth, ceil(wordWidth)) : artworkWidth, alignment: .leading)
    }

    @ViewBuilder
    private func button(width: CGFloat, height: CGFloat) -> some View {
        let clip = CardArtworkShape(circular: card.placeholder.circular)
        let artwork = CardArtwork(card: card, size: CGSize(width: width, height: height))
            .clipShape(clip)
            .contentShape(clip)
            .focusRing(radius: card.placeholder.circular ? height / 2 : Radius.medium)
            #if os(tvOS)
            .background { FocusReporter(focused: $focused) }
            #endif
        if let onOpen {
            Button(action: onOpen) {
                #if os(tvOS)
                // The artwork named too: on Apple TV the button the focus engine reports is the system's, named by its
                // content, inside the element the modifiers below make.
                artwork.accessibilityElement(children: .ignore).accessibilityLabel(card.title)
                #else
                artwork.hoverHighlight(clip)
                #endif
            }
                .cardButtonStyle(circular: card.placeholder.circular)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(card.title)
                .accessibilityValue([card.accessibilityState, position ?? ""].filter { !$0.isEmpty }.joined(separator: ", "))
                .accessibilityIdentifier("card.\(card.id)")
                .viewDetailsAction(card.titleLink, open: openRoute)
                .cardFocus(focus)
                .itemMenu(entries: menu, probe: "card.\(card.id).menu")
                .mediaMenuTrigger(onMenu, item: card, opener: systemMenu, systemMenu: systemMenu)
        } else {
            artwork
                #if os(tvOS)
                .focusable()
                .hoverEffect(.highlight)
                #else
                // A hardware keyboard's focus (Tab, the arrows) only: a touch or a click doesn't focus a card.
                .focusable(interactions: .activate)
                .focusEffectDisabled()
                #endif
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(card.title)
                .accessibilityValue([card.accessibilityState, position ?? ""].filter { !$0.isEmpty }.joined(separator: ", "))
                .accessibilityIdentifier("card.\(card.id)")
                .viewDetailsAction(card.titleLink, open: openRoute)
                .cardFocus(focus)
        }
    }

    /// The title and caption under the artwork: two lines each at the accessibility text sizes, the title on a grid's
    /// lines (`cardTitleLines`) where it gives more, all kept on every card so a row's cards stay as tall. On tvOS the
    /// focused card's title, on one line and cut short, scrolls (`MarqueeTitle`).
    private var captionLabel: some View {
        let lines = dynamicTypeSize.isAccessibilitySize ? 2 : 1
        let titleLimit = max(lines, titleLines)
        let titleText = title(lines: titleLimit)
            .font(Self.titleFont)
            .foregroundStyle(Palette.onBackground)
            .lineLimit(titleLimit, reservesSpace: true)
        return VStack(alignment: .leading, spacing: 2) {
            if widensToWords {
                titleText.background(alignment: .topLeading) {
                    ZStack(alignment: .leading) {
                        ForEach(Array(card.title.split(whereSeparator: \.isWhitespace).enumerated()), id: \.offset) { _, word in
                            Text(word).font(Self.titleFont).fixedSize()
                        }
                    }
                    .fixedSize()
                    .hidden()
                    .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { wordWidth = $0 }
                }
            } else {
                titleText
            }
            LinkedCaption(text: card.caption ?? " ", link: card.captionLink)
                .font(.caption)
                .foregroundStyle(Palette.onSurfaceVariant)
                .lineLimit(lines, reservesSpace: true)
        }
        #if os(tvOS)
        .opacity(showsCaption ? 1 : 0)
        #endif
        .accessibilityHidden(true)
    }

    @ViewBuilder
    private func title(lines: Int) -> some View {
        #if os(tvOS)
        MarqueeTitle(text: card.title, scrolls: focused && lines == 1)
        #else
        CardLinkText(text: card.title, route: card.titleLink)
        #endif
    }

    /// A shelf's card at an accessibility text size, whose title wraps onto two lines: as wide as its longest word.
    private var widensToWords: Bool {
        width == nil && dynamicTypeSize.isAccessibilitySize
    }

    /// The caption's room is laid out: with the caption, and on tvOS for the focused card's caption.
    private var keepsCaptionRoom: Bool {
        #if os(tvOS)
        true
        #else
        caption
        #endif
    }

    #if os(tvOS)
    private var showsCaption: Bool {
        caption || focused
    }
    #endif

    /// Between the artwork and its caption in a row of cards (a shelf, a detail's row): 2, whatever the grid spacing
    /// (a grid's follows it: `GridCells.titleGap`); on tvOS the focused card lifts and grows, and the caption stays
    /// clear.
    nonisolated static var captionGap: CGFloat {
        #if os(tvOS)
        16
        #else
        2
        #endif
    }

    /// The gap under artwork `artworkHeight` tall that keeps its caption clear of the focused card. The tvOS card style
    /// grows the focused artwork by about a tenth, half of that below it, so a fixed gap that clears a wide card's lift
    /// is all but swallowed by a poster's, which is half as tall again: on tvOS the gap is `focusClearance` past that
    /// half, and never under `captionGap`. Elsewhere nothing lifts, and it is `captionGap`.
    nonisolated static func captionGap(artworkHeight: CGFloat) -> CGFloat {
        #if os(tvOS)
        max(captionGap, (focusClearance + artworkHeight * focusGrowth / 2).rounded())
        #else
        captionGap
        #endif
    }

    /// A card's caption gap: `gap` (a grid's or a row's) elsewhere; on tvOS the one that clears the focused card's
    /// lift at its height (`captionGap(artworkHeight:)`), whatever the grid's, as every tvOS gap is that lift's.
    nonisolated static func titleGap(_ gap: CGFloat, artworkHeight: CGFloat) -> CGFloat {
        #if os(tvOS)
        captionGap(artworkHeight: artworkHeight)
        #else
        gap
        #endif
    }

    #if os(tvOS)
    /// How much the tvOS card style grows a focused card's artwork, as a fraction of its size.
    nonisolated static let focusGrowth: CGFloat = 0.1
    /// What stays between the focused card's grown artwork and its caption.
    nonisolated static let focusClearance: CGFloat = 8
    #endif
}

extension EnvironmentValues {
    /// The gap between a card's artwork and its caption (`PosterCard`): a grid sets its own (`GridCells.titleGap`).
    @Entry var cardTitleGap: CGFloat = PosterCard.captionGap
    /// The lines a card's title takes (`PosterCard`): a grid sets its own (`GridCells.titleLines`), else one.
    @Entry var cardTitleLines = 1
}

/// A card's key in its screen's `@FocusState`: the state is `key` while the card's button has focus, and setting it to
/// `key` moves focus there.
struct CardFocus {
    let binding: FocusState<String?>.Binding
    let key: String
}

extension View {
    @ViewBuilder
    func cardFocus(_ focus: CardFocus?) -> some View {
        if let focus { focused(focus.binding, equals: focus.key) } else { self }
    }
}

#if os(tvOS)
/// Inside a button's label: copies whether that button has focus into `focused`.
struct FocusReporter: View {
    @Binding var focused: Bool
    @Environment(\.isFocused) private var isFocused

    var body: some View {
        Color.clear.onChange(of: isFocused, initial: true) { focused = isFocused }
    }
}

/// A card's title, cut short with an ellipsis as any text. While `scrolls` (its card has focus, the title on one line)
/// and it doesn't fit, after a second it scrolls along as the system's lockups scroll theirs: round and round, with a
/// pause back at its start each round, its two ends fading out; with Reduce Motion on it stays cut short. Once
/// `scrolls` ends it is back at its start, cut short. Only the focused card measures its title or draws a frame a tick.
struct MarqueeTitle: View {
    let text: String
    let scrolls: Bool

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// The title's width on one line and its line's, measured while `scrolls`.
    @State private var textWidth: CGFloat = 0
    @State private var lineWidth: CGFloat = 0
    /// When the title started scrolling; nil while it holds still.
    @State private var start: Date?

    /// How long the focused title holds still first, in seconds.
    static let delay = 1.0
    /// Its speed, in points a second: about a thirtieth of the screen's width.
    static let speed: CGFloat = 60
    /// The pause back at its start each round, in seconds.
    static let pause: CGFloat = 1.2
    /// How far in from each end of the line the title fades out.
    static let fade: CGFloat = 24

    var body: some View {
        let overflows = scrolls && !reduceMotion && textWidth > lineWidth + 0.5
        Text(text)
            .opacity(start == nil ? 1 : 0)
            // Two backgrounds: in one, the line's measure would take the title's whole width as a ZStack does.
            .background {
                if scrolls { Color.clear.onGeometryChange(for: CGFloat.self) { $0.size.width } action: { lineWidth = $0 } }
            }
            .background(alignment: .topLeading) {
                if scrolls {
                    Text(text).lineLimit(1).fixedSize().hidden()
                        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { textWidth = $0 }
                }
            }
            .overlay(alignment: .topLeading) {
                if let start { scrolling(since: start) }
            }
            .task(id: overflows) {
                start = nil
                guard overflows else { return }
                try? await Task.sleep(for: .seconds(Self.delay))
                if !Task.isCancelled { start = .now }
            }
    }

    /// Two copies of the title a third of the line apart, moved towards the line's start by `speed` from `start`
    /// until the second stands where the first began, then held there (as the first at its start) for `pause`.
    private func scrolling(since start: Date) -> some View {
        let gap = (lineWidth / 3).rounded()
        let travel = (textWidth + gap) / Self.speed
        let edge = min(Self.fade / max(lineWidth, 1), 0.5)
        return TimelineView(.animation) { context in
            let phase = CGFloat(context.date.timeIntervalSince(start)).truncatingRemainder(dividingBy: travel + Self.pause)
            HStack(spacing: gap) {
                Text(text)
                Text(text)
            }
            .lineLimit(1)
            .fixedSize()
            .offset(x: -min(phase, travel) * Self.speed)
        }
        .frame(width: lineWidth, alignment: .leading)
        .clipped()
        .mask {
            LinearGradient(
                stops: [.init(color: .clear, location: 0), .init(color: .black, location: edge),
                        .init(color: .black, location: 1 - edge), .init(color: .clear, location: 1)],
                startPoint: .leading,
                endPoint: .trailing
            )
        }
    }
}
#endif

extension MediaCardUi {
    /// The card's state to accessibility: its caption, watched, the progress, the unwatched count.
    var accessibilityState: String {
        var parts: [String] = []
        if let caption { parts.append(caption) }
        if let progress {
            parts.append(T.shared.accessibility.mediaCardPartiallyWatched(percent: String(Int((progress.doubleValue * 100).rounded()))))
        } else if watched {
            parts.append(T.shared.accessibility.mediaCardWatched)
        }
        if let unwatchedLabel { parts.append(unwatchedLabel) }
        parts.append(contentsOf: qualityLabels)
        return parts.joined(separator: ", ")
    }
}

/// A card's artwork outline: a circle for an artist, else the medium radius's rounded rectangle.
struct CardArtworkShape: Shape {
    let circular: Bool

    func path(in rect: CGRect) -> Path {
        circular
            ? Circle().path(in: rect)
            : RoundedRectangle(cornerRadius: Radius.medium, style: .continuous).path(in: rect)
    }
}

/// The artwork and its badges, `size` points: the highest surface while it loads; without artwork (or when it fails)
/// the item's icon on it. The artwork is the card's `primaryArtwork`, its `retryArtwork` once that fails; a failed
/// `artwork` is remembered (`FailedArtwork`), so later cards start at the fallback. Blurred past recognition where the
/// card says (`blurred`: an unwatched episode's own still while spoilers are hidden). The quality labels down the
/// leading corner, the watched check or the unwatched count at the trailing one, the progress along the foot
/// (`ArtworkProgress`).
struct CardArtwork: View {
    let card: MediaCardUi
    let size: CGSize

    var body: some View {
        ZStack {
            Palette.surfaceContainerHighest
            let primary = card.primaryArtwork
            RemoteImage(artwork: primary, fallback: card.retryArtwork, blurred: card.blurred, size: size) { failed in
                if failed { ArtworkPlaceholder(kind: card.placeholder) }
            } onResult: { outcome in
                if outcome == .failed, let primary, primary.isEqual(card.artwork), card.fallbackArtwork != nil {
                    FailedArtwork.shared.remember(artwork: primary)
                }
            }
        }
        .frame(width: size.width, height: size.height)
        // One overlay for the marks a card may have, most cards none: each the artwork's size, its mark at its corner.
        .overlay { CardMarks(card: card) }
    }
}

/// The marks on a card's artwork (`CardArtwork`, the library grid's `PosterCell`), each the artwork's size with its
/// mark at its corner: the quality labels down the leading corner, the watched check or the unwatched count at the
/// trailing one, the progress along the foot.
struct CardMarks: View {
    let card: MediaCardUi

    /// The card has a mark to show.
    static func shows(_ card: MediaCardUi) -> Bool {
        (!card.qualityLabels.isEmpty && !card.placeholder.circular) || (card.unwatchedLabel != nil && !card.watched) || card.watched
            || card.progress != nil
    }

    var body: some View {
        if !card.qualityLabels.isEmpty, !card.placeholder.circular {
            // Hidden: the card's value says them.
            VStack(alignment: .leading, spacing: 4) {
                ForEach(card.qualityLabels.prefix(3), id: \.self) { BadgeView(text: $0) }
            }
            .padding(6)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .accessibilityHidden(true)
        }
        if let label = card.unwatchedLabel, !card.watched {
            UnwatchedCountBadge(text: label)
                .padding(6)
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topTrailing)
                .accessibilityHidden(true)
        } else if card.watched, card.progress == nil {
            // Hidden: SwiftUI names a checkmark symbol "Selected"; the card's value says "Watched".
            WatchedMark()
                .padding(6)
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topTrailing)
                .accessibilityHidden(true)
        }
        if let progress = card.progress {
            ArtworkProgress(value: progress.doubleValue)
        }
    }
}

/// A card's watched mark at the artwork's trailing corner, drawn as the unwatched count is (`UnwatchedCountBadge`):
/// a white check on a circle of the scrim at the count's opacity, its edge the same faint white line. As large as the
/// `title3` filled check symbol it replaces; the circle and its edge are shapes, so the edge lies exactly on the circle,
/// where a symbol's frame needn't be its circle's.
struct WatchedMark: View {
    var body: some View {
        Image(systemName: "circle.fill")
            .font(.title3)
            .hidden()
            .overlay {
                GeometryReader { geometry in
                    let diameter = min(geometry.size.width, geometry.size.height)
                    ZStack {
                        Circle().fill(Palette.scrim.opacity(UnwatchedCountBadge.scrimOpacity))
                        Circle().strokeBorder(.white.opacity(UnwatchedCountBadge.edgeOpacity), lineWidth: 1)
                        Image(systemName: "checkmark")
                            .font(.system(size: diameter * 0.42, weight: .bold))
                            .foregroundStyle(.white)
                    }
                    .frame(width: diameter, height: diameter)
                    .frame(width: geometry.size.width, height: geometry.size.height)
                }
            }
    }
}

/// A card's unwatched count ("4", "999+") at the artwork's trailing corner: white on the scrim at 72 % as the watched
/// check is (`scrimOpacity`, dark enough that a light-and-dark edge in the artwork behind doesn't break up the digits),
/// translucent over the artwork whatever the theme, on a capsule with continuous corners, a
/// circle for a short count, its edge a faint white line so it still stands out on dark artwork. The text is the
/// badges' (`BadgeView`), never shrunk to fit: a longer count lengthens the capsule, the padding around it following
/// the text size.
struct UnwatchedCountBadge: View {
    let text: String

    /// The scrim's opacity under the count, and under the watched check's mark (`CardMarks`), so the two match.
    nonisolated static let scrimOpacity = 0.72
    /// The faint white line round the count's capsule and the watched mark's circle, so either stands out on dark artwork.
    nonisolated static let edgeOpacity = 0.25

    /// The padding at each side and above and below the count, about half and a fifth of the text size.
    @ScaledMetric(relativeTo: .caption2) private var sidePadding: CGFloat = Self.basePadding.side
    @ScaledMetric(relativeTo: .caption2) private var endPadding: CGFloat = Self.basePadding.ends

    nonisolated private static var basePadding: (side: CGFloat, ends: CGFloat) {
        #if os(tvOS)
        (12, 5) // caption2: 23 points
        #else
        (6, 2.5) // caption2: 11 points (10 on the Mac)
        #endif
    }

    var body: some View {
        let shape = Capsule(style: .continuous)
        AtLeastSquare {
            Text(text)
                .font(.caption2.weight(.semibold))
                .monospacedDigit()
                .lineLimit(1)
                .fixedSize()
                .padding(.horizontal, sidePadding)
                .padding(.vertical, endPadding)
        }
        .foregroundStyle(.white)
        .background(Palette.scrim.opacity(Self.scrimOpacity), in: shape)
        .overlay { shape.strokeBorder(.white.opacity(Self.edgeOpacity), lineWidth: 1) }
    }
}

/// Its one child centred in a frame at least as wide as it is tall: a capsule behind it is then a circle for a short
/// child and grows sideways only past that.
private struct AtLeastSquare: Layout {
    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        guard let child = subviews.first else { return .zero }
        let size = child.sizeThatFits(.unspecified)
        return CGSize(width: max(size.width, size.height), height: size.height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        subviews.first?.place(at: CGPoint(x: bounds.midX, y: bounds.midY), anchor: .center, proposal: .unspecified)
    }
}

/// Progress on artwork (a poster, a Continue Watching card, an episode's thumbnail), one look wherever it sits there:
/// a capsule filled to `value` (0–1) in white on a 30 % white track (`Palette.artworkProgressFill`/`Track`) in every
/// theme and accent, inset from the artwork's sides and bottom, over a scrim fading from 60 % black at the bottom edge
/// to clear over the lowest 30 % of the artwork, so the bar reads on light and dark artwork alike. Laid over the
/// artwork, whose size it takes.
struct ArtworkProgress: View {
    let value: Double

    #if os(tvOS)
    private static let height: CGFloat = 6
    private static let inset: CGFloat = 10
    #else
    private static let height: CGFloat = 4
    private static let inset: CGFloat = 8
    #endif

    var body: some View {
        GeometryReader { geometry in
            let track = max(geometry.size.width - 2 * Self.inset, 0)
            ZStack(alignment: .bottom) {
                LinearGradient(colors: [Palette.scrim.opacity(0.6), Palette.scrim.opacity(0)], startPoint: .bottom, endPoint: .top)
                    .frame(height: geometry.size.height * 0.3)
                ZStack(alignment: .leading) {
                    Capsule().fill(Palette.artworkProgressTrack)
                    Capsule().fill(Palette.artworkProgressFill).frame(width: track * min(max(value, 0), 1))
                }
                .frame(width: track, height: Self.height)
                .clipShape(Capsule())
                .padding(.bottom, Self.inset)
            }
            .frame(width: geometry.size.width, height: geometry.size.height, alignment: .bottom)
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}

/// A card's place while its item is on its way: the artwork's outline and bars on its title's and caption's lines, on
/// the cards' fill. Each line keeps the room `PosterCard`'s takes (its font, its lines, the gap above), so the card
/// that takes its place is as tall and the page doesn't jump when the items arrive. Nothing in it takes focus.
struct BlankCard: View {
    let shape: CardShape_
    var width: CGFloat?

    @Environment(\.dimens) private var dimens
    @Environment(\.cardTitleGap) private var titleGap
    @Environment(\.cardTitleLines) private var titleLines
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        let width = width ?? dimens.cardWidth(shape)
        let lines = dynamicTypeSize.isAccessibilitySize ? 2 : 1
        VStack(alignment: .leading, spacing: PosterCard.titleGap(titleGap, artworkHeight: width / CGFloat(shape.aspect))) {
            RoundedRectangle(cornerRadius: Radius.medium, style: .continuous)
                .fill(Palette.surfaceContainer)
                .frame(width: width, height: width / CGFloat(shape.aspect))
            VStack(alignment: .leading, spacing: 2) {
                line(PosterCard.titleFont, lines: max(lines, titleLines), bar: width * 0.7, height: 12)
                line(.caption, lines: lines, bar: width * 0.4, height: 10)
            }
        }
        .frame(width: width, alignment: .leading)
        .accessibilityHidden(true)
    }

    /// `lines` lines of text in `font`, as much room as a card's line of it takes, with a bar `bar` wide on it.
    private func line(_ font: Font, lines: Int, bar: CGFloat, height: CGFloat) -> some View {
        Text(verbatim: " ")
            .font(font)
            .lineLimit(lines, reservesSpace: true)
            .hidden()
            .frame(maxWidth: .infinity, alignment: .leading)
            .overlay(alignment: .leading) {
                RoundedRectangle(cornerRadius: Radius.extraSmall, style: .continuous)
                    .fill(Palette.surfaceContainer)
                    .frame(width: bar, height: height)
            }
    }
}
