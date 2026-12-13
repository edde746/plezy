import '../i18n/strings.g.dart';
import '../utils/media_server_http_client.dart' show AbortController, MediaByteRange;
import 'media_item.dart';
import 'media_kind.dart';

/// Direct children, including subfolders. The library's flat query remains
/// separate so filtering and searching still reach nested volumes.
abstract interface class BookShelfClient {
  Future<List<MediaItem>> fetchBookShelf(String parentId, {void Function(List<MediaItem>)? onPage});
}

/// Servers with byte ranges can open a CBZ at any page without storing it.
abstract interface class BookRangeClient {
  Future<MediaByteRange?> readBookRange(
    String itemId, {
    int? start,
    required int length,
    required AbortController abort,
  });
}

/// Optional client capability. Books never enter the audio/video queue.
abstract interface class BookClient {
  Future<void> downloadBook(
    String itemId,
    String destination, {
    required AbortController abort,
    required void Function(int received, int? total) onProgress,
  });

  /// Offsets use the same normalized units as [MediaItem.viewOffsetMs].
  Future<void> saveBookPosition(String itemId, int offset);
}

enum BookFormat {
  cbz,
  epub,
  pdf;

  // Jellyfin Web counts zero-based pages for comics and PDFs. EPUB uses
  // a fraction of 10,000,000 ticks (1000 after the mapper's conversion).
  int pageForOffset(int offset, int count) =>
      (this == epub ? (offset * count / 1000).round() : offset).clamp(0, count - 1);

  int offsetForPage(int index, int count) => this == epub ? (index * 1000 / count).round().clamp(0, 999) : index;
}

extension BookMetadata on MediaItem {
  /// Only the extension is used. Server paths are never used as local paths,
  /// request targets or filenames.
  BookFormat? get bookFormat {
    if (kind != MediaKind.book) return null;
    final path = raw?['Path'] ?? raw?['Container'];
    if (path is! String) return null;
    return BookFormat.values.asNameMap()[path.split('.').last.toLowerCase()];
  }

  String get bookInfo {
    final format = bookFormat;
    return [
      format?.name.toUpperCase() ?? t.common.mediaKind.book,
      if (format != null && format != BookFormat.epub && (durationMs ?? 0) > 0) t.books.pages(count: durationMs!),
    ].join(' · ');
  }
}
