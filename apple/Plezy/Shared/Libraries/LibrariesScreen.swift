import SwiftUI
import PlezyKit

#if !os(tvOS)
/// The room a header row's layout reports for its first filter (`screenHeader`'s `leadRoom`), observed by the screen.
@MainActor @Observable
final class HeaderRoom {
    var width: CGFloat?
}
#endif

/// Libraries' views, the view menu's options (`LibraryViewMenu`): the selected library's tabs; `selected` is the one
/// shown, `onSelect` shows another.
struct LibraryViews {
    let labels: [String]
    let selected: Int
    let onSelect: (Int) -> Void
}

/// Libraries' view menu: a filter capsule naming the library's tab shown, listing them all (`libraries.view`, its
/// options `libraries.view.option.<i>`); where the header row gives way, its symbol alone (`HeaderRank.view`): one
/// symbol whatever the tab. Not drawn while there is only one tab.
struct LibraryViewMenu: View {
    let views: LibraryViews

    @Environment(\.compactFilters) private var compact
    @Environment(\.symbolRank) private var symbolRank

    var body: some View {
        if views.labels.count > 1 {
            let shown = min(views.selected, views.labels.count - 1)
            FilterMenu(
                chip: FilterChip(name: T.shared.libraries.title, text: views.labels[shown]),
                symbol: compact || symbolRank >= HeaderRank.view ? "rectangle.3.group" : nil,
                options: views.labels.enumerated().map { FilterOption(label: $0.element, selected: $0.offset == views.selected) },
                rank: HeaderRank.view,
                id: "libraries.view",
                onSelect: views.onSelect
            )
        }
    }
}

/// Libraries: the screen's header row (`screenHeader`; tvOS: `FilterRow`) of filters, the library (named, its libraries
/// each with its server's name where they come from several; on the Mac its name alone, the sidebar picking the
/// library), the view (the library's tabs: `LibraryViewMenu`) and on Browse its sort, filters and
/// grouping (on a phone one Sort & Filter menu of the three, `BrowseOptionsEntries`), on one line (`scrolls`), where
/// the other filters give way to their symbols before the library's name does:
/// first the Mac's Shuffle and ⋯ show their icons alone, then the sort its symbol, then the view, then Filters and the
/// type (`HeaderRank`), and only then is the name cut short; at its trailing end Shuffle and the ⋯ menu's Manage
/// libraries and Refresh (tvOS: a button each), on a phone Shuffle the ⋯ menu's first entry instead where the row would
/// leave the library's name fewer than its first twelve characters (`shuffleInMenu`). The row's controls show
/// together once the library is in and, where it has Browse (whose store loads with the library, whichever tab shows),
/// Browse's options are in (`optionsShown`): none comes in later to push the others along. Once the row has shown, the
/// library picker stays while another library's options load. Under it the selected tab,
/// each tab once shown kept mounted (its scroll and focus survive a visit to another), which iPhone and iPad swipe
/// between. A controller's shoulder buttons step the tabs, focus on the view menu, whose tab then takes no first focus
/// (`tabBarHoldsFocus`).
///
/// Accessibility identifiers: `libraries.screen`, `libraries.library`, `libraries.view`, `libraries.grouping`,
/// `libraries.sort` (each with `.option.<i>`), `libraries.filters`, `libraries.shuffle`, `libraries.more`,
/// `libraries.manage`, `libraries.refresh`; the tabs' content `libraries.recommended`, `libraries.grid`,
/// `libraries.folders`, each a container of its own.
struct LibrariesScreen: View {
    let app: AppModel
    let model: StoreModel<LibrariesScreenStore, LibrariesUiState>

    /// The tabs shown since the library was picked, kept mounted.
    @State private var mounted: Set<LibraryTab> = []
    @State private var filtering = false
    /// The selected library's Browse, observed on every tab for the header row.
    @State private var browseObservation: BrowseObservation?
    /// The row has shown whole once: the library picker stays while another library's options load.
    @State private var rowShownOnce = false
    #if os(iOS)
    /// The page the tabs' pager rests on (iPhone, iPad), following the selected tab and selecting the one swiped to.
    @State private var page: LibraryTab?
    /// The pages whose content is scrolled up under the top of the screen, each by its own (`tabs`).
    @State private var scrolledTabs: Set<LibraryTab> = []
    /// The safe area at the pager's sides, which its pages take inside them (`tabs`).
    @State private var pageSides = EdgeInsets()
    #endif
    #if !os(tvOS)
    /// On a phone what the row gives up to the ⋯ menu, the first of `overflowOrder`, the row's first entries there:
    /// Shuffle, then the sort (a long name beside the picker's symbol, Codec Samples; a large text size), the view,
    /// Filters and the type, one at a time, each where the row left the library's name fewer than its first twelve
    /// characters (`placeOverflow`). iPad's and the Mac's rows show the other filters' symbols alone first
    /// (`screenHeader`); there the row reported the picker's own width as its room, which kept Shuffle in the menu with
    /// the row's room to spare.
    @State private var overflow = 0
    @Environment(\.formFactor) private var formFactor
    /// The header row's room for the library picker beside the other filters, as the row reports it (`leadRoom`).
    @State private var nameRoom = HeaderRoom()
    /// The library picker's size showing the first twelve characters of the library's name (all of a shorter one),
    /// without its symbol.
    @State private var nameNeed = CGSize.zero
    #endif
    /// The tab a controller's shoulder button changed to, focus on the view menu: its content takes no first focus.
    @State private var shoulderTab: LibraryTab?
    #if os(tvOS)
    @Environment(\.screenSides) private var sides
    /// The page's top safe area, under the collapsed sidebar label's line.
    @State private var pageSafeTop: CGFloat = 0
    #endif
    @FocusState private var viewMenuFocused: Bool

