import CoreText
import Foundation
import os
import PlezyKit
#if os(tvOS)
import UIKit
#endif

private let log = Logger(subsystem: "com.edde746.plezy", category: "player")

/// The subtitles' fonts on Apple platforms (`AppPlatform.subtitleFonts`): the system's families as CoreText lists them,
/// which libass's CoreText provider finds by the same names, but for the hidden ones and those libass can't draw as text
/// (`FontFaces.drawable`: Apple's `hvgl` outlines, PingFang's, which FreeType can't read, and emoji fonts); and the
/// fonts the viewer imported, in Application Support's `subtitle_fonts` (the app's own folder there on the Mac). Apple
/// TV has no file picker: nothing is imported there.
///
/// mpv reads fonts from one folder (`sub-fonts-dir`), so each engine gets `mpvDirectory()`: links to the app's own
/// fonts and to every imported one, in the caches.
final class AppleSubtitleFonts: SubtitleFonts {
    let imported: ImportedSubtitleFonts?

    init() {
        #if os(tvOS)
        imported = nil
        #else
        imported = ImportedSubtitleFonts(directory: Self.importedDirectory)
        #endif
    }

    nonisolated func __systemFamilies() async throws -> [String] {
        let families = CTFontManagerCopyAvailableFontFamilyNames() as? [String] ?? []
        return families
            .filter { !$0.hasPrefix(".") && $0 != BundledSubtitleFontKt.BUNDLED_SUBTITLE_FONT && Self.drawable($0) }
            .sorted { $0.localizedStandardCompare($1) == .orderedAscending }
    }

    /// The family's regular face draws as subtitle text (`FontFaces.drawable`, by its tables' tags).
    private static func drawable(_ family: String) -> Bool {
        let descriptor = CTFontDescriptorCreateWithAttributes([kCTFontFamilyNameAttribute: family] as CFDictionary)
        let font = CTFontCreateWithFontDescriptor(descriptor, 12, nil)
        guard let tables = CTFontCopyAvailableTables(font, []) else { return false }
        let tags = (0..<CFArrayGetCount(tables)).compactMap { index -> String? in
            let tag = UInt32(truncatingIfNeeded: Int(bitPattern: CFArrayGetValueAtIndex(tables, index)))
            return String(bytes: [24, 16, 8, 0].map { UInt8(truncatingIfNeeded: tag >> $0) }, encoding: .isoLatin1)
        }
        return FontFaces.shared.drawable(tables: Set(tags))
    }

    #if os(tvOS)
    /// The app's own subtitle font, which mpv reads from its folder, made known to UIKit on first use.
    private static let bundledRegistered: Void = {
        guard let url = Bundle.main.url(forResource: "go-noto-current-regular", withExtension: "ttf", subdirectory: "subtitle-fonts") else { return }
        CTFontManagerRegisterFontsForURL(url as CFURL, .process, nil)
    }()

    /// `family` for drawing a subtitle in the app's own UI, its ascent and descent together `height` tall, which is what
    /// libass sizes a font by. Bold and italic are the family's own faces; without them the italic is slanted, as libass
    /// does, and the bold is left to the caller (the font's traits lack it).
    static func font(family: String, height: CGFloat, bold: Bool, italic: Bool) -> UIFont {
        _ = bundledRegistered
        var traits: UIFontDescriptor.SymbolicTraits = []
        if bold { traits.insert(.traitBold) }
        if italic { traits.insert(.traitItalic) }
        let regular = UIFontDescriptor(fontAttributes: [.family: family])
        var probe = UIFont(descriptor: regular.withSymbolicTraits(traits) ?? regular, size: 100)
        if probe.familyName != family || !probe.fontDescriptor.symbolicTraits.isSuperset(of: traits) {
            let slant = CGAffineTransform(a: 1, b: 0, c: italic ? 0.2 : 0, d: 1, tx: 0, ty: 0)
            probe = UIFont(descriptor: regular.withMatrix(slant), size: 100)
        }
        return probe.withSize(100 * height / (probe.ascender - probe.descender))
    }
    #endif

    /// The imported fonts' folder.
    static let importedDirectory: String = appFolder(.applicationSupportDirectory) + "/subtitle_fonts"

    /// mpv's fonts folder, made anew for an engine starting: links to the bundle's `subtitle-fonts` (Go Noto Current, every
    /// living script but Hangul, and its Hangul companion under the same family name) and to the imported fonts. Nil,
    /// logged, when the bundle has no fonts or the folder can't be made.
    static func mpvDirectory() -> String? {
        guard let bundled = Bundle.main.url(forResource: "subtitle-fonts", withExtension: nil) else {
            log.error("no subtitle fonts in the app's resources")
            return nil
        }
        let files = FileManager.default
        let directory = URL(fileURLWithPath: appFolder(.cachesDirectory) + "/mpv-fonts")
        do {
            if files.fileExists(atPath: directory.path) { try files.removeItem(at: directory) }
            try files.createDirectory(at: directory, withIntermediateDirectories: true)
            let fonts = try files.contentsOfDirectory(at: bundled, includingPropertiesForKeys: nil)
            let importedFonts = (try? files.contentsOfDirectory(at: URL(fileURLWithPath: importedDirectory), includingPropertiesForKeys: nil)) ?? []
            for font in fonts + importedFonts where ["ttf", "otf"].contains(font.pathExtension) {
                let name = (importedFonts.contains(font) ? "imported-" : "") + font.lastPathComponent
                try files.createSymbolicLink(at: directory.appendingPathComponent(name), withDestinationURL: font)
            }
            return directory.path
        } catch {
            log.error("subtitle fonts not set up: \(error.localizedDescription, privacy: .public)")
            return nil
        }
    }

    /// The app's own folder in `place`: the app's bundle id's under it on the Mac, `place` itself elsewhere.
    private static func appFolder(_ place: FileManager.SearchPathDirectory) -> String {
        let root = NSSearchPathForDirectoriesInDomains(place, .userDomainMask, true).first ?? NSHomeDirectory() + "/Library"
        #if os(macOS)
        return root + "/" + (Bundle.main.bundleIdentifier ?? "com.edde746.plezy")
        #else
        return root
        #endif
    }
}
