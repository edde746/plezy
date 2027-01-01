import SwiftUI
import PlezyKit

#if os(tvOS)
/// The Apple TV's panels, where the system player (AVKit) puts their equivalents. A menu (Subtitles, Audio, Options)
/// opens as AVKit's transport-bar menus do: a glass card above its button, its trailing edge on the button's
/// (`PlayerOverlay` places it), the menu's name at its top, then its rows (a check on the current one), and in the track
/// menus Search subtitles and the delay after a divider, the audio menu's settings after its delay (as
/// the options list theirs). A track takes effect and closes the menu, as a pick from a menu does; a held Select
/// on a subtitle row shows that track as the second subtitle, or removes
/// it, and the menu stays open, the second's row carrying the "2" badge (`PlayerMenuContent.Entry.hold`). The
/// subtitle search and a delay open in place, and Menu goes back to the tracks. The Options menu (Settings) lists the player's
/// options, the diagnostic and development ones last under Advanced: an option with a page opens its choices beside the
/// options, to their left, as a tvOS context menu's submenu opens, the options staying with its row marked (a pick
/// closes the menu, Menu goes back to the options: the version and quality in two groups, the sleep timer under its
/// banner); the file info opens in place; a switch flips where it is (the playback info's among them); watch together's
/// row opens the room panel in place (`WatchTVSessionPanel`; Menu closes the menu from there). The audio settings'
/// pages open beside their list the same way.
///
/// The chapters and the queue open as AVKit's info panel: their tabs over a glass card across the bottom (their
/// thumbnails in a row, the current one first in view), the transport bar out of the way (`TVControls` hides). Down from
/// the timeline, or a swipe down, opens it on its first tab; moving along the tabs switches them; Up from the tabs or
/// Menu closes it. Focus stays inside while either is open (`TVControls` steps aside), and goes back to what opened it as
/// it closes, as AVKit's does: the menu's button, the timeline for the tabs (`PlayerFocus.panelOpener`).
struct PlayerTVPanel: View {
    let tab: PlayerPanelTab
    let state: PlayerUiState
    let store: PlayerStore
    let focus: FocusState<PlayerFocus?>.Binding

    /// AVKit's menus are 450 pt across; the options' rows hold a symbol, a label and a value, so a little wider.
    static let menuWidth: CGFloat = 520
    /// The file info's card, which holds two columns of fields.
    static let fileInfoWidth: CGFloat = 1100
    var body: some View {
        if tab.isPanelTab {
            tabs
        } else if let menu = state.menu {
            // A list's page opens beside the list it came from, to its left, as a tvOS context menu's submenu does:
            // the list stays where it was, its row for the page marked, and Menu goes back to it. Each card keeps its
            // identity across the change, so the list keeps its scroll.
            let opener = Self.opener(of: menu)
            HStack(alignment: .bottom, spacing: 24) {
                ForEach([menu] + (opener.map { [$0] } ?? []), id: \.self) { card in
                    MenuCard(menu: card, opened: card == menu ? nil : menu, state: state, store: store, focus: focus)
                }
            }
        }
    }

    /// The list a page opens beside (`body`): the menu Back returns to, for a page of choices or a control. The
    /// file info, the subtitle search and the room's panel take the card's place instead: they're no menus.
    static func opener(of menu: PlayerMenu) -> PlayerMenu? {
        guard let back = menu.back, ![PlayerMenu.fileInfo, .subtitleSearch, .watchTogether].contains(menu) else { return nil }
        return back
    }

    // MARK: The tabs across the bottom

    /// The tabs there are: the chapters and the queue where the video has them.
    static func tabs(_ state: PlayerUiState) -> [PlayerPanelTab] {
        var tabs = [PlayerPanelTab]()
        if !state.chapters.isEmpty { tabs.append(.chapters) }
        if !state.queue.isEmpty { tabs.append(.queue) }
        return tabs
    }

    /// Opens the panel across the bottom on `tab` (the chapters or the queue), or switches it there.
    static func open(_ tab: PlayerPanelTab, state: PlayerUiState, store: PlayerStore) {
        store.dispatch(command: PlayerCommandOpenMenu(menu: tab == .chapters ? .chapters : .queue))
    }

    private var tabs: some View {
        let shape = RoundedRectangle(cornerRadius: 40, style: .continuous)
        return VStack(alignment: .leading, spacing: 28) {
            HStack(spacing: 16) {
                ForEach(Self.tabs(state), id: \.self) { tab in
                    Button(label(tab)) {}
                        .buttonStyle(PanelTabStyle(selected: tab == self.tab))
                        .focused(focus, equals: .panelTab(tab))
                        // Up from the tab's content lands on the tab shown, not on whichever lies above: the others
                        // take focus only from along the tabs.
                        .disabled(!focusOnTabs && tab != self.tab)
                        .onMoveCommand { if $0 == .up { close() } }
                        .accessibilityAddTraits(tab == self.tab ? .isSelected : [])
                        .accessibilityIdentifier("player.panel.\(tab.identifier)")
                }
            }
            // Across the panel's width, so Up from a card far to the right of the tabs still reaches them.
            .frame(maxWidth: .infinity, alignment: .leading)
            .focusSection()
            Group {
                switch tab {
                case .chapters:
                    PanelItems(items: state.chapters.map(PanelItems.Item.init), playing: !state.paused, focus: focus) { index in
                        if let command = state.chapters[index].command { store.dispatch(command: command) }
                    }
                    .accessibilityIdentifier("player.chapters.panel")
                default:
                    PanelItems(items: state.queue.map(PanelItems.Item.init), playing: !state.paused, focus: focus) { index in
                        store.dispatch(command: PlayerCommandPlayQueueItem(key: state.queue[index].key))
                    }
                    .accessibilityIdentifier("player.queue.panel")
                }
            }
            .frame(width: PlayerMetrics.panelWidth, alignment: .leading)
            .clipShape(shape)
            // Its small text reads over a darker glass, whatever the video under it shows.
            .background(Color.black.opacity(0.45), in: shape)
            .playerGlass(in: shape)
        }
        // Moving along the tabs switches them, as AVKit's do.
        .onChange(of: focus.wrappedValue) { _, focused in
            if case .panelTab(let tab) = focused, tab != self.tab { Self.open(tab, state: state, store: store) }
        }
    }

