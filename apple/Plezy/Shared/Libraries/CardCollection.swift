#if !os(macOS)
import Nuke
import PlezyKit
import SwiftUI
import UIKit

/// A library's grid or list on iPhone and iPad, and Browse's grid on Apple TV (`LibraryPagedGrid`): a collection view
/// whose cells show the cards, the grid's as UIKit cells (`PosterCell`), the list's rows and the blank cards until an
/// item loads as hosted SwiftUI (`MediaListRow`, `BlankCard`, and `PosterCard` for the cards `PosterCell` doesn't draw),
/// reused as the grid scrolls, so a scroll builds no new card views, and UIKit prepares the next cells ahead of the frame
/// that shows them. The cells are keyed by their items' ids (an unloaded slot by its index, a second copy of an item by its
/// index): a refetch that moves an item moves its cell, and one that changes an item redraws its cell.
///
/// Grid: `cells`' columns at the leading margin, the rows `cells.spacing` × 1.5 apart and `cardHeight` tall; list: the
/// rows as tall as each needs. `margins` around the items, `safeArea` above and below them: the collection reaches up
/// and down under the bars, as a scroll view does, its items starting below them. `header` and `footer`, where given,
/// the page's own content above and below the items (a View all's title row, its next page's spinner), across the
/// collection's width and as tall as each needs, scrolling with them.
///
/// Apple TV: the cells of loaded items take UIKit's focus, which the model reads and moves by item (`focused`): the card
/// focused last takes it back as focus comes into the grid again, and focus stays on its item as a refetch moves it.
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
    /// The collection's accessibility identifier; nil where the grid's view has it.
    let identifier: String?
    var header: AnyView?
    var footer: AnyView?
    /// Each card's own menu (an Explore card's), shown by a long press on its artwork instead of the shared item menu;
    /// a controller's X still calls `onMenu`.
    var menu: ((MediaCardUi) -> [ItemMenuEntry])?
    /// iPhone and iPad: what pulling the collection down loads again; its spinner goes at once, the page showing how the
    /// load stands.
    var onRefresh: (() -> Void)?
    /// Apple TV: asks for focus on an item's card: the one in the place of the item that had focus, or whose menu has it,
    /// now gone (deleted), or the grid's first, loaded late (`CardCollectionModel.backToTop`).
    var onFocus: ((String) -> Void)?

    #if os(tvOS)
    /// The room a card's text takes under its artwork.
    var textRoom: CGFloat { cardHeight - cells.cell / CGFloat(shape.aspect) }
    #endif

    func makeCoordinator() -> CardCollectionModel { model }

    func makeUIView(context: Context) -> UICollectionView { context.coordinator.makeView() }

    func updateUIView(_ view: UICollectionView, context: Context) {
        context.coordinator.update(self, environment: context.environment)
    }

    static func dismantleUIView(_ view: UICollectionView, coordinator: CardCollectionModel) {
        coordinator.dismantle(view)
    }
}

/// A cell's identity: its item's id, with its index too for a further copy of an item an earlier cell shows (pages that
/// overlap), or its slot while no item is loaded there.
enum CardCellID: Hashable {
    case item(String)
    case copy(String, at: Int)
    case slot(Int)

