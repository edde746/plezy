import SwiftUI
import PlezyKit

/// A movie's, show's, season's or episode's detail (`MediaDetailStore`): a spinner until the item (or the card it was
/// opened from) shows, the unavailable state when it fails (with Retry when the fetch may work again), then on a TV
/// the full-screen page (`DetailTvPage`),
/// elsewhere the page laid out per window (`DetailPage`). The store's messages show as toasts; once the item is deleted
/// the page leaves (`leavesWhenGone`). A shuffle's queue loading shows the loading dialog, its Cancel the store's.
struct MediaDetailScreen: View {
    let app: AppModel
    private let route: RouteMediaDetail

    @State private var model: StoreModel<MediaDetailStore, MediaDetailUiState>?
    @State private var message: String?
    @State private var watchlist: StoreModel<DetailWatchlistStore, DetailWatchlistUi?>?

    init(app: AppModel, route: RouteMediaDetail) {
        self.app = app
        self.route = route
        _model = State(initialValue: StoreModel(app.session.mediaDetail(route: route)) { $0.state })
        _watchlist = State(initialValue: StoreModel(app.session.detailWatchlist(route: route)) { $0.state })
    }

    var body: some View {
        if let model {
            let state = model.state.state
            let navigate: (any Route) -> Void = { app.navigator.navigate(route: $0) }
            let tv = app.appearance.state.tv
            // One spinner until there is an item to show.
            let loading = state.load != .error && (state.hero == nil || state.load != .content)
            ZStack {
                if state.load == .error {
                    ErrorStateView(message: state.loadError ?? T.shared.messages.mediaUnavailable, onRetry: state.canRetry ? { model.store.retry() } : nil)
                        .accessibilityIdentifier("detail.error")
                } else if let hero = state.hero, state.load == .content {
                    if tv {
                        DetailTvPage(
                            state: state, hero: hero, store: model.store, menu: app.session.mediaActions.menu,
                            navigate: navigate, menuShown: app.menu.open != nil || app.menu.prompt != nil
                        )
                    } else {
                        #if !os(tvOS)
                        DetailPage(state: state, hero: hero, store: model.store, menu: app.session.mediaActions.menu, navigate: navigate)
                        #endif
                    }
                }
                if loading {
                    LoadingStateView().accessibilityIdentifier("detail.loading")
                }
            }
            .toast(message, id: "detail.message") { message = nil }
            .launchingSheet(state.launching, onCancel: model.store.cancelLaunch)
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("detail.screen")
            .task { await model.state.observe() }
            .task { await watchlist?.state.observe() }
            .environment(watchlist)
            .onChange(of: watchlist?.state.state?.message) { _, text in
                guard let text else { return }
                message = text
                watchlist?.store.messageShown()
            }
            .onChange(of: state.message, initial: true) { _, text in
                guard let text else { return }
                message = text
                model.store.messageShown()
            }
            .leavesWhenGone(state.gone, route: route, app: app)
        }
    }
}

extension View {
    /// Leaves `route`'s screen once its content is `gone` (deleted), while it is the top screen: at once, or as soon as
    /// it is again (a screen or sheet over it closed, its destination shown again). Apple TV builds a pushed screen
    /// twice: the navigator's own top, read as it leaves, keeps the second copy from leaving the screen under it too.
    func leavesWhenGone(_ gone: Bool, route: any Route, app: AppModel) -> some View {
        let top = app.backStack.last.map { RouteKey(route: $0) == RouteKey(route: route) } ?? false
        return onChange(of: gone && top, initial: true) { _, leave in
            guard leave, RouteKey(route: app.navigator.current) == RouteKey(route: route) else { return }
            _ = app.navigator.back()
        }
    }
}

#if !os(tvOS)
/// The detail page on a phone, a tablet or the Mac, laid out as the Apple TV app's pages: one scrolling column on phones
/// and narrow windows (`DetailNarrowLayout`), the details and a show's episodes (another title's shelves) side by side
/// over the backdrop on wide windows (`DetailWideLayout`). The system's navigation bar carries Back, the page's title
/// once the page's own has scrolled under it (`titleBand`; on the Mac also the window's), and on phones the cast button
/// across from Back (`castInTopBar`).
/// A deep link's episode row or season chip (`MediaDetailUiState.initialFocus`) is scrolled to and focused once.
private struct DetailPage: View {
    let state: MediaDetailUiState
    let hero: DetailHeroUi
    let store: MediaDetailStore
    let menu: MediaMenu
    let navigate: (any Route) -> Void

