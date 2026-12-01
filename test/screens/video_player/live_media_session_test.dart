import 'dart:async';

import 'package:drift/native.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:os_media_controls/os_media_controls.dart';
import 'package:plezy/database/app_database.dart';
import 'package:plezy/media/ids.dart';
import 'package:plezy/media/live_tv_support.dart';
import 'package:plezy/media/media_backend.dart';
import 'package:plezy/media/media_kind.dart';
import 'package:plezy/media/media_source_info.dart';
import 'package:plezy/media/media_server_client.dart';
import 'package:plezy/media/server_capabilities.dart';
import 'package:plezy/models/livetv_capture_buffer.dart';
import 'package:plezy/models/livetv_channel.dart';
import 'package:plezy/models/transcode_quality_preset.dart';
import 'package:plezy/mpv/mpv.dart';
import 'package:plezy/providers/multi_server_provider.dart';
import 'package:plezy/providers/offline_mode_provider.dart';
import 'package:plezy/providers/playback_state_provider.dart';
import 'package:plezy/screens/video_player/live_tv_session_args.dart';
import 'package:plezy/screens/video_player/media_controls_screen_controller.dart';
import 'package:plezy/screens/video_player/wakelock_controller.dart';
import 'package:plezy/screens/video_player_screen.dart';
import 'package:plezy/services/media_controls_manager.dart';
import 'package:plezy/services/multi_server_manager.dart';
import 'package:plezy/services/offline_watch_sync_service.dart';
import 'package:plezy/services/settings_service.dart';
import 'package:provider/provider.dart';

import '../../test_helpers/media_items.dart';
import '../../test_helpers/mock_player_channels.dart';
import '../../test_helpers/multi_server_fixtures.dart';
import '../../test_helpers/player_streams.dart';
import '../../test_helpers/prefs.dart';

