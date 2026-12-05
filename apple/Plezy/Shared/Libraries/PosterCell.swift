#if os(iOS)
import Nuke
import PlezyKit
import SwiftUI
import UIKit

/// A library grid's card on iPhone and iPad (`CardCollection`): `PosterCard`'s look and behaviour drawn by UIKit, so a
/// scroll that reuses the cell updates two labels and an image view instead of a hosted card's view graph. The artwork
/// at `Style.width` and the shape's aspect, in the card's outline on the highest surface, loaded as `CardArtwork` loads
/// it (its `primaryArtwork`, then its `retryArtwork`; a failed artwork remembered in `FailedArtwork`; the image last
/// made for it shown until the new one comes, `LastMade`); its marks and, without artwork, the item's placeholder over
/// it, hosted (`CardMarks`, `ArtworkPlaceholder`) on the cards that have them. Under it the title and the caption, one
/// line each (two at the accessibility text sizes; the title on the grid's lines where it gives more), their room kept.
///
/// The artwork is the card's button: a tap or a click on it opens it (`onOpen`; the collection's own touches, so a long
/// press opens the card's menu and a drag scrolls, `CardCollection`), as does a keyboard's Return or a controller's
/// press while it has their focus; it dims while pressed, shows the focus ring under a keyboard's focus and the
/// pointer's effect on iPad. The title opens its link (`MediaCardUi.titleLink`) with a tap, underlined and highlighted
/// under the pointer. To accessibility the card is the artwork's element, `card.<id>`: the title, the card's state,
/// and "View details" where the title links.
///
/// Cards it doesn't draw (a blurred still, a caption with its own link) stay `PosterCard`s (`CardCollection.drawsPlain`).
final class PosterCell: UICollectionViewCell {
    /// What every card of the grid shares: its size, its text and the environment its hosted marks take.
    struct Style {
        let width: CGFloat
        let aspect: CGFloat
        let titleGap: CGFloat
        let titleLines: Int
        /// The height the title keeps however short it is: its lines' as the hosted card's text reserves them (`room`).
        let titleRoom: CGFloat
        let accessibilitySize: Bool
        let titleFont: UIFont
        let captionFont: UIFont
        let titleColor: UIColor
        let captionColor: UIColor
        let surface: UIColor
        let ring: UIColor
        let displayScale: CGFloat
        let tv: Bool
        let visualEffects: VisualEffects
        let openRoute: ((any Route) -> Void)?
        let environment: CardEnvironment

        @MainActor
        init(cells: GridCells, shape: CardShape_, environment: CardEnvironment, values: EnvironmentValues, displayScale: CGFloat, tv: Bool,
             visualEffects: VisualEffects) {
            width = cells.cell
            aspect = CGFloat(shape.aspect)
            titleGap = cells.titleGap
            titleLines = cells.titleLines
            accessibilitySize = values.dynamicTypeSize.isAccessibilitySize
            // As SwiftUI's `.subheadline.weight(.semibold)` and `.caption` at the environment's text size.
            let traits = UITraitCollection(preferredContentSizeCategory: UIContentSizeCategory(values.dynamicTypeSize))
            let subheadline = UIFont.preferredFont(forTextStyle: .subheadline, compatibleWith: traits)
            titleFont = UIFont(
                descriptor: subheadline.fontDescriptor.addingAttributes([.traits: [UIFontDescriptor.TraitKey.weight: UIFont.Weight.semibold]]),
                size: 0
            )
            captionFont = .preferredFont(forTextStyle: .caption1, compatibleWith: traits)
            titleRoom = Self.room(lines: max(accessibilitySize ? 2 : 1, titleLines), size: values.dynamicTypeSize)
            titleColor = UIColor(Palette.onBackground)
            captionColor = UIColor(Palette.onSurfaceVariant)
            surface = UIColor(Palette.surfaceContainerHighest)
            ring = UIColor(Palette.focusRing)
            self.displayScale = displayScale
            self.tv = tv
            self.visualEffects = visualEffects
            openRoute = values.openRoute
            self.environment = environment
        }

        var artworkSize: CGSize { CGSize(width: width, height: width / aspect) }