    /// The episode row or season chip a deep link focuses first (`MediaDetailUiState.initialFocus`): "ep/<id>",
    /// "season/<id>".
    @FocusState private var focus: String?
    @State private var initialApplied = false
    /// The toasts' band at the screen's foot (`toastRoom`): the layouts take the page's height as it is without a toast,
    /// so nothing moves under one.
    @Environment(\.toastRoom) private var toastRoom

    var body: some View {
        GeometryReader { geometry in
            #if os(iOS)
            let sidebar = UIDevice.current.userInterfaceIdiom == .phone ? 0 : geometry.safeAreaInsets.leading
            #else
            let sidebar = geometry.safeAreaInsets.leading
            #endif
            let window = geometry.size.width + geometry.safeAreaInsets.leading + geometry.safeAreaInsets.trailing
            let size = CGSize(width: geometry.size.width, height: geometry.size.height + toastRoom)
            let parts = DetailParts(state: state, hero: hero, store: store, menu: menu, navigate: navigate, focus: $focus)
            ScrollViewReader { reader in
                Group {
                    if geometry.size.width >= DetailMetrics.widePageWidth, window >= DetailMetrics.wideWindowWidth {
                        DetailWideLayout(parts: parts, size: size, top: geometry.safeAreaInsets.top, sidebar: sidebar)
                    } else {
                        DetailNarrowLayout(parts: parts, width: size.width, height: size.height, insets: geometry.safeAreaInsets, sidebar: sidebar)
                    }
                }
                .task(id: state.actionsReady ? state.initialFocus : nil) { applyInitialFocus(reader) }
            }
        }
        .navigationTitle(hero.title)
        .inlineNavigationTitle()
        .castInTopBar(id: "detail.castTo")
    }

    /// Scrolls a deep link's episode row (else the season chips) to the middle of the page and focuses it, once, as the
    /// page shows them (`actionsReady`).
    private func applyInitialFocus(_ reader: ScrollViewProxy) {
        guard state.actionsReady, let target = state.initialFocus, !initialApplied else { return }
        initialApplied = true
        let key: String
        let anchor: String
        if let episodeId = target.episodeId {
            key = "ep/\(episodeId)"
            anchor = episodeId
        } else if let index = target.seasonIndex?.intValue, index < state.seasons.count {
            key = "season/\(state.seasons[index].id)"
            anchor = "seasons"
        } else {
            return
        }
        reader.scrollTo(anchor, anchor: .center)
        focus = key
    }
}

/// The metrics the detail page's layouts share.
enum DetailMetrics {
    /// Windows at least this wide whose page is at least `widePageWidth` put the details and the episodes side by side.
    static let wideWindowWidth: CGFloat = 1000
    static let widePageWidth: CGFloat = 840
    /// On wide windows a movie's details' column, and a show's until its episodes reach `episodesMaxWidth`, is at most
    /// this wide; past that a show's details take the rest of the window. The details' headline and information are at
    /// most this wide on every wide window, so their lines stay readable.
    static let infoMaxWidth: CGFloat = 560
    /// The episodes' column on wide windows is at most this wide; the details take the rest.
    static let episodesMaxWidth: CGFloat = 960
    /// An episode row's inset around its thumbnail and text: its hover and focus fill reach this far.
    static let rowInset: CGFloat = 12
}

/// What both layouts draw, from the page's state.
@MainActor
private struct DetailParts {
    let state: MediaDetailUiState
    let hero: DetailHeroUi
    let store: MediaDetailStore
    let menu: MediaMenu
    let navigate: (any Route) -> Void
    let focus: FocusState<String?>.Binding

    var hasEpisodes: Bool { state.kind == .show }

    /// The page has a cast (`shelves`).
    var hasShelves: Bool { !state.cast.isEmpty }

    /// The headline, under the poster where the item has no backdrop.
    func headline(centred: Bool, logo: DetailLogoBox) -> some View {
        VStack(alignment: centred ? .center : .leading, spacing: 20) {
            if hero.backdrops.isEmpty, let poster = hero.poster {
                let posterWidth: CGFloat = centred ? 120 : 160
                let posterSize = CGSize(width: posterWidth, height: posterWidth * 1.5)
                RemoteImage(artwork: poster, size: posterSize) { _ in EmptyView() }
                    .background(Palette.surfaceContainerHigh)
                    .frame(width: posterSize.width, height: posterSize.height)
                    .clipShape(RoundedRectangle(cornerRadius: Radius.medium, style: .continuous))
                    .accessibilityHidden(true)
            }
            DetailHeadline(state: state, hero: hero, store: store, menu: menu, centred: centred, logo: logo)
        }
    }

