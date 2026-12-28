import SwiftUI
import PlezyKit

#if !os(tvOS)
/// Browse's filter editor: Clear all, then the library's fields. A yes/no field picks Any, Yes or No; every other
/// field opens a page of its own (values to include or exclude with a search past 15, dates, text or numbers with their
/// match modes), its summary beside it. Edits are staged (`FilterEdits`) and go to the store once, as the editor closes
/// (but by Cancel), only when they changed, and only to the library the editor opened on. While Jellyfin's and Emby's
/// fields are still on their way (they load beside the items) a spinner stands in for them, and they show as they come.
/// Apple TV has the filters' menu instead (`LibraryFiltersMenu`).
/// - iPhone, iPad: a settings form in the app's sheet (`appSheet`), Clear all first while any is set; a yes/no field is one
///   row that steps Any, Yes, No on a press (Left and Right step it with the arrow keys). Apply in its bar commits the
///   edits, Cancel drops them; a swipe down closes it as Apply does.
/// - Mac: a popover from the Filters capsule (`BrowseFilters`), titled, Clear all at the title's trailing end; a yes/no
///   field is a menu (Any, Yes, No); a field's page replaces the fields in the popover, Back (or Escape) over it returns.
///   Closes by Escape or a click outside it.
///
/// Accessibility identifiers: `libraries.filters.sheet`, `libraries.filters.clear`, `libraries.filters.loading`,
/// `libraries.filters.back` (Mac),
/// `libraries.filter.<field>`, `libraries.value.all`, `libraries.value.<title>`, `libraries.values.retry`,
/// `libraries.exclude`, `libraries.date.all`, `libraries.date.<days>.<older>`, `libraries.text.all`,
/// `libraries.match.<op>`, `libraries.range.from`, `libraries.range.to`, `libraries.filters.cancel`,
/// `libraries.filters.apply`.
struct LibraryFiltersSheet: View {
    let browse: LibraryBrowseStore
    let onClose: () -> Void

    @Bindable var edits: FilterEdits
    /// Browse's state as it comes: the fields can arrive after the editor opened.
    @State private var browseState: StoreObserver<BrowseUiState>
    #if os(macOS)
    /// The field whose page the popover shows; nil for the fields.
    @State private var page: MediaFilter?
    #endif

    private typealias Edit = LibraryFilterEditingKt

    init(browse: LibraryBrowseStore, edits: FilterEdits, onClose: @escaping () -> Void) {
        self.browse = browse
        self.edits = edits
        self.onClose = onClose
        _browseState = State(initialValue: StoreObserver(browse.state))
    }

    var body: some View {
        editor.task { await browseState.observe() }
    }

