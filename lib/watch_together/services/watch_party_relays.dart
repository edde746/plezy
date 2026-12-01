import 'dart:async';
import 'dart:convert';
import 'dart:typed_data';

import 'package:crypto/crypto.dart';
import 'package:openwatchparty/openwatchparty.dart' as owp;
import 'package:web_socket/web_socket.dart';

import '../../utils/app_logger.dart';

/// [input] as the base URL of a self-hosted Open Watch Party relay: `http` or
/// `https`, a host, an optional port and path prefix, scheme and host lower
/// case, no trailing `/`. Null when it isn't one the SDK accepts.
String? canonicalRelayBaseUrl(String input) {
  final trimmed = input.trim();
  if (trimmed.isEmpty) return null;
  final Uri uri;
  try {
    uri = Uri.parse(trimmed);
  } on FormatException {
    return null;
  }
  final scheme = uri.scheme.toLowerCase();
  if ((scheme != 'http' && scheme != 'https') || uri.host.isEmpty) return null;
  if (uri.hasQuery || uri.hasFragment || uri.userInfo.isNotEmpty) return null;
  var path = uri.path;
  while (path.endsWith('/')) {
    path = path.substring(0, path.length - 1);
  }
  final host = uri.host.toLowerCase();
  // An IPv6 literal keeps its brackets, or the port would read as part of it.
  final authority = host.contains(':') ? '[$host]' : host;
  final base = '$scheme://$authority${uri.hasPort ? ':${uri.port}' : ''}$path';
  try {
    owp.Relays.at(base);
  } on owp.PartyException {
    return null;
  }
  return base;
}

/// The relays rooms live on: the public Open Watch Party relays, or the
/// self-hosted one at [customBaseUrl].
owp.Relays relaysFor(String? customBaseUrl) =>
    customBaseUrl == null ? owp.Relays.public() : owp.Relays.at(customBaseUrl);

/// A stable key for the relay network a room code belongs to, so recent rooms
/// of one relay setting don't show under another.
String relayScopeOf(String? customBaseUrl) =>
    customBaseUrl == null ? 'public' : sha256.convert(utf8.encode(customBaseUrl)).toString();

/// The SDK's own WebSocket connect for [relays], plus the log line it lacks:
/// the SDK reduces every failed connect to `unreachable`, and drops why
/// (DNS, TLS, a refused upgrade, a timeout) and which relay it was.
owp.WebSocketConnector relayConnector(owp.Relays relays) => (url) async {
  final stopwatch = Stopwatch()..start();
  try {
    final socket = await WebSocket.connect(url);
    if (debugLoggingEnabled) {
      appLogger.d('WatchTogether: relay ${_relayId(relays, url)} connected in ${stopwatch.elapsedMilliseconds} ms');
    }
    return socket;
  } catch (error) {
    appLogger.w(
      'WatchTogether: relay ${_relayId(relays, url)} failed to connect after ${stopwatch.elapsedMilliseconds} ms',
      error: error,
    );
    rethrow;
  }
};

/// Tracks sockets until close finishes. A canceled join or resume can keep
/// its socket open until the relay replies, then send leave and close it.
final class RelaySocketDrain {
  final _sockets = <_TrackedRelaySocket>{};

  owp.WebSocketConnector track(owp.WebSocketConnector connect) => (url) async {
    final socket = _TrackedRelaySocket(await connect(url), _sockets.remove);
    _sockets.add(socket);
    return socket;
  };

  /// Waits for currently tracked sockets to close. Connection attempts that
  /// have yet to produce a socket are outside this snapshot.
  Future<void> waitForCurrentSocketsToClose() async => Future.wait(_sockets.map((socket) => socket.closed));
}

final class _TrackedRelaySocket implements WebSocket {
  _TrackedRelaySocket(this._socket, this._onClosed);

  final WebSocket _socket;
  final void Function(_TrackedRelaySocket) _onClosed;
  final _closed = Completer<void>();
  Future<void>? _closing;

  Future<void> get closed => _closed.future;

  @override
  Stream<WebSocketEvent> get events => _socket.events;

  @override
  String get protocol => _socket.protocol;

  @override
  void sendText(String text) => _socket.sendText(text);

  @override
  void sendBytes(Uint8List bytes) => _socket.sendBytes(bytes);

  @override
  Future<void> close([int? code, String? reason]) => _closing ??= _close(code, reason);

  Future<void> _close(int? code, String? reason) async {
    try {
      await _socket.close(code, reason);
    } finally {
      _onClosed(this);
      _closed.complete();
    }
  }
}

/// The id of [relays]' relay at [url] (`na`, `custom`, …); its list can be
/// refreshed under a party, so it is looked up at log time.
String _relayId(owp.Relays relays, Uri url) =>
    relays.list.where((relay) => Uri.parse(relay.url) == url).firstOrNull?.id ?? url.host;

/// The offset bound of SDK.md §13: 7 days either way.
const int maxRoomOffsetMs = 604800000;

/// The room rates the SDK accepts.
const double minRoomRate = 0.5;
const double maxRoomRate = 2.0;

/// [input] as a room code (separators dropped, letters upper-cased), or null
/// when it isn't 6 symbols of the code alphabet.
String? normalizeRoomCode(String input) {
  try {
    return owp.formatCode(input).replaceAll('-', '');
  } on owp.PartyException {
    return null;
  }
}
