import 'dart:async';
import 'dart:ui' as ui;

import 'package:flutter/services.dart';
import 'package:flutter/widgets.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:plezy/services/app_exit_service.dart';
import 'package:plezy/utils/platform_detector.dart';

// A generous fake-time budget for quit to make progress without a reply.
const _quitBudget = Duration(minutes: 1);

// The standard test binding rejects required exits before they reach the binary
// messenger. Restore only that platform leg; lifecycle observer dispatch stays
// on the real WidgetsBinding implementation.
class _AppExitTestBinding extends AutomatedTestWidgetsFlutterBinding with AppExitBinding {
  @override
  Future<ui.AppExitResponse> exitApplication(ui.AppExitType exitType, [int exitCode = 0]) async {
    final result = await SystemChannels.platform.invokeMethod<Map<String, Object?>>(
      'System.exitApplication',
      <String, Object?>{'type': exitType.name, 'exitCode': exitCode},
    );
    return result == null || result['response'] == 'cancel' ? ui.AppExitResponse.cancel : ui.AppExitResponse.exit;
  }
}

void main() {
  final binding = _AppExitTestBinding();
  const androidExit = MethodChannel('com.plezy/app_exit');
  const desktopWindow = MethodChannel('window_manager');

  setUp(() {
    PlatformDetector.debugSetIsDesktopOSOverride(true);
    binding.defaultBinaryMessenger.setMockMethodCallHandler(desktopWindow, (_) async => null);
  });

  tearDown(() {
    binding.defaultBinaryMessenger.setMockMethodCallHandler(SystemChannels.platform, null);
    binding.defaultBinaryMessenger.setMockMethodCallHandler(androidExit, null);
    binding.defaultBinaryMessenger.setMockMethodCallHandler(desktopWindow, null);
    AppExitService.debugIsAndroidOverride = null;
    PlatformDetector.debugSetIsDesktopOSOverride(null);
  });

  testWidgets('desktop quit hides the window before leaving the room and shuts down afterward', (tester) async {
    final hideWindow = Completer<void>();
    final departed = Completer<void>();
    final events = <String>[];
    binding.defaultBinaryMessenger.setMockMethodCallHandler(desktopWindow, (call) async {
      if (call.method != 'hide') return null;
      events.add('hiding');
      await hideWindow.future;
      events.add('hidden');
      return null;
    });
    addTearDown(
      AppExitService.registerRoomDeparture((_) async {
        events.add('leaving');
        await departed.future;
        events.add('left');
      }),
    );
    addTearDown(AppExitService.registerDesktopShutdown(() async => events.add('shutdown')));
    binding.defaultBinaryMessenger.setMockMethodCallHandler(SystemChannels.platform, (call) async {
      if (call.method != 'System.exitApplication') return null;
      events.add('native exit');
      return {'response': 'exit'};
    });

    final exit = AppExitService.requestGracefulExit();
    await tester.pump();
    expect(events, ['hiding']);

    hideWindow.complete();
    await tester.pump();
    expect(events, ['hiding', 'hidden', 'leaving']);

    departed.complete();
    expect(await exit, isTrue);
    expect(events, ['hiding', 'hidden', 'leaving', 'left', 'shutdown', 'native exit']);
  });

  testWidgets('a native desktop quit proceeds when the room socket stalls', (tester) async {
    final stalledDeparture = Completer<void>();
    var shutdown = false;
    addTearDown(AppExitService.registerRoomDeparture((_) => stalledDeparture.future));
    addTearDown(AppExitService.registerDesktopShutdown(() async => shutdown = true));

    final reply = Completer<ByteData?>();
    final codec = SystemChannels.platform.codec;
    unawaited(
      binding.defaultBinaryMessenger.handlePlatformMessage(
        SystemChannels.platform.name,
        codec.encodeMethodCall(const MethodCall('System.requestAppExit')),
        reply.complete,
      ),
    );
    await tester.pump();
    expect(shutdown, isFalse);
    expect(reply.isCompleted, isFalse);

    await tester.pump(_quitBudget);
    expect(shutdown, isTrue);
    expect(codec.decodeEnvelope((await reply.future)!), {'response': 'exit'});
    stalledDeparture.complete();
  });

  testWidgets('Android finishes its task after leaving the room without desktop shutdown', (tester) async {
    PlatformDetector.debugSetIsDesktopOSOverride(false);
    AppExitService.debugIsAndroidOverride = true;
    final departed = Completer<void>();
    final events = <String>[];
    addTearDown(
      AppExitService.registerRoomDeparture((_) async {
        events.add('leaving');
        await departed.future;
        events.add('left');
      }),
    );
    addTearDown(AppExitService.registerDesktopShutdown(() async => events.add('desktop shutdown')));
    binding.defaultBinaryMessenger.setMockMethodCallHandler(androidExit, (call) async {
      expect(call.method, 'requestExit');
      events.add('finish Android task');
      return true;
    });

    final exit = AppExitService.requestExit();
    await tester.pump();
    expect(events, ['leaving']);

    departed.complete();
    expect(await exit, isTrue);
    expect(events, ['leaving', 'left', 'finish Android task']);
  }, variant: TargetPlatformVariant({TargetPlatform.iOS}));

  testWidgets('iOS Back leaves the app and room intact even when Flutter emulates Android', (tester) async {
    PlatformDetector.debugSetIsDesktopOSOverride(false);
    AppExitService.debugIsAndroidOverride = false;
    final events = <String>[];
    addTearDown(AppExitService.registerRoomDeparture((_) async => events.add('room departure')));
    addTearDown(AppExitService.registerDesktopShutdown(() async => events.add('desktop shutdown')));
    binding.defaultBinaryMessenger.setMockMethodCallHandler(SystemChannels.platform, (call) async {
      if (call.method == 'SystemNavigator.pop') events.add('navigate back');
      return null;
    });
    binding.defaultBinaryMessenger.setMockMethodCallHandler(androidExit, (call) async {
      events.add('finish Android task');
      return true;
    });

    final back = AppExitService.requestExit();
    await tester.pump();
    await back;
    expect(events, ['navigate back']);
  }, variant: TargetPlatformVariant({TargetPlatform.android}));

  testWidgets('native termination waits for the exit listener to finish teardown', (tester) async {
    final teardown = Completer<void>();
    final events = <String>[];
    final listener = AppLifecycleListener(
      onExitRequested: () async {
        events.add('teardown started');
        await teardown.future;
        events.add('stopped reported');
        return ui.AppExitResponse.exit;
      },
    );
    addTearDown(listener.dispose);
    binding.defaultBinaryMessenger.setMockMethodCallHandler(SystemChannels.platform, (call) async {
      if (call.method != 'System.exitApplication') return null;
      // Model Windows: a cancelable request immediately returns cancel, not
      // the result of the app's asynchronously dispatched exit observers.
      if ((call.arguments as Map)['type'] == 'cancelable') return {'response': 'cancel'};
      events.add('native termination');
      return {'response': 'exit'};
    });

    final close = AppExitService.requestGracefulExit();
    await tester.pump();
    expect(events, ['teardown started']);
    await tester.pump(_quitBudget);
    expect(events, ['teardown started']);

    teardown.complete();
    await tester.pump();
    expect(await close, isTrue);
    expect(events, ['teardown started', 'stopped reported', 'native termination']);
  });

  testWidgets('a canceled close keeps the room and app intact and a later close can proceed', (tester) async {
    var cancel = true;
    var departures = 0;
    var shutdowns = 0;
    var terminations = 0;
    var destroyed = false;
    var hidden = false;
    addTearDown(AppExitService.registerRoomDeparture((_) async => departures++));
    addTearDown(AppExitService.registerDesktopShutdown(() async => shutdowns++));
    final listener = AppLifecycleListener(
      onExitRequested: () async => cancel ? ui.AppExitResponse.cancel : ui.AppExitResponse.exit,
    );
    addTearDown(listener.dispose);
    binding.defaultBinaryMessenger.setMockMethodCallHandler(SystemChannels.platform, (call) async {
      if (call.method != 'System.exitApplication') return null;
      terminations++;
      return {'response': 'exit'};
    });
    binding.defaultBinaryMessenger.setMockMethodCallHandler(desktopWindow, (call) async {
      if (call.method == 'destroy') destroyed = true;
      if (call.method == 'hide') hidden = true;
      return null;
    });

    final canceledClose = AppExitService.requestGracefulExit();
    await tester.pump();
    expect(await canceledClose, isFalse);
    expect((departures, shutdowns, terminations), (0, 0, 0));
    expect(destroyed, isFalse);
    expect(hidden, isFalse);

    cancel = false;
    final acceptedClose = AppExitService.requestGracefulExit();
    await tester.pump();
    expect(await acceptedClose, isTrue);
    expect((departures, shutdowns, terminations), (1, 1, 1));
  });

  testWidgets('concurrent closes share teardown and wait for native termination', (tester) async {
    final teardown = Completer<void>();
    final nativeExit = Completer<Map<String, String>>();
    var teardownCalls = 0;
    var terminations = 0;
    var completedCloses = 0;
    final listener = AppLifecycleListener(
      onExitRequested: () async {
        teardownCalls++;
        await teardown.future;
        return ui.AppExitResponse.exit;
      },
    );
    addTearDown(listener.dispose);
    binding.defaultBinaryMessenger.setMockMethodCallHandler(SystemChannels.platform, (call) async {
      if (call.method != 'System.exitApplication') return null;
      terminations++;
      return nativeExit.future;
    });
    Future<bool> close() => AppExitService.requestGracefulExit().then((accepted) {
      completedCloses++;
      return accepted;
    });

    final first = close();
    final second = close();
    await tester.pump();
    expect(teardownCalls, 1);
    expect(terminations, 0);
    expect(completedCloses, 0);

    teardown.complete();
    await tester.pump();
    final third = close();
    await tester.pump();
    expect(teardownCalls, 1);
    expect(terminations, 1);
    expect(completedCloses, 0);

    nativeExit.complete({'response': 'exit'});
    await tester.pump();
    expect(await Future.wait([first, second, third]), [true, true, true]);
    expect(terminations, 1);
  });

  testWidgets('direct desktop quit closes the window if native quit fails after teardown', (tester) async {
    final nativeQuit = Completer<Map<String, Object?>>();
    var shutdown = false;
    var nativeQuitRequests = 0;
    var windowDestructions = 0;
    addTearDown(AppExitService.registerDesktopShutdown(() async => shutdown = true));
    binding.defaultBinaryMessenger.setMockMethodCallHandler(SystemChannels.platform, (call) async {
      if (call.method != 'System.exitApplication') return null;
      return ++nativeQuitRequests == 1 ? nativeQuit.future : {'response': 'exit'};
    });
    binding.defaultBinaryMessenger.setMockMethodCallHandler(desktopWindow, (call) async {
      if (call.method == 'destroy') windowDestructions++;
      return null;
    });

    final quit = expectLater(AppExitService.requestExit(), completion(isTrue));
    await tester.pump();
    expect(shutdown, isTrue);
    expect(nativeQuitRequests, 1);
    expect(windowDestructions, 0);

    nativeQuit.completeError(PlatformException(code: 'exit_failed'));
    await quit;
    expect(windowDestructions, 1);

    final retry = AppExitService.requestExit();
    await tester.pump();
    expect(await retry, isTrue);
    expect(nativeQuitRequests, 2);
    expect(windowDestructions, 1);
  });

  testWidgets('desktop quit falls back if native quit stalls, after app teardown finishes', (tester) async {
    const nativeQuitDeadline = Duration(seconds: 3);
    const tick = Duration(milliseconds: 1);
    final teardown = Completer<void>();
    final stalledNativeExit = Completer<Map<String, String>>();
    var nativeQuitRequests = 0;
    var windowDestructions = 0;
    addTearDown(AppExitService.registerDesktopShutdown(() => teardown.future));
    binding.defaultBinaryMessenger.setMockMethodCallHandler(SystemChannels.platform, (call) async {
      if (call.method != 'System.exitApplication') return null;
      return ++nativeQuitRequests == 1 ? stalledNativeExit.future : {'response': 'exit'};
    });
    binding.defaultBinaryMessenger.setMockMethodCallHandler(desktopWindow, (call) async {
      if (call.method == 'destroy') windowDestructions++;
      return null;
    });

    final quit = AppExitService.requestGracefulExit();
    await tester.pump();
    await tester.pump(_quitBudget);
    expect(nativeQuitRequests, 0);
    expect(windowDestructions, 0);

    teardown.complete();
    await tester.pump();
    expect(nativeQuitRequests, 1);
    expect(windowDestructions, 0);

    await tester.pump(nativeQuitDeadline - tick);
    expect(windowDestructions, 0);
    await tester.pump(tick);
    expect(windowDestructions, 1);
    expect(await quit, isTrue);

    final retry = AppExitService.requestGracefulExit();
    await tester.pump();
    expect(await retry, isTrue);
    expect(nativeQuitRequests, 2);
    expect(windowDestructions, 1);
    stalledNativeExit.complete({'response': 'exit'});
    await tester.pump();
  });
}
