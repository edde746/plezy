import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:plezy/i18n/strings.g.dart';
import 'package:plezy/utils/platform_detector.dart';

class PipService {
  static const MethodChannel _channel = MethodChannel('com.plezy/pip');

  // Only platforms hosting a Flutter overlay provide a view ID.
  final isViewHovered = ValueNotifier(false);
  int? _viewId;
  int? get viewId => _viewId;

  static final PipService _instance = PipService._internal();
  factory PipService() => _instance;

  PipService._internal() {
    if (!PlatformDetector.hasPipChannel) return;
    _channel.setMethodCallHandler(_handleMethodCall);
  }

  /// ValueNotifier for PiP state - widgets can listen to this
  final ValueNotifier<bool> isPipActive = ValueNotifier<bool>(false);

  /// Callback invoked when native side is about to auto-enter PiP (API 26-30 path)
  static VoidCallback? onAutoPipEntering;

  Future<dynamic> _handleMethodCall(MethodCall call) async {
    switch (call.method) {
      case 'onPipHoverChanged':
        isViewHovered.value = call.arguments as bool;
        break;
      case 'onPipViewChanged':
        isViewHovered.value = false;
        _viewId = call.arguments as int?;
        isPipActive.value = _viewId != null;
        break;
      case 'onPipChanged':
        final isInPip = call.arguments as bool;
        isPipActive.value = isInPip;
        break;
      case 'onAutoPipEntering':
        onAutoPipEntering?.call();
        break;
    }
  }

  static Future<bool> isSupported() async {
    if (!PlatformDetector.supportsPictureInPicture()) return false;
    return await _channel.invokeMethod<bool>('isSupported') ?? false;
  }

  /// Tell the native side whether auto-PiP is ready and the current video dimensions
  static Future<void> setAutoPipReady({required bool ready, int? width, int? height}) async {
    if (!PlatformDetector.supportsAutoPictureInPicture()) return;
    await _channel.invokeMethod('setAutoPipReady', {'ready': ready, 'width': width, 'height': height});
  }

  static Future<void> beginDrag(Offset position) =>
      _channel.invokeMethod<void>('beginDrag', {'x': position.dx.floor(), 'y': position.dy.floor()});

  static Future<void> exit() async {
    if (!PlatformDetector.hasPipChannel) return;
    await _channel.invokeMethod('exit');
  }

  static Future<(bool success, String? error)> enter({int? width, int? height}) async {
    if (!PlatformDetector.supportsPictureInPicture()) return (false, null);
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
