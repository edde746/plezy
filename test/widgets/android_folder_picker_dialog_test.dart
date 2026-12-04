import 'dart:io';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:path/path.dart' as p;
import 'package:path_provider_platform_interface/path_provider_platform_interface.dart';
import 'package:plezy/i18n/strings.g.dart';
import 'package:plezy/services/download_storage_service.dart';
import 'package:plezy/services/settings_service.dart';
import 'package:plezy/widgets/android_folder_picker_dialog.dart';
import 'package:plezy/widgets/focusable_list_tile.dart';

import '../test_helpers/io_fakes.dart';
import '../test_helpers/prefs.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  late PathProviderPlatform originalPathProvider;
  late Directory tmpRoot;

  setUpAll(() {
    originalPathProvider = PathProviderPlatform.instance;
    LocaleSettings.setLocaleSync(AppLocale.en);
  });

  setUp(() async {
    resetSharedPreferencesForTest();
    SettingsService.resetForTesting();
    DownloadStorageService.resetForTesting();
    tmpRoot = await Directory.systemTemp.createTemp('android_folder_picker_test_');
    PathProviderPlatform.instance = FakePathProvider(tmpRoot);
    await SettingsService.getInstance();
  });

  tearDown(() async {
    DownloadStorageService.resetForTesting();
    SettingsService.resetForTesting();
    PathProviderPlatform.instance = originalPathProvider;
    if (tmpRoot.existsSync()) {
      await tmpRoot.delete(recursive: true);
    }
  });

  Future<Future<String?>> openDialog(
    WidgetTester tester, {
    Future<List<Directory>?> Function()? externalStorageDirectoriesLoader,
    Future<bool> Function(Directory directory)? directoryWritableChecker,
  }) async {
    tester.view.physicalSize = const Size(1280, 720);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);

    late Future<String?> resultFuture;
    await tester.pumpWidget(
      TranslationProvider(
        child: MaterialApp(
          home: Builder(
            builder: (context) => Scaffold(
              body: ElevatedButton(
                onPressed: () {
                  resultFuture = showAndroidExternalStorageDialog(
                    context,
                    externalStorageDirectoriesLoader: externalStorageDirectoriesLoader,
                    directoryWritableChecker: directoryWritableChecker,
                  );
                },
                child: const Text('Open'),
              ),
            ),
          ),
        ),
      ),
    );
    await tester.tap(find.text('Open'));
    await tester.pump();
    for (var i = 0; i < 100; i++) {
      if (find.byType(CircularProgressIndicator).evaluate().isEmpty) break;
      await tester.runAsync(() => Future<void>.delayed(const Duration(milliseconds: 10)));
      await tester.pump();
    }
    await tester.pumpAndSettle();
    return resultFuture;
  }

  testWidgets('lists internal and external volumes and returns selected downloads path', (tester) async {
    const internalRoot = '/storage/emulated/0/Android/data/com.edde746.plezy/files';
    const sdRoot = '/storage/ABCD-1234/Android/data/com.edde746.plezy/files';
    final expectedSdDownloads = p.join(sdRoot, 'downloads');

    final resultFuture = await openDialog(
      tester,
      externalStorageDirectoriesLoader: () async => [Directory(internalRoot), Directory(sdRoot)],
      directoryWritableChecker: (_) async => true,
    );

    expect(find.text(t.settings.downloadStorageInternal), findsOneWidget);
    expect(find.text(t.settings.downloadStorageExternal(name: 'ABCD-1234')), findsOneWidget);
    expect(find.text(expectedSdDownloads), findsOneWidget);

    await tester.tap(find.text(t.settings.downloadStorageExternal(name: 'ABCD-1234')));
    await tester.pumpAndSettle();

    expect(await resultFuture, expectedSdDownloads);
  });

  testWidgets('supports D-pad enter selection on autofocused volume and cancel dismissal', (tester) async {
    final extDir = Directory(p.join(tmpRoot.path, 'sdcard-files'))..createSync(recursive: true);
    PathProviderPlatform.instance = FakePathProvider(tmpRoot, externalStoragePaths: [extDir.path]);

    final firstResult = await openDialog(tester);
    await tester.sendKeyEvent(LogicalKeyboardKey.enter);
    await tester.pumpAndSettle();

    expect(await firstResult, p.join(extDir.path, 'downloads'));

    final cancelledResult = await openDialog(tester);
    await tester.tap(find.text(t.common.cancel));
    await tester.pumpAndSettle();

    expect(await cancelledResult, isNull);
  });

  testWidgets('disables non-writable volumes and ignores taps on them', (tester) async {
    const internalRoot = '/storage/emulated/0/Android/data/com.edde746.plezy/files';
    const readOnlySdRoot = '/storage/READ-ONLY/Android/data/com.edde746.plezy/files';
    final readOnlyDownloads = p.join(readOnlySdRoot, 'downloads');

    final resultFuture = await openDialog(
      tester,
      externalStorageDirectoriesLoader: () async => [Directory(internalRoot), Directory(readOnlySdRoot)],
      directoryWritableChecker: (dir) async => dir.path != readOnlyDownloads,
    );

    final readOnlyTile = tester.widget<FocusableListTile>(
      find.ancestor(
        of: find.text(t.settings.downloadStorageExternal(name: 'READ-ONLY')),
        matching: find.byType(FocusableListTile),
      ),
    );
    expect(readOnlyTile.enabled, isFalse);
    expect(find.text('$readOnlyDownloads (${t.settings.downloadLocationInvalid})'), findsOneWidget);

    await tester.tap(find.text(t.settings.downloadStorageExternal(name: 'READ-ONLY')));
    await tester.pumpAndSettle();
    expect(find.byType(AlertDialog), findsOneWidget);

    await tester.tap(find.text(t.common.cancel));
    await tester.pumpAndSettle();
    expect(await resultFuture, isNull);
  });

  testWidgets('marks the currently configured custom download location as selected', (tester) async {
    final extDir = Directory(p.join(tmpRoot.path, 'storage', 'SD-99', 'Android', 'data', 'pkg', 'files'))
      ..createSync(recursive: true);
    final configuredDownloads = p.join(extDir.path, 'downloads');

    final settings = await SettingsService.getInstance();
    await settings.write(SettingsService.customDownloadPathType, 'file');
    await settings.write(SettingsService.customDownloadPath, configuredDownloads);
    await tester.runAsync(() => DownloadStorageService.instance.initialize(settings));

    final resultFuture = await openDialog(
      tester,
      externalStorageDirectoriesLoader: () async => [extDir],
      directoryWritableChecker: (_) async => true,
    );

    final tile = tester.widget<FocusableListTile>(
      find.ancestor(
        of: find.text(t.settings.downloadStorageExternal(name: 'SD-99')),
        matching: find.byType(FocusableListTile),
      ),
    );
    expect(tile.selected, isTrue);

    await tester.tap(find.text(t.common.cancel));
    await tester.pumpAndSettle();
    expect(await resultFuture, isNull);
  });

  testWidgets('shows unavailable message when no external directories are returned', (tester) async {
    final resultFuture = await openDialog(tester, externalStorageDirectoriesLoader: () async => const <Directory>[]);

    expect(find.text(t.settings.downloadLocationPickerUnavailable), findsOneWidget);

    await tester.tap(find.text(t.common.cancel));
    await tester.pumpAndSettle();
    expect(await resultFuture, isNull);
  });

  testWidgets('displays error text when loading external directories fails', (tester) async {
    final resultFuture = await openDialog(
      tester,
      externalStorageDirectoriesLoader: () async => throw StateError('storage unavailable'),
    );

    expect(find.textContaining('storage unavailable'), findsOneWidget);

    await tester.tap(find.text(t.common.cancel));
    await tester.pumpAndSettle();
    expect(await resultFuture, isNull);
  });
}
