import 'package:flutter_test/flutter_test.dart';
import 'package:plezy/models/livetv_program.dart';

void main() {
  test('renders HTML line breaks in a program summary as newlines', () {
    final program = LiveTvProgram.fromJson({
      'title': 'HTML program',
      'summary': 'First<br>second<br/>third<br />fourth',
    });

    expect(program.summary, 'First\nsecond\nthird\nfourth');
  });
}
