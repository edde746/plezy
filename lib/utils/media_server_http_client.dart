import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:typed_data';

import 'package:http/http.dart' as http;

import 'app_logger.dart';
import 'future_extensions.dart';
import 'isolate_helper.dart';
import 'managed_http_client.dart';
import 'media_server_timeouts.dart';
import 'url_utils.dart';
import '../exceptions/media_server_exceptions.dart';

// Platform-specific imports are conditional
import 'platform_http_client_stub.dart' if (dart.library.io) 'platform_http_client_io.dart' as platform;

typedef MediaByteRange = ({Uint8List bytes, int total});

/// Response from [MediaServerHttpClient] requests.
class MediaServerResponse {
  final int statusCode;

  /// Parsed JSON body (`Map<String, dynamic>` or `List`), or raw `String`
  /// for non-JSON responses.
  final dynamic data;

  final Map<String, String> headers;
  final Uri? requestUri;

  /// Final response URI after redirects, or [requestUri] when the transport
  /// does not expose redirect metadata.
  final Uri? effectiveUri;

  MediaServerResponse({required this.statusCode, this.data, required this.headers, this.requestUri, Uri? effectiveUri})
    : effectiveUri = effectiveUri ?? requestUri;
}

/// Throw [MediaServerHttpException] for non-2xx responses so callers don't blindly
/// cast HTML/text error bodies to `Map<String, dynamic>`.
void throwIfHttpError(MediaServerResponse r) {
  if (r.statusCode >= 400) {
    throw MediaServerHttpException(
      type: MediaServerHttpErrorType.unknown,
      statusCode: r.statusCode,
      responseData: r.data,
      requestUri: r.requestUri,
      message: 'HTTP ${r.statusCode}',
    );
  }
}

/// Abort controller for cancelling in-flight HTTP requests.
///
/// Uses the `package:http` [AbortableRequest] mechanism so the underlying
/// transport (IOClient, WinHttpClient) actually cancels
/// the network operation.
class AbortController {
  final _completer = Completer<void>();

  Future<void> get trigger => _completer.future;

  bool get isAborted => _completer.isCompleted;

  void abort() {
    if (!_completer.isCompleted) _completer.complete();
  }

  /// Stop a paged operation before it starts or commits more work.
  ///
  /// The exception deliberately carries no request URI or response payload.
  void throwIfAborted() {
    if (isAborted) {
      throw MediaServerHttpException(type: MediaServerHttpErrorType.cancelled, message: 'Operation cancelled');
    }
  }
}

/// HTTP client wrapper providing base URL, default headers, JSON parsing,
/// timeouts, logging, and optional endpoint failover.
///
/// Timeouts are per phase. [connectTimeout] bounds reaching the server and is
/// enforced by the transport this client creates (an injected client brings
/// its own). [responseTimeout] then bounds the wait for the response headers —
/// the server's think time — and [receiveTimeout] the body. A per-request
/// `timeout` replaces every budget for that request.
class MediaServerHttpClient {
  final http.Client _client;

  /// Requests owned by this client, aborted at the transport on shutdown so an
  /// in-flight body raises [http.RequestAbortedException] instead of truncating.
  final Set<AbortController> _activeAborts = <AbortController>{};

  /// Not delegated to [ManagedHttpClient]'s own closing guard: that reports
  /// shutdown as an [http.ClientException], which maps to
  /// [MediaServerHttpErrorType.connectionError] and so reads as transient.
  /// Failover, pagination and download retry all branch on
  /// [MediaServerHttpException.isCancellation].
  bool _closing = false;

  MediaServerHttpClient({
    http.Client? client,
    this.baseUrl = '',
    Map<String, String> defaultHeaders = const {},
    this.connectTimeout = MediaServerTimeouts.connect,
    this.responseTimeout = MediaServerTimeouts.response,
    this.receiveTimeout = MediaServerTimeouts.receive,
  }) : _client = client ?? platform.createPlatformClient(connectTimeout: connectTimeout),
       defaultHeaders = Map.of(defaultHeaders);

