#if os(iOS)
import PlezyKit
import SwiftUI
import UIKit

/// A library's grid or list on iPhone and iPad (`LibraryPagedGrid`): a collection view whose cells show the cards, the
/// grid's as UIKit cells (`PosterCell`), the list's rows and the blank cards until an item loads as hosted SwiftUI
/// (`MediaListRow`, `BlankCard`, and `PosterCard` for the cards `PosterCell` doesn't draw), reused as the grid
/// scrolls, so a scroll builds no new card views, and UIKit prepares the next cells ahead of the frame that shows them.
/// The cells are keyed by their items' ids (an unloaded slot, or a second copy of an item, by its index): a refetch that
/// moves an item moves its cell, and one that changes an item redraws its cell.
///
/// Grid: `cells`' columns at the leading margin, the rows `cells.spacing` × 1.5 apart and `cardHeight` tall; list: the
/// rows as tall as each needs. `margins` around the items, `safeArea` above and below them: the collection reaches up
/// and down under the bars, as a scroll view does, its items starting below them. `header` and `footer`, where given,
/// the page's own content above and below the items (a View all's title row, its next page's spinner), across the
/// collection's width and as tall as each needs, scrolling with them.
struct CardCollection: UIViewRepresentable {
    let model: CardCollectionModel
    let total: Int
    let card: (Int) -> MediaCardUi?
    /// The state the cards come from, and whether another state holds the same cards (`hasSameCards`): an update with
    /// the same cards applies none.
    let cardsToken: AnyObject
    let sameCards: (AnyObject) -> Bool
    /// Calls its block with each loaded card and its index (`forEachCard`), not with the slots still loading.
    let forEachCard: (@escaping (Int, MediaCardUi) -> Void) -> Void
    let shape: CardShape_
    let list: Bool
    let density: Int32
    let cells: GridCells
    let cardHeight: CGFloat
    let margins: EdgeInsets
    let safeArea: EdgeInsets
    /// The tab shows (`libraryTabActive`): VoiceOver reads it.
    let active: Bool
    /// Artwork fetched ahead is asked for as the cards ask for theirs (`ArtworkPrefetch`).
    let tv: Bool
    let visualEffects: VisualEffects
    let onVisible: (Int, Int) -> Void
    let onScrolling: (Bool) -> Void
    let onMove: () -> Void
    let onScrolledUnderTop: ((Bool) -> Void)?
    let onMissing: (Int) -> Void
    let onOpen: (MediaCardUi) -> Void
    let onMenu: (MediaCardUi) -> Void
    /// The collection's accessibility identifier.
    let identifier: String
    var header: AnyView?
    var footer: AnyView?
    /// Each card's own menu (an Explore card's), shown by a long press on its artwork instead of the shared item menu;
    /// a controller's X still calls `onMenu`.
    var menu: ((MediaCardUi) -> [ItemMenuEntry])?

    func makeCoordinator() -> CardCollectionModel { model }

    func makeUIView(context: Context) -> UICollectionView { context.coordinator.makeView() }

    func updateUIView(_ view: UICollectionView, context: Context) {
        context.coordinator.update(self, environment: context.environment)
    }

    static func dismantleUIView(_ view: UICollectionView, coordinator: CardCollectionModel) {
        coordinator.stop()
    }
}

/// A cell's identity: its item's id, else its slot (not loaded yet, or a second copy of an item already shown).
enum CardCellID: Hashable {
    case item(String)
    case slot(Int)
}

/// The collection behind a `CardCollection`, kept by its grid's view: its data source, what it last showed, and its
/// scrolling, which the grid drives (`scroll(to:animated:)`, `scrollToTop()`).
@MainActor
final class CardCollectionModel: NSObject, UICollectionViewDelegate, UICollectionViewDataSourcePrefetching {
    private var view: CardCollectionView?
    private var dataSource: UICollectionViewDiffableDataSource<Int, CardCellID>?
    private var props: CardCollection?
    private var environment: CardEnvironment?
    /// The grid's UIKit cards' shared look (`PosterCell`), made with the props and the environment, and the theme it
    /// was made in: made again only when one of them changed.
    private var style: PosterCell.Style?
    private var styleTheme: ObjectIdentifier?
    private var layout: LayoutKey?
    /// The state whose cards were last applied (`sameCards`).
    private var cardsToken: AnyObject?
    /// The cells' ids as last applied, and the card each item's cell shows.
    private var ids: [CardCellID] = []
    private var cards: [String: MediaCardUi] = [:]
    /// What was last told: the visible span, scrolled under the top.
    private var visible: (first: Int, count: Int)?
    private var scrolledUnderTop: Bool?
    /// Inside `update`, called from SwiftUI's update, when a store the reports reach must not change SwiftUI's state.
    private var updating = false
    private var reportScheduled = false
    private var missing: Set<Int> = []
    private var dragging = false
    /// Holds the screen at its full refresh rate while the grid moves.
    private let fullRate = FullRateLink()
    /// The focused card's menu for a controller's X (`GamepadInput.cellMenu`).
    private let cellMenu = ItemMenuOpener()
    /// The card whose own menu (`CardCollection.menu`) was opened last.
    private var menuCard: MediaCardUi?
    /// How far past the cells UIKit prepares their page is asked for: most of a Jellyfin or Emby page (72 items; a
    /// Plex page is 200), so the next page is on its way before a fling reaches its first blank cards.
    private static let pageAhead = 60

