import 'package:drift/native.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:plezy/database/app_database.dart';
import 'package:plezy/media/media_kind.dart';
import 'package:plezy/services/jellyfin_api_cache.dart';

import '../test_helpers/backend_client_fixtures.dart';
import '../test_helpers/http_fixtures.dart';

void main() {
  late AppDatabase db;

  setUp(() {
    db = AppDatabase.forTesting(NativeDatabase.memory());
    JellyfinApiCache.initialize(db);
  });

  tearDown(() async {
    await db.close();
  });

  test('fetchItem loads AdditionalParts only for a multi-part item and caches them', () async {
    final requests = <Uri>[];
    final client = testJellyfinClient(
      handler: (request) async {
        requests.add(request.url);
        if (request.url.path == '/Users/user-1/Items/movie-cd1') {
          return jsonResponse({'Id': 'movie-cd1', 'Name': 'Movie CD1', 'Type': 'Movie', 'PartCount': 2});
        }
        if (request.url.path == '/Videos/movie-cd1/AdditionalParts') {
          return jsonResponse({
            'Items': [
              {'Id': 'movie-cd2', 'Name': 'Movie CD2', 'Type': 'Video', 'PartCount': 1},
            ],
          });
        }
        return http.Response('', 404);
      },
    );
    addTearDown(client.close);

    final item = (await client.fetchItem('movie-cd1'))!;

    expect(item.partCount, 2);
    expect(item.additionalParts, hasLength(1));
    expect(item.resolvedAdditionalParts.single.id, 'movie-cd2');
    expect(item.resolvedAdditionalParts.single.title, 'Movie CD2');
    expect(item.resolvedAdditionalParts.single.kind, MediaKind.clip);
    expect(requests.map((uri) => uri.path), ['/Users/user-1/Items/movie-cd1', '/Videos/movie-cd1/AdditionalParts']);
    expect(requests.first.queryParameters['Fields'], isNot(contains('PartCount')));
    expect(requests.first.queryParameters['Fields'], isNot(contains('AdditionalParts')));
    expect(requests.last.queryParameters, {'userId': 'user-1'});

    // The enriched raw DTO is also what the fresh-cache path maps, so the row
    // written for a detail screen does not lose its parts.
    final cached = (await client.fetchItemFreshCacheFirst('movie-cd1'))!;
    expect(cached.resolvedAdditionalParts.single.id, 'movie-cd2');
  });

  test('fetchItem skips AdditionalParts for a single-file item', () async {
    final requests = <Uri>[];
    final client = testJellyfinClient(
      handler: (request) async {
        requests.add(request.url);
        return jsonResponse({'Id': 'movie-single', 'Name': 'Single-file movie', 'Type': 'Movie', 'PartCount': 1});
      },
    );
    addTearDown(client.close);

    final item = (await client.fetchItem('movie-single'))!;

    expect(item.partCount, 1);
    expect(item.resolvedAdditionalParts, isEmpty);
    expect(requests.map((uri) => uri.path), ['/Users/user-1/Items/movie-single']);
  });

  test('AdditionalParts failure does not fail the primary detail load', () async {
    final client = testJellyfinClient(
      handler: (request) async {
        if (request.url.path == '/Users/user-1/Items/movie-cd1') {
          return jsonResponse({'Id': 'movie-cd1', 'Name': 'Movie CD1', 'Type': 'Movie', 'PartCount': 2});
        }
        if (request.url.path == '/Videos/movie-cd1/AdditionalParts') {
          return http.Response('error', 500);
        }
        return http.Response('', 404);
      },
    );
    addTearDown(client.close);

    final item = (await client.fetchItem('movie-cd1'))!;

    expect(item.title, 'Movie CD1');
    expect(item.resolvedAdditionalParts, isEmpty);
  });
}