    #if os(macOS)
    private var editor: some View {
        FiltersPopover(
            pageTitle: page?.title,
            ids: FiltersPopoverIds(sheet: "libraries.filters.sheet", clear: "libraries.filters.clear", back: "libraries.filters.back"),
            canClear: !edits.staged.isEmpty,
            onClear: { edits.staged = [] },
            onBack: { page = nil },
            onClose: onClose
        ) {
            if let page {
                FilterFieldPage(browse: browse, field: page, staged: $edits.staged)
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
        let cancel = SheetAction(title: T.shared.common.cancel, id: "libraries.filters.cancel") {
            edits.cancel()
            onClose()
        }
        let apply = SheetAction(title: T.shared.common.apply, id: "libraries.filters.apply", action: onClose)
        return SheetPage(id: "libraries.filters.sheet", title: T.shared.libraries.filters, cancel: cancel, confirm: apply) {
            Form {
                if !edits.staged.isEmpty {
                    Section {
                        Button(T.shared.libraries.clearAll, role: .destructive) { edits.staged = [] }
                            .accessibilityIdentifier("libraries.filters.clear")
                    }
                }
                Section { fields }
            }
            .settingsForm()
        }
    }
    #endif

    /// The library's fields, each a row with its value or summary; a spinner while they are still on their way.
    @ViewBuilder
    private var fields: some View {
        let state = browseState.state
        if state.filtersPending && state.filters.isEmpty {
            ProgressView()
                .frame(maxWidth: .infinity)
                .accessibilityIdentifier("libraries.filters.loading")
        }
        if state.filtersFailed {
            HStack(spacing: 12) {
                Text(T.shared.libraries.filtersLoadFailed)
                    .foregroundStyle(.secondary)
                Spacer()
                ActionButton(title: T.shared.common.retry, id: "libraries.filters.retry", systemImage: "arrow.clockwise", fullWidth: false) {
                    browse.retryFilters()
                }
            }
        }
        ForEach(state.filters, id: \.filter) { field in
            if field.isBoolean {
                BooleanFilterRow(field: field, staged: $edits.staged, id: "libraries.filter.\(field.filter)")
            } else {
                fieldRow(field)
            }
        }
    }

    /// A field that opens its page, its summary beside its title, both bold while it is set.
    @ViewBuilder
    private func fieldRow(_ field: MediaFilter) -> some View {
        let text = Edit.filterFieldSummary(filter: field, clauses: edits.staged, serverId: browse.serverId, libraryKey: browse.libraryKey)
        let title = FilterRowText(text: field.title, set: text != nil)
        let summary = FilterRowText(text: text ?? "", set: text != nil, alignment: .trailing)
        #if os(macOS)
        // A Mac form draws a button as a push button across the row: the row is plain, with a navigation link's chevron.
        Button { page = field } label: {
            LabeledContent {
                HStack(spacing: 6) {
                    summary
                    Image(systemName: "chevron.forward").font(.caption.weight(.semibold)).foregroundStyle(.tertiary)
                }
            } label: {
                title
            }
            .contentShape(Rectangle())
        }
        .formRowButtonStyle()
        .accessibilityIdentifier("libraries.filter.\(field.filter)")
        #else
        NavigationLink {
            FilterFieldPage(browse: browse, field: field, staged: $edits.staged)
        } label: {
            LabeledContent { summary } label: { title }
        }
        .accessibilityIdentifier("libraries.filter.\(field.filter)")
        #endif
    }
}

/// What a filter editor (Libraries', Downloads') has staged, for its presenter (`filterEditor`) to apply as it closes.
@MainActor
@Observable
final class FilterEdits {
    var staged: [LibraryFilter]
    /// The filters as the editor opened, to tell an edit from none.
    @ObservationIgnored private let opened: [LibraryFilter]
    @ObservationIgnored private let apply: ([LibraryFilter]) -> Void

    init(_ filters: [LibraryFilter], apply: @escaping ([LibraryFilter]) -> Void) {
        staged = filters
        opened = filters
        self.apply = apply
    }

    /// The library's: only to the one the editor opened on.
    convenience init(browse: LibraryBrowseStore) {
        let libraryKey = browse.libraryKey
        self.init(browse.state.value.selectedFilters) { browse.applyFilters(filters: $0, libraryKey: libraryKey) }
    }

    func cancel() {
        staged = opened
    }

    fileprivate func commit() {
        if staged != opened { apply(staged) }
    }
}

extension View {
    /// A filter editor (`editor`, with `edits` made as it opens) of `owner`, the library or tab it filters, while
    /// `isPresented`: on the Mac a popover under this view, the Filters capsule; on iPhone and iPad the app's sheet.
    /// However it closes, its edits are applied as it starts to: its content hears that it went (`onDisappear`) only
    /// with the next event on macOS 26, and the list stayed unfiltered until the pointer moved. It closes, its edits
    /// applied to the owner it opened on, when the owner changes or this view goes (a controller's shoulder button
    /// changes the tab under the Mac's popover).
    func filterEditor<Editor: View>(
        isPresented: Binding<Bool>,
        owner: AnyObject?,
        edits: @escaping () -> FilterEdits?,
        @ViewBuilder editor: @escaping (FilterEdits) -> Editor
    ) -> some View {
        modifier(FilterEditorHost(isPresented: isPresented, owner: owner.map(ObjectIdentifier.init), edits: edits, editor: editor))
    }
}

private struct FilterEditorHost<Editor: View>: ViewModifier {
    @Binding var isPresented: Bool
    let owner: ObjectIdentifier?
    let edits: () -> FilterEdits?
    let editor: (FilterEdits) -> Editor

    @State private var open = OpenEdits()

    func body(content: Content) -> some View {
        Group {
            #if os(macOS)
            content.statePresentation($isPresented) { base, shown in
                base.popover(isPresented: shown, arrowEdge: .bottom) { OpenedEditor(edits: edits(), open: open, editor: editor) }
            }
            #else
            content.appSheet(isPresented: $isPresented) { OpenedEditor(edits: edits(), open: open, editor: editor) }
            #endif
        }
        .onChange(of: isPresented) { _, shown in
            if !shown { open.finish() }
        }
        .onChange(of: owner) { close() }
        .onDisappear { close() }
    }

    private func close() {
        open.finish()
        isPresented = false
    }
}

/// The edits of the editor opened last, for `FilterEditorHost` to apply: the editor itself may not hear that it closed.
@MainActor
private final class OpenEdits {
    var edits: FilterEdits?

    /// Applies them, once.
    func finish() {
        edits?.commit()
        edits = nil
    }
}

private struct OpenedEditor<Editor: View>: View {
    let open: OpenEdits
    let editor: (FilterEdits) -> Editor
    /// Made as the editor opens, kept while it is.
    @State private var edits: FilterEdits?

    init(edits: FilterEdits?, open: OpenEdits, editor: @escaping (FilterEdits) -> Editor) {
        self.open = open
        self.editor = editor
        _edits = State(initialValue: edits)
    }

    var body: some View {
        if let edits {
            editor(edits).onAppear { open.edits = edits }
        }
    }
}

/// A yes/no field's row in a filter editor (Libraries', Downloads'): Any, Yes, No (No where the field can be negated),
/// its title and value bold while it is Yes or No (the Mac: its title; the menu's value is the system's). The Mac picks
/// one from a menu; iPhone and iPad step through them on a press, Left and Right step back and forth.
struct BooleanFilterRow: View {
    let field: MediaFilter
    @Binding var staged: [LibraryFilter]
    let id: String

    private typealias Edit = LibraryFilterEditingKt

    var body: some View {
        let value = Edit.booleanFilterState(filters: staged, field: field.filter)
        let states = booleanStates(field)
        let title = FilterRowText(text: field.title, set: value != .any)
        #if os(macOS)
        Picker(selection: Binding(
            get: { value },
            set: { staged = Edit.withBooleanFilter(filters: staged, field: field.filter, state: $0) }
        )) {
            ForEach(states, id: \.self) { Text(booleanLabel($0)).tag($0) }
        } label: {
            title
        }
        .pickerStyle(.menu)
        .accessibilityIdentifier(id)
        #else
        let at = states.firstIndex(of: value) ?? 0
        let step = { (delta: Int) in
            let next = states[(at + delta + states.count) % states.count]
            staged = Edit.withBooleanFilter(filters: staged, field: field.filter, state: next)
        }
        let label = booleanLabel(value)
        Button { step(1) } label: {
            LabeledContent {
                FilterRowText(text: label, set: value != .any, room: states.map(booleanLabel), alignment: .trailing)
            } label: {
                title
            }
        }
        .horizontalSteps(step)
        .accessibilityValue(label)
        .accessibilityIdentifier(id)
        #endif
    }
}

/// A filter row's title or value (Libraries', Downloads'): bold while the filter is `set`, in the room the largest of
/// `room` takes bold (the text itself, a line even while empty; a yes/no field's value: Any, Yes and No), so the row
/// keeps its height as the filter turns. A value (trailing) keeps to one line and gives way to the title, which a long
/// pick never pushes onto a second line.
struct FilterRowText: View {
    let text: String
    let set: Bool
    var room: [String] = []
    var alignment: Alignment = .leading

    var body: some View {
        let value = alignment == .trailing
        ZStack(alignment: alignment) {
            ForEach(room.isEmpty ? [text.isEmpty ? " " : text] : room, id: \.self) { Text($0).bold().hidden() }
            Text(text).bold(set)
        }
        .lineLimit(value ? 1 : nil)
        .layoutPriority(value ? 0 : 1)
    }
}
#endif

#if os(tvOS)
/// Browse's filters on Apple TV: a filter capsule (`libraries.filters`, read as `FilterMenu`'s) that opens the system's
/// menu, each pick applied at once. Clear all first while any is set, then the library's fields, each with its summary
/// (Loading, disabled, while Jellyfin's and Emby's are still on their way, which load beside the items):
/// a yes/no field a submenu of Any, Yes, No; a date a submenu of its windows; a value list, whose values can run to tens
/// of thousands (a large library's actors), and text and numbers, which need typing, their page over the screen
/// (`FilterFieldPage`), applied as it closes: a value list's values load as its page opens and show in its scrolling
/// list. The submenus are `libraries.filter.<field>`, their options `libraries.filter.<field>.option.<i>`; Loading is
/// `libraries.filters.loading`.
struct LibraryFiltersMenu: View {
    let browse: LibraryBrowseStore
    let state: BrowseUiState

    /// The field whose page shows.
    @State private var page: MediaFilter?

    private typealias Edit = LibraryFilterEditingKt

    var body: some View {
        let chip = FilterChip(name: T.shared.libraries.filters, text: state.filtersLabel, narrowed: state.filtersActive)
        Menu {
            if !state.selectedFilters.isEmpty {
                Section {
                    Button(T.shared.libraries.clearAll, role: .destructive) { apply([]) }
                        .accessibilityIdentifier("libraries.filters.clear")
                }
            }
            if state.filtersPending && state.filters.isEmpty {
                // Never an empty menu: the capsule shows from the start, and a menu with nothing in it doesn't open.
                Button(T.shared.common.loading) {}
                    .disabled(true)
                    .accessibilityIdentifier("libraries.filters.loading")
            }
            if state.filtersFailed {
                Section(T.shared.libraries.filtersLoadFailed) {
                    Button(T.shared.common.retry, systemImage: "arrow.clockwise") { browse.retryFilters() }
                        .accessibilityIdentifier("libraries.filters.retry")
                }
            }
            ForEach(state.filters, id: \.filter) { field in
                entry(field)
            }
        } label: {
            FilterCapsule(text: chip.text, symbol: "line.3.horizontal.decrease").glassLabel()
        }
        .menuStyle(.button)
        .menuIndicator(.hidden)
        .roundGlassControl(.capsule, menu: true)
        .fixedSize()
        .accessibilityLabel(chip.spoken)
        .accessibilityAddTraits(chip.narrowed ? .isSelected : [])
        .accessibilityIdentifier("libraries.filters")
        .appSheet(isPresented: Binding(get: { page != nil }, set: { if !$0 { page = nil } })) {
            if let page { FilterPageCover(browse: browse, field: page) }
        }
    }

    @ViewBuilder
    private func entry(_ field: MediaFilter) -> some View {
        let id = "libraries.filter.\(field.filter)"
        let label = Text(field.title)
        let summary = Edit.filterFieldSummary(
            filter: field, clauses: state.selectedFilters, serverId: browse.serverId, libraryKey: browse.libraryKey
        ).map { Text($0) }
        switch field.editorKind {
        case .toggle:
            let value = Edit.booleanFilterState(filters: state.selectedFilters, field: field.filter)
            let states = booleanStates(field)
            Menu {
                FilterMenuOptions(options: states.map { FilterOption(label: booleanLabel($0), selected: $0 == value) }, id: id) {
                    apply(Edit.withBooleanFilter(filters: current, field: field.filter, state: states[$0]))
                }
            } label: {
                label
                Text(booleanLabel(value))
            }
            .accessibilityIdentifier(id)
        case .date:
            let clause = state.selectedFilters.first { $0.field == field.filter }
            let windows = [false, true].flatMap { older in Edit.RELATIVE_DATE_WINDOWS.map { (window: $0, older: older) } }
            let options = [FilterOption(label: T.shared.libraries.all, selected: clause == nil)] + windows.map { window in
                FilterOption(
                    label: Edit.relativeDateLabel(value: window.window, older: window.older),
                    selected: clause?.op == (window.older ? LibraryFilterOperator.atMost : .atLeast) && clause?.values.first == window.window
                )
            }
            Menu {
                FilterMenuOptions(options: options, id: id) { index in
                    let window = index == 0 ? nil : windows[index - 1]
                    apply(Edit.withDateWindow(filters: current, field: field.filter, window: window?.window, older: window?.older ?? false))
                }
            } label: {
                label
                summary
            }
            .accessibilityIdentifier(id)
        default:
            Button { page = field } label: {
                label
                summary
            }
            .accessibilityIdentifier(id)
        }
    }

    /// The filters as they are now, which a pick edits: the state shown may be a moment behind a pick before it.
    private var current: [LibraryFilter] { browse.state.value.selectedFilters }

    private func apply(_ filters: [LibraryFilter]) {
        browse.applyFilters(filters: filters, libraryKey: browse.libraryKey)
    }
}

/// A value list's, a text or number field's page over the screen (`LibraryFiltersMenu`): its edits staged, applied as it
/// closes (the remote's Menu), only when they changed.
private struct FilterPageCover: View {
    let browse: LibraryBrowseStore
    let field: MediaFilter

    @State private var staged: [LibraryFilter]
    private let libraryKey: String

    init(browse: LibraryBrowseStore, field: MediaFilter) {
        self.browse = browse
        self.field = field
        libraryKey = browse.libraryKey
        _staged = State(initialValue: browse.state.value.selectedFilters)
    }

    var body: some View {
        NavigationStack {
            FilterFieldPage(browse: browse, field: field, staged: $staged)
        }
        .onDisappear { browse.applyFilters(filters: staged, libraryKey: libraryKey) }
    }
}
#endif

/// The states a yes/no field picks from: Any, Yes, and No where the field can be negated.
private func booleanStates(_ field: MediaFilter) -> [BooleanFilterState] {
    field.supportsExclusion ? [.any, .yes, .no] : [.any, .yes]
}

private func booleanLabel(_ state: BooleanFilterState) -> String {
    state == .yes ? T.shared.libraries.advancedFilters.yes
        : state == .no ? T.shared.libraries.advancedFilters.no : T.shared.libraries.advancedFilters.any
}

/// A field's page: values, a date window, or text and numbers.
private struct FilterFieldPage: View {
    let browse: LibraryBrowseStore
    let field: MediaFilter
    @Binding var staged: [LibraryFilter]

    var body: some View {
        Form {
            switch field.editorKind {
            case .valueList: ValuesPage(browse: browse, field: field, staged: $staged)
            case .date: DatePage(field: field, staged: $staged)
            default: TextValuePage(field: field, staged: $staged)
            }
        }
        .settingsForm()
        .pageTitle(field.title)
    }
}

/// A row that picks one of a page's choices: its label, a check while it is the one picked. Plain on the Mac, whose
/// form draws a button as a push button across the row.
struct ChoiceRow: View {
    let label: String
    let selected: Bool
    let id: String
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack {
                Text(label).foregroundStyle(.primary)
                Spacer(minLength: 8)
                if selected {
                    Image(systemName: "checkmark")
                        #if !os(tvOS)
                        .foregroundStyle(Palette.primary)
                        #else
                        // The row's own colour, as Settings' lists check theirs: dark on the focused row's white.
                        .foregroundStyle(.primary)
                        #endif
                }
            }
            .contentShape(Rectangle())
        }
        .formRowButtonStyle()
        .accessibilityAddTraits(selected ? .isSelected : [])
        .accessibilityIdentifier(id)
    }
}

