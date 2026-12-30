import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:plezy/services/jellyfin_client.dart';

import '../test_helpers/backend_client_fixtures.dart';
import '../test_helpers/http_fixtures.dart';

void main() {
  test('guide window lower bound is minEndDate so currently-airing programmes are kept', () async {
    // Jellyfin translates MinStartDate to `StartDate >= …`, which drops a
    // programme that began before the window even though it is still running
    // over "now". MinEndDate (`EndDate >= …`) is the overlap filter.
    final captured = <Uri>[];
    final client = testJellyfinClient(
      handler: (request) async {
        captured.add(request.url);
        return jsonResponse({'Items': const <Object?>[]});
      },
    );
    addTearDown(client.close);

    final from = DateTime.utc(2026, 8, 20, 19);
    final to = DateTime.utc(2026, 8, 21, 1);
    await client.fetchLiveTvPrograms(
      channelIds: const ['ch-1', 'ch-2'],
      beginsAt: from.millisecondsSinceEpoch ~/ 1000,
      endsAt: to.millisecondsSinceEpoch ~/ 1000,
    );

    final request = captured.single;
    expect(request.path, '/LiveTv/Programs');
    expect(request.queryParameters['channelIds'], 'ch-1,ch-2');
    expect(request.queryParameters['minEndDate'], from.toIso8601String());
    expect(request.queryParameters['maxStartDate'], to.toIso8601String());
    expect(request.queryParameters.containsKey('minStartDate'), isFalse);
  });

  test('LiveTvSupport.fetchSchedule forwards the window through the same overlap bounds', () async {
    final captured = <Uri>[];
    final client = testJellyfinClient(
      handler: (request) async {
        captured.add(request.url);
        return jsonResponse({'Items': const <Object?>[]});
      },
    );
    addTearDown(client.close);

    final from = DateTime.utc(2026, 8, 20, 19);
    final to = DateTime.utc(2026, 8, 21, 1);
    await client.liveTv.fetchSchedule(from: from, to: to);

    final request = captured.single;
    expect(request.path, '/LiveTv/Programs');
    expect(request.queryParameters['minEndDate'], from.toIso8601String());
    expect(request.queryParameters['maxStartDate'], to.toIso8601String());
    expect(request.queryParameters.containsKey('minStartDate'), isFalse);
  });

  test('programs carry recording state: guid seed, timer key, and series key', () async {
    final client = testJellyfinClient(
      handler: (_) async => jsonResponse({
        'Items': [
          // Scheduled through a series rule: both keys stamped.
          {'Id': 'p-1', 'Name': 'Ep 1', 'TimerId': 't-1', 'SeriesTimerId': 's-1'},
          // One-off recording: timer key only.
          {'Id': 'p-2', 'Name': 'Ep 2', 'TimerId': 't-2'},
          // Series rule exists but skips this airing (cancelled child):
          // must NOT read as scheduled or the guide shows a false red dot.
          {'Id': 'p-3', 'Name': 'Ep 3', 'SeriesTimerId': 's-1'},
          // Untouched airing.
          {'Id': 'p-4', 'Name': 'Ep 4'},
        ],
      }),
    );
    addTearDown(client.close);

    final programs = await client.fetchLiveTvPrograms();

    // The program id doubles as the recording seed for Timers/Defaults.
    expect(programs.map((p) => p.guid), ['p-1', 'p-2', 'p-3', 'p-4']);

    final scheduledViaSeries = programs[0];
    expect(scheduledViaSeries.subscriptionId, 'timer:t-1');
    expect(scheduledViaSeries.grandparentSubscriptionId, 'series:s-1');
    // Manage targets the series rule when one covers the airing.
    expect(scheduledViaSeries.recordingRuleKey, 'series:s-1');

    final oneOff = programs[1];
    expect(oneOff.subscriptionId, 'timer:t-2');
    expect(oneOff.grandparentSubscriptionId, isNull);
    expect(oneOff.recordingRuleKey, 'timer:t-2');

    final skipped = programs[2];
    expect(skipped.subscriptionId, isNull);
    expect(skipped.grandparentSubscriptionId, isNull);
    expect(skipped.recordingRuleKey, isNull);

    expect(programs[3].recordingRuleKey, isNull);
  });

  test('programs render HTML line breaks in Overview as newlines', () async {
    final client = testJellyfinClient(
      handler: (_) async => jsonResponse({
        'Items': [
          {'Id': 'p-html', 'Name': 'HTML program', 'Overview': 'First<br>second<br/>third<br />fourth'},
        ],
      }),
    );
    addTearDown(client.close);

    final programs = await client.fetchLiveTvPrograms();

    expect(programs.single.summary, 'First\nsecond\nthird\nfourth');
  });

  // #2656: both dialects build program dtos from the requested field list
  // alone, so an unrequested Overview never arrives and the details sheet
  // has no description.
  for (final (name, makeClient)
      in <(String, JellyfinClient Function({Future<http.Response> Function(http.Request)? handler}))>[
        ('Jellyfin', testJellyfinClient),
        ('Emby', testEmbyClient),
      ]) {
    test('$name guide programs carry the server description as summary', () async {
      final client = makeClient(
        handler: (request) async {
          final fields = request.url.queryParameters.entries
              .where((e) => e.key.toLowerCase() == 'fields')
              .expand((e) => e.value.split(','))
              .map((f) => f.trim().toLowerCase());
          return jsonResponse({
            'Items': [
              {
                'Id': 'p-1',
                'Name': 'News at Six',
                if (fields.contains('overview')) 'Overview': 'Headlines and weather.',
              },
            ],
          });
        },
      );
      addTearDown(client.close);

      final programs = await client.liveTv.fetchSchedule(
        from: DateTime.utc(2026, 8, 20, 19),
        to: DateTime.utc(2026, 8, 21, 1),
      );

      expect(programs.single.summary, 'Headlines and weather.');
    });
  }
}