    func makeView() -> UICollectionView {
        let layout = UICollectionViewCompositionalLayout { [weak self] _, _ in self?.section() ?? Self.emptySection() }
        let view = CardCollectionView(frame: .zero, collectionViewLayout: layout)
        // A view made again (the grid shown anew) starts from nothing shown.
        ids = []
        cards = [:]
        cardsToken = nil
        self.layout = nil
        visible = nil
        scrolledUnderTop = nil
        view.laidOut = { [weak self] in self?.scheduleReport() }
        view.backgroundColor = .clear
        // The bars' room is the props' safe area, set as the content inset.
        view.contentInsetAdjustmentBehavior = .never
        view.showsVerticalScrollIndicator = false
        view.showsHorizontalScrollIndicator = false
        view.alwaysBounceVertical = true
        // A card is a button: a tap opens it, not a selection (`shouldSelectItemAt`).
        view.delegate = self
        view.prefetchDataSource = self
        let registration = UICollectionView.CellRegistration<UICollectionViewCell, CardCellID> { [weak self] cell, path, _ in
            self?.configure(cell, at: path.item)
        }
        let plain = UICollectionView.CellRegistration<PosterCell, CardCellID> { [weak self] cell, path, _ in
            self?.configure(cell, at: path.item)
        }
        dataSource = UICollectionViewDiffableDataSource(collectionView: view) { [weak self] view, path, id in
            if let self, let props, drawsPlain(props.card(path.item)) {
                return view.dequeueConfiguredReusableCell(using: plain, for: path, item: id)
            }
            return view.dequeueConfiguredReusableCell(using: registration, for: path, item: id)
        }
        let header = UICollectionView.SupplementaryRegistration<UICollectionViewCell>(elementKind: UICollectionView.elementKindSectionHeader) {
            [weak self] view, _, _ in
            view.contentConfiguration = self?.supplementary(self?.props?.header)
        }
        let footer = UICollectionView.SupplementaryRegistration<UICollectionViewCell>(elementKind: UICollectionView.elementKindSectionFooter) {
            [weak self] view, _, _ in
            view.contentConfiguration = self?.supplementary(self?.props?.footer)
        }
        dataSource?.supplementaryViewProvider = { view, kind, path in
            view.dequeueConfiguredReusableSupplementary(using: kind == UICollectionView.elementKindSectionHeader ? header : footer, for: path)
        }
        self.view = view
        return view
    }

    func update(_ props: CardCollection, environment values: EnvironmentValues) {
        guard let view, let dataSource else { return }
        updating = true
        defer { updating = false }
        self.props = props
        let key = LayoutKey(props)
        let relaid = key != layout
        layout = key
        let environment = CardEnvironment(values)
        let theme = ThemeState.shared.theme.map(ObjectIdentifier.init)
        let style: PosterCell.Style?
        if props.list {
            style = nil
        } else if let kept = self.style, !relaid, environment.key == self.environment?.key, theme == styleTheme,
                  kept.displayScale == values.displayScale, kept.tv == props.tv, kept.visualEffects == props.visualEffects {
            style = kept
        } else {
            style = PosterCell.Style(
                cells: props.cells, shape: props.shape, environment: environment, values: values, displayScale: values.displayScale, tv: props.tv,
                visualEffects: props.visualEffects
            )
        }
        // A new theme changes the palette without the environment's knowing.
        let restyled = environment.key != self.environment?.key || style?.key != self.style?.key
        self.environment = environment
        self.style = style
        styleTheme = theme
        view.semanticContentAttribute = values.layoutDirection == .rightToLeft ? .forceRightToLeft : .forceLeftToRight
        view.accessibilityElementsHidden = !props.active
        view.accessibilityIdentifier = props.identifier
        if #available(iOS 26, *) {
            // The library's header row, told when the items are scrolled under it, draws the scroll edge
            // (`drawnScrollEdge`), the system's own hidden.
            view.topEdgeEffect.isHidden = props.onScrolledUnderTop != nil
        }

        let inset = UIEdgeInsets(top: props.safeArea.top, left: 0, bottom: props.safeArea.bottom, right: 0)
        if view.contentInset != inset {
            let atTop = view.contentOffset.y <= -view.contentInset.top + 0.5
            view.contentInset = inset
            if atTop { view.contentOffset.y = -inset.top }
        }