/// The head of a value list's page: All, checked while no value is picked, and Include or Exclude where the field can be
/// negated.
struct ValueScopeSection: View {
    let field: MediaFilter
    /// Include or Exclude's label.
    let title: String
    @Binding var staged: [LibraryFilter]
    let allId: String
    let excludeId: String

    private typealias Edit = LibraryFilterEditingKt

    var body: some View {
        Section {
            ChoiceRow(label: T.shared.libraries.all, selected: Edit.selectedFilterValues(filters: staged, field: field.filter).isEmpty, id: allId) {
                staged = staged.filter { $0.field != field.filter }
            }
            if field.supportsExclusion {
                Picker(title, selection: Binding(
                    get: { Edit.isFilterExcluded(filters: staged, field: field.filter) },
                    set: { staged = Edit.withFilterExcluded(filters: staged, field: field.filter, exclude: $0) }
                )) {
                    Text(T.shared.libraries.advancedFilters.include).tag(false)
                    Text(T.shared.libraries.advancedFilters.exclude).tag(true)
                }
                .horizontalSteps { staged = Edit.withFilterExcluded(filters: staged, field: field.filter, exclude: $0 > 0) }
                .accessibilityIdentifier(excludeId)
            }
        }
    }
}

/// A value list: All, Include or Exclude where the field can be negated, then the values, each checked while picked
/// (a search over them past 15). A list can run to tens of thousands of values (a large library's actors), which no
/// form lays out in time, so at most `shownMost` of the values the search matches show, the picked ones always, and a
/// line under them says how many more the search finds.
private struct ValuesPage: View {
    let browse: LibraryBrowseStore
    let field: MediaFilter
    @Binding var staged: [LibraryFilter]

