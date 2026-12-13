import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:plezy/media/book.dart';
import 'package:plezy/media/library_query.dart';
import 'package:plezy/media/media_item.dart';
import 'package:plezy/media/media_kind.dart';
import 'package:plezy/services/books/reading_progress.dart';
import 'package:plezy/utils/media_server_http_client.dart';

import '../test_helpers/backend_client_fixtures.dart';

const _row = {
  'Id': 'volume',
  'Name': 'Volume 2',
  'Path': '/library/Volume 2.CBZ',
  'Type': 'Book',
  'RunTimeTicks': 1770000,
  'UserData': {'PlaybackPositionTicks': 420000},
};

void main() {
  test('book queries stay library-scoped across grid, search, shelves and see all', () async {
    final requests = <Map<String, String>>[];
    final client = testJellyfinClient(
      handler: (request) async {
        final views = request.url.path.endsWith('/Views');
        if (!views) {
          expect(request.url.path, '/Items');
          requests.add(request.url.queryParameters);
        }
        final rows = views
            ? [
                {'Id': 'library', 'Name': 'Books', 'CollectionType': 'books'},
              ]
            : [_row];
        return http.Response(
          jsonEncode({'Items': rows, 'TotalRecordCount': 1}),
          200,
          headers: {'content-type': 'application/json'},
        );
      },
    );
    addTearDown(client.close);
    final library = (await client.fetchLibraries()).single;
    expect(library.kind, MediaKind.book);
    final page = await client.fetchLibraryPagedContent(
      library.id,
      libraryKind: library.kind,
      query: const LibraryQuery(),
    );
    final book = page.items.single;
    expect(book.kind, MediaKind.book);
    expect(book.kind.isPlayable, isFalse);
    expect(book.kind.usesLeafWatchCounts, isFalse);
    expect(book.bookFormat, BookFormat.cbz);
    expect(book.bookInfo, 'CBZ · 177 pages');
    expect(book.viewOffsetMs, 42);
    expect(MediaItem.fromJson(book.toJson()).kind, MediaKind.book);
    expect((await client.searchItems('Volume')).single.libraryId, library.id);
    expect(await client.searchItems('Volume', excludedLibraryIds: {library.id}), isEmpty);
    final hubs = await client.fetchLibraryHubs(library.id, libraryName: library.title, libraryKind: library.kind);
    expect(hubs, hasLength(2));
    for (final hub in hubs) {
      expect(hub.items.single.libraryId, library.id);
      final more = await client.fetchMoreHubItemsPage(hub.id, start: 20, size: 10);
      expect(more.items.single.kind, MediaKind.book);
      expect(requests.last['StartIndex'], '20');
    }
    expect(requests, hasLength(6));
    expect(requests.where((q) => q['Filters'] == 'IsResumable'), hasLength(2));
    for (final q in requests) {
      expect(q['IncludeItemTypes'], 'Book');
      expect(q['ParentId'], library.id);
      expect(q['Recursive'], 'true');
      expect(q['Fields']!.split(','), contains('Path'));
    }
  });

  test('a book shelf returns covers and counts without recursive folder user data', () async {
    final client = testJellyfinClient(
      handler: (request) async {
        final query = request.url.queryParameters;
        expect(query['ParentId'], 'books');
        expect(query['Recursive'], 'false');
        final folder = query['IncludeItemTypes'] == 'Folder,CollectionFolder';
        if (folder) {
          expect(query['EnableUserData'], 'false');
          expect(query['Fields'], contains('ChildCount'));
        } else {
          expect(query['IncludeItemTypes'], 'Book');
          expect(query['Fields'], contains('Path'));
        }
        final row = folder
            ? {
                'Id': 'series',
                'Name': 'Comics',
                'Type': 'Folder',
                'ChildCount': 23,
                'ImageTags': {'Primary': 'art'},
              }
            : _row;
        return http.Response(
          jsonEncode({
            'Items': [row],
            'TotalRecordCount': 1,
          }),
          200,
          headers: {'content-type': 'application/json'},
        );
      },
    );
    addTearDown(client.close);
    final rows = await client.fetchBookShelf('books');
    expect(rows.first.kind, MediaKind.folder);
    expect(rows.first.childCount, 23);
    expect(rows.first.thumbPath, contains('/series/Images/Primary'));
    expect(rows.last.bookFormat, BookFormat.cbz);
  });

  test('comic range requests reject short, mismatched and ignored slices', () async {
    var count = 0;
    final client = testJellyfinClient(
      handler: (request) async {
        expect(request.url.path, '/Items/volume/Download');
        expect(request.headers['X-Emby-Token'], 'token');
        expect(request.followRedirects, isFalse);
        expect(request.headers['range'], count == 0 ? 'bytes=-3' : 'bytes=1-3');
        expect(request.headers['accept-encoding'], 'identity');
        return switch (count++) {
          0 => http.Response.bytes([6, 7, 8], 206, headers: {'Content-Range': 'bytes 6-8/9'}),
          1 => http.Response.bytes([1, 2], 206, headers: {'Content-Range': 'bytes 1-3/9'}),
          2 => http.Response.bytes([6, 7, 8], 206, headers: {'Content-Range': 'bytes 6-8/9'}),
          3 => http.Response.bytes([0, 1, 2, 3, 4], 200),
          _ => http.Response.bytes([1, 2, 3], 206, headers: {'Content-Range': 'bytes 1-3/9'}),
        };
      },
    );
    addTearDown(client.close);
    final abort = AbortController();
    final tail = await client.readBookRange('volume', length: 3, abort: abort);
    expect(tail?.total, 9);
    expect(tail?.bytes, [6, 7, 8]);
    for (var i = 0; i < 3; i++) {
      expect(await client.readBookRange('volume', start: 1, length: 3, abort: abort), isNull);
    }
    expect((await client.readBookRange('volume', start: 1, length: 3, abort: abort))?.bytes, [1, 2, 3]);
  });

  test('book request uses the authenticated download endpoint without following redirects', () async {
    final dir = await Directory.systemTemp.createTemp('book-test-');
    addTearDown(() => dir.delete(recursive: true));
    final dest = File('${dir.path}/reader');
    final client = testJellyfinClient(
      handler: (request) async {
        expect(request.url.pathSegments, ['Items', 'volume/2', 'Download']);
        expect(request.url.query, isEmpty);
        expect(request.headers['X-Emby-Token'], 'token');
        expect(request.followRedirects, isFalse);
        return http.Response.bytes([1, 2, 3], 200);
      },
    );
    addTearDown(client.close);
    var received = 0;
    await client.downloadBook(
      'volume/2',
      dest.path,
      abort: AbortController(),
      onProgress: (size, total) => received = size,
    );
    expect(received, 3);
    expect(await dest.readAsBytes(), [1, 2, 3]);
  });

  test('progress writes are coalesced, ordered and normalized to Jellyfin ticks', () async {
    final writes = <int>[];
    final first = Completer<void>();
    final sent = Completer<void>();
    final client = testJellyfinClient(
      handler: (request) async {
        expect(request.url.path, '/UserItems/volume/UserData');
        expect(request.url.queryParameters['userId'], 'user-1');
        expect(request.method, 'POST');
        final json = jsonDecode(request.body) as Map<String, dynamic>;
        writes.add(json['PlaybackPositionTicks'] as int);
        expect(json.containsKey('Played'), isFalse);
        if (writes.length == 1) {
          sent.complete();
          await first.future;
        }
        return http.Response('', 204);
      },
    );
    addTearDown(client.close);
    final item = JellyfinMediaItem(id: 'volume', kind: MediaKind.book, serverId: 'srv-1', viewOffsetMs: 42);
    final progress = ReadingProgress(client, item, 'srv-1/user-1', BookFormat.cbz, 177, () => fail('save failed'));
    expect(progress.initialPage, 42);
    await progress.flush();
    expect(writes, isEmpty);
    progress.movedTo(43);
    progress.movedTo(44);
    final saving = progress.flush();
    await sent.future;
    progress.movedTo(45);
    first.complete();
    await saving;
    await progress.flush();
    expect(writes, [440000, 450000]);
    expect(BookFormat.epub.offsetForPage(25, 100), 250);
    expect(BookFormat.epub.pageForOffset(250, 100), 25);
    expect(BookFormat.pdf.pageForOffset(500, 35), 34);
  });
}