        // A new layout (turned, the sidebar shown or hidden, another density) keeps the first item shown where it was,
        // as far as the grid scrolls, unless the grid is at its top.
        let anchor = relaid ? firstShown(in: view) : nil
        if relaid { view.collectionViewLayout.invalidateLayout() }
        apply(props, to: dataSource, reload: relaid || restyled)
        // The header and the footer shown take the props' content; the others take it as they show.
        for kind in [UICollectionView.elementKindSectionHeader, UICollectionView.elementKindSectionFooter] {
            guard let shown = view.supplementaryView(forElementKind: kind, at: IndexPath(item: 0, section: 0)) as? UICollectionViewCell else { continue }
            shown.contentConfiguration = supplementary(kind == UICollectionView.elementKindSectionHeader ? props.header : props.footer)
        }
        if let anchor {
            view.layoutIfNeeded()
            if let frame = view.layoutAttributesForItem(at: IndexPath(item: anchor.index, section: 0))?.frame {
                let top = -view.adjustedContentInset.top
                let bottom = max(top, view.contentSize.height + view.adjustedContentInset.bottom - view.bounds.height)
                view.contentOffset.y = min(max(frame.minY - anchor.below + top, top), bottom)
            }
        }
        scheduleReport()
    }

    /// The first item shown and how far its top lies below the top of the visible area; nil at the grid's top.
    private func firstShown(in view: UICollectionView) -> (index: Int, below: CGFloat)? {
        let visibleTop = view.contentOffset.y + view.adjustedContentInset.top
        guard visibleTop > 0.5, let path = view.indexPathsForVisibleItems.min(),
              let frame = view.layoutAttributesForItem(at: path)?.frame else { return nil }
        return (path.item, frame.minY - visibleTop)
    }

    /// The items' ids and cards as `props` has them, applied: every cell made again on `reload` (a new layout or look),
    /// else the cells whose card changed; nothing when the cards are those last applied. An item in two slots shows in
    /// the first, the other a slot of its own.
    private func apply(_ props: CardCollection, to dataSource: UICollectionViewDiffableDataSource<Int, CardCellID>, reload: Bool) {
        if !reload, let last = cardsToken, props.sameCards(last) { return }
        cardsToken = props.cardsToken
        var ids = (0..<props.total).map(CardCellID.slot)
        var cards: [String: MediaCardUi] = [:]
        var shownAt: [String: Int] = [:]
        // The loaded cards come in no order.
        props.forEachCard { index, card in
            guard index < ids.count else { return }
            if let other = shownAt[card.id] {
                guard index < other else { return }
                ids[other] = .slot(other)
            }
            shownAt[card.id] = index
            cards[card.id] = card
            ids[index] = .item(card.id)
        }
        var changed: [CardCellID] = []
        var remade: [CardCellID] = []
        if !reload {
            for (id, card) in cards {
                guard let shown = self.cards[id], shown !== card, !shown.isEqual(card) else { continue }
                // A card that moves between the UIKit and the hosted cell takes the other kind of cell.
                if drawsPlain(shown) == drawsPlain(card) { changed.append(.item(id)) } else { remade.append(.item(id)) }
            }
        }
        self.cards = cards
        guard reload || ids != self.ids || !changed.isEmpty || !remade.isEmpty else { return }
        self.ids = ids
        var snapshot = NSDiffableDataSourceSnapshot<Int, CardCellID>()
        snapshot.appendSections([0])
        snapshot.appendItems(ids)
        if reload {
            dataSource.applySnapshotUsingReloadData(snapshot)
        } else {
            snapshot.reconfigureItems(changed)
            snapshot.reloadItems(remade)
            dataSource.apply(snapshot, animatingDifferences: false)
        }
    }

    /// The grid's cards are UIKit cells (`PosterCell`) but those it doesn't draw: a blurred still, a caption with its
    /// own link; the list's rows and the blank cards stay hosted.
    private func drawsPlain(_ card: MediaCardUi?) -> Bool {
        guard let props, let card, !props.list else { return false }
        return !card.blurred && card.captionLink == nil
    }

    private func configure(_ cell: PosterCell, at index: Int) {
        guard let props, let style, let card = props.card(index) else { return }
        cell.show(card, style: style)
        cell.onOpen = { props.onOpen(card) }
        cell.onFocus = { [weak self] focused in if focused { self?.focusMenu(at: index) } }
    }

    private func configure(_ cell: UICollectionViewCell, at index: Int) {
        guard let props, let environment else { return }
        let card = props.card(index)
        if card == nil { ask(missing: index) }
        cell.contentConfiguration = UIHostingConfiguration {
            CardCell(
                card: card, shape: props.shape, cells: props.cells, height: props.list ? nil : props.cardHeight,
                density: props.density, onOpen: props.onOpen, onMenu: props.onMenu
            )
            .modifier(environment)
        }
        .margins(.all, 0)
    }

    /// A header's or a footer's content, in the collection's environment.
    private func supplementary(_ content: AnyView?) -> UIHostingConfiguration<AnyView, EmptyView>? {
        guard let content, let environment else { return nil }
        return UIHostingConfiguration { AnyView(content.modifier(environment)) }.margins(.all, 0)
    }

    /// The grid's rows, or the list's.
    private func section() -> NSCollectionLayoutSection {
        guard let props, props.cardHeight > 0 || props.list else { return Self.emptySection() }
        let cells = props.cells
        let width = CGFloat(cells.columns) * cells.cell + CGFloat(cells.columns - 1) * cells.spacing
        let section: NSCollectionLayoutSection
        if props.list {
            let size = NSCollectionLayoutSize(widthDimension: .absolute(width), heightDimension: .estimated(120))
            section = NSCollectionLayoutSection(group: .horizontal(layoutSize: size, subitems: [NSCollectionLayoutItem(layoutSize: size)]))
        } else {
            let item = NSCollectionLayoutItem(layoutSize: .init(widthDimension: .absolute(cells.cell), heightDimension: .absolute(props.cardHeight)))
            let group = NSCollectionLayoutGroup.horizontal(
                layoutSize: .init(widthDimension: .absolute(width), heightDimension: .absolute(props.cardHeight)),
                repeatingSubitem: item, count: cells.columns
            )
            group.interItemSpacing = .fixed(cells.spacing)
            section = NSCollectionLayoutSection(group: group)
            section.interGroupSpacing = cells.spacing * 1.5
        }
        // From the collection's own edges: its safe area is the content inset's.
        section.contentInsetsReference = .none
        section.contentInsets = NSDirectionalEdgeInsets(top: props.margins.top, leading: props.margins.leading, bottom: props.margins.bottom, trailing: 0)
        section.boundarySupplementaryItems = [
            props.header.map { _ in (UICollectionView.elementKindSectionHeader, NSRectAlignment.top) },
            props.footer.map { _ in (UICollectionView.elementKindSectionFooter, NSRectAlignment.bottom) },
        ].compactMap { $0 }.map { kind, alignment in
            NSCollectionLayoutBoundarySupplementaryItem(
                layoutSize: .init(widthDimension: .fractionalWidth(1), heightDimension: .estimated(60)), elementKind: kind, alignment: alignment
            )
        }
        // Across the whole collection, outside the items' margins.
        section.supplementaryContentInsetsReference = .none
        return section
    }

    /// A section of no size, for a layout asked before the collection has its props.
    private static func emptySection() -> NSCollectionLayoutSection {
        let size = NSCollectionLayoutSize(widthDimension: .absolute(1), heightDimension: .absolute(1))
        return NSCollectionLayoutSection(group: .horizontal(layoutSize: size, subitems: [NSCollectionLayoutItem(layoutSize: size)]))
    }

    // MARK: Scrolling

    /// Scrolls the item at `index` to the top of the visible area (as far as the grid scrolls).
    func scroll(to index: Int, animated: Bool) {
        guard let view, let props, index >= 0, index < props.total else { return }
        view.layoutIfNeeded()
        let path = IndexPath(item: index, section: 0)
        if props.list {
            view.scrollToItem(at: path, at: .top, animated: animated)
        } else if let frame = view.layoutAttributesForItem(at: path)?.frame {
            let top = -view.adjustedContentInset.top
            let bottom = max(top, view.contentSize.height + view.adjustedContentInset.bottom - view.bounds.height)
            move(view, to: min(max(frame.minY + top, top), bottom), animated: animated)
        }
    }

    /// Back to the top, animated.
    func scrollToTop() {
        guard let view else { return }
        move(view, to: -view.adjustedContentInset.top, animated: true)
    }

    /// Scrolls `view` to `y`, at the full rate while it animates there.
    private func move(_ view: UICollectionView, to y: CGFloat, animated: Bool) {
        let moves = abs(view.contentOffset.y - y) >= 0.5
        if animated, moves { fullRate.running = true }
        view.setContentOffset(CGPoint(x: view.contentOffset.x, y: y), animated: animated && moves)
    }

    /// The grid left the screen: no full rate held for it, no menu of its cells left for a controller.
    func stop() {
        fullRate.running = false
        if GamepadInput.shared.cellMenu === cellMenu { GamepadInput.shared.cellMenu = nil }
    }

    func scrollViewWillBeginDragging(_ scrollView: UIScrollView) {
        dragging = true
        fullRate.running = true
        props?.onScrolling(true)
        props?.onMove()
    }

    func scrollViewDidEndDragging(_ scrollView: UIScrollView, willDecelerate decelerate: Bool) {
        if !decelerate { settle() }
    }

    func scrollViewDidEndDecelerating(_ scrollView: UIScrollView) {
        settle()
    }

    func scrollViewDidEndScrollingAnimation(_ scrollView: UIScrollView) {
        if !dragging { fullRate.running = false }
    }

    func scrollViewDidScroll(_ scrollView: UIScrollView) {
        if updating { scheduleReport() } else { report() }
    }

    private func settle() {
        dragging = false
        fullRate.running = false
        props?.onScrolling(false)
    }

    /// `report()` once the current update and layout have ended, as the collection is laid out or its props change:
    /// the stores it reaches change SwiftUI's state.
    private func scheduleReport() {
        guard !reportScheduled else { return }
        reportScheduled = true
        DispatchQueue.main.async { [weak self] in
            guard let self else { return }
            reportScheduled = false
            report()
        }
    }

    /// Tells the grid's owner what shows: the visible span as it changes, and whether the items are scrolled up under
    /// the top.
    private func report() {
        guard let view, let props else { return }
        let under = view.contentOffset.y + view.adjustedContentInset.top > 0.5
        if under != scrolledUnderTop, let tell = props.onScrolledUnderTop {
            scrolledUnderTop = under
            tell(under)
        }
        let paths = view.indexPathsForVisibleItems
        guard let first = paths.map(\.item).min() else { return }
        if visible?.first != first || visible?.count != paths.count {
            visible = (first, paths.count)
            props.onVisible(first, paths.count)
        }
    }

    /// Asks for the page of the unloaded slot at `index`, once the cells being made now are made.
    private func ask(missing index: Int) {
        let first = missing.isEmpty
        missing.insert(index)
        guard first else { return }
        DispatchQueue.main.async { [weak self] in
            guard let self, let props else { return }
            let asked = missing
            missing = []
            asked.sorted().forEach(props.onMissing)
        }
    }

    // MARK: Prefetching

    /// The cells UIKit expects next: their pages asked for, and the page `pageAhead` items past them, so a fast fling
    /// meets loaded items rather than blank cards; their artwork fetched at the cards' size (grid), the artwork the
    /// cells load first (`primaryArtwork`).
    func collectionView(_ collectionView: UICollectionView, prefetchItemsAt indexPaths: [IndexPath]) {
        guard let props else { return }
        var artworks: [Artwork] = []
        for path in indexPaths where path.item < props.total {
            if let card = props.card(path.item) {
                if let artwork = card.primaryArtwork { artworks.append(artwork) }
            } else {
                ask(missing: path.item)
            }
        }
        if let last = indexPaths.map(\.item).max(), last + Self.pageAhead < props.total, props.card(last + Self.pageAhead) == nil {
            ask(missing: last + Self.pageAhead)
        }
        guard !props.list, !artworks.isEmpty else { return }
        ArtworkPrefetch.start(
            artworks, size: CGSize(width: props.cells.cell, height: props.cells.cell / CGFloat(props.shape.aspect)),
            displayScale: collectionView.traitCollection.displayScale, tv: props.tv, visualEffects: props.visualEffects
        )
    }

    /// The cells UIKit no longer expects (the fling turned back): their artwork's fetches that haven't finished are
    /// dropped.
    func collectionView(_ collectionView: UICollectionView, cancelPrefetchingForItemsAt indexPaths: [IndexPath]) {
        guard let props, !props.list else { return }
        var artworks: [Artwork] = []
        for path in indexPaths where path.item < props.total {
            if let artwork = props.card(path.item)?.primaryArtwork { artworks.append(artwork) }
        }
        guard !artworks.isEmpty else { return }
        ArtworkPrefetch.stop(
            artworks, size: CGSize(width: props.cells.cell, height: props.cells.cell / CGFloat(props.shape.aspect)),
            displayScale: collectionView.traitCollection.displayScale, tv: props.tv, visualEffects: props.visualEffects
        )
    }

    // MARK: Taps

    /// A `PosterCell` is pressed through the collection's own touches, which give way to a long press's menu and a
    /// drag's scroll: highlighted while its artwork is held, opened by a tap there, never selected. The hosted cards
    /// take their touches themselves.
    func collectionView(_ collectionView: UICollectionView, shouldHighlightItemAt indexPath: IndexPath) -> Bool {
        collectionView.cellForItem(at: indexPath) is PosterCell
    }

    func collectionView(_ collectionView: UICollectionView, shouldSelectItemAt indexPath: IndexPath) -> Bool {
        if let cell = collectionView.cellForItem(at: indexPath) as? PosterCell, cell.touchedArtwork { cell.onOpen?() }
        return false
    }

    // MARK: Menus

    /// A card's shared item menu, read as the long press (or a secondary click) on its artwork opens it, from what is
    /// at hand (`MediaMenu.peek`, as `SystemItemMenu` reads its own), titled with what it acts on. The list's rows keep
    /// their own menus.
    func collectionView(
        _ collectionView: UICollectionView, contextMenuConfigurationForItemsAt indexPaths: [IndexPath], point: CGPoint
    ) -> UIContextMenuConfiguration? {
        guard let props, !props.list, indexPaths.count == 1, let path = indexPaths.first,
              let artwork = artworkFrame(at: path), artwork.contains(point), let card = props.card(path.item) else { return nil }
        if let menu = props.menu {
            guard !menu(card).isEmpty else { return nil }
            menuCard = card
            return UIContextMenuConfiguration(identifier: path as NSIndexPath, previewProvider: nil) { [weak self] _ in
                self?.ownMenu()
            }
        }
        guard let model = environment?.mediaMenu else { return nil }
        let open = { props.onMenu(card) }
        guard let peeked = model.menu.peek(request: open) else { return nil }
        let entries = model.entries(of: peeked, request: open).map { entry in
            // What the menu offers once the pick ends should know (the watchlist's membership).
            entry.wrapped { action in
                model.menu.warm(request: open)
                action()
            }
        }
        guard !entries.isEmpty else { return nil }
        let title = peeked.title
        return UIContextMenuConfiguration(identifier: path as NSIndexPath, previewProvider: nil) { _ in
            // The title as a disabled row, as the system menus of `SystemItemMenu` have it.
            let row = UIAction(title: title, attributes: .disabled) { _ in }
            row.accessibilityIdentifier = "menu.title"
            return UIMenu(children: [row] + entries.menuElements(probe: "menu"))
        }
    }

    /// `menuCard`'s own menu, made again in place when what its entries read changes while it is open.
    private func ownMenu() -> UIMenu {
        guard let card = menuCard, let menu = props?.menu else { return UIMenu() }
        let id = card.id
        return withObservationTracking {
            UIMenu(children: menu(card).menuElements(probe: "card.\(id).menu"))
        } onChange: { [weak self] in
            // Called as they are about to change: read once they have.
            Task { @MainActor [weak self] in self?.updateOwnMenu(id) }
        }
    }

    private func updateOwnMenu(_ id: String) {
        guard menuCard?.id == id else { return }
        view?.contextMenuInteraction?.updateVisibleMenu { [weak self] shown in self?.ownMenu() ?? shown }
    }

    func collectionView(
        _ collectionView: UICollectionView, contextMenuConfiguration configuration: UIContextMenuConfiguration,
        highlightPreviewForItemAt indexPath: IndexPath
    ) -> UITargetedPreview? {
        artworkPreview(at: indexPath)
    }

    func collectionView(
        _ collectionView: UICollectionView, contextMenuConfiguration configuration: UIContextMenuConfiguration,
        dismissalPreviewForItemAt indexPath: IndexPath
    ) -> UITargetedPreview? {
        artworkPreview(at: indexPath)
    }

    /// The card's artwork, in the collection's space.
    private func artworkFrame(at path: IndexPath) -> CGRect? {
        guard let props, let frame = view?.layoutAttributesForItem(at: path)?.frame else { return nil }
        return CGRect(origin: frame.origin, size: CGSize(width: props.cells.cell, height: props.cells.cell / CGFloat(props.shape.aspect)))
    }

    /// The card's artwork lifted as its menu opens, in its outline, as a SwiftUI context menu lifts the card's button:
    /// a snapshot of it, so the card's caption stays in place under the menu.
    private func artworkPreview(at path: IndexPath) -> UITargetedPreview? {
        guard let props, let cell = view?.cellForItem(at: path), let card = props.card(path.item) else { return nil }
        let rect = CGRect(origin: .zero, size: CGSize(width: props.cells.cell, height: props.cells.cell / CGFloat(props.shape.aspect)))
        guard let snapshot = cell.resizableSnapshotView(from: rect, afterScreenUpdates: false, withCapInsets: .zero) else { return nil }
        let parameters = UIPreviewParameters()
        parameters.visiblePath = card.placeholder.circular
            ? UIBezierPath(ovalIn: rect)
            : UIBezierPath(roundedRect: rect, cornerRadius: Radius.medium)
        parameters.backgroundColor = .clear
        return UITargetedPreview(view: snapshot, parameters: parameters, target: UIPreviewTarget(container: cell, center: CGPoint(x: rect.midX, y: rect.midY)))
    }

    // MARK: Focus

    /// While a grid card has focus, a controller's X opens its menu (`GamepadInput.cellMenu`): the cards publish no
    /// opener of their own, which made every card a focus target of SwiftUI's as the grid scrolled.
    func collectionView(
        _ collectionView: UICollectionView, didUpdateFocusIn context: UICollectionViewFocusUpdateContext,
        with coordinator: UIFocusAnimationCoordinator
    ) {
        // A `PosterCell`'s artwork takes focus itself (no index path here): the cell tells which (`focusMenu`).
        if context.nextFocusedIndexPath == nil, let next = context.nextFocusedView, next.superview?.superview is PosterCell { return }
        focusMenu(at: props?.list == false ? context.nextFocusedIndexPath?.item : nil)
    }

    /// The card at `index` has focus (a hosted card's button, a `PosterCell`'s artwork); nil: none has.
    private func focusMenu(at index: Int?) {
        if let index {
            cellMenu.open = { [weak self] in
                guard let props = self?.props, index < props.total, let card = props.card(index) else { return }
                props.onMenu(card)
            }
            GamepadInput.shared.cellMenu = cellMenu
        } else if GamepadInput.shared.cellMenu === cellMenu {
            GamepadInput.shared.cellMenu = nil
        }
    }
}