/// Regression coverage for #2388: a live channel publishes nothing to the OS
/// media session, so Assistant, the Android TV Now Playing card and AVRCP
/// remotes had no transport to drive. Live TV used to bail out of
/// `_initializeServices` before the media-controls layer existed, which left
/// `MediaControlsManager` unconstructed for the whole screen lifetime.
void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  const mediaControlChannel = MethodChannel('com.edde746.os_media_controls/methods');
  const mediaControlEvents = MethodChannel('com.edde746.os_media_controls/events');
  final calls = <MethodCall>[];

  setUp(() async {
    resetSharedPreferencesForTest();
    SettingsService.resetForTesting();
    await SettingsService.getInstance();
    calls.clear();
    final messenger = TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
    messenger.setMockMethodCallHandler(mediaControlChannel, (call) async {
      calls.add(call);
      return null;
    });
    messenger.setMockMethodCallHandler(mediaControlEvents, (call) async => null);
  });

  tearDown(() {
    final messenger = TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
    messenger.setMockMethodCallHandler(mediaControlChannel, null);
    messenger.setMockMethodCallHandler(mediaControlEvents, null);
  });

  testWidgets('a live channel registers a media session titled after the channel', (tester) async {
    final channel = LiveTvChannel(key: 'ch-1', title: 'Channel 5', serverId: 'srv-1');
    final player = _LiveMediaSessionPlayer();
    tester.view.physicalSize = const Size(1200, 800);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    final shell = _LiveShell();

    await withMockPlayerChannels(
      methodChannelName: 'com.plezy/mpv_player',
      eventChannelName: 'com.plezy/mpv_player/events',
      // The shell has no live server to tune. Refusing the core keeps the
      // screen's own initialization settling on a short failure instead of a
      // provider error, so the service layer can be driven directly below.
      methodHandler: (call) async => call.method == 'initialize' ? false : null,
      testBody: () async {
        final key = GlobalKey<VideoPlayerScreenState>();
        await tester.pumpWidget(shell.screen(key: key, channel: channel));
        // The shell has no live server, so the screen's own initialization
        // attempt fails and settles before the service layer is driven
        // directly through its testing seam.
        await tester.pump();
        await tester.pump(const Duration(milliseconds: 100));

        key.currentState!.player = player;
        await key.currentState!.debugInitializeServicesForTesting();
        await tester.pump();

        expect(calls.where((call) => call.method == 'setMetadata').map((call) => (call.arguments as Map)['title']), [
          channel.displayName,
        ], reason: 'the session must carry the tuned channel');

        // A channel with no capture buffer can only play, pause and stop: the
        // OS is told so rather than shown dead ±skip/seek/speed controls.
        expect(calls.where((call) => call.method == 'enableControls').map((call) => call.arguments).toList(), [
          ['play', 'pause', 'stop'],
        ]);
        expect(calls.where((call) => call.method == 'disableControls').map((call) => call.arguments).toList(), [
          ['previous', 'next', 'seek', 'skipForward', 'skipBackward', 'changeSpeed'],
        ]);

        // This player never emits a position tick, so only initialization
        // itself can publish a state — the case a stream paused before the
        // listener attaches would otherwise leave at the default.
        expect(
          calls.where((call) => call.method == 'setPlaybackState').map((call) => (call.arguments as Map)['state']),
          ['paused'],
        );

        // Retire the heartbeat's deferred first report and the periodic timer.
        await tester.pump(const Duration(seconds: 3));
        await tester.pumpWidget(const SizedBox.shrink());
      },
    );
  });

  testWidgets('OS next/previous on live zap channels and never restart the stream', (tester) async {
    final channels = [
      LiveTvChannel(key: 'ch-1', title: 'Channel 5', serverId: 'srv-1'),
      LiveTvChannel(key: 'ch-2', title: 'Channel 6', serverId: 'srv-1'),
    ];
    final liveTv = _RecordingLiveTvSupport();
    final player = _LiveMediaSessionPlayer();
    final shell = _LiveShell(client: _LiveMediaServerClient(liveTv));

    await withMockPlayerChannels(
      methodChannelName: 'com.plezy/mpv_player',
      eventChannelName: 'com.plezy/mpv_player/events',
      methodHandler: (call) async => call.method == 'initialize' ? false : null,
      testBody: () async {
        final key = GlobalKey<VideoPlayerScreenState>();
        await tester.pumpWidget(shell.screen(key: key, channel: channels.first, channels: channels));
        await tester.pump();
        await tester.pump(const Duration(milliseconds: 100));
        key.currentState!.player = player;
        final router = key.currentState!.debugMediaControlRouterForTesting();

        // The first channel has nothing before it. Off live, "previous" with
        // no earlier item restarts the current one; a live stream has no
        // start to return to, so the command must fall out — not seek to
        // zero against the live edge.
        router.route(const PreviousTrackEvent());
        await tester.pump();
        expect(player.seekTargets, isEmpty, reason: 'a live stream must never take the VOD restart');
        expect(liveTv.startedChannels, isEmpty);

        // "Next" is the same channel zap the on-screen button performs.
        router.route(const NextTrackEvent());
        await tester.pump();
        expect(liveTv.startedChannels, ['ch-2']);
        expect(player.seekTargets, isEmpty);

        await tester.pumpWidget(const SizedBox.shrink());
      },
    );
  });

  testWidgets('a zap during the live start is refused instead of tuning beside it', (tester) async {
    final channels = [
      LiveTvChannel(key: 'ch-1', title: 'Channel 5', serverId: 'srv-1'),
      LiveTvChannel(key: 'ch-2', title: 'Channel 6', serverId: 'srv-1'),
    ];
    final launchTune = Completer<LiveTvPlaybackSession?>();
    final liveTv = _RecordingLiveTvSupport(firstStart: launchTune.future);
    final player = _LiveMediaSessionPlayer();
    final shell = _LiveShell(client: _LiveMediaServerClient(liveTv));

    await withMockPlayerChannels(
      methodChannelName: 'com.plezy/mpv_player',
      eventChannelName: 'com.plezy/mpv_player/events',
      methodHandler: (call) async => call.method == 'initialize' ? false : null,
      testBody: () async {
        final key = GlobalKey<VideoPlayerScreenState>();
        await tester.pumpWidget(shell.screen(key: key, channel: channels.first, channels: channels));
        await tester.pump();
        await tester.pump(const Duration(milliseconds: 100));
        final state = key.currentState!..player = player;
        final router = state.debugMediaControlRouterForTesting();

        unawaited(state.debugStartPlaybackForTesting());
        await tester.pump();
        expect(liveTv.startedChannels, ['ch-1']);

        // The OS media session (and the companion remote) reach the zap
        // before the start has built any on-screen control. Tuning here would
        // leave two sessions racing to be adopted, one of them never stopped.
        router.route(const NextTrackEvent());
        await tester.pump();
        expect(liveTv.startedChannels, ['ch-1']);

        launchTune.complete(null);
        await tester.pump();
        await tester.pumpWidget(const SizedBox.shrink());
      },
    );
  });

  testWidgets('a replacement stream failing before the live start commits is recovered once it does', (tester) async {
    final channel = LiveTvChannel(key: 'ch-1', title: 'Channel 5', serverId: 'srv-1');
    final session = _RecoveringLiveSession();
    final liveTv = _RecordingLiveTvSupport(firstStart: Future.value(session));
    final player = _FailingOpenLivePlayer();
    addTearDown(player.errors.close);
    final shell = _LiveShell(client: _LiveMediaServerClient(liveTv));

    await withMockPlayerChannels(
      methodChannelName: 'com.plezy/mpv_player',
      eventChannelName: 'com.plezy/mpv_player/events',
      methodHandler: (call) async => call.method == 'initialize' ? false : null,
      testBody: () async {
        final key = GlobalKey<VideoPlayerScreenState>();
        await tester.pumpWidget(shell.screen(key: key, channel: channel));
        await tester.pump();
        await tester.pump(const Duration(milliseconds: 100));
        final state = key.currentState!..player = player;
        await state.debugWirePlayerStreamsForTesting();

        // The stream the start opened fails while the start still holds the
        // transition lock. The gate turns the recovery away then; it must run
        // once the start has committed rather than be lost.
        await state.debugStartPlaybackForTesting();

        expect(player.opened, 1);
        expect(session.recoveries, 1, reason: 'the failed replacement stream must take the fallback ladder');

        await tester.pumpWidget(const SizedBox.shrink());
        await tester.pump(const Duration(seconds: 3));
      },
    );
  });

  group('live display matching (#2568)', () {
    // 1080i25 broadcast through a decoder that deinterlaces by itself
    // presents a frame per field: ten stepped frames advance 200 ms while the
    // container still declares 25 fps.
    const fieldRate = (containerFps: '25.000', tenFrames: Duration(milliseconds: 200));
    const film = (containerFps: '23.976', tenFrames: Duration(milliseconds: 417));
    final channels = [
      LiveTvChannel(key: 'ch-1', title: 'Channel 4', serverId: 'srv-1'),
      LiveTvChannel(key: 'ch-2', title: 'Film4', serverId: 'srv-1'),
    ];

    // The negotiation awaits subscription cancels that complete on the root
    // zone, so the flows run on real async rather than the test's fake clock.
    Future<void> onLiveScreen(
      WidgetTester tester,
      _CadenceLivePlayer player,
      Future<void> Function(VideoPlayerScreenState state) body,
    ) async {
      await SettingsService.instance.write(SettingsService.matchContentFrameRate, true);
      addTearDown(player.close);
      final shell = _LiveShell(client: _LiveMediaServerClient(_ChannelLiveTvSupport()));
      await withMockPlayerChannels(
        methodChannelName: 'com.plezy/mpv_player',
        eventChannelName: 'com.plezy/mpv_player/events',
        methodHandler: (call) async => call.method == 'initialize' ? false : null,
        testBody: () async {
          final key = GlobalKey<VideoPlayerScreenState>();
          await tester.pumpWidget(shell.screen(key: key, channel: channels.first, channels: channels));
          await tester.pump();
          await tester.pump(const Duration(milliseconds: 100));
          await body(key.currentState!..player = player);
          await tester.pumpWidget(const SizedBox.shrink());
        },
      );
    }

    testWidgets('a channel opens paused and resumes where it stopped once the display matched', (tester) async {
      final player = _CadenceLivePlayer({'ch-1': fieldRate});
      await onLiveScreen(tester, player, (state) async {
        await tester.runAsync(state.debugStartPlaybackForTesting);

        // Matched from the container rate this was a 25 Hz mode that drops
        // every other field and lets video fall behind audio. The decoder
        // refresh seeks back into the cache: dropping it resumed wherever the
        // read-ahead had reached, a minute into a Watch from Start.
        expect(player.events, ['open paused', 'frame-step', 'display 50.0', 'seek 1185', 'play']);
      });
    });

    testWidgets('a zap negotiates the display again for the new channel', (tester) async {
      final player = _CadenceLivePlayer({'ch-1': fieldRate, 'ch-2': film});
      await onLiveScreen(tester, player, (state) async {
        await tester.runAsync(state.debugStartPlaybackForTesting);
        player.events.clear();

        await tester.runAsync(() => state.debugSwitchLiveChannelForTesting(1));

        // The first channel's 50 Hz must not carry over to a film channel.
        expect(player.events, ['open paused', 'frame-step', 'display 23.976', 'seek 1185', 'play']);
      });
    });

    for (final (:description, :cached, :switches, :refresh) in [
      (
        description: 'with no switch, the stepped frames are replayed from the cache',
        cached: true,
        switches: false,
        refresh: ['seek 1185'],
      ),
      (
        description: 'a switch with the window no longer cached still restarts the decoder',
        cached: false,
        switches: true,
        refresh: ['drop-buffers'],
      ),
      (
        description: 'with no switch and the window no longer cached, nothing jumps playback ahead',
        cached: false,
        switches: false,
        refresh: <String>[],
      ),
    ]) {
      testWidgets(description, (tester) async {
        final player = _CadenceLivePlayer({'ch-1': fieldRate}, cached: cached, switches: switches);
        await onLiveScreen(tester, player, (state) async {
          await tester.runAsync(state.debugStartPlaybackForTesting);
          expect(player.events, ['open paused', 'frame-step', 'display 50.0', ...refresh, 'play']);
        });
      });
    }
  });

  test('live skip follows the capture buffer and never rewinds on resume', () async {
    final previousPlatformOverride = debugDefaultTargetPlatformOverride;
    debugDefaultTargetPlatformOverride = TargetPlatform.android;
    addTearDown(() => debugDefaultTargetPlatformOverride = previousPlatformOverride);

    final player = _LiveMediaSessionPlayer();
    final seeks = <Duration>[];
    final manager = MediaControlsManager();
    addTearDown(manager.dispose);
    var hasSeekWindow = false;
    final controller = _liveController(
      manager: manager,
      player: player,
      hasSeekWindow: () => hasSeekWindow,
      seek: (position) async => seeks.add(position),
    );

    await controller.syncAvailability();
    expect(
      calls.firstWhere((call) => call.method == 'disableControls').arguments,
      containsAll(<String>['skipForward', 'skipBackward']),
      reason: 'a live stream with no time-shift window cannot serve a skip',
    );

    calls.clear();
    hasSeekWindow = true;
    await controller.syncAvailability();
    expect(
      calls.firstWhere((call) => call.method == 'enableControls').arguments,
      containsAll(<String>['skipForward', 'skipBackward']),
      reason: 'the capture buffer is what makes ±skip meaningful',
    );

    // Rewind-on-resume is an absolute VOD seek; on live it would drag the
    // playhead off the live edge.
    await controller.seekBackForRewind(player);
    expect(seeks, isEmpty);
  });

  test('live next/previous are advertised per channel-list adjacency', () async {
    final previousPlatformOverride = debugDefaultTargetPlatformOverride;
    debugDefaultTargetPlatformOverride = TargetPlatform.android;
    addTearDown(() => debugDefaultTargetPlatformOverride = previousPlatformOverride);

    final manager = MediaControlsManager();
    addTearDown(manager.dispose);
    var hasNext = false;
    var hasPrevious = false;
    final controller = _liveController(
      manager: manager,
      player: _LiveMediaSessionPlayer(),
      hasNextChannel: () => hasNext,
      hasPreviousChannel: () => hasPrevious,
    );

    // A lone channel (or a list the tune could not place the channel in)
    // advertises neither direction.
    await controller.syncAvailability();
    expect(
      calls.firstWhere((call) => call.method == 'disableControls').arguments,
      containsAll(<String>['previous', 'next']),
    );

    // Top of the list: only "next" has a channel to zap to. One bit for both
    // directions would light a dead "previous" here.
    calls.clear();
    hasNext = true;
    await controller.syncAvailability();
    expect(calls.firstWhere((call) => call.method == 'enableControls').arguments, ['next']);
    expect(calls.where((call) => call.method == 'disableControls'), isEmpty);

    // Bottom of the list: the directions swap.
    calls.clear();
    hasNext = false;
    hasPrevious = true;
    await controller.syncAvailability();
    expect(calls.firstWhere((call) => call.method == 'enableControls').arguments, ['previous']);
    expect(calls.firstWhere((call) => call.method == 'disableControls').arguments, ['next']);
  });
}