    func episodes(thumbnailWidth: CGFloat) -> some View {
        DetailEpisodesSection(state: state, store: store, menu: menu, thumbnailWidth: thumbnailWidth, focus: focus)
    }

    /// The cast, a shelf; the information follows it.
    func shelves() -> some View {
        VStack(alignment: .leading, spacing: 24) {
            if !state.cast.isEmpty {
                DetailCastRow(cast: state.cast, store: store, navigate: navigate)
            }
        }
    }

    /// The extras and the related hubs, each a shelf, last in their column: they come a while after the item (their own
    /// requests), so where they land moves nothing already on the page.
    func supplements() -> some View {
        VStack(alignment: .leading, spacing: 24) {
            DetailSupplements(state: state, store: store, menu: menu, navigate: navigate)
        }
    }

    /// Whether the page has extras or related hubs (`supplements`).
    var hasSupplements: Bool { !state.extras.isEmpty || !state.related.isEmpty }
}

/// Phones and narrow windows: one scrolling page. The backdrop across the top, under the navigation bar, fading to the
/// background under the title; the title, the metadata line, the ratings and the actions centred over its foot; then
/// the overview, a show's season chips and the season's episodes, the cast, the information, then the extras and the
/// related hubs. Once the title has scrolled under the navigation bar (on the Mac the toolbar), a bar with it fades in
/// over the page (`titleBand`). Until the action row's buttons are known (`actionsReady`) only the backdrop and the
/// title show: the rest comes in together then.
private struct DetailNarrowLayout: View {
    let parts: DetailParts
    let width: CGFloat
    let height: CGFloat
    let insets: EdgeInsets
    let sidebar: CGFloat

    @Environment(\.screenSides) private var sides
    @Environment(\.dimens) private var dimens
    @Environment(\.formFactor) private var formFactor
    @State private var logoShown = false

    var body: some View {
        let hero = parts.hero
        let backdrop = !hero.backdrops.isEmpty
        let heroHeight = min(width * 9 / 16, height / 2) + insets.top
        let top = max(heroHeight - 96, insets.top + 12)
        let backdropHeight = heroHeight + 40
        let logoWidth = min((width - sides.horizontal) * 0.8, DetailMetrics.infoMaxWidth)
        let titleTop = backdrop ? top : insets.top + 12
        #if os(macOS)
        let logo = DetailLogoBox(width: logoWidth, height: 140)
        let style = DetailBackdrop.Style.top(barFoot: insets.top / backdropHeight, headline: top / backdropHeight)
        #else
        // The logo grows up from the slot's foot into the picture, to 140 high, stopping under Back.
        let logo = DetailLogoBox(
            width: logoWidth, height: min(140, titleTop + DetailLogoBox.narrowSlot - insets.top - 8), slot: DetailLogoBox.narrowSlot
        )
        let slotFoot = top + DetailLogoBox.narrowSlot
        // Under a logo the fade is lightest at its top and dark from the line under it; under a name (or one standing in
        // for a logo that failed) it comes back in at the name's head and is dark from its first line's foot.
        let style = logoShown
            ? DetailBackdrop.Style.soft(
                height: backdropHeight, statusBar: insets.top / backdropHeight, titleTop: (slotFoot - logo.height) / backdropHeight,
                titleFoot: (slotFoot + 14) / backdropHeight, logo: true
            )
            : hero.logo == nil
            ? DetailBackdrop.Style.soft(
                height: backdropHeight, statusBar: insets.top / backdropHeight, titleTop: top / backdropHeight, titleFoot: (top + 41) / backdropHeight, logo: false
            )
            // The name standing in for a failed logo stands on the slot's foot and can rise to the logo's box top: its first
            // line there.
            : DetailBackdrop.Style.soft(
                height: backdropHeight, statusBar: insets.top / backdropHeight,
                titleTop: (slotFoot - logo.height) / backdropHeight, titleFoot: min(slotFoot, slotFoot - logo.height + 41) / backdropHeight, logo: false
            )
        #endif
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                // Leading-aligned: the backdrop is wider than the page by the trailing safe area (iOS 27.1's vertical
                // bar, a sensor housing); centred, the headline would sit off the page's centre, under that bar.
                ZStack(alignment: .topLeading) {
                    if backdrop {
                        // The safe area's top is the status bar's and the navigation bar's: the bars' foot.
                        DetailBackdrop(backdrops: hero.backdrops, style: style, sidebar: sidebar)
                            .frame(width: insets.leading + width + insets.trailing, height: backdropHeight)
                            .padding(.leading, -insets.leading)
                    }
                    parts.headline(centred: true, logo: logo)
                        .padding(sides.insets)
                        .frame(width: width)
                        .padding(.top, titleTop)
                }
                if parts.state.actionsReady {
                    if parts.hasEpisodes {
                        parts.episodes(thumbnailWidth: formFactor == .compact ? 128 : 176)
                            .padding(.leading, sides.leading - DetailMetrics.rowInset)
                            .padding(.trailing, sides.trailing - DetailMetrics.rowInset)
                            .padding(.top, dimens.sectionSpacing)
                    }
                    if parts.hasShelves {
                        parts.shelves()
                            .padding(.top, dimens.sectionSpacing)
                    }
                    if !parts.state.info.isEmpty {
                        DetailInformation(rows: parts.state.info, personRoute: { parts.store.personRoute(credit: $0) })
                            .padding(sides.insets)
                            .padding(.top, dimens.sectionSpacing)
                    }
                    if parts.hasSupplements {
                        parts.supplements()
                            .padding(.top, dimens.sectionSpacing)
                    }
                }
            }
            .frame(width: width, alignment: .leading)
            .padding(.leading, insets.leading)
            .padding(.bottom, dimens.sectionSpacing * 2)
        }
        .scrollIndicators(.hidden)
        .ignoresSafeArea(edges: [.top, .horizontal])
        .titleBand(hero.title, top: insets.top)
        .onPreferenceChange(DetailLogoShown.self) { logoShown = $0 }
    }
}