    /// Focus is on one of the tabs.
    private var focusOnTabs: Bool {
        if case .panelTab = focus.wrappedValue { true } else { false }
    }

    private func label(_ tab: PlayerPanelTab) -> String {
        tab == .chapters ? T.shared.videoControls.chapters : T.shared.videoControls.queue
    }

    /// Up from the tabs closes the panel.
    private func close() {
        store.dispatch(command: PlayerCommandCloseMenu.shared)
    }
}

/// One menu's card (`PlayerTVPanel`): its name at the top, then its rows. `opened` names the page open beside it: the
/// card is then the list that page came from, kept in view with its row for the page marked, and nothing on it takes
/// focus until Menu goes back to it.
private struct MenuCard: View {
    let menu: PlayerMenu
    let opened: PlayerMenu?
    let state: PlayerUiState
    let store: PlayerStore
    let focus: FocusState<PlayerFocus?>.Binding
    @State private var rowsHeight: CGFloat?
    /// How far the card's rows have scrolled, back to 0 as a page opens (`rows`).
    @State private var rowsOffset: CGFloat = 0
    /// The room panel's pages open over its first one.
    @State private var roomPages: [WatchPage] = []

    /// The options listed last, under Advanced: the diagnostics and the development build's.
    private static let advanced: [PlayerOptionId] = [.playbackInfo, .fileInfo, .dolbyVisionConversion, .httpStatus]

