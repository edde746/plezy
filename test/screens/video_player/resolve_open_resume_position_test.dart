import 'package:flutter_test/flutter_test.dart';
import 'package:plezy/screens/video_player_screen.dart';

import '../../test_helpers/media_items.dart';

/// Pins the precedence contract of [resolveOpenResumePosition] (#2303):
/// explicit request > shuffle or episode restart > offline progress >
/// server view offset.
void main() {
  test('an explicit resume without a timestamp bypasses restart defaults', () {
    final item = testMediaItem(viewOffsetMs: 120000);
    final resume = VideoPlayerScreen(metadata: item, explicitStartPolicy: true);
    expect(VideoPlayerScreen(metadata: item).useDefaultStart, isTrue);
    expect(resume.useDefaultStart, isFalse);
    expect(
      resolveOpenResumePosition(
        requested: resume.initialPosition,
        fromBeginning: resume.useDefaultStart,
        offlineOffsetMs: 60000,
        viewOffsetMs: item.viewOffsetMs,
      ),
      const Duration(minutes: 1),
    );
  });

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
