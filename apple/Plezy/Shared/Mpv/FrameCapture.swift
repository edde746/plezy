#if !os(tvOS)
import Foundation
import ImageIO
import UniformTypeIdentifiers

/// A screenshot of a hardware-decoded video (`MpvPlayerEngine.screenshot`), taken from the display layer
/// (`MpvDisplayLayer.capture`), written as mpv's `screenshot subtitles` would.
enum FrameCapture {
    /// Writes `image` as a JPEG (mpv's default format and quality) to `directory` under mpv's default name, the first
    /// free `mpv-shotNNNN.jpg`; whether it was written.
    static func write(_ image: CGImage, to directory: String) -> Bool {
        let folder = URL(fileURLWithPath: (directory as NSString).expandingTildeInPath, isDirectory: true)
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        guard let file = (1...9999).lazy
            .map({ folder.appendingPathComponent(String(format: "mpv-shot%04d.jpg", $0)) })
            .first(where: { !FileManager.default.fileExists(atPath: $0.path) }),
            let destination = CGImageDestinationCreateWithURL(file as CFURL, UTType.jpeg.identifier as CFString, 1, nil)
        else { return false }
        CGImageDestinationAddImage(destination, image, [kCGImageDestinationLossyCompressionQuality: 0.9] as CFDictionary)
        return CGImageDestinationFinalize(destination)
    }
}
#endif
