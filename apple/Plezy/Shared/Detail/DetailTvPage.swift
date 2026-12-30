import SwiftUI
import PlezyKit

/// The detail page on a TV (Apple TV, Force TV mode): the backdrop across the whole screen, darkened from the leading
/// side and the foot; the foreground column at the leading side (the information block: the logo or title, an
/// episode's own title, the metadata line with the scores, three lines of the summary; then the action row and, under
/// it at its leading edge, the track status it plays with); under them the rail: the season chips and the selected
/// season's episodes, the cast, the extras and the related hubs, then the studio, directors and rating
/// (`DetailInformation`). The information block shows as soon as the item does
/// (the card's while the server's loads); the actions (their room kept meanwhile) come in whole once their buttons are
/// known (`actionsReady`), Play focused, and the rail under them once the page is `ready`. While an episode card has
/// focus the hero, Play and the track status follow that episode (`MediaDetailStore.focusEpisode`); focus the user
/// moves anywhere else gives them back to the item, focus something over the page takes (a held Select's menu, a sheet)
/// leaves them as they are. Selecting the information
/// block opens the details sheet (`DetailInfoSheet`). On Apple TV the page rests at its top while the hero or the season
/// chips have focus, and with the episode row's foot at the screen's bottom while an episode card has it, the hero's
/// logo whole above (`rest`, `PageStops`); under the episode row the focus engine scrolls it, on to the page's end where
/// it would stop short of the studio, directors and rating by less than their height.
struct DetailTvPage: View {
    let state: MediaDetailUiState
    let hero: DetailHeroUi
    let store: MediaDetailStore
    let menu: MediaMenu
    let navigate: (any Route) -> Void
    /// The shared menu (or its question) is up over the app.
    let menuShown: Bool

    /// The information block's key in `focus`; an episode card's is `detail.episode.<id>`.
    private static let infoKey = "detail.info"
    /// The studio, directors and rating under the rails; a director's name's focus key is `<factsId>.<i>`.
    private static let factsId = "detail.facts"
    private static let episodePrefix = "detail.episode."
    /// The page's scroll anchors (`rest`): the hero, at the page's top, and the episode row.
    private static let heroId = "detail.hero"
    private static let episodeRowId = "detail.episodeRow"
    /// The page's content, where `episodeRow` is measured.
    private static let pageSpace = "detail.page"

    @FocusState private var focus: String?
    /// What on the page last had focus: an overlay (the menu, a sheet) takes focus off the page, and once it goes
    /// focus comes back there.
    @State private var lastFocus: String?
    /// Where focus is coming back to as an overlay closed, until it is there or the user moves it: the hero keeps the
    /// item it showed meanwhile, wherever the system puts focus on the way.
    @State private var returning: String?
    @State private var showingDetails = false
    /// The episode row's frame in the page's content while it shows (Apple TV).
    @State private var episodeRow: CGRect?
    /// Where the gap over the studio, directors and rating under the rail starts in the page's content while they show
    /// (Apple TV).
    @State private var factsTop: CGFloat?
    /// The user's moves of focus (`FocusRestore.userMoves`) as the page appeared or an overlay closed: the first focus
    /// and focus coming back are given until the user moves.
    @State private var moves = 0
    /// The user's moves of focus (`FocusRestore.userMoves`) as focus last came onto one of the page's keyed controls:
    /// focus that leaves them with no move of the user's since was taken by something over the page.
    @State private var movesOnPage = 0
    #if os(tvOS)
    @Namespace private var page
    @Environment(\.resetFocus) private var resetFocus
    #endif
    @Environment(\.dimens) private var dimens