/// Where the detail's title (its logo or name) is, for the bar that names the page once it has scrolled away.
struct DetailTitleFrame: PreferenceKey {
    static var defaultValue: Anchor<CGRect>? { nil }

    static func reduce(value: inout Anchor<CGRect>?, nextValue: () -> Anchor<CGRect>?) {
        value = value ?? nextValue()
    }
}

extension View {
    /// The page's navigation title (`title`) in the bar once the page's own title (`DetailTitleFrame`) has scrolled
    /// under the bar, `top` tall (the safe area's top), the page naming itself until then.
    ///
    /// On iOS the system's own bar, as Settings' pages have it: its title inline, the page's content scrolled up under
    /// it behind the hard scroll edge effect, Back and the bar's items (the cast button) on the bar's glass. Over the
    /// art at the top of a page that starts under the bar (Detail's, the catalog's) the bar shows nothing but its items,
    /// until the page scrolls. Beside iOS 27.1's vertical bar (the iPhone Duo) the system places the bar's items in the
    /// bar's column, so the bar itself would come only with its title and push the page down by its height against the
    /// scroll: there the page keeps naming itself at every scroll position (`titleInContent`) and the bar never comes.
    ///
    /// On the Mac a bar of the page's own (`DetailTitleBar`) fades in over the page as the title goes under the toolbar,
    /// on the toolbar's band over the band's fade, which it draws under itself as a header row does (`HeaderRowKey`):
    /// the screen's fade, drawn over the screen, covered the bar and its title, the title near black on the band.
    func titleBand(_ title: String, top: CGFloat) -> some View {
        #if os(macOS)
        overlayPreferenceValue(DetailTitleFrame.self) { anchor in
            GeometryReader { proxy in
                let frame = anchor.map { proxy[$0] }
                let head = frame?.minY ?? .infinity
                let foot = frame?.maxY ?? .infinity
                DetailTitleBar(
                    title: title, height: top, shown: min(max((top - foot) / 40, 0), 1), cover: min(max((top - head) / 16, 0), 1)
                )
            }
            .background(alignment: .top) { TitleBandFade(height: top) }
            // From the screen's top, as the page's own coordinates are, clear of the sidebar, which the leading safe
            // area holds.
            .ignoresSafeArea(edges: .top)
        }
        .preference(key: HeaderRowKey.self, value: true)
        .titleInContent()
        #elseif os(iOS)
        modifier(TitleInBarOnScroll(top: top))
        #else
        self
        #endif
    }

    #if os(macOS)
    /// A scroll view's content whose page names itself (`DetailTitleFrame`), the scroll view `viewport` tall: taller
    /// than the scroll view, but not by enough for its title to go the 40 points under the bar that show the bar whole
    /// (`titleBand`), it gets that room at its foot, so the bar never stops part way, covering the page's title
    /// without naming the page. Content that fits doesn't scroll, and its title never goes under the bar.
    func titleScrollRoom(viewport: CGFloat) -> some View {
        modifier(TitleScrollRoom(viewport: viewport))
    }
    #endif
}

