import 'dart:convert';
import 'dart:isolate';
import 'dart:typed_data';

import 'package:archive/archive.dart';
import 'package:collection/collection.dart';
import 'package:path/path.dart' as p;
import 'package:xml/xml.dart';

import '../../media/book.dart';
import '../../utils/media_server_http_client.dart' show AbortController;

typedef BookSpan = ({String text, bool bold, bool italic});
typedef BookParagraph = ({bool heading, List<BookSpan> spans});

/// Archives stay on disk. Only the index, reflowable text and the requested
/// image cross the isolate boundary. Never extract a server-supplied path.
class BookArchive {
  final BookFormat format;
  final List<BookPage> pages;
  BookArchive._(this.format, this.pages);

  static Future<BookArchive> open(String path) => Isolate.run(() {
    final input = InputFileStream(path);
    try {
      final entries = <String, ZipFileHeader>{};
      final directory = ZipDirectory();
      var count = 0;
      for (final entry in directory.headers(input, files: false)) {
        if (++count > 10000 || directory.centralDirectorySize > 16 * 1024 * 1024) {
          throw const FormatException('Archive index too large');
        }
        final name = _safeName(entry);
        if (name != null) entries[name] = entry;
      }
      final container = entries['META-INF/container.xml'];
      if (container != null) {
        final pages = _Epub(input, entries).read(container);
        if (pages.isEmpty) throw const FormatException('Empty EPUB');
        return BookArchive._(BookFormat.epub, pages);
      }
      final images = entries.keys.where(_isImage).toList()..sort(compareNatural);
      if (images.isEmpty) throw const FormatException('No readable images');
      return BookArchive._(BookFormat.cbz, [for (final name in images) BookPage.image(entries[name]!)]);
    } finally {
      input.closeSync();
    }
  });
}

class BookPage {
  final ZipFileHeader? _image;
  final List<BookParagraph> paragraphs;
  BookPage.image(this._image) : paragraphs = const [];
  BookPage.text(this.paragraphs) : _image = null;

  bool get isImage => _image != null;

  Future<Uint8List> readImage(String path) {
    final header = _image!;
    return Isolate.run(() {
      final input = InputFileStream(path);
      try {
        return _read(input, header, 32 * 1024 * 1024);
      } finally {
        input.closeSync();
      }
    });
  }
}

String? _safeName(ZipFileHeader entry) {
  final name = entry.filename.replaceAll('\\', '/');
  if (name.endsWith('/') || name.startsWith('/') || name.split('/').any((s) => s.startsWith('.') || s == '__MACOSX')) {
    return null;
  }
  return name;
}

/// A conventional single-disk CBZ has a small central directory at the end.
/// Only that index and the current page slices cross the network. ZIP64,
/// unusual layouts and servers without Range fall back to the file reader.
class RemoteComic {
  RemoteComic._(this.client, this.id, this.abort, this.total, this.pages);
  final BookRangeClient client;
  final String id;
  final AbortController abort;
  final int total;
  final List<({ZipFileHeader header, int length})> pages;

  static Future<RemoteComic?> open(BookRangeClient client, String id, AbortController abort) async {
    const tailLength = 128 * 1024;
    final tail = await client.readBookRange(id, length: tailLength, abort: abort);
    if (tail == null) return null;
    abort.throwIfAborted();
    if (tail.total > 512 * 1024 * 1024) throw const FormatException('Book too large');
    final bytes = tail.bytes;
    final total = tail.total;
    final pages = await Isolate.run(() => _index(bytes, total));
    if (pages == null) return null;
    return RemoteComic._(client, id, abort, total, pages);
  }

