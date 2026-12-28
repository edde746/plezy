#if !os(tvOS)
import SwiftUI
import PlezyKit

/// Downloads (iPhone, iPad, the Mac; Apple TV keeps no files and shows no Downloads), its own destination, over the
/// session's `DownloadsStore`: the screen's header row (`screenHeader`) of what shows (Manage, TV Shows,
/// Movies, Music) and on a content tab its grouping,
/// sort (the field picked again turns its direction around; Clear) and Filters (a form: `DownloadsFiltersSheet`); its
/// actions Retry failed (while a download failed) and Sync rules, titled. Then the selected tab: Manage's tree, a list
/// whose rows' actions are in their ⋯, their context menu and on iOS their swipes (`DownloadTreeView`), or the
/// downloaded titles as the grid or list of the View mode setting, in library sections, collection folders (a long
/// press or right click for their menu), albums with their tracks, or tracks; the empty state, with Reset filters while
/// filters hide everything. What a title or an album's header opens is the shared core's rule (`openDownloaded`).
/// Feedback shows as a toast. A controller's shoulder buttons step what shows. The Downloads tab picked again while it
/// shows brings the shown list back to its top (`scrollToTopRequests`).
///
/// Accessibility identifiers: `downloads.screen`, `downloads.tab` (what shows, its options
/// `downloads.tab.option.<i>`),
/// `downloads.grouping`, `downloads.sort`, `downloads.filters`, `downloads.retryFailed`, `downloads.syncRules`,
/// `downloads.items`, the cards `card.<global key>`, `downloads.album.<key>`, `downloads.track.<key>`,
/// `downloads.empty`, `downloads.message`.
struct DownloadsScreen: View {
    let app: AppModel

    @State private var store: DownloadsStore?
    @State private var observer: StoreObserver<DownloadsUiState>?
    @State private var filtering = false
    /// The open tab's options' state, for its filters in the header row.
    @State private var options: StoreObserver<DownloadsOptionsState>?
    /// The times the Downloads tab was picked again while it showed (`PlezyNavigator.reselected`).
    @State private var reselections = 0

    init(app: AppModel) {
        self.app = app
        let store = app.session.downloadsStore()
        _store = State(initialValue: store)
        _observer = State(initialValue: store.map { StoreObserver($0.state) })
    }

