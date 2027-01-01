import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_symbols_icons/symbols.dart';
import 'package:plezy/media/media_source_info.dart';
import 'package:plezy/mpv/mpv.dart';
import 'package:plezy/services/pip_service.dart';
import 'package:plezy/services/settings_service.dart';
import 'package:plezy/utils/platform_detector.dart';
import 'package:plezy/services/video_volume_controller.dart';
import 'package:plezy/widgets/video_controls/widgets/pip_controls.dart';
import 'package:plezy/widgets/video_controls/widgets/skip_marker_button.dart';
import 'package:plezy/widgets/video_controls/widgets/volume_control.dart';

import '../test_helpers/player_streams.dart';
import '../test_helpers/prefs.dart';
import '../test_helpers/theme.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  const channel = MethodChannel('com.plezy/pip');
  final player = _Player();
  late VideoVolumeController volume;
  late SettingsService settings;
  late List<String> calls;
  late List<bool> skips;
  late int toggles;

  setUp(() async {
    PipService().isViewHovered.value = false;
    resetSharedPreferencesForTest();
    settings = await SettingsService.getInstance();
    await settings.write(SettingsService.maxVolume, 200);
    volume = VideoVolumeController(player: player, settings: settings, initialVolume: 100);
    calls = [];
    skips = [];
    toggles = 0;
    final messenger = TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
    messenger.setMockMethodCallHandler(channel, (call) async {
      calls.add(call.method);
      return null;
    });
    addTearDown(() {
      volume.dispose();
      messenger.setMockMethodCallHandler(channel, null);
    });
  });

  Future<void> notify(String method, Object? value) async {
    await TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.handlePlatformMessage(
      channel.name,
      channel.codec.encodeMethodCall(MethodCall(method, value)),
      (_) {},
    );
  }

  double opacity(WidgetTester tester) {
    final fade = find.ancestor(of: find.byType(VolumeControl), matching: find.byType(FadeTransition));
    return tester.widget<FadeTransition>(fade.first).opacity.value;
  }

  Future<TestGesture> showControls(
    WidgetTester tester, {
    bool canControl = true,
    double width = 480,
    Widget? Function(bool)? skipMarkerBuilder,
  }) async {
    await tester.pumpWidget(
      MaterialApp(
        theme: ThemeData(extensions: const [testMonoTokens]),
        home: Center(
          child: SizedBox(
            width: width,
            height: 270,
            child: PipControls(
              skipMarkerBuilder: skipMarkerBuilder,
              player: player,
              volumeController: volume,
              seekSeconds: 10,
              onPlayPause: canControl ? () => toggles++ : null,
              onSkip: canControl ? skips.add : null,
            ),
          ),
        ),
      ),
    );
    expect(opacity(tester), 0);
    final mouse = await tester.createGesture(kind: PointerDeviceKind.mouse);
    await mouse.addPointer(location: Offset.zero);
    await mouse.moveTo(tester.getCenter(find.byType(PipControls)));
    PipService().isViewHovered.value = true;
    await tester.pumpAndSettle();
    return mouse;
  }

  test('a native view opens and closes the same PiP session as platform controls', () async {
    final pip = PipService();
    await notify('onPipViewChanged', 7);
    expect(pip.viewId, 7);
    expect(pip.isPipActive.value, isTrue);
    await notify('onPipViewChanged', null);
    expect(pip.viewId, isNull);
    expect(pip.isPipActive.value, isFalse);
    await notify('onPipChanged', true);
    expect(pip.viewId, isNull);
    expect(pip.isPipActive.value, isTrue);
    await notify('onPipChanged', false);
    expect(pip.isPipActive.value, isFalse);
  }, skip: !PlatformDetector.hasPipChannel);

  testWidgets('Wayland leave and enter fade the controls without Flutter mouse movement', (tester) async {
    await showControls(tester);
    expect(opacity(tester), 1);
    for (final hovered in [false, true]) {
      await notify('onPipHoverChanged', hovered);
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 90));
      expect(opacity(tester), inExclusiveRange(0, 1));
      await tester.pumpAndSettle();
      expect(opacity(tester), hovered ? 1 : 0);
    }
  }, skip: !PlatformDetector.hasPipChannel);

  testWidgets('movement resets the idle delay and wakes the faded controls', (tester) async {
    final mouse = await showControls(tester);
    await tester.pump(const Duration(seconds: 1));
    await mouse.moveBy(const Offset(1, 0));
    await tester.pump(const Duration(milliseconds: 1500));
    await tester.pumpAndSettle();
    expect(opacity(tester), 1);
    await tester.pump(const Duration(milliseconds: 600));
    await tester.pumpAndSettle();
    expect(opacity(tester), 0);
    await mouse.moveBy(const Offset(1, 0));
    await tester.pumpAndSettle();
    expect(opacity(tester), 1);
  });

  for (final type in ['intro', 'credits']) {
    testWidgets('a $type prompt is usable in a narrow idle PiP window', (tester) async {
      var activated = false;
      await showControls(
        tester,
        width: 180,
        skipMarkerBuilder: (_) => SkipMarkerButton(
          marker: MediaMarker(id: 1, type: type, startTimeOffset: 10000, endTimeOffset: 45000),
          playerDuration: const Duration(minutes: 20),
          hasNextEpisode: false,
          isAutoSkipActive: false,
          shouldShowAutoSkip: false,
          autoSkipDelay: 5,
          autoSkipProgress: 0,
          focusNode: null,
          onActivate: () => activated = true,
          onFocusDown: null,
        ),
      );
      await tester.pump(const Duration(seconds: 2));
      await tester.pumpAndSettle();
      expect(opacity(tester), 0);
      await tester.tap(find.text(type == 'intro' ? 'Skip Intro' : 'Skip Credits'));
      expect(activated, isTrue);
      expect(calls, isEmpty);
    });
  }

  testWidgets('PiP buttons use player callbacks and only the background begins a drag', (tester) async {
    await showControls(tester);
    await tester.tap(find.byIcon(Symbols.replay_10_rounded));
    await tester.tap(find.byIcon(Symbols.pause_rounded));
    await tester.tap(find.byIcon(Symbols.forward_10_rounded));
    expect(skips, [false, true]);
    expect(toggles, 1);
    expect(calls, isEmpty);
    await tester.tap(find.byType(PipControls));
    await tester.tap(find.byIcon(Symbols.picture_in_picture_alt_rounded));
    expect(calls, ['beginDrag', 'exit']);
  });

  testWidgets('the shared slider and mute button stay usable with transport disabled', (tester) async {
    await showControls(tester, canControl: false, width: 180);
    expect(find.byIcon(Symbols.replay_10_rounded), findsNothing);
    await tester.tap(find.byIcon(Symbols.pause_rounded));
    expect(toggles, 0);
    final track = tester.getRect(find.byType(Slider));
    await tester.tapAt(Offset(track.left + track.width * 0.75, track.center.dy));
    await tester.pumpAndSettle();
    expect(volume.value, closeTo(150, 1));
    expect(settings.read(SettingsService.volume), volume.value);
    await tester.tap(find.byIcon(Symbols.volume_up_rounded));
    await tester.pump();
    expect(volume.value, 0);
    volume.toggleMute();
    await tester.pump();
    expect(tester.widget<Slider>(find.byType(Slider)).value, closeTo(150, 1));
    expect(calls, isEmpty);
  });

  testWidgets('a volume drag can finish outside the window without moving it', (tester) async {
    final mouse = await showControls(tester);
    final track = tester.getRect(find.byType(Slider));
    await mouse.down(track.center);
    await tester.pump(const Duration(seconds: 3));
    await tester.pumpAndSettle();
    expect(opacity(tester), 1);
    await mouse.moveTo(Offset(799, track.center.dy));
    PipService().isViewHovered.value = false;
    await tester.pumpAndSettle();
    expect(opacity(tester), 1);
    expect(volume.value, 200);
    await mouse.up();
    await tester.pumpAndSettle();
    expect(settings.read(SettingsService.volume), 200);
    expect(opacity(tester), 0);
    expect(calls, isEmpty);
  });
}

class _Player implements Player {
  @override
  PlayerState get state => PlayerState(playing: true);

  @override
  PlayerStreams get streams => emptyPlayerStreams();

  @override
  Future<void> setVolume(double volume) async {}

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}
