import Observation
import XCTest

/// `StoreObserver`, compiled into the tests: a view drawn at any moment of a value's arrival ends on that value.
@MainActor
final class StoreObserverTests: XCTestCase {
    private final class Value: Sendable {
        let number: Int
        init(_ number: Int) { self.number = number }
    }

    /// A view that draws the moment it is told of a change, as SwiftUI does at times, and reads the observer as it draws.
    @MainActor
    private final class EagerView {
        private(set) var drawn: [Int] = []
        private let read: @MainActor () -> Int

        init(_ read: @escaping @MainActor () -> Int) {
            self.read = read
            draw()
        }

        private func draw() {
            withObservationTracking { drawn.append(read()) } onChange: { [weak self] in
                MainActor.assumeIsolated { self?.draw() }
            }
        }
    }

    func testAViewDrawnAsItIsToldHasTheNewValue() async {
        let (values, source) = AsyncStream.makeStream(of: Value.self)
        var last = Value(0)
        let observer = StoreObserver<Value>(current: { last }, collect: { each in
            for await value in values { each(value) }
        })
        let state = EagerView { observer.state.number }
        let now = EagerView { observer.now.number }
        for number in 1...3 {
            last = Value(number)
            source.yield(last)
        }
        source.finish()
        // The first value it mirrors is the flow's now, the third; then it collects all three.
        await observer.observe()
        XCTAssertEqual(state.drawn, [0, 3, 1, 2, 3], "each change drawn once, with its value")
        XCTAssertEqual(now.drawn.last, 3)
    }

    func testAValueReadBeforeItIsMirroredGivesWayToTheOneItFollowed() async {
        let first = Value(0)
        var last = first
        let observer = StoreObserver<Value>(current: { last }, collect: { each in each(last) })
        last = Value(1)
        let state = EagerView { observer.state.number }
        let now = EagerView { observer.now.number }
        last = first
        await observer.observe()
        XCTAssertEqual(state.drawn, [1, 0])
        XCTAssertEqual(now.drawn, [1, 0])
    }
}
