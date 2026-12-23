import os
import PlezyKit

/// One playback's output on Apple platforms (the shared `PlaybackOutput` drives it: the policy is shared, the switching
/// native). tvOS's `AVDisplayManager` picks the TV's mode from the criteria the surface writes, and iOS hands an app no
/// display modes; iOS and macOS show HDR per layer (EDR) without a display switch. So the display reports its HDR as on
/// wherever it can show HDR, and modes only on the Mac (the refresh-rate variants of the window's display's current
/// mode, `DisplayModeSwitch`). Each plan goes to the surface, which turns its HDR and frame-rate decisions into criteria
/// (tvOS), EDR (iOS) or EDR and the plan's mode (macOS) for the video on it, and to the engine: its HDR output
/// (`target-colorspace-hint`) and its passthrough (the formats the system's outputs take undecoded).
@MainActor
final class ApplePlaybackOutput: @preconcurrency PlaybackOutputHost {
    private let surface: VideoSurface
    private let engine: MpvPlayerEngine
    /// The display went back to its own mode (`restore`) and wasn't read again since (`__display`). A plan still on its
    /// way then (the player closed, or the video was suspended, before it reached the surface) would otherwise set its
    /// mode after the restore found nothing to undo, and the display would keep the playback's rate.
    private nonisolated let restored = OSAllocatedUnfairLock(initialState: false)
    /// The display switch delay after the last plan where it switched the display's mode (the Mac), else 0. The shared
    /// `PlaybackOutput` waits it out: Kotlin's cancellation doesn't reach an `async` function it calls, so a wait here
    /// would hold up the plan that replaces this one.
    private(set) var settleSeconds: Int32 = 0

    init(surface: VideoSurface, engine: MpvPlayerEngine) {
        self.surface = surface
        self.engine = engine
    }

    /// Apple switches at the first frame: tvOS from the criteria the surface writes for the video, the Mac with its
    /// video held (`apply`).
    nonisolated var switchesBeforeOpen: Bool { false }

    /// Nothing switches before the open here, so no decoder is held for a switch.
    nonisolated func holdDecoder() -> (any DecoderHold)? { nil }

    /// The display (SKIE exposes the Kotlin `suspend fun display` as this async requirement), read on the main actor.
    nonisolated func __display() async throws -> DisplayInfo {
        restored.withLock { $0 = false }
        #if os(macOS)
        let (hdr, modes) = await MainActor.run { (ApplePlatform.hdrOutputSupported, self.surface.modes()) }
        return DisplayInfo(modes: modes?.variants.map(\.displayMode) ?? [], current: modes?.current.displayMode, hdrSupported: hdr, hdrEnabled: hdr)
        #else
        let hdr = await MainActor.run { ApplePlatform.hdrOutputSupported }
        return DisplayInfo(modes: [], current: nil, hdrSupported: hdr, hdrEnabled: hdr)
        #endif
    }

    /// Follows `plan` and returns once the display has settled for it: on tvOS once a switch of the TV's mode the
    /// criteria started has ended (and the display switch delay after it, `DisplayCriteria`); on the Mac once the plan's
    /// mode is set, the display switch delay after a switch left to the caller (`settleSeconds`), the playing video held
    /// meanwhile (`MpvPlayerEngine.holdForDisplaySwitch`) unless the next plan comes first; on iOS at once. The engine's
    /// HDR output goes first; the answer is whether mpv took it (the player's HDR switch, an input to the plan, goes back
    /// on a refusal). A plan that a restore overtook (`restored`) leaves the display alone.
    nonisolated func __apply(plan: OutputPlan) async throws -> KotlinBoolean {
        let box = UncheckedBox(plan)
        let hdrTaken = await withCheckedContinuation { (continuation: CheckedContinuation<Bool, Never>) in
            engine.setHdrOutput(enabled: plan.hdrOutput) { continuation.resume(returning: $0.boolValue) }
        }
        #if os(macOS)
        engine.endDisplaySwitchHold()
        await withCheckedContinuation { (continuation: CheckedContinuation<Void, Never>) in
            Task { @MainActor in
                self.settleSeconds = 0
                guard !self.restored.withLock({ $0 }) else { return continuation.resume() }
                self.follow(box.value)
                self.surface.apply(box.value) { switched in
                    if switched {
                        self.settleSeconds = box.value.switchDelaySeconds
                        self.engine.holdForDisplaySwitch(seconds: Int(self.settleSeconds))
                    }
                    continuation.resume()
                }
            }
        }
        #else
        await withCheckedContinuation { (continuation: CheckedContinuation<Void, Never>) in
            Task { @MainActor in
                guard !self.restored.withLock({ $0 }) else { return continuation.resume() }
                self.follow(box.value)
                self.surface.apply(box.value) { continuation.resume() }
            }
        }
        #endif
        return KotlinBoolean(value: hdrTaken)
    }

    /// The engine's side of `plan` past its HDR output (`__apply` writes that first, and answers with mpv's reply): its
    /// passthrough and its Dolby Vision conversion.
    private func follow(_ plan: OutputPlan) {
        engine.setAudioPassthrough(plan.audioPassthrough)
        engine.setDolbyVisionConversion(mode: plan.dolbyVisionConversion.engine)
    }

    func restore() {
        restored.withLock { $0 = true }
        surface.resetDisplay()
    }
}