MediaControlsScreenController _liveController({
  required MediaControlsManager manager,
  required Player player,
  bool Function()? hasSeekWindow,
  bool Function()? hasNextChannel,
  bool Function()? hasPreviousChannel,
  Future<void> Function(Duration position)? seek,
}) {
  return MediaControlsScreenController(
    manager: () => manager,
    player: () => player,
    isMounted: () => true,
    isLive: true,
    hasLiveSeekWindow: hasSeekWindow ?? () => false,
    hasNextLiveChannel: hasNextChannel ?? () => false,
    hasPreviousLiveChannel: hasPreviousChannel ?? () => false,
    isPlaybackHeld: () => false,
    shouldSkipForPip: () => false,
    isPlayerInitialized: () => true,
    metadata: () => testMediaItem(kind: MediaKind.clip, title: 'Channel 5'),
    client: () => null,
    isPlaylistActive: () => false,
    canControlPlayback: () => true,
    canNavigateMediaItems: () => true,
    rewindOnResumeSeconds: () => 10,
    seek: seek ?? (_) async {},
    play: (_) async {},
    wasPlayingBeforeInactive: () => false,
    clearWasPlayingBeforeInactive: () {},
    wakelock: WakelockController(),
    recordLifecycle: (_, {action}) {},
  );
}