    /// The values with the ids they are picked by, once loaded.
    @State private var values: [(value: MediaFilterValue, id: String)]?
    @State private var failed = false
    @State private var query = ""

    private static let shownMost = 200

    private typealias Edit = LibraryFilterEditingKt

    var body: some View {
        let selected = Edit.selectedFilterValues(filters: staged, field: field.filter)
        let excluded = Edit.isFilterExcluded(filters: staged, field: field.filter)
        ValueScopeSection(
            field: field, title: T.shared.libraries.filters, staged: $staged, allId: "libraries.value.all", excludeId: "libraries.exclude"
        )
        Section {
            if failed {
                Button(T.shared.errors.unableToLoad(context: field.title)) { failed = false }
                    .accessibilityIdentifier("libraries.values.retry")
            } else if let values {
                if values.count > 15 {
                    TextField(T.shared.libraries.advancedFilters.searchValues, text: $query)
                        .formFieldRow()
                }
                let matching = values.filter { Edit.filterValueMatches(title: $0.value.title, typed: query) }
                let shown = matching.count <= Self.shownMost ? matching
                    : Array(matching.prefix(Self.shownMost)) + matching.dropFirst(Self.shownMost).filter { selected.contains($0.id) }
                if shown.isEmpty { Text(T.shared.libraries.advancedFilters.noValues).mutedForeground() }
                ForEach(shown, id: \.value.key) { entry in
                    ChoiceRow(label: entry.value.title, selected: selected.contains(entry.id), id: "libraries.value.\(entry.value.title)") {
                        staged = Edit.toggleFilterValue(filters: staged, field: field.filter, value: entry.id, exclude: excluded)
                    }
                }
                if matching.count > shown.count {
                    Text(T.shared.libraries.advancedFilters.moreValues(n: Int32(matching.count - shown.count)))
                        .mutedForeground()
                        .accessibilityIdentifier("libraries.values.more")
                }
            } else {
                ProgressView().frame(maxWidth: .infinity).task { await load() }
            }
        }
    }

