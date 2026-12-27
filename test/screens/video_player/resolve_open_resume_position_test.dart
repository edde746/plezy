import 'package:flutter_test/flutter_test.dart';
import 'package:plezy/screens/video_player_screen.dart';

/// Pins the precedence contract of [resolveOpenResumePosition] (#2303):
/// explicit request > shuffle or episode restart > offline progress >
/// server view offset.
void main() {
  group('resolveOpenResumePosition', () {
    test('explicit request wins over every other source', () {
      expect(
        resolveOpenResumePosition(
          requested: const Duration(minutes: 7),
          fromBeginning: true,
          offlineOffsetMs: 60_000,
          viewOffsetMs: 120_000,
        ),
        const Duration(minutes: 7),
      );
    });

    test('starting from the beginning overrides both local and server offsets', () {
      expect(
        resolveOpenResumePosition(fromBeginning: true, offlineOffsetMs: 60_000, viewOffsetMs: 120_000),
        Duration.zero,
      );
    });

    test('offline progress beats the server view offset', () {
      expect(resolveOpenResumePosition(offlineOffsetMs: 60_000, viewOffsetMs: 120_000), const Duration(minutes: 1));
    });

    test('falls back to the server view offset', () {
      expect(resolveOpenResumePosition(viewOffsetMs: 120_000), const Duration(minutes: 2));
    });

    test('returns null when nothing is known', () {
      expect(resolveOpenResumePosition(), isNull);
      expect(resolveOpenResumePosition(offlineOffsetMs: 0), isNull);
    });
  });
}
