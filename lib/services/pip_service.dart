import 'dart:io' show Platform;

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:plezy/i18n/strings.g.dart';

enum PipControl { togglePlayback, skipBack, skipForward, toggleMute, previewVolume, commitVolume }

class PipService {
  static const MethodChannel _channel = MethodChannel('com.plezy/pip');
  static final _controls = PipControl.values.asNameMap();

  static bool get _isAvailable => Platform.isAndroid || Platform.isIOS || Platform.isMacOS || Platform.isLinux;

  static final PipService _instance = PipService._internal();
  factory PipService() => _instance;

  PipService._internal() {
    if (!_isAvailable) return;
    _channel.setMethodCallHandler(_handleMethodCall);
  }

  /// ValueNotifier for PiP state - widgets can listen to this
  final ValueNotifier<bool> isPipActive = ValueNotifier<bool>(false);

  /// Callback invoked when native side is about to auto-enter PiP (API 26-30 path)
  static VoidCallback? onAutoPipEntering;

  void Function(PipControl action, double value)? onControl;

  Future<void> updateControls({
    required bool playing,
    required bool canControl,
    required bool canSeek,
    required double volume,
  }) => _channel.invokeMethod<void>('updateControls', {
    'playing': playing,
    'canControl': canControl,
    'canSeek': canSeek,
    'volume': volume,
  });

  Future<dynamic> _handleMethodCall(MethodCall call) async {
    switch (call.method) {
      case 'onPipChanged':
        final isInPip = call.arguments as bool;
        isPipActive.value = isInPip;
        break;
      case 'onAutoPipEntering':
        onAutoPipEntering?.call();
        break;
      default:
        if (!isPipActive.value || !Platform.isLinux) return;
        final action = _controls[call.method];
        if (action != null) onControl?.call(action, call.arguments as double);
    }
  }

  static Future<bool> isSupported() async {
    if (!_isAvailable) return false;
    return await _channel.invokeMethod<bool>('isSupported') ?? false;
  }

  /// Tell the native side whether auto-PiP is ready and the current video dimensions
  static Future<void> setAutoPipReady({required bool ready, int? width, int? height}) async {
    if (!_isAvailable || Platform.isLinux) return;
    await _channel.invokeMethod('setAutoPipReady', {'ready': ready, 'width': width, 'height': height});
  }

  static Future<void> exit() async {
    if (!_isAvailable) return;
    await _channel.invokeMethod('exit');
  }

  static Future<(bool success, String? error)> enter({int? width, int? height}) async {
    if (!_isAvailable) return (false, null);
    final result = await _channel.invokeMethod<Map>('enter', {'width': width, 'height': height});
    if (result == null) {
      return (false, t.videoControls.pipErrors.unknown(error: t.common.unknown));
    }
    final success = result['success'] as bool? ?? false;
    final errorCode = result['errorCode'] as String?;
    final errorMessage = result['errorMessage'] as String?;
    final error = errorCode != null ? _getLocalizedError(errorCode, errorMessage) : null;
    return (success, error);
  }

  static String _getLocalizedError(String errorCode, String? errorMessage) {
    return switch (errorCode) {
      'android_version' => t.videoControls.pipErrors.androidVersion,
      'ios_version' => t.videoControls.pipErrors.iosVersion,
      'macos_version' => t.videoControls.pipErrors.notSupported,
      'permission_disabled' => t.videoControls.pipErrors.permissionDisabled,
      'not_supported' => t.videoControls.pipErrors.notSupported,
      'pip_prepare_failed' => t.videoControls.pipErrors.prepareFailed,
      'vo_switch_failed' => t.videoControls.pipErrors.voSwitchFailed,
      'failed' => t.videoControls.pipErrors.failed,
      _ => t.videoControls.pipErrors.unknown(error: errorMessage ?? t.common.unknown),
    };
  }
}