/// The provider shell a live screen needs. With a [client], its server is
/// registered online and published as the live TV server so an in-player
/// channel zap resolves it the way the launch path did.
class _LiveShell {
  _LiveShell({MediaServerClient? client}) {
    if (client != null) {
      serverManager.debugRegisterClientForTesting(client);
      multiServer.debugSetLiveTvServersForTesting([LiveTvServerInfo(serverId: client.serverId.value, dvrKey: 'dvr-1')]);
    }
    addTearDown(() async {
      multiServer.dispose();
      offlineWatch.dispose();
      serverManager.dispose();
      await db.close();
    });
  }

  final AppDatabase db = AppDatabase.forTesting(NativeDatabase.memory());
  final MultiServerManager serverManager = MultiServerManager();
  late final MultiServerProvider multiServer = testMultiServerProvider(serverManager);
  late final OfflineWatchSyncService offlineWatch = OfflineWatchSyncService(database: db, serverManager: serverManager);

  Widget screen({
    required GlobalKey<VideoPlayerScreenState> key,
    required LiveTvChannel channel,
    List<LiveTvChannel>? channels,
  }) {
    return MultiProvider(
      providers: [
        ChangeNotifierProvider(create: (_) => PlaybackStateProvider()),
        ChangeNotifierProvider<MultiServerProvider>.value(value: multiServer),
        ChangeNotifierProvider<OfflineWatchSyncService>.value(value: offlineWatch),
        // The screen's own initialization reads this while resolving the
        // quality preset; without it the shell fails on a provider error whose
        // message is a paragraph of framework prose.
        ChangeNotifierProvider<OfflineModeProvider>(create: (_) => OfflineModeProvider(serverManager)),
      ],
      child: MaterialApp(
        home: VideoPlayerScreen(
          key: key,
          metadata: testMediaItem(id: channel.key, kind: MediaKind.clip, title: channel.displayName),
          live: LiveTvSessionArgs(
            channel: channel,
            channels: channels,
            currentChannelIndex: channels == null ? 0 : channels.indexOf(channel),
          ),
        ),
      ),
    );
  }
}

