import AVFoundation
import MpvEngine
import OSLog
import PlezyKit

/// The display layer's log lines (`MpvDisplayLayer`'s gravity, scale and EDR changes).
let displayLogger = Logger(subsystem: "com.edde746.plezy", category: "display")

extension VideoFit {
    /// The display layer's gravity for the fit: `COVER` fills the surface, the rest fit inside it.
    var gravity: AVLayerVideoGravity { self == .cover ? .resizeAspectFill : .resizeAspect }
}

/// What the screen should be set up for while a video plays (`MpvDisplayFormat`), from the engine's `VideoInfo`. The
/// engine derives it once a file's first frame is up and hands it to its `VideoSurface`, which shows it as the shared
/// `OutputPolicy`'s plan says: EDR on iOS and the Mac, `AVDisplayManager` criteria (the shared `AppleDisplayCriteria`)
/// on tvOS.
extension MpvDisplayFormat {
    /// The shown `video` (`MpvState.videoInfo`) and its track's Dolby Vision level (`MpvState.videoTracks`), which counts
    /// only for Dolby Vision.
    init(video: VideoInfo, doviLevel: Int?) {
        let rotated = video.rotation % 180 != 0
        self.init(
            dynamicRange: video.dynamicRange.mpv,
            width: Int(video.width),
            height: Int(video.height),
            refreshRate: video.fps?.doubleValue,
            doviProfile: video.doviProfile?.intValue,
            doviLevel: doviLevel,
            tall: rotated ? video.width > video.height : video.height > video.width,
            sigPeak: video.sigPeak?.doubleValue,
            gamma: video.gamma,
            primaries: video.primaries,
            colorMatrix: video.colorMatrix
        )
    }

    /// The video again, as the shared rules take it: profile 7 as the file has it (the format names the 8.1 the
    /// decoder outputs, with an HDR10-compatible base).
    var video: VideoInfo {
        VideoInfo(
            width: Int32(clamping: width),
            height: Int32(clamping: height),
            codec: nil,
            fps: refreshRate.map { KotlinDouble(double: $0) },
            dynamicRange: dynamicRange.kotlin,
            doviProfile: (doviCompatibility == 1 ? 7 : doviProfile).map { KotlinInt(int: Int32(clamping: $0)) },
            rotation: 0,
            sigPeak: sigPeak.map { KotlinDouble(double: $0) },
            gamma: gamma,
            primaries: primaries,
            colorMatrix: colorMatrix
        )
    }
}

extension DynamicRange {
    var mpv: MpvDynamicRange {
        switch self {
        case .hdr10: .hdr10
        case .hlg: .hlg
        case .dolbyVision: .dolbyVision
        default: .sdr
        }
    }
}

extension MpvDynamicRange {
    var kotlin: DynamicRange {
        switch self {
        case .sdr: .sdr
        case .hdr10: .hdr10
        case .hlg: .hlg
        case .dolbyVision: .dolbyVision
        }
    }
}

/// The screen as the platform reports it: its mode in pixels and its refresh rate (`PlaybackStats`' display fields),
/// and the dynamic range the video goes out in (`EngineState.outputDynamicRange` where mpv doesn't say); nil where
/// nothing reports it. The engine reads it from its surface (`VideoSurface.displayOutput()`) with each stats reading,
/// and on iOS and tvOS whenever the surface's range may have changed (`onOutputRangeChange`): vo_avfoundation doesn't
/// tell mpv the display's mode, so mpv's `display-width`, `display-height` and `display-fps` stay unavailable.
struct DisplayOutput: Equatable, Sendable {
    var width: Int?
    var height: Int?
    var refreshRate: Double?
    var dynamicRange: DynamicRange?
}