#if os(macOS)
private struct TitleScrollRoom: ViewModifier {
    let viewport: CGFloat

    /// The content's own height and its title's foot in it.
    @State private var natural: CGFloat = 0
    @State private var foot: CGFloat = 0

    func body(content: Content) -> some View {
        content
            .backgroundPreferenceValue(DetailTitleFrame.self) { anchor in
                GeometryReader { proxy in
                    Color.clear.onChange(of: anchor.map { proxy[$0].maxY } ?? 0, initial: true) { _, y in foot = y }
                }
            }
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { natural = $0 }
            .frame(minHeight: natural > viewport ? max(natural, viewport + foot + 40) : nil, alignment: .top)
    }
}
#endif

#if os(macOS)
/// The toolbar's band under the bar naming the page (`titleBand`), `height` tall, as the screen draws it where no row
/// sits on it (`windowToolbarBand`, macOS 26 and later): the fade of the content scrolled up under it, and the title
/// bar's drag area.
private struct TitleBandFade: View {
    let height: CGFloat

    @Environment(\.bandScrolled) private var scrolled

    var body: some View {
        if #available(macOS 26, *) {
            ZStack(alignment: .top) {
                ScrollEdgeFade.under(height, shown: scrolled)
                WindowDragArea().frame(height: height)
            }
        }
    }
}
#endif

#if os(iOS)
/// `titleBand` on iOS: the system's hard scroll edge effect once the page's title has started under the bar (over the
/// art above it the bar stays clear), and the bar's title once the page's title has gone under it; beside the vertical
/// bar, whose column holds Back and the bar's items, never the bar's title, which would bring the bar and with it a
/// taller top safe area.
private struct TitleInBarOnScroll: ViewModifier {
    let top: CGFloat

    @Environment(\.verticalBarEdge) private var verticalBar

    /// How far the page's title has gone under the bar: 0 not at all, 1 started, 2 whole.
    @State private var under = 0

    func body(content: Content) -> some View {
        let tracked = content
            .backgroundPreferenceValue(DetailTitleFrame.self) { anchor in
                GeometryReader { proxy in
                    let frame = anchor.map { proxy[$0] }
                    let reached = frame.map { ($0.minY < top ? 1 : 0) + ($0.maxY < top ? 1 : 0) } ?? 0
                    Color.clear.onChange(of: reached, initial: true) { _, reached in under = reached }
                }
                // From the window's top, as `top` is.
                .ignoresSafeArea(edges: .top)
            }
        if #available(iOS 26, *) {
            tracked
                .toolbarTitleHidden(under < 2 || verticalBar != nil)
                .scrollEdgeEffectStyle(.hard, for: .top)
                .scrollEdgeEffectHidden(under < 1, for: .top)
        } else if #available(iOS 18, *) {
            tracked.toolbarTitleHidden(under < 2 || verticalBar != nil)
        } else {
            tracked.titleInContent()
        }
    }
}
#endif

#if os(macOS)
/// The bar behind the Mac's toolbar's buttons, `height` tall: the bar material with the item's `title`, as much as
/// `shown` (0 to 1, fading in over the 40 points the page scrolls once its title has gone under the bar), as the Apple
/// TV app's pages: the material over the first half, covering the page's own title, then the bar's title over the
/// second, so the two titles never show at once. The material shows at least as much as `cover` (how far the page's
/// title has started under the bar, `titleBand`), so the part of the title under the bar is hidden from the start. The
/// title follows Back, where the toolbar puts a title. Over the page: it takes no room and no touches. Identifier
/// `detail.titleBar`, its value how far it shows.
struct DetailTitleBar: View {
    let title: String
    let height: CGFloat
    let shown: CGFloat
    var cover: CGFloat = 0

    /// Where the toolbar's title starts past Back, from the page's leading edge.
    private static let titleStart: CGFloat = 48

    var body: some View {
        if shown > 0 || cover > 0 {
            VStack(spacing: 0) {
                ZStack(alignment: .leading) {
                    Rectangle().fill(.bar)
                    Text(title)
                        .font(.headline)
                        .lineLimit(1)
                        .foregroundStyle(Palette.onBackground)
                        // Past Back, as the toolbar's own title.
                        .padding(.leading, Self.titleStart)
                        .padding(.trailing, 16)
                        .opacity(max(shown * 2 - 1, 0))
                }
                .frame(height: height)
                Divider()
            }
            .opacity(max(min(shown * 2, 1), cover))
            .ignoresSafeArea(edges: .top)
            .allowsHitTesting(false)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(title)
            .accessibilityValue(String(format: "%.2f", shown))
            .accessibilityIdentifier("detail.titleBar")
        }
    }
}
#endif

