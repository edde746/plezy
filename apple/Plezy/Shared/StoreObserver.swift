import Observation

/// A shared store's `StateFlow` as SwiftUI state. SKIE exports the flow as an `AsyncSequence` (`SkieSwiftStateFlow`);
/// this one generic wrapper mirrors it into an `@Observable` property, so no screen needs glue of its own. A view reads
/// `state` and runs `observe()` from `.task`:
///
/// ```swift
/// Text(store.state.title)
///     .task { await store.observe() }
/// ```
///
/// SwiftUI cancels that task when the view disappears, which cancels the collection on the Kotlin side, and starts
/// it again when the view reappears. While no view observes, `state` is the flow's value itself, so a view's first
/// frame never renders an empty placeholder, nor what the flow held when a view last observed it (a tab or a retained
/// screen coming back, before its `observe()` starts). While one does, `state` is the mirror: a view that draws from
/// several stores (the shell's stacks and its selection) sees each value as its mirror reaches it, never one flow's
/// newer value beside another's mirror. A view of one value that another store's change may show first (the profile's
/// name in the chrome a sign-in shows) reads `now`. A flow of an optional value (SKIE's `SkieSwiftOptionalStateFlow`:
/// a dialog that may be up) mirrors the same way.
@MainActor
@Observable
final class StoreObserver<State> {
    /// The flow's latest value.
    var state: State {
        // Either way: a view that read the flow's own value still updates once `observe()` mirrors it.
        access(keyPath: \.mirrored)
        return observers == 0 ? currentRead() : mirrored
    }

    /// The flow's value itself, which may be ahead of `state`'s mirror: for a view of this value alone, drawn first by
    /// another flow's change before this one's reached `observe()`. It still updates as `observe()` mirrors the flow.
    var now: State {
        access(keyPath: \.mirrored)
        return currentRead()
    }

    /// The flow's value as `observe()` last mirrored it.
    @ObservationIgnored private var mirrored: State
    /// A view read a value of the flow's that `mirrored` didn't hold.
    @ObservationIgnored private var readAhead = false
    @ObservationIgnored private var observers = 0
    /// The flow's value now.
    @ObservationIgnored private let current: @MainActor () -> State
    /// Collects the flow, handing each value over, until the calling task is cancelled.
    @ObservationIgnored private let collect: @MainActor (_ each: @MainActor (State) -> Void) async -> Void

    /// - Parameters:
    ///   - current: the flow's value now.
    ///   - collect: hands each of the flow's values over, until the calling task is cancelled.
    init(current: @escaping @MainActor () -> State, collect: @escaping @MainActor (_ each: @MainActor (State) -> Void) async -> Void) {
        self.current = current
        self.collect = collect
        mirrored = current()
    }

    /// Mirrors the flow into `state` until the calling task is cancelled. A StateFlow's collector starts with the
    /// current value, so nothing emitted while no view observed is lost.
    func observe() async {
        observers += 1
        defer { observers -= 1 }
        mirror(current())
        await collect { self.mirror($0) }
    }

    private func currentRead() -> State {
        let value = current()
        if value as AnyObject !== mirrored as AnyObject { readAhead = true }
        return value
    }

    /// Sets `mirrored` unless `value` is the object it holds and no view has read another since: `State` has no equality
    /// to skip on, so writing the same object again would update every view that reads `state` for nothing. The value
    /// goes in before the views are told: a property `@Observable` tracks tells them first, and a view SwiftUI draws
    /// there and then (iOS 27.0, as the keyboard goes away) has read the old value and isn't told again: the page a
    /// tapped search result opened never showed.
    private func mirror(_ value: State) {
        guard readAhead || value as AnyObject !== mirrored as AnyObject else { return }
        readAhead = false
        mirrored = value
        withMutation(keyPath: \.mirrored) {}
    }
}
