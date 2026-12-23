#if os(macOS)
import SwiftUI
import AppKit
import Carbon.HIToolbox
import PlezyKit

/// Keyboard shortcuts (the Mac): one row per player action in default order, its id under its name and its keys in
/// a chip; a press opens the recorder. Reset in the toolbar asks first, then puts back every default.
/// Harness names: `settings.keys.<reset|row.<action>>`.
struct KeyboardShortcutsScreen: View {
    let app: AppModel

    @State private var model: SettingsStoreModel<KeyboardShortcutsPage, KeyboardShortcutsUiState>?

    init(app: AppModel, route: any Route) {
        self.app = app
        _model = State(initialValue: .retained(
            app: app, route: route, key: "settings.keys",
            create: { app.session.settings.keyboardShortcuts() },
            flow: { $0.state },
            release: { $0.release() }
        ))
    }

    var body: some View {
        if let model {
            KeyboardShortcutsContent(model: model)
        }
    }
}

private struct KeyboardShortcutsContent: View {
    let model: SettingsStoreModel<KeyboardShortcutsPage, KeyboardShortcutsUiState>

    @State private var recording: String?
    @State private var resetting = false
    @State private var toast: SettingsEventMessage?

    var body: some View {
        let state = model.state.state
        let store = model.store
        SettingsPageFrame(title: T.shared.settings.keyboardShortcuts, id: SettingsPageId.keyboardShortcuts.probe) {
            Form {
                Section {
                    ForEach(state.rows, id: \.actionId) { row in
                        SettingsLinkRow(title: row.title, subtitle: row.actionId, trailingSymbol: nil, id: "settings.keys.row.\(row.actionId)") {
                            recording = row.actionId
                        } accessory: {
                            KeyChip(keys: row.keys, unset: row.unset)
                        }
                    }
                }
            }
            .settingsForm()
        }
        .toolbar {
            ToolbarItem(placement: .primaryAction) {
                Button(T.shared.common.reset) { resetting = true }
                    .accessibilityIdentifier("settings.keys.reset")
            }
        }
        .appSheet(item: recording, onDismiss: { recording = nil }) { actionId in
            if let row = state.rows.first(where: { $0.actionId == actionId }) {
                ShortcutRecorderSheet(title: row.title, recorder: store.recorder(actionId: actionId)) { recording = nil }
            }
        }
        .confirmation(
            resetting
                ? Confirmation(
                    title: T.shared.settings.resetToDefault, message: T.shared.settings.resetShortcutsConfirm,
                    confirmLabel: T.shared.common.reset, cancelLabel: T.shared.common.cancel,
                    confirmId: "settings.confirm.ok", cancelId: "settings.confirm.cancel"
                )
                : nil,
            onConfirm: {
                resetting = false
                store.resetAll()
            },
            onCancel: { resetting = false }
        )
        .toast(toast?.text, id: "settings.toast", isError: toast?.error == true) { toast = nil }
        .task { await model.state.observe() }
        .task {
            for await message in store.messages { toast = message }
        }
    }
}

/// A hotkey as it reads ("⌘ + →"), monospace in a bordered chip; "No shortcut set" dimmed when `unset`.
private struct KeyChip: View {
    let keys: String
    let unset: Bool

    var body: some View {
        Text(keys)
            .font(.body.monospaced())
            .foregroundStyle(unset ? AnyShapeStyle(Palette.onSurfaceVariant) : AnyShapeStyle(.primary))
            .padding(.horizontal, 12)
            .padding(.vertical, 6)
            .overlay(RoundedRectangle(cornerRadius: 8).strokeBorder(Palette.outline, lineWidth: 1))
    }
}

/// The recorder: "Press the shortcut now" over the shortcut it would save; the next key pressed with its modifiers (a
/// modifier alone waits for the key; Escape closes it, Tab moves on) becomes the shared recorder's edit, read as
/// the player reads it (`InputKey(_:)`), and so does Clear shortcut. Save stores the edit: saved, or taken by another action ("already assigned", the
/// page's toast), closes the sheet; a failure ("Error") keeps it open to retry. Cancel discards it.
/// Harness names: `settings.keys.<capture|clear|save|cancel|error>`.
private struct ShortcutRecorderSheet: View {
    let title: String
    let onClose: () -> Void
    /// Kept for the sheet's life: the page rebuilds this view, which must keep its edit.
    @State private var recorder: ShortcutRecorder
    @State private var observed: StoreObserver<ShortcutRecorderUiState>
    @State private var monitor: Any?

    init(title: String, recorder: ShortcutRecorder, onClose: @escaping () -> Void) {
        self.title = title
        self.onClose = onClose
        _recorder = State(initialValue: recorder)
        _observed = State(initialValue: StoreObserver(recorder.state))
    }

    var body: some View {
        let state = observed.state
        let hotkeys = T.shared.hotkeys
        let clear = SheetAction(
            title: hotkeys.clearShortcut, id: "settings.keys.clear", role: .destructive, enabled: !state.unset && !state.saving
        ) { recorder.clear() }
        let cancel = SheetAction(title: T.shared.common.cancel, id: "settings.keys.cancel", enabled: !state.saving, action: onClose)
        let save = SheetAction(title: T.shared.common.save, id: "settings.keys.save", enabled: state.canSave) {
            let box = UncheckedBox(recorder)
            Task {
                if await Self.save(box)?.closesRecorder == true { onClose() }
            }
        }
        SheetPage(title: hotkeys.setShortcutFor(actionName: title), cancel: cancel, confirm: save) {
            Form {
                Section {
                    VStack(spacing: 8) {
                        Text(hotkeys.recordingShortcut).font(.title3)
                        Text("\(hotkeys.currentShortcut) \(state.keys)").font(.body.monospaced()).mutedForeground()
                    }
                    .frame(maxWidth: .infinity, minHeight: 88)
                    .accessibilityElement(children: .combine)
                    .accessibilityIdentifier("settings.keys.capture")
                } footer: {
                    if state.failed {
                        Text(T.shared.common.error)
                            .foregroundStyle(Palette.error)
                            .accessibilityIdentifier("settings.keys.error")
                    }
                }
                Section {
                    Button(clear.title, role: .destructive, action: clear.action)
                        .disabled(!clear.enabled)
                        .accessibilityIdentifier(clear.id)
                }
            }
            .settingsForm()
        }
        .task { await observed.observe() }
        .onAppear(perform: startCapture)
        .onDisappear(perform: stopCapture)
    }

    /// Takes the window's key presses while the recorder is open: Escape and Tab go on to the sheet, a modifier alone
    /// is a flags change and never comes here, and any other key is captured and swallowed.
    private func startCapture() {
        monitor = NSEvent.addLocalMonitorForEvents(matching: .keyDown) { event in
            if event.keyCode == UInt16(kVK_Escape) || event.keyCode == UInt16(kVK_Tab) { return event }
            let pressed = UncheckedBox(event)
            MainActor.assumeIsolated { capture(pressed.value) }
            return nil
        }
    }

    private func stopCapture() {
        if let monitor { NSEvent.removeMonitor(monitor) }
        monitor = nil
    }

    private func capture(_ event: NSEvent) {
        guard let key = InputKey(event) else { return }
        let flags = event.modifierFlags
        recorder.capture(key: key, modifiers: KeyModifiers(
            shift: flags.contains(.shift), ctrl: flags.contains(.control), alt: flags.contains(.option), meta: flags.contains(.command)
        ))
    }

    nonisolated private static func save(_ recorder: UncheckedBox<ShortcutRecorder>) async -> ShortcutResult? {
        try? await recorder.value.save()
    }
}
#endif