/// A page of cards on iPhone and iPad (a hub's or an Explore shelf's View all): every card, in as many columns of the
/// card width as fit between the screen's sides (or the library's list rows in its list view mode), on a
/// `CardCollection`, under the page's own content (`header`: its title row) and over its `footer` (its next page's
/// spinner), which scroll with them. `menu`, where given, is each card's own menu instead of the shared item menu.
struct CardPage: View {
    let app: AppModel
    let cards: [MediaCardUi]
    /// The state the cards come from: an update from the same state applies none.
    let cardsToken: AnyObject
    let shape: CardShape_
    let identifier: String
    let header: AnyView
    var footer: AnyView?
    let onOpen: (MediaCardUi) -> Void
    let onMenu: (MediaCardUi) -> Void
    var menu: ((MediaCardUi) -> [ItemMenuEntry])?

    @Environment(\.dimens) private var dimens
    @Environment(\.screenSides) private var sides
    @State private var collection = CardCollectionModel()
    /// A grid card's height at the grid's width, measured on a blank card, which keeps the same room.
    @State private var cardHeight: CGFloat = 0

    var body: some View {
        let appearance = app.appearance.state
        let list = appearance.viewMode == .list
        let cards = cards
        GeometryReader { proxy in
            let layout = dimens.grid(width: proxy.size.width - sides.horizontal, shape: shape, appearance: appearance)
            ZStack(alignment: .topLeading) {
                if !list {
                    BlankCard(shape: shape, width: layout.cell)
                        .gridCards(layout)
                        .fixedSize()
                        .hidden()
                        .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { cardHeight = $0 }
                }
                if list || cardHeight > 0 {
                    CardCollection(
                        model: collection, total: cards.count, card: { cards.indices.contains($0) ? cards[$0] : nil }, cardsToken: cardsToken,
                        sameCards: { [cardsToken] in $0 === cardsToken },
                        forEachCard: { each in for (index, card) in cards.enumerated() { each(index, card) } },
                        shape: shape, list: list, density: appearance.libraryDensity, cells: layout, cardHeight: cardHeight,
                        margins: EdgeInsets(top: dimens.focusRoom + 4, leading: sides.leading, bottom: dimens.focusRoom + 4, trailing: sides.trailing),
                        safeArea: proxy.safeAreaInsets, active: true, tv: appearance.tv, visualEffects: appearance.visualEffects,
                        onVisible: { _, _ in }, onScrolling: { _ in }, onMove: {}, onScrolledUnderTop: nil, onMissing: { _ in },
                        onOpen: onOpen, onMenu: onMenu, identifier: identifier, header: header, footer: footer, menu: menu
                    )
                    // Up and down under the bars, as a scroll view reaches, its items starting below them.
                    .ignoresSafeArea(.container, edges: .vertical)
                }
            }
        }
        .onDisappear { collection.stop() }
    }
}