    /// The item's id.
    var item: String? {
        switch self {
        case .item(let id), .copy(let id, _): id
        case .slot: nil
        }
    }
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
    /// The cells' ids as last applied, and the card each loaded cell shows.
    private var ids: [CardCellID] = []
    private var cards: [CardCellID: MediaCardUi] = [:]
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
    /// The focused card's menu for a controller's X (`GamepadInput.cellMenus`, on Apple TV `GamepadInput.cellMenu`).
    private var cellMenu: ItemMenuOpener?
    /// The item `cellMenu` is for.
    private var menuItem: String?
    #if os(tvOS)
    /// The item whose card has focus.
    var focused: String? { focusedCell?.item }
    private var focusedCell: CardCellID?
    /// The cell that had focus last.
    private var lastFocused: CardCellID?
    /// The place last jumped to from the alphabet index, until focus moves between the cards.
    private var jumped: Int?
    /// Focus waits for a card to load: the grid's first (`backToTop`) or any that shows (`focusShown`), while the user's
    /// moves (`FocusRestore.userMoves`) are still these.
    private var awaited: (first: Bool, moves: Int)?
    /// The user moved focus out of the grid, not a menu or an alert that took it.
    private var movedOut = false
    /// The place of the card focus goes to as it is next given to the grid: asked for (`focus`), the row jumped to, or
    /// where a refetch put the card that had it. Without one, UIKit gives it to the card that had it last.
    private var focusTarget: Int? {
        didSet { view?.remembersLastFocusedIndexPath = focusTarget == nil }
    }
    #endif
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
        #if os(tvOS)
        view.moveFailed = { [weak self] in self?.focusShortRow() }
        // The focused card lifts past the grid's sides.
        view.clipsToBounds = false
        view.remembersLastFocusedIndexPath = true
        #endif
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
                cells: props.cells, shape: props.shape, environment: environment, values: values,
                displayScale: values.displayScale, tv: props.tv, visualEffects: props.visualEffects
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
        #if os(iOS)
        if #available(iOS 26, *) {
            // The library's header row, told when the items are scrolled under it, draws the scroll edge
            // (`drawnScrollEdge`), the system's own hidden.
            view.topEdgeEffect.isHidden = props.onScrolledUnderTop != nil
        }
        if props.onRefresh != nil, view.refreshControl == nil {
            view.refreshControl = UIRefreshControl(frame: .zero, primaryAction: UIAction { [weak self] action in
                (action.sender as? UIRefreshControl)?.endRefreshing()
                self?.props?.onRefresh?()
            })
        }
        #else
        // A tab out of sight takes no focus.
        view.isUserInteractionEnabled = props.active
        #endif

        #if os(tvOS)
        // Past the end by the text's room, for the focus engine's scroll to the last row (`scrollViewWillEndDragging`).
        let inset = UIEdgeInsets(top: props.safeArea.top, left: 0, bottom: props.safeArea.bottom + props.textRoom, right: 0)
        #else
        let inset = UIEdgeInsets(top: props.safeArea.top, left: 0, bottom: props.safeArea.bottom, right: 0)
        #endif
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
                view.contentOffset.y = min(max(frame.minY - anchor.below + top, top), end(of: view, props))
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
    /// else the cells whose card changed; nothing when the cards are those last applied.
    private func apply(_ props: CardCollection, to dataSource: UICollectionViewDiffableDataSource<Int, CardCellID>, reload: Bool) {
        if !reload, let last = cardsToken, props.sameCards(last) { return }
        cardsToken = props.cardsToken
        var ids = (0..<props.total).map(CardCellID.slot)
        var cards: [CardCellID: MediaCardUi] = [:]
        var shownAt: [String: Int] = [:]
        // The loaded cards come in no order.
        props.forEachCard { index, card in
            guard index < ids.count else { return }
            let item = CardCellID.item(card.id)
            if let other = shownAt[card.id] {
                let copy = CardCellID.copy(card.id, at: max(index, other))
                ids[max(index, other)] = copy
                if index > other {
                    cards[copy] = card
                    return
                }
                cards[copy] = cards[item]
            }
            shownAt[card.id] = index
            cards[item] = card
            ids[index] = item
        }
        var changed: [CardCellID] = []
        var remade: [CardCellID] = []
        if !reload {
            for (id, card) in cards {
                guard let shown = self.cards[id], shown !== card, !shown.isEqual(card) else { continue }
                // A card that moves between the UIKit and the hosted cell takes the other kind of cell.
                if drawsPlain(shown) == drawsPlain(card) { changed.append(id) } else { remade.append(id) }
            }
        }
        self.cards = cards
        guard reload || ids != self.ids || !changed.isEmpty || !remade.isEmpty else { return }
        #if os(tvOS)
        // UIKit remembers the focused card by its place and its cell: a refetch moves the item, a reload makes cells anew,
        // and a deleted item's place goes to the card after it.
        if let last = lastFocused, !ids.isEmpty {
            let old = self.ids.firstIndex(of: last)
            let kept = ids.firstIndex(of: last) ?? last.item.flatMap { ids.firstIndex(of: .item($0)) }
            let place = kept ?? old.map { min($0, ids.count - 1) }
            if let place, reload || place != old || ids[place] != last { focusTarget = place }
            if let place, kept == nil, !movedOut, let next = ids[place].item { props.onFocus?(next) }
        }
        #endif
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
        #if os(tvOS)
        if let awaited {
            if awaited.moves != FocusRestore.userMoves {
                self.awaited = nil
            } else if let next = (awaited.first ? 0 : shownPlace).flatMap({ ids[$0].item }) {
                self.awaited = nil
                props.onFocus?(next)
            }
        }
        #endif
    }

    /// The grid's cards are UIKit cells (`PosterCell`): on Apple TV all of them, on iPhone and iPad but those it doesn't
    /// draw there: a blurred still, a caption with its own link. The list's rows and the blank cards stay hosted.
    private func drawsPlain(_ card: MediaCardUi?) -> Bool {
        guard let props, let card, !props.list else { return false }
        #if os(tvOS)
        return true
        #else
        return !card.blurred && card.captionLink == nil
        #endif
    }

    private func configure(_ cell: PosterCell, at index: Int) {
        guard let props, let style, let card = props.card(index) else { return }
        cell.show(card, style: style)
        cell.onOpen = { [onOpen = props.onOpen] in onOpen(card) }
        #if os(iOS)
        cell.onFocus = { [weak self] focused in if focused { self?.focusMenu(on: card.id) } }
        #endif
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
        #if os(tvOS)
        // Focus comes back to what shows, not to the card it left before the jump.
        if focused == nil { focusTarget = index }
        // A letter picked: focus is on the index, whatever it waited for, and comes back to the letter's row.
        if animated {
            awaited = nil
            jumped = index
        }
        #endif
        view.layoutIfNeeded()
        let path = IndexPath(item: index, section: 0)
        if props.list {
            view.scrollToItem(at: path, at: .top, animated: animated)
        } else if let frame = view.layoutAttributesForItem(at: path)?.frame {
            let top = -view.adjustedContentInset.top
            move(view, to: min(max(frame.minY + top, top), end(of: view, props)), animated: animated)
        }
    }

    /// How far the grid scrolls: its last row above the bottom safe area.
    private func end(of view: UICollectionView, _ props: CardCollection) -> CGFloat {
        max(-view.adjustedContentInset.top, view.contentSize.height + props.safeArea.bottom - view.bounds.height)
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
        focusMenu(on: nil)
    }

    /// `view` is gone: lets go of what holds the grid's stores and, through its closures, this model.
    func dismantle(_ view: UICollectionView) {
        guard self.view === view else { return }
        // A scroll that ends with the view reports its end too: live refreshes wait for it.
        if dragging { settle() }
        stop()
        // The view, on its way out, still asks where its focus goes, and has no items by then.
        view.delegate = nil
        self.view = nil
        dataSource = nil
        props = nil
        environment = nil
        style = nil
        cardsToken = nil
        ids = []
        cards = [:]
        missing = []
        #if os(tvOS)
        focusedCell = nil
        awaited = nil
        #endif
    }

    func scrollViewWillBeginDragging(_ scrollView: UIScrollView) {
        dragging = true
        fullRate.running = true
        props?.onScrolling(true)
        props?.onMove()
    }

    #if os(tvOS)
    /// The focus engine's scroll to the card that has just taken focus, as a SwiftUI scroll view rests: down, only as far
    /// as the card's artwork needs, not its text; and all the way to the grid's end or top, short of its last row, where
    /// the artwork still shows whole there.
    func scrollViewWillEndDragging(_ scrollView: UIScrollView, withVelocity velocity: CGPoint, targetContentOffset: UnsafeMutablePointer<CGPoint>) {
        guard let view, let props, let index = focusedCell.flatMap(ids.firstIndex(of:)),
              let card = view.layoutAttributesForItem(at: IndexPath(item: index, section: 0))?.frame else { return }
        let now = view.contentOffset.y
        let top = -view.adjustedContentInset.top
        let end = end(of: view, props)
        var y = targetContentOffset.pointee.y
        if y > now {
            y = min(max(y - props.textRoom, now), end)
            let last = index / props.cells.columns == (props.total - 1) / props.cells.columns
            if y > now, !last, card.minY >= end - top { y = end }
        } else if y < now, card.maxY - props.textRoom <= top + view.bounds.height - props.safeArea.bottom {
            y = top
        }
        targetContentOffset.pointee.y = y
    }
    #endif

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
        for path in indexPaths where path.item < props.total && props.card(path.item) == nil { ask(missing: path.item) }
        if let last = indexPaths.map(\.item).max(), last + Self.pageAhead < props.total, props.card(last + Self.pageAhead) == nil {
            ask(missing: last + Self.pageAhead)
        }
        ArtworkPrefetch.start(artworkRequests(at: indexPaths))
    }

    /// The cells UIKit no longer expects (the fling turned back): their artwork's fetches that haven't finished are
    /// dropped.
    func collectionView(_ collectionView: UICollectionView, cancelPrefetchingForItemsAt indexPaths: [IndexPath]) {
        ArtworkPrefetch.stop(artworkRequests(at: indexPaths))
    }

    /// The loaded grid cards' artwork at `paths`, as their cells ask for it; none for the list's rows.
    private func artworkRequests(at paths: [IndexPath]) -> [ImageRequest] {
        guard let props, let style else { return [] }
        return paths.compactMap { path in
            guard path.item < props.total, let card = props.card(path.item), let artwork = card.primaryArtwork else { return nil }
            return style.request(artwork, for: card)
        }
    }

    // MARK: Taps

    /// A `PosterCell` is pressed through the collection's own touches, which give way to a long press's menu and a
    /// drag's scroll: highlighted while its artwork is held, opened by a tap there (Apple TV: by Select while it has
    /// focus), never selected. The hosted cards take their touches themselves.
    func collectionView(_ collectionView: UICollectionView, shouldHighlightItemAt indexPath: IndexPath) -> Bool {
        collectionView.cellForItem(at: indexPath) is PosterCell
    }

    func collectionView(_ collectionView: UICollectionView, shouldSelectItemAt indexPath: IndexPath) -> Bool {
        guard let cell = collectionView.cellForItem(at: indexPath) as? PosterCell else { return false }
        #if os(iOS)
        guard cell.touchedArtwork else { return false }
        #endif
        cell.onOpen?()
        return false
    }

    // MARK: Menus

    /// A card's shared item menu, read as the long press (or a secondary click) on its artwork opens it, from what is
    /// at hand (`MediaMenu.peek`, as `SystemItemMenu` reads its own), titled with what it acts on. The list's rows keep
    /// their own menus.
    func collectionView(
        _ collectionView: UICollectionView, contextMenuConfigurationForItemsAt indexPaths: [IndexPath], point: CGPoint
    ) -> UIContextMenuConfiguration? {
        guard let props, !props.list, indexPaths.count == 1, let path = indexPaths.first, let card = props.card(path.item) else { return nil }
        #if os(iOS)
        guard let artwork = artworkFrame(at: path), artwork.contains(point) else { return nil }
        #endif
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
        #if os(tvOS)
        return UIContextMenuConfiguration(identifier: path as NSIndexPath, previewProvider: nil) { _ in
            UIMenu(children: entries.menuElements(probe: "menu"))
        }
        #else
        let title = peeked.title
        return UIContextMenuConfiguration(identifier: path as NSIndexPath, previewProvider: nil) { _ in
            // The title as a disabled row, as the system menus of `SystemItemMenu` have it.
            let row = UIAction(title: title, attributes: .disabled) { _ in }
            row.accessibilityIdentifier = "menu.title"
            return UIMenu(children: [row] + entries.menuElements(probe: "menu"))
        }
        #endif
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

    #if os(tvOS)
    /// The card's artwork alone lifted as its menu opens, in the corners the system's card gives it (from tvOS 26 rounder
    /// than the artwork's own): its caption dims with the page.
    private func artworkPreview(at path: IndexPath) -> UITargetedPreview? {
        guard let lockup = (view?.cellForItem(at: path) as? PosterCell)?.lockup else { return nil }
        let size = lockup.contentSize
        let artwork = lockup.bounds.insetBy(dx: (lockup.bounds.width - size.width) / 2, dy: (lockup.bounds.height - size.height) / 2)
        let radius: CGFloat = if #available(tvOS 26, *) { 20 } else { Radius.medium }
        let parameters = UIPreviewParameters()
        parameters.visiblePath = UIBezierPath(roundedRect: artwork, cornerRadius: radius)
        parameters.backgroundColor = .clear
        return UITargetedPreview(view: lockup, parameters: parameters)
    }
    #else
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
    #endif

    // MARK: Focus

    #if os(tvOS)
    /// Focus onto `id`'s card: moved there from another card, or as focus next comes into the grid. False where the grid
    /// doesn't hold the item.
    func focus(_ id: String) -> Bool {
        index(of: id).map(focus(at:)) ?? false
    }

    private func focus(at index: Int) -> Bool {
        guard let view, ids.indices.contains(index), ids[index].item != nil else { return false }
        focusTarget = index
        if focusedCell != nil { UIFocusSystem.focusSystem(for: view)?.requestFocusUpdate(to: view) }
        return true
    }

    /// Focus onto a card that shows (`shownPlace`), as soon as one has loaded, unless the user moves focus first. False
    /// where none has yet.
    func focusShown() -> Bool {
        if let place = shownPlace { return focus(at: place) }
        awaited = (false, FocusRestore.userMoves)
        return false
    }

    /// The place of a loaded card that shows: the one jumped to, else the first in full view, else the first.
    private var shownPlace: Int? {
        guard let view else { return nil }
        let shown = view.indexPathsForVisibleItems.sorted().filter { ids.indices.contains($0.item) && ids[$0.item].item != nil }
        let top = view.contentOffset.y + view.adjustedContentInset.top
        let place = shown.first { $0.item == jumped }
            ?? shown.first { (view.layoutAttributesForItem(at: $0)?.frame.minY ?? top) >= top } ?? shown.first
        return place?.item
    }

    /// Back to the grid's top. Focus on a card goes to the first one, once it has loaded where its page isn't (dropped as
    /// the grid scrolled away from it), unless the user moves focus first; focus elsewhere stays, and next comes in there.
    func backToTop() {
        if focusedCell != nil, focus(at: 0) { return }
        lastFocused = nil
        focusTarget = 0
        scrollToTop()
        guard props?.card(0) == nil else { return }
        ask(missing: 0)
        if focusedCell != nil { awaited = (true, FocusRestore.userMoves) }
    }

    /// Where the grid holds `id`'s card: of its copies, the one that had focus last, else the first.
    func index(of id: String) -> Int? {
        lastFocused.flatMap { $0.item == id ? ids.firstIndex(of: $0) : nil } ?? ids.firstIndex(of: .item(id))
    }

    /// Down from a card with none under it, above a short last row, lands on the last card: the focus engine finds
    /// nothing straight below.
    private func focusShortRow() {
        guard let props, let index = focusedCell.flatMap(ids.firstIndex(of:)),
              let last = shortRowTarget(from: index, columns: props.cells.columns, total: props.total) else { return }
        _ = focus(at: last)
    }

    /// The cards take focus once loaded.
    func collectionView(_ collectionView: UICollectionView, canFocusItemAt indexPath: IndexPath) -> Bool {
        props?.card(indexPath.item) != nil
    }

    func indexPathForPreferredFocusedView(in collectionView: UICollectionView) -> IndexPath? {
        focusTarget.flatMap { ids.indices.contains($0) ? IndexPath(item: $0, section: 0) : nil }
    }

    /// Keeps which item has focus, whose menu a controller's X opens (`focusMenu`); its menu's entries are warmed
    /// (`MediaMenu.warm`), as `SystemItemMenu`'s are.
    func collectionView(
        _ collectionView: UICollectionView, didUpdateFocusIn context: UICollectionViewFocusUpdateContext,
        with coordinator: UIFocusAnimationCoordinator
    ) {
        guard let props else { return }
        // A path from before the grid shrank can lie past its end.
        focusedCell = context.nextFocusedIndexPath.flatMap { ids.indices.contains($0.item) && ids[$0.item].item != nil ? ids[$0.item] : nil }
        let card = focusedCell.flatMap { cards[$0] }
        movedOut = card == nil && !context.focusHeading.isEmpty
        focusMenu(on: card == nil ? nil : focusedCell?.item)
        guard let card else { return }
        lastFocused = focusedCell
        focusTarget = nil
        if context.previouslyFocusedIndexPath != nil {
            jumped = nil
            props.onMove()
        }
        environment?.mediaMenu?.menu.warm(request: { props.onMenu(card) })
    }
    #else
    /// While a grid card has focus, a controller's X opens its menu (`GamepadInput.cellMenus`): the cards publish no
    /// opener of their own, which made every card a focus target of SwiftUI's as the grid scrolled.
    func collectionView(
        _ collectionView: UICollectionView, didUpdateFocusIn context: UICollectionViewFocusUpdateContext,
        with coordinator: UIFocusAnimationCoordinator
    ) {
        // A `PosterCell`'s artwork takes focus itself (no index path here): the cell tells which (`focusMenu`).
        if context.nextFocusedIndexPath == nil, let next = context.nextFocusedView, next.superview?.superview is PosterCell { return }
        // A path from before the grid shrank can lie past its end.
        let next = props?.list == false ? context.nextFocusedIndexPath?.item : nil
        focusMenu(on: next.flatMap { ids.indices.contains($0) ? ids[$0].item : nil })
    }
    #endif

    /// The card of the item `id` has focus (Apple TV: its cell; else a hosted card's button, a `PosterCell`'s artwork);
    /// nil: none has. The menu is the item's wherever its cell has moved by the press; an item that left the grid has
    /// none. Each item has an opener of its own, gone with its focus, so a held Select never opens the next one's
    /// (`HeldSelect`).
    private func focusMenu(on id: String?) {
        guard id != menuItem else { return }
        menuItem = id
        cellMenu = id.map { id in
            let opener = ItemMenuOpener()
            opener.open = { [weak self] in
                guard let self, let card = cards[.item(id)] else { return }
                props?.onMenu(card)
            }
            return opener
        }
        // Held weakly there: one let go of here is gone there too, and another grid's stays.
        #if os(iOS)
        if let cellMenu, let scene = view?.window?.windowScene { GamepadInput.shared.cellMenus.setObject(cellMenu, forKey: scene) }
        #else
        if let cellMenu { GamepadInput.shared.cellMenu = cellMenu }
        #endif
    }
}