class _LiveMediaSessionPlayer implements Player {
  _LiveMediaSessionPlayer()
    : _state = const PlayerState(position: Duration.zero, duration: Duration.zero, seekable: false);

  final PlayerState _state;
  final List<Duration> seekTargets = [];

  @override
  PlayerState get state => _state;

  @override
  PlayerStreams get streams => emptyPlayerStreams();

  @override
  Duration get timelineOffset => Duration.zero;

  @override
  bool get needsDecoderRefreshAfterDisplaySwitch => false;

  @override
  Future<void> seek(Duration position) async => seekTargets.add(position);

  @override
  Future<bool> requestAudioFocus() async => true;

  @override
  Future<void> setProperty(String name, String value) async {}

  @override
  Future<void> dispose({bool preserveDisplayMode = false}) async {}

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

/// A live player whose open reports a stream failure while the open is still
/// in flight — the native error racing the transition that opened the stream.
class _FailingOpenLivePlayer extends _LiveMediaSessionPlayer {
  final StreamController<PlayerError> errors = StreamController<PlayerError>.broadcast(sync: true);
  int opened = 0;

  @override
  PlayerStreams get streams => emptyPlayerStreams(error: errors.stream);

  @override
  Future<void> open(
    Media media, {
    bool play = true,
    bool isLive = false,
    List<SubtitleTrack>? externalSubtitles,
    Duration? timelineDuration,
    Duration timelineOffset = Duration.zero,
  }) async {
    opened++;
    if (opened == 1) errors.add(const PlayerError('stream failed'));
  }
}

class _RecoveringLiveSession implements LiveTvPlaybackSession {
  int recoveries = 0;