    var body: some View {
        GeometryReader { proxy in
            let unit = dimens.unit
            let tvScale = TvScale.shared.of(height: Double(proxy.size.height / unit))
            let scale = tvScale * unit
            let sides = TvRailLayout.shared.horizontalInset(scale: tvScale) * unit
            let width = proxy.size.width
            ZStack(alignment: .topLeading) {
                backdrop
                    .frame(width: proxy.size.width, height: proxy.size.height)
                ScrollViewReader { scroller in
                    ScrollView(.vertical) {
                        VStack(alignment: .leading, spacing: 0) {
                            foreground(scale: scale, tvScale: tvScale)
                                .frame(maxWidth: width * 0.55, alignment: .leading)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .padding(.horizontal, sides)
                                // The hero's bottom sits at 60 % of the screen; a taller block grows down from the
                                // title-safe area's top (60 pt) rather than up past it.
                                .padding(.top, 60)
                                .frame(minHeight: proxy.size.height * 0.6, alignment: .bottomLeading)
                                .id(Self.heroId)
                            // Under the hero's block, not in it: the block grows up from the 60 % line, so the notice
                            // would lift the title it comes under.
                            if state.actionsReady, let loadError = state.loadError {
                                DetailLoadError(message: loadError, store: store, alignment: .leading)
                                    .padding(.horizontal, sides)
                                    .padding(.top, 16 * scale)
                            }
                            if state.ready {
                                rails(sides: sides)
                                    .padding(.top, 16 * scale)
                                    .padding(.bottom, 32 * scale)
                            }
                        }
                        .coordinateSpace(.named(Self.pageSpace))
                    }
                    .scrollIndicators(.hidden)
                    .scrollClipDisabled()
                    #if os(tvOS)
                    .scrollTargetBehavior(PageStops(row: episodeRow, facts: factsTop))
                    .onChange(of: focus) { _, key in rest(scroller, focus: key) }
                    #endif
                }
            }
        }
        .ignoresSafeArea()
        // Play is the page's first focus, the system's as the page comes on top (its push done) where Play can take it
        // then, else given as Play comes in (the action row shown), unless the user has moved focus meanwhile;
        // focus coming back from an overlay goes to what had it. The system gives either as soon as it can: during the
        // push, as it ends, also where it left focus on the hidden tab bar, which no focus state reaches (`resetFocus`).
        .defaultFocus($focus, returning ?? DetailActionRow.playKey)
        #if os(tvOS)
        .focusScope(page)
        #endif
        .onAppear { moves = FocusRestore.userMoves }
        .onChange(of: state.actionsReady) { _, shown in
            guard shown, focus == nil || focus == Self.infoKey, FocusRestore.userMoves == moves else { return }
            focus = DetailActionRow.playKey
            askSystemFocus()
        }
        .onChange(of: focus) { _, key in
            if let key {
                lastFocus = key
                movesOnPage = FocusRestore.userMoves
            }
            // An overlay takes focus away; the hero keeps the episode under it, and as focus comes back.
            guard !overlayShown else { return }
            #if os(tvOS)
            // Focus taken off the page with no move of the user's: the system's context menu a held Select opens over
            // it, which the page isn't told of. The hero keeps the episode under it too.
            if key == nil, FocusRestore.userMoves == movesOnPage { return }
            #endif
            if let back = returning {
                guard key == back || FocusRestore.userMoves != moves else { return }
                returning = nil
            }
            store.focusEpisode(episodeId: key.flatMap(Self.episodeId))
        }
        .onChange(of: overlayShown) { _, shown in
            guard !shown, let key = lastFocus, focus != key else { return }
            returning = key
            moves = FocusRestore.userMoves
            focus = key
            askSystemFocus()
        }
        .onChange(of: episodeKeys) { old, new in keepFocus(from: old, to: new) }
        .onChange(of: seasonKeys) { old, new in keepFocus(from: old, to: new) }
        .appSheet(isPresented: $showingDetails, id: "detail.infoPanel", size: .panel) {
            DetailInfoSheet(hero: hero) { showingDetails = false }
        }
    }

