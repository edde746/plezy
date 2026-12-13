import 'dart:convert';
import 'dart:io';

import 'package:archive/archive.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:path_provider_platform_interface/path_provider_platform_interface.dart';
import 'package:plezy/media/book.dart';
import 'package:plezy/media/media_item.dart';
import 'package:plezy/media/media_kind.dart';
import 'package:plezy/screens/books/book_reader_screen.dart';
import 'package:plezy/services/books/book_document.dart';
import 'package:plezy/theme/mono_theme.dart';
import 'package:plezy/utils/media_server_http_client.dart';

import '../test_helpers/io_fakes.dart';

class _Books implements BookClient {
  _Books(this.bytes);
  final Uint8List bytes;
  final offsets = <int>[];
  @override
  Future<void> downloadBook(
    String itemId,
    String destination, {
    required AbortController abort,
    required void Function(int, int?) onProgress,
  }) async {
    await File(destination).writeAsBytes(bytes);
    onProgress(bytes.length, bytes.length);
  }

  @override
  Future<void> saveBookPosition(String itemId, int offset) async => offsets.add(offset);
}

Uint8List _comic() {
  final archive = Archive();
  final pixel = base64Decode(
    'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAAC0lEQVQYV2NgAAIAAAUAAarVyFEAAAAASUVORK5CYII=',
  );
  for (final n in [1, 2, 3]) {
    archive.addFile(ArchiveFile.bytes('$n.png', pixel));
  }
  return Uint8List.fromList(ZipEncoder().encode(archive));
}

Uint8List _epub() {
  final archive = Archive();
  void add(String name, String value) => archive.addFile(ArchiveFile.bytes(name, utf8.encode(value)));
  add('META-INF/container.xml', '<container><rootfile full-path="index.opf"/></container>');
  add(
    'index.opf',
    '<package><manifest><item id="a" href="one.xhtml"/><item id="b" href="two.xhtml"/></manifest>'
        '<spine><itemref idref="a"/><itemref idref="b"/></spine></package>',
  );
  add('one.xhtml', '<html><body><p>First chapter</p></body></html>');
  add('two.xhtml', '<html><body><p>Second chapter</p></body></html>');
  return Uint8List.fromList(ZipEncoder().encode(archive));
}

// The adjacent page may still be decoding on a real isolate while the
// test clock advances. Give animations bounded time instead of waiting for
// all indeterminate progress indicators to settle.
Future<void> settlePage(WidgetTester tester) async {
  for (var frame = 0; frame < 15; frame++) {
    await tester.pump(const Duration(milliseconds: 60));
  }
}