/// Wide windows: the backdrop behind the whole window, dark at the leading edge and the bottom. The details in a
/// column at the leading edge, the information under them; beside them a show's episodes, else (a movie, an episode
/// with a cast) its cast, extras and related titles, in a column at most `DetailMetrics.episodesMaxWidth` wide, the
/// backdrop dimmed under it, the details' column taking what it leaves; a show's shelves (and a title's without a cast)
/// go under its details, the extras and related titles after the information.
/// The headline and the information are at most `DetailMetrics.infoMaxWidth`. An item with nothing beside its details
/// starts them lower, under the backdrop's picture. On the Mac each column is a focus section, and once the details'
/// title has scrolled under the toolbar (`top` tall), a bar with it fades in over the page (`titleBand`). Until the
/// action row's buttons are known (`actionsReady`) only the backdrop and the title show.
private struct DetailWideLayout: View {
    let parts: DetailParts
    let size: CGSize
    let top: CGFloat
    let sidebar: CGFloat

    @Environment(\.dimens) private var dimens
    @Environment(\.screenSides) private var sides

    var body: some View {
        let series = parts.hasEpisodes
        // A title without episodes puts its shelves beside its details, as a show its episodes.
        let shelvesBeside = !series && parts.hasShelves
        let beside = series || shelvesBeside
        let usable = max(size.width - sides.horizontal, 0)
        let gap: CGFloat = 40
        let baseWidth = beside ? min(max(usable * 0.4, 340), DetailMetrics.infoMaxWidth) : min(usable, DetailMetrics.infoMaxWidth)
        let sideWidth = min(max(usable - baseWidth - gap, 0), DetailMetrics.episodesMaxWidth)
        // Past the side column's cap the details take the rest.
        let infoWidth = beside ? max(usable - gap - sideWidth, baseWidth) : baseWidth
        let textWidth = min(infoWidth, DetailMetrics.infoMaxWidth)
        let columnWidth = beside ? infoWidth : usable
        let reach = dimens.focusRoom
        let columnTop: CGFloat = beside || parts.hero.backdrops.isEmpty ? 16 : max(size.height * 0.3, 16)
        HStack(alignment: .top, spacing: gap - 2 * reach) {
            ScrollView {
                VStack(alignment: .leading, spacing: 20) {
                    parts.headline(centred: false, logo: DetailLogoBox(width: textWidth, height: 180))
                        .frame(width: textWidth, alignment: .leading)
                    if parts.state.actionsReady {
                        if !shelvesBeside && parts.hasShelves {
                            // The shelves scroll across the column, their headings at its start.
                            parts.shelves()
                                .environment(\.dimens.screenPadding, 0)
                                .padding(.vertical, 8)
                        }
                        if !parts.state.info.isEmpty {
                            DetailInformation(rows: parts.state.info, personRoute: { parts.store.personRoute(credit: $0) }).frame(width: textWidth, alignment: .leading)
                        }
                        if !shelvesBeside && parts.hasSupplements {
                            parts.supplements()
                                .environment(\.dimens.screenPadding, 0)
                                .padding(.vertical, 8)
                        }
                    }
                }
                .frame(width: columnWidth, alignment: .leading)
                .padding(.top, columnTop)
                .padding(.bottom, dimens.sectionSpacing * 2)
                .padding(.horizontal, reach)
                #if os(macOS)
                .titleScrollRoom(viewport: size.height)
                #endif
            }
            .scrollIndicators(.hidden)
            .frame(width: columnWidth + 2 * reach)
            .shelfFocusSection()
            if beside && parts.state.actionsReady {
                ScrollView {
                    Group {
                        if series {
                            parts.episodes(thumbnailWidth: 176)
                        } else {
                            VStack(alignment: .leading, spacing: 24) {
                                parts.shelves()
                                parts.supplements()
                            }
                            .environment(\.dimens.screenPadding, 0)
                            .frame(width: sideWidth, alignment: .leading)
                        }
                    }
                    .padding(.horizontal, reach)
                    .padding(.vertical, 16)
                    .padding(.bottom, dimens.sectionSpacing * 2)
                }
                .scrollIndicators(.hidden)
                .frame(width: sideWidth + 2 * reach)
                .shelfFocusSection()
            }
            Spacer(minLength: 0)
        }
        .padding(.leading, sides.leading - reach)
        .padding(.trailing, sides.trailing - reach)
        .background {
            DetailBackdrop(backdrops: parts.hero.backdrops, style: .wide(dimmed: beside), sidebar: sidebar).ignoresSafeArea()
        }
        // The bar names the page once its title has scrolled under it, as on narrow pages.
        .titleBand(parts.hero.title, top: top)
    }
}