  /// The underlying [http.Client] for direct streaming / multipart requests.
  http.Client get inner => _client;

  String baseUrl;
  Map<String, String> defaultHeaders;
  final Duration connectTimeout;
  final Duration responseTimeout;
  final Duration receiveTimeout;

  Future<MediaServerResponse> get(
    String path, {
    Map<String, dynamic>? queryParameters,
    Map<String, String>? headers,
    Duration? timeout,
    AbortController? abort,
  }) => _send('GET', path, queryParameters: queryParameters, headers: headers, timeout: timeout, abort: abort);

  Future<MediaServerResponse> post(
    String path, {
    Map<String, dynamic>? queryParameters,
    Map<String, String>? headers,
    Object? body,
    Duration? timeout,
    AbortController? abort,
  }) => _send(
    'POST',
    path,
    queryParameters: queryParameters,
    headers: headers,
    body: body,
    timeout: timeout,
    abort: abort,
  );

  Future<MediaServerResponse> put(
    String path, {
    Map<String, dynamic>? queryParameters,
    Map<String, String>? headers,
    Object? body,
    Duration? timeout,
    AbortController? abort,
  }) => _send(
    'PUT',
    path,
    queryParameters: queryParameters,
    headers: headers,
    body: body,
    timeout: timeout,
    abort: abort,
  );

  Future<MediaServerResponse> delete(
    String path, {
    Map<String, dynamic>? queryParameters,
    Map<String, String>? headers,
    Duration? timeout,
    AbortController? abort,
  }) => _send('DELETE', path, queryParameters: queryParameters, headers: headers, timeout: timeout, abort: abort);

  /// Fetch raw bytes (e.g. images, BIF files, subtitles).
  ///
  /// [maxBytes] bounds what is buffered: a declared Content-Length over it
  /// fails before any of the body is read, and a body that outgrows it fails
  /// as soon as it crosses the limit, so an oversized response never lands in
  /// memory. The failure is a non-transient [MediaServerHttpException].
  Future<Uint8List> getBytes(
    String url, {
    Map<String, String>? headers,
    Duration? timeout,
    AbortController? abort,
    int? maxBytes,
  }) {
    return _perform<Uint8List>(
      'GET',
      url,
      headers: headers,
      timeout: timeout,
      abort: abort,
      consume: (streamed, scope) async {
        final bytes = await scope.receive(_readBody(streamed, scope.uri, maxBytes: maxBytes));
        scope.logResponse(streamed.statusCode);
        return bytes;
      },
    );
  }

  /// Reads [response]'s body into one buffer. `ByteStream.toBytes` grows its
  /// buffer by doubling and then copies the result twice, so a multi-MB body
  /// (a BIF scrub preview) allocated about five times its size - enough to
  /// force back-to-back old-generation GCs on low-end TV boxes. A declared
  /// length is filled in place; without one (a body decompressed on the fly),
  /// or once the body outgrows it, the chunks are copied once at the end.
  static Future<Uint8List> _readBody(http.StreamedResponse response, Uri uri, {int? maxBytes}) async {
    final declared = response.contentLength;
    if (maxBytes != null && declared != null && declared > maxBytes) {
      // Cancelling the unread body closes its connection; an unread body would
      // instead hold the socket (and the managed client's drain) open.
      await response.stream.listen(null).cancel();
      throw _bodyTooLarge(response.statusCode, uri, maxBytes, declared: declared);
    }
    Uint8List? sized = declared != null && declared > 0 ? Uint8List(declared) : null;
    var length = 0;
    var received = 0;
    final unsized = BytesBuilder(copy: false);
    await for (final chunk in response.stream) {
      received += chunk.length;
      // Leaving the loop cancels the body, which closes the connection.
      if (maxBytes != null && received > maxBytes) throw _bodyTooLarge(response.statusCode, uri, maxBytes);
      if (sized != null) {
        if (length + chunk.length <= sized.length) {
          sized.setRange(length, length + chunk.length, chunk);
          length += chunk.length;
          continue;
        }
        unsized.add(Uint8List.sublistView(sized, 0, length));
        sized = null;
      }
      unsized.add(chunk);
    }
    if (sized == null) return unsized.takeBytes();
    return length == sized.length ? sized : Uint8List.sublistView(sized, 0, length);
  }

