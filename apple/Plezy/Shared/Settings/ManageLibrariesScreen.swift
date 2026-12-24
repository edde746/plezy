import SwiftUI
import PlezyKit

/// Manage libraries (`SettingsPageId.MANAGE_LIBRARIES`) over the Libraries destination's store (`AppSession.libraries`):
/// every library in the Libraries order, each a switch for whether it shows, its server under its name where they come
/// from several. On iPhone and iPad the list's own drag reorders it (`onMove`); on the Mac, whose form has no drag of its
/// own, a row dragged by its handle (`TrackDragHandle`, while there are several libraries) onto another takes its place.
/// Every row's context menu (a long press, a right click, a held Select on Apple TV) has Move up and Move down where the
/// library can go, then, where the user administers its server, the admin actions, each asked first in an alert. Each
/// change goes to the store at once. Without libraries: a spinner while they load, the error with Retry where that
/// failed, or that there are none.
///
/// Accessibility identifiers: `settings.libraries.row.<i>` (the switch), `.handle` (the Mac's drag handle), the menu's
/// `.up`, `.down` and `.<action>` (`scan`, `analyze`, `refresh_metadata`, `empty_trash`).
struct ManageLibrariesScreen: View {
    let app: AppModel

    @State private var model: StoreModel<LibrariesScreenStore, LibrariesUiState>?
    @State private var asking: (library: MediaLibrary, action: LibraryAdminAction)?

    init(app: AppModel) {
        self.app = app
        _model = State(initialValue: StoreModel(app.session.libraries()) { $0.state })
    }

    var body: some View {
        if let model {
            let state = model.state.state
            let libraries = state.libraries
            let multiple = Set(libraries.compactMap(\.serverId)).count > 1
            SettingsPageFrame(title: T.shared.libraries.manageLibraries, id: SettingsPageId.manageLibraries.probe) {
                if libraries.isEmpty {
                    switch state.load {
                    case .loading:
                        LoadingStateView()
                    case .error:
                        ErrorStateView(message: state.error ?? T.shared.errors.unableToLoad(context: T.shared.libraries.title), onRetry: model.store.refresh)
                    default:
                        EmptyStateView(message: T.shared.libraries.noLibrariesFound, systemImage: "play.rectangle.on.rectangle")
                    }
                } else {
                    Form {
                        Section {
                            ForEach(Array(libraries.enumerated()), id: \.element.globalKey) { index, library in
                                let id = "settings.libraries.row.\(index)"
                                row(library, id: id, handle: libraries.count > 1) {
                                    SettingsToggleRow(
                                        title: library.title,
                                        subtitle: multiple ? library.serverName : nil,
                                        checked: !state.hiddenKeys.contains(library.globalKey),
                                        id: id
                                    ) { model.store.setHidden(globalKey: library.globalKey, hide: !$0) }
                                }
                                .contextMenu { menu(model.store, library, index: index, count: libraries.count, id: id) }
                                #if os(macOS)
                                // A library dragged by its handle onto this row takes its place.
                                .dropDestination(for: String.self) { keys, _ in
                                    guard let key = keys.first, key != library.globalKey,
                                          libraries.contains(where: { $0.globalKey == key }) else { return false }
                                    model.store.moveLibrary(globalKey: key, toIndex: Int32(index))
                                    return true
                                }
                                #endif
                            }
                            #if os(iOS)
                            .onMove { from, to in
                                guard let source = from.first else { return }
                                // `to` counts the list with the row still in place; the store takes the index it ends at.
                                model.store.moveLibrary(globalKey: libraries[source].globalKey, toIndex: Int32(to > source ? to - 1 : to))
                            }
                            #endif
                        } footer: {
                            #if !os(tvOS)
                            if libraries.count > 1 { Text(T.shared.libraries.dragToReorder) }
                            #endif
                        }
                    }
                    .settingsForm()
                }
            }
            .confirmation(
                asking.map { ask in
                    Confirmation(
                        title: ask.action.confirmTitle, message: ask.action.confirmMessage(library: ask.library),
                        confirmLabel: ask.action.label, cancelLabel: T.shared.common.cancel, destructive: ask.action.destructive,
                        confirmId: "libraries.admin.confirm", cancelId: "libraries.admin.cancel"
                    )
                },
                onConfirm: {
                    if let ask = asking { model.store.runAdminAction(library: ask.library, action: ask.action) }
                    asking = nil
                },
                onCancel: { asking = nil }
            )
            .task { await model.state.observe() }
        }
    }

    /// A library's row (`content`, its switch): on the Mac after its drag handle where `handle`.
    @ViewBuilder
    private func row<Content: View>(_ library: MediaLibrary, id: String, handle: Bool, @ViewBuilder content: () -> Content) -> some View {
        #if os(macOS)
        HStack(spacing: 8) {
            if handle {
                TrackDragHandle(key: library.globalKey, id: "\(id).handle", height: 28)
                    // Its target reaches into the row's margins: the row stays as tall as its switch's.
                    .padding(.vertical, -6)
            }
            content()
        }
        #else
        content()
        #endif
    }

    /// Move up and Move down where `library` can go, then its admin actions.
    @ViewBuilder
    private func menu(_ store: LibrariesScreenStore, _ library: MediaLibrary, index: Int, count: Int, id: String) -> some View {
        if index > 0 {
            Button { store.moveLibrary(globalKey: library.globalKey, toIndex: Int32(index - 1)) } label: {
                Label(T.shared.libraries.moveUp, systemImage: "arrow.up")
            }
            .accessibilityIdentifier("\(id).up")
        }
        if index < count - 1 {
            Button { store.moveLibrary(globalKey: library.globalKey, toIndex: Int32(index + 1)) } label: {
                Label(T.shared.libraries.moveDown, systemImage: "arrow.down")
            }
            .accessibilityIdentifier("\(id).down")
        }
        ForEach(store.adminActions(library: library), id: \.self) { action in
            Button(role: action.destructive ? .destructive : nil) { asking = (library, action) } label: {
                Label(action.label, systemImage: action.systemImage)
            }
            .accessibilityIdentifier("\(id).\(action.name.lowercased())")
        }
    }
}

extension LibraryAdminAction {
    /// The action's symbol in a library's menu.
    var systemImage: String {
        switch self {
        case .scan: "arrow.clockwise"
        case .analyze: "chart.bar.xaxis"
        case .refreshMetadata: "arrow.triangle.2.circlepath"
        default: "trash"
        }
    }
}
