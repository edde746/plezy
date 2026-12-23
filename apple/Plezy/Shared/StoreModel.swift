import Observation
import PlezyKit

extension StoreObserver {
    convenience init(_ flow: SkieSwiftStateFlow<State>) {
        self.init(current: { flow.value }, collect: { each in
            for await value in flow { each(value) }
        })
    }

    /// A flow of a nullable value (SKIE's `SkieSwiftOptionalStateFlow`: a sheet's store while it is up, a focus request).
    convenience init<Value>(_ flow: SkieSwiftOptionalStateFlow<Value>) where State == Value? {
        self.init(current: { flow.value }, collect: { each in
            for await value in flow { each(value) }
        })
    }
}

/// A screen's store (`AppSession.home`, `musicAlbum`, `signIn`, …) with its state mirrored for the views. Made once per
/// appearance of the route: the session keeps the store while the route is on a stack, and hands none (so no model)
/// while it has none for the route. `@Observable` so a screen can hand it down through the environment.
@MainActor
@Observable
final class StoreModel<Store, State> {
    let store: Store
    let state: StoreObserver<State>

    init?(_ store: Store?, state: (Store) -> SkieSwiftStateFlow<State>) {
        guard let store else { return nil }
        self.store = store
        self.state = StoreObserver(state(store))
    }

    init?<Value>(_ store: Store?, state: (Store) -> SkieSwiftOptionalStateFlow<Value>) where State == Value? {
        guard let store else { return nil }
        self.store = store
        self.state = StoreObserver(state(store))
    }
}