    private var backdrop: Bool { opened != nil }

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: 40, style: .continuous)
        // The first row's focus lift keeps clear of the title.
        VStack(alignment: .leading, spacing: 16) {
            Text(state.menuTitle(menu: menu))
                .font(.callout.weight(.semibold))
                .foregroundStyle(Palette.onVideoSecondary)
                .lineLimit(1)
                .padding(.horizontal, 32)
            content
                .disabled(backdrop)
                .environment(\.panelBackdrop, backdrop)
                // The system's own text colour, the same white: on its buttons and fields (the subtitle search's, the
                // room's) focus turns it dark on their white platter, which the player's fixed white vanishes into.
                .foregroundStyle(Color.primary, Palette.onVideoSecondary)
        }
        .padding(.vertical, 24)
        .frame(width: menu == .fileInfo ? PlayerTVPanel.fileInfoWidth : PlayerTVPanel.menuWidth)
        // The file info's small text and tonal cards read over a darker glass, as the panel's do, whatever the
        // video under it shows.
        .background(menu == .fileInfo ? Color.black.opacity(0.45) : .clear, in: shape)
        .playerGlass(in: shape)
        .focusSection()
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier(backdrop ? "player.menu.parent" : "player.menu")
        .onChange(of: menu) { rowsOffset = 0 }
        .onChange(of: roomPages) { rowsOffset = 0 }
    }

    @ViewBuilder
    private var content: some View {
        switch menu {
        case .subtitleDelay:
            DelayControl(delay: state.subtitleDelay, store: store, focus: focus)
        case .audioDelay:
            DelayControl(delay: state.audioDelay, store: store, focus: focus)
        case .customSpeed:
            CustomSpeedControl(speed: state.customSpeed, store: store, focus: focus)
        case .options:
            // The development and diagnostic options last, under their own header.
            let options = state.menuOptions
            let advanced = options.filter { Self.advanced.contains($0.id) }
            rows {
                ForEach(Array(options.filter { !Self.advanced.contains($0.id) }.enumerated()), id: \.offset) { _, option in
                    optionRow(option)
                }
                if !advanced.isEmpty {
                    groupHeader(T.shared.settings.advanced)
                    ForEach(Array(advanced.enumerated()), id: \.offset) { _, option in
                        optionRow(option)
                    }
                }
            }
        case .watchTogether:
            if let watch = state.watch {
                rows { WatchTVSessionPanel(watch: watch, store: store, focus: focus, pages: $roomPages) }
                    // Each page opens scrolled to its top.
                    .id(roomPages)
            }
        case .versions:
            if let versions = state.versions {
                let picks = (versions.showsVersions ? versions.versions : []) + versions.qualities
                rows {
                    if versions.showsVersions {
                        groupHeader(T.shared.videoControls.versionColumnHeader)
                        choiceRows(PlayerMenuContent.choices(versions.versions, store: store), offset: 0)
                    }
                    if !versions.qualities.isEmpty {
                        groupHeader(T.shared.videoControls.qualityColumnHeader)
                        choiceRows(PlayerMenuContent.choices(versions.qualities, store: store), offset: picks.count - versions.qualities.count)
                    }
                }
            }
        case .sleepTimer:
            let entries = PlayerMenuContent(.sleepTimer, state: state, store: store).entries
            let (stopAt, durations) = PlayerMenuContent.sleepGroups(entries)
            rows {
                if let banner = state.sleepTimer {
                    Text(banner.text)
                        .font(.callout)
                        .padding(.horizontal, 20)
                        .accessibilityIdentifier("player.sleep.active")
                    if let extend = banner.extend {
                        PanelRow(label: extend, detail: nil, symbol: "plus", chevron: false, selected: false) {
                            store.dispatch(command: PlayerCommandExtendSleepTimer.shared)
                        }
                        .accessibilityIdentifier("player.sleep.extend")
                    }
                    Divider().padding(.vertical, 8)
                }
                groupHeader(T.shared.videoControls.sleepTimerStopAtHeader)
                choiceRows(stopAt, offset: 0)
                groupHeader(T.shared.videoControls.sleepTimerDurationHeader)
                choiceRows(durations, offset: stopAt.count)
            }
        case .subtitleSearch:
            if let search = state.subtitleSearch {
                rows { SubtitleSearchRows(search: search, store: store, focus: focus) }
            }
        case .fileInfo:
            if let info = state.fileInfo, !info.loading {
                if let error = info.error {
                    Text(error).foregroundStyle(.secondary).padding(32)
                } else if let file = info.info {
                    FileInfoContent(info: file, title: info.title, probe: "player.fileInfo", first: PanelFocus(focus: focus, value: .menuItem(0)))
                        .frame(maxHeight: 760)
                        // The cards scrolled past the title or the foot fade out there, within the content's own margins.
                        .mask {
                            VStack(spacing: 0) {
                                LinearGradient(colors: [.clear, .black], startPoint: .top, endPoint: .bottom).frame(height: 18)
                                Color.black
                                LinearGradient(colors: [.black, .clear], startPoint: .top, endPoint: .bottom).frame(height: 40)
                            }
                        }
                }
            } else {
                ProgressView().frame(maxWidth: .infinity).padding(32)
            }
        default:
            let content = PlayerMenuContent(menu, state: state, store: store)
            rows {
                choiceRows(content.entries, offset: 0)
                if content.search || content.delay != nil {
                    Divider().padding(.vertical, 8)
                }
                if content.search {
                    PanelRow(label: InterfaceLocale.shared.menuTitle(text: T.shared.videoControls.searchSubtitles), detail: nil, symbol: "magnifyingglass", chevron: false, selected: false) {
                        store.dispatch(command: PlayerCommandOpenMenu(menu: .subtitleSearch))
                    }
                    .accessibilityIdentifier("player.menu.search")
                }
                if let delay = content.delay {
                    PanelRow(label: InterfaceLocale.shared.menuTitle(text: delay.title), detail: nil, value: delay.label, symbol: "timer", selected: false) {
                        store.dispatch(command: PlayerCommandOpenMenu(menu: delay.menu))
                    }
                    .focused(focus, equals: .delayEntry, unless: backdrop)
                    .accessibilityIdentifier("player.menu.delay")
                }
                if menu == .audio {
                    ForEach(Array(state.audioOptions.enumerated()), id: \.offset) { _, option in
                        optionRow(option)
                    }
                }
            }
            // Each page's rows are its own: a page opens scrolled to its top, and focus set on its row lands on a new
            // row (a row kept from the page before, relabelled, looked focused while no element reported focus).
            .id(menu)
        }
    }

    /// A card's rows, in from its edges as AVKit's menus have them: the card as tall as its rows (`rowsHeight`, as they
    /// last measured), scrolling past `maxRowsHeight`; a scroll view alone takes the whole of it, a tall card round two
    /// rows. The first row sits `restInset` in from the card's title, and the last, where the rows fit, as far from its
    /// foot, with no fade. Rows that scroll end `scrollEdge` in, and those scrolled past the top or the bottom fade out
    /// over as much, starting 8 pt under the card's title, as far as they have scrolled, and ending in the card's bottom
    /// padding. Under the title the outer `titleClear` of it shows nothing, so no line scrolled half past it reads as
    /// cut there; at the foot, while rows follow (the rows' height past the scrolled offset and the card), the fade runs
    /// `moreFade`, so the last row in view fades plainly away: a sign of more.
    private func rows<Rows: View>(@ViewBuilder _ rows: () -> Rows) -> some View {
        let edge = Self.scrollEdge
        let limit = Self.maxRowsHeight
        let inset = Self.restInset
        let fits = (rowsHeight ?? limit) + 2 * inset <= limit
        let full = (rowsHeight ?? limit) + inset + (fits ? inset : edge)
        let height = min(full, limit)
        let head = min(edge, rowsOffset)
        let clear = Self.titleClear * head / edge
        let foot = full - rowsOffset - height > edge ? Self.moreFade : edge
        return ScrollView {
            VStack(alignment: .leading, spacing: 4) { rows() }
                // The rows' height and how far they have scrolled, from their frame in the scroll view.
                .onGeometryChange(for: CGRect.self) { $0.frame(in: .scrollView) } action: { frame in
                    rowsHeight = frame.height
                    rowsOffset = max(0, inset - frame.minY)
                }
                .padding(.horizontal, 12)
                .padding(.top, inset)
                .padding(.bottom, fits ? inset : edge)
        }
        .frame(height: height)
        .mask {
            Group {
                if fits {
                    Color.black
                } else {
                    LinearGradient(
                        stops: [
                            .init(color: .clear, location: 0), .init(color: .clear, location: clear / height),
                            .init(color: .black, location: head / height), .init(color: .black, location: 1 - foot / height),
                            .init(color: .clear, location: 1),
                        ],
                        startPoint: .top,
                        endPoint: .bottom
                    )
                }
            }
            // Only the scrolled edges fade: a focused row's lift reaches past the sides.
            .padding(.horizontal, -40)
        }
        // The fades reach into the 16 pt gap under the title (kept 8 pt clear of it) and the card's 24 pt bottom padding.
        .padding(.top, -8)
        .padding(.bottom, -20)
    }

    /// The most a card's rows take before they scroll: a card that tall still clears the screen's top safe area over
    /// the transport bar's buttons, and holds a subtitle menu of five tracks, Off and the sync whole.
    private static let maxRowsHeight: CGFloat = 660
    /// How far rows sit in from the card's title, and rows that fit from its foot (`rows`).
    private static let restInset: CGFloat = 12
    /// The fade at a card's scrolled edges, and how much of the top one shows nothing (`rows`).
    private static let scrollEdge: CGFloat = 36
    private static let titleClear: CGFloat = 12
    /// The fade at a card's foot while rows follow: past a row's height, so the last row in view fades through.
    private static let moreFade: CGFloat = 120

    /// A group's name over its rows (Version, Quality; Stop at, Duration; Advanced), in capitals as a tvOS context
    /// menu's sections are, in line with the rows' labels.
    private func groupHeader(_ text: String) -> some View {
        Text(text)
            .textCase(.uppercase)
            .font(.callout.weight(.semibold))
            .foregroundStyle(Palette.onVideoSecondary)
            .lineLimit(1)
            .padding(.leading, PanelRow.labelInset)
            .padding(.trailing, 20)
            .padding(.top, 16)
            .padding(.bottom, 4)
            .accessibilityAddTraits(.isHeader)
    }

    /// An option's row (`PlayerFocus.option`): with its value and, for one with a page, a chevron; a page opens in place,
    /// a switch flips where it is, a row to read does nothing.
    private func optionRow(_ option: PlayerOption) -> some View {
        PanelRow(
            label: InterfaceLocale.shared.menuTitle(text: option.label),
            detail: option.detail,
            // A dimmed switch says why ("Not HDR"), not its state.
            value: option.value.isEmpty || !option.enabled ? nil : option.value,
            symbol: option.id.systemImage,
            chevron: option.page != nil,
            selected: false,
            opened: option.page != nil && option.page == opened
        ) {
            if let page = option.page {
                store.dispatch(command: PlayerCommandOpenMenu(menu: page))
            } else if let toggle = option.toggle {
                store.dispatch(command: toggle)
            }
        }
        .disabled(!option.enabled)
        .opacity(backdrop && !option.enabled ? PanelRowStyle.dimmed : 1)
        .focused(focus, equals: .option(option.id), unless: backdrop)
        .accessibilityIdentifier(backdrop ? "player.menu.parent.\(option.id.identifier)" : option.id.identifier)
    }

    /// Entries as rows (`player.menu.item.<i>`, from `offset` on), focusable as `PlayerFocus.menuItem`; one that opens a
    /// page (the speeds' Custom) with the chevron, its empty value.
    private func choiceRows(_ entries: [PlayerMenuContent.Entry], offset: Int) -> some View {
        ForEach(Array(entries.enumerated()), id: \.offset) { index, entry in
            PanelRow(
                label: entry.label,
                detail: entry.detail,
                value: entry.command is PlayerCommandOpenMenu ? "" : nil,
                selected: entry.selected,
                second: entry.second,
                hold: entry.hold,
                opened: opened != nil && (entry.command as? PlayerCommandOpenMenu)?.menu == opened,
                action: entry.perform
            )
            .focused(focus, equals: .menuItem(offset + index), unless: backdrop)
            .accessibilityIdentifier("player.menu.\(backdrop ? "parent." : "")item.\(offset + index)")
        }
    }
}

