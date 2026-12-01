import 'dart:async' show unawaited;
import 'dart:io' show Platform, exit;
import 'dart:ui' as ui;

import 'package:flutter/services.dart';
import 'package:flutter/widgets.dart';
import 'package:window_manager/window_manager.dart';

import '../utils/app_logger.dart';
import '../utils/platform_detector.dart';

typedef AppExitApplication = Future<ui.AppExitResponse> Function(ui.AppExitType exitType, int exitCode);

/// Runs Plezy's teardown after Flutter has combined all exit votes. This also
/// covers requests from the engine, such as Cmd+Q on macOS.
mixin AppExitBinding on WidgetsBinding {
  @override
  Future<ui.AppExitResponse> handleRequestAppExit() async {
    final response = await super.handleRequestAppExit();
    if (response == ui.AppExitResponse.exit && PlatformDetector.isDesktopOS()) {
      await AppExitService._finishDesktopShutdown();
    }
    return response;
  }
}

class AppExitService {
  static const bool _tvosBuild = bool.fromEnvironment('TVOS_BUILD');
  static const MethodChannel _channel = MethodChannel('com.plezy/app_exit');
  static Future<bool>? _gracefulExitFuture;
  static Future<bool>? _androidExitFuture;
  static Future<void>? _desktopShutdownFuture;
  static Future<void> Function(Duration)? _roomDeparture;
  static final _retiredRoomDepartures = <Future<void>>{};
  static Future<void> Function()? _desktopShutdown;

  @visibleForTesting
  static bool? debugIsAndroidOverride;

  static bool get desktopShutdownInProgress => _desktopShutdownFuture != null;

  /// Registers the current profile's room departure. The returned callback
  /// unregisters that profile and keeps its pending departure available to quit.
  static void Function({Future<void>? pendingDeparture}) registerRoomDeparture(Future<void> Function(Duration) leave) {
    _roomDeparture = leave;
    return ({pendingDeparture}) {
      if (identical(_roomDeparture, leave)) _roomDeparture = null;
      if (pendingDeparture != null) {
        final departure = pendingDeparture.onError((Object error, StackTrace stackTrace) {
          appLogger.w(
            'Watch Together room departure failed after profile disposal',
            error: error,
            stackTrace: stackTrace,
          );
        });
        _retiredRoomDepartures.add(departure);
        unawaited(departure.then<void>((_) => _retiredRoomDepartures.remove(departure)));
      }
    };
  }

  static VoidCallback registerDesktopShutdown(Future<void> Function() shutdown) {
    _desktopShutdown = shutdown;
    return () {
      if (identical(_desktopShutdown, shutdown)) _desktopShutdown = null;
    };
  }

  static Future<void> _leaveRoom() async {
    const budget = Duration(seconds: 1);
    final leave = _roomDeparture;
    if (leave == null && _retiredRoomDepartures.isEmpty) return;
    try {
      await Future.wait([
        ..._retiredRoomDepartures,
        if (leave != null) Future<void>.sync(() => leave(budget)),
      ]).timeout(budget);
    } catch (error, stackTrace) {
      appLogger.w('Watch Together room departure did not finish before app exit', error: error, stackTrace: stackTrace);
    }
  }

  static Future<void> _finishDesktopShutdown() => _desktopShutdownFuture ??= _runDesktopShutdown().whenComplete(() {
    _desktopShutdownFuture = null;
  });

  static Future<void> _runDesktopShutdown() async {
    // A mounted app can still rebuild during departure. Hide its window before
    // leaving the room so the user never sees the lobby during shutdown.
    if (_desktopShutdown != null) {
      try {
        await windowManager.hide().timeout(const Duration(seconds: 1));
      } catch (error, stackTrace) {
        appLogger.w('Failed to hide window before exit teardown', error: error, stackTrace: stackTrace);
      }
    }
    await _leaveRoom();
    try {
      await _desktopShutdown?.call();
    } catch (error, stackTrace) {
      appLogger.w('Application exit teardown failed', error: error, stackTrace: stackTrace);
    }
  }

  /// Requests that the host platform closes or backgrounds the app.
  ///
  /// tvOS has no public API for force-quitting or going Home, so callers that
  /// handle a physical back/Menu key should let the event continue instead.
  static Future<bool> requestExit({AppExitApplication? exitApplicationForTesting}) async {
    if (_tvosBuild || PlatformDetector.isAppleTV()) return false;

    if (PlatformDetector.isDesktopOS()) return _requestDesktopExit(exitApplicationForTesting);
    if (debugIsAndroidOverride ?? Platform.isAndroid) {
      return _androidExitFuture ??= _requestAndroidExit().whenComplete(() => _androidExitFuture = null);
    }

    // iOS can pop an embedded view, but this is not an app termination signal.
    await SystemNavigator.pop();
    return true;
  }

  static Future<bool> _requestAndroidExit() async {
    final response = await ServicesBinding.instance.handleRequestAppExit();
    if (response != ui.AppExitResponse.exit) return false;
    await _leaveRoom();

    try {
      return await _channel.invokeMethod<bool>('requestExit') ?? true;
    } on MissingPluginException {
      await SystemNavigator.pop();
      return true;
    } on PlatformException {
      await SystemNavigator.pop();
      return true;
    }
  }

  /// Awaits the app's exit observers before requesting native termination.
  ///
  /// A cancelable native request is not a teardown barrier: Windows returns
  /// `cancel` immediately and dispatches its observer request separately.
  /// Dispatch directly so the required exit cannot overtake app cleanup.
  ///
  /// Overlapping requests share one shutdown. Returns false on cancellation
  /// or outside desktop platforms; cancellation must never trigger a hard exit.
  static Future<bool> requestGracefulExit() {
    if (!PlatformDetector.isDesktopOS()) return Future.value(false);
    return _requestDesktopExit();
  }

  static Future<bool> _requestDesktopExit([AppExitApplication? exitApplication]) {
    return _gracefulExitFuture ??= _requestGracefulExit(exitApplication).whenComplete(() {
      _gracefulExitFuture = null;
    });
  }

  static Future<bool> _requestGracefulExit(AppExitApplication? exitApplication) async {
    final response = await ServicesBinding.instance.handleRequestAppExit();
    if (response != ui.AppExitResponse.exit) return false;
    // The root bounds teardown. This separate deadline applies only
    // after acceptance, so a stalled platform exit can reach the window fallback.
    final requestNativeExit = exitApplication ?? ServicesBinding.instance.exitApplication;
    try {
      final nativeResponse = await requestNativeExit(ui.AppExitType.required, 0).timeout(const Duration(seconds: 3));
      return nativeResponse == ui.AppExitResponse.exit;
    } catch (error, stackTrace) {
      appLogger.w('Graceful window close failed; destroying window', error: error, stackTrace: stackTrace);
      try {
        await windowManager.destroy().timeout(const Duration(seconds: 3));
      } catch (fallbackError, fallbackStack) {
        appLogger.e('Window destruction failed; forcing exit', error: fallbackError, stackTrace: fallbackStack);
        exit(1);
      }
      return true;
    }
  }
}