/// The item's backgrounds in turn (`CyclingBackdrop`), fading into the page: `top` across the top of a narrow page
/// (`HeroScrim.top`), `wide` behind the whole window (dark at the leading edge and the bottom; dimmed under a show's
/// episodes). Under a sidebar (iPad's, the Mac's) it is dimmed from its leading edge to three times the sidebar's width,
/// so the sidebar's labels read over a bright picture.
struct DetailBackdrop: View {
    enum Style {
        case top(barFoot: CGFloat, headline: CGFloat)
        case soft(height: CGFloat, statusBar: CGFloat, titleTop: CGFloat, titleFoot: CGFloat, logo: Bool)
        case wide(dimmed: Bool)
    }

    let backdrops: [Artwork]
    let style: Style
    let sidebar: CGFloat

    var body: some View {
        let black = Palette.background
        Color.clear
            .overlay { CyclingBackdrop(backdrops: backdrops, alignment: .top) }
            .clipped()
            .overlay {
                switch style {
                case .top(let barFoot, let headline):
                    HeroScrim.top(black, barFoot: barFoot, headline: headline)
                case .soft(let height, let statusBar, let titleTop, let titleFoot, let logo):
                    HeroScrim.soft(black, height: height, statusBar: statusBar, titleTop: titleTop, titleFoot: titleFoot, logo: logo)
                case .wide(let dimmed):
                    ZStack {
                        if dimmed { black.opacity(0.7) }
                        LinearGradient(
                            stops: [
                                .init(color: black.opacity(0.92), location: 0),
                                .init(color: black.opacity(0.75), location: 0.3),
                                .init(color: black.opacity(0.1), location: 0.65),
                                .init(color: black.opacity(0), location: 1),
                            ],
                            startPoint: .leading, endPoint: .trailing
                        )
                        LinearGradient(
                            stops: [.init(color: black.opacity(0), location: 0.55), .init(color: black, location: 1)],
                            startPoint: .top, endPoint: .bottom
                        )
                    }
                }
            }
            .overlay(alignment: .leading) {
                if sidebar > 0 {
                    LinearGradient(colors: [black.opacity(0.95), black.opacity(0)], startPoint: .leading, endPoint: .trailing)
                        .frame(width: sidebar * 3)
                }
            }
            .clipped()
            .background(black)
    }
}
#endif

/// The dimming of a narrow page's picture across its top (a media item's, a catalog title's), towards the background
/// (`color`) where something is drawn over it.
enum HeroScrim {
    /// Behind the status bar and the navigation bar, down to `barFoot` of the picture's height, so Back and the cast
    /// button (their glass takes the colour under it) stand ≥3:1 from it; and from `headline`, where the title starts,
    /// to its foot, the background there, so the title and the facts (the theme's text colour) stand ≥4.5:1 from it
    /// even on a white or a black picture. Clear between the two, each side easing into it so neither reads as a band's
    /// edge.
    static func top(_ color: Color, barFoot: CGFloat, headline: CGFloat) -> LinearGradient {
        let headline = max(min(headline, 0.9), 0.2)
        let bars = min(barFoot, headline)
        return LinearGradient(
            stops: [
                .init(color: color.opacity(0.6), location: 0),
                .init(color: color.opacity(0.55), location: bars),
                .init(color: color.opacity(0), location: bars + (headline - bars) / 2),
                .init(color: color.opacity(0.6), location: headline),
                .init(color: color.opacity(0.8), location: headline + (1 - headline) / 2),
                .init(color: color, location: 1),
            ],
            startPoint: .top, endPoint: .bottom
        )
    }