  static MediaServerHttpException _bodyTooLarge(int statusCode, Uri uri, int maxBytes, {int? declared}) {
    final size = declared == null ? '' : ' of $declared bytes';
    return MediaServerHttpException(
      type: MediaServerHttpErrorType.unknown,
      statusCode: statusCode,
      requestUri: uri,
      message: 'Response body$size exceeds the $maxBytes-byte limit',
    );
  }

  /// Read exactly one bounded slice. A null start requests the final [length]
  /// bytes. A proxy ignoring Range must not turn a page into a full download.
  Future<MediaByteRange?> getByteRange(String url, {int? start, required int length, required AbortController abort}) {
    if (length <= 0 || (start != null && start < 0)) throw ArgumentError('Invalid range');
    final range = start == null ? '-$length' : '$start-${start + length - 1}';
    return _perform<MediaByteRange?>(
      'GET',
      url,
      abort: abort,
      followRedirects: false,
      headers: {'Range': 'bytes=$range', 'Accept-Encoding': 'identity', 'Accept': '*/*'},
      consume: (response, scope) async {
        final match = RegExp(
          r'^bytes (\d+)-(\d+)/(\d+)$',
        ).firstMatch(response.headers['content-range'] ?? response.headers['Content-Range'] ?? '');
        final first = int.tryParse(match?[1] ?? '');
        final last = int.tryParse(match?[2] ?? '');
        final total = int.tryParse(match?[3] ?? '');
        if (response.statusCode != 206 ||
            first == null ||
            last == null ||
            total == null ||
            total <= 0 ||
            first != (start ?? (total - length).clamp(0, total)) ||
            last != (start == null ? total - 1 : start + length - 1) ||
            last >= total ||
            last < first) {
          await response.stream.listen(null).cancel();
          if (response.statusCode < 400 || response.statusCode == 416) return null;
          throw MediaServerHttpException(
            type: MediaServerHttpErrorType.unknown,
            statusCode: response.statusCode,
            requestUri: scope.uri,
            message: 'HTTP ${response.statusCode}',
          );
        }
        final bytes = await scope.receive(_readBody(response, scope.uri, maxBytes: length));
        scope.logResponse(response.statusCode);
        return bytes.length == last - first + 1 ? (bytes: bytes, total: total) : null;
      },
    );
  }

  /// Stream-download a URL directly into a file.
  Future<void> downloadFile(
    String url,
    String filePath, {
    Map<String, String>? headers,
    Duration? timeout,
    AbortController? abort,
    int? maxBytes,
    bool followRedirects = true,
    void Function(int received, int? total)? onProgress,
  }) {
    final tempFile = File('$filePath.download');
    return _perform<void>(
      'GET',
      url,
      label: 'download',
      followRedirects: followRedirects,
      headers: headers,
      timeout: timeout,
      abort: abort,
      // Also clears a temp file left by an earlier attempt when this one never
      // got past connect.
      onError: () async {
        if (await tempFile.exists()) {
          try {
            await tempFile.delete();
          } catch (_) {}
        }
      },
      consume: (streamed, scope) async {
        if (streamed.statusCode < 200 || streamed.statusCode >= 300) {
          await streamed.stream.listen(null).cancel();
          throw MediaServerHttpException(
            type: MediaServerHttpErrorType.unknown,
            statusCode: streamed.statusCode,
            requestUri: scope.uri,
            message: 'HTTP ${streamed.statusCode}',
          );
        }

        final total = streamed.contentLength;
        if (maxBytes != null && total != null && total > maxBytes) {
          await streamed.stream.listen(null).cancel();
          throw _bodyTooLarge(streamed.statusCode, scope.uri, maxBytes, declared: total);
        }
        final file = File(filePath);
        await file.parent.create(recursive: true);
        if (await tempFile.exists()) await tempFile.delete();
        final sink = tempFile.openWrite();
        try {
          var received = 0;
          final chunks = streamed.stream.map((chunk) {
            received += chunk.length;
            if (maxBytes != null && received > maxBytes) {
              throw _bodyTooLarge(streamed.statusCode, scope.uri, maxBytes);
            }
            onProgress?.call(received, total);
            return chunk;
          });
          await scope.receive(chunks.pipe(sink));
        } finally {
          await sink.close();
        }
        if (await file.exists()) await file.delete();
        await tempFile.rename(filePath);
      },
    );
  }

