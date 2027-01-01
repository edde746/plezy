import 'dart:async';

import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';
import 'package:material_symbols_icons/symbols.dart';

import '../../../i18n/strings.g.dart';
import '../../../mpv/mpv.dart';
import '../../../services/pip_service.dart';
import '../../../services/video_volume_controller.dart';
import '../icons.dart';
import '../video_control_button.dart';
import 'play_pause_stream_builder.dart';
import 'volume_control.dart';

/// A second view in the player's tree, sharing its theme and controllers.
/// The native configure event and Flutter's view registration are asynchronous.
class PipViewAnchor extends StatefulWidget {
  final int viewId;
  final Widget controls;

  const PipViewAnchor({super.key, required this.viewId, required this.controls});

  @override
  State<PipViewAnchor> createState() => _PipViewAnchorState();
}

class _PipViewAnchorState extends State<PipViewAnchor> with WidgetsBindingObserver {
  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
  }

  @override
  void didChangeMetrics() => setState(() {});

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final view = WidgetsBinding.instance.platformDispatcher.view(id: widget.viewId);
    return ViewAnchor(
      view: view == null
          ? null
          : View(
              view: view,
              child: Overlay.wrap(child: widget.controls),
            ),
      child: const SizedBox.shrink(),
    );
  }
}

/// Only the background starts a window drag. Buttons and the volume slider
/// get normal Flutter pointer events, including drags outside the bar.
class PipControls extends StatefulWidget {
  final Player player;
  final VideoVolumeController volumeController;
  final int seekSeconds;
  final VoidCallback? onPlayPause;
  final ValueChanged<bool>? onSkip;
  final Widget? Function(bool controlsVisible)? skipMarkerBuilder;

  const PipControls({
    super.key,
    required this.player,
    required this.volumeController,
    required this.seekSeconds,
    required this.onPlayPause,
    required this.onSkip,
    this.skipMarkerBuilder,
  });

  @override
  State<PipControls> createState() => _PipControlsState();
}

class _PipControlsState extends State<PipControls> {
  final _hovered = PipService().isViewHovered;
  Timer? _idleTimer;
  bool _visible = false;
  bool _pressed = false;

  @override
  void initState() {
    super.initState();
    _hovered.addListener(_updateVisibility);
    _updateVisibility();
  }

  @override
  void dispose() {
    _hovered.removeListener(_updateVisibility);
    _idleTimer?.cancel();
    super.dispose();
  }

  void _updateVisibility() {
    _idleTimer?.cancel();
    final visible = _pressed || _hovered.value;
    if (visible != _visible) setState(() => _visible = visible);
    if (visible && !_pressed) {
      _idleTimer = Timer(const Duration(seconds: 2), () => setState(() => _visible = false));
    }
  }

  void _setPressed(bool pressed) {
    _pressed = pressed;
    _updateVisibility();
  }

  @override
  Widget build(BuildContext context) {
    final skipMarker = widget.skipMarkerBuilder?.call(_visible);
    return Listener(
      onPointerHover: (_) => _updateVisibility(),
      onPointerDown: (event) {
        if (event.buttons == kSecondaryMouseButton) unawaited(PipService.exit());
      },
      child: Stack(
        fit: StackFit.expand,
        children: [
          Listener(
            behavior: HitTestBehavior.opaque,
            onPointerDown: (event) {
              if (event.buttons == kPrimaryMouseButton) unawaited(PipService.beginDrag(event.localPosition));
            },
          ),
          // A new marker can prompt even when the transport bar is idle.
          if (skipMarker != null)
            FractionallySizedBox(
              alignment: Alignment.topRight,
              heightFactor: 0.45,
              child: Padding(
                padding: const EdgeInsets.all(8),
                child: Align(
                  alignment: Alignment.topRight,
                  child: FittedBox(fit: BoxFit.scaleDown, child: skipMarker),
                ),
              ),
            ),
          IgnorePointer(
            ignoring: !_visible,
            child: AnimatedOpacity(
              opacity: _visible ? 1 : 0,
              duration: const Duration(milliseconds: 180),
              curve: Curves.easeInOut,
              child: Padding(
                padding: const EdgeInsets.all(8),
                child: Align(
                  alignment: Alignment.bottomCenter,
                  child: FittedBox(
                    fit: BoxFit.scaleDown,
                    child: Listener(
                      behavior: HitTestBehavior.opaque,
                      onPointerDown: (_) => _setPressed(true),
                      onPointerUp: (_) => _setPressed(false),
                      onPointerCancel: (_) => _setPressed(false),
                      child: _buildBar(),
                    ),
                  ),
                ),
              ),
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildBar() {
    final skip = widget.onSkip;
    final seconds = widget.seekSeconds;
    return Material(
      color: Colors.black.withValues(alpha: 0.8),
      shape: const StadiumBorder(),
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 6),
        child: Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            if (skip != null)
              VideoControlButton(
                icon: getReplayIcon(seconds),
                semanticLabel: t.videoControls.seekBackwardButton(seconds: seconds),
                onPressed: () => skip(false),
              ),
            PlayPauseStreamBuilder(
              player: widget.player,
              builder: (context, playing) => VideoControlButton(
                icon: playing ? Symbols.pause_rounded : Symbols.play_arrow_rounded,
                semanticLabel: playing ? t.videoControls.pauseButton : t.videoControls.playButton,
                iconSize: 30,
                onPressed: widget.onPlayPause,
              ),
            ),
            if (skip != null)
              VideoControlButton(
                icon: getForwardIcon(seconds),
                semanticLabel: t.videoControls.seekForwardButton(seconds: seconds),
                onPressed: () => skip(true),
              ),
            VolumeControl(volumeController: widget.volumeController),
            const SizedBox(width: 8),
            VideoControlButton(
              icon: Symbols.picture_in_picture_alt_rounded,
              semanticLabel: t.videoControls.pipButton,
              onPressed: PipService.exit,
            ),
          ],
        ),
      ),
    );
  }
}