/// What the collection's layout depends on: a change lays it out again and makes its cells anew.
private struct LayoutKey: Equatable {
    let cells: GridCells
    let cardHeight: CGFloat
    let list: Bool
    let density: Int32
    let shape: CardShape_
    let margins: EdgeInsets
    let header: Bool
    let footer: Bool

    init(_ props: CardCollection) {
        cells = props.cells
        cardHeight = props.cardHeight
        list = props.list
        density = props.density
        shape = props.shape
        margins = props.margins
        header = props.header != nil
        footer = props.footer != nil
    }
}

/// The environment the cards read, taken from where the collection sits into its cells, whose hosted views start from
/// UIKit's: the window's traits alone.
struct CardEnvironment: ViewModifier {
    private let dimens: Dimens
    private let formFactor: FormFactor
    private let openRoute: ((any Route) -> Void)?
    let mediaMenu: MediaMenuModel?
    private let visualEffects: VisualEffects
    private let reducedEffects: Bool
    private let locale: Locale
    private let layoutDirection: LayoutDirection
    private let colorScheme: ColorScheme
    /// Not passed on (the cells' traits carry it): it tells looks apart, as the palette resolves with it.
    private let colorSchemeContrast: ColorSchemeContrast
    private let dynamicTypeSize: DynamicTypeSize

