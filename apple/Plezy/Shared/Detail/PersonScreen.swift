import SwiftUI
import PlezyKit

/// An actor's screen (`PersonStore`), titled with their name in its header, not in the navigation bar
/// (`pageTitle(_:inContent:)`: on Apple TV the bar's title would take the room the header shows in): their round
/// portrait beside the name and the character they played, the facts (born, died, birthplace), the biography (three
/// lines, then More),
/// then "N titles" over the grid of their titles on that server (`PagedGrid`, each card telling VoiceOver its row and
/// column). A title opens its screen; its item menu is the shared one (a long press, a right click, a held Select).
/// Focus moves through the system's focus engine: Up from the grid's first row
/// reaches the biography's More, then the navigation bar; Back leaves. Until the details and the first page of titles
/// are in (`PersonUiState.settled`) the screen shows its spinner alone (`person.loading`).
struct PersonScreen: View {
    let app: AppModel

    @State private var model: StoreModel<PersonStore, PersonUiState>?

    init(app: AppModel, route: RoutePerson) {
        self.app = app
        _model = State(initialValue: StoreModel(app.session.person(route: route)) { $0.state })
    }

    var body: some View {
        if let model {
            let state = model.state.state
            PersonPageView(
                app: app,
                id: "person",
                settled: state.settled,
                name: state.name,
                subtitle: state.characterName,
                image: state.image,
                facts: state.facts,
                biography: state.biography,
                titleCount: state.titleCount,
                grid: { _ in state.grid },
                onOpen: { card in if let route = model.store.routeFor(cardId: card.id) { app.navigator.navigate(route: route) } },
                onMenu: { card in
                    if let item = model.store.item(cardId: card.id) {
                        app.session.mediaActions.menu.open(
                            item: item,
                            place: MenuPlace(continueWatching: false, collectionId: nil, seriesId: nil, albumId: nil, artistId: nil),
                            extras: [],
                            playTrailer: nil,
                            onRow: []
                        )
                    }
                },
                onReach: { model.store.ensureLoaded(index: Int32($0)) },
                onRetry: model.store.retry
            )
            .task { await model.state.observe() }
        }
    }
}

/// Shared layout for `PersonScreen` (library) and `SeerrPersonScreen` (catalog).
struct PersonPageView: View {
    let app: AppModel
    let id: String
    let settled: Bool
    let name: String
    let subtitle: String?
    let image: Artwork?
    let facts: [InfoRowUi]
    let biography: String?
    let titleCount: String?
    let grid: (Bool) -> PagedGridUi
    let onOpen: (MediaCardUi) -> Void
    var onMenu: ((MediaCardUi) -> Void)? = nil
    let onReach: (Int) -> Void
    let onRetry: () -> Void

    @Environment(\.dimens) private var dimens
    @Environment(\.screenSides) private var screenSides

    var body: some View {
        Group {
            if settled {
                page
            } else {
                LoadingStateView().accessibilityIdentifier("\(id).loading")
            }
        }
        #if os(iOS)
        // The bar names the page once the header has scrolled under it, beside the vertical bar never (`titleBand`).
        .navigationTitle(name)
        .inlineNavigationTitle()
        #else
        .pageTitle(name, inContent: true)
        #endif
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("\(id).screen")
    }

    private var page: some View {
        let appearance = app.appearance.state
        return GeometryReader { proxy in
            let unit = dimens.unit
            let tv = appearance.tv
            let sides = screenSides.leading
            let cells = dimens.grid(width: proxy.size.width - 2 * sides, shape: .poster, appearance: appearance)
            ScrollView(.vertical) {
                VStack(alignment: .leading, spacing: 16 * unit) {
                    PersonHeader(image: image, name: name, subtitle: subtitle, id: id)
                    if !facts.isEmpty {
                        DetailInformation(rows: facts)
                    }
                    if let biography {
                        DetailOverview(text: biography, id: "\(id).biography")
                    }
                    if let count = titleCount {
                        Text(count)
                            .font(.title3.weight(.semibold))
                            .foregroundStyle(Palette.onBackground)
                            .accessibilityAddTraits(.isHeader)
                            .accessibilityIdentifier("\(id).count")
                    }
                    PagedGrid(
                        grid: grid(tv), shape: .poster, cells: cells, emptyMessage: T.shared.discover.noContentAvailable,
                        caption: !(tv && appearance.tvFullCardLayout),
                        onOpen: onOpen,
                        onMenu: onMenu,
                        onReach: onReach,
                        onRetry: onRetry
                    )
                }
                .padding(.horizontal, sides)
                .padding(.vertical, dimens.sectionSpacing)
            }
            .scrollIndicators(.hidden)
            #if os(iOS)
            .titleBand(name, top: proxy.safeAreaInsets.top)
            #endif
        }
    }
}

/// A person page's header: their round portrait beside their name and `subtitle` (the character they played, what they
/// are known for). Identifiers `<id>.header` and `<id>.name`.
struct PersonHeader: View {
    let image: Artwork?
    let name: String
    let subtitle: String?
    let id: String

    @Environment(\.dimens) private var dimens

    var body: some View {
        let unit = dimens.unit
        HStack(spacing: 16 * unit) {
            ZStack {
                Palette.surfaceContainerHighest
                RemoteImage(artwork: image) { failed in
                    if failed { ArtworkPlaceholder(kind: .person) }
                }
            }
            .frame(width: 80 * unit, height: 80 * unit)
            .clipShape(Circle())
            .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 4 * unit) {
                PageHeading(title: name, id: "\(id).name")
                if let subtitle {
                    Text(subtitle)
                        .font(.subheadline)
                        .foregroundStyle(Palette.onSurfaceVariant)
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        #if os(iOS)
        .anchorPreference(key: DetailTitleFrame.self, value: .bounds) { $0 }
        #endif
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("\(id).header")
    }
}