  void close() {
    _closing = true;
    _abortActiveRequests();
    _client.close();
  }

  Future<void> closeGracefully({Duration drainTimeout = const Duration(seconds: 2)}) async {
    _closing = true;
    _abortActiveRequests();
    if (_client case final GracefulHttpClient graceful) {
      await graceful.closeGracefully(drainTimeout: drainTimeout);
    } else {
      _client.close();
    }
  }

  Future<MediaServerResponse> _send(
    String method,
    String path, {
    Map<String, dynamic>? queryParameters,
    Map<String, String>? headers,
    Object? body,
    Duration? timeout,
    AbortController? abort,
  }) {
    return _perform<MediaServerResponse>(
      method,
      path,
      queryParameters: queryParameters,
      headers: headers,
      body: body,
      timeout: timeout,
      abort: abort,
      consume: (streamed, scope) async {
        final effectiveUri = switch (streamed) {
          http.BaseResponseWithUrl(:final url) => url,
          _ => scope.uri,
        };

        final bytes = await scope.receive(streamed.stream.toBytes());
        scope.logResponse(streamed.statusCode);

        dynamic data;
        try {
          data = await _decodeBody(bytes, streamed.headers);
        } catch (e) {
          final body = await _decodeTextBody(bytes);
          throw MediaServerHttpException(
            type: MediaServerHttpErrorType.unknown,
            statusCode: streamed.statusCode,
            responseData: body,
            requestUri: scope.uri,
            message: 'Failed to decode response body: $e',
          );
        }
        return MediaServerResponse(
          statusCode: streamed.statusCode,
          data: data,
          headers: streamed.headers,
          requestUri: scope.uri,
          effectiveUri: effectiveUri,
        );
      },
    );
  }