private extension PlayerPanelTab {
    /// The tab's accessibility identifier: `player.panel.chapters`.
    var identifier: String {
        switch self {
        case .chapters: "chapters"
        case .queue: "queue"
        case .subtitles: "subtitles"
        case .audio: "audio"
        case .options: "options"
        }
    }
}

/// The chapters' or the queue's row of the panel across the bottom, as AVKit's chapters: each item a 16:9 thumbnail on
/// the system's card (lifted under focus), its title and its detail under it (the chapter's start, the episode's line);
/// an unwatched episode's thumbnail blurred past recognition while spoilers are hidden. The item playing carries the
/// now-playing mark over its thumbnail (`nowPlayingMark`, as the iPhone's and the Mac's lists and the music queue mark
/// theirs; moving while `playing`), its title bold, its title where every item's starts. The current item is scrolled
/// into view as the row shows. A pick seeks to the chapter or plays the entry; a chapter this device may not seek to (a
/// guest in a host-only room) is off.
private struct PanelItems: View {
    struct Item {
        let title: String
        let detail: String?
        let imageUrl: String?
        let placeholder: PlaceholderKind
        let current: Bool
        var spoiler = false
        var enabled = true

        init(_ chapter: ChapterItem) {
            title = chapter.title
            detail = chapter.start
            imageUrl = chapter.imageUrl
            placeholder = .movie
            current = chapter.current
            enabled = chapter.command != nil
        }

