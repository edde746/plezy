#if os(iOS)
import PlezyKit
import SwiftUI
import UIKit

/// iPhone's profile menu, the tab bar's last tab's (`AppShell.profileMenu`), in the system menu the player's track menus
/// use (`SystemMenuButton`). A tab can't hold a menu: a pick of the tab asks for it (`request` counts the picks), and the
/// screen showing then opens it from a button laid over the tab's item in the bar (the last item titled `title`), which
/// takes no touch and leaves the bar as the menu goes. Set on each tab's screen; nothing without a `menu`.
struct ProfileTabMenu: ViewModifier {
    let menu: UIMenu?
    let title: String
    let request: Int

    func body(content: Content) -> some View {
        if let menu {
            content.background(
                ProfileTabMenuAnchor(menu: menu, title: title, request: request)
                    .frame(width: 0, height: 0)
                    .accessibilityHidden(true)
            )
        } else {
            content
        }
    }
}

private struct ProfileTabMenuAnchor: UIViewControllerRepresentable {
    let menu: UIMenu
    let title: String
    let request: Int

    func makeUIViewController(context: Context) -> Anchor {
        Anchor(request: request)
    }

    func updateUIViewController(_ anchor: Anchor, context: Context) {
        anchor.button.menu = menu
        anchor.itemTitle = title
        guard anchor.request != request else { return }
        anchor.request = request
        // A turn later: as the bar hands over the tab's pick, the screen showing is out of the window for a moment.
        if #available(iOS 17.4, *) { DispatchQueue.main.async { anchor.open() } }
    }

    final class Anchor: UIViewController {
        let button = MenuSource(type: .system)
        /// The last pick of the tab this screen heard: a screen made after a pick doesn't open the menu for it.
        var request: Int
        /// The tab's item's title, which finds it in the bar.
        var itemTitle = ""

        init(request: Int) {
            self.request = request
            super.init(nibName: nil, bundle: nil)
        }

        @available(*, unavailable)
        required init?(coder: NSCoder) { fatalError("init(coder:) is not supported") }

        override func loadView() {
            view = UIView()
            button.showsMenuAsPrimaryAction = true
            // The entries in the menu's order whichever way it opens: an upward menu would put the first last.
            button.preferredMenuElementOrder = .fixed
            button.isAccessibilityElement = false
            button.onOpen = { [weak button] in button?.runAfterClose { button?.removeFromSuperview() } }
        }

        /// Opens the menu from the tab's item while this screen shows (the screens of the other tabs are out of the
        /// window). The button goes in the bar itself: from a view under the bar (this one) UIKit opened the menu at the
        /// top of the screen.
        @available(iOS 17.4, *)
        func open() {
            guard view.window != nil else { return }
            guard let bar = tabBarController?.tabBar,
                  let item = bar.items?.last(where: { $0.title == itemTitle }),
                  let frame = item.frame(in: bar) else {
                assertionFailure("the tab bar has no profile item to open its menu from")
                return
            }
            bar.addSubview(button)
            button.frame = frame
            button.performPrimaryAction()
        }
    }

    /// The menu's button over the tab's item, which leaves every touch to the item under it.
    final class MenuSource: SystemMenuButton {
        override func point(inside point: CGPoint, with event: UIEvent?) -> Bool { false }
    }
}
#endif
