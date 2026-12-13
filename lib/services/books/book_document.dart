import 'dart:async';
import 'dart:collection';
import 'dart:io';
import 'dart:math' as math;
import 'dart:ui' as ui;

import 'package:path/path.dart' as p;
import 'package:path_provider/path_provider.dart';
import 'package:pdfrx/pdfrx.dart';

import '../../media/book.dart';
import '../../utils/media_server_http_client.dart';
import '../device_performance.dart';
import 'book_archive.dart';

/// Owns either a range-backed comic or a private temporary file. Neither local
/// file names nor the parser are selected from untrusted server paths.
class BookDocument {
  BookDocument._(this._file, this._archive, this._pdf, [this._remote]);

  final RemoteComic? _remote;
  final File? _file;
  // A fling across hundreds of thumbnails must not enqueue hundreds of
  // image decoders or range requests. Drop stale requests before doing I/O.
  final _queue = Queue<Completer<void>>();
  int _rendering = 0;
  Completer<void>? _closing;
  // The PageView owns its visible and neighboring images. Keep at most
  // two evicted pages for quick reversals. Ownership moves, without copying
  // pixels, and never crosses document or profile boundaries.
  final _recent = <int, ui.Image>{};

  ui.Image? takePage(int index) => _recent.remove(index);

  void releasePage(int index, ui.Image image) {
    const budget = 24 * 1024 * 1024;
    int bytes(ui.Image page) => page.width * page.height * 4;
    if (_closing != null || DevicePerformance.isLowEndHardware || bytes(image) > budget) {
      image.dispose();
      return;
    }
    _recent.remove(index)?.dispose();
    if (_recent.length == 2) _recent.remove(_recent.keys.first)?.dispose();
    if (_recent.isNotEmpty && bytes(_recent.values.first) + bytes(image) > budget) clearPageCache();
    _recent[index] = image;
  }

  void clearPageCache() {
    for (final image in _recent.values) {
      image.dispose();
    }
    _recent.clear();
  }

  final BookArchive? _archive;
  final PdfDocument? _pdf;

  BookFormat get format => _remote != null ? BookFormat.cbz : _archive?.format ?? BookFormat.pdf;
  int get length => _remote?.pages.length ?? _archive?.pages.length ?? _pdf!.pages.length;
  List<BookParagraph>? textAt(int index) {
    final page = _archive?.pages[index];
    return page == null || page.isImage ? null : page.paragraphs;
  }

  static Future<BookDocument> open(
    BookClient client,
    String id,
    AbortController abort,
    void Function(int, int?) onProgress, {
    BookFormat? format,
  }) async {
    if (format == BookFormat.cbz && client is BookRangeClient) {
      final comic = await RemoteComic.open(client as BookRangeClient, id, abort);
      if (comic != null) return BookDocument._(null, null, null, comic);
    }
    abort.throwIfAborted();
    final dir = await (await getApplicationCacheDirectory()).createTemp('reader-');
    final file = File(p.join(dir.path, 'book'));
    PdfDocument? pdf;
    try {
      abort.throwIfAborted();
      await client.downloadBook(id, file.path, abort: abort, onProgress: onProgress);
      abort.throwIfAborted();
      final magic = String.fromCharCodes(
        await file.openRead(0, 5).fold<List<int>>([], (bytes, data) => bytes..addAll(data)),
      );
      BookArchive? archive;
      if (magic == '%PDF-') {
        await pdfrxFlutterInitialize();
        pdf = await PdfDocument.openFile(file.path);
        if (pdf.pages.isEmpty || pdf.pages.length > 10000) throw const FormatException('Invalid page count');
      } else if (magic.startsWith('PK')) {
        archive = await BookArchive.open(file.path);
      } else {
        throw UnsupportedError('Unsupported book');
      }
      abort.throwIfAborted();
      return BookDocument._(file, archive, pdf);
    } catch (_) {
      await _release(dir, pdf);
      rethrow;
    }
  }

  // Decode only visible pages, with a ceiling on both the source and output
  // dimensions. The caller owns the returned image.
  Future<ui.Image> render(int index, {bool thumbnail = false, bool Function()? stillVisible}) async {
    if (_closing != null) throw StateError('Closed book');
    if (_rendering >= 3) {
      final ready = Completer<void>();
      if (thumbnail) {
        _queue.addLast(ready);
      } else {
        _queue.addFirst(ready);
      }
      await ready.future;
    } else {
      _rendering++;
    }
    try {
      if (_closing != null || stillVisible?.call() == false) throw StateError('Page no longer visible');
      return await _render(index, thumbnail ? 288 : 2560);
    } finally {
      if (_queue.isNotEmpty) {
        _queue.removeFirst().complete();
      } else if (--_rendering == 0) {
        _closing?.complete();
      }
    }
  }

  Future<ui.Image> _render(int index, int longest) async {
    final pdf = _pdf;
    if (pdf != null) {
      final page = pdf.pages[index];
      final scale = longest / math.max(page.width, page.height);
      if (!scale.isFinite || page.width <= 0 || page.height <= 0) throw const FormatException();
      final image = await page.renderForDisplay(
        fullWidth: math.max(1.0, page.width * scale),
        fullHeight: math.max(1.0, page.height * scale),
        backgroundColor: 0xffffffff,
      );
      if (image == null) throw const FormatException('Invalid page');
      return image;
    }
    final bytes = await (_remote?.readImage(index) ?? _archive!.pages[index].readImage(_file!.path));
    final buffer = await ui.ImmutableBuffer.fromUint8List(bytes);
    ui.ImageDescriptor? descriptor;
    ui.Codec? codec;
    try {
      descriptor = await ui.ImageDescriptor.encoded(buffer);
      final w = descriptor.width;
      final h = descriptor.height;
      if (w <= 0 || h <= 0 || w > 16384 || h > 16384 || w * h > 48000000) {
        throw const FormatException('Image too large');
      }
      codec = await descriptor.instantiateCodec(
        targetWidth: w >= h ? math.min(longest, w) : null,
        targetHeight: h > w ? math.min(longest, h) : null,
      );
      return (await codec.getNextFrame()).image;
    } finally {
      codec?.dispose();
      descriptor?.dispose();
      buffer.dispose();
    }
  }

  Future<void> close() async {
    if (_closing != null) return;
    _closing = Completer<void>();
    clearPageCache();
    if (_rendering > 0) await _closing!.future;
    if (_file != null) await _release(_file.parent, _pdf);
  }

  static Future<void> _release(Directory directory, PdfDocument? pdf) async {
    try {
      await pdf?.dispose();
    } finally {
      try {
        await directory.delete(recursive: true);
      } on FileSystemException {
        // The platform can evict a cache directory while the app is paused.
      }
    }
  }
}