        init(_ entry: QueueItem) {
            title = entry.title
            detail = entry.subtitle
            imageUrl = entry.imageUrl
            placeholder = .episode
            current = entry.current
            spoiler = entry.spoiler
        }
    }

    let items: [Item]
    let playing: Bool
    let focus: FocusState<PlayerFocus?>.Binding
    let pick: (Int) -> Void

    /// Five across the panel: no sixth shows cut at its edges with the row at rest at either end or centred.
    private static let thumbnail = CGSize(width: 311, height: 175)
    /// The thumbnail's corners, which the card, lifted or not, and the playing item's ring share.
    private static let radius: CGFloat = 16

    var body: some View {
        ScrollViewReader { scroller in
            ScrollView(.horizontal, showsIndicators: false) {
                LazyHStack(alignment: .top, spacing: 40) {
                    ForEach(Array(items.enumerated()), id: \.offset) { index, item in
                        VStack(alignment: .leading, spacing: PosterCard.titleGap(12, artworkHeight: Self.thumbnail.height)) {
                            Button { pick(index) } label: {
                                RemoteImage(url: item.imageUrl, blurred: item.spoiler) { failed in
                                    // The playing item's mark stands alone: no placeholder symbol under its bars.
                                    if failed && !item.current { ArtworkPlaceholder(kind: item.placeholder) }
                                }
                                .frame(width: Self.thumbnail.width, height: Self.thumbnail.height)
                                .nowPlayingMark(item.current, playing: playing, scale: 3, cornerRadius: Self.radius)
                                .clipped()
                            }
                            .buttonStyle(.card)
                            .buttonBorderShape(.roundedRectangle(radius: Self.radius))
                            .disabled(!item.enabled)
                            .focused(focus, equals: .panelItem(index))
                            .accessibilityLabel(item.title)
                            .accessibilityValue([item.current ? T.shared.player.nowPlaying : nil, item.detail].compactMap { $0 }.joined(separator: ", "))
                            .accessibilityAddTraits(item.current ? .isSelected : [])
                            .accessibilityIdentifier("player.menu.item.\(index)")
                            VStack(alignment: .leading, spacing: 12) {
                                Text(item.title)
                                    .fontWeight(item.current ? .bold : .regular)
                                    .font(.caption)
                                    .lineLimit(1)
                                if let detail = item.detail {
                                    Text(detail).font(.caption2).foregroundStyle(Palette.onVideoSecondary).lineLimit(1)
                                }
                            }
                        }
                        .frame(width: Self.thumbnail.width, alignment: .leading)
                        .id(index)
                    }
                }
                .padding(.vertical, 32)
            }
            // A focused item scrolls in as far from the panel's edges, room for its lift, which the panel cuts there.
            .contentMargins(.horizontal, PlayerMetrics.panelPadding, for: .scrollContent)
            // The row as tall as its cards (the panel fits its content): a horizontal scroll view takes all the height
            // it's offered.
            .fixedSize(horizontal: false, vertical: true)
            .onAppear {
                if let current = items.firstIndex(where: \.current) { scroller.scrollTo(current, anchor: .center) }
            }
        }
        .accessibilityElement(children: .contain)
    }
}

/// The info panel's tab, as AVKit's: a pill of the panel's material (the player's glass over the darker tint the panel
/// sets its small text on, so the name reads over a light picture), lighter while it is the tab shown, white with black
/// text under focus, shrinking a little while clicked (`tvPressed`).
struct PanelTabStyle: ButtonStyle {
    let selected: Bool

    func makeBody(configuration: Configuration) -> some View {
        Face(configuration: configuration, selected: selected)
    }

    private struct Face: View {
        let configuration: Configuration
        let selected: Bool
        @Environment(\.isFocused) private var focused

        var body: some View {
            configuration.label
                .font(.callout.weight(.medium))
                .foregroundStyle(focused ? Color.black : Palette.onVideo)
                .padding(.horizontal, 34)
                .padding(.vertical, 17)
                .background {
                    ZStack {
                        Capsule().fill(Color.black.opacity(0.45))
                        Capsule().fill(focused ? Palette.onVideo : Palette.onVideo.opacity(selected ? 0.25 : 0.08))
                    }
                }
                .playerGlass(in: Capsule())
                .effectsAnimation(.easeOut(duration: 0.15), value: focused)
                .tvPressed(configuration.isPressed)
        }
    }
}

/// A row of the panel: a check on the current choice (the "2" badge on the second subtitle's), the label and its detail
/// line; or a row's own `symbol` with a value, and a chevron for a row that opens more. Under focus it turns white with
/// black text, as a tvOS context menu's rows do; a click shrinks it a little (`tvPressed`). A row with a `hold` runs it
/// on a held Select (`PanelRowStyle`), the click that ends the press doing nothing, and offers it to VoiceOver by its
/// name.
struct PanelRow: View {
    let label: String
    let detail: String?
    var value: String?
    /// The row's own symbol, shown always (the delay's timer, an option's); without one, a check on the selected row.
    var symbol: String?
    var chevron = true
    let selected: Bool
    /// The subtitle track showing as the second subtitle: its badge where the check goes, named for VoiceOver.
    var second = false
    var hold: PlayerMenuContent.Hold?
    /// The row whose page is open beside its card: marked as a context menu marks its submenu's row.
    var opened = false
    /// The label is a file's name (`PanelRowLabel`).
    var fileName = false
    let action: () -> Void
    @State private var press = HeldPress()

