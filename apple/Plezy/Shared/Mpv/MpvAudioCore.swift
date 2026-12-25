import AVFoundation
import Foundation
import MpvEngine
import PlezyKit

private let log = EngineLog(tag: "mpv-audio")

/// The shared music player's mpv core (`MpvAudioCore`) on mpv-build's `MpvCore`: one libmpv handle of its own, apart
/// from every video engine's, with no video output. The shared `MpvAudioPlayer` holds every rule; this only carries its
/// requests to mpv and mpv's reports back. The audio session is the music session's Now Playing host's, not this core's.
///
/// Threading: every core call runs on the core's queue, in call order; answers and reports go out from there. `start`
/// waits on the queue, from the shared player's own thread.
final class AppleMpvAudioCore: MpvAudioCore, @unchecked Sendable {
    private let core = MpvCore(label: "com.edde746.plezy.mpv-audio", qos: .userInitiated)

    // Confined to the core's queue.
    private var listener: (any MpvAudioCoreListener)?

    #if !os(macOS)
    /// The system reset its media services, and with them mpv's audio output: it is opened again.
    private var reset: (any NSObjectProtocol)?
    #endif

    /// A new music player on this platform's audio outputs (`MpvAppleOutput`, the video engine's), passing AC-3 and
    /// E-AC-3 (and from 26 TrueHD and DTS-HD) through where the music session turns passthrough on.
    static func player() -> any AudioPlayer {
        var options: [String: String] = [:]
        if !MpvAppleOutput.audioOutput.isEmpty { options["ao"] = MpvAppleOutput.audioOutput }
        #if !os(macOS)
        // ao_audiounit (iOS's fallback, tvOS's PCM output) asks the session to mix with others unless this is set, and
        // a mixable session loses the lock screen's Now Playing; on iOS and tvOS it claims nothing else (on the Mac it
        // would mean CoreAudio's hog mode). As the video engine's (`MpvAppleOutput.options`).
        options["audio-exclusive"] = "yes"
        #endif
        #if DEBUG
        for (name, value) in EngineDebug.startupOptions { options[name] = value }
        #endif
        return MpvAudioPlayer(
            core: AppleMpvAudioCore(),
            platformOptions: options,
            passthroughCodecs: MpvAppleOutput.passthroughCodecs,
            contentFds: nil,
            log: MpvLog.shared.engine
        )
    }

    func start(options: [String: String], observed: [String], listener: any MpvAudioCoreListener) -> String? {
        core.queue.sync { create(options: options, observed: observed, listener: listener) }
    }

    func command(args: [String], done: @escaping (String?) -> Void) {
        core.queue.async { [core] in core.command(args) { done($0?.description) } }
    }

    func setProperty(name: String, value: String, done: @escaping (String?) -> Void) {
        core.queue.async { [core] in core.setProperty(name, value) { done($0?.description) } }
    }

    func getProperty(name: String, done: @escaping (String?, String?) -> Void) {
        core.queue.async { [core] in
            core.getProperty(name, format: .string) { result in
                switch result {
                case let .success(value): done(value.string, nil)
                case let .failure(error): done(nil, error.description)
                }
            }
        }
    }

    func setLogLevel(level: String) {
        core.queue.async { [core] in try? core.setLogLevel(level) }
    }

    func destroy() {
        core.queue.async { [self] in
            listener = nil
            #if !os(macOS)
            reset.map(NotificationCenter.default.removeObserver)
            reset = nil
            #endif
            core.destroy()
        }
    }

    // MARK: Handle

    /// Starts the core (on its queue) with Mozilla's roots and those of the servers the app reached, as the video
    /// engine's (`trustedRootsFile`); mpv's reason when a step fails, which ends it.
    private func create(options: [String: String], observed: [String], listener: any MpvAudioCoreListener) -> String? {
        // libmpv requires the C numeric locale (client.h), which the core leaves as it is.
        setlocale(LC_NUMERIC, "C")
        let common = Set(MpvOptionsKt.COMMON_MPV_OPTIONS.keys)
        var startup = options.compactMap { name, value -> MpvOption? in
            // The configuration's TLS.
            guard name != "tls-verify", name != "tls-ca-file" else { return nil }
            #if os(macOS)
            return MpvOption(name, value)
            #else
            // iOS's and tvOS's libmpv has no Lua: no scripts, and none of the options that turn them off.
            return MpvOption(name, value, ifAvailable: common.contains(name))
            #endif
        }
        #if !os(macOS)
        // As the video engine: mpv's default title is expanded on every update for an audio stream name nothing reads.
        startup.append(MpvOption("title", "mpv"))
        #endif
        let configuration = MpvConfiguration(
            tls: .verify(caFile: TrustedRootsKt.trustedRootsFile()),
            logLevel: "warn",
            options: startup,
            observedProperties: observed.map { MpvObservation($0, .string) }
        )
        self.listener = listener
        do {
            try core.start(configuration) { [weak self] event in self?.handle(event) }
        } catch {
            self.listener = nil
            let message = (error as? MpvError)?.description ?? String(describing: error)
            log.error("audio core failed to start: \(message)")
            return message
        }
        #if !os(macOS)
        reset = NotificationCenter.default.addObserver(forName: AVAudioSession.mediaServicesWereResetNotification, object: nil, queue: nil) { [core] _ in
            core.queue.async { core.command(["ao-reload"]) { _ in } }
        }
        #endif
        return nil
    }

    // MARK: Events

    private func handle(_ event: MpvEvent) {
        switch event {
        case let .propertyChanged(name, value):
            listener?.onProperty(name: name, value: value.string)
        case .fileLoaded:
            listener?.onFileLoaded()
        case let .endFile(end):
            listener?.onEndFile(error: end.reason == .error ? end.errorMessage : nil)
        case let .logMessage(message):
            log.mpv(message)
        default:
            break
        }
    }
}
