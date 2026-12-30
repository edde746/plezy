import 'package:flutter_test/flutter_test.dart';
import 'package:plezy/utils/html_text.dart';

void main() {
  group('htmlToPlainText', () {
    test('converts every supported HTML line break to a newline', () {
      expect(htmlToPlainText('First<br>second<br/>third<br />fourth<BR>fifth'), 'First\nsecond\nthird\nfourth\nfifth');
    });

    test('strips inline tags and decodes entities after tag handling', () {
      expect(
        htmlToPlainText('<i>A &quot;title&quot;</i><br />B &lt; C &gt; D&nbsp;&#39;x&#39;'),
        'A "title"\nB < C > D \'x\'',
      );
    });

    test('returns null when no display text remains', () {
      expect(htmlToPlainText('<b></b>'), isNull);
      expect(htmlToPlainText(''), isNull);
      expect(htmlToPlainText(null), isNull);
    });
  });

  group('htmlLineBreaksToNewlines', () {
    test('converts the line-break variants and leaves normal text untouched', () {
      expect(htmlLineBreaksToNewlines('One<br>two<br/>three<br />four'), 'One\ntwo\nthree\nfour');
      expect(htmlLineBreaksToNewlines('Plain < C > text'), 'Plain < C > text');
      expect(htmlLineBreaksToNewlines(null), isNull);
    });
  });
}
