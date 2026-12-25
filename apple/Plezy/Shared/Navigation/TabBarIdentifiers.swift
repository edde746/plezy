#if os(iOS) || os(tvOS)
import SwiftUI
import UIKit

extension View {
    /// Puts each tab's accessibility identifier (`ids`, by the tab's title) on the tab bar's item, whose button reads it.
    /// `Tab.accessibilityIdentifier` reaches the bar's buttons only some of the time: a tab view made as a session
    /// starts often came up with buttons that had their names but no identifiers. Set on a tab's content; any tab's
    /// does for the whole bar, again on each change and layout, as the bar makes its items anew. Apple TV's sidebar
    /// takes none of them either: its rows' cells get theirs, by their labels, as focus moves.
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
        probe.apply()
    }

    final class Probe: UIViewController {
        var ids: [String: String] = [:]

        override func loadView() {
            view = UIView()
            view.isUserInteractionEnabled = false
            #if os(tvOS)
            // The sidebar makes its cells as it opens and scrolls, each time focus moves into or along it.
            NotificationCenter.default.addObserver(
                self, selector: #selector(focusMoved), name: UIFocusSystem.didUpdateNotification, object: nil
            )
            #endif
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
            #if os(tvOS)
            applyToSidebar()
            #endif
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

        #if os(tvOS)
        @objc private func focusMoved() {
            applyToSidebar()
        }

        /// The sidebar's list (`TabViewSidebar`), by its place: the tab view hosts it right under the view of the
        /// controller its pages are in, beside the one view that holds every page, a page's own lists with it. Then its
        /// rows, the list's cells, each by its title: they have titles only while an assistive technology or a UI test
        /// runs, so the list isn't known by them.
        private func applyToSidebar() {
            if let list = parent?.view.subviews.lazy.compactMap({ $0.subviews.first as? UICollectionView }).first {
                TabViewSidebar.list = list
            }
            for cell in TabViewSidebar.list?.visibleCells ?? [] {
                guard let label = Self.label(of: cell), let id = ids[label], cell.accessibilityIdentifier != id else { continue }
                cell.accessibilityIdentifier = id
            }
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
        #endif
    }
}

#if os(tvOS)
/// Apple TV's sidebar's list, once a tab's page has found it (`tabBarIdentifiers`).
@MainActor
enum TabViewSidebar {
    static weak var list: UICollectionView?
}
#endif
#endif