  static List<({ZipFileHeader header, int length})>? _index(Uint8List bytes, int total) {
    final data = ByteData.sublistView(bytes);
    int word(int pos) => data.getUint32(pos, Endian.little);
    final base = total - bytes.length;
    for (int pos = bytes.length - 22; pos >= 0; pos--) {
      if (word(pos) != ZipDirectory.eocdSignature ||
          pos + 22 + data.getUint16(pos + 20, Endian.little) != bytes.length) {
        continue;
      }
      final size = word(pos + 12);
      final offset = word(pos + 16);
      final count = data.getUint16(pos + 10, Endian.little);
      if (word(pos + 4) != 0 || count == 0 || count > 10000 || offset < base || offset + size != base + pos) {
        return null;
      }
      // Relocate only the directory pointer to the in-memory suffix. The
      // local header offsets deliberately remain absolute server positions.
      data.setUint32(pos + 16, offset - base, Endian.little);
      final headers = ZipDirectory().headers(InputMemoryStream(bytes), files: false).take(count + 1).toList();
      if (headers.length != count) return null;
      headers.sort((a, b) => a.localHeaderOffset.compareTo(b.localHeaderOffset));
      final images = <String, ({ZipFileHeader header, int length})>{};
      for (final (i, header) in headers.indexed) {
        final name = _safeName(header);
        if (name == 'META-INF/container.xml') return null;
        if (name == null || !_isImage(name)) continue;
        final end = i + 1 == headers.length ? offset : headers[i + 1].localHeaderOffset;
        final length = end - header.localHeaderOffset;
        if (length < 30 + header.compressedSize ||
            length > 32 * 1024 * 1024 + 131100 ||
            header.localHeaderOffset < 0 ||
            end > offset) {
          return null;
        }
        images[name] = (header: header, length: length);
      }
      if (images.isEmpty) return null;
      final names = images.keys.toList()..sort(compareNatural);
      return [for (final name in names) images[name]!];
    }
    return null;
  }

  Future<Uint8List> readImage(int index) async {
    final (:header, :length) = pages[index];
    abort.throwIfAborted();
    final block = await client.readBookRange(id, start: header.localHeaderOffset, length: length, abort: abort);
    abort.throwIfAborted();
    if (block == null || block.total != total) throw const FormatException('Invalid comic range');
    final bytes = block.bytes;
    return Isolate.run(() => _read(InputMemoryStream(bytes), header, 32 * 1024 * 1024, local: true));
  }
}

bool _isImage(String name) =>
    const {'.jpg', '.jpeg', '.png', '.webp', '.gif', '.bmp', '.avif'}.contains(p.posix.extension(name).toLowerCase());

Uint8List _read(InputStream input, ZipFileHeader header, int limit, {bool local = false}) {
  void check(int size, int compressed, int method, int flags) {
    if (size <= 0 ||
        size > limit ||
        compressed <= 0 ||
        compressed > limit ||
        (method != 0 && method != 8) ||
        (flags & 1) != 0) {
      throw const FormatException('Invalid or unsupported archive entry');
    }
  }

  check(header.uncompressedSize, header.compressedSize, header.compressionMethod, header.generalPurposeBitFlag);
  input.setPosition(local ? 0 : header.localHeaderOffset);
  final entry = ZipFile(header)..read(input, verify: true);
  // A local header may disagree with the directory. Enforce both and
  // let the decoder enforce the declared output size during inflation.
  if (entry.compressionMethod != CompressionType.none && entry.compressionMethod != CompressionType.deflate) {
    throw const FormatException('Unsupported compression');
  }
  check(entry.uncompressedSize, entry.compressedSize, header.compressionMethod, entry.flags);
  return entry.getStream().toUint8List();
}

/// Render an inert subset of EPUB XHTML. The OPF spine defines reading order.
/// Links, scripts, CSS, external resources and embedded objects have no loader.
class _Epub {
  _Epub(this.input, this.entries);
  final InputFileStream input;
  final Map<String, ZipFileHeader> entries;
  final pages = <BookPage>[];
  int _remaining = 16 * 1024 * 1024;
  int _nodes = 0;
  var _paragraphs = <BookParagraph>[];
  var _spans = <BookSpan>[];
  int _length = 0;

  XmlDocument _xml(ZipFileHeader header) {
    final bytes = _read(input, header, 2 * 1024 * 1024);
    _remaining -= bytes.length;
    if (_remaining < 0) throw const FormatException('EPUB text too large');
    final source = utf8.decode(bytes);
    if (source.contains('<!ENTITY')) throw const FormatException('Unsupported entity declaration');
    return XmlDocument.parse(source.replaceAll('&nbsp;', '&#160;'));
  }