    private func load() async {
        // The Kotlin store and filter aren't Sendable; `filterValues` runs on the main thread, so they stay there.
        nonisolated(unsafe) let browse = browse
        nonisolated(unsafe) let field = field
        do {
            values = try await browse.filterValues(filter: field).map { ($0, browse.valueId(filter: field, value: $0)) }
        } catch {
            failed = true
        }
    }
}

/// A date: All, the last 7/30/90 days and year, then older than each.
private struct DatePage: View {
    let field: MediaFilter
    @Binding var staged: [LibraryFilter]

    private typealias Edit = LibraryFilterEditingKt

    var body: some View {
        let clause = staged.first { $0.field == field.filter }
        Section {
            ChoiceRow(label: T.shared.libraries.all, selected: clause == nil, id: "libraries.date.all") {
                staged = Edit.withDateWindow(filters: staged, field: field.filter, window: nil, older: false)
            }
        }
        ForEach([false, true], id: \.self) { older in
            Section {
                ForEach(Edit.RELATIVE_DATE_WINDOWS, id: \.self) { window in
                    let op: LibraryFilterOperator = older ? .atMost : .atLeast
                    ChoiceRow(
                        label: Edit.relativeDateLabel(value: window, older: older),
                        selected: clause?.op == op && clause?.values.first == window,
                        id: "libraries.date.\(window).\(older)"
                    ) {
                        staged = Edit.withDateWindow(filters: staged, field: field.filter, window: window, older: older)
                    }
                }
            }
        }
    }
}

