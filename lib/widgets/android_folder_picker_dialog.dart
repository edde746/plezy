import 'dart:async';
import 'dart:io';

import 'package:flutter/material.dart';
import 'package:material_symbols_icons/symbols.dart';
import 'package:path/path.dart' as p;
import 'package:path_provider/path_provider.dart';

import '../i18n/strings.g.dart';
import '../services/download_storage_service.dart';
import '../utils/dialogs.dart';
import 'app_icon.dart';
import 'dialog_action_button.dart';
import 'focusable_list_tile.dart';

/// Prompts the user to pick one of Android's app-specific external storage
/// directories returned by `getExternalStorageDirectories()` (which wraps
/// `Context.getExternalFilesDirs(null)`), covering internal shared storage and
/// mounted SD cards / USB volumes without needing SAF or `MANAGE_EXTERNAL_STORAGE`.
Future<String?> showAndroidExternalStorageDialog(
  BuildContext context, {
  @visibleForTesting Future<List<Directory>?> Function()? externalStorageDirectoriesLoader,
  @visibleForTesting Future<bool> Function(Directory directory)? directoryWritableChecker,
}) {
  return showScopedDialog<String>(
    context: context,
    builder: (_) => _AndroidExternalStorageDialog(
      externalStorageDirectoriesLoader: externalStorageDirectoriesLoader,
      directoryWritableChecker: directoryWritableChecker,
    ),
  );
}

typedef _StorageChoice = ({String label, String path, bool isRemovable, bool isWritable});

class _AndroidExternalStorageDialog extends StatefulWidget {
  final Future<List<Directory>?> Function()? externalStorageDirectoriesLoader;
  final Future<bool> Function(Directory directory)? directoryWritableChecker;

  const _AndroidExternalStorageDialog({this.externalStorageDirectoriesLoader, this.directoryWritableChecker});

  @override
  State<_AndroidExternalStorageDialog> createState() => _AndroidExternalStorageDialogState();
}

class _AndroidExternalStorageDialogState extends State<_AndroidExternalStorageDialog> {
  bool _loading = true;
  List<_StorageChoice> _choices = const [];
  String? _error;

  @override
  void initState() {
    super.initState();
    unawaited(_loadVolumes());
  }

  Future<void> _loadVolumes() async {
    try {
      final loader = widget.externalStorageDirectoriesLoader ?? getExternalStorageDirectories;
      final writableChecker = widget.directoryWritableChecker ?? DownloadStorageService.instance.isDirectoryWritable;
      final dirs = await loader() ?? const <Directory>[];
      final choices = <_StorageChoice>[];

      for (final dir in dirs) {
        // Place downloads in `<externalFilesDir>/downloads` so artwork sits in sibling `artwork/`.
        final downloadPath = p.join(dir.path, 'downloads');
        final writable = await writableChecker(Directory(downloadPath));
        final parsed = _describeVolume(dir.path);
        choices.add((label: parsed.label, path: downloadPath, isRemovable: parsed.isRemovable, isWritable: writable));
      }

      if (!mounted) return;
      setState(() {
        _choices = choices;
        _loading = false;
      });
    } catch (e) {
      if (!mounted) return;
      setState(() {
        _error = '$e';
        _loading = false;
      });
    }
  }

  static ({String label, bool isRemovable}) _describeVolume(String dirPath) {
    final segments = p.split(dirPath);
    // Typical Android paths: /storage/emulated/0/Android/data/<pkg>/files
    // or /storage/<UUID>/Android/data/<pkg>/files
    final storageIndex = segments.indexOf('storage');
    if (storageIndex != -1 && storageIndex + 1 < segments.length) {
      final volumeSegment = segments[storageIndex + 1];
      if (volumeSegment == 'emulated') {
        return (label: t.settings.downloadStorageInternal, isRemovable: false);
      }
      return (label: t.settings.downloadStorageExternal(name: volumeSegment), isRemovable: true);
    }
    return (label: dirPath, isRemovable: false);
  }

  @override
  Widget build(BuildContext context) {
    final currentPath = DownloadStorageService.instance.customFileRootPath;

    return AlertDialog(
      title: Text(t.settings.selectFolder),
      content: SizedBox(
        width: 480,
        child: _loading
            ? const SizedBox(height: 96, child: Center(child: CircularProgressIndicator()))
            : _error != null
            ? Text(_error!)
            : _choices.isEmpty
            ? Text(t.settings.downloadLocationPickerUnavailable)
            : SingleChildScrollView(
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    for (var i = 0; i < _choices.length; i++)
                      FocusableListTile(
                        autofocus: i == 0,
                        enabled: _choices[i].isWritable,
                        selected: currentPath == _choices[i].path,
                        leading: AppIcon(_choices[i].isRemovable ? Symbols.sd_card_rounded : Symbols.storage_rounded),
                        title: Text(_choices[i].label),
                        subtitle: Text(
                          _choices[i].isWritable
                              ? _choices[i].path
                              : '${_choices[i].path} (${t.settings.downloadLocationInvalid})',
                          maxLines: 2,
                          overflow: TextOverflow.ellipsis,
                        ),
                        onTap: _choices[i].isWritable ? () => Navigator.pop(context, _choices[i].path) : null,
                      ),
                  ],
                ),
              ),
      ),
      actions: [DialogActionButton(onPressed: () => Navigator.pop(context), label: t.common.cancel)],
    );
  }
}