    /// A media item's narrow page, every length a share of the picture's height, in one soft curve with no edge anywhere:
    /// 0.6 at the top and 0.55 at the bars' foot (`statusBar`), so the status bar's icons and the bar's buttons stand
    /// ≥3:1; easing out to 0.2 and back in, in one ease, to 0.85 at `titleFoot`, so the lines under the title read ≥4.5:1
    /// even on a white or a black picture. Above a name (from `titleTop`) the low lies halfway and the ease passes the
    /// name's top at about 0.65, its first line ≥3:1, reaching 0.85 at that line's foot; above a `logo` the low lies at
    /// the logo's top, which carries itself, and the ease reaches 0.85 at the line under the logo's box. The page's
    /// colour at the foot. Every piece is eased at both ends (smootherstep), meeting the next with no change of slope.
    static func soft(_ color: Color, height: CGFloat, statusBar: CGFloat, titleTop: CGFloat, titleFoot: CGFloat, logo: Bool) -> LinearGradient {
        // A short picture can end above the title's foot: the fade then ends at the picture's.
        let bar = min(statusBar, 1)
        let foot = min(max(titleFoot, bar), 1)
        let title = min(max(titleTop, bar), foot)
        let low = logo ? title : (bar + title) / 2
        // Without bars over it (a window) the top needs nothing.
        let atBar = bar > 0 ? 0.55 : softLow
        // Over a short way down (a raised logo close under the bars in landscape) the curve dips only as far as it can
        // without turning faster than 0.0025 a point²: a smootherstep of depth d over L turns at most 5.77·d/L².
        let way = Double((low - bar) * height)
        let lowest = max(softLow, atBar - 0.0025 / 5.77 * way * way)
        let pieces: [(CGFloat, CGFloat, Double, Double)] = [(0, bar, 0.6, atBar), (bar, low, atBar, lowest), (low, foot, lowest, 0.85), (foot, 1, 0.85, 1)]
        let stops = pieces.filter { $0.1 > $0.0 }.flatMap { start, end, from, to in
            (0...softSteps).map { i -> Gradient.Stop in
                let t = Double(i) / Double(softSteps)
                let eased = t * t * t * (t * (6 * t - 15) + 10)
                return .init(color: color.opacity(from + (to - from) * eased), location: start + (end - start) * t)
            }
        }
        return LinearGradient(stops: stops, startPoint: .top, endPoint: .bottom)
    }

    /// How light `soft` gets between the bars and the title.
    private static let softLow = 0.2
    private static let softSteps = 32
}

/// Where a detail's clear logo goes: fitted in `width` × `height`. With a `slot`, the logo takes that height in the
/// layout, whether it loads, loads late or fails, and rises above it from its foot (a narrow page's, into the picture);
/// without one it takes between half its box and the box as the layout offers.
struct DetailLogoBox {
    var width: CGFloat
    var height: CGFloat
    var slot: CGFloat? = nil

    /// A narrow page's title slot under a logo.
    static let narrowSlot: CGFloat = 70
}

/// The item's clear logo, fitted in `box`; without one (or when it fails) its title in bold, shrinking to fit three
/// lines.
struct DetailTitleArt: View {
    let hero: DetailHeroUi
    let centered: Bool
    let box: DetailLogoBox
    let fontSize: CGFloat

    /// The title grows with Dynamic Type as the large title does; shrinking to fit, it keeps to 0.6 of that size.
    @ScaledMetric(relativeTo: .largeTitle) private var scale: CGFloat = 1
    /// The logo's load failed (or it has no address): the title stands in for it.
    @State private var failed = false

    var body: some View {
        let title = Text(hero.title)
            .font(.system(size: fontSize * scale, weight: .bold))
            .foregroundStyle(Palette.onBackground)
            .multilineTextAlignment(centered ? .center : .leading)
            .lineLimit(3)
            .minimumScaleFactor(0.6)
            .accessibilityAddTraits(.isHeader)
            .accessibilityIdentifier("detail.title")
        if let logo = hero.logo {
            let image = RemoteImage(artwork: logo, contentMode: .fit, alignment: centered ? .bottom : .bottomLeading, logo: .title) { failed in
                if failed { title.frame(maxHeight: .infinity, alignment: .bottom) }
            } onResult: { outcome in
                failed = outcome != .loaded
            }
            Group {
                if let slot = box.slot {
                    Color.clear
                        .frame(maxWidth: box.width)
                        .frame(height: slot)
                        .overlay(alignment: centered ? .bottom : .bottomLeading) { image.frame(height: box.height) }
                } else {
                    image.frame(maxWidth: box.width, minHeight: box.height / 2, maxHeight: box.height)
                }
            }
            .accessibilityElement()
            .accessibilityLabel(hero.title)
            .accessibilityAddTraits(.isHeader)
            .accessibilityIdentifier("detail.title")
            .preference(key: DetailLogoShown.self, value: !failed)
        } else {
            title
        }
    }
}

/// Whether the detail's title shows as its logo: not while it has none, or once it failed.
struct DetailLogoShown: PreferenceKey {
    static let defaultValue = false

    static func reduce(value: inout Bool, nextValue: () -> Bool) {
        value = value || nextValue()
    }
}