/// Text and numbers: All, the text (a range of numbers, in its unit), then the match modes the field supports.
private struct TextValuePage: View {
    let field: MediaFilter
    @Binding var staged: [LibraryFilter]

    @State private var text: String
    @State private var from = ""
    @State private var to = ""
    @State private var picked: LibraryFilterOperator?

    private typealias Edit = LibraryFilterEditingKt

    /// Opens on the field's staged text and match mode.
    init(field: MediaFilter, staged: Binding<[LibraryFilter]>) {
        self.field = field
        _staged = staged
        let clause = staged.wrappedValue.first { $0.field == field.filter }
        _text = State(initialValue: clause?.values.first ?? "")
        _picked = State(initialValue: clause?.op)
    }

    var body: some View {
        let mode = picked ?? Edit.textMatchModes(filter: field).first!
        let clause = staged.first { $0.field == field.filter }
        Section {
            ChoiceRow(label: T.shared.libraries.all, selected: clause == nil, id: "libraries.text.all") {
                text = ""
                from = ""
                to = ""
                staged = staged.filter { $0.field != field.filter }
            }
        }
        if field.editorKind == .number {
            Section {
                numberField(T.shared.libraries.advancedFilters.from, text: $from, id: "libraries.range.from")
                numberField(T.shared.libraries.advancedFilters.to, text: $to, id: "libraries.range.to")
            }
            .onAppear {
                from = bound(.atLeast)
                to = bound(.atMost)
            }
        } else {
            Section {
                TextField(T.shared.libraries.advancedFilters.textHint, text: $text)
                    .onChange(of: text) { staged = Edit.withTextMatch(filters: staged, field: field.filter, text: text, op: mode) }
                    .formFieldRow()
            }
            Section {
                ForEach(Edit.textMatchModes(filter: field), id: \.self) { op in
                    ChoiceRow(label: Edit.textMatchLabel(op: op), selected: op == mode, id: "libraries.match.\(op.id)") {
                        picked = op
                        staged = Edit.withTextMatch(filters: staged, field: field.filter, text: text, op: op)
                    }
                }
            }
        }
    }