  /// Run one request: closing guard, abort registration, the wait for
  /// response headers, and failure wrapping. [consume] reads the body through
  /// its scope, which carries the same timeout and abort wiring into the
  /// receive phase; [onError] runs after the abort and before the failure is
  /// wrapped. Every exit path deregisters the request from [_activeAborts].
  Future<T> _perform<T>(
    String method,
    String url, {
    String? label,
    Map<String, dynamic>? queryParameters,
    Map<String, String>? headers,
    Object? body,
    Duration? timeout,
    AbortController? abort,
    bool followRedirects = true,
    Future<void> Function()? onError,
    required Future<T> Function(http.StreamedResponse streamed, _RequestScope scope) consume,
  }) async {
    if (_closing) {
      throw MediaServerHttpException(type: MediaServerHttpErrorType.cancelled, message: 'HTTP client is closing');
    }

    final uri = _resolveUri(url, queryParameters);
    final operation = label ?? method;

    final requestAbort = AbortController();
    _activeAborts.add(requestAbort);
    final request = http.AbortableRequest(method, uri, abortTrigger: _abortTrigger(requestAbort, abort));
    request.followRedirects = followRedirects;
    request.headers.addAll({...defaultHeaders, ...?headers});
    _setBody(request, body);

    final scope = _RequestScope(this, uri, operation, requestAbort, timeout ?? receiveTimeout);
    try {
      // `send` resolves when the response headers arrive, so this phase spans
      // the connect *and* the server's think time. The transport bounds the
      // connect to [connectTimeout] on its own; the server then gets the full
      // [responseTimeout] to answer. Bounding the whole phase by the connect
      // budget alone failed every query a large library needs more than 10 s
      // for (#2581).
      final streamed = await _withAbortOnTimeout(
        _client.send(request),
        timeout ?? connectTimeout + responseTimeout,
        operation: '$operation ${uri.path} response',
        abort: requestAbort,
      );
      return await consume(streamed, scope);
    } catch (e) {
      // Once this request's abort has fired, any secondary teardown error that
      // surfaces first (a file sink failing after the stream died, a socket
      // reset) is still a cancellation to the caller. Timeouts abort the
      // request themselves before rethrowing and must keep their own type.
      final wasAborted = requestAbort.isAborted || (abort?.isAborted ?? false);
      requestAbort.abort();
      await onError?.call();
      if (wasAborted && e is! MediaServerHttpException && e is! TimeoutException) {
        throw MediaServerHttpException(
          type: MediaServerHttpErrorType.cancelled,
          requestUri: uri,
          message: 'Request aborted: $e',
        );
      }
      throw MediaServerHttpException.from(e, uri: uri);
    } finally {
      _activeAborts.remove(requestAbort);
    }
  }

  void _abortActiveRequests() {
    for (final abort in _activeAborts.toList()) {
      abort.abort();
    }
  }

  Future<void> _abortTrigger(AbortController owned, AbortController? external) {
    final externalTrigger = external?.trigger;
    return externalTrigger == null ? owned.trigger : Future.any<void>([owned.trigger, externalTrigger]);
  }

  Future<T> _withAbortOnTimeout<T>(
    Future<T> future,
    Duration timeLimit, {
    required String operation,
    required AbortController abort,
  }) async {
    try {
      return await future.namedTimeout(timeLimit, operation: operation);
    } on TimeoutException {
      abort.abort();
      rethrow;
    }
  }

  /// Build a full URI from [baseUrl] + [path] + [queryParameters].
  /// Use this from callers that need to construct URLs with the client's
  /// current (possibly failover-switched) base, rather than reading
  /// `config.baseUrl` directly.
  Uri buildUri(String path, {Map<String, dynamic>? queryParameters}) => _buildUri(path, queryParameters);

  /// Build a full URI from [baseUrl] + [path] + [queryParameters].
  /// Uses [Uri.encodeComponent] which encodes spaces as `%20` (not `+`).
  Uri _buildUri(String path, Map<String, dynamic>? queryParameters) {
    final base = baseUrl.endsWith('/') ? baseUrl : '$baseUrl/';
    final cleanPath = path.startsWith('/') ? path.substring(1) : path;
    // [path] may already carry a query string (e.g. Plex home hub keys like
    // `/hubs/home/recentlyAdded?type=2&sectionID=2`). Merge via [_appendQuery] —
    // the same path used for absolute URLs in [_send] — so extra params join with
    // `&` instead of producing a malformed double-`?` URL that corrupts the
    // existing params (e.g. sectionID).
    return _appendQuery(Uri.parse('$base$cleanPath'), queryParameters);
  }

  /// Resolve a request target: absolute URLs keep their own host and query,
  /// relative paths go through [baseUrl].
  Uri _resolveUri(String url, Map<String, dynamic>? queryParameters) =>
      _isAbsoluteUrl(url) ? _appendQuery(Uri.parse(url), queryParameters) : _buildUri(url, queryParameters);

  Uri _appendQuery(Uri uri, Map<String, dynamic>? queryParameters) {
    if (queryParameters == null || queryParameters.isEmpty) return uri;
    final query = encodeQueryParameters(queryParameters);
    if (query.isEmpty) return uri;
    final existing = uri.query;
    final combined = existing.isEmpty ? query : '$existing&$query';
    return uri.replace(query: combined);
  }

