import 'dart:async';
import 'dart:convert';

import 'package:drift/native.dart';
import 'package:fake_async/fake_async.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:plezy/connection/connection.dart';
import 'package:plezy/database/app_database.dart';
import 'package:plezy/exceptions/media_server_exceptions.dart';
import 'package:plezy/media/ids.dart';
import 'package:plezy/media/live_tv_support.dart';
import 'package:plezy/media/media_source_info.dart';
import 'package:plezy/models/plex/plex_config.dart';
import 'package:plezy/services/jellyfin_client.dart';
import 'package:plezy/services/plex_api_cache.dart';
import 'package:plezy/services/plex_client.dart';
import 'package:plezy/services/playback_initialization_types.dart';
import 'package:plezy/models/transcode_quality_preset.dart';
import 'package:plezy/utils/media_server_timeouts.dart';
import '../test_helpers/backend_client_fixtures.dart';
import '../test_helpers/http_fixtures.dart';

/// Pins the [LiveTvPlaybackSession] lifecycle on both backends — the
/// per-backend protocol that used to be hand-rolled (3×) inside the player's
/// live methods: tune → lazy stream URL, time-shift offsets reusing the
/// transcode session, the Tunarr duration-grow guard on heartbeats, and
/// recover-with-degradation.
void main() {
  late AppDatabase db;

  setUp(() async {
    db = AppDatabase.forTesting(NativeDatabase.memory());
    PlexApiCache.initialize(db);
  });

  tearDown(() async {
    await db.close();
  });

  group('Plex live playback session', () {
    Map<String, dynamic> tuneResponse() => {
      'MediaContainer': {
        'MediaSubscription': [
          {
            'MediaGrabOperation': [
              {
                'Metadata': {
                  'ratingKey': 'prog-1',
                  'key': '/livetv/sessions/session-abc',
                  'type': 'clip',
                  'duration': 1800000,
                  'Media': [
                    {
                      'beginsAt': '1700000000',
                      'Part': [
                        {
                          'id': '42',
                          'Stream': [
                            {'id': '90', 'streamType': 1, 'codec': 'h264'},
                            {'id': '91', 'streamType': 2, 'codec': 'ac3', 'languageCode': 'mul'},
                            {
                              'id': '92',
                              'streamType': 3,
                              'codec': 'dvb_subtitle',
                              'language': 'Finnish',
                              'languageCode': 'fin',
                            },
                            {
                              'id': '93',
                              'streamType': 3,
                              'codec': 'eia_608',
                              'language': 'English',
                              'languageCode': 'eng',
                            },
                            {
                              'id': '94',
                              'streamType': 3,
                              'codec': 'srt',
                              'key': '/library/streams/94',
                              'languageCode': 'eng',
                            },
                          ],
                        },
                      ],
                    },
                  ],
                },
              },
            ],
          },
        ],
        'TranscodeSession': [
          {'timeStamp': '1700000100', 'minOffsetAvailable': '0', 'maxOffsetAvailable': '120'},
        ],
      },
    };

    PlexClient makeClient(
      Future<http.Response> Function(http.Request request) handler, {
      List<String>? prioritizedEndpoints,
    }) => testPlexClient(
      config: PlexConfig(
        baseUrl: 'https://plex.example.com',
        token: 'tok',
        clientIdentifier: 'client',
        product: 'Plezy',
        version: '1',
        machineIdentifier: 'machine-1',
      ),
      serverId: ServerId('machine-1'),
      httpClient: MockClient(handler),
      prioritizedEndpoints: prioritizedEndpoints,
    );

    test('startPlayback without a dvrKey returns null (tune requires a DVR)', () async {
      final client = makeClient((request) async => fail('no request expected'));
      addTearDown(client.close);

      expect(await client.liveTv.startPlayback('ch-1'), isNull);
    });

    test('startPlayback tunes and exposes program + capture buffer; URL is built lazily', () async {
      final requests = <String>[];
      final client = makeClient((request) async {
        requests.add(request.url.path);
        if (request.url.path.endsWith('/tune')) {
          return jsonResponse(tuneResponse());
        }
        return jsonResponse(const {});
      });
      addTearDown(client.close);

      final session = await client.liveTv.startPlayback('ch-1', dvrKey: 'dvr-1');

      expect(session, isNotNull);
      expect(session!.program.id, 'prog-1');
      expect(session.program.durationMs, 1800000);
      expect(session.program.beginsAt, 1700000000);
      expect(session.captureBuffer, isNotNull);
      expect(session.canTimeShift, isTrue);
      // Tune only — no transcode decision until the caller asks for a URL
      // (a watch-from-start dialog sits between the two).
      expect(requests, ['/livetv/dvrs/dvr-1/channels/ch-1/tune']);
    });

    test('discarding a tune stops its session without waiting for the idle expiry', () async {
      final tuneSessions = <String?>[];
      final timelines = <Map<String, String>>[];
      final client = makeClient((request) async {
        if (request.url.path.endsWith('/tune')) {
          tuneSessions.add(request.url.queryParameters['X-Plex-Session-Identifier']);
          return jsonResponse(tuneResponse());
        }
        if (request.url.path == '/:/timeline') timelines.add(request.url.queryParameters);
        return jsonResponse(const {});
      });
      addTearDown(client.close);

      final session = await client.liveTv.startPlayback('ch-1', dvrKey: 'dvr-1');
      await session!.discard();

      expect(timelines, hasLength(1));
      expect(timelines.single['state'], 'stopped');
      expect(timelines.single['key'], '/livetv/sessions/session-abc');
      expect(timelines.single['X-Plex-Session-Identifier'], tuneSessions.single);
    });

    test('a tune that answers after its caller gave up is stopped, not replayed', () {
      fakeAsync((async) {
        final tuneSessions = <String?>[];
        final timelines = <Map<String, String>>[];
        final client = makeClient((request) async {
          if (request.url.path.endsWith('/tune')) {
            tuneSessions.add(request.url.queryParameters['X-Plex-Session-Identifier']);
            await Future<void>.delayed(const Duration(seconds: 45));
            return jsonResponse(tuneResponse());
          }
          if (request.url.path == '/:/timeline') timelines.add(request.url.queryParameters);
          return jsonResponse(const {});
        });
        try {
          var resolved = false;
          LiveTvPlaybackSession? session;
          unawaited(
            client.liveTv.startPlayback('ch-1', dvrKey: 'dvr-1').then((value) {
              resolved = true;
              session = value;
            }),
          );
          async.elapse(MediaServerTimeouts.tune);
          expect(resolved, isTrue, reason: 'the caller stops waiting at the tune budget');
          expect(session, isNull);
          expect(timelines, isEmpty);

          async.elapse(const Duration(seconds: 15));
          expect(tuneSessions, hasLength(1), reason: 'a tune that may already be tuning is never replayed');
          expect(timelines, hasLength(1));
          expect(timelines.single['state'], 'stopped');
          expect(timelines.single['key'], '/livetv/sessions/session-abc');
          expect(timelines.single['X-Plex-Session-Identifier'], tuneSessions.single);
        } finally {
          client.close();
          async.flushMicrotasks();
        }
      });
    });

    test('a tune stuck past the transport ceiling is abandoned without a replay', () {
      fakeAsync((async) {
        final transport = _HangingLiveTuneClient();
        final client = testPlexClient(
          config: PlexConfig(
            baseUrl: 'https://plex.example.com',
            token: 'tok',
            clientIdentifier: 'client',
            product: 'Plezy',
            version: '1',
            machineIdentifier: 'machine-1',
          ),
          serverId: ServerId('machine-1'),
          httpClient: transport,
        );
        try {
          unawaited(client.liveTv.startPlayback('ch-1', dvrKey: 'dvr-1'));
          async.elapse(MediaServerTimeouts.tune);
          expect(transport.aborted, isFalse, reason: 'the server may still be tuning');
          async.elapse(MediaServerTimeouts.tuneTransport);
          expect(transport.aborted, isTrue);
          expect(transport.requests, 1);
        } finally {
          client.close();
          async.flushMicrotasks();
        }
      });
    });

    test('a tune whose connection dropped is retried once', () async {
      var tunes = 0;
      final client = makeClient((request) async {
        if (request.url.path.endsWith('/tune')) {
          tunes++;
          if (tunes == 1) throw http.ClientException('Connection reset by peer', request.url);
          return jsonResponse(tuneResponse());
        }
        return jsonResponse(const {});
      });
      addTearDown(client.close);

      expect(await client.liveTv.startPlayback('ch-1', dvrKey: 'dvr-1'), isNotNull);
      expect(tunes, 2);
    });

    test('tune exposes only embedded bitmap subtitle streams as burn targets', () async {
      final client = makeClient((request) async {
        if (request.url.path.endsWith('/tune')) {
          return jsonResponse(tuneResponse());
        }
        return jsonResponse(const {});
      });
      addTearDown(client.close);

      final session = (await client.liveTv.startPlayback('ch-1', dvrKey: 'dvr-1'))!;

      // The DVB bitmap stream is listed (issue #1983); the in-band CEA
      // caption and the external sidecar are deliberately not — captions ride
      // the copied video bitstream (issue #1590) and a sidecar cannot be
      // burned.
      expect(session.subtitleTracks, hasLength(1));
      final track = session.subtitleTracks.single;
      expect(track.id, 92);
      expect(track.codec, 'dvb_subtitle');
      expect(track.languageCode, 'fin');
    });

    test('streamUrlAt with a subtitle track selects it on the tuned part and asks for a burn', () async {
      final requests = <http.Request>[];
      final client = makeClient((request) async {
        requests.add(request);
        if (request.url.path.endsWith('/tune')) {
          return jsonResponse(tuneResponse());
        }
        if (request.method == 'PUT' && request.url.path == '/library/parts/42') {
          return jsonResponse(const {});
        }
        if (request.url.path == '/video/:/transcode/universal/decision') {
          return http.Response('ok', 200);
        }
        return jsonResponse(const {});
      });
      addTearDown(client.close);

      final session = (await client.liveTv.startPlayback('ch-1', dvrKey: 'dvr-1'))!;
      final track = session.subtitleTracks.single;

      final burning = await session.streamUrlAt(subtitleTrack: track);
      final burningUri = Uri.parse(burning!);
      expect(burningUri.queryParameters['subtitles'], 'burn');
      // The burned stream comes from the part's server-side selection, not a
      // `subtitleStreamID` param the transcoder would ignore.
      expect(burningUri.queryParameters.containsKey('subtitleStreamID'), isFalse);

      Iterable<http.Request> selections() =>
          requests.where((request) => request.method == 'PUT' && request.url.path == '/library/parts/42');
      expect(selections(), hasLength(1));
      expect(selections().single.url.queryParameters['subtitleStreamID'], '92');

      final decision = requests.singleWhere((request) => request.url.path == '/video/:/transcode/universal/decision');
      expect(decision.url.queryParameters['subtitles'], 'burn');

      // A time-shift rebuild of the same track keeps the burn without a
      // redundant selection round-trip.
      final shifted = await session.streamUrlAt(offsetSeconds: 30, subtitleTrack: track);
      expect(Uri.parse(shifted!).queryParameters['subtitles'], 'burn');
      expect(selections(), hasLength(1));

      // Dropping the track goes back to `none` (issue #1590's contract).
      final off = await session.streamUrlAt();
      expect(Uri.parse(off!).queryParameters['subtitles'], 'none');
    });

    test('streamUrlAt returns null when the server refuses the burn selection', () async {
      final decisions = <http.Request>[];
      final client = makeClient((request) async {
        if (request.url.path.endsWith('/tune')) {
          return jsonResponse(tuneResponse());
        }
        if (request.method == 'PUT' && request.url.path == '/library/parts/42') {
          return http.Response('{}', 500, headers: {'content-type': 'application/json'});
        }
        if (request.url.path == '/video/:/transcode/universal/decision') {
          decisions.add(request);
          return http.Response('ok', 200);
        }
        return jsonResponse(const {});
      });
      addTearDown(client.close);

      final session = (await client.liveTv.startPlayback('ch-1', dvrKey: 'dvr-1'))!;

      // Burning against an unconfirmed selection would weld whatever the
      // server had stored into the picture — no URL is the safe answer.
      expect(await session.streamUrlAt(subtitleTrack: session.subtitleTracks.single), isNull);
      expect(decisions, isEmpty);

      // The session stays usable without subtitles.
      final plain = await session.streamUrlAt();
      expect(Uri.parse(plain!).queryParameters['subtitles'], 'none');
    });

    test('streamUrlAt builds live-edge and offset HLS URLs against one transcode session', () async {
      final client = makeClient((request) async {
        if (request.url.path.endsWith('/tune')) {
          return jsonResponse(tuneResponse());
        }
        if (request.url.path == '/video/:/transcode/universal/decision') {
          return http.Response('ok', 200);
        }
        return jsonResponse(const {});
      });
      addTearDown(client.close);

      final session = (await client.liveTv.startPlayback('ch-1', dvrKey: 'dvr-1'))!;

      final liveEdge = await session.streamUrlAt();
      final shifted = await session.streamUrlAt(offsetSeconds: 90);

      expect(liveEdge, isNotNull);
      final liveEdgeUri = Uri.parse(liveEdge!);
      expect(liveEdgeUri.path, '/video/:/transcode/universal/start.m3u8');
      expect(liveEdgeUri.queryParameters['path'], '/livetv/sessions/session-abc');
      expect(liveEdgeUri.queryParameters['protocol'], 'hls');
      expect(liveEdgeUri.queryParameters['X-Plex-Incomplete-Segments'], '1');
      expect(liveEdgeUri.queryParameters.containsKey('X-Plex-Chunked'), isFalse);
      // Live TV deliberately keeps the TS target with the broadcast codecs:
      // live sessions copy hevc/mpeg2video channels, unlike the VOD target
      // which moved to fMP4 (issue #1859).
      expect(liveEdgeUri.queryParameters['X-Plex-Client-Profile-Extra'], contains('protocol=hls&container=mpegts'));
      expect(
        liveEdgeUri.queryParameters['X-Plex-Client-Profile-Extra'],
        contains('videoCodec=h264%2Chevc%2Cmpeg2video'),
      );
      expect(liveEdgeUri.queryParameters['subtitles'], 'none');
      expect(liveEdgeUri.queryParameters.containsKey('subtitleStreamID'), isFalse);
      expect(liveEdgeUri.queryParameters.containsKey('advancedSubtitles'), isFalse);
      expect(liveEdgeUri.queryParameters['X-Plex-Token'], 'tok');
      expect(liveEdgeUri.queryParameters.containsKey('offset'), isFalse);

      final shiftedUri = Uri.parse(shifted!);
      expect(shiftedUri.queryParameters['offset'], '90');
      // Same transcode session across rebuilds so the server reuses its
      // capture buffer.
      expect(shiftedUri.queryParameters['session'], liveEdgeUri.queryParameters['session']);
    });

    test('reportTimeline targets the tuned program and grows duration to the position', () async {
      Map<String, String>? timelineQuery;
      final client = makeClient((request) async {
        if (request.url.path.endsWith('/tune')) {
          return jsonResponse(tuneResponse());
        }
        if (request.url.path == '/:/timeline') {
          timelineQuery = request.url.queryParameters;
          // Once the stream plays, the top-level session is the playback
          // transcode and the capture buffer sits under its wrapper.
          return jsonResponse({
            'MediaContainer': {
              'TranscodeSession': [
                {'timeStamp': '1700000230.5', 'minOffsetAvailable': '0.033', 'maxOffsetAvailable': '12'},
              ],
              'CaptureBuffer': [
                {
                  'TranscodeSession': [
                    {'timeStamp': '1700000100', 'minOffsetAvailable': '0', 'maxOffsetAvailable': '300'},
                  ],
                },
              ],
            },
          });
        }
        return jsonResponse(const {});
      });
      addTearDown(client.close);

      final session = (await client.liveTv.startPlayback('ch-1', dvrKey: 'dvr-1'))!;
      // Position past the program duration — Plex 400s when time > duration
      // (Tunarr-style short synthetic programs), so duration must grow.
      final updated = await session.reportTimeline(state: 'playing', positionMs: 2000000, durationMs: 1800000);

      expect(timelineQuery!['ratingKey'], 'prog-1');
      expect(timelineQuery!['key'], '/livetv/sessions/session-abc');
      expect(timelineQuery!['state'], 'playing');
      expect(timelineQuery!['time'], '2000000');
      expect(timelineQuery!['duration'], '2000000');
      expect(updated!.captureBuffer!.seekableDurationSeconds, 300);
      expect(updated.captureBuffer!.startedAt, 1700000100);
      // The playback transcode's origin is the exact clock anchor (#2100);
      // it must not be mistaken for the capture window.
      expect(updated.playbackStream!.startedAt, 1700000230.5);
    });

    test('reportTimeline reads a lone top-level session as the capture buffer', () async {
      final client = makeClient((request) async {
        if (request.url.path.endsWith('/tune')) {
          return jsonResponse(tuneResponse());
        }
        if (request.url.path == '/:/timeline') {
          return jsonResponse({
            'MediaContainer': {
              'TranscodeSession': [
                {'timeStamp': '1700000100', 'minOffsetAvailable': '0', 'maxOffsetAvailable': '300'},
              ],
            },
          });
        }
        return jsonResponse(const {});
      });
      addTearDown(client.close);

      final session = (await client.liveTv.startPlayback('ch-1', dvrKey: 'dvr-1'))!;
      final updated = await session.reportTimeline(state: 'playing', positionMs: 1000, durationMs: 1800000);

      expect(updated!.captureBuffer!.seekableDurationSeconds, 300);
      expect(updated.playbackStream, isNull);
    });

    test('reportTimeline does not fail over because it keeps the active live session alive', () async {
      final requests = <Uri>[];
      final client = makeClient((request) async {
        requests.add(request.url);
        if (request.url.path.endsWith('/tune')) {
          return jsonResponse(tuneResponse());
        }
        if (request.url.path == '/:/timeline') {
          throw http.ClientException('temporary timeline DNS failure', request.url);
        }
        return jsonResponse(const {});
      }, prioritizedEndpoints: const ['https://plex.example.com', 'https://fallback.example.com']);
      addTearDown(client.close);

      final session = (await client.liveTv.startPlayback('ch-1', dvrKey: 'dvr-1'))!;

      await expectLater(
        session.reportTimeline(state: 'playing', positionMs: 10000, durationMs: 1800000),
        throwsA(isA<MediaServerHttpException>()),
      );
      expect(requests.where((uri) => uri.path == '/:/timeline'), hasLength(1));
      expect(client.config.baseUrl, 'https://plex.example.com');
    });

    test('recover re-tunes and the fresh session builds degraded URLs', () async {
      var tunes = 0;
      final client = makeClient((request) async {
        if (request.url.path.endsWith('/tune')) {
          tunes++;
          return jsonResponse(tuneResponse());
        }
        if (request.url.path == '/video/:/transcode/universal/decision') {
          return http.Response('ok', 200);
        }
        return jsonResponse(const {});
      });
      addTearDown(client.close);

      final session = (await client.liveTv.startPlayback('ch-1', dvrKey: 'dvr-1'))!;
      final recovered = await session.recover(directStream: false, directStreamAudio: false);

      expect(tunes, 2);
      final url = await recovered!.streamUrlAt();
      final uri = Uri.parse(url!);
      expect(uri.queryParameters['directStream'], '0');
      expect(uri.queryParameters['directStreamAudio'], '0');
    });

    test('Original quality asks for a remux with no ceiling', () async {
      final client = makeClient((request) async {
        if (request.url.path.endsWith('/tune')) {
          return jsonResponse(tuneResponse());
        }
        if (request.url.path == '/video/:/transcode/universal/decision') {
          return http.Response('ok', 200);
        }
        return jsonResponse(const {});
      });
      addTearDown(client.close);

      final session = (await client.liveTv.startPlayback('ch-1', dvrKey: 'dvr-1'))!;
      final uri = Uri.parse((await session.streamUrlAt())!);

      // A tuned session is only reachable through the transcoder's HLS
      // output, so "no re-encode" on live is a remux, never direct play.
      expect(uri.queryParameters['directPlay'], '0');
      expect(uri.queryParameters['directStream'], '1');
      expect(uri.queryParameters.containsKey('videoResolution'), isFalse);
      expect(uri.queryParameters.containsKey('videoQuality'), isFalse);
      expect(uri.queryParameters['X-Plex-Client-Profile-Extra'], isNot(contains('add-limitation')));
    });

    test('forceTranscode asks for a video re-encode from the first stream', () async {
      final client = makeClient((request) async {
        if (request.url.path.endsWith('/tune')) {
          return jsonResponse(tuneResponse());
        }
        if (request.url.path == '/video/:/transcode/universal/decision') {
          return http.Response('ok', 200);
        }
        return jsonResponse(const {});
      });
      addTearDown(client.close);

      final session = (await client.liveTv.startPlayback('ch-1', dvrKey: 'dvr-1', forceTranscode: true))!;
      final uri = Uri.parse((await session.streamUrlAt())!);

      expect(uri.queryParameters['directPlay'], '0');
      expect(uri.queryParameters['directStream'], '0');
      // Audio still copies; the failure ladder owns the audio re-encode.
      expect(uri.queryParameters['directStreamAudio'], '1');
    });

    test('a capped preset asks for a remux under a bitrate ceiling and survives recovery', () async {
      final decisions = <Uri>[];
      final client = makeClient((request) async {
        if (request.url.path.endsWith('/tune')) {
          return jsonResponse(tuneResponse());
        }
        if (request.url.path == '/video/:/transcode/universal/decision') {
          decisions.add(request.url);
          return http.Response('ok', 200);
        }
        return jsonResponse(const {});
      });
      addTearDown(client.close);

      final session = (await client.liveTv.startPlayback(
        'ch-1',
        dvrKey: 'dvr-1',
        quality: TranscodeQualityPreset.p720_2mbps,
      ))!;
      final uri = Uri.parse((await session.streamUrlAt())!);

      // A preset is a ceiling, not a re-encode request: the remux is still
      // asked for so the server copies a channel that already fits (pinning
      // directStream=0 re-encoded an in-cap 1080p channel at 0.40x). Without
      // a client ceiling a remote session lands on the server's own top
      // transcode tier (#2072): the cap must reach both the decision and the
      // start request, as bitrate limitation plus resolution/quality caps.
      expect(uri.queryParameters['directPlay'], '0');
      expect(uri.queryParameters['directStream'], '1');
      expect(uri.queryParameters['videoResolution'], '1280x720');
      expect(uri.queryParameters['videoQuality'], '60');
      final profile = uri.queryParameters['X-Plex-Client-Profile-Extra']!;
      expect(profile, contains('name=video.bitrate&value=2000'));
      // The ceiling can force an encode, so the codec list doubles as the
      // encode menu; HEVC into TS is the #1859 corruption, so the h264-only
      // TS target replaces the broadcast one.
      expect(profile, contains('container=mpegts&videoCodec=h264&'));
      expect(profile, isNot(contains('hevc')));
      expect(decisions.single.queryParameters['videoResolution'], '1280x720');
      expect(decisions.single.queryParameters['X-Plex-Client-Profile-Extra'], contains('value=2000'));

      // A re-tune keeps the cap; dropping it would reopen the uncapped shape.
      final recovered = await session.recover(directStream: true, directStreamAudio: true);
      final recoveredUri = Uri.parse((await recovered!.streamUrlAt())!);
      expect(recoveredUri.queryParameters['directStream'], '1');
      expect(recoveredUri.queryParameters['X-Plex-Client-Profile-Extra'], contains('value=2000'));
    });
  });

  for (final (connection, liveContainers) in [
    (testJellyfinConnection(), ['mp4', 'ts']),
    (testEmbyConnection(), ['ts']),
  ]) {
    test('${connection.dialect.productName} allows cold live tune and recovery beyond ten seconds', () {
      fakeAsync((async) {
        var negotiations = 0;
        final client = JellyfinClient.forTesting(
          connection: connection,
          httpClient: MockClient((request) async {
            if (!request.url.path.endsWith('/PlaybackInfo')) return http.Response('', 204);
            negotiations++;
            await Future<void>.delayed(const Duration(seconds: 11));
            return jsonResponse({
              'PlaySessionId': 'play-$negotiations',
              'MediaSources': [
                {
                  'Id': 'source-1',
                  'Container': 'ts',
                  'LiveStreamId': 'live-$negotiations',
                  'SupportsDirectPlay': negotiations == 1,
                  'TranscodingUrl': '/Videos/channel-1/live.m3u8',
                },
              ],
            });
          }),
        );
        try {
          String? url;
          Object? failure;
          unawaited(
            client.liveTv
                .startPlayback('channel-1')
                .then((session) async {
                  url = await session!.streamUrlAt();
                  final recovered = await session.recover(directStream: false, directStreamAudio: true);
                  url = await recovered!.streamUrlAt();
                  await recovered.reportTimeline(state: 'stopped', positionMs: 0, durationMs: 0);
                })
                .catchError((Object error) {
                  failure = error;
                }),
          );
          async.elapse(const Duration(seconds: 11));
          expect(failure, isNull);
          expect(Uri.parse(url!).path, '/Videos/channel-1/stream.ts');
          async.elapse(const Duration(seconds: 11));
          expect(failure, isNull);
          expect(Uri.parse(url!).path, '/Videos/channel-1/live.m3u8');
          expect(negotiations, 2, reason: 'one tune and one recovery, without replay');
        } finally {
          client.close();
          async.flushMicrotasks();
        }
      });
    });

    test('${connection.dialect.productName} forceTranscode skips direct play for the transcode URL', () async {
      final client = JellyfinClient.forTesting(
        connection: connection,
        httpClient: MockClient((request) async {
          if (!request.url.path.endsWith('/PlaybackInfo')) return http.Response('', 204);
          return jsonResponse({
            'PlaySessionId': 'play-1',
            'MediaSources': [
              {
                'Id': 'source-1',
                'Container': 'ts',
                'LiveStreamId': 'live-1',
                'SupportsDirectPlay': true,
                'SupportsDirectStream': true,
                'TranscodingUrl': '/Videos/channel-1/live.m3u8',
              },
            ],
          });
        }),
      );
      addTearDown(client.close);

      final session = (await client.liveTv.startPlayback('channel-1', forceTranscode: true))!;
      expect(Uri.parse((await session.streamUrlAt())!).path, '/Videos/channel-1/live.m3u8');
    });

    test(
      '${connection.dialect.productName} stops waiting for a stuck live tune at thirty seconds without hanging up',
      () {
        fakeAsync((async) {
          final transport = _HangingLiveTuneClient();
          final client = JellyfinClient.forTesting(connection: connection, httpClient: transport);
          try {
            Object? failure;
            unawaited(
              client.liveTv
                  .startPlayback('channel-1')
                  .then<void>(
                    (_) => fail('A stuck tuner must not start playback'),
                    onError: (Object error) {
                      failure = error;
                    },
                  ),
            );
            async.elapse(const Duration(seconds: 29));
            expect(failure, isNull);
            async.elapse(const Duration(seconds: 1));
            expect(
              failure,
              isA<MediaServerHttpException>().having((e) => e.type, 'type', MediaServerHttpErrorType.connectionTimeout),
            );
            // The server opens the tuner whether or not we are still connected
            // (#2394); hanging up would drop the only answer that names it.
            expect(transport.aborted, isFalse);
            async.elapse(MediaServerTimeouts.tuneTransport);
            expect(transport.aborted, isTrue, reason: 'a dead connection is still bounded');
            expect(transport.requests, 1, reason: 'a tune is never replayed');
          } finally {
            client.close();
            async.flushMicrotasks();
          }
        });
      },
    );

    for (final (name, answerAfter, expectedCloses) in [
      ('closes the stream of a tune that answers after its caller gave up', const Duration(seconds: 45), ['live-1']),
      ('keeps the stream of a tune that answers in time', const Duration(seconds: 29), <String>[]),
    ]) {
      test('${connection.dialect.productName} $name', () {
        fakeAsync((async) {
          final followUps = <Uri>[];
          final client = JellyfinClient.forTesting(
            connection: connection,
            httpClient: MockClient((request) async {
              if (!request.url.path.endsWith('/PlaybackInfo')) {
                followUps.add(request.url);
                return http.Response('', 204);
              }
              await Future<void>.delayed(answerAfter);
              return jsonResponse({
                'PlaySessionId': 'play-1',
                'MediaSources': [
                  {
                    'Id': 'source-1',
                    'Container': 'ts',
                    'LiveStreamId': 'live-1',
                    'TranscodingUrl': '/Videos/channel-1/live.m3u8?LiveStreamId=live-1',
                  },
                ],
              });
            }),
          );
          try {
            unawaited(client.liveTv.startPlayback('channel-1').then<void>((_) {}, onError: (Object _) {}));
            async.elapse(MediaServerTimeouts.tuneTransport);
            expect(
              followUps.map((uri) => uri.queryParameters['liveStreamId']),
              expectedCloses,
              reason: 'only a stream nobody received is closed, exactly once',
            );
            expect(followUps.every((uri) => uri.path.endsWith('/LiveStreams/Close')), isTrue);
          } finally {
            client.close();
            async.flushMicrotasks();
          }
        });
      });
    }

    for (final (name, isLiveTv, autoOpen) in [
      ('VOD', false, null),
      ('VOD opening a source', false, true),
      ('live metadata without opening a source', true, false),
    ]) {
      test('${connection.dialect.productName} waits out a slow $name answer, then hangs up at the default budget', () {
        fakeAsync((async) {
          final transport = _HangingLiveTuneClient();
          final client = JellyfinClient.forTesting(connection: connection, httpClient: transport);
          try {
            Object? failure;
            unawaited(
              client
                  .getPlaybackInfo('item-1', isLiveTv: isLiveTv, autoOpenLiveStream: autoOpen)
                  .then<void>(
                    (_) => fail('A stuck request must not succeed'),
                    onError: (Object error) {
                      failure = error;
                    },
                  ),
            );
            // Past the connect budget the server is thinking, not unreachable (#2581).
            async.elapse(MediaServerTimeouts.connect + const Duration(seconds: 1));
            expect(failure, isNull);
            expect(transport.aborted, isFalse);
            async.elapse(MediaServerTimeouts.response - const Duration(seconds: 1));
            expect(
              failure,
              isA<MediaServerHttpException>().having((e) => e.type, 'type', MediaServerHttpErrorType.connectionTimeout),
            );
            expect(transport.aborted, isTrue, reason: 'only a live tune keeps its transport past the deadline');
            expect(transport.requests, 1);
          } finally {
            client.close();
            async.flushMicrotasks();
          }
        });
      });
    }

    test('${connection.dialect.productName} scopes HLS containers to live tune and recovery, not VOD', () async {
      final negotiations = <Map<String, dynamic>>[];
      final client = JellyfinClient.forTesting(
        connection: connection,
        httpClient: MockClient((request) async {
          if (!request.url.path.endsWith('/PlaybackInfo')) return http.Response('', 204);
          negotiations.add(jsonDecode(request.body) as Map<String, dynamic>);
          return jsonResponse({
            'PlaySessionId': 'play-${negotiations.length}',
            'MediaSources': [
              {
                'Id': 'source-1',
                'Container': 'ts',
                'LiveStreamId': 'live-${negotiations.length}',
                'SupportsDirectPlay': negotiations.length == 1,
                'TranscodingUrl': '/Videos/channel-1/live.m3u8',
              },
            ],
          });
        }),
      );
      addTearDown(client.close);

      List<dynamic> containers(Map<String, dynamic> body) =>
          ((body['DeviceProfile'] as Map<String, dynamic>)['TranscodingProfiles'] as List)
              .where((profile) => profile['Type'] == 'Video' && profile['Protocol'] == 'hls')
              .map((profile) => profile['Container'])
              .toList();

      // Original must still allow direct play; selecting a live HLS container
      // must not force the source through the transcoder (#2253).
      final direct = (await client.liveTv.startPlayback('channel-1'))!;
      expect(Uri.parse((await direct.streamUrlAt())!).path, '/Videos/channel-1/stream.ts');
      expect(negotiations.single['EnableDirectPlay'], isTrue);
      expect(negotiations.single['MaxStreamingBitrate'], 100_000_000);
      expect(containers(negotiations.single), liveContainers);

      final recovered = (await direct.recover(directStream: false, directStreamAudio: true))!;
      expect(Uri.parse((await recovered.streamUrlAt())!).path, '/Videos/channel-1/live.m3u8');
      expect(containers(negotiations[1]), liveContainers);
      expect(negotiations[1]['EnableDirectPlay'], isFalse);
      expect(negotiations[1]['MaxStreamingBitrate'], 100_000_000);
      expect(negotiations[1]['AllowVideoStreamCopy'], isTrue);
      expect(negotiations[1]['AllowAudioStreamCopy'], isTrue);
      await recovered.reportTimeline(state: 'stopped', positionMs: 0, durationMs: 0);

      // A capped tune reaches HLS immediately rather than through recovery.
      final capped = (await client.liveTv.startPlayback('channel-1', quality: TranscodeQualityPreset.p720_2mbps))!;
      expect(containers(negotiations[2]), liveContainers);
      expect(negotiations[2]['MaxStreamingBitrate'], 2_000_000);
      expect(negotiations[2]['AllowVideoStreamCopy'], isTrue);
      expect(negotiations[2]['AllowAudioStreamCopy'], isTrue);
      await capped.reportTimeline(state: 'stopped', positionMs: 0, durationMs: 0);

      // Returning to VOD on the same client must retain fMP4, even when a
      // source asks the server to open a live stream during negotiation.
      await client.getPlaybackInfo('movie-1', autoOpenLiveStream: true);
      expect(containers(negotiations[3]), ['mp4', 'ts']);
      await pumpEventQueue();
    });
  }

  group('Jellyfin live playback session', () {
    JellyfinConnection conn() => JellyfinConnection(
      id: 'srv-1/user-1',
      baseUrl: 'https://jf.example.com',
      serverName: 'Home',
      serverMachineId: 'srv-1',
      userId: 'user-1',
      userName: 'edde',
      accessToken: 'tok-abc',
      deviceId: 'dev-xyz',
      createdAt: DateTime.fromMillisecondsSinceEpoch(0),
    );

    test('startPlayback negotiates one HLS URL; no time-shift; recover reuses it', () async {
      final client = JellyfinClient.forTesting(
        connection: conn(),
        httpClient: MockClient((request) async {
          if (request.url.path.contains('PlaybackInfo')) {
            return jsonResponse({
              'PlaySessionId': 'play-1',
              'MediaSources': [
                {
                  'Id': 'source-1',
                  'Container': 'ts',
                  'LiveStreamId': 'live-1',
                  'TranscodingUrl': '/Videos/channel-1/live.m3u8?PlaySessionId=play-1',
                },
              ],
            });
          }
          return jsonResponse(const {});
        }),
      );
      addTearDown(client.close);

      final session = await client.liveTv.startPlayback('channel-1');

      expect(session, isNotNull);
      expect(session!.program.id, isNull);
      expect(session.captureBuffer, isNull);
      expect(session.canTimeShift, isFalse);
      expect(session.backgroundPolicy, LiveTvBackgroundPolicy.stopAndExit);

      final url = await session.streamUrlAt();
      expect(url, isNotNull);
      expect(Uri.parse(url!).path, '/Videos/channel-1/live.m3u8');
      expect(Uri.parse(url).queryParameters['PlaySessionId'], 'play-1');

      // Time-shift unsupported — an offset request must not silently play live.
      expect(await session.streamUrlAt(offsetSeconds: 60), isNull);

      // Server-side subtitle selection is intentionally unsupported: the one
      // negotiated URL has no rebuild to deliver a selection through.
      expect(session.subtitleTracks, isEmpty);
      final foreignTrack = MediaSubtitleTrack(id: 1, selected: false, forced: false);
      expect(await session.streamUrlAt(subtitleTrack: foreignTrack), isNull);

      // Recovery re-opens the negotiated HLS URL.
      expect(await session.recover(directStream: false, directStreamAudio: false), same(session));
    });

    for (final (name, source, expectedCalls) in [
      (
        'a transcode stops its encoding before closing the stream',
        {
          'Id': 'source-1',
          'Container': 'ts',
          'LiveStreamId': 'live-1',
          'TranscodingUrl': '/Videos/channel-1/live.m3u8?PlaySessionId=play-1',
        },
        [
          'DELETE /Videos/ActiveEncodings deviceId=dev-xyz playSessionId=play-1',
          'POST /LiveStreams/Close liveStreamId=live-1',
        ],
      ),
      (
        'a direct play only closes the stream',
        {'Id': 'source-1', 'Container': 'ts', 'LiveStreamId': 'live-1', 'SupportsDirectPlay': true},
        ['POST /LiveStreams/Close liveStreamId=live-1'],
      ),
    ]) {
      // A stop report only closes a stream no other session plays (10.11+),
      // and a transcode left to its idle timer closes the stream itself: the
      // order is what keeps the release to exactly one (#2394).
      test('discarding $name, with no stop report', () async {
        final calls = <String>[];
        final client = JellyfinClient.forTesting(
          connection: conn(),
          httpClient: MockClient((request) async {
            if (request.url.path.endsWith('/PlaybackInfo')) {
              return jsonResponse({
                'PlaySessionId': 'play-1',
                'MediaSources': [source],
              });
            }
            final query = request.url.queryParameters;
            calls.add(
              [
                request.method,
                request.url.path,
                for (final key in const ['deviceId', 'playSessionId', 'liveStreamId'])
                  if (query[key] case final value?) '$key=$value',
              ].join(' '),
            );
            return http.Response('', 204);
          }),
        );
        addTearDown(client.close);

        final session = await client.liveTv.startPlayback('channel-1');
        await session!.discard();

        expect(calls, expectedCalls);
      });
    }

    test('startPlayback propagates status and cancellation failures', () async {
      final handlers = <(String, Future<http.Response> Function(http.Request))>[
        ('401', (_) async => http.Response('{}', 401, headers: {'content-type': 'application/json'})),
        ('500', (_) async => http.Response('{}', 500, headers: {'content-type': 'application/json'})),
        ('cancelled', (request) async => throw http.RequestAbortedException(request.url)),
      ];

      for (final (name, handler) in handlers) {
        final client = JellyfinClient.forTesting(connection: conn(), httpClient: MockClient(handler));
        addTearDown(client.close);
        await expectLater(
          client.liveTv.startPlayback('channel-1'),
          throwsA(isA<MediaServerHttpException>()),
          reason: name,
        );
      }
    });

    test('malformed successful playback data throws distinctly', () async {
      final missingSources = JellyfinClient.forTesting(
        connection: conn(),
        httpClient: MockClient((_) async => jsonResponse({'PlaySessionId': 'play-1'})),
      );
      addTearDown(missingSources.close);
      await expectLater(
        missingSources.liveTv.startPlayback('channel-1'),
        throwsA(
          isA<MediaServerHttpException>()
              .having((error) => error.statusCode, 'statusCode', 200)
              .having((error) => error.responseData, 'responseData', isNull),
        ),
      );

      final malformedSource = JellyfinClient.forTesting(
        connection: conn(),
        httpClient: MockClient(
          (_) async => jsonResponse({
            'MediaSources': ['invalid'],
          }),
        ),
      );
      addTearDown(malformedSource.close);
      await expectLater(
        malformedSource.liveTv.startPlayback('channel-1'),
        throwsA(
          isA<PlaybackException>().having((error) => error.reason, 'reason', PlaybackFailureReason.invalidPlaybackData),
        ),
      );
    });

    test('only a valid empty source list returns no live stream', () async {
      final client = JellyfinClient.forTesting(
        connection: conn(),
        httpClient: MockClient((_) async => jsonResponse({'MediaSources': []})),
      );
      addTearDown(client.close);

      expect(await client.liveTv.startPlayback('channel-1'), isNull);
    });

    test('Original quality direct-plays when the server grants it', () async {
      final negotiations = <http.Request>[];
      final reports = <http.Request>[];
      final client = JellyfinClient.forTesting(
        connection: conn(),
        httpClient: MockClient((request) async {
          if (request.url.path.contains('PlaybackInfo')) {
            negotiations.add(request);
            return jsonResponse({
              'PlaySessionId': 'play-1',
              'MediaSources': [
                {'Id': 'source-1', 'Container': 'ts', 'LiveStreamId': 'live-1', 'SupportsDirectPlay': true},
              ],
            });
          }
          if (request.url.path.contains('Sessions/Playing')) reports.add(request);
          return jsonResponse(const {});
        }),
      );
      addTearDown(client.close);

      final session = await client.liveTv.startPlayback('channel-1');

      final request = negotiations.single;
      final body = jsonDecode(request.body) as Map<String, dynamic>;
      final deviceProfile = body['DeviceProfile'] as Map<String, dynamic>;
      expect(body['EnableDirectPlay'], isTrue);
      expect(body['EnableDirectStream'], isTrue);
      // Original uses Plezy's normal high negotiation ceiling. 100 Mbps is
      // above MediaBrowser's 40 Mbps unknown-live estimate and prevents an
      // omitted DeviceProfile value from falling back to 8 Mbps server-side.
      expect(request.url.queryParameters['MaxStreamingBitrate'], '100000000');
      expect(body['MaxStreamingBitrate'], 100_000_000);
      expect(deviceProfile['MaxStreamingBitrate'], 100_000_000);

      // The server-proxied direct URL jellyfin-web uses (not the raw tuner
      // Path, which needs reachability probing).
      final url = Uri.parse((await session!.streamUrlAt())!);
      expect(url.path, '/Videos/channel-1/stream.ts');
      expect(url.queryParameters['Static'], 'true');
      expect(url.queryParameters['MediaSourceId'], 'source-1');
      expect(url.queryParameters['LiveStreamId'], 'live-1');
      expect(url.queryParameters['ApiKey'], 'tok-abc');

      // Heartbeats must report DirectPlay so the server accounts the session
      // correctly and can reclaim the live stream on stop.
      await session.reportTimeline(state: 'playing', positionMs: 1000, durationMs: 0);
      final report = jsonDecode(reports.single.body) as Map<String, dynamic>;
      expect(report['PlayMethod'], 'DirectPlay');
      expect(report['LiveStreamId'], 'live-1');
    });

    test('a capped preset transcodes a source the server keeps above the ceiling', () async {
      final negotiations = <http.Request>[];
      final client = JellyfinClient.forTesting(
        connection: conn(),
        httpClient: MockClient((request) async {
          if (request.url.path.contains('PlaybackInfo')) {
            negotiations.add(request);
            return jsonResponse({
              'PlaySessionId': 'play-1',
              'MediaSources': [
                {
                  'Id': 'source-1',
                  'Container': 'ts',
                  'LiveStreamId': 'live-1',
                  'TranscodingUrl': '/Videos/channel-1/live.m3u8?PlaySessionId=play-1',
                },
              ],
            });
          }
          return jsonResponse(const {});
        }),
      );
      addTearDown(client.close);

      final session = await client.liveTv.startPlayback('channel-1', quality: TranscodeQualityPreset.p720_2mbps);

      // Direct play is asked for on every preset: the ceiling is what the
      // server compares the source against, and this source did not clear it,
      // so the negotiation still comes back as a transcode (#2306).
      final body = jsonDecode(negotiations.single.body) as Map<String, dynamic>;
      expect(body['EnableDirectPlay'], isTrue);
      expect(body['EnableDirectStream'], isTrue);
      expect(body['MaxStreamingBitrate'], 2_000_000);
      expect(Uri.parse((await session!.streamUrlAt())!).path, endsWith('.m3u8'));
    });

    test('a capped preset direct-plays a source the server clears', () async {
      final negotiations = <http.Request>[];
      final reports = <http.Request>[];
      final client = JellyfinClient.forTesting(
        connection: conn(),
        httpClient: MockClient((request) async {
          if (request.url.path.contains('PlaybackInfo')) {
            negotiations.add(request);
            return jsonResponse({
              'PlaySessionId': 'play-1',
              'MediaSources': [
                {'Id': 'source-1', 'Container': 'ts', 'LiveStreamId': 'live-1', 'SupportsDirectPlay': true},
              ],
            });
          }
          if (request.url.path.contains('Sessions/Playing')) reports.add(request);
          return jsonResponse(const {});
        }),
      );
      addTearDown(client.close);

      final session = await client.liveTv.startPlayback('channel-1', quality: TranscodeQualityPreset.p720_2mbps);

      final body = jsonDecode(negotiations.single.body) as Map<String, dynamic>;
      expect(body['MaxStreamingBitrate'], 2_000_000);
      expect(body['EnableDirectPlay'], isTrue);
      expect(Uri.parse((await session!.streamUrlAt())!).path, '/Videos/channel-1/stream.ts');

      await session.reportTimeline(state: 'playing', positionMs: 1000, durationMs: 0);
      final report = jsonDecode(reports.single.body) as Map<String, dynamic>;
      expect(report['PlayMethod'], 'DirectPlay');
    });

    // What Emby answers for an HDHomeRun channel, tvheadend's emulation
    // included (#2411): direct stream only, with a `DirectStreamUrl` and no
    // `TranscodingUrl` — the shape Emby 4.10 returns for that decision.
    Map<String, dynamic> embyDirectStreamSource(String liveStreamId) => {
      'Id': 'native_1',
      'Container': 'ts',
      'LiveStreamId': liveStreamId,
      'IsInfiniteStream': true,
      'SupportsDirectPlay': false,
      'SupportsDirectStream': true,
      'SupportsTranscoding': true,
      'DirectStreamUrl': '/videos/channel-1/original.ts?MediaSourceId=native_1&LiveStreamId=$liveStreamId',
    };

    test('Emby direct-streams a live source it will not direct-play', () async {
      final reports = <http.Request>[];
      final closes = <http.Request>[];
      final client = JellyfinClient.forTesting(
        connection: testEmbyConnection(),
        httpClient: MockClient((request) async {
          if (request.url.path.contains('PlaybackInfo')) {
            return jsonResponse({
              'PlaySessionId': 'play-1',
              'MediaSources': [embyDirectStreamSource('live-1')],
            });
          }
          if (request.url.path.contains('LiveStreams/Close')) closes.add(request);
          if (request.url.path.contains('Sessions/Playing')) reports.add(request);
          return jsonResponse(const {});
        }),
      );
      addTearDown(client.close);

      final session = await client.liveTv.startPlayback('channel-1');

      final url = Uri.parse((await session!.streamUrlAt())!);
      expect(url.path, '/Videos/channel-1/stream.ts');
      expect(url.queryParameters['Static'], 'true');
      expect(url.queryParameters['MediaSourceId'], 'native_1');
      expect(url.queryParameters['LiveStreamId'], 'live-1');

      await session.reportTimeline(state: 'playing', positionMs: 1000, durationMs: 0);
      final report = jsonDecode(reports.single.body) as Map<String, dynamic>;
      expect(report['PlayMethod'], 'DirectStream');
      expect(report['LiveStreamId'], 'live-1');
      await pumpEventQueue();
      expect(closes, isEmpty, reason: 'the stream being played must stay open');
    });

    test('an HLS TranscodingUrl outranks a direct-stream grant', () async {
      final client = JellyfinClient.forTesting(
        connection: conn(),
        httpClient: MockClient((request) async {
          if (request.url.path.contains('PlaybackInfo')) {
            // Jellyfin's answer to its own direct-stream (remux) decision:
            // the flag is set, but the stream to play is the HLS remux.
            return jsonResponse({
              'PlaySessionId': 'play-1',
              'MediaSources': [
                {
                  'Id': 'source-1',
                  'Container': 'ts',
                  'LiveStreamId': 'live-1',
                  'SupportsDirectPlay': false,
                  'SupportsDirectStream': true,
                  'TranscodingUrl': '/Videos/channel-1/live.m3u8?PlaySessionId=play-1',
                },
              ],
            });
          }
          return jsonResponse(const {});
        }),
      );
      addTearDown(client.close);

      final session = await client.liveTv.startPlayback('channel-1');
      expect(Uri.parse((await session!.streamUrlAt())!).path, '/Videos/channel-1/live.m3u8');
    });

    test('a negotiation that yields no HLS URL closes the live stream it opened', () async {
      final closes = <http.Request>[];
      final client = JellyfinClient.forTesting(
        connection: conn(),
        httpClient: MockClient((request) async {
          if (request.url.path.contains('PlaybackInfo')) {
            // What a ts-only tuner answers a client with no ts profile: a
            // plain /stream URL instead of an HLS playlist (#2198).
            return jsonResponse({
              'PlaySessionId': 'play-1',
              'MediaSources': [
                {'Id': 'source-1', 'LiveStreamId': 'live-1', 'TranscodingUrl': '/Videos/channel-1/stream'},
              ],
            });
          }
          if (request.url.path.contains('LiveStreams/Close')) {
            closes.add(request);
            return http.Response('', 204);
          }
          return jsonResponse(const {});
        }),
      );
      addTearDown(client.close);

      expect(await client.liveTv.startPlayback('channel-1'), isNull);

      // The close is fire-and-forget; drain it. Without it the tuner slot
      // leaks — no playback session exists to ever stop-report the stream.
      await pumpEventQueue();
      expect(closes.single.method, 'POST');
      expect(closes.single.url.queryParameters['liveStreamId'], 'live-1');
    });

    for (final (name, connection, directSource) in [
      (
        'a direct-play',
        conn(),
        <String, dynamic>{'Id': 'source-1', 'Container': 'ts', 'LiveStreamId': 'live-1', 'SupportsDirectPlay': true},
      ),
      ('an Emby direct-stream', testEmbyConnection(), embyDirectStreamSource('live-1')),
    ]) {
      test('recover degrades $name session to a forced transcode and releases its stream', () async {
        final negotiations = <http.Request>[];
        final closes = <http.Request>[];
        final client = JellyfinClient.forTesting(
          connection: connection,
          httpClient: MockClient((request) async {
            if (request.url.path.contains('PlaybackInfo')) {
              negotiations.add(request);
              if (negotiations.length == 1) {
                return jsonResponse({
                  'PlaySessionId': 'play-1',
                  'MediaSources': [directSource],
                });
              }
              return jsonResponse({
                'PlaySessionId': 'play-2',
                'MediaSources': [
                  {
                    'Id': 'source-1',
                    'Container': 'ts',
                    'LiveStreamId': 'live-2',
                    'TranscodingUrl': '/Videos/channel-1/live.m3u8?PlaySessionId=play-2',
                  },
                ],
              });
            }
            if (request.url.path.contains('LiveStreams/Close')) {
              closes.add(request);
              return http.Response('', 204);
            }
            return jsonResponse(const {});
          }),
        );
        addTearDown(client.close);

        final session = await client.liveTv.startPlayback('channel-1');
        final recovered = await session!.recover(directStream: false, directStreamAudio: true);

        expect(recovered, isNotNull);
        expect(recovered, isNot(same(session)));
        expect(Uri.parse((await recovered!.streamUrlAt())!).path, endsWith('.m3u8'));

        // The re-negotiation must not ask for direct play again…
        final retryBody = jsonDecode(negotiations[1].body) as Map<String, dynamic>;
        expect(retryBody['EnableDirectPlay'], isFalse);
        expect(retryBody['EnableDirectStream'], isFalse);
        expect(retryBody['MaxStreamingBitrate'], 100_000_000);

        // …and the replaced direct session's live stream is released: the
        // player adopts the replacement without ever stop-reporting the old one.
        await pumpEventQueue();
        expect(closes.single.url.queryParameters['liveStreamId'], 'live-1');

        // A transcode session keeps the documented re-open-the-URL behavior.
        expect(await recovered.recover(directStream: false, directStreamAudio: false), same(recovered));
      });
    }
  });
}

/// Holds response headers until the transport receives the request's abort.
class _HangingLiveTuneClient extends http.BaseClient {
  var requests = 0;
  var aborted = false;

  @override
  Future<http.StreamedResponse> send(http.BaseRequest request) {
    requests++;
    final response = Completer<http.StreamedResponse>();
    unawaited(
      (request as http.Abortable).abortTrigger!.then((_) {
        aborted = true;
        response.completeError(http.RequestAbortedException(request.url));
      }),
    );
    return response.future;
  }
}
