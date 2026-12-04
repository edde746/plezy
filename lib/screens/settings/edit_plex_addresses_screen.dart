import 'package:flutter/material.dart';
import 'package:provider/provider.dart';

import '../../connection/connection.dart';
import '../../focus/focusable_button.dart';
import '../../focus/focusable_text_field.dart';
import '../../i18n/strings.g.dart';
import '../../media/ids.dart';
import '../../profiles/active_profile_binder.dart';
import '../../services/plex_auth_service.dart';
import '../../services/storage_service.dart';
import '../../widgets/focused_scroll_scaffold.dart';
import 'async_form_state_mixin.dart';

/// Overrides belong to the server on this device, not to the Plex account
/// or a single Plex Home profile.
class EditPlexAddressesScreen extends StatefulWidget {
  const EditPlexAddressesScreen({super.key, required this.connection, this.rebindOnSave = true});

  final PlexAccountConnection connection;
  final bool rebindOnSave;

  @override
  State<EditPlexAddressesScreen> createState() => _EditPlexAddressesScreenState();
}

class _EditPlexAddressesScreenState extends State<EditPlexAddressesScreen> {
  Future<void> _edit(PlexServer server) async {
    final storage = context.read<StorageService>();
    final binder = widget.rebindOnSave ? context.read<ActiveProfileBinder>() : null;
    final key = ServerId(server.clientIdentifier);
    final changed = await showDialog<bool>(
      context: context,
      builder: (_) => _PlexAddressDialog(server: server, storage: storage, serverId: key),
    );
    if (changed != true) return;
    if (mounted) setState(() {});
    await binder?.rebindActive();
  }

  @override
  Widget build(BuildContext context) => FocusedScrollScaffold(
    title: Text(t.connections.plexServerAddresses),
    slivers: [
      SliverList.list(
        children: [
          for (final server in widget.connection.servers)
            ListTile(
              title: Text(server.name),
              subtitle: context.read<StorageService>().getPlexManualAddress(ServerId(server.clientIdentifier)) == null
                  ? null
                  : Text(t.connections.plexManualAddress),
              onTap: () => _edit(server),
            ),
        ],
      ),
    ],
  );
}

class _PlexAddressDialog extends StatefulWidget {
  const _PlexAddressDialog({required this.server, required this.storage, required this.serverId});

  final PlexServer server;
  final StorageService storage;
  final ServerId serverId;

  @override
  State<_PlexAddressDialog> createState() => _PlexAddressDialogState();
}

class _PlexAddressDialogState extends State<_PlexAddressDialog> with AsyncFormStateMixin {
  late final _controller = TextEditingController(text: widget.storage.getPlexManualAddress(widget.serverId));
  final _saveFocus = FocusNode();

  @override
  void dispose() {
    _controller.dispose();
    _saveFocus.dispose();
    super.dispose();
  }

  void _cancel() => Navigator.of(context).pop();

  Future<void> _save() async {
    final value = _controller.text.trim();
    final address = value.isEmpty ? null : PlexServer.parseManualAddressInput(value);
    if (value.isNotEmpty && address == null) {
      setErrorText(t.connections.plexManualAddressInvalid);
      return;
    }

    await runAsync<void>(() async {
      if (address != null) {
        final probe = await PlexServer.probeManualAddress(address);
        if (!mounted) return;
        if (probe.serverId != widget.server.clientIdentifier) {
          final code = probe.serverId == null ? probe.diagnosticCode : 'serverMismatch';
          setErrorText('${t.connections.plexManualAddressUnavailable} ($code)');
          return;
        }
      }
      if (!mounted) return;
      await widget.storage.setPlexManualAddress(widget.serverId, address?.toString());
      if (mounted) Navigator.of(context).pop(true);
    }, errorMapper: (_) => t.connections.plexManualAddressSaveFailed);
  }

  @override
  Widget build(BuildContext context) => AlertDialog(
    title: Text(t.connections.plexManualAddress),
    content: SingleChildScrollView(
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(t.connections.plexManualAddressHelp(serverName: widget.server.name)),
          const SizedBox(height: 16),
          FocusableTextFormField(
            controller: _controller,
            enabled: !busy,
            keyboardType: TextInputType.url,
            autocorrect: false,
            enableSuggestions: false,
            onNavigateDown: _saveFocus.requestFocus,
            decoration: InputDecoration(
              labelText: t.connections.plexManualAddress,
              hintText: 'http://100.64.0.2:32400',
            ),
          ),
          if (busy) ...[const SizedBox(height: 12), const LinearProgressIndicator()],
          ...buildInlineError(Theme.of(context)),
        ],
      ),
    ),
    actions: [
      FocusableButton(
        onPressed: busy ? null : _cancel,
        child: TextButton(onPressed: busy ? null : _cancel, child: Text(t.common.cancel)),
      ),
      FocusableButton(
        focusNode: _saveFocus,
        useBackgroundFocus: true,
        onPressed: busy ? null : _save,
        child: FilledButton(onPressed: busy ? null : _save, child: Text(t.common.save)),
      ),
    ],
  );
}