    /// The stored bound shown back in the unit it was typed in; empty when unset.
    private func bound(_ op: LibraryFilterOperator) -> String {
        Edit.numberBound(filters: staged, field: field.filter, op: op, unit: field.unit).map { "\($0.int64Value)" } ?? ""
    }

    private func numberField(_ label: String, text: Binding<String>, id: String) -> some View {
        LabeledContent(label) {
            HStack {
                TextField(label, text: text)
                    #if os(iOS)
                    .keyboardType(.numberPad)
                    #endif
                    .multilineTextAlignment(.trailing)
                    .accessibilityIdentifier(id)
                    .onChange(of: text.wrappedValue) {
                        // Digits only on every platform: a hardware keyboard or the tvOS one types anything.
                        let digits = text.wrappedValue.filter(\.isASCII).filter(\.isNumber)
                        if digits != text.wrappedValue {
                            text.wrappedValue = digits
                            return
                        }
                        staged = Edit.withNumberRange(
                            filters: staged, field: field.filter, from: Int64(from).map { KotlinLong(value: $0) },
                            to: Int64(to).map { KotlinLong(value: $0) }, unit: field.unit
                        )
                    }
                if let suffix = field.unit.suffix { Text(suffix).mutedForeground() }
            }
        }
    }
}

extension View {
    /// Left and Right on this focused row as `step(-1)` and `step(1)`: the remote's moves on Apple TV, the arrow keys
    /// elsewhere.
    func horizontalSteps(_ step: @escaping (Int) -> Void) -> some View {
        #if os(tvOS)
        onMoveCommand { direction in
            if direction == .left { step(-1) } else if direction == .right { step(1) }
        }
        #else
        onKeyPress(.leftArrow) {
            step(-1)
            return .handled
        }
        .onKeyPress(.rightArrow) {
            step(1)
            return .handled
        }
        #endif
    }
}