void main() {
  late Directory dir;
  late PathProviderPlatform original;
  setUp(() {
    dir = Directory.systemTemp.createTempSync('reader-widget-');
    original = PathProviderPlatform.instance;
    PathProviderPlatform.instance = FakePathProvider(dir);
  });
  tearDown(() {
    PathProviderPlatform.instance = original;
    dir.deleteSync(recursive: true);
  });

  test('private reader cache is cleaned after close and invalid files', () async {
    final doc = await BookDocument.open(_Books(_epub()), 'id', AbortController(), (_, _) {});
    expect(doc.length, 2);
    expect(doc.textAt(1)!.single.spans.single.text, 'Second chapter');
    await doc.close();
    await expectLater(
      BookDocument.open(_Books(Uint8List(20)), 'id', AbortController(), (_, _) {}),
      throwsUnsupportedError,
    );
    expect(dir.listSync(recursive: true).whereType<File>(), isEmpty);
  });

  test('recent pages are reused, evicted and released on memory pressure or close', () async {
    final doc = await BookDocument.open(_Books(_comic()), 'id', AbortController(), (_, _) {});
    final pages = [for (var index = 0; index < 3; index++) await doc.render(index)];
    for (final (index, image) in pages.indexed) {
      doc.releasePage(index, image);
    }
    expect(doc.takePage(0), isNull);
    expect(pages.first.debugDisposed, isTrue);
    final restored = doc.takePage(1);
    expect(restored, same(pages[1]));
    expect(doc.takePage(1), isNull);
    doc.clearPageCache();
    expect(pages.last.debugDisposed, isTrue);
    expect(restored!.debugDisposed, isFalse);
    doc.releasePage(1, restored);
    await doc.close();
    expect(restored.debugDisposed, isTrue);
  });

  testWidgets('an unfinished swipe never publishes reading progress', (tester) async {
    final client = _Books(_epub());
    await tester.runAsync(() async {
      await tester.pumpWidget(
        MaterialApp(
          theme: monoTheme(MonoPalette.light),
          home: BookReaderScreen(
            item: const JellyfinMediaItem(id: 'v', kind: MediaKind.book, serverId: 's'),
            client: client,
            cacheServerId: 's/u',
          ),
        ),
      );
      for (var i = 0; i < 80 && find.byType(PageView).evaluate().isEmpty; i++) {
        await Future<void>.delayed(const Duration(milliseconds: 20));
        await tester.pump();
      }
    });
    final view = find.byType(PageView);
    final drag = await tester.startGesture(tester.getCenter(view) + const Offset(300, 0));
    await drag.moveBy(const Offset(-40, 0));
    await tester.pump();
    await drag.moveBy(const Offset(-490, 0));
    await tester.pump();
    expect(tester.widget<PageView>(view).controller!.page, greaterThan(.5));
    await tester.pump(const Duration(seconds: 1));
    expect(client.offsets, isEmpty);
    await drag.moveBy(const Offset(475, 0));
    await tester.pump();
    await drag.up();
    await settlePage(tester);
    expect(client.offsets, isEmpty);
    expect(find.text('Section 1 of 2'), findsOneWidget);
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('comic swipe, edge tap and hiding controls retain the current page', (tester) async {
    final client = _Books(_comic());
    await tester.runAsync(() async {
      await tester.pumpWidget(
        MaterialApp(
          theme: monoTheme(MonoPalette.dark),
          home: BookReaderScreen(
            item: const JellyfinMediaItem(id: 'v', kind: MediaKind.book, serverId: 'srv'),
            client: client,
            cacheServerId: 'srv/u',
          ),
        ),
      );
      for (var i = 0; i < 80 && find.byType(RawImage).evaluate().isEmpty; i++) {
        await Future<void>.delayed(const Duration(milliseconds: 20));
        await tester.pump();
      }
    });
    expect(find.byType(InteractiveViewer), findsWidgets);
    expect(find.text('Page 1 of 3'), findsOneWidget);
    await tester.fling(find.byType(PageView), const Offset(-500, 0), 1200);
    await settlePage(tester);
    expect(find.text('Page 2 of 3'), findsOneWidget);
    await tester.tap(find.byType(PageView));
    await settlePage(tester);
    expect(find.text('Page 2 of 3'), findsNothing);
    await tester.tap(find.byType(PageView));
    await settlePage(tester);
    expect(find.text('Page 2 of 3'), findsOneWidget);
    await tester.tapAt(tester.getCenter(find.byType(PageView)) + const Offset(320, 0));
    await settlePage(tester);
    expect(find.text('Page 3 of 3'), findsOneWidget);
    await tester.tap(find.byTooltip('Two-page view'));
    await settlePage(tester);
    expect(find.text('Pages 2–3 of 3'), findsOneWidget);
    await tester.tap(find.byTooltip('Read right to left'));
    await settlePage(tester);
    await tester.tap(find.byTooltip('Browse pages'));
    await settlePage(tester);
    expect(find.byType(GridView), findsOneWidget);
    await tester.tap(find.text('1').last);
    await settlePage(tester);
    expect(find.text('Page 1 of 3'), findsOneWidget);
    await tester.sendKeyEvent(LogicalKeyboardKey.arrowLeft);
    await settlePage(tester);
    expect(find.text('Pages 2–3 of 3'), findsOneWidget);
    await tester.tap(find.byTooltip('Single-page view'));
    await settlePage(tester);
    expect(find.text('Page 2 of 3'), findsOneWidget);
    await tester.tap(find.byType(PageView));
    await tester.pump(const Duration(milliseconds: 80));
    await tester.tap(find.byType(PageView));
    await settlePage(tester);
    final zoom = tester.widgetList<InteractiveViewer>(find.byType(InteractiveViewer));
    expect(zoom.any((viewer) => viewer.transformationController!.value.getMaxScaleOnAxis() == 2), isTrue);
    expect(find.text('Page 2 of 3'), findsOneWidget);
    await tester.pumpWidget(const SizedBox.shrink());
  });

  for (final theme in [MonoPalette.light, MonoPalette.dark]) {
    testWidgets('EPUB responds to keys, persists position and respects palette ${theme.brightness}', (tester) async {
      tester.view.physicalSize = const Size(375, 660);
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.reset);
      final client = _Books(_epub());
      final appTheme = monoTheme(theme);
      await tester.runAsync(() async {
        await tester.pumpWidget(
          MaterialApp(
            theme: appTheme,
            home: BookReaderScreen(
              item: const JellyfinMediaItem(id: 'volume', kind: MediaKind.book, serverId: 'server', title: 'Example'),
              client: client,
              cacheServerId: 'server/account',
            ),
          ),
        );
        for (var i = 0; i < 80 && find.byType(PageView).evaluate().isEmpty; i++) {
          await Future<void>.delayed(const Duration(milliseconds: 20));
          await tester.pump();
        }
      });
      expect(find.text('First chapter', findRichText: true), findsOneWidget);
      expect(client.offsets, isEmpty);
      expect(Theme.of(tester.element(find.byType(PageView))).colorScheme.surface, appTheme.colorScheme.surface);
      await tester.sendKeyEvent(LogicalKeyboardKey.arrowRight);
      await tester.pumpAndSettle();
      expect(find.text('Second chapter', findRichText: true), findsOneWidget);
      await tester.pump(const Duration(seconds: 1));
      expect(client.offsets, [500]);
      await tester.tap(find.byTooltip('Serif typeface'));
      await tester.pumpAndSettle();
      await tester.tap(find.byTooltip('Contents'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('First chapter').last);
      await tester.pumpAndSettle();
      expect(find.text('Section 1 of 2'), findsOneWidget);
      await tester.pump(const Duration(seconds: 1));
      expect(client.offsets, [500, 0]);
      await tester.pumpWidget(const SizedBox.shrink());
    });
  }
}