        /// The height `PosterCard`'s title reserves for `lines` lines at a text size, measured once from its own text.
        @MainActor
        private static func room(lines: Int, size: DynamicTypeSize) -> CGFloat {
            let key = RoomKey(lines: lines, size: size)
            if let room = rooms[key] { return room }
            let text = Text(verbatim: "X").font(PosterCard.titleFont).lineLimit(lines, reservesSpace: true).dynamicTypeSize(size)
            let room = UIHostingController(rootView: text).sizeThatFits(in: CGSize(width: 1000, height: CGFloat.greatestFiniteMagnitude)).height
            rooms[key] = room
            return room
        }

        private struct RoomKey: Hashable {
            let lines: Int
            let size: DynamicTypeSize
        }

        @MainActor private static var rooms: [RoomKey: CGFloat] = [:]

        /// What tells two looks apart (the theme's colours, the text size and lines, the display).
        var key: [AnyHashable] { [titleFont, captionFont, titleColor, captionColor, surface, ring, displayScale, titleLines, accessibilitySize] }
    }

    /// Opens the card; told whether the artwork has a keyboard's (or a controller's) focus.
    var onOpen: (() -> Void)? {
        didSet { face.open = onOpen }
    }
    var onFocus: ((Bool) -> Void)?
    /// The touch that went down on the cell went down on the artwork: a tap on it opens the card.
    private(set) var touchedArtwork = false

    private let face = ArtworkFace()
    private let artwork = UIView()
    private let image = UIImageView()
    private var overlay: (UIView & UIContentView)?
    private let title = UILabel()
    private let caption = UILabel()
    private var card: MediaCardUi?
    private var style: Style?
    /// The look last applied to the cell's views (`Style.key`) and its outline's shape: a cell shown again in the same
    /// look sets only its card's texts and artwork.
    private var appliedStyleKey: [AnyHashable]?
    private var appliedCircular: Bool?
    private var loading: Task<Void, Never>?
    /// The artwork and its fallback have failed, or have no address: the placeholder shows.
    private var failed = false
    private var titleHovered = false

