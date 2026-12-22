#if !os(macOS)
import Nuke
import PlezyKit
import SwiftUI
import UIKit

/// A library grid's card on iPhone, iPad and Apple TV (`CardCollection`): `PosterCard`'s look and behaviour drawn by
/// UIKit, so a scroll that reuses the cell updates two labels and an image view instead of a hosted card's view graph.
/// The artwork at `Style.width` and the shape's aspect, in the card's outline on the highest surface, loaded as
/// `CardArtwork` loads it (its `primaryArtwork`, then its `retryArtwork`; a failed artwork remembered in
/// `FailedArtwork`; the image last made for it shown until the new one comes, `LastMade`); its marks and, without
/// artwork, the item's placeholder over it, hosted (`CardMarks`, `ArtworkPlaceholder`) on the cards that have them.
/// Under it the title and the caption, one line each (two at the accessibility text sizes; the title on the grid's lines
/// where it gives more), their room kept.
///
/// iPhone and iPad: the artwork is the card's button: a tap or a click on it opens it (`onOpen`; the collection's own
/// touches, so a long press opens the card's menu and a drag scrolls, `CardCollection`), as does a keyboard's Return or a
/// controller's press while it has their focus; it dims while pressed, shows the focus ring under a keyboard's focus and
/// the pointer's effect on iPad. The title opens its link (`MediaCardUi.titleLink`) with a tap, underlined and
/// highlighted under the pointer. Cards it doesn't draw (a blurred still, a caption with its own link) stay
/// `PosterCard`s (`CardCollection.drawsPlain`).
///
/// Apple TV: the cell takes focus and the image view shows it, the system's lift, tilt and highlight
/// (`adjustsImageWhenAncestorFocused`), the marks floating with the image. That effect draws past the view's bounds, so
/// nothing clips it: the image is made in the card's outline (`ArtworkOutline`). The focused card's title, cut short,
/// scrolls (`MarqueeTitle`), and its text shows where the others' doesn't (the full-card layout).
///
/// To accessibility the card is the artwork's element, `card.<id>`: the title, the card's state, and "View details"
/// where the title links.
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
        /// The text shows on every card, not the focused one's alone.
        let caption: Bool
        let displayScale: CGFloat
        let tv: Bool
        let visualEffects: VisualEffects
        let openRoute: ((any Route) -> Void)?
        let environment: CardEnvironment
        #if os(tvOS)
        /// The plain surface in the card's outline, a rounded rectangle and an artist's circle: a card without its artwork.
        let blank: UIImage
        let blankCircle: UIImage
        private let placeholders = Placeholders()
        #endif

        @MainActor
        init(cells: GridCells, shape: CardShape_, caption: Bool, environment: CardEnvironment, values: EnvironmentValues, displayScale: CGFloat,
             tv: Bool, visualEffects: VisualEffects) {
            width = cells.cell
            aspect = CGFloat(shape.aspect)
            titleGap = PosterCard.titleGap(cells.titleGap, artworkHeight: width / aspect)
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
            self.caption = caption
            self.displayScale = displayScale
            self.tv = tv
            self.visualEffects = visualEffects
            openRoute = values.openRoute
            self.environment = environment
            #if os(tvOS)
            let size = CGSize(width: width, height: width / aspect)
            blank = ArtworkOutline(width: width, circular: false, surface: surface).blank(size: size, scale: displayScale)
            blankCircle = ArtworkOutline(width: width, circular: true, surface: surface).blank(size: size, scale: displayScale)
            #endif
        }

        var artworkSize: CGSize { CGSize(width: width, height: width / aspect) }

        /// `card`'s request for `artwork`, made at the card's size; Apple TV: in its outline.
        @MainActor
        func request(_ artwork: Artwork, for card: MediaCardUi) -> ImageRequest? {
            var request = ArtworkPrefetch.request(artwork, filling: artworkSize, displayScale: displayScale, tv: tv, visualEffects: visualEffects)
            #if os(tvOS)
            if card.blurred, artwork.isEqual(card.primaryArtwork) {
                request?.processors.append(ImageProcessors.GaussianBlur(radius: Int(width / 10 * displayScale)))
            }
            request?.processors.append(outline(of: card))
            #endif
            return request
        }

        #if os(tvOS)
        func outline(of card: MediaCardUi) -> ArtworkOutline {
            ArtworkOutline(width: width, circular: card.placeholder.circular, surface: surface)
        }

        /// The placeholder of `card`'s kind as an image, made once: the focus effect lights an image, not what lies over it.
        @MainActor
        func placeholder(of card: MediaCardUi) -> UIImage? {
            if let made = placeholders.images[card.placeholder] { return made }
            let renderer = ImageRenderer(
                content: ArtworkPlaceholder(kind: card.placeholder).frame(width: artworkSize.width, height: artworkSize.height).modifier(environment)
            )
            renderer.scale = displayScale
            let image = renderer.uiImage.flatMap(outline(of: card).process)
            placeholders.images[card.placeholder] = image
            return image
        }

        private final class Placeholders {
            var images: [PlaceholderKind: UIImage] = [:]
        }
        #endif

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
        var key: [AnyHashable] {
            [titleFont, captionFont, titleColor, captionColor, surface, ring, displayScale, titleLines, accessibilitySize, caption]
        }
    }

    /// Opens the card.
    var onOpen: (() -> Void)? {
        didSet {
            #if os(iOS)
            face.open = onOpen
            #endif
        }
    }

    #if os(iOS)
    /// Told whether the artwork has a keyboard's (or a controller's) focus.
    var onFocus: ((Bool) -> Void)?
    /// The touch that went down on the cell went down on the artwork: a tap on it opens the card.
    private(set) var touchedArtwork = false

    private let face = ArtworkFace()
    private let artwork = UIView()
    private var titleHovered = false
    #else
    /// The focused card's title, scrolling in the label's place.
    private var marquee: (UIView & UIContentView)?
    #endif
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

    override init(frame: CGRect) {
        super.init(frame: frame)
        image.contentMode = .scaleAspectFill
        image.accessibilityIgnoresInvertColors = true
        #if os(tvOS)
        image.adjustsImageWhenAncestorFocused = true
        image.masksFocusEffectToContents = true
        // Under the text, which the lifted image's shadow falls behind.
        contentView.addSubview(image)
        #endif
        for label in [title, caption] {
            label.lineBreakMode = .byTruncatingTail
            label.isAccessibilityElement = false
            contentView.addSubview(label)
        }
        #if os(iOS)
        artwork.isUserInteractionEnabled = false
        artwork.clipsToBounds = true
        image.clipsToBounds = true
        artwork.addSubview(image)
        face.addSubview(artwork)
        face.dims = artwork
        face.focusChanged = { [weak self] focused in self?.onFocus?(focused) }
        contentView.addSubview(face)
        title.addGestureRecognizer(UITapGestureRecognizer(target: self, action: #selector(openTitle)))
        title.addGestureRecognizer(UIHoverGestureRecognizer(target: self, action: #selector(hoverTitle)))
        accessibilityElements = [face]
        #endif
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
        let restyled = appliedStyleKey != styleKey
        if restyled {
            appliedStyleKey = styleKey
            appliedCircular = nil
            #if os(iOS)
            artwork.backgroundColor = style.surface
            #endif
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
            #if os(iOS)
            artwork.layer.cornerRadius = circular ? min(size.width, size.height) / 2 : Radius.medium
            artwork.layer.cornerCurve = circular ? .circular : .continuous
            face.ring(color: style.ring, radius: circular ? size.height / 2 : Radius.medium)
            face.hoverStyle = UIHoverStyle(shape: circular ? .capsule : .rect(cornerRadius: Radius.medium))
            #endif
        }

        #if os(iOS)
        if titleHovered {
            titleHovered = false
            title.attributedText = nil
        }
        #endif
        title.text = card.title
        caption.text = card.caption ?? " "
        let linked = card.titleLink != nil && style.openRoute != nil
        #if os(iOS)
        title.isUserInteractionEnabled = linked
        title.hoverStyle = linked ? UIHoverStyle(effect: .highlight, shape: .rect) : nil
        let element: UIView = face
        #else
        let element: UIView = self
        #endif

        element.isAccessibilityElement = true
        element.accessibilityLabel = card.title
        element.accessibilityValue = card.accessibilityState
        element.accessibilityIdentifier = "card.\(card.id)"
        element.accessibilityTraits = .button
        element.accessibilityCustomActions = linked
            ? [UIAccessibilityCustomAction(name: T.shared.mediaMenu.viewDetails) { [weak self] _ in self?.openTitle() ?? false }]
            : nil

        // A placeholder in the old look is drawn again too.
        if !same || (failed && restyled) {
            failed = false
            load(card.primaryArtwork, then: card.retryArtwork)
        }
        updateOverlay()
        #if os(tvOS)
        showFocus()
        #endif
        setNeedsLayout()
    }

    override func prepareForReuse() {
        super.prepareForReuse()
        onOpen = nil
        #if os(iOS)
        onFocus = nil
        touchedArtwork = false
        #endif
    }

    #if os(iOS)
    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent?) {
        touchedArtwork = touches.first.map { face.bounds.contains($0.location(in: face)) } ?? false
        super.touchesBegan(touches, with: event)
    }

    /// The collection highlights the cell under a touch: the artwork dims where the touch is on it.
    override var isHighlighted: Bool {
        didSet { face.pressed = isHighlighted && touchedArtwork }
    }
    #else
    override var canBecomeFocused: Bool { true }

    override func didUpdateFocus(in context: UIFocusUpdateContext, with coordinator: UIFocusAnimationCoordinator) {
        super.didUpdateFocus(in: context, with: coordinator)
        showFocus()
    }

    /// The text of the card as it has focus or not: shown, its title scrolling where it is cut short on its one line.
    private func showFocus() {
        guard let card, let style else { return }
        caption.isHidden = !style.caption && !isFocused
        let scrolls = isFocused && title.numberOfLines == 1 && title.intrinsicContentSize.width > style.width
        title.isHidden = caption.isHidden || scrolls
        guard scrolls else {
            marquee?.removeFromSuperview()
            marquee = nil
            return
        }
        let configuration = UIHostingConfiguration {
            MarqueeTitle(text: card.title, scrolls: true)
                .font(PosterCard.titleFont)
                .foregroundStyle(Palette.onBackground)
                .lineLimit(1)
                .frame(width: style.width, alignment: .leading)
                .modifier(style.environment)
        }
        .margins(.all, 0)
        if let marquee {
            marquee.configuration = configuration
        } else {
            let view = configuration.makeContentView()
            view.isAccessibilityElement = false
            view.accessibilityElementsHidden = true
            contentView.addSubview(view)
            marquee = view
            setNeedsLayout()
        }
    }

    /// What the card's menu lifts.
    var artworkView: UIView { image }

    /// The artwork, as the hosted card's button.
    override var accessibilityFrame: CGRect {
        get { UIAccessibility.convertToScreenCoordinates(image.frame, in: contentView) }
        set {}
    }
    #endif

    // MARK: Artwork

    /// Loads `artwork` (`fallback` once it fails or has no address); the placeholder once neither shows.
    private func load(_ artwork: Artwork?, then fallback: Artwork?) {
        loading?.cancel()
        loading = nil
        guard let style, let card else { return }
        image.image = blank
        guard let artwork, let request = style.request(artwork, for: card) else {
            if let fallback { load(fallback, then: nil) } else { fail() }
            return
        }
        if let cached = ImagePipeline.shared.cache[request] {
            image.image = cached.image
            if !card.blurred { LastMade.keepImage(cached.image, for: artwork.key) }
            return
        }
        if let last = LastMade.platformImage(for: artwork.key), !card.blurred {
            #if os(tvOS)
            image.image = style.outline(of: card).process(last)
            #else
            image.image = last
            #endif
        }
        let task = ImagePipeline.shared.imageTask(with: request)
        loading = Task { [weak self] in
            do {
                let response = try await withTaskCancellationHandler { try await task.response } onCancel: { task.cancel() }
                guard let self, !Task.isCancelled else { return }
                image.image = response.image
                if !card.blurred { LastMade.keep(response, for: artwork.key) }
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
        #if os(tvOS)
        if let style, let card { image.image = style.placeholder(of: card) }
        #else
        image.image = nil
        #endif
        updateOverlay()
    }

    /// What shows without an image: the surface; iPhone and iPad have it behind the image.
    private var blank: UIImage? {
        #if os(tvOS)
        card?.placeholder.circular == true ? style?.blankCircle : style?.blank
        #else
        nil
        #endif
    }

    /// The hosted marks and placeholder, on the cards that have either.
    private func updateOverlay() {
        guard let card, let style else { return }
        #if os(tvOS)
        // The placeholder is the image itself (`fail`).
        let placeholder = false
        #else
        let placeholder = failed
        #endif
        guard placeholder || CardMarks.shows(card) else {
            overlay?.isHidden = true
            return
        }
        let size = style.artworkSize
        let configuration = UIHostingConfiguration {
            ZStack {
                if placeholder { ArtworkPlaceholder(kind: card.placeholder) }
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
            #if os(tvOS)
            view.clipsToBounds = true
            view.layer.cornerCurve = .continuous
            image.overlayContentView.addSubview(view)
            #else
            artwork.addSubview(view)
            #endif
            overlay = view
        }
        #if os(tvOS)
        overlay?.layer.cornerRadius = card.placeholder.circular ? min(size.width, size.height) / 2 : ArtworkOutline.radius
        setNeedsLayout()
        #endif
    }

    // MARK: Layout

    override func layoutSubviews() {
        super.layoutSubviews()
        guard let style else { return }
        let size = style.artworkSize
        #if os(iOS)
        let bounds = CGRect(origin: .zero, size: size)
        face.frame = bounds
        artwork.frame = bounds
        #else
        // On whole pixels, as many as the image is made with.
        let bounds = CGRect(
            x: 0, y: 0, width: (size.width * style.displayScale).rounded() / style.displayScale,
            height: (size.height * style.displayScale).rounded() / style.displayScale
        )
        #endif
        image.frame = bounds
        overlay?.frame = bounds
        // The title's room is its lines' (kept for a shorter title), each text at the top of its room, as wide as its
        // words: its frame the text's own rect, which the label draws in full (a frame cut to its lines' height drops
        // a line).
        let rtl = effectiveUserInterfaceLayoutDirection == .rightToLeft
        let page = CGRect(x: 0, y: 0, width: size.width, height: .greatestFiniteMagnitude)
        var y = size.height + style.titleGap
        #if os(tvOS)
        marquee?.frame = CGRect(x: 0, y: y, width: size.width, height: style.titleRoom)
        #endif
        for (label, room) in [(title, style.titleRoom + 2), (caption, 0)] {
            let text = label.textRect(forBounds: page, limitedToNumberOfLines: label.numberOfLines)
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

    #if os(iOS)
    @objc private func hoverTitle(_ recognizer: UIHoverGestureRecognizer) {
        let inside = recognizer.state == .began || recognizer.state == .changed
        guard inside != titleHovered, let text = card?.title else { return }
        titleHovered = inside
        title.attributedText = inside ? NSAttributedString(string: text, attributes: [.underlineStyle: NSUnderlineStyle.single.rawValue]) : nil
        if !inside { title.text = text }
    }
    #endif
}

#if os(tvOS)
/// An image cut to a card's outline, transparent around it, on the card's surface (which shows through an image with
/// transparent parts). `width` is the card's, in points: an image made smaller keeps its corners' size on the card.
struct ArtworkOutline: ImageProcessing, Hashable, @unchecked Sendable {
    let width: CGFloat
    let circular: Bool
    let surface: UIColor

    /// The corners the system's card button style gives a card: from tvOS 26 rounder than the artwork's own.
    static let radius: CGFloat = if #available(tvOS 26, *) { 20 } else { Radius.medium }

    var identifier: String { "plezy/outline?\(width),\(circular),\(surface.cgColor.components ?? [])" }

    func process(_ image: PlatformImage) -> PlatformImage? {
        guard let source = image.uprightCGImage else { return image }
        let space = source.colorSpace.flatMap { $0.model == .rgb ? $0 : nil } ?? CGColorSpace(name: CGColorSpace.sRGB)!
        guard let context = CGContext(
            data: nil, width: source.width, height: source.height, bitsPerComponent: 8, bytesPerRow: 0, space: space,
            bitmapInfo: CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue
        ) else { return image }
        let rect = CGRect(x: 0, y: 0, width: source.width, height: source.height)
        fill(rect, in: context)
        context.draw(source, in: rect)
        return context.makeImage().map { UIImage(upright: $0) }
    }

    /// The surface alone, `size` points at `scale`.
    func blank(size: CGSize, scale: CGFloat) -> UIImage {
        let format = UIGraphicsImageRendererFormat()
        format.scale = scale
        return UIGraphicsImageRenderer(size: size, format: format).image { fill(CGRect(origin: .zero, size: size), in: $0.cgContext) }
    }

    /// Clips `context` to the outline and fills it with the surface.
    private func fill(_ rect: CGRect, in context: CGContext) {
        let outline = circular ? UIBezierPath(ovalIn: rect) : UIBezierPath(roundedRect: rect, cornerRadius: Self.radius * rect.width / width)
        context.addPath(outline.cgPath)
        context.clip()
        context.setFillColor(surface.cgColor)
        context.fill(rect)
    }
}
#endif

#if os(iOS)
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
#endif