    init(_ values: EnvironmentValues) {
        dimens = values.dimens
        formFactor = values.formFactor
        openRoute = values.openRoute
        mediaMenu = values.mediaMenu
        visualEffects = values.visualEffects
        reducedEffects = values.reducedEffects
        locale = values.locale
        layoutDirection = values.layoutDirection
        colorScheme = values.colorScheme
        colorSchemeContrast = values.colorSchemeContrast
        dynamicTypeSize = values.dynamicTypeSize
    }

    /// What tells two environments apart for the cards' look.
    var key: [AnyHashable] {
        [formFactor, dimens.posterWidth, mediaMenu.map(ObjectIdentifier.init), visualEffects, reducedEffects, locale, layoutDirection, colorScheme,
         colorSchemeContrast, dynamicTypeSize]
    }

    func body(content: Content) -> some View {
        content
            .environment(\.dimens, dimens)
            .environment(\.formFactor, formFactor)
            .environment(\.openRoute, openRoute)
            .environment(\.mediaMenu, mediaMenu)
            .environment(\.visualEffects, visualEffects)
            .environment(\.reducedEffects, reducedEffects)
            .environment(\.locale, locale)
            .environment(\.layoutDirection, layoutDirection)
            .environment(\.colorScheme, colorScheme)
            .environment(\.dynamicTypeSize, dynamicTypeSize)
            .tint(Palette.primary)
    }
}

