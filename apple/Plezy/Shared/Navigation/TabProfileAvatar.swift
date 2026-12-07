#if os(iOS)
import Nuke
import os
import SwiftUI
import UIKit

private let log = Logger(subsystem: "com.edde746.plezy", category: "artwork")

/// The running profile's avatar as iPhone's profile tab shows it: its picture where it has one and it loaded, else its
/// initial on its colour (`ProfileAvatar`), the offline mark on it while offline (`offlineMark`). The tab bar draws a
/// tab's image as a template in its tints; this one it draws as it is (`alwaysOriginal`). Selected, a ring in the bar's
/// tint goes round it, as the selected tab's name takes the tint; the image keeps its size either way, so nothing in
/// the bar moves.
@MainActor
@Observable
final class TabProfileAvatar {
    /// The picture loaded last and its address: shown only while it is the profile's (`image`).
    private var picture: (url: String, image: UIImage)?
    @ObservationIgnored private var made: (key: String, image: UIImage)?

    /// The image's side and the avatar's within it, in points. The avatar is as tall as the bar's symbols draw
    /// (Libraries' 25 pt, Home's 24 pt) and a point over: a filled circle reads smaller than a glyph of the same height.
    /// The image leaves a point between it and the selected ring.
    private static let side: CGFloat = 32
    private static let avatarSide: CGFloat = 26

    /// Loads the picture at `url` (nil: none, the initial shows) on iPhone, the one with the tab; a failed load leaves
    /// the initial.
    func load(_ url: String?) async {
        guard UIDevice.current.userInterfaceIdiom == .phone, let url, picture?.url != url, let address = URL(string: url) else { return }
        do {
            let image = try await ImagePipeline.shared.image(for: address)
            picture = (url, image)
        } catch {
            if Task.isCancelled { return }
            log.error("the profile's picture didn't load: \(error.localizedDescription, privacy: .public)")
        }
    }

    /// The tab's image for the profile `name` with its picture at `url`, ringed in `tint` while `selected`, marked while
    /// `offline`.
    func image(name: String, url: String?, selected: Bool, offline: Bool, tint: Color, scale: CGFloat) -> UIImage? {
        let shown = picture.flatMap { $0.url == url ? $0.image : nil }
        let key = "\(name)|\(shown.map { _ in url ?? "" } ?? "")|\(selected)|\(offline)|\(tint)|\(scale)"
        if let made, made.key == key { return made.image }
        let renderer = ImageRenderer(content: Self.drawing(name: name, picture: shown, ring: selected ? tint : nil, offline: offline))
        renderer.scale = scale
        guard let image = renderer.uiImage?.withRenderingMode(.alwaysOriginal) else { return nil }
        made = (key, image)
        return image
    }

    private static func drawing(name: String, picture: UIImage?, ring: Color?, offline: Bool) -> some View {
        ZStack {
            if let ring { Circle().strokeBorder(ring, lineWidth: 2) }
            ProfileAvatar(name: name, url: nil, size: avatarSide)
                .overlay {
                    if let picture {
                        Image(uiImage: picture).resizable().scaledToFill().clipShape(Circle())
                    }
                }
                .offlineMark(offline, side: avatarSide)
        }
        .frame(width: side, height: side)
    }
}
#endif
