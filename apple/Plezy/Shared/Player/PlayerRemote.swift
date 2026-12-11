import SwiftUI
import PlezyKit

#if os(macOS) || os(tvOS)
import Combine
#endif

#if os(macOS)
import Carbon.HIToolbox
#endif

#if os(tvOS)
import GameController
import UIKit.UIGestureRecognizerSubclass

/// A remote button as a key press and release (tvOS reports buttons whole, without repeats).
@MainActor
enum RemotePress {
    /// Whether the store's keymap used the press.
    @discardableResult
    static func send(_ key: InputKey, to store: PlayerStore) -> Bool {
        let handled = store.onInput(event: InputEventKeyDown(key: key, modifiers: KeyModifiers.companion.NONE, repeat: false, source: .remote))
        _ = store.onInput(event: InputEventKeyUp(key: key))
        return handled
    }
}

/// No highlight, scale or focus lift: the layer never moves over the video.
struct VideoLayerButtonStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View { configuration.label }
}

/// The Siri Remote's touch surface and its left and right clicks, as the system player takes them (Apple TV's
/// "Control video playback"):
/// - Left and right, the clickpad ring's or a click on the touch surface's edge, skip back and forward by the seek step
///   while the video or the timeline has focus (`skips`), through the store's keymap: the press as it goes down, a held
///   press repeating until it comes up (`KeyRepeat`), which the store's seek gathers and speeds up while held, its
///   release seeking. UIKit reports a press's start and end only, so a recognizer on the window watches them without
///   ever taking them.
/// - A finger resting on the surface's left or right edge (`RemoteSurface.edge`, from the remote's absolute place on
///   the surface, which only GameController reports) hints the skip a click there makes (`onEdge`).
/// - A horizontal swipe with the controls down brings them up; with the timeline focused (`scrubs`) it drags along the
///   timeline once it clearly travels (`SurfaceSwipe`), the preview following the finger from where the bar stands (a
///   swipe across the whole surface crosses the whole video), until Select or Play/Pause commits it or Back drops it, as
///   the store's scrub does. A click while the finger is down makes the touch a click: it never scrubs.
/// - Down: the panel across the bottom on its first tab (the chapters or the queue), as Down from the timeline opens
///   it; nothing where it has no tab; only while `opensPanel`.
/// Everything else stays with the focus engine.
struct RemoteSwipe: UIViewRepresentable {
    let store: PlayerStore
    let scrubs: Bool
    let opensPanel: Bool
    let skips: Bool
    /// The edge a finger rests on: the right (true), the left (false), none (nil).
    let onEdge: (Bool?) -> Void

    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIView(context: Context) -> SwipeHost {
        let view = SwipeHost()
        view.isUserInteractionEnabled = false
        view.recognizers = [context.coordinator.scrub, context.coordinator.down, context.coordinator.presses]
        context.coordinator.watchRemotes()
        return view
    }

    func updateUIView(_ view: SwipeHost, context: Context) {
        context.coordinator.store = store
        context.coordinator.skips = skips
        context.coordinator.onEdge = onEdge
        context.coordinator.scrub.isEnabled = scrubs
        context.coordinator.down.isEnabled = opensPanel
    }

    static func dismantleUIView(_ view: SwipeHost, coordinator: Coordinator) {
        view.recognizers = []
        coordinator.release()
    }

    /// Puts the recognizers on its window: the remote's touches go to the focused view's window, not to this view.
    final class SwipeHost: UIView {
        var recognizers: [UIGestureRecognizer] = [] {
            didSet {
                for recognizer in oldValue { recognizer.view?.removeGestureRecognizer(recognizer) }
                attach()
            }
        }

        override func didMoveToWindow() {
            super.didMoveToWindow()
            attach()
        }

        private func attach() {
            guard let window else { return }
            for recognizer in recognizers where recognizer.view !== window {
                window.addGestureRecognizer(recognizer)
            }
        }
    }

    /// Hears the remote's left, right and Select presses go down and up, and never recognizes: the presses go on to the
    /// focused view as ever.
    final class PressWatch: UIGestureRecognizer {
        var onPress: ((UIPress.PressType, _ down: Bool) -> Void)?
        private var down: Set<UIPress.PressType> = []

        override func pressesBegan(_ presses: Set<UIPress>, with event: UIPressesEvent) {
            for press in presses {
                down.insert(press.type)
                onPress?(press.type, true)
            }
        }

        override func pressesEnded(_ presses: Set<UIPress>, with event: UIPressesEvent) {
            lift(presses)
        }

        override func pressesCancelled(_ presses: Set<UIPress>, with event: UIPressesEvent) {
            lift(presses)
        }

        private func lift(_ presses: Set<UIPress>) {
            for press in presses where down.remove(press.type) != nil {
                onPress?(press.type, false)
            }
            if down.isEmpty { state = .failed }
        }
    }

    @MainActor
    final class Coordinator: NSObject, UIGestureRecognizerDelegate {
        let scrub = UIPanGestureRecognizer()
        let down = UISwipeGestureRecognizer()
        let presses = PressWatch()
        var store: PlayerStore?
        var skips = false
        var onEdge: ((Bool?) -> Void)?
        private let swipe = SurfaceSwipe()
        /// The arrow held down that the store took, repeating while it is held.
        private var held: InputKey?
        private let repeater = KeyRepeat(delayMillis: KeyRepeat.companion.ARROW_DELAY_MILLIS, intervalMillis: KeyRepeat.companion.ARROW_INTERVAL_MILLIS)
        private var edge: Bool?
        private var remotes: [GCMicroGamepad] = []
        private var connections: NSObjectProtocol?