    /// Where a row's label starts: past its padding, its symbol's column and the gap after it.
    static let labelInset: CGFloat = 20 + 36 + 16

    var body: some View {
        Button {
            if press.held { press.held = false } else { action() }
        } label: {
            PanelRowLabel(
                label: label,
                detail: detail,
                value: value,
                symbol: second ? PlayerMenuContent.secondBadgeSymbol : symbol ?? (selected ? "checkmark" : nil),
                trailing: value != nil && chevron ? "chevron.forward" : nil,
                fileName: fileName
            )
        }
        .buttonStyle(PanelRowStyle(hold: hold.map { (press: press, action: $0.perform) }, filled: opened))
        .accessibilityLabel(label)
        .accessibilityValue(accessibilityValue)
        .accessibilityAddTraits(selected ? .isSelected : [])
        .accessibilityActions {
            if let hold, let name = hold.name { Button(name, action: hold.perform) }
        }
    }

    /// The value, the badge's name and the detail. Both value and detail: the Make host row's value is the action, its
    /// detail the participant's status. A detail after either is isolated: it can start with a track's or a device's
    /// name.
    private var accessibilityValue: String {
        let lead = [value, second ? T.shared.player.track.second : nil].compactMap { $0 }
        let tail = detail.map { lead.isEmpty ? $0 : IsolateKt.isolate(text: $0) }
        return (lead + [tail].compactMap { $0 }).joined(separator: T.shared.detail.listSeparator)
    }
}

/// What a row of the panel shows: its `symbol` in the column every row keeps for one, the label over the detail, the
/// value at the row's end, and a `trailing` symbol. A `fileName` wraps at its dots and underscores, where a word would be
/// hyphenated, and one too long for two lines loses its middle, not its end.
private struct PanelRowLabel: View {
    let label: String
    var detail: String?
    var value: String?
    let symbol: String?
    var trailing: String?
    var fileName = false