    var body: some View {
        if let store, let observer {
            let state = observer.state
            let tab = state.tab
            Group {
                if let tab {
                    DownloadsTabContent(tab: tab, store: store, app: app) { app.session.openDownloaded(item: $0) }
                } else {
                    DownloadTreeView(rows: state.tree, empty: state.emptyTree, onToggle: { store.toggle(key: $0) }, onOpen: { app.session.openDownloaded(item: $0) }) { node, action in
                        store.perform(shown: node, action: action)
                    }
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
            .screenHeader(titledActions: true) {
                filters(store: store, state: state)
            } actions: {
                if state.retryFailed {
                    Button(action: store.retryFailed) { Label(state.retryFailedLabel, systemImage: "arrow.clockwise") }
                        .accessibilityIdentifier("downloads.retryFailed")
                }
                Button { app.navigator.navigate(route: RouteSyncRules.shared) } label: {
                    Label(state.syncRulesLabel, systemImage: "arrow.triangle.2.circlepath")
                }
                .accessibilityIdentifier("downloads.syncRules")
            }
            #if !os(macOS)
            .filterEditor(isPresented: $filtering, owner: store.options[state.selected], edits: { store.options[state.selected].map(filterEdits) }) { edits in
                if let options = store.options[state.selected] {
                    DownloadsFiltersSheet(store: store, options: options, edits: edits) { filtering = false }
                }
            }
            #endif
            .toast(state.message?.message, id: "downloads.message", isError: state.message?.isError == true, onShown: store.messageShown)
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("downloads.screen")
            .gamepadTabs(tabs: { DownloadsTab.allCases }, selected: { observer.state.selected }) { store.select(tab: $0) }
            .task(id: state.selected) {
                guard let tabOptions = store.options[state.selected] else {
                    options = nil
                    return
                }
                let made = StoreObserver(tabOptions.state)
                options = made
                await made.observe()
            }
            .task { await observer.observe() }
            .environment(\.scrollToTopRequests, reselections)
            .task {
                for await destination in app.navigator.reselected where destination == .downloads { reselections += 1 }
            }
        }
    }

    private func filterEdits(_ options: DownloadsTabOptions) -> FilterEdits {
        FilterEdits(options.state.value.filters) { options.setFilters(filters: $0) }
    }

    /// What shows, and a content tab's grouping, sort and filters.
    @ViewBuilder
    private func filters(store: DownloadsStore, state: DownloadsUiState) -> some View {
        let tabs = DownloadsTab.allCases
        FilterMenu(
            chip: FilterChip(name: state.title, text: state.selected.label),
            options: tabs.map { FilterOption(label: $0.label, selected: $0 == state.selected) },
            id: "downloads.tab"
        ) { store.select(tab: tabs[$0]) }
        // Made anew as the tab's options come and go: iOS 27.0 kept the whole row's frame as the accessibility frame of
        // a menu made before the options joined it.
        .id(store.options[state.selected] != nil && options != nil)
        if let tabOptions = store.options[state.selected], let options = options?.state {
            let groupings = state.selected.groupings
            if groupings.count > 1 {
                FilterMenu(
                    chip: FilterChip(name: T.shared.libraries.groupings.title, text: options.grouping.label),
                    options: groupings.map { FilterOption(label: $0.label, selected: $0 == options.grouping) },
                    id: "downloads.grouping"
                ) { tabOptions.selectGrouping(grouping: groupings[$0]) }
            }
            let sorts = tabOptions.sortOptions
            FilterMenu(
                chip: FilterChip(name: T.shared.libraries.sortBy, text: options.sortLabel, narrowed: options.sort != nil),
                symbol: options.sort == nil ? "arrow.up.arrow.down" : options.sortDescending ? "arrow.down" : "arrow.up",
                options: sorts.map { FilterOption(label: $0.title, selected: $0.key == options.sort?.key) }
                    + (options.sort != nil ? [FilterOption(label: T.shared.common.clear, selected: false)] : []),
                id: "downloads.sort"
            ) { index in
                if index < sorts.count { tabOptions.selectSort(sort: sorts[index]) } else { tabOptions.clearSort() }
            }
            FilterButton(
                chip: FilterChip(name: T.shared.libraries.filters, text: options.filtersLabel, narrowed: options.hasActiveFilters),
                symbol: "line.3.horizontal.decrease",
                id: "downloads.filters"
            ) { filtering = true }
            #if os(macOS)
            .filterEditor(isPresented: $filtering, owner: tabOptions, edits: { filterEdits(tabOptions) }) { edits in
                DownloadsFiltersSheet(store: store, options: tabOptions, edits: edits) { filtering = false }
            }
            #endif
        }
    }
}

/// A content tab's titles (`DownloadsContent`).
private struct DownloadsTabContent: View {
    let tab: DownloadsTabState
    let store: DownloadsStore
    let app: AppModel
    let onOpen: (MediaItem) -> Void

    @Environment(\.screenSides) private var sides

    var body: some View {
        switch onEnum(of: tab.content) {
        case .empty(let empty):
            EmptyStateView(message: empty.description_ ?? empty.title, title: empty.description_ == nil ? nil : empty.title, systemImage: "arrow.down.circle") {
                if let label = empty.actionLabel {
                    Button(label) { store.options[tab.tab]?.resetFilters() }
                        .buttonProminence(.primary)
                        .accessibilityIdentifier("downloads.resetFilters")
                }
            }
            .accessibilityIdentifier("downloads.empty")
        case .grid(let grid):
            DownloadsItems(items: grid.items, store: store, app: app, onOpen: onOpen)
        case .sections(let shown):
            DownloadsItems(items: [], sections: shown.sections, store: store, app: app, onOpen: onOpen)
        case .albums(let albums):
            ScrollView(.vertical) {
                LazyVStack(alignment: .leading, spacing: 0) {
                    ForEach(Array(albums.rows.enumerated()), id: \.offset) { _, row in
                        switch onEnum(of: row) {
                        case .album(let album):
                            AlbumHeader(album: album.album, artwork: album.artworkPath) {
                                onOpen(album.album)
                            }
                        case .track(let track):
                            DownloadedTrackRow(track: track.item, showAlbum: false) {
                                app.session.musicScreens.playDownloaded(tracks: track.tracks, index: track.index, album: true)
                            }
                        }
                    }
                }
                .padding(.horizontal, sides.leading)
                .padding(.bottom, 24)
                .scrollsBackToTop()
            }
            .accessibilityIdentifier("downloads.items")
        case .tracks(let tracks):
            ScrollView(.vertical) {
                LazyVStack(alignment: .leading, spacing: 0) {
                    ForEach(Array(tracks.tracks.enumerated()), id: \.element.globalKey) { index, track in
                        DownloadedTrackRow(track: track, showAlbum: true) {
                            app.session.musicScreens.playDownloaded(tracks: tracks.tracks, index: Int32(index), album: false)
                        }
                    }
                }
                .padding(.horizontal, sides.leading)
                .padding(.bottom, 24)
                .scrollsBackToTop()
            }
            .accessibilityIdentifier("downloads.items")
        }
    }
}

/// Downloaded titles as cards (`DownloadsStore.card`) in the grid the View mode setting, library density and grid
/// spacing make, or as a list; `sections` (the library grouping) each under its title and server. A tap opens the title
/// (`onOpen`); a collection folder's menu (long press, right click) marks its titles watched or unwatched and deletes
/// its downloads.
private struct DownloadsItems: View {
    let items: [MediaItem]
    var sections: [DownloadsLibrarySection] = []
    let store: DownloadsStore
    let app: AppModel
    let onOpen: (MediaItem) -> Void

    @Environment(\.dimens) private var dimens
    @Environment(\.screenSides) private var sides

    var body: some View {
        let appearance = app.appearance.state
        GeometryReader { proxy in
            let width = proxy.size.width - sides.leading - sides.trailing
            let first = items.first ?? sections.first?.items.first
            let shape = first.map { store.card(item: $0).shape } ?? .poster
            let grid = dimens.grid(width: width, shape: shape, appearance: appearance)
            ScrollView(.vertical) {
                VStack(alignment: .leading, spacing: 12) {
                    if !items.isEmpty {
                        cells(items, grid: grid, shape: shape, list: appearance.viewMode == .list, density: appearance.libraryDensity)
                    }
                    ForEach(sections, id: \.key) { section in
                        VStack(alignment: .leading, spacing: 2) {
                            Text(section.title)
                                .font(.callout.weight(.semibold))
                                .foregroundStyle(Palette.onBackground)
                                .accessibilityAddTraits(.isHeader)
                            if let subtitle = section.subtitle {
                                Text(subtitle).font(.caption).foregroundStyle(Palette.onSurfaceVariant)
                            }
                        }
                        .padding(.top, 12)
                        cells(section.items, grid: grid, shape: shape, list: appearance.viewMode == .list, density: appearance.libraryDensity)
                    }
                }
                .padding(.horizontal, sides.leading)
                .padding(.bottom, 24)
                .scrollsBackToTop()
            }
            .scrollIndicators(.hidden)
        }
        .accessibilityIdentifier("downloads.items")
    }

    @ViewBuilder
    private func cells(_ items: [MediaItem], grid: GridCells, shape: CardShape_, list: Bool, density: Int32) -> some View {
        if list {
            LazyVStack(alignment: .leading, spacing: 0) {
                ForEach(items, id: \.globalKey) { item in
                    let card = store.card(item: item)
                    openable(item, MediaListRow(card: card, shape: card.shape, density: density, onOpen: nil, menu: []))
                }
            }
        } else {
            CardGrid(cells: grid) {
                ForEach(items, id: \.globalKey) { item in
                    openable(item, PosterCard(card: store.card(item: item), shape: shape, width: grid.cell))
                }
            }
        }
    }

    @ViewBuilder
    private func openable(_ item: MediaItem, _ view: some View) -> some View {
        if item.isDownloadsFolder {
            let entries = DetailDownloadKt.downloadsFolderMenuEntries(folder: item).map { entry in
                ItemMenuEntry(label: entry.label, id: "downloads.folderMenu.\(entry.id)", destructive: entry.destructive) {
                    store.performFolder(folder: item, entry: entry)
                }
            }
            view
                .contentShape(Rectangle())
                .onTapGesture { onOpen(item) }
                .accessibilityAddTraits(.isButton)
                .accessibilityAction { onOpen(item) }
                .accessibilityActions(entries)
                .itemMenu(entries: entries, probe: "downloads.folderMenu")
        } else {
            view
                .contentShape(Rectangle())
                .onTapGesture { onOpen(item) }
                .accessibilityAddTraits(.isButton)
                .accessibilityAction { onOpen(item) }
        }
    }
}

/// A downloaded album over its tracks: its artwork (120 pt), title, artist and year. A press opens the album's screen.
private struct AlbumHeader: View {
    let album: MediaItem
    let artwork: String?
    let onOpen: () -> Void

    var body: some View {
        HStack(spacing: 16) {
            RemoteImage(url: artwork) { failed in
                if failed { ArtworkPlaceholder(kind: .album) }
            }
            .background(Palette.surfaceContainerHighest)
            .frame(width: 120, height: 120)
            .clipShape(RoundedRectangle(cornerRadius: Radius.small, style: .continuous))
            VStack(alignment: .leading, spacing: 4) {
                Text(album.displayTitle)
                    .font(.callout.weight(.semibold))
                    .foregroundStyle(Palette.onBackground)
                    .lineLimit(2)
                let detail = [album.parentTitle, album.year.map { "\($0)" }].compactMap { $0 }.joined(separator: " · ")
                if !detail.isEmpty {
                    Text(detail).font(.caption).foregroundStyle(Palette.onSurfaceVariant).lineLimit(1)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.top, 16)
        .padding(.bottom, 4)
        .contentShape(Rectangle())
        .onTapGesture(perform: onOpen)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits([.isHeader, .isButton])
        .accessibilityAction { onOpen() }
        .accessibilityIdentifier("downloads.album.\(album.globalKey)")
    }
}

/// A downloaded track: its number (none in the flat list: numbers are the album's), title, artist (and album in the
/// flat list) and length. A press plays it among its downloaded siblings, offline (`MusicScreens.playDownloaded`).
private struct DownloadedTrackRow: View {
    let track: MediaItem
    let showAlbum: Bool
    let onPlay: () -> Void

    var body: some View {
        HStack(spacing: 16) {
            Text(showAlbum ? "" : track.trackNumber.map { "\($0)" } ?? "")
                .font(.caption)
                .foregroundStyle(Palette.onSurfaceVariant)
                .frame(width: 24, alignment: .leading)
            VStack(alignment: .leading, spacing: 2) {
                Text(track.displayTitle).font(.subheadline).foregroundStyle(Palette.onBackground).lineLimit(1)
                let detail = (showAlbum ? [track.trackArtistTitle, track.albumTitle] : [track.trackArtistTitle])
                    .compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: " · ")
                if !detail.isEmpty {
                    Text(detail).font(.caption).foregroundStyle(Palette.onSurfaceVariant).lineLimit(1)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            if let duration = track.durationMs {
                Text(TimecodeKt.formatTimecode(seconds: duration.doubleValue / 1000))
                    .font(.caption.monospacedDigit())
                    .foregroundStyle(Palette.onSurfaceVariant)
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .contentShape(Rectangle())
        .onTapGesture(perform: onPlay)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isButton)
        .accessibilityAction { onPlay() }
        .accessibilityIdentifier("downloads.track.\(track.globalKey)")
    }
}

/// A content tab's filters: Clear all, Unwatched (Any, Yes, No) and Library (its summary; a page listing each library
/// holding downloads, all of them kept or excluded). Edits are staged (`FilterEdits`) and go to the tab once, as the
/// editor closes (but by Cancel), only when they changed, as in the library's (`LibraryFiltersSheet`, whose rows these
/// are).
/// - iPhone, iPad: a settings form in the app's sheet (`appSheet`), Clear all first while a filter is on. Apply in its bar
///   commits the edits, Cancel drops them; a swipe down closes it as Apply does.
/// - Mac: a popover from the Filters capsule (`FiltersPopover`); Library's page replaces the fields in the popover, Back
///   (or Escape) over it returns. Closes by Escape or a click outside it.
///
/// Accessibility identifiers: `downloads.filtersSheet`, `downloads.filters.clearAll`, `downloads.filters.back` (Mac),
/// `downloads.filters.<field>`, `downloads.filters.all`, `downloads.filters.exclude`, `downloads.filters.value.<i>`,
/// `downloads.filters.cancel`, `downloads.filters.apply`.
private struct DownloadsFiltersSheet: View {
    let options: DownloadsTabOptions
    @Bindable var edits: FilterEdits
    let onClose: () -> Void

    @State private var downloads: StoreObserver<DownloadsUiState>
    #if os(macOS)
    /// The field whose page the popover shows; nil for the fields.
    @State private var page: MediaFilter?
    #endif

    init(store: DownloadsStore, options: DownloadsTabOptions, edits: FilterEdits, onClose: @escaping () -> Void) {
        self.options = options
        self.edits = edits
        self.onClose = onClose
        _downloads = State(initialValue: StoreObserver(store.state))
    }

    var body: some View {
        editor.task { await downloads.observe() }
    }

    #if os(macOS)
    private var editor: some View {
        FiltersPopover(
            pageTitle: page?.title,
            ids: FiltersPopoverIds(sheet: "downloads.filtersSheet", clear: "downloads.filters.clearAll", back: "downloads.filters.back"),
            canClear: !edits.staged.isEmpty,
            onClear: { edits.staged = [] },
            onBack: { page = nil },
            onClose: onClose
        ) {
            if let page {
                DownloadsLibraryFilterPage(filter: page, values: downloads.state.libraryFilterValues, staged: $edits.staged)
            } else {
                Form {
                    Section { fields }
                }
                .settingsForm()
            }
        }
    }
    #else
    private var editor: some View {
        let cancel = SheetAction(title: T.shared.common.cancel, id: "downloads.filters.cancel") {
            edits.cancel()
            onClose()
        }
        let apply = SheetAction(title: T.shared.common.apply, id: "downloads.filters.apply", action: onClose)
        return SheetPage(id: "downloads.filtersSheet", title: T.shared.libraries.filters, cancel: cancel, confirm: apply) {
            Form {
                if !edits.staged.isEmpty {
                    Section {
                        Button(T.shared.libraries.clearAll, role: .destructive) { edits.staged = [] }
                            .accessibilityIdentifier("downloads.filters.clearAll")
                    }
                }
                Section { fields }
            }
            .settingsForm()
        }
    }
    #endif

    private var fields: some View {
        ForEach(options.filterDefinitions, id: \.filter) { filter in
            if filter.isBoolean {
                BooleanFilterRow(field: filter, staged: $edits.staged, id: "downloads.filters.\(filter.filter)")
            } else {
                libraryRow(filter)
            }
        }
    }

    /// Library, which opens its page, its summary beside its title, both bold while it is set.
    @ViewBuilder
    private func libraryRow(_ filter: MediaFilter) -> some View {
        let state = options.state.value
        let edited = state.doCopy(grouping: state.grouping, sort: state.sort, sortDescending: state.sortDescending, filters: edits.staged)
        let text = edited.filterSummary(filter: filter, libraryValues: downloads.state.libraryFilterValues)
        let title = FilterRowText(text: filter.title, set: text != nil)
        let summary = FilterRowText(text: text ?? "", set: text != nil, alignment: .trailing)
        #if os(macOS)
        // A Mac form draws a button as a push button across the row: plain, with a link's chevron.
        Button { page = filter } label: {
            LabeledContent {
                HStack(spacing: 6) {
                    summary
                    Image(systemName: "chevron.forward").font(.caption.weight(.semibold)).foregroundStyle(.tertiary)
                }
            } label: {
                title
            }
            .foregroundStyle(Palette.onBackground)
            .contentShape(Rectangle())
        }
        .formRowButtonStyle()
        .accessibilityIdentifier("downloads.filters.\(filter.filter)")
        #else
        NavigationLink {
            DownloadsLibraryFilterPage(filter: filter, values: downloads.state.libraryFilterValues, staged: $edits.staged)
                .pageTitle(filter.title)
        } label: {
            LabeledContent { summary } label: { title }
        }
        .accessibilityIdentifier("downloads.filters.\(filter.filter)")
        #endif
    }
}

/// The Library filter's page: All, Include or Exclude, then each library holding downloads, checked while picked.
private struct DownloadsLibraryFilterPage: View {
    let filter: MediaFilter
    let values: [MediaFilterValue]
    @Binding var staged: [LibraryFilter]

    private typealias Edit = LibraryFilterEditingKt

    var body: some View {
        let selected = Edit.selectedFilterValues(filters: staged, field: filter.filter)
        Form {
            ValueScopeSection(
                field: filter, title: filter.title, staged: $staged, allId: "downloads.filters.all", excludeId: "downloads.filters.exclude"
            )
            Section {
                ForEach(Array(values.enumerated()), id: \.offset) { index, value in
                    ChoiceRow(label: value.title, selected: selected.contains(value.key), id: "downloads.filters.value.\(index)") {
                        staged = Edit.toggleFilterValue(
                            filters: staged, field: filter.filter, value: value.key,
                            exclude: Edit.isFilterExcluded(filters: staged, field: filter.filter)
                        )
                    }
                }
            }
        }
        .settingsForm()
    }
}
#endif
