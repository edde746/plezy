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
/// The artwork is the card's button: a tap, a click or a keyboard's Return opens it (`onOpen`); it dims while pressed,
/// shows the focus ring under a keyboard's focus and the pointer's effect on iPad. The title opens its link
/// (`MediaCardUi.titleLink`) with a tap, underlined and highlighted under the pointer. To accessibility the card is the
/// artwork's element, `card.<id>`: the title, the card's state, and "View details" where the title links.
///
/// Cards it doesn't draw (a blurred still, a caption with its own link) stay `PosterCard`s (`CardCollection.drawsPlain`).
final class PosterCell: UICollectionViewCell {
    /// What every card of the grid shares: its size, its text and the environment its hosted marks take.
    struct Style {
        let width: CGFloat
        let aspect: CGFloat
        let titleGap: CGFloat
        let titleLines: Int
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

        /// What tells two looks apart (the theme's colours, the text size, the display).
        var key: [AnyHashable] { [titleFont, captionFont, titleColor, captionColor, surface, ring, displayScale] }
    }

    /// Opens the card; told whether the artwork has a keyboard's (or a controller's) focus.
    var onOpen: (() -> Void)?
    var onFocus: ((Bool) -> Void)?

    private let button = ArtworkButton()
    private let artwork = UIView()
    private let image = UIImageView()
    private var overlay: (UIView & UIContentView)?
    private let title = UILabel()
    private let caption = UILabel()
    private var card: MediaCardUi?
    private var style: Style?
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
        button.addSubview(artwork)
        button.dims = artwork
        button.addAction(UIAction { [weak self] _ in self?.onOpen?() }, for: .primaryActionTriggered)
        button.focusChanged = { [weak self] focused in self?.onFocus?(focused) }
        for label in [title, caption] {
            label.lineBreakMode = .byTruncatingTail
            label.isAccessibilityElement = false
            contentView.addSubview(label)
        }
        contentView.addSubview(button)
        title.addGestureRecognizer(UITapGestureRecognizer(target: self, action: #selector(openTitle)))
        title.addGestureRecognizer(UIHoverGestureRecognizer(target: self, action: #selector(hoverTitle)))
        accessibilityElements = [button]
    }

    required init?(coder: NSCoder) { fatalError("init(coder:) is not used") }

    func show(_ card: MediaCardUi, style: Style) {
        // The same card at the same size keeps its artwork (a reconfigure, a refetch of an unchanged item).
        let same = (self.card.map { $0 === card || $0.isEqual(card) } ?? false) && self.style?.artworkSize == style.artworkSize
        self.style = style
        self.card = card
        let circular = card.placeholder.circular
        let size = style.artworkSize
        artwork.backgroundColor = style.surface
        artwork.layer.cornerRadius = circular ? min(size.width, size.height) / 2 : Radius.medium
        artwork.layer.cornerCurve = circular ? .circular : .continuous
        button.ring(color: style.ring, radius: circular ? size.height / 2 : Radius.medium)
        button.hoverStyle = UIHoverStyle(shape: circular ? .capsule : .rect(cornerRadius: Radius.medium))

        let lines = style.accessibilitySize ? 2 : 1
        title.numberOfLines = max(lines, style.titleLines)
        caption.numberOfLines = lines
        title.font = style.titleFont
        caption.font = style.captionFont
        title.textColor = style.titleColor
        caption.textColor = style.captionColor
        titleHovered = false
        title.attributedText = nil
        title.text = card.title
        caption.text = card.caption ?? " "
        let linked = card.titleLink != nil && style.openRoute != nil
        title.isUserInteractionEnabled = linked
        title.hoverStyle = linked ? UIHoverStyle(effect: .highlight, shape: .rect) : nil

        button.isAccessibilityElement = true
        button.accessibilityLabel = card.title
        button.accessibilityValue = card.accessibilityState
        button.accessibilityIdentifier = "card.\(card.id)"
        button.accessibilityTraits = .button
        button.accessibilityCustomActions = linked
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
            LastMade.keep(ImageResponse(container: cached, request: request), for: artwork.key)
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
        button.frame = CGRect(origin: .zero, size: size)
        artwork.frame = button.bounds
        image.frame = artwork.bounds
        overlay?.frame = artwork.bounds
        // Each label's room is its lines' (kept for a shorter text), the text at its top, as wide as its words.
        let rtl = effectiveUserInterfaceLayoutDirection == .rightToLeft
        var y = size.height + style.titleGap
        for (label, gap) in [(title, CGFloat(2)), (caption, CGFloat(0))] {
            let room = label.font.lineHeight * CGFloat(label.numberOfLines)
            let fits = label.sizeThatFits(CGSize(width: size.width, height: room))
            let frame = CGSize(width: min(ceil(fits.width), size.width), height: min(fits.height, room))
            let top = (y * style.displayScale).rounded() / style.displayScale
            label.frame = CGRect(x: rtl ? size.width - frame.width : 0, y: top, width: frame.width, height: frame.height)
            y += room + gap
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

/// The card's artwork as its button: dims while pressed; under a keyboard's focus the white ring of `focusRing`,
/// 3 points out and 2 wide, instead of the system's halo.
private final class ArtworkButton: UIButton {
    var focusChanged: ((Bool) -> Void)?
    /// What dims while pressed: the artwork with its marks.
    weak var dims: UIView?
    private let ringLayer = CAShapeLayer()
    private var radius: CGFloat = 0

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

    override var isHighlighted: Bool {
        didSet { dims?.alpha = isHighlighted ? 0.7 : 1 }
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
        focusChanged?(isFocused)
    }
}
#endif