#if os(macOS)
/// The accessibility identifiers of a `FiltersPopover`: the popover, its Clear all, its Back.
struct FiltersPopoverIds {
    let sheet: String
    let clear: String
    let back: String
}

/// A Mac filter editor (Libraries', Downloads'): a popover from its Filters capsule, titled Filters with Clear all at
/// the title's trailing end; while a field's page shows (`pageTitle`), Back and the page's title instead. Escape steps
/// back from a page, then closes (`onClose`); a click outside closes it too. `content` is the fields' form or the page.
/// A form as tall as its rows up to the most a settings sheet's takes (`SheetHeightFromForm`, macOS 15 and later),
/// else a fixed height, as wide as a settings sheet's narrowest form column.
struct FiltersPopover<Content: View>: View {
    let pageTitle: String?
    let ids: FiltersPopoverIds
    let canClear: Bool
    let onClear: () -> Void
    let onBack: () -> Void
    let onClose: () -> Void
    @ViewBuilder let content: () -> Content

    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 8) {
                if let pageTitle {
                    Button(T.shared.common.back, systemImage: "chevron.backward", action: onBack)
                        .labelStyle(.iconOnly)
                        .buttonStyle(.borderless)
                        .accessibilityIdentifier(ids.back)
                    Text(pageTitle).font(.headline).lineLimit(1)
                    Spacer(minLength: 8)
                } else {
                    Text(T.shared.libraries.filters).font(.headline)
                    Spacer(minLength: 8)
                    Button(T.shared.libraries.clearAll, action: onClear)
                        .buttonStyle(.borderless)
                        .disabled(!canClear)
                        .accessibilityIdentifier(ids.clear)
                }
            }
            .padding(.horizontal, 20)
            .padding(.top, 14)
            content()
        }
        .frame(width: 380, height: Self.formSetsHeight ? nil : SheetSize.formMaxHeight)
        .environment(\.isInSheet, true)
        .environment(\.formSetsSheetHeight, Self.formSetsHeight)
        .background(PopoverEscape { if pageTitle != nil { onBack() } else { onClose() } })
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier(ids.sheet)
    }

    private static var formSetsHeight: Bool {
        if #available(macOS 15, *) { return true }
        return false
    }
}

/// Makes the popover it is in the key window as it shows, `action` taking its Escape (where no text field has the
/// keyboard). A popover's panel becomes key only for a text field, so Escape went to the window under it, whose Back
/// left the screen, rather than closing the popover.
private struct PopoverEscape: NSViewRepresentable {
    let action: () -> Void

    func makeNSView(context: Context) -> EscapeView { EscapeView() }

    func updateNSView(_ view: EscapeView, context: Context) {
        view.action = action
    }

    final class EscapeView: NSView {
        var action: (() -> Void)?

        override var acceptsFirstResponder: Bool { true }

        override func viewDidMoveToWindow() {
            super.viewDidMoveToWindow()
            // Once the popover has ordered its panel in.
            Task { [weak self] in
                guard let self, let window else { return }
                window.makeKey()
                window.makeFirstResponder(self)
            }
        }

        override func cancelOperation(_ sender: Any?) {
            action?()
        }

        override func keyDown(with event: NSEvent) {
            if event.keyCode == 53 { action?() } else { super.keyDown(with: event) }
        }
    }
}
#endif