/// A cell's content: the item's card (its row in the list), or a blank card while it loads; a grid cell `height` tall,
/// the card at its top.
private struct CardCell: View {
    let card: MediaCardUi?
    let shape: CardShape_
    let cells: GridCells
    let height: CGFloat?
    let density: Int32
    let onOpen: (MediaCardUi) -> Void
    let onMenu: (MediaCardUi) -> Void

    var body: some View {
        if let height {
            Group {
                if let card {
                    PosterCard(card: card, shape: shape, width: cells.cell, onOpen: { onOpen(card) }, onMenu: { onMenu(card) }, systemMenu: false)
                } else {
                    BlankCard(shape: shape, width: cells.cell).frame(height: height, alignment: .top)
                }
            }
            .frame(width: cells.cell, height: height, alignment: .top)
            .gridCards(cells)
        } else if let card {
            MediaListRow(card: card, shape: shape, density: density, onOpen: { onOpen(card) }, onMenu: { onMenu(card) })
        } else {
            BlankCard(shape: shape)
        }
    }
}

/// The collection view, telling `laidOut` when a layout changed its size or its content's: what shows may have changed
/// without a scroll.
private final class CardCollectionView: UICollectionView {
    var laidOut: (() -> Void)?
    private var sizes: (bounds: CGSize, content: CGSize)?
    private let axis = DragAxis()

