import SwiftUI
import PlezyKit

/// A person's Seerr page, opened from a Seerr title's cast, laid out as the library's person page (`PersonScreen`):
/// titled with their name in its header, their round portrait beside the name and what they are known for, the facts
/// (born, died, birthplace), the biography (three lines, then More), then "N titles" over the grid of their titles as
/// Explore's catalog cards, Seerr's availability among their badges (`PagedGrid`). A title opens its catalog detail.
/// Until the first load ends (`SeerrPersonUiState.settled`) the spinner alone (`seerrPerson.loading`); a failed load
/// shows its error with Retry under the header. Focus moves through the system's focus engine.
struct SeerrPersonScreen: View {
    let app: AppModel

    @State private var model: StoreModel<SeerrPersonStore, SeerrPersonUiState>?

    init(app: AppModel, route: RouteSeerrPerson) {
        self.app = app
        _model = State(initialValue: StoreModel(app.session.seerrPerson(route: route)) { $0.state })
    }

    var body: some View {
        if let model {
            let state = model.state.state
            PersonPageView(
                app: app,
                id: "seerrPerson",
                settled: state.settled,
                name: state.name,
                subtitle: state.department,
                image: state.image,
                facts: state.facts,
                biography: state.biography,
                titleCount: state.titleCount,
                grid: { state.grid(posterPx: $0 ? 500 : 360) },
                onOpen: { card in if let route = model.store.routeFor(cardId: card.id) { app.navigator.navigate(route: route) } },
                onReach: { _ in },
                onRetry: model.store.retry
            )
            .task { await model.state.observe() }
        }
    }
}
