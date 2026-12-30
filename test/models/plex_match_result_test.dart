import 'package:flutter_test/flutter_test.dart';
import 'package:plezy/models/plex/plex_match_result.dart';

void main() {
  test('renders HTML line breaks in a match summary as newlines', () {
    final result = PlexMatchResult.fromJson({
      'guid': 'plex://movie/1',
      'name': 'HTML match',
      'summary': 'First<br>second<br/>third<br />fourth',
    });

    expect(result.summary, 'First\nsecond\nthird\nfourth');
  });
}