        override init() {
            super.init()
            let indirect = [NSNumber(value: UITouch.TouchType.indirect.rawValue)]
            scrub.allowedTouchTypes = indirect
            scrub.cancelsTouchesInView = false
            scrub.delegate = self
            scrub.addTarget(self, action: #selector(pan(_:)))
            down.direction = .down
            down.allowedTouchTypes = indirect
            down.cancelsTouchesInView = false
            down.delegate = self
            down.addTarget(self, action: #selector(swipeDown(_:)))
            presses.allowedTouchTypes = []
            presses.allowedPressTypes = [UIPress.PressType.leftArrow, .rightArrow, .select].map { NSNumber(value: $0.rawValue) }
            presses.cancelsTouchesInView = false
            presses.delegate = self
            presses.onPress = { [weak self] type, down in self?.press(type, down: down) }
        }

        @objc private func pan(_ recognizer: UIPanGestureRecognizer) {
            guard let store, let window = recognizer.view else { return }
            switch recognizer.state {
            case .began:
                // The controls down: the swipe brings them up, the timeline focused, and scrubs nothing.
                guard store.state.value.controlsVisible else {
                    store.dispatch(command: PlayerCommandShowControls.shared)
                    return
                }
                let timeline = store.timeline.value
                swipe.began(progress: Double(timeline.scrub?.progress ?? timeline.progress))
            case .changed:
                let travel = Double(recognizer.translation(in: window).x / max(window.bounds.width, 1))
                if let fraction = swipe.moved(travel: travel) {
                    store.dispatch(command: PlayerCommandScrubTo(fraction: fraction.doubleValue))
                }
            default:
                swipe.ended()
            }
        }

        @objc private func swipeDown(_ recognizer: UISwipeGestureRecognizer) {
            guard let store, recognizer.state == .ended, store.state.value.menu == nil else { return }
            openPanel(state: store.state.value, store: store)
        }

        /// A press makes the touch under it a click; left and right skip while the video or the timeline has focus.
        private func press(_ type: UIPress.PressType, down: Bool) {
            if down { swipe.click() }
            let key: InputKey
            switch type {
            case .leftArrow: key = .left
            case .rightArrow: key = .right
            default: return
            }
            if down {
                guard skips, let store else { return }
                if let held {
                    stopRepeating()
                    _ = store.onInput(event: InputEventKeyUp(key: held))
                }
                if store.onInput(event: InputEventKeyDown(key: key, modifiers: KeyModifiers.companion.NONE, repeat: false, source: .remote)) {
                    startRepeating(key)
                }
            } else if held == key {
                stopRepeating()
                _ = store?.onInput(event: InputEventKeyUp(key: key))
            }
        }

        /// Repeats a held arrow (`KeyRepeat`'s arrow timing: the focus engine repeats no move for it) until it comes up.
        private func startRepeating(_ key: InputKey) {
            held = key
            repeater.hold { [weak self] in
                // Run on the main thread (the repeat's main scope).
                MainActor.assumeIsolated { self?.repeatHeld() }
            }
        }

        private func repeatHeld() {
            guard let held, let store else { return stopRepeating() }
            _ = store.onInput(event: InputEventKeyDown(key: held, modifiers: KeyModifiers.companion.NONE, repeat: true, source: .remote))
        }

        private func stopRepeating() {
            repeater.stop()
            held = nil
        }

        /// The Siri Remotes (micro gamepads) report where the finger is on the surface while the player shows, there
        /// and as they connect.
        func watchRemotes() {
            for controller in GCController.controllers() { watch(controller) }
            connections = NotificationCenter.default.addObserver(forName: .GCControllerDidConnect, object: nil, queue: .main) { [weak self] note in
                nonisolated(unsafe) let controller = note.object as? GCController
                MainActor.assumeIsolated { if let controller { self?.watch(controller) } }
            }
        }

        private func watch(_ controller: GCController) {
            guard controller.extendedGamepad == nil, let remote = controller.microGamepad, !remotes.contains(remote) else { return }
            remote.reportsAbsoluteDpadValues = true
            remote.dpad.valueChangedHandler = { [weak self] _, x, y in
                // Called on the controllers' handler queue, the main queue.
                MainActor.assumeIsolated { self?.touched(x: x, y: y) }
            }
            remotes.append(remote)
        }

        private func touched(x: Float, y: Float) {
            let edge = RemoteSurface.shared.edge(x: x, y: y)?.boolValue
            guard edge != self.edge else { return }
            self.edge = edge
            onEdge?(edge)
        }

        /// The player went: the remotes report as before, a held arrow comes up.
        func release() {
            for remote in remotes {
                remote.dpad.valueChangedHandler = nil
                remote.reportsAbsoluteDpadValues = false
            }
            remotes = []
            if let connections { NotificationCenter.default.removeObserver(connections) }
            connections = nil
            if let held { _ = store?.onInput(event: InputEventKeyUp(key: held)) }
            stopRepeating()
        }

        func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool {
            guard let pan = gestureRecognizer as? UIPanGestureRecognizer else { return true }
            let velocity = pan.velocity(in: pan.view)
            return abs(velocity.x) > abs(velocity.y)
        }

        func gestureRecognizer(
            _ gestureRecognizer: UIGestureRecognizer,
            shouldRecognizeSimultaneouslyWith otherGestureRecognizer: UIGestureRecognizer
        ) -> Bool { true }
    }
}
#endif