    var body: some View {
        let state = model.state.state
        Group {
            #if os(tvOS)
            // The row on the collapsed sidebar label's line, trailing, its controls in the label's size and look; the
            // content under it from the page's top safe area on.
            let rowTop = CollapsedTabLabel.midY - CollapsedTabLabel.height / 2
            // Focus moves only onto controls whose frame reaches into the page's frame (from its top safe area): each
            // control's frame reaches a point past it, undrawn.
            let reach = max(pageSafeTop + 1 - (rowTop + CollapsedTabLabel.height), 0)
            VStack(spacing: 0) {
                HStack(alignment: .top, spacing: 24) {
                    filters(state)
                    tvActions(state)
                }
                .environment(\.collapsedLabelLine, true)
                .environment(\.collapsedLabelFocusReach, reach)
                .glassGroup(spacing: 24)
                .padding(.trailing, sides.trailing)
                .frame(maxWidth: .infinity, alignment: .trailing)
                .frame(height: CollapsedTabLabel.height + reach, alignment: .top)
                // The whole line, so Up from any column lands in the row.
                .contentShape(Rectangle())
                .focusSection()
                content(state)
                    .environment(\.tabBarHoldsFocus, shoulderTab != nil && shoulderTab == state.tab)
                    .environment(\.shownLibrary, state.selected?.globalKey)
            }
            .padding(.top, rowTop)
            .ignoresSafeArea(.container, edges: .top)
            #else
            content(state)
                .environment(\.tabBarHoldsFocus, shoulderTab != nil && shoulderTab == state.tab)
                .screenHeader(
                    scrolls: true,
                    leadRoom: formFactor == .compact && state.selected != nil && state.load == .content ? reportNameRoom() : nil,
                    filters: { filters(state) },
                    actions: { actions(state) }
                )
                #if os(iOS)
                // The header row draws the scroll edge the system can't give the pager's pages (`tabs`).
                .environment(\.drawnScrollEdge, scrolledTabs.contains(state.tab))
                #endif
                .onChange(of: nameRoom.width) { placeOverflow() }
                .onChange(of: nameNeed) { placeOverflow() }
            #endif
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        #if os(tvOS)
        .onGeometryChange(for: CGFloat.self) { $0.safeAreaInsets.top } action: { pageSafeTop = $0 }
        #endif
        // While a play queue loads: its title, a spinner and Cancel.
        .progressSheet(
            state.launching, isPresented: state.launching != nil, id: "launching.dialog",
            cancel: SheetAction(title: T.shared.common.cancel, id: "launching.cancel", action: model.store.cancelLaunch)
        ) {
            ProgressView().largeSpinner()
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("libraries.screen")
        // Only while Libraries is the top screen, not under one pushed over it (the Mac's Manage libraries).
        .gamepadTabs(
            enabled: state.load == .content && state.selected != nil && app.backStack.last is RouteLibraries,
            tabs: { model.state.state.tabs },
            selected: { model.state.state.tab }
        ) { tab in
            shoulderTab = tab
            model.store.selectTab(tab: tab)
            viewMenuFocused = true
        }
        #if os(iOS)
        .appSheet(isPresented: $filtering) {
            if let browse = model.store.browse() {
                LibraryFiltersSheet(browse: browse) { filtering = false }
            }
        }
        #endif
        .onChange(of: state.selected?.globalKey, initial: true) {
            mounted = [state.tab]
            #if os(iOS)
            // The pager is made anew, each page at its top.
            scrolledTabs = []
            #endif
        }
        .onChange(of: state.tab) { _, tab in mounted.insert(tab) }
        .onChange(of: optionsShown(state), initial: true) { _, shown in
            if shown { rowShownOnce = true }
        }
        // Browse's store, made as the library shows, whichever tab: the row waits on its options.
        .task(id: state.load == .content ? model.store.browse().map(ObjectIdentifier.init) : nil) {
            guard state.load == .content, let browse = model.store.browse() else {
                browseObservation = nil
                return
            }
            let observer = StoreObserver(browse.state)
            browseObservation = BrowseObservation(store: browse, observer: observer, optionsLoaded: browse.state.value.optionsLoaded)
            if browseObservation?.optionsLoaded != true {
                // Once in, the options stay in for the store (a reload keeps them until its own come).
                for await value in browse.state where value.optionsLoaded { break }
                if Task.isCancelled { return }
                browseObservation?.optionsLoaded = true
            }
            await observer.observe()
        }
    }

    /// The library's Browse as observed: nil while the observation isn't of the store the library has now.
    private func observedBrowse(_ state: LibrariesUiState) -> BrowseObservation? {
        guard state.load == .content, let observation = browseObservation, observation.store === model.store.browse() else { return nil }
        return observation
    }

    #if !os(tvOS)
    /// The Browse the row lays out on Browse: the one observed, which is the previous library's for the moment another
    /// library's observation takes to start (unseen meanwhile, `optionsShown`), so the row keeps its width through the
    /// switch and its form (`LineForms`) doesn't step back and forth.
    private func laidOutBrowse(_ state: LibrariesUiState) -> BrowseObservation? {
        state.load == .content && state.tab == .browse ? browseObservation : nil
    }
    #endif

    /// The row's controls show: the library is in and, where it has Browse, Browse's options are in (the grouping, the
    /// sorts, Filters), so they show all at once.
    private func optionsShown(_ state: LibrariesUiState) -> Bool {
        state.load == .content && (!state.tabs.contains(.browse) || observedBrowse(state)?.optionsLoaded == true)
    }

    /// The row shows: always but while the screen first shows a library and its controls aren't in yet (before a
    /// library is in, the ⋯ menu alone). Once shown it stays while another library loads, its picker and ⋯ menu then.
    private func rowShown(_ state: LibrariesUiState) -> Bool {
        state.load != .content || state.selected == nil || rowShownOnce || optionsShown(state)
    }

    /// The library picker (the Mac: the library's name) shows: with the row.
    private func pickerShown(_ state: LibrariesUiState) -> Bool {
        state.load == .content && state.selected != nil && rowShown(state)
    }

    /// The view menu's options: the library's tabs while one shows.
    private func views(_ state: LibrariesUiState) -> LibraryViews {
        let tabs = state.load == .content && state.selected != nil ? state.tabs : []
        return LibraryViews(labels: tabs.map(\.label), selected: tabs.firstIndex(of: state.tab) ?? 0) { index in
            model.store.selectTab(tab: tabs[index])
        }
    }

    /// Apple TV's row holds its controls once they show. iPhone's, iPad's and the Mac's lay them out from the start,
    /// unseen until they show (`shownInRow`): their one-line row picks its form (`LineForms`) and a phone what goes into
    /// the ⋯ menu (`placeOverflow`) by measuring them, which a control coming or going would set back.
    @ViewBuilder
    private func filters(_ state: LibrariesUiState) -> some View {
        #if os(tvOS)
        // The sidebar picks the library: no picker in the row.
        if optionsShown(state) {
            LibraryViewMenu(views: views(state))
                .focused($viewMenuFocused)
        }
        if state.tab == .browse, let browse = observedBrowse(state), browse.optionsLoaded {
            BrowseFilters(browse: browse.store, observer: browse.observer, filtering: $filtering)
        }
        #else
        let moved = overflowed(state)
        let shown = optionsShown(state)
        Group {
            if let selected = state.selected, state.load == .content {
                Group {
                    #if os(macOS)
                    libraryTitle(selected)
                    #else
                    libraryMenu(state, selected: selected)
                    #endif
                }
                .shownInRow(pickerShown(state))
            }
            if !moved.contains(.view) {
                LibraryViewMenu(views: views(state))
                    .focused($viewMenuFocused)
                    .shownInRow(shown)
            }
            if let browse = laidOutBrowse(state) {
                BrowseFilters(browse: browse.store, observer: browse.observer, filtering: $filtering, moved: moved)
                    .shownInRow(shown)
            }
        }
        // With a filter in the ⋯ menu every other one shows its symbol: else the row could show a label again in the
        // room the moved one freed, and give it back.
        .transformEnvironment(\.compactFilters) { if moved.count > 1 { $0 = true } }
        #endif
    }

    #if os(macOS)
    /// The Mac's library, named at the row's start: its sidebar lists the libraries and picks one, so the row has no
    /// picker of its own.
    private func libraryTitle(_ selected: MediaLibrary) -> some View {
        Text(selected.title)
            .font(.title3.weight(.semibold))
            .lineLimit(1)
            .accessibilityAddTraits(.isHeader)
            .accessibilityIdentifier("libraries.library")
    }
    #elseif os(iOS)
    /// The library picker, named in the row (`named`): the visible libraries in order, under their servers' names where
    /// the list groups them by server (`state.entries`' headers), else each with its server's name where they come from
    /// several. Its symbol shows while every filter of the row shows whole, the first thing the row gives up
    /// (`FilterMenu.named`); its name is the last.
    private func libraryMenu(_ state: LibrariesUiState, selected: MediaLibrary) -> some View {
        var rows: [LibraryListEntryRow] = []
        var options: [FilterOption] = []
        var heading: String?
        for entry in state.entries {
            if let header = entry as? LibraryListEntryHeader {
                heading = header.serverName
            } else if let row = entry.libraryRow {
                rows.append(row)
                options.append(FilterOption(
                    label: row.library.title, detail: row.showServerName ? row.library.serverName : nil,
                    selected: row.library.globalKey == selected.globalKey, heading: heading
                ))
                heading = nil
            }
        }
        let menu = FilterMenu(
            chip: FilterChip(name: T.shared.libraries.selectLibrary, text: selected.title, spoken: selected.title),
            symbol: selected.kind.librarySymbol,
            options: options,
            named: true,
            id: "libraries.library"
        ) { model.store.selectLibrary(globalKey: rows[$0].library.globalKey) }
        // The picker as it shows the name's first twelve characters, unseen, measured.
        return menu.background {
            FilterCapsule(text: String(selected.title.prefix(12)), symbol: selected.kind.librarySymbol, compact: true, named: true)
                .roundGlassLabel(.capsule)
                .fixedSize()
                .hidden()
                .accessibilityHidden(true)
                .onGeometryChange(for: CGSize.self) { $0.size } action: { nameNeed = $0 }
        }
    }
    #endif

    #if !os(tvOS)
    /// Keeps the header row's room for the library picker beside the other filters (`leadRoom`) in `nameRoom`, a
    /// reference the row's layout writes to after it lays out (a copy of a `State` taken in `body` kept nothing).
    private func reportNameRoom() -> @MainActor @Sendable (CGFloat) -> Void {
        let nameRoom = nameRoom
        return { room in
            if nameRoom.width != room { nameRoom.width = room }
        }
    }

    /// What a phone's row gives up to the ⋯ menu, in order, of what it shows: Shuffle, Sort & Filter, the view.
    private func overflowOrder(_ state: LibrariesUiState) -> [HeaderOverflow] {
        let browse = laidOutBrowse(state)?.observer.state
        var order: [HeaderOverflow] = []
        if state.canShuffle { order.append(.shuffle) }
        if browse?.hasOptions == true { order.append(.options) }
        if views(state).labels.count > 1 { order.append(.view) }
        return order
    }

    /// What is in the ⋯ menu now: on a phone, the first `overflow` of `overflowOrder`.
    private func overflowed(_ state: LibrariesUiState) -> [HeaderOverflow] {
        formFactor == .compact ? Array(overflowOrder(state).prefix(overflow)) : []
    }

    /// One more of the row goes into the ⋯ menu where the row's room for the library picker (`nameRoom`) is less than it
    /// needs to show the name's first twelve characters (`nameNeed`); the last one moved comes back once the row has
    /// that room beside it, a circle as tall as the picker (every one is by then), and the row's spacing.
    private func placeOverflow() {
        guard let room = nameRoom.width, nameNeed.width > 0 else { return }
        if room < nameNeed.width, overflow < overflowOrder(model.state.state).count {
            overflow += 1
        } else if overflow > 0, room - nameNeed.height - HeaderMetrics.spacing >= nameNeed.width {
            overflow -= 1
        }
    }

    /// Shuffle, then the ⋯ menu: what the row has no room for (`overflowed`, each as the row's control would: a filter
    /// a menu of its options, Filters the sheet), Manage libraries, Refresh.
    @ViewBuilder
    private func actions(_ state: LibrariesUiState) -> some View {
        let moved = overflowed(state)
        if state.canShuffle && !moved.contains(.shuffle) {
            Button { model.store.shuffle() } label: {
                Label(T.shared.libraries.shuffleLibrary, systemImage: "shuffle")
            }
            .headerActionRank(HeaderRank.shuffle)
            .accessibilityLabel(T.shared.libraries.shuffleLibrary)
            .accessibilityIdentifier("libraries.shuffle")
            .shownInRow(optionsShown(state))
        }
        Menu {
            ForEach(moved, id: \.self) { item in
                overflowEntry(item, state)
            }
            if !state.libraries.isEmpty {
                Button(action: manage) { Label(T.shared.libraries.manageLibraries, systemImage: "pencil") }
                    .accessibilityIdentifier("libraries.manage")
            }
            Button { model.store.refresh() } label: { Label(T.shared.common.refresh, systemImage: "arrow.clockwise") }
                .accessibilityIdentifier("libraries.refresh")
        } label: {
            Label(T.shared.common.options, systemImage: "ellipsis")
                .headerActionRank(HeaderRank.more)
        }
        .menuIndicator(.hidden)
        .accessibilityLabel(T.shared.common.options)
        .accessibilityIdentifier("libraries.more")
        // With the row's other controls as the screen first shows a library, made anew then (`shownInRow`): iOS 27.0
        // kept the whole row's frame as the accessibility frame of a ⋯ made while they were unseen.
        .shownInRow(rowShown(state))
    }

    /// The ⋯ menu's entry for `item`, under the row control's identifier and read as it.
    @ViewBuilder
    private func overflowEntry(_ item: HeaderOverflow, _ state: LibrariesUiState) -> some View {
        let choices = state.tab == .browse ? observedBrowse(state).map { BrowseChoices(browse: $0.store, state: $0.observer.state) } : nil
        switch item {
        case .shuffle:
            Button { model.store.shuffle() } label: { Label(T.shared.libraries.shuffleLibrary, systemImage: "shuffle") }
                .accessibilityIdentifier("libraries.shuffle")
        case .view:
            let views = views(state)
            let shown = min(views.selected, views.labels.count - 1)
            Menu {
                FilterMenuOptions(
                    options: views.labels.enumerated().map { FilterOption(label: $0.element, selected: $0.offset == views.selected) },
                    id: "libraries.view",
                    onSelect: views.onSelect
                )
            } label: {
                Label(FilterChip(name: T.shared.libraries.title, text: views.labels[shown]).spoken, systemImage: "rectangle.3.group")
            }
            .accessibilityIdentifier("libraries.view")
        case .options:
            if let choices {
                Menu {
                    BrowseOptionsEntries(choices: choices, filtering: $filtering)
                } label: {
                    Label(T.shared.libraries.sortAndFilter, systemImage: BrowseChoices.filtersSymbol)
                }
                .accessibilityIdentifier("libraries.options")
            }
        }
    }
    #else
    /// Apple TV's actions, a button each.
    @ViewBuilder
    private func tvActions(_ state: LibrariesUiState) -> some View {
        if state.canShuffle && optionsShown(state) {
            IconButton(systemImage: "shuffle", label: T.shared.libraries.shuffleLibrary, id: "libraries.shuffle") { model.store.shuffle() }
        }
        if !state.libraries.isEmpty {
            IconButton(systemImage: "pencil", label: T.shared.libraries.manageLibraries, id: "libraries.manage", action: manage)
        }
        IconButton(systemImage: "arrow.clockwise", label: T.shared.common.refresh, id: "libraries.refresh") { model.store.refresh() }
    }
    #endif

    /// Manage libraries, its settings page.
    private func manage() {
        app.navigator.navigate(route: RouteSettingsPage(page: .manageLibraries, arg: nil))
    }

    @ViewBuilder
    private func content(_ state: LibrariesUiState) -> some View {
        switch state.load {
        case .loading:
            LoadingStateView().accessibilityIdentifier("libraries.loading")
        case .error:
            ErrorStateView(message: state.error ?? T.shared.errors.unableToLoad(context: T.shared.libraries.title)) { model.store.refresh() }
        case .noLibraries:
            EmptyStateView(message: T.shared.libraries.noLibrariesFound, systemImage: "play.rectangle.on.rectangle")
        case .allHidden:
            EmptyStateView(message: T.shared.libraries.allLibrariesHidden, systemImage: "eye.slash") {
                Button(T.shared.libraries.manageLibraries, action: manage)
                    .buttonProminence(.primary)
            }
        default:
            if let key = state.selected?.globalKey {
                tabs(state).id(key)
            }
        }
    }

    /// The library's tabs: on iPhone and iPad pages side by side that a swipe moves between (a paging scroll view, which,
    /// unlike a paging tab view, never recycles a page: each keeps its scroll position, and leaves a shelf's own swipe
    /// to the shelf), elsewhere stacked with the selected one on top; each tab shown since the library was picked stays
    /// mounted, the others are drawn empty until shown. The header row draws the scroll edge (`drawnScrollEdge`) while
    /// the shown page's own content is scrolled up under the top of the screen (`scrolledTabs`): on iOS 26 and later
    /// the system gives its soft edge to the outermost scroll view under the bars, the pager, which never scrolls up or
    /// down and so never shows it, and never to a page's own (iOS 27.0: neither the pager's edge shown nor a bar of a
    /// page's own drew it); without, posters ran sharp under the status bar and the header row. The pager keeps its
    /// offset in points as its width changes (turned, iPad's sidebar shown or hidden, also under a pushed screen), which
    /// would show the page shifted by the change: it scrolls back to its page. Its pages span its whole width,
    /// the safe area at its sides inside each page, so a page's leading edge is the pager's (with the safe area as the
    /// scroll view's insets, a scroll to a page with insets at both sides stops short of them).
    @ViewBuilder
    private func tabs(_ state: LibrariesUiState) -> some View {
        #if os(iOS)
        ScrollViewReader { scroller in
            ScrollView(.horizontal) {
                HStack(spacing: 0) {
                    ForEach(state.tabs, id: \.self) { tab in
                        tabPage(tab, active: tab == state.tab)
                            .safeAreaPadding(EdgeInsets(top: 0, leading: pageSides.leading, bottom: 0, trailing: pageSides.trailing))
                            .containerRelativeFrame(.horizontal)
                    }
                }
                .scrollTargetLayout()
                .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { _ in
                    scroller.scrollTo(model.state.state.tab, anchor: .leading)
                }
            }
            .scrollTargetBehavior(.paging)
            .scrollIndicators(.hidden)
            .ignoresSafeArea(.container, edges: .horizontal)
            .onGeometryChange(for: EdgeInsets.self) { $0.safeAreaInsets } action: { pageSides = $0 }
            .initialPage(state.tabs.firstIndex(of: state.tab) ?? 0, of: state.tabs.count)
            .scrollPosition(id: $page)
            .libraryPagerProbe()
            .onChange(of: state.tab, initial: true) { _, tab in
                if page != tab { page = tab }
            }
            .onChange(of: page) { _, tab in
                if let tab, tab != model.state.state.tab { model.store.selectTab(tab: tab) }
            }
        }
        #else
        ZStack {
            ForEach(state.tabs, id: \.self) { tab in
                tabPage(tab, active: tab == state.tab)
            }
        }
        #endif
    }

    @ViewBuilder
    private func tabPage(_ tab: LibraryTab, active: Bool) -> some View {
        Group {
            if mounted.contains(tab) || active {
                LibraryTabContent(app: app, store: model.store, tab: tab)
            } else {
                Color.clear
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .environment(\.libraryTabActive, active)
        #if os(iOS)
        .onScrolledUnderTop(tab) { scrolled in
            if scrolled { scrolledTabs.insert(tab) } else { scrolledTabs.remove(tab) }
        }
        #endif
        #if !os(iOS)
        // Out of sight, out of reach: no focus or clicks for a tab under the shown one.
        .opacity(active ? 1 : 0)
        .allowsHitTesting(active)
        .disabled(!active)
        #endif
        // VoiceOver reads the tab shown alone.
        .accessibilityHidden(!active)
    }
}

#if os(iOS)
private extension View {
    /// Debug builds: the UI tests' probe of the pager's place (`LibraryPagerProbe`). Release builds: the view as it is.
    @ViewBuilder
    func libraryPagerProbe() -> some View {
        #if DEBUG
        modifier(LibraryPagerProbe())
        #else
        self
        #endif
    }

    /// A paging scroll view of `count` pages opens on page `index`: a fresh library's tab is Browse, not the first page,
    /// and the position set as the pager first shows doesn't scroll it before its pages are laid out.
    @ViewBuilder
    func initialPage(_ index: Int, of count: Int) -> some View {
        let anchor = UnitPoint(x: count > 1 ? CGFloat(index) / CGFloat(count - 1) : 0, y: 0.5)
        if #available(iOS 18, *) {
            defaultScrollAnchor(anchor, for: .initialOffset)
        } else {
            defaultScrollAnchor(anchor)
        }
    }

    /// `action` with whether `page`'s own content is scrolled up under the top of the screen, as that changes (iOS 26 and
    /// later, where the pager draws the scroll edge for it): its scroll views' (`onScrollGeometryChange`), and the grid's
    /// collection view's, which tells it through `scrolledUnderTop`.
    @ViewBuilder
    func onScrolledUnderTop(_ page: LibraryTab, _ action: @escaping (Bool) -> Void) -> some View {
        if #available(iOS 26, *) {
            onScrollGeometryChange(for: Bool.self) { $0.contentOffset.y + $0.contentInsets.top > 0.5 } action: { action($1) }
                .environment(\.scrolledUnderTop, ScrolledUnderTop(page: page, report: action))
        } else {
            self
        }
    }
}

/// A Libraries page's report of whether its content is scrolled up under the top of the screen (`onScrolledUnderTop`):
/// one for as long as the page is.
struct ScrolledUnderTop: Equatable {
    let page: LibraryTab
    let report: (Bool) -> Void

    static func == (lhs: ScrolledUnderTop, rhs: ScrolledUnderTop) -> Bool { lhs.page == rhs.page }
}
#endif

extension EnvironmentValues {
    /// The Libraries tab shown (its siblings stay mounted out of sight): only it claims focus.
    @Entry var libraryTabActive = true
    /// A controller's shoulder button changed Libraries to this tab and put focus on the view menu: the tab's content
    /// takes no first focus.
    @Entry var tabBarHoldsFocus = false
    /// Apple TV: the libraries picked in the sidebar so far; each pick puts focus on the library's first title.
    @Entry var sidebarLibraryPicks = 0
    /// Apple TV: the library the page shows (its `globalKey`): a sidebar pick's focus goes to its page alone.
    @Entry var shownLibrary: String?
    /// The times the Libraries tab was picked again while it showed (`LibrariesDestination`): each brings the shown
    /// tab's or the downloads' scroll views back to their tops (`scrollsBackToTop`).
    @Entry var scrollToTopRequests = 0
    #if os(iOS)
    /// Tells a Libraries page whether its content is scrolled up under the top of the screen (`onScrolledUnderTop`), from
    /// a scroll view SwiftUI's scroll geometry doesn't reach (the grid's collection view).
    @Entry var scrolledUnderTop: ScrolledUnderTop?
    #endif
}

extension View {
    /// A scroll view's content that goes back to its top each time `scrollToTopRequests` counts, while its Libraries tab
    /// shows: a mark above the content, scrolled to.
    func scrollsBackToTop() -> some View { modifier(ScrollsBackToTop()) }
}

private struct ScrollsBackToTop: ViewModifier {
    @Environment(\.scrollToTopRequests) private var requests
    @Environment(\.libraryTabActive) private var active

    func body(content: Content) -> some View {
        ScrollViewReader { scroller in
            VStack(alignment: .leading, spacing: 0) {
                Color.clear.frame(height: 0).id(Self.top)
                content
            }
            .onChange(of: requests) {
                if active { withAnimation { scroller.scrollTo(Self.top, anchor: .top) } }
            }
        }
    }

    private static let top = "scrollsBackToTop.top"
}

extension MediaKind {
    /// A library's kind icon: in the sidebar, on Home's chips and in Libraries' picker.
    var librarySymbol: String {
        switch self {
        case .show: "tv"
        case .artist: "music.note"
        case .photo: "photo.on.rectangle"
        default: "film"
        }
    }
}

private extension View {
    /// Laid out in the header row but unseen and out of reach until `shown` (`LibrariesScreen.filters`), made anew as
    /// it shows.
    func shownInRow(_ shown: Bool) -> some View {
        modifier(ShownInRow(shown: shown))
    }
}

private struct ShownInRow: ViewModifier {
    let shown: Bool

    // `hidden()`, not `opacity(0)`: iOS 27.0 drew the row's menus (their capsules in the row's glass group and their
    // labels) whatever the opacity, so the row showed them before it showed whole. Hidden from accessibility only while
    // unseen: an explicit `accessibilityHidden(false)` once shown also showed the copy in the one-line row's unseen wider
    // form (`LineForms`), each control reported twice.
    @ViewBuilder
    func body(content: Content) -> some View {
        if shown {
            content
        } else {
            content
                .hidden()
                .allowsHitTesting(false)
                .accessibilityHidden(true)
        }
    }
}

/// The selected library's Browse as the header row observes it: its store, its state for the row's filters, and
/// whether its options are in (`BrowseUiState.optionsLoaded`, which stays so for the store), read on its own so the
/// screen isn't made again as the grid's pages arrive.
private struct BrowseObservation {
    let store: LibraryBrowseStore
    let observer: StoreObserver<BrowseUiState>
    var optionsLoaded: Bool
}

/// Browse's filters in the header row, read from Browse's state here rather than by the screen: the grid's pages arriving
/// change that state, and the row, whose layout is the screen's costliest, is made again only where what the filters
/// show changed (`BrowseFilterControls`, compared by its `==`). Not `.equatable()`: that makes the controls one view,
/// which the row stacked one above the other.
private struct BrowseFilters: View {
    let browse: LibraryBrowseStore
    let observer: StoreObserver<BrowseUiState>
    @Binding var filtering: Bool
    var moved: [HeaderOverflow] = []

    var body: some View {
        BrowseFilterControls(browse: browse, state: observer.state, filtering: $filtering, moved: moved)
    }
}

/// Browse's filters: the sort (`SortControl`); Filters, its count while any is set, which opens the editor
/// (`filtering`): on the Mac in a popover under it (`LibraryFiltersSheet`), on iPad in the screen's sheet; on Apple TV
/// it is the filters' menu (`LibraryFiltersMenu`); and last the type (the grouping), its symbol before the type shown
/// ("Movies", "Folders"), as the sort names its field. On a phone (a compact row) the three are one system menu, Sort &
/// Filter (`BrowseOptionsEntries`), its symbol alone, filled white while a filter is set.
private struct BrowseFilterControls: View {
    let browse: LibraryBrowseStore
    let state: BrowseUiState
    @Binding var filtering: Bool
    /// The filters the row gave up to its ⋯ menu (a phone's at a large text size), not drawn here.
    var moved: [HeaderOverflow] = []

    #if os(iOS)
    @Environment(\.formFactor) private var formFactor
    #endif

    var body: some View {
        let choices = BrowseChoices(browse: browse, state: state)
        #if os(iOS)
        if formFactor == .compact {
            if state.hasOptions && !moved.contains(.options) {
                HeaderMenu(
                    capsule: FilterCapsule(text: T.shared.libraries.sortAndFilter, symbol: BrowseChoices.filtersSymbol, compact: true),
                    filled: state.filtersActive
                ) {
                    BrowseOptionsEntries(choices: choices, filtering: $filtering)
                }
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityLabel(T.shared.libraries.sortAndFilter)
                .accessibilityAddTraits(state.filtersActive || state.sort != nil ? .isSelected : [])
                .accessibilityIdentifier("libraries.options")
            }
        } else {
            controls(choices)
        }
        #else
        controls(choices)
        #endif
    }

    /// The sort, Filters and the type, each a control of its own (iPad, the Mac, Apple TV).
    @ViewBuilder
    private func controls(_ choices: BrowseChoices) -> some View {
        if state.showsSort {
            SortControl(menu: state.sortMenu, rank: HeaderRank.sort, id: "libraries.sort") { browse.pickSort(index: $0) }
        }
        if state.showsFilters {
            #if os(tvOS)
            LibraryFiltersMenu(browse: browse, state: state)
            #else
            FilterButton(chip: choices.filtersChip, symbol: BrowseChoices.filtersSymbol, rank: HeaderRank.filters, id: "libraries.filters") { filtering = true }
            #if os(macOS)
            .popover(isPresented: $filtering, arrowEdge: .bottom) {
                LibraryFiltersSheet(browse: browse) { filtering = false }
            }
            #endif
            #endif
        }
        if state.groupings.count > 1 {
            FilterMenu(
                chip: choices.typeChip,
                symbol: BrowseChoices.typeSymbol,
                options: choices.typeOptions,
                rank: HeaderRank.filters,
                id: "libraries.grouping",
                onSelect: choices.pickType
            )
        }
    }
}

/// SwiftUI compares views on the main actor, where the store lives. Equal while what the controls show and pick from is
/// (the fields `BrowseChoices` and the controls read), whatever the grid's cards.
extension BrowseFilterControls: @preconcurrency Equatable {
    static func == (lhs: BrowseFilterControls, rhs: BrowseFilterControls) -> Bool {
        let a = lhs.state, b = rhs.state
        return lhs.browse === rhs.browse && lhs.moved == rhs.moved && a.grouping == b.grouping && a.groupings == b.groupings
            && a.filters == b.filters && a.filtersPending == b.filtersPending && a.filtersFailed == b.filtersFailed && a.selectedFilters == b.selectedFilters
            && a.sorts == b.sorts && a.sort == b.sort && a.sortDescending == b.sortDescending
    }
}

/// What Libraries' header row gives up to its ⋯ menu on a phone where even its symbols leave the library's name too
/// little room, in this order (`LibrariesScreen.overflow`): Shuffle, Sort & Filter, the view.
enum HeaderOverflow: Hashable {
    case shuffle, options, view
}

extension BrowseUiState {
    /// Browse has a sort, filters or more than one type: a phone's Sort & Filter menu shows.
    var hasOptions: Bool { showsSort || showsFilters || groupings.count > 1 }
}

#if !os(tvOS)
/// A phone's Sort & Filter menu (`libraries.options`; also in the ⋯ menu where the row gives it up), a system menu:
/// Sort By, its field under its name, opening the sort's options (`libraries.sort`, `SortMenu.filterOptions`, its orders
/// after a divider alone, as the submenu is named Sort By); the type under its name, opening its options
/// (`libraries.grouping`); Filters (its count while any is set), which opens the filters' sheet (`libraries.filters`).
/// Each where Browse has it.
struct BrowseOptionsEntries: View {
    let choices: BrowseChoices
    @Binding var filtering: Bool

    var body: some View {
        let state = choices.state
        if state.showsSort {
            let menu = state.sortMenu
            Menu {
                FilterMenuOptions(options: menu.filterOptions(sortByHeading: false), id: "libraries.sort") { choices.browse.pickSort(index: Int32($0)) }
            } label: {
                Label(T.shared.libraries.sortBy, systemImage: SortMenu.symbol)
                Text(menu.label)
            }
            .accessibilityIdentifier("libraries.sort")
        }
        if state.groupings.count > 1 {
            Menu {
                FilterMenuOptions(options: choices.typeOptions, id: "libraries.grouping", onSelect: choices.pickType)
            } label: {
                Label(choices.typeChip.name, systemImage: BrowseChoices.typeSymbol)
                Text(choices.typeChip.text)
            }
            .accessibilityIdentifier("libraries.grouping")
        }
        if state.showsFilters {
            Button { filtering = true } label: {
                Label(choices.filtersChip.text, systemImage: BrowseChoices.filtersSymbol)
            }
            .accessibilityIdentifier("libraries.filters")
        }
    }
}
#endif

/// Browse's choices as its filters show them, in the row (`BrowseFilters`) or in the ⋯ menu: Filters' chip; the type's
/// chip and options. The sort's are its `SortMenu`'s (`SortControl`).
struct BrowseChoices {
    let browse: LibraryBrowseStore
    let state: BrowseUiState

    static let filtersSymbol = "line.3.horizontal.decrease"
    static let typeSymbol = "square.on.circle"

    var filtersChip: FilterChip {
        FilterChip(name: T.shared.libraries.filters, text: state.filtersLabel, narrowed: state.filtersActive)
    }

    var typeChip: FilterChip {
        FilterChip(name: T.shared.libraries.groupings.title, text: state.grouping.label)
    }

    var typeOptions: [FilterOption] {
        state.groupings.map { FilterOption(label: $0.label, selected: $0 == state.grouping) }
    }

    func pickType(_ index: Int) {
        browse.setGrouping(grouping: state.groupings[index])
    }
}

/// One tab of the selected library.
private struct LibraryTabContent: View {
    let app: AppModel
    let store: LibrariesScreenStore
    let tab: LibraryTab

    var body: some View {
        switch tab {
        case .recommended:
            if let recommended = store.recommended() { RecommendedTab(app: app, tab: recommended, store: store) }
        case .browse:
            if let browse = store.browse() { BrowseTab(app: app, browse: browse, store: store) }
        case .collections:
            if let collections = store.collections() {
                PagedTab(app: app, tab: collections, store: store, empty: T.shared.libraries.noCollections)
            }
        case .playlists:
            if let playlists = store.playlists() {
                PagedTab(app: app, tab: playlists, store: store, empty: T.shared.playlists.noPlaylists)
            }
        case .genres:
            if let genres = store.genres() { GenresTab(tab: genres, store: store) }
        }
    }
}

/// Recommended: the library's hubs as shelves (`HubShelf`); a card opens its item, its menu the item's; a hub with more
/// opens its View all. A pull reloads it (iOS). On Apple TV focus enters on the first card once they load.
private struct RecommendedTab: View {
    let app: AppModel
    let tab: LibraryRecommendedStore
    let store: LibrariesScreenStore

    @State private var state: StoreObserver<LibraryListUiState<HubUi>>?
    @FocusState private var cardFocus: String?
    @Environment(\.dimens) private var dimens
    @Environment(\.libraryTabActive) private var active
    @Environment(\.tabBarHoldsFocus) private var tabBarHoldsFocus

    var body: some View {
        let observer = state ?? StoreObserver(tab.state)
        let current = observer.state
        let hubs = current.items.compactMap { $0 as? HubUi }
        Group {
            switch current.load {
            case .loading:
                ScrollView(.vertical) { LoadingShelves(rows: 2).padding(.vertical, dimens.sectionSpacing / 2) }
            case .error:
                ErrorStateView(message: current.error ?? "") { tab.reload() }
            case .empty:
                EmptyStateView(message: T.shared.libraries.noRecommendations)
            default:
                ScrollView(.vertical) {
                    LazyVStack(alignment: .leading, spacing: dimens.sectionSpacing) {
                        ForEach(hubs, id: \.id) { hub in
                            HubShelf(
                                hub: hub, caption: !(app.appearance.state.tv && app.appearance.state.tvFullCardLayout), focus: $cardFocus,
                                onOpen: { store.open(cardId: $0.id) }, onMenu: { store.menu(cardId: $0.id) },
                                onViewAll: { store.openHub(hubId: hub.id) }
                            )
                        }
                    }
                    .padding(.vertical, dimens.sectionSpacing / 2)
                    .scrollsBackToTop()
                }
                .scrollIndicators(.hidden)
                .refreshable { store.refreshTab() }
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("libraries.recommended")
        #if os(tvOS)
        // Focus enters the tab on its first card once it loads, unless a shoulder button put it on the view menu.
        .task(id: "\(current.load)|\(active)|\(tabBarHoldsFocus)") {
            guard active, !tabBarHoldsFocus, let hub = hubs.first, let card = hub.items.first else { return }
            await FocusRestore.restore($cardFocus, to: HubShelf.focusKey(hub: hub, card: card), hold: 1)
        }
        .sidebarPickFocus(
            $cardFocus, first: hubs.first.flatMap { hub in hub.items.first.map { HubShelf.focusKey(hub: hub, card: $0) } },
            active: active && !tabBarHoldsFocus
        )
        #endif
        .task {
            state = observer
            await observer.observe()
        }
    }
}