  @override
  LiveTvBackgroundPolicy get backgroundPolicy => LiveTvBackgroundPolicy.retainSession;

  @override
  CaptureBuffer? get captureBuffer => null;

  @override
  bool get canTimeShift => false;

  @override
  LiveProgramInfo get program => LiveProgramInfo.none;

  @override
  List<MediaSubtitleTrack> get subtitleTracks => const [];

  @override
  Future<LiveTimelineUpdate?> reportTimeline({
    required String state,
    required int positionMs,
    required int durationMs,
  }) => Future.value(null);

  @override
  Future<void> discard() async {}

  @override
  Future<LiveTvPlaybackSession?> recover({required bool directStream, required bool directStreamAudio}) {
    recoveries++;
    // Held open: the assertion is that recovery started, not how it ends.
    return Completer<LiveTvPlaybackSession?>().future;
  }

  @override
  Future<String?> streamUrlAt({int? offsetSeconds, MediaSubtitleTrack? subtitleTrack}) =>
      Future.value('http://example.invalid/live.ts');
}

class _LiveMediaServerClient implements MediaServerClient {
  _LiveMediaServerClient(this.liveTv);

  @override
  final LiveTvSupport liveTv;

  @override
  ServerId get serverId => ServerId('srv-1');

  @override
  String? get serverName => 'Server 1';

  @override
  MediaBackend get backend => MediaBackend.jellyfin;

  @override
  ServerCapabilities get capabilities => const ServerCapabilities(liveTv: true);

  @override
  void close() {}

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

/// Records which channel a zap tunes. Declining the tune (Jellyfin's
/// session-less negotiation returns null) keeps the test on the routing
/// decision instead of standing up a replacement stream. [firstStart] holds
/// the first tune open for as long as a test needs it pending.
class _RecordingLiveTvSupport implements LiveTvSupport {
  _RecordingLiveTvSupport({this.firstStart});

  final Future<LiveTvPlaybackSession?>? firstStart;
  final List<String> startedChannels = [];

  @override
  Future<LiveTvPlaybackSession?> startPlayback(
    String channelKey, {
    String? dvrKey,
    TranscodeQualityPreset quality = TranscodeQualityPreset.original,
    bool forceTranscode = false,
  }) async {
    startedChannels.add(channelKey);
    final pending = firstStart;
    if (pending != null && startedChannels.length == 1) return pending;
    return null;
  }

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

/// An Android mpv core playing live channels whose presented cadence only a
/// frame step reveals: [cadences] maps a channel key to the rate its
/// container declares and the media time ten stepped frames advance. Each
/// stream's first frame sits at [_firstFramePosition], as a live HLS stream's
/// does; the demuxer cache holds the minute after it unless [cached] is
/// false, and the display switches only while [switches]. Records the open
/// mode, the display-matching commands and the resume, in order.
class _CadenceLivePlayer extends _LiveMediaSessionPlayer {
  _CadenceLivePlayer(this.cadences, {this.cached = true, this.switches = true});

