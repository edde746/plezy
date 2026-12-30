import SwiftUI
import PlezyKit

/// The sort control of every page that sorts (Libraries' Browse, a hub's View all, an Explore shelf's View all), from
/// its `SortMenu`: a capsule naming the order shown after the sort's symbol (Sort while none is shown), heard as the
/// menu's spoken label ("Sort By: Title, Ascending"), selected while a sort is picked; on a phone its symbol alone, as
/// in a header row. Its options are the menu's rows (`SortMenu.filterOptions`): Clear while a sort is picked, Ascending
/// and Descending, then under Sort By the orders. On iPhone they open in a native menu (`FilterMenu`), as the library's
/// Sort By submenu does (`BrowseOptionsEntries`), the system's menu scrolling to every order; on iPad in a popover list
/// (`SortOptionsList`), which keeps every order in reach however many a library has where a menu would cut them off;
/// on the Mac and Apple TV in a native menu. `id` is its accessibility identifier, each option's `<id>.option.<i>`;
/// `onPick` takes a row's index.
struct SortControl: View {
    let menu: SortMenu
    /// Its turn to show its symbol alone in a row that gives way a filter at a time (`FilterMenu.rank`).
    var rank: Int?
    let id: String
    let onPick: (Int32) -> Void

    @Environment(\.formFactor) private var formFactor
    @Environment(\.compactFilters) private var compact
    #if os(iOS)
    @State private var sorting = false
    #endif

    var body: some View {
        control.environment(\.compactFilters, compact || formFactor == .compact)
    }

    @ViewBuilder
    private var control: some View {
        #if os(iOS)
        if formFactor == .compact {
            menuControl
        } else {
            FilterButton(chip: menu.chip, symbol: SortMenu.symbol, fills: false, rank: rank, id: id) { sorting = true }
                .statePresentation($sorting) { base, shown in
                    base.popover(isPresented: shown) {
                        SortOptionsList(options: menu.filterOptions(), id: id) { index in
                            sorting = false
                            onPick(Int32(index))
                        }
                    }
                }
        }
        #else
        menuControl
        #endif
    }

    private var menuControl: some View {
        FilterMenu(chip: menu.chip, symbol: SortMenu.symbol, options: menu.filterOptions(), rank: rank, id: id) { onPick(Int32($0)) }
    }
}

extension SortMenu {
    /// The sort's, whatever the order: a lone up or down arrow reads as upload or download. The menu checks the direction.
    static let symbol = "arrow.up.arrow.down"

    var chip: FilterChip {
        FilterChip(name: T.shared.libraries.sortBy, text: label, spoken: spoken, narrowed: sort != nil)
    }

    /// The rows as a filter's options: each its label, its check, its group's heading and its symbol (Clear's,
    /// a direction's). `sortByHeading` false, in a submenu that is named Sort By already, the orders follow a divider
    /// alone.
    func filterOptions(sortByHeading: Bool = true) -> [FilterOption] {
        rows.map { row in
            let heading = !sortByHeading && row.heading == T.shared.libraries.sortBy ? "" : row.heading
            return FilterOption(label: row.label, selected: row.selected, heading: heading, symbol: row.icon?.systemImage)
        }
    }
}

#if os(iOS)
/// A sort's options on iPad, in a popover from the sort's capsule rather than a
/// menu: rows as tall as their content, which scroll where the screen is shorter, so every option stays in reach however
/// many sorts the library has; a system menu shows about 13 rows and cuts off the rest with no way to scroll to them.
/// Each row reads as the menu's option (`FilterMenuOptions`): a check while selected, its symbol where it has one, the
/// same identifiers, a group after a divider under its heading; a pick closes it.
private struct SortOptionsList: View {
    let options: [FilterOption]
    let id: String
    let onSelect: (Int) -> Void

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                ForEach(options.indices, id: \.self) { index in
                    let heading = options[index].heading
                    if index > 0 { Divider().padding(.leading, heading == nil ? 48 : 0) }
                    if let heading, !heading.isEmpty {
                        Text(heading)
                            .font(.footnote)
                            .mutedForeground()
                            .padding(.leading, 48)
                            .padding(.top, 12)
                            .padding(.bottom, 4)
                            .accessibilityAddTraits(.isHeader)
                    }
                    row(index)
                }
            }
            .padding(.vertical, 6)
        }
        .frame(width: 300)
        .presentationCompactAdaptation(.popover)
    }

    private func row(_ index: Int) -> some View {
        let option = options[index]
        return Button {
            onSelect(index)
        } label: {
            HStack(spacing: 12) {
                Image(systemName: "checkmark")
                    .font(.body.weight(.semibold))
                    .opacity(option.selected ? 1 : 0)
                    .accessibilityHidden(true)
                Text(option.label)
                Spacer(minLength: 8)
                if let symbol = option.symbol {
                    Image(systemName: symbol).accessibilityHidden(true)
                }
            }
            .padding(.horizontal, 16)
            .frame(minHeight: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(option.selected ? .isSelected : [])
        .accessibilityIdentifier(option.identifier(id, index))
    }
}
#endif
