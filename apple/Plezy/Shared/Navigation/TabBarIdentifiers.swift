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

        /// The sidebar's list (`TabViewSidebar`), then its rows, the list's cells, each by its title. The list is known by
        /// its place (`beside`), else by its rows (`find`), which have titles only while an assistive technology or a UI
        /// test runs. One found by its rows is kept while it stays in the window with the data source it was found with,
        /// however far it scrolls. A page out of the window (a replaced tab view's) doesn't look.
        private func applyToSidebar() {
            guard let window = view.window else { return }
            let kept = TabViewSidebar.list
            if let list = beside() {
                TabViewSidebar.list = list
                TabViewSidebar.dataSource = list.dataSource
            } else if kept?.window !== window || kept?.dataSource !== TabViewSidebar.dataSource {
                TabViewSidebar.list = find(in: window)
                TabViewSidebar.dataSource = TabViewSidebar.list?.dataSource
            }
            for cell in TabViewSidebar.list?.visibleCells ?? [] {
                guard let label = Self.label(of: cell), let id = ids[label], cell.accessibilityIdentifier != id else { continue }
                cell.accessibilityIdentifier = id
            }
        }

        /// The list the tab view hosts right under the view of the controller its pages are in, beside the view that holds
        /// the pages, their own lists with them.
        private func beside() -> UICollectionView? {
            parent?.view.subviews.lazy.filter { !self.view.isDescendant(of: $0) }.compactMap { $0.subviews.first as? UICollectionView }.first
        }

        /// The list whose rows on screen are every destination, each once: the sidebar as it comes, at its top, wherever
        /// the tab view hosts it.
        private func find(in view: UIView) -> UICollectionView? {
            if let list = view as? UICollectionView {
                let rows = list.visibleCells.compactMap { Self.label(of: $0).flatMap { ids[$0] } }.filter(\.isDestination)
                let destinations = Set(ids.values.filter(\.isDestination))
                if !destinations.isEmpty, rows.count == destinations.count, Set(rows) == destinations { return list }
            }
            for sub in view.subviews {
                if let list = find(in: sub) { return list }
            }
            return nil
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
private extension String {
    /// A destination's sidebar row identifier (`nav.home`): not Libraries' (no row of its own), a library's, Now
    /// Playing's or Casting's.
    var isDestination: Bool {
        hasPrefix("nav.") && !hasPrefix("nav.library.") && !["nav.libraries", "nav.nowPlaying", "nav.casting"].contains(self)
    }
}

/// Apple TV's sidebar's list, once a tab's page has found it (`tabBarIdentifiers`), and the data source it was found
/// with: another means the list was made anew.
@MainActor
enum TabViewSidebar {
    static weak var list: UICollectionView?
    static weak var dataSource: AnyObject?
}
#endif
#endif
