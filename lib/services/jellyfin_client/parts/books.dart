part of '../../jellyfin_client.dart';

mixin _JellyfinBookMethods on _JellyfinClientInternals implements BookClient, BookRangeClient {
  @override
  Future<MediaByteRange?> readBookRange(
    String itemId, {
    int? start,
    required int length,
    required AbortController abort,
  }) => _http.getByteRange('/Items/${_segment(itemId)}/Download', start: start, length: length, abort: abort);

  @override
  Future<void> downloadBook(
    String itemId,
    String destination, {
    required AbortController abort,
    required void Function(int received, int? total) onProgress,
  }) => _http.downloadFile(
    '/Items/${_segment(itemId)}/Download',
    destination,
    headers: const {'Accept': '*/*'},
    abort: abort,
    maxBytes: 512 * 1024 * 1024,
    // Both MediaBrowser auth headers must stay on the selected server.
    followRedirects: false,
    onProgress: onProgress,
  );

  @override
  Future<void> saveBookPosition(String itemId, int offset) async {
    final response = await _http.post(
      paths.userItemData(itemId),
      queryParameters: {'userId': connection.userId},
      body: {
        'PlaybackPositionTicks': msToJellyfinTicks(offset),
        'LastPlayedDate': DateTime.now().toUtc().toIso8601String(),
      },
    );
    throwIfHttpError(response);
  }
}