    var body: some View {
        HStack(spacing: 16) {
            Image(systemName: symbol ?? "checkmark")
                .font(.body.weight(.semibold))
                .opacity(symbol == nil ? 0 : 1)
                .frame(width: 36)
            // The value beside the label where both fit whole, centred over the label and the detail, which takes all the
            // width left of it; else the value goes under the label (as Settings' values do), never cut short, and the
            // label wraps.
            ViewThatFits(in: .horizontal) {
                HStack(spacing: 16) {
                    VStack(alignment: .leading, spacing: 4) {
                        Text(label).lineLimit(1).fixedSize()
                        // Its own width doesn't count for the fit: it wraps.
                        detailText.frame(idealWidth: 0, maxWidth: .infinity, alignment: .leading)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    if let value { valueText(value).fixedSize() }
                }
                VStack(alignment: .leading, spacing: 4) {
                    Text(fileName ? Self.breaking(label) : label)
                        .lineLimit(2)
                        .truncationMode(fileName ? .middle : .tail)
                        .fixedSize(horizontal: false, vertical: true)
                    if let value { valueText(value) }
                    detailText
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .font(.body)
            if let trailing {
                Image(systemName: trailing).font(.body.weight(.semibold)).opacity(0.7)
            }
        }
        .padding(.horizontal, 20)
        // As tall as a tvOS context menu's rows: room around the label, not just under the focus lift.
        .padding(.vertical, 20)
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    @ViewBuilder
    private var detailText: some View {
        if let detail {
            Text(detail).font(.caption).opacity(0.7).lineLimit(2).fixedSize(horizontal: false, vertical: true)
        }
    }

    private func valueText(_ value: String) -> some View {
        Text(value).font(.body.monospacedDigit()).opacity(0.7).lineLimit(1)
    }

    /// `name` with a place to break before each dot and after each underscore, but not in its ending (`.en.srt`).
    private static func breaking(_ name: String) -> String {
        let ending = name.firstRange(of: /(\.\w{2,3})?\.\w+$/)?.lowerBound ?? name.endIndex
        return name[..<ending].replacing(".", with: "\u{200B}.").replacing("_", with: "_\u{200B}") + "\u{200B}" + name[ending...]
    }
}

/// One press of a row's Select (`PanelRow`): whether it ran the row's hold, so the click that ends it does nothing.
@MainActor
final class HeldPress {
    var held = false
}

/// A panel row's look, and its `hold`: Select down for half a second, as long as the system's long press takes, runs
/// the action and marks the press held. A row that can't be picked dims, one that keeps focus meanwhile (`playerOff`)
/// too.
struct PanelRowStyle: ButtonStyle {
    var hold: (press: HeldPress, action: () -> Void)?
    /// The row stands out without focus too: its page is open beside its card (`PanelRow.opened`), or it is a field.
    var filled = false

    /// A row that can't be picked.
    static let dimmed = 0.45

    func makeBody(configuration: Configuration) -> some View {
        Face(configuration: configuration, hold: hold, filled: filled)
    }

    private struct Face: View {
        let configuration: Configuration
        let hold: (press: HeldPress, action: () -> Void)?
        let filled: Bool
        @Environment(\.isFocused) private var focused
        @Environment(\.isEnabled) private var enabled
        @Environment(\.playerControlOff) private var off
        /// On the list a page opened from: every row is off there without being dimmed (`MenuCard`).
        @Environment(\.panelBackdrop) private var backdrop

        var body: some View {
            configuration.label
                .modifier(PanelRowFace(focused: focused, filled: filled))
                .opacity(enabled && !off || backdrop ? 1 : PanelRowStyle.dimmed)
                .effectsAnimation(.easeOut(duration: 0.15), value: focused)
                .tvPressed(configuration.isPressed)
                .task(id: configuration.isPressed) {
                    guard configuration.isPressed, let hold else { return }
                    hold.press.held = false
                    // Let go before: a click.
                    do { try await Task.sleep(for: .milliseconds(500)) } catch { return }
                    hold.press.held = true
                    hold.action()
                }
        }
    }
}

/// A panel row's colours: black on a white capsule with focus, white without, over a tint where it stands out (`filled`).
private struct PanelRowFace: ViewModifier {
    let focused: Bool
    let filled: Bool

    func body(content: Content) -> some View {
        content
            .foregroundStyle(focused ? Color.black : Palette.onVideo)
            .background(Capsule().fill(focused ? Palette.onVideo : filled ? Palette.onVideo.opacity(0.15) : .clear))
    }
}

/// A delay: − value + (disabled at the ends of the range; VoiceOver names them by the way they move the delay,
/// "Subtitle delay: earlier") and Reset, disabled at zero, under the card's title, the delay's name. A − or + held past
/// half a second steps a second at once and then every 200 ms until let go, the click that ends the hold doing nothing.
private struct DelayControl: View {
    let delay: DelayState
    let store: PlayerStore
    let focus: FocusState<PlayerFocus?>.Binding

    var body: some View {
        VStack(spacing: 20) {
            HStack(spacing: 12) {
                step("minus", label: delay.decreaseLabel, id: "player.delay.decrease", command: delay.decrease, held: -1)
                    .disabled(!delay.canDecrease)
                    .focused(focus, equals: .delayDecrease)
                Text(delay.label)
                    .font(.headline.monospacedDigit())
                    .lineLimit(1)
                    .minimumScaleFactor(0.7)
                    .frame(maxWidth: .infinity)
                    .accessibilityIdentifier("player.delay")
                step("plus", label: delay.increaseLabel, id: "player.delay.increase", command: delay.increase, held: 1)
                    .disabled(!delay.canIncrease)
            }
            // Each line a focus section across the card: Down from − or + reaches Reset, which lies between them, and
            // Up from Reset comes back.
            .padding(.horizontal, 32)
            .focusSection()
            Button(T.shared.player.menu.reset) { store.dispatch(command: delay.reset) }
                .playerActionStyle()
                .disabled(!delay.canReset)
                .accessibilityIdentifier("player.delay.reset")
                .frame(maxWidth: .infinity)
                .focusSection()
        }
        // As far under the title as a menu's rows (`MenuCard.rows`).
        .padding(.top, 4)
        .padding(.bottom, 12)
        .frame(maxWidth: .infinity)
    }

    /// − or +: `command` one step; held, `held` seconds a step.
    private func step(_ symbol: String, label: String, id: String, command: any PlayerCommand, held: Double) -> some View {
        let subtitles = delay.menu == .subtitleDelay
        return PlayerIconButton(systemImage: symbol, label: label, value: delay.label, id: id) {
            store.dispatch(command: command)
        } repeating: {
            store.dispatch(command: subtitles ? PlayerCommandAdjustSubtitleDelay(deltaSeconds: held) : PlayerCommandAdjustAudioDelay(deltaSeconds: held))
        }
    }
}

/// The custom speed: − value + (disabled at the ends of the player's range; VoiceOver names them Slower and Faster), a
/// step of the store's each, and Normal, disabled at 1×, under the card's title. A − or + held past half a second steps
/// a quarter at once and then every 200 ms until let go (the speed shortcuts' step), the click that ends the hold doing
/// nothing. Each change applies at once, as a preset's pick does.
private struct CustomSpeedControl: View {
    let speed: SpeedControl
    let store: PlayerStore
    let focus: FocusState<PlayerFocus?>.Binding

    var body: some View {
        VStack(spacing: 20) {
            HStack(spacing: 32) {
                step("minus", label: speed.decreaseLabel, id: "player.speed.decrease", command: speed.decrease, held: PlayerCommandSpeedDown.shared)
                    .disabled(!speed.canDecrease)
                    .focused(focus, equals: .speedDecrease)
                Text(speed.label)
                    .font(.title2.monospacedDigit())
                    .frame(minWidth: 200)
                    .accessibilityIdentifier("player.speed")
                step("plus", label: speed.increaseLabel, id: "player.speed.increase", command: speed.increase, held: PlayerCommandSpeedUp.shared)
                    .disabled(!speed.canIncrease)
            }
            // Each line a focus section across the card: Down from − or + reaches Normal, which lies between them, and
            // Up from Normal comes back.
            .frame(maxWidth: .infinity)
            .focusSection()
            Button(T.shared.player.speed.normal) { store.dispatch(command: speed.reset) }
                .playerActionStyle()
                .disabled(!speed.canReset)
                .accessibilityIdentifier("player.speed.reset")
                .frame(maxWidth: .infinity)
                .focusSection()
        }
        // As far under the title as a menu's rows (`MenuCard.rows`).
        .padding(.top, 4)
        .padding(.bottom, 12)
        .frame(maxWidth: .infinity)
    }

    /// − or +: `command` one step; held, `held` (a quarter) a step.
    private func step(_ symbol: String, label: String, id: String, command: any PlayerCommand, held: any PlayerCommand) -> some View {
        PlayerIconButton(systemImage: symbol, label: label, value: speed.label, id: id) {
            store.dispatch(command: command)
        } repeating: {
            store.dispatch(command: held)
        }
    }
}

/// The subtitle search (Plex) in the subtitle menu's card, as its rows are: two fields, the language (a menu of the
/// languages) and the title searched, then under a divider the results, a pick of which downloads it (one at a time), or
/// in their place the spinner or why there are none. Opening it searches; an edit of the title searches once it is
/// submitted, a language pick at once.
private struct SubtitleSearchRows: View {
    let search: SubtitleSearchState
    let store: PlayerStore
    let focus: FocusState<PlayerFocus?>.Binding

    /// The results' room, which the spinner and the message take too: the two fields stay where they are with more
    /// results than it holds, where the card's rows scroll.
    private static let resultsHeight: CGFloat = 447

    /// The result last picked, whose row says why its download failed.
    @State private var picked: String?

    var body: some View {
        VStack(spacing: 12) {
            Menu {
                ForEach(Array(search.languages.enumerated()), id: \.offset) { _, language in
                    Button { store.dispatch(command: language.command) } label: {
                        if language.selected { Label(language.label, systemImage: "checkmark") } else { Text(language.label) }
                    }
                }
            } label: {
                PanelRowLabel(label: T.shared.videoControls.language, value: search.language, symbol: "globe", trailing: "chevron.up.chevron.down")
            }
            .menuStyle(.button)
            .buttonStyle(PanelRowStyle(filled: true))
            .accessibilityLabel(T.shared.videoControls.language)
            .accessibilityValue(search.language)
            .accessibilityIdentifier("player.search.language")
            SearchTitleField(search: search, store: store)
        }
        Divider().padding(.vertical, 8)
        Group {
            if search.searching {
                ProgressView().frame(maxWidth: .infinity, minHeight: Self.resultsHeight)
            } else if search.results.isEmpty {
                Text(search.message ?? "")
                    .font(.callout)
                    .foregroundStyle(Palette.onVideoSecondary)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 20)
                    .frame(maxWidth: .infinity, minHeight: Self.resultsHeight)
            } else {
                results.frame(minHeight: Self.resultsHeight, alignment: .top)
            }
        }
        // Nil while a download runs: one failing as the last did is told again.
        .announcing(search.downloading == nil ? search.message : nil)
    }

    private var results: some View {
        VStack(alignment: .leading, spacing: 4) {
            ForEach(Array(search.results.enumerated()), id: \.offset) { index, result in
                PanelRow(
                    label: result.label,
                    detail: picked == result.key && search.downloading == nil ? search.message ?? result.detail : result.detail,
                    symbol: search.downloading == result.key ? "arrow.down.circle" : nil,
                    chevron: false,
                    selected: false,
                    fileName: true
                ) {
                    picked = result.key
                    store.dispatch(command: result.command)
                }
                // Off, not disabled: the picked row has focus, which goes back to it should the download fail.
                .playerOff(search.downloading != nil)
                .focused(focus, equals: .menuItem(index))
                .accessibilityIdentifier("player.menu.item.\(index)")
            }
        }
    }
}

/// The searched title as a row: the system's text field over it, which draws nothing of its own, takes focus and opens
/// the keyboard, searching once the edit is submitted.
private struct SearchTitleField: View {
    let search: SubtitleSearchState
    let store: PlayerStore
    @State private var title: String?
    @FocusState private var focused: Bool

    var body: some View {
        let text = title ?? search.title
        PanelRowLabel(label: text.isEmpty ? T.shared.videoControls.searchSubtitles : text, symbol: "magnifyingglass")
            .modifier(PanelRowFace(focused: focused, filled: true))
            .accessibilityHidden(true)
            .overlay {
                TextField(T.shared.videoControls.searchSubtitles, text: Binding(get: { title ?? search.title }, set: { title = $0 }))
                    .focused($focused)
                    .onSubmit {
                        store.dispatch(command: PlayerCommandSearchSubtitles(language: search.languageCode, title: title ?? search.title, now: true))
                    }
                    .accessibilityIdentifier("player.search.title")
                    .foregroundStyle(.clear)
                    // Any less and it takes no focus.
                    .opacity(0.02)
            }
            // Another video under the open page: its own title.
            .onChange(of: search.item) { title = nil }
    }
}

/// The file info's first field takes the remote's focus as the card opens.
private struct PanelFocus: ViewModifier {
    let focus: FocusState<PlayerFocus?>.Binding
    let value: PlayerFocus

    func body(content: Content) -> some View {
        content.focused(focus, equals: value)
    }
}
extension EnvironmentValues {
    /// The rows are the list a page opened from, shown beside it (`MenuCard`).
    @Entry var panelBackdrop = false
}

private extension View {
    /// `focused(_:equals:)`, but not on the list a page opened from (`MenuCard`): its rows and the page's share their
    /// focus values (`PlayerFocus.menuItem`), and only the page's may take them.
    @ViewBuilder
    func focused(_ focus: FocusState<PlayerFocus?>.Binding, equals value: PlayerFocus, unless backdrop: Bool) -> some View {
        if backdrop { self } else { focused(focus, equals: value) }
    }
}
#endif