  String? _resolve(String base, String? ref) {
    if (ref == null) return null;
    final uri = Uri.tryParse(ref);
    if (uri == null || uri.hasScheme || uri.hasAuthority || uri.hasAbsolutePath || uri.path.isEmpty) return null;
    final name = p.posix.normalize(p.posix.join(p.posix.dirname(base), Uri.decodeComponent(uri.path)));
    return entries.containsKey(name) ? name : null;
  }

  List<BookPage> read(ZipFileHeader container) {
    final root = _xml(container).findAllElements('rootfile').firstOrNull;
    final opf = _resolve('', root?.getAttribute('full-path'));
    if (opf == null) throw const FormatException('Missing EPUB package');
    final package = _xml(entries[opf]!);
    final manifest = <String, String>{};
    for (final item in package.findAllElements('item')) {
      final name = _resolve(opf, item.getAttribute('href'));
      final id = item.getAttribute('id');
      if (name != null && id != null) manifest[id] = name;
    }
    for (final ref in package.findAllElements('itemref')) {
      if (ref.getAttribute('linear') == 'no') continue;
      final name = manifest[ref.getAttribute('idref')];
      if (name == null) continue;
      if (_isImage(name)) {
        _add(BookPage.image(entries[name]!));
        continue;
      }
      final doc = _xml(entries[name]!);
      final body = doc.findAllElements('body').firstOrNull;
      if (body != null) _walk(body, name, 0);
      _finishPage();
    }
    return pages;
  }

  void _add(BookPage page) {
    if (pages.length >= 10000) throw const FormatException('Too many pages');
    pages.add(page);
  }

  void _finishParagraph({bool heading = false}) {
    if (_spans.isEmpty) return;
    if (_spans.any((span) => span.text.trim().isNotEmpty)) {
      _paragraphs.add((heading: heading, spans: _spans));
    }
    _spans = [];
  }

  void _finishPage() {
    _finishParagraph();
    if (_paragraphs.isNotEmpty) _add(BookPage.text(_paragraphs));
    _paragraphs = [];
    _length = 0;
  }

  void _walk(XmlNode node, String name, int depth, {bool bold = false, bool italic = false}) {
    if (++_nodes > 250000 || depth > 80) throw const FormatException('EPUB too complex');
    if (node is XmlText) {
      final text = node.value.replaceAll(RegExp(r'\s+'), ' ');
      if (_spans.isEmpty && text.trim().isEmpty) return;
      _length += text.length;
      _spans.add((text: text, bold: bold, italic: italic));
      return;
    }
    if (node is! XmlElement) return;
    final tag = node.name.local.toLowerCase();
    if (const {'script', 'style', 'iframe', 'object', 'embed', 'audio', 'video', 'noscript'}.contains(tag) ||
        node.getAttribute('hidden') != null) {
      return;
    }
    if (tag == 'img' || tag == 'image') {
      final image = _resolve(
        name,
        node.getAttribute('src') ?? node.getAttribute('href') ?? node.getAttribute('xlink:href'),
      );
      if (image != null && _isImage(image)) {
        _finishPage();
        _add(BookPage.image(entries[image]!));
      }
      return;
    }
    final heading = const {'h1', 'h2', 'h3', 'h4', 'h5', 'h6'}.contains(tag);
    final block = heading || const {'p', 'div', 'li', 'section', 'blockquote', 'br', 'tr', 'pre'}.contains(tag);
    if (block) {
      _finishParagraph();
      if (_length >= 1600 || _paragraphs.length >= 18) _finishPage();
    }
    for (final child in node.children) {
      _walk(
        child,
        name,
        depth + 1,
        bold: bold || tag == 'b' || tag == 'strong',
        italic: italic || tag == 'i' || tag == 'em',
      );
    }
    if (block) _finishParagraph(heading: heading);
  }
}