#if os(iOS)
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
#endif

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
    #if os(iOS)
    private let axis = DragAxis()
    #else
    /// A press Down moved focus nowhere while a cell has it.
    var moveFailed: (() -> Void)?
    #endif

    override init(frame: CGRect, collectionViewLayout layout: UICollectionViewLayout) {
        super.init(frame: frame, collectionViewLayout: layout)
        #if os(iOS)
        // A drag gone clearly across ends the grid's scroll before it starts, which hands it to the pager.
        axis.onAcross = { [weak self] in
            guard let pan = self?.panGestureRecognizer else { return }
            pan.isEnabled = false
            pan.isEnabled = true
        }
        addGestureRecognizer(axis)
        #else
        NotificationCenter.default.addObserver(self, selector: #selector(focusStayed), name: UIFocusSystem.movementDidFailNotification, object: nil)
        #endif
    }

    #if os(tvOS)
    @objc private func focusStayed(_ notification: Notification) {
        let context = notification.userInfo?[UIFocusSystem.focusUpdateContextUserInfoKey] as? UIFocusUpdateContext
        guard let context, context.focusHeading == .down, let focused = context.previouslyFocusedView, focused.isDescendant(of: self) else { return }
        moveFailed?()
    }
    #endif

    required init?(coder: NSCoder) { fatalError("init(coder:) is not used") }

    /// None: the bars' room is the content inset (the props' safe area). A cell under the bars would take their safe
    /// area into its hosted card, which then sits below them, over the next row, and makes a list row that much taller.
    override var safeAreaInsets: UIEdgeInsets { .zero }

    #if os(iOS)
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
    #endif

    override func layoutSubviews() {
        super.layoutSubviews()
        if sizes?.bounds != bounds.size || sizes?.content != contentSize {
            sizes = (bounds.size, contentSize)
            laidOut?()
        }
    }
}

#if os(iOS)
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
#endif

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
