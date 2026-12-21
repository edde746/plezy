#if os(iOS) || os(tvOS)
import SwiftUI
import UIKit

extension View {
    /// Puts each tab's accessibility identifier (`ids`, by the tab's title) on the tab bar's item, whose button reads it.
    /// `Tab.accessibilityIdentifier` reaches the bar's buttons only some of the time: a tab view made as a session
    /// starts often came up with buttons that had their names but no identifiers. Set on a tab's content; any tab's
    /// does for the whole bar, again on each change and layout, as the bar makes its items anew. Apple TV's sidebar
    /// takes none of them either: its rows' cells get theirs, by their labels, as focus moves into and along it
    /// (`TabViewSidebar`).
    func tabBarIdentifiers(_ ids: [String: String]) -> some View {
        background(TabBarIdentifiers(ids: ids).frame(width: 0, height: 0).accessibilityHidden(true))
    }
}

private struct TabBarIdentifiers: UIViewControllerRepresentable {
    let ids: [String: String]

    func makeUIViewController(context: Context) -> Probe {
        Probe()
    }

    func updateUIViewController(_ probe: Probe, context: Context) {
        probe.ids = ids
        #if os(tvOS)
        TabViewSidebar.ids = ids
        #endif
        probe.apply()
    }

    final class Probe: UIViewController {
        var ids: [String: String] = [:]

        override func loadView() {
            view = UIView()
            view.isUserInteractionEnabled = false
        }

        override func viewDidAppear(_ animated: Bool) {
            super.viewDidAppear(animated)
            apply()
        }

        override func viewDidLayoutSubviews() {
            super.viewDidLayoutSubviews()
            apply()
        }

        func apply() {
            guard let bar = tabBarController?.tabBar, let items = bar.items else { return }
            for item in items {
                guard let title = item.title, let id = ids[title], item.accessibilityIdentifier != id else { continue }
                item.accessibilityIdentifier = id
            }
            #if os(tvOS)
            // Apple TV's bar doesn't pass its items' identifiers on to its buttons: each button (a control) by its name.
            func walk(_ view: UIView) {
                if view is UIControl, let label = view.accessibilityLabel, let id = ids[label], view.accessibilityIdentifier != id {
                    view.accessibilityIdentifier = id
                }
                view.subviews.forEach(walk)
            }
            walk(bar)
            #endif
        }
    }
}

#if os(tvOS)
private extension String {
    /// A destination's sidebar row identifier (`nav.home`): not Libraries' (no row of its own), a library's, Now
    /// Playing's or Casting's.
    var isDestination: Bool {
        hasPrefix("nav.") && !hasPrefix("nav.library.") && !["nav.libraries", "nav.nowPlaying", "nav.casting"].contains(self)
    }
}

/// Apple TV's sidebar: its list, found from the focus in it, and its rows' identifiers by their titles (`ids`, the
/// tabs' pages' `tabBarIdentifiers`).
@MainActor
enum TabViewSidebar {
    static var ids: [String: String] = [:]
    /// The list last found: kept however far it scrolls, so a row out of sight of the destinations is still its row.
    private static weak var list: UICollectionView?

    /// The sidebar's list when `item` is in it: the nearest list holding `item`, if it is the one last found or its rows
    /// on screen are every destination, each once (the sidebar as it comes, at its top). Only `item`'s focus
    /// environments are looked at, so a move elsewhere costs a walk up from the item.
    static func list(holding item: (any UIFocusEnvironment)?) -> UICollectionView? {
        var node = item
        while let current = node {
            if let view = current as? UICollectionView {
                guard view === list || isSidebar(view) else { return nil }
                list = view
                return view
            }
            node = current.parentFocusEnvironment
        }
        return nil
    }

    /// Names the sidebar's rows on screen when focus moves into or along it: it makes its cells as it opens and scrolls.
    /// Called on each focus update (`FocusRestore.countUserMoves`).
    static func focusMoved(_ context: UIFocusUpdateContext) {
        guard let list = list(holding: context.nextFocusedItem) else { return }
        for cell in list.visibleCells {
            guard let label = label(of: cell), let id = ids[label], cell.accessibilityIdentifier != id else { continue }
            cell.accessibilityIdentifier = id
        }
    }

    private static func isSidebar(_ list: UICollectionView) -> Bool {
        let rows = list.visibleCells.compactMap { label(of: $0).flatMap { ids[$0] } }.filter(\.isDestination)
        let destinations = Set(ids.values.filter(\.isDestination))
        return !destinations.isEmpty && rows.count == destinations.count && Set(rows) == destinations
    }

    /// The first accessibility label in `object`'s accessibility tree: a row's title.
    private static func label(of object: NSObject) -> String? {
        if let label = object.accessibilityLabel, !label.isEmpty { return label }
        for element in object.accessibilityElements ?? [] {
            if let element = element as? NSObject, let label = label(of: element) { return label }
        }
        for sub in (object as? UIView)?.subviews ?? [] {
            if let label = label(of: sub) { return label }
        }
        return nil
    }
}
#endif
#endif