  static const _firstFramePosition = Duration(milliseconds: 1185);

  final Map<String, ({String containerFps, Duration tenFrames})> cadences;
  final bool cached;
  final bool switches;
  final List<String> events = [];
  final StreamController<void> _fileStarted = StreamController<void>.broadcast();
  final StreamController<void> _playbackRestart = StreamController<void>.broadcast();
  final StreamController<bool> _playing = StreamController<bool>.broadcast();
  // Load signals this player never raises. They stay open: the open outcome
  // reads a closed stream as a player that went away.
  final StreamController<void> _silent = StreamController<void>.broadcast();
  ({String containerFps, Duration tenFrames})? _cadence;
  Duration _timePos = _firstFramePosition;

  @override
  PlayerState get state => PlayerState(
    position: _timePos,
    bufferRanges: [if (cached) const BufferRange(start: _firstFramePosition, end: Duration(seconds: 61))],
  );

  @override
  late final PlayerStreams streams = emptyPlayerStreams(
    fileStarted: _fileStarted.stream,
    playbackRestart: _playbackRestart.stream,
    playing: _playing.stream,
    primaryMediaReady: _silent.stream,
    fileLoaded: _silent.stream,
    fileLoadFailed: _silent.stream,
  );

  @override
  bool get needsDecoderRefreshAfterDisplaySwitch => true;

  @override
  bool get disposed => false;

  @override
  Future<void> open(
    Media media, {
    bool play = true,
    bool isLive = false,
    List<SubtitleTrack>? externalSubtitles,
    Duration? timelineDuration,
    Duration timelineOffset = Duration.zero,
  }) async {
    events.add(play ? 'open playing' : 'open paused');
    _cadence = cadences[Uri.parse(media.uri).pathSegments.last.split('.').first];
    _timePos = _firstFramePosition;
    _fileStarted.add(null);
    _playbackRestart.add(null);
  }

  @override
  Future<String?> getProperty(String name) async => switch (name) {
    'video-dec-params/w' || 'width' => '1920',
    'height' => '1080',
    'container-fps' => _cadence?.containerFps,
    'deinterlace-active' => 'no',
    'time-pos' => '${_timePos.inMicroseconds / Duration.microsecondsPerSecond}',
    'pause' => 'yes',
    'mute' => 'no',
    _ => null,
  };

  @override
  Future<void> command(List<String> args) async {
    switch (args.first) {
      case 'frame-step':
        events.add('frame-step');
        _timePos += _cadence!.tenFrames;
        _playing
          ..add(true)
          ..add(false);
      case 'drop-buffers':
        events.add('drop-buffers');
        _playbackRestart.add(null);
    }
  }

  @override
  Future<bool> setVideoFrameRate(
    double fps,
    int durationMs, {
    int extraDelayMs = 0,
    int videoWidth = 0,
    int videoHeight = 0,
    bool matchResolution = false,
  }) async {
    events.add('display $fps');
    return switches;
  }

  @override
  Future<void> seek(Duration position) async {
    events.add('seek ${position.inMilliseconds}');
    _timePos = position;
    _playbackRestart.add(null);
  }

  @override
  Future<void> play() async => events.add('play');

  @override
  Future<void> pause() async => events.add('pause');

  Future<void> close() async {
    await _fileStarted.close();
    await _playbackRestart.close();
    await _playing.close();
    await _silent.close();
  }
}

/// Tunes every channel; each session streams `<channel key>.ts`.
class _ChannelLiveTvSupport implements LiveTvSupport {
  @override
  Future<LiveTvPlaybackSession?> startPlayback(
    String channelKey, {
    String? dvrKey,
    TranscodeQualityPreset quality = TranscodeQualityPreset.original,
    bool forceTranscode = false,
  }) async => _ChannelLiveSession(channelKey);

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _ChannelLiveSession extends _RecoveringLiveSession {
  _ChannelLiveSession(this.channelKey);

  final String channelKey;

  @override
  Future<String?> streamUrlAt({int? offsetSeconds, MediaSubtitleTrack? subtitleTrack}) =>
      Future.value('http://example.invalid/$channelKey.ts');
}
