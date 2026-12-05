#if os(iOS)
import ObjectiveC
import UIKit
import XCTest

/// A one-finger drag along a bent path, which XCUITest's drags (straight lines at one speed) can't make: a thumb's
/// scroll that sets off aslant and then goes up. Made through XCTest's own event synthesis (`XCPointerEventPath`,
/// `XCSynthesizedEventRecord`, the device's event synthesizer), in the screen's points, the phone held upright.
@MainActor
enum TouchPath {
    typealias Point = (point: CGPoint, seconds: TimeInterval)

    /// Touches down at `points`' first point, moves through the rest, each reached `seconds` after the touch began, and
    /// lifts at the last; returns once the system has played it.
    static func drag(_ points: [Point]) {
        guard let first = points.first, let last = points.last,
              let pathClass = NSClassFromString("XCPointerEventPath"),
              let recordClass = NSClassFromString("XCSynthesizedEventRecord"),
              let pathObject = class_createInstance(pathClass, 0) as AnyObject?,
              let recordObject = class_createInstance(recordClass, 0) as AnyObject?
        else { return XCTFail("XCTest's event synthesis isn't there") }

        typealias InitTouch = @convention(c) (AnyObject, Selector, CGPoint, Double) -> AnyObject
        typealias Move = @convention(c) (AnyObject, Selector, CGPoint, Double) -> Void
        typealias Lift = @convention(c) (AnyObject, Selector, Double) -> Void
        typealias InitRecord = @convention(c) (AnyObject, Selector, NSString, Int) -> AnyObject
        typealias Add = @convention(c) (AnyObject, Selector, AnyObject) -> Void
        typealias Synthesize = @convention(c) (AnyObject, Selector, AnyObject, @escaping @convention(block) (Bool, NSError?) -> Void) -> AnyObject?

        let path = implementation(pathClass, "initForTouchAtPoint:offset:", as: InitTouch.self)(
            pathObject, Selector(("initForTouchAtPoint:offset:")), first.point, first.seconds
        )
        let move = implementation(pathClass, "moveToPoint:atOffset:", as: Move.self)
        for step in points.dropFirst() {
            move(path, Selector(("moveToPoint:atOffset:")), step.point, step.seconds)
        }
        implementation(pathClass, "liftUpAtOffset:", as: Lift.self)(path, Selector(("liftUpAtOffset:")), last.seconds)
        let record = implementation(recordClass, "initWithName:interfaceOrientation:", as: InitRecord.self)(
            recordObject, Selector(("initWithName:interfaceOrientation:")), "bent drag", UIInterfaceOrientation.portrait.rawValue
        )
        implementation(recordClass, "addPointerEventPath:", as: Add.self)(record, Selector(("addPointerEventPath:")), path)

        let device = XCUIDevice.shared as NSObject
        guard let synthesizer = device.perform(Selector(("eventSynthesizer")))?.takeUnretainedValue(),
              let synthesizerClass = object_getClass(synthesizer)
        else { return XCTFail("XCTest's event synthesizer isn't there") }
        let played = XCTestExpectation(description: "the bent drag played")
        var failure: NSError?
        _ = implementation(synthesizerClass, "synthesizeEvent:completion:", as: Synthesize.self)(
            synthesizer, Selector(("synthesizeEvent:completion:")), record
        ) { _, error in
            failure = error
            played.fulfill()
        }
        if XCTWaiter().wait(for: [played], timeout: last.seconds + 10) != .completed { return XCTFail("the bent drag never played") }
        if let failure { XCTFail("the bent drag failed: \(failure)") }
    }

    /// A drag from `start` that first goes `lead` (a thumb's aslant start) in a tenth of a second, then on to `by` from
    /// `start` in `seconds` more, its points a sixtieth of a second apart.
    static func bent(from start: CGPoint, by: CGVector, lead: CGVector, seconds: TimeInterval) -> [Point] {
        let corner = CGPoint(x: start.x + lead.dx, y: start.y + lead.dy)
        let end = CGPoint(x: start.x + by.dx, y: start.y + by.dy)
        return line(from: start, to: corner, at: 0, seconds: 0.1) + line(from: corner, to: end, at: 0.1, seconds: seconds).dropFirst()
    }

    /// A straight stretch from `from` to `to`, starting `at` seconds in and `seconds` long.
    private static func line(from: CGPoint, to: CGPoint, at: TimeInterval, seconds: TimeInterval) -> [Point] {
        let steps = max(Int(seconds * 60), 1)
        return (0 ... steps).map { step in
            let t = CGFloat(step) / CGFloat(steps)
            return (CGPoint(x: from.x + (to.x - from.x) * t, y: from.y + (to.y - from.y) * t), at + seconds * Double(t))
        }
    }

    private static func implementation<T>(_ type: AnyClass, _ name: String, as _: T.Type) -> T {
        unsafeBitCast(class_getMethodImplementation(type, Selector((name))), to: T.self)
    }
}
#endif