    private var backdrop: some View {
        let background = Palette.background
        return ZStack {
            Palette.background
            CyclingBackdrop(backdrops: hero.backdrops, alignment: .top)
            LinearGradient(
                stops: [
                    .init(color: background.opacity(0.92), location: 0),
                    .init(color: background.opacity(0.6), location: 0.4),
                    .init(color: background.opacity(0), location: 0.75),
                ],
                startPoint: .leading, endPoint: .trailing
            )
            LinearGradient(
                stops: [
                    .init(color: background.opacity(0), location: 0.35),
                    .init(color: background.opacity(0.85), location: 0.75),
                    .init(color: background, location: 1),
                ],
                startPoint: .top, endPoint: .bottom
            )
        }
    }

    private func foreground(scale: CGFloat, tvScale: CGFloat) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Button { showingDetails = true } label: {
                info(scale: scale, tvScale: tvScale)
            }
            // Unlit until the row shows: as the page loads the block holds focus only so Menu goes back (as
            // `holdsBackFocus`), and focus goes on to Play as the row comes in with nothing lit on the way.
            .buttonStyle(DetailInfoBlockStyle(radius: 8 * scale, lit: state.actionsReady))
            .focused($focus, equals: Self.infoKey)
            .focusEffectDisabled()
            .accessibilityLabel(infoLabel)
            .accessibilityHint(T.shared.mediaMenu.viewDetails)
            .accessibilityIdentifier("detail.info")
            // The actions keep their room until their buttons are known, so the block above doesn't move as they come in.
            VStack(alignment: .leading, spacing: 0) {
                DetailActionRow(actions: state.actions, kind: state.kind, store: store, menu: menu, download: state.download, focus: $focus)
                    .padding(.top, 10 * scale)
                    .shelfFocusSection()
                    // Down from the information block, or Up from the rails, lands on Play, not on whichever button
                    // stands nearest (Options, Shuffle).
                    .defaultFocus($focus, DetailActionRow.playKey, priority: .userInitiated)
                if state.tracks != nil || state.tracksLoading {
                    TrackStatusLine(tracks: state.tracks, fontSize: 15 * scale)
                        .padding(.top, 12 * scale)
                }
            }
            .opacity(state.actionsReady ? 1 : 0)
            .disabled(!state.actionsReady)
            .accessibilityHidden(!state.actionsReady)
        }
    }

    /// The information block: the logo or title, an episode's own title, the metadata line (the year or air date, the
    /// certification, the runtime, then the scores on the one line) and three lines of the summary.
    private func info(scale: CGFloat, tvScale: CGFloat) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            DetailTitleArt(hero: hero, centered: false, box: DetailLogoBox(width: 790 * scale, height: 220 * scale), fontSize: 56 * scale)
            if let episodeTitle = hero.episodeTitle {
                Text(episodeTitle)
                    .font(.title3.weight(.semibold))
                    .foregroundStyle(Palette.onBackground)
                    .lineLimit(1)
                    .padding(.top, 4 * scale)
            }
            if !hero.metadata.isEmpty || !hero.ratings.isEmpty || hero.ratingsLine {
                HStack(spacing: 0) {
                    Text(hero.metadata.joined(separator: "  •  ") + (hero.metadata.isEmpty || hero.ratings.isEmpty ? "" : "  •  "))
                        .layoutPriority(1)
                    RatingsStrip(
                        ratings: hero.ratings, textSize: 18 * tvScale, weight: .semibold, iconSize: 18 * tvScale,
                        iconGap: 4 * tvScale, entryGap: 12 * tvScale, oneLine: true, line: hero.ratingsLine
                    )
                }
                .font(.headline)
                .foregroundStyle(Palette.onBackground)
                .lineLimit(1)
                .padding(.top, 6 * scale)
            }
            if let summary = hero.summary {
                Text(summary)
                    .font(.body)
                    .foregroundStyle(Palette.onSurfaceVariant)
                    .lineLimit(3)
                    .lineSpacing(4 * scale)
                    .padding(.top, 4 * scale)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    /// The information block read as one: the title, the episode's title, the metadata, the genres, the summary.
    private var infoLabel: String {
        ([hero.title, hero.episodeTitle].compactMap { $0 } + hero.metadata + hero.genres + [hero.summary].compactMap { $0 })
            .joined(separator: ", ")
    }

    /// An overlay over the app takes focus from the page: the shared menu, its question, the details sheet.
    private var overlayShown: Bool { menuShown || showingDetails }

    /// The focus keys of the episode cards and of the season chips shown, in their order.
    private var episodeKeys: [String] { state.episodes?.rows.map { Self.episodePrefix + $0.id } ?? [] }
    private var seasonKeys: [String] { state.seasons.count > 1 ? state.seasons.map { "season/\($0.id)" } : [] }

    /// A deletion took the card or chip that had focus out of its row, whose keys were `old` and are now `new`: focus
    /// goes to the one now in its place, else the row's last, else Play. Under an overlay it goes there as that closes;
    /// focus the user moved elsewhere meanwhile stays.
    private func keepFocus(from old: [String], to new: [String]) {
        guard let key = lastFocus, let index = old.firstIndex(of: key), !new.contains(key) else { return }
        let next = old[index...].first(where: new.contains) ?? new.last ?? DetailActionRow.playKey
        lastFocus = next
        guard !overlayShown, returning == key || FocusRestore.userMoves == movesOnPage else { return }
        returning = next
        moves = FocusRestore.userMoves
        Task { await FocusRestore.restore($focus, to: next, hold: 1, replacing: true) }
    }

    /// Asks the system for the page's default focus (Apple TV): given as soon as it can, as a push or an overlay's
    /// dismissal ends, also where focus stayed on the hidden tab bar.
    private func askSystemFocus() {
        #if os(tvOS)
        resetFocus(in: page)
        #endif
    }

    #if os(tvOS)
    /// Scrolls the page to where it rests for focus on `key`: its top for the hero's and the season chips' keys, the
    /// episode row's foot at the screen's bottom for an episode card's, which is where `PageStops` holds the focus
    /// engine's own scrolls too; this brings the page there where the engine doesn't scroll (focus coming up from the
    /// rows under the episodes). Focus on no key (those rows, or none on the page) leaves the page where the focus
    /// engine puts it.
    private func rest(_ scroller: ScrollViewProxy, focus key: String?) {
        // A director's name: `PageStops` has the page's end in view.
        guard let key, !key.hasPrefix(Self.factsId) else { return }
        withAnimation {
            if Self.episodeId(key) != nil {
                scroller.scrollTo(Self.episodeRowId, anchor: .bottom)
            } else {
                scroller.scrollTo(Self.heroId, anchor: .top)
            }
        }
    }
    #endif

    /// The episode id of an episode card's focus key; nil for any other key.
    private static func episodeId(_ key: String) -> String? {
        key.hasPrefix(episodePrefix) ? String(key.dropFirst(episodePrefix.count)) : nil
    }

    /// The rail's shelves: the episodes (`episodesRail`), the cast, the extras (a held Select opens an extra's menu)
    /// and the related hubs (ending in View all where they have more); then the studio, directors and rating, which take
    /// no focus (`PageStops` scrolls to them).
    @ViewBuilder
    private func rails(sides: CGFloat) -> some View {
        VStack(alignment: .leading, spacing: dimens.sectionSpacing) {
            if state.kind == .show {
                episodesRail(sides: sides)
            }
            if !state.cast.isEmpty {
                DetailCastRow(cast: state.cast, store: store, navigate: navigate)
            }
            DetailSupplements(state: state, store: store, menu: menu, navigate: navigate)
            if !state.info.isEmpty {
                // Its own name: the hero's block above is `detail.info`.
                DetailInformation(rows: state.info, focusStop: false, id: Self.factsId, personRoute: { store.personRoute(credit: $0) }, focus: $focus)
                    .padding(.horizontal, sides)
                    .onGeometryChange(for: CGFloat.self) { $0.frame(in: .named(Self.pageSpace)).minY } action: {
                        factsTop = $0 - dimens.sectionSpacing
                    }
                    .onDisappear { factsTop = nil }
            }
        }
        .environment(\.dimens.screenPadding, sides)
    }

    /// The episode of `list` focus enters the row on: the route's (`initialEpisodeId`), else the on-deck one, else the
    /// first.
    private func initialEpisode(in list: EpisodeListUi) -> String? {
        (list.rows.first { $0.id == state.initialEpisodeId } ?? list.rows.first { $0.onDeck } ?? list.rows.first)?.id
    }

    private func railHeader(_ title: String, sides: CGFloat) -> some View {
        Text(title)
            .font(.title3.weight(.semibold))
            .foregroundStyle(Palette.onBackground)
            .lineLimit(1)
            .accessibilityAddTraits(.isHeader)
            .padding(.horizontal, sides)
    }

    /// The season chips (a show's), then the selected season's episodes as cards; the next page loads as the last card
    /// shows. A heading names the season only where no chips do. The heading, the chips and a section's states sit
    /// `headerGap` apart; the cards `headingGap` under what is over them.
    @ViewBuilder
    private func episodesRail(sides: CGFloat) -> some View {
        VStack(alignment: .leading, spacing: Self.headerGap) {
            let chips = state.kind == .show && state.seasonsLoad == .content && state.seasons.count > 1
            if !chips {
                let season = state.seasons.indices.contains(Int(state.selectedSeason)) ? state.seasons[Int(state.selectedSeason)].title : nil
                railHeader(season ?? T.shared.libraries.groupings.episodes, sides: sides)
            }
            if state.kind == .show {
                DetailSectionLoad(state.seasonsLoad, error: T.shared.messages.seasonsLoadFailed, empty: T.shared.messages.noSeasonsFound, onRetry: store.retrySeasons) {
                    if state.seasons.count > 1 {
                        DetailSeasonChips(
                            seasons: state.seasons, selected: Int(state.selectedSeason), inset: sides,
                            onMenu: { store.openSeasonMenu($0, in: menu) }, focus: $focus
                        ) {
                            store.selectSeason(index: Int32($0))
                        }
                    }
                }
            }
            // Seasons that failed to load say so above, for the episodes too.
            if let list = state.episodes, state.seasonsLoad != .error {
                DetailSectionLoad(list.load, error: T.shared.messages.episodesLoadFailed, empty: T.shared.messages.noEpisodesFoundGeneral, onRetry: store.retryEpisodes) {
                    ScrollViewReader { reader in
                        SideScroll {
                            LazyHStack(alignment: .top, spacing: dimens.gutter) {
                                ForEach(list.rows, id: \.id) { row in
                                    DetailTvEpisodeCard(row: row, store: store, menu: menu, focus: $focus, key: Self.episodePrefix + row.id)
                                        .id(row.id)
                                        .onAppear {
                                            if list.hasMore, !list.moreFailed, row == list.rows.last { store.loadMoreEpisodes() }
                                        }
                                }
                                if list.moreFailed {
                                    Button(T.shared.common.retry, action: store.retryEpisodes)
                                        .accessibilityIdentifier("detail.section.retry")
                                } else if list.hasMore {
                                    ProgressView().frame(width: dimens.cardWidth(.wide) / 2)
                                }
                            }
                            .padding(.top, dimens.headingGap - Self.headerGap)
                            .padding(.bottom, dimens.focusRoom)
                        }
                        // Margins, not padding: a card scrolled to sits at the row's content inset, in line with the
                        // season chips.
                        .contentMargins(.horizontal, sides, for: .scrollContent)
                        .scrollClipDisabled()
                        .id(Self.episodeRowId)
                        #if os(tvOS)
                        .onGeometryChange(for: CGRect.self) { $0.frame(in: .named(Self.pageSpace)) } action: { episodeRow = $0 }
                        .onDisappear { episodeRow = nil }
                        #endif
                        .shelfFocusSection()
                        // Moving down into the row lands on the episode the route names, else the on-deck one, else the
                        // first; the row opens with the episode before it at its start, so that one shows whole.
                        .defaultFocus($focus, initialEpisode(in: list).map { Self.episodePrefix + $0 }, priority: .userInitiated)
                        .task(id: "\(state.selectedSeason)-\(initialEpisode(in: list) ?? "")") {
                            guard let initial = initialEpisode(in: list),
                                  let index = list.rows.firstIndex(where: { $0.id == initial }) else { return }
                            // Once the row has laid its cards out.
                            try? await Task.sleep(for: .milliseconds(100))
                            reader.scrollTo(list.rows[max(index - 1, 0)].id, anchor: .leading)
                        }
                    }
                }
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("detail.episodes")
    }

    /// Between the episodes' heading, the season chips and a section's states.
    #if os(tvOS)
    private static let headerGap: CGFloat = 12
    #else
    private static let headerGap: CGFloat = 8
    #endif
}

/// An episode's card on the TV rail: its still (`EpisodeThumbnail`, with its progress or watched check) in the card
/// button style, then "N. Title" and the metadata. Selecting it plays it; a long press of Select opens the episode's
/// shared menu. It takes focus as `key` of the page's `focus`.
private struct DetailTvEpisodeCard: View {
    let row: EpisodeRowUi
    let store: MediaDetailStore
    let menu: MediaMenu
    let focus: FocusState<String?>.Binding
    let key: String

    @Environment(\.dimens) private var dimens

    var body: some View {
        let width = dimens.cardWidth(.wide)
        let height = width * 9 / 16
        VStack(alignment: .leading, spacing: PosterCard.titleGap(artworkHeight: height)) {
            Button(action: { store.playEpisode(episodeId: row.id) }) {
                EpisodeThumbnail(row: row, size: CGSize(width: width, height: height))
                    .focusRing(radius: Radius.medium)
            }
            .cardButtonStyle()
            .focused(focus, equals: key)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(row.title)
            .accessibilityValue(row.metadata.joined(separator: ", "))
            .accessibilityIdentifier("detail.episode.\(row.id)")
            .mediaMenuTrigger({ store.openEpisodeMenu(row.id, in: menu) }, item: row)
            VStack(alignment: .leading, spacing: 2) {
                Text(row.title)
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(Palette.onBackground)
                    .lineLimit(1)
                Text(row.metadata.prefix(2).joined(separator: " · ").ifEmpty(" "))
                    .font(.caption)
                    .foregroundStyle(Palette.onSurfaceVariant)
                    .lineLimit(1)
            }
            .accessibilityHidden(true)
        }
        .frame(width: width, alignment: .leading)
    }
}

private extension String {
    func ifEmpty(_ fallback: String) -> String { isEmpty ? fallback : self }
}

#if os(tvOS)
/// The TV detail page's scroll. While its episode row shows (`row`, its frame in the page's content): the focus engine
/// scrolls a card it focuses to a sixth of the screen over the screen's bottom, past the place where the row's foot
/// meets the screen's bottom, and the hero's logo above went off the top. A target past that place by less than the
/// row's height (the engine's, for a card of the row) stops there; one further on (to the rows under the episodes, whose
/// cards lie more than that below) is left as it is. While the studio, directors and rating show under the rail (`facts`,
/// where the gap over them starts in the content): a target whose foot reaches that gap (the engine's for a card of the
/// last rail, or the episode row's stop when the episodes are the last rail) goes on to the page's end, so they show
/// whole though nothing in them may take focus.
private struct PageStops: ScrollTargetBehavior {
    let row: CGRect?
    let facts: CGFloat?

    func updateTarget(_ target: inout ScrollTarget, context: TargetContext) {
        if let row {
            let stop = max(row.maxY - context.containerSize.height, 0)
            if target.rect.minY > stop, target.rect.minY < stop + row.height {
                target.rect.origin.y = stop
            }
        }
        if let facts {
            let end = context.contentSize.height - context.containerSize.height
            // The page's top (the hero's, as Play or Up brings it) stays the top.
            if target.rect.minY > 0, target.rect.minY < end, target.rect.minY + context.containerSize.height >= facts - 1 {
                target.rect.origin.y = end
            }
        }
    }
}
#endif

/// The TV hero's information block as one button: no look of its own; focused, a light fill (the text colour at the
/// focus fill's alpha) with `radius` corners around it, without growing. Only focus that comes to it while `lit` lights
/// it: focus it held before stays unlit as `lit` turns on (it moves on to Play then).
private struct DetailInfoBlockStyle: ButtonStyle {
    let radius: CGFloat
    let lit: Bool

    func makeBody(configuration: Configuration) -> some View {
        Block(configuration: configuration, radius: radius, lit: lit)
    }

    private struct Block: View {
        let configuration: Configuration
        let radius: CGFloat
        let lit: Bool
        @Environment(\.isFocused) private var focused
        @State private var fill = false

        var body: some View {
            let shape = RoundedRectangle(cornerRadius: radius, style: .continuous)
            configuration.label
                .padding(radius)
                .background(Palette.onBackground.opacity(fill ? 0.12 : 0), in: shape)
                .contentShape(shape)
                .padding(-radius)
                .effectsAnimation(.easeOut(duration: 0.15), value: fill)
                .onChange(of: focused, initial: true) { _, now in fill = now && lit }
                #if os(tvOS)
                .tvPressed(configuration.isPressed)
                #else
                .opacity(configuration.isPressed ? 0.7 : 1)
                .focusRing(radius: radius)
                #endif
        }
    }
}

/// Everything the TV hero holds, none of it cut (the hero sheds and truncates): the title, an episode's own title, the
/// metadata and every quality label "  •  "-joined and wrapping, every score, the genres and the whole summary. The
/// body is one focus stop that Up and Down scroll by half its height. Its panel is `detail.infoPanel`.
struct DetailInfoSheet: View {
    let hero: DetailHeroUi
    let onClose: () -> Void

    @Environment(\.dimens) private var dimens

    var body: some View {
        SheetPage(id: "detail.infoSheet", title: hero.title, close: SheetAction(title: T.shared.common.close, id: "detail.infoSheet.close", action: onClose)) {
            PagedScroll { details(unit: dimens.unit) }
        }
    }

    private func details(unit: CGFloat) -> some View {
        let labels = hero.metadata + hero.qualityLabels
        return VStack(alignment: .leading, spacing: 0) {
            if let episodeTitle = hero.episodeTitle, !episodeTitle.isEmpty {
                Text(episodeTitle)
                    .font(.callout.weight(.bold))
                    .padding(.bottom, 6 * unit)
            }
            if !labels.isEmpty {
                Text(labels.joined(separator: "  •  "))
                    .font(.subheadline.weight(.semibold))
                    .fixedSize(horizontal: false, vertical: true)
            }
            if !hero.ratings.isEmpty || hero.ratingsLine {
                RatingsStrip(ratings: hero.ratings, textSize: 14, weight: .semibold, iconSize: 14, line: hero.ratingsLine)
                    .padding(.top, labels.isEmpty ? 0 : 6 * unit)
            }
            if !hero.genres.isEmpty {
                Text(hero.genres.joined(separator: "  •  "))
                    .font(.subheadline)
                    .foregroundStyle(Palette.onSurfaceVariant)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.top, 8 * unit)
            }
            if let summary = hero.summary, !summary.isEmpty {
                Text(summary)
                    .font(.callout)
                    .lineSpacing(8 * unit)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.top, 16 * unit)
            }
        }
        .foregroundStyle(Palette.onBackground)
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(EdgeInsets(top: 4 * unit, leading: 16 * unit, bottom: 24 * unit, trailing: 16 * unit))
    }
}
