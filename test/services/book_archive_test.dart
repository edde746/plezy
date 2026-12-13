import 'dart:convert';
import 'dart:io';
import 'dart:typed_data';

import 'package:plezy/utils/media_server_http_client.dart';

import 'package:archive/archive.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:plezy/media/book.dart';
import 'package:plezy/services/books/book_archive.dart';

class _Remote implements BookRangeClient {
  _Remote(this.data);
  final Uint8List data;
  final requests = <int?>[];
  int sizeChange = 0;
  @override
  Future<MediaByteRange?> readBookRange(
    String itemId, {
    int? start,
    required int length,
    required AbortController abort,
  }) async {
    requests.add(start);
    final offset = start ?? (data.length - length).clamp(0, data.length);
    final bytes = data.sublist(offset, start == null ? null : offset + length);
    return (bytes: bytes, total: data.length + sizeChange);
  }
}

void main() {
  late Directory dir;
  late String path;
  setUp(() async {
    dir = await Directory.systemTemp.createTemp('book-archive-');
    path = '${dir.path}/book';
  });
  tearDown(() => dir.delete(recursive: true));

  Future<BookArchive> open(Map<String, String> entries) async {
    final zip = Archive();
    for (final entry in entries.entries) {
      zip.addFile(ArchiveFile.bytes(entry.key, utf8.encode(entry.value)));
    }
    await File(path).writeAsBytes(ZipEncoder().encode(zip));
    return BookArchive.open(path);
  }

  test('CBZ uses natural ordering, ignores hidden and unsafe paths and reads pages lazily', () async {
    final book = await open({
      'chapter/10.jpg': 'last',
      'chapter/2.JPG': 'first',
      'ComicInfo.xml': 'metadata',
      '__MACOSX/cover.jpg': 'hidden',
      '../outside.jpg': 'escape',
      '/absolute.png': 'absolute',
      'a/../../escape.png': 'escape',
      '.hidden.jpg': 'hidden',
    });
    expect(book.format, BookFormat.cbz);
    expect(book.pages, hasLength(2));
    expect(utf8.decode(await book.pages.first.readImage(path)), 'first');
    expect(utf8.decode(await book.pages.last.readImage(path)), 'last');
    expect(dir.listSync(), hasLength(1));
  });

  test('remote comics index a suffix and fetch only requested entries in natural order', () async {
    final zip = Archive();
    zip.addFile(ArchiveFile.bytes('large.bin', Uint8List(200000))..compression = CompressionType.none);
    zip.addFile(ArchiveFile.bytes('10.jpg', utf8.encode('last')));
    zip.addFile(ArchiveFile.bytes('../ignored.jpg', utf8.encode('hidden')));
    zip.addFile(ArchiveFile.bytes('2.jpg', utf8.encode('first')));
    final remote = _Remote(Uint8List.fromList(ZipEncoder().encode(zip)));
    final book = await RemoteComic.open(remote, 'comic', AbortController());
    expect(book?.pages, hasLength(2));
    expect(remote.requests, [null]);
    expect(utf8.decode(await book!.readImage(0)), 'first');
    expect(utf8.decode(await book.readImage(1)), 'last');
    expect(remote.requests[1], greaterThan(200000));
    expect(remote.requests[1], greaterThan(remote.requests[2]!));
    remote.sizeChange++;
    await expectLater(book.readImage(0), throwsFormatException);
  });

  const base = {
    'META-INF/container.xml': '<container><rootfiles><rootfile full-path="src/index.opf"/></rootfiles></container>',
    'src/index.opf':
        '<package><manifest><item id="first" href="text/one.xhtml"/><item id="second" href="two.xhtml"/></manifest>'
        '<spine><itemref idref="second"/><itemref idref="first"/></spine></package>',
    'src/two.xhtml': '<html><body><h1>Chapter</h1></body></html>',
  };
  test('EPUB follows the spine and only embeds local images, preserving emphasis', () async {
    final book = await open({
      ...base,
      'src/text/one.xhtml':
          '<html><body><p>Some <em>text</em>.</p><script>hidden</script><style>hidden</style>'
          '<img src="https://example.com/image.jpg"/><img src="file:///secret"/>'
          '<img src="../art/my%20image.jpg"/></body></html>',
      'src/art/my image.jpg': 'art',
    });
    expect(book.format, BookFormat.epub);
    expect(book.pages, hasLength(3));
    expect(book.pages.first.paragraphs.single.heading, isTrue);
    final spans = book.pages[1].paragraphs.single.spans;
    expect(spans.map((s) => s.text).join(), 'Some text.');
    expect(spans[1].italic, isTrue);
    expect(utf8.decode(await book.pages.last.readImage(path)), 'art');
  });
  test('invalid books and entity declarations are rejected', () async {
    await expectLater(open({'readme.txt': 'empty'}), throwsFormatException);
    await expectLater(
      open({...base, 'src/text/one.xhtml': '<!DOCTYPE x [<!ENTITY x "x">]><body>&x;</body>'}),
      throwsFormatException,
    );
  });
}