  static bool _isAbsoluteUrl(String url) => url.startsWith('http://') || url.startsWith('https://');

  /// Set the request body, choosing encoding based on the body type.
  void _setBody(http.Request request, Object? body) {
    if (body == null) return;

    if (body is List<int>) {
      request.bodyBytes = Uint8List.fromList(body);
      return;
    }

    if (body is String) {
      request.body = body;
      return;
    }

    // Structured bodies are always JSON-encoded, so default the content type
    // to match. `request.headers` is case-insensitive and already carries the
    // caller/default headers, so an explicit content type wins (Jellyfin pins
    // `application/json` in its defaults). Without this, `request.body` falls
    // back to text/plain, which Plex's cloud endpoints reject — the favorites
    // PUT to epg.provider.plex.tv answered 400 (#1878).
    request.headers.putIfAbsent('content-type', () => 'application/json');
    request.body = jsonEncode(body);
  }

  /// Decode the response body: lenient UTF-8, then JSON parse if applicable.
  /// Large payloads are decoded in a background isolate.
  Future<dynamic> _decodeBody(List<int> bytes, Map<String, String> headers) async {
    if (bytes.isEmpty) return null;

    final contentType = (_headerValue(headers, 'content-type') ?? '').toLowerCase();
    final isJson = contentType.contains('json');

    // For large JSON payloads, do both UTF-8 decode and JSON parse in a
    // single isolate roundtrip to avoid two context switches.
    if (isJson && bytes.length > 50 * 1024) {
      return await tryIsolateRun(() => jsonDecode(utf8.decode(bytes, allowMalformed: true)));
    }

    final body = await _decodeTextBody(bytes);

    return isJson ? jsonDecode(body) : body;
  }

  Future<String> _decodeTextBody(List<int> bytes) async {
    return bytes.length > 50 * 1024
        ? await tryIsolateRun(() => utf8.decode(bytes, allowMalformed: true))
        : utf8.decode(bytes, allowMalformed: true);
  }

  static String? _headerValue(Map<String, String> headers, String name) {
    final lowerName = name.toLowerCase();
    for (final entry in headers.entries) {
      if (entry.key.toLowerCase() == lowerName) return entry.value;
    }
    return null;
  }

  void _logResponse(String method, Uri uri, int statusCode, int ms) {
    // Dart builds this message before the level filter sees it, and it runs on
    // every buffered response. `MemoryAwareLogPrinter` already redacts each
    // emitted record, so the call site neither needs `redact()` nor should pay
    // for the interpolation in release, where the line is dropped.
    if (!debugLoggingEnabled) return;
    appLogger.d('$method $uri → $statusCode (${ms}ms)');
  }
}

/// The live request handed to a [MediaServerHttpClient._perform] body handler.
/// Its stopwatch starts with the connect phase, so [logResponse] reports the
/// full round trip regardless of how the body was read.
class _RequestScope {
  _RequestScope(this._owner, this.uri, this._operation, this._abort, this._receiveTimeout);

  final MediaServerHttpClient _owner;
  final Uri uri;
  final String _operation;
  final AbortController _abort;
  final Duration _receiveTimeout;
  final Stopwatch _sw = Stopwatch()..start();

  Future<T> receive<T>(Future<T> future) =>
      _owner._withAbortOnTimeout(future, _receiveTimeout, operation: '$_operation ${uri.path} receive', abort: _abort);

  void logResponse(int statusCode) {
    _sw.stop();
    _owner._logResponse(_operation, uri, statusCode, _sw.elapsedMilliseconds);
  }
}

/// Shared [MediaServerHttpClient] instance for ad-hoc requests (update checks,
/// log uploads, image fetches, etc). No base URL or default Plex headers.
final httpClient = MediaServerHttpClient();