    override init(frame: CGRect, collectionViewLayout layout: UICollectionViewLayout) {
        super.init(frame: frame, collectionViewLayout: layout)
        // A drag gone clearly across ends the grid's scroll before it starts, which hands it to the pager.
        axis.onAcross = { [weak self] in
            guard let pan = self?.panGestureRecognizer else { return }
            pan.isEnabled = false
            pan.isEnabled = true
        }
        addGestureRecognizer(axis)
    }

    required init?(coder: NSCoder) { fatalError("init(coder:) is not used") }

    /// None: the bars' room is the content inset (the props' safe area). A cell under the bars would take their safe
    /// area into its hosted card, which then sits below them, over the next row, and makes a list row that much taller.
    override var safeAreaInsets: UIEdgeInsets { .zero }

    /// The grid's scroll takes every drag but one that starts clearly across (`DragAxis.across`), even one more across
    /// than up or down, which UIKit leaves to a scroll view around the grid.
    override func gestureRecognizerShouldBegin(_ recognizer: UIGestureRecognizer) -> Bool {
        if super.gestureRecognizerShouldBegin(recognizer) { return true }
        guard recognizer === panGestureRecognizer, isScrollEnabled else { return false }
        var move = panGestureRecognizer.translation(in: self)
        if move == .zero { move = panGestureRecognizer.velocity(in: self) }
        return !DragAxis.across(move)
    }

    /// The scroll view around the grid, the library's tab pager (`LibrariesScreen`), takes a drag on the grid only once
    /// the grid's scroll has passed on it, as it does on a drag gone clearly across (`DragAxis`): its pan and its paging
    /// swipe wait for that. Without, the pager took a thumb's scroll that set off aslant: it slid along and the grid
    /// stayed put.
    override func didMoveToWindow() {
        super.didMoveToWindow()
        guard window != nil else { return }
        var view = superview
        while let next = view, !(next is UIScrollView) { view = next.superview }
        for recognizer in view?.gestureRecognizers ?? [] where recognizer is UIPanGestureRecognizer || recognizer is UISwipeGestureRecognizer {
            recognizer.require(toFail: panGestureRecognizer)
        }
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        if sizes?.bounds != bounds.size || sizes?.content != contentSize {
            sizes = (bounds.size, contentSize)
            laidOut?()
        }
    }
}

/// Watches which way a drag on the grid sets off, without taking part: once the touch has gone `distance` clearly across
/// (`across`) it calls `onAcross`. It never recognizes, takes no touch from anything and stops no other gesture.
private final class DragAxis: UIGestureRecognizer, UIGestureRecognizerDelegate {
    /// UIKit's own distance before a scroll view's pan sets off.
    private static let distance: CGFloat = 10
    var onAcross: (() -> Void)?
    private var start: CGPoint?

    init() {
        super.init(target: nil, action: nil)
        delegate = self
        cancelsTouchesInView = false
        delaysTouchesEnded = false
    }

    /// Within about 27° of level: twice as far across as up or down.
    static func across(_ move: CGPoint) -> Bool {
        abs(move.x) > 2 * abs(move.y)
    }

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) {
        if start == nil { start = touches.first?.location(in: nil) }
    }

    override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent) {
        guard state == .possible, let start, let point = touches.first?.location(in: nil) else { return }
        let move = CGPoint(x: point.x - start.x, y: point.y - start.y)
        guard hypot(move.x, move.y) >= Self.distance else { return }
        state = .failed
        if Self.across(move) { onAcross?() }
    }

    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent) {
        if state == .possible { state = .failed }
    }

    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent) {
        if state == .possible { state = .failed }
    }

    override func reset() {
        start = nil
    }

    override func canPrevent(_ preventedGestureRecognizer: UIGestureRecognizer) -> Bool { false }

    override func canBePrevented(by preventingGestureRecognizer: UIGestureRecognizer) -> Bool { false }

    func gestureRecognizer(_ recognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool {
        true
    }
}

/// A display link that only asks for 120 Hz while it runs. On a ProMotion screen UIKit lets a scroll view's slower
/// phases (the end of a deceleration, the bounce at an edge, the moment a drag catches a moving grid) drop to 60–80
/// Hz, which a grid of artwork shows as stutter; a request for the full rate keeps them at 120 Hz.
@MainActor
private final class FullRateLink: NSObject {
    private var link: CADisplayLink?

    var running = false {
        didSet {
            guard running != oldValue else { return }
            if running {
                let link = CADisplayLink(target: self, selector: #selector(tick))
                link.preferredFrameRateRange = CAFrameRateRange(minimum: 120, maximum: 120, preferred: 120)
                link.add(to: .main, forMode: .common)
                self.link = link
            } else {
                link?.invalidate()
                link = nil
            }
        }
    }

    @objc private func tick() {}
}
#endif