    override init(frame: CGRect) {
        super.init(frame: frame)
        artwork.isUserInteractionEnabled = false
        artwork.clipsToBounds = true
        image.contentMode = .scaleAspectFill
        image.clipsToBounds = true
        image.accessibilityIgnoresInvertColors = true
        artwork.addSubview(image)
        face.addSubview(artwork)
        face.dims = artwork
        face.focusChanged = { [weak self] focused in self?.onFocus?(focused) }
        for label in [title, caption] {
            label.lineBreakMode = .byTruncatingTail
            label.isAccessibilityElement = false
            contentView.addSubview(label)
        }
        contentView.addSubview(face)
        title.addGestureRecognizer(UITapGestureRecognizer(target: self, action: #selector(openTitle)))
        title.addGestureRecognizer(UIHoverGestureRecognizer(target: self, action: #selector(hoverTitle)))
        accessibilityElements = [face]
    }

    required init?(coder: NSCoder) { fatalError("init(coder:) is not used") }

    func show(_ card: MediaCardUi, style: Style) {
        // The same card at the same size keeps its artwork (a reconfigure, a refetch of an unchanged item).
        let same = (self.card.map { $0 === card || $0.isEqual(card) } ?? false) && self.style?.artworkSize == style.artworkSize
        let resized = self.style?.artworkSize != style.artworkSize
        self.style = style
        self.card = card
        let circular = card.placeholder.circular
        let size = style.artworkSize
        let styleKey = style.key
        if appliedStyleKey != styleKey {
            appliedStyleKey = styleKey
            appliedCircular = nil
            artwork.backgroundColor = style.surface
            let lines = style.accessibilitySize ? 2 : 1
            title.numberOfLines = max(lines, style.titleLines)
            caption.numberOfLines = lines
            title.font = style.titleFont
            caption.font = style.captionFont
            title.textColor = style.titleColor
            caption.textColor = style.captionColor
        }
        if appliedCircular != circular || resized {
            appliedCircular = circular
            artwork.layer.cornerRadius = circular ? min(size.width, size.height) / 2 : Radius.medium
            artwork.layer.cornerCurve = circular ? .circular : .continuous
            face.ring(color: style.ring, radius: circular ? size.height / 2 : Radius.medium)
            face.hoverStyle = UIHoverStyle(shape: circular ? .capsule : .rect(cornerRadius: Radius.medium))
        }

        if titleHovered {
            titleHovered = false
            title.attributedText = nil
        }
        title.text = card.title
        caption.text = card.caption ?? " "
        let linked = card.titleLink != nil && style.openRoute != nil
        title.isUserInteractionEnabled = linked
        title.hoverStyle = linked ? UIHoverStyle(effect: .highlight, shape: .rect) : nil

        face.isAccessibilityElement = true
        face.accessibilityLabel = card.title
        face.accessibilityValue = card.accessibilityState
        face.accessibilityIdentifier = "card.\(card.id)"
        face.accessibilityTraits = .button
        face.accessibilityCustomActions = linked
            ? [UIAccessibilityCustomAction(name: T.shared.mediaMenu.viewDetails) { [weak self] _ in self?.openTitle() ?? false }]
            : nil

        if !same {
            failed = false
            load(card.primaryArtwork, then: card.retryArtwork)
        }
        updateOverlay()
        setNeedsLayout()
    }

    override func prepareForReuse() {
        super.prepareForReuse()
        onOpen = nil
        onFocus = nil
        touchedArtwork = false
    }

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent?) {
        touchedArtwork = touches.first.map { face.bounds.contains($0.location(in: face)) } ?? false
        super.touchesBegan(touches, with: event)
    }

    /// The collection highlights the cell under a touch: the artwork dims where the touch is on it.
    override var isHighlighted: Bool {
        didSet { face.pressed = isHighlighted && touchedArtwork }
    }

    // MARK: Artwork

    /// Loads `artwork` (`fallback` once it fails or has no address); the placeholder once neither shows.
    private func load(_ artwork: Artwork?, then fallback: Artwork?) {
        loading?.cancel()
        loading = nil
        image.image = nil
        guard let style, let card else { return }
        guard let artwork,
              let request = ArtworkPrefetch.request(artwork, filling: style.artworkSize, displayScale: style.displayScale, tv: style.tv,
                                                    visualEffects: style.visualEffects) else {
            if let fallback { load(fallback, then: nil) } else { fail() }
            return
        }
        if let cached = ImagePipeline.shared.cache[request] {
            image.image = cached.image
            LastMade.keepImage(cached.image, for: artwork.key)
            return
        }
        image.image = LastMade.platformImage(for: artwork.key)
        let task = ImagePipeline.shared.imageTask(with: request)
        loading = Task { [weak self] in
            do {
                let response = try await withTaskCancellationHandler { try await task.response } onCancel: { task.cancel() }
                guard let self, !Task.isCancelled else { return }
                image.image = response.image
                LastMade.keep(response, for: artwork.key)
            } catch {
                guard let self, !Task.isCancelled, !(error is CancellationError) else { return }
                if case ImagePipeline.Error.cancelled? = error as? ImagePipeline.Error { return }
                // A card built later starts at its fallback.
                if artwork.isEqual(card.artwork), card.fallbackArtwork != nil { FailedArtwork.shared.remember(artwork: artwork) }
                if let fallback { load(fallback, then: nil) } else { fail() }
            }
        }
    }

    private func fail() {
        failed = true
        image.image = nil
        updateOverlay()
    }

    /// The hosted marks and placeholder, on the cards that have either.
    private func updateOverlay() {
        guard let card, let style else { return }
        guard failed || CardMarks.shows(card) else {
            overlay?.isHidden = true
            return
        }
        let size = style.artworkSize
        let failed = failed
        let configuration = UIHostingConfiguration {
            ZStack {
                if failed { ArtworkPlaceholder(kind: card.placeholder) }
                CardMarks(card: card)
            }
            .frame(width: size.width, height: size.height)
            .modifier(style.environment)
        }
        .margins(.all, 0)
        if let overlay {
            overlay.configuration = configuration
            overlay.isHidden = false
        } else {
            let view = configuration.makeContentView()
            view.isUserInteractionEnabled = false
            artwork.addSubview(view)
            overlay = view
        }
    }

    // MARK: Layout

    override func layoutSubviews() {
        super.layoutSubviews()
        guard let style else { return }
        let size = style.artworkSize
        face.frame = CGRect(origin: .zero, size: size)
        artwork.frame = face.bounds
        image.frame = artwork.bounds
        overlay?.frame = artwork.bounds
        // The title's room is its lines' (kept for a shorter title), each text at the top of its room, as wide as its
        // words: its frame the text's own rect, which the label draws in full (a frame cut to its lines' height drops
        // a line).
        let rtl = effectiveUserInterfaceLayoutDirection == .rightToLeft
        let bounds = CGRect(x: 0, y: 0, width: size.width, height: .greatestFiniteMagnitude)
        var y = size.height + style.titleGap
        for (label, room) in [(title, style.titleRoom + 2), (caption, 0)] {
            let text = label.textRect(forBounds: bounds, limitedToNumberOfLines: label.numberOfLines)
            let frame = CGSize(width: min(ceil(text.width), size.width), height: text.height)
            let top = (y * style.displayScale).rounded() / style.displayScale
            label.frame = CGRect(x: rtl ? size.width - frame.width : 0, y: top, width: frame.width, height: frame.height)
            y += room
        }
    }

    // MARK: Title link

    @objc @discardableResult private func openTitle() -> Bool {
        guard let route = card?.titleLink, let open = style?.openRoute else { return false }
        open(route)
        return true
    }

    @objc private func hoverTitle(_ recognizer: UIHoverGestureRecognizer) {
        let inside = recognizer.state == .began || recognizer.state == .changed
        guard inside != titleHovered, let text = card?.title else { return }
        titleHovered = inside
        title.attributedText = inside ? NSAttributedString(string: text, attributes: [.underlineStyle: NSUnderlineStyle.single.rawValue]) : nil
        if !inside { title.text = text }
    }
}

/// The card's artwork as its button, its touches the cell's: dims while pressed; a keyboard's Return or Space or a
/// controller's press opens the card while it has their focus, which draws the white ring of `focusRing`, 3 points
/// out and 2 wide; VoiceOver's activation opens it too.
private final class ArtworkFace: UIView {
    var open: (() -> Void)?
    var focusChanged: ((Bool) -> Void)?
    /// What dims while pressed: the artwork with its marks.
    weak var dims: UIView?
    var pressed = false {
        didSet { dims?.alpha = pressed ? 0.7 : 1 }
    }
    private let ringLayer = CAShapeLayer()
    private var radius: CGFloat = 0
    private static let keys: Set<UIKeyboardHIDUsage> = [.keyboardReturnOrEnter, .keyboardSpacebar, .keypadEnter]

    override init(frame: CGRect) {
        super.init(frame: frame)
        focusEffect = nil
        ringLayer.fillColor = nil
        ringLayer.lineWidth = 2
        ringLayer.isHidden = true
        layer.addSublayer(ringLayer)
    }

    required init?(coder: NSCoder) { fatalError("init(coder:) is not used") }

    func ring(color: UIColor, radius: CGFloat) {
        ringLayer.strokeColor = color.cgColor
        self.radius = radius
        setNeedsLayout()
    }

    override var canBecomeFocused: Bool { true }

    override func layoutSubviews() {
        super.layoutSubviews()
        // `strokeBorder` of the outset rounded rectangle: the line inside its edge.
        let outset = bounds.insetBy(dx: -3, dy: -3)
        ringLayer.path = UIBezierPath(roundedRect: outset.insetBy(dx: 1, dy: 1), cornerRadius: radius + 3 - 1).cgPath
    }

    override func didUpdateFocus(in context: UIFocusUpdateContext, with coordinator: UIFocusAnimationCoordinator) {
        super.didUpdateFocus(in: context, with: coordinator)
        ringLayer.isHidden = !isFocused
        if !isFocused { pressed = false }
        focusChanged?(isFocused)
    }

    private func activates(_ presses: Set<UIPress>) -> Bool {
        presses.contains { press in press.type == .select || press.key.map { Self.keys.contains($0.keyCode) } == true }
    }

    override func pressesBegan(_ presses: Set<UIPress>, with event: UIPressesEvent?) {
        guard isFocused, activates(presses) else { return super.pressesBegan(presses, with: event) }
        pressed = true
    }

    override func pressesEnded(_ presses: Set<UIPress>, with event: UIPressesEvent?) {
        guard pressed, activates(presses) else { return super.pressesEnded(presses, with: event) }
        pressed = false
        open?()
    }

    override func pressesCancelled(_ presses: Set<UIPress>, with event: UIPressesEvent?) {
        pressed = false
        super.pressesCancelled(presses, with: event)
    }

    override func accessibilityActivate() -> Bool {
        guard let open else { return false }
        open()
        return true
    }
}
#endif
