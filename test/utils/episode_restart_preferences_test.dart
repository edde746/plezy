import 'package:flutter_test/flutter_test.dart';
import 'package:plezy/media/media_kind.dart';
import 'package:plezy/services/settings_service.dart';
import 'package:plezy/utils/episode_restart_preferences.dart';

import '../test_helpers/media_items.dart';
import '../test_helpers/prefs.dart';

void main() {
  late SettingsService settings;
  setUp(() async {
    resetSharedPreferencesForTest();
    SettingsService.resetForTesting();
    settings = await SettingsService.getInstance();
  });

  final episode = testMediaItem(
    kind: MediaKind.episode,
    serverId: 'server',
    grandparentId: 'show',
    parentId: 'season',
    libraryId: 'kids',
    viewOffsetMs: 120000,
  );

  test('show opt-in follows episodes across seasons, even for a download without a library', () async {
    final show = testMediaItem(kind: MediaKind.show, serverId: 'server', id: 'show');
    final prefs = EpisodeRestartPreferences.forItem(show, 'child')!;
    expect(prefs.enabled(settings), isFalse);
    expect(prefs.library, isNull);
    await settings.write(prefs.show!, true);

    final download = episode.copyWith(id: 'other', parentId: 'season2', libraryId: null);
    expect(EpisodeRestartPreferences.forItem(download, 'child')!.enabled(settings), isTrue);
    expect(EpisodeRestartPreferences.forItem(episode, 'adult')!.enabled(settings), isFalse);
    expect(EpisodeRestartPreferences.forItem(episode.copyWith(serverId: 'other'), 'child')!.enabled(settings), isFalse);
    expect(
      EpisodeRestartPreferences.forItem(episode.copyWith(grandparentId: 'other'), 'child')!.enabled(settings),
      isFalse,
    );
    expect(download.viewOffsetMs, 120000);
  });

  test('a library applies across shows and turning it off preserves the show setting', () async {
    final season = testMediaItem(kind: MediaKind.season, serverId: 'server', parentId: 'show', libraryId: 'kids');
    final prefs = EpisodeRestartPreferences.forItem(season, 'child')!;
    final same = EpisodeRestartPreferences.forItem(episode, 'child')!;
    final other = EpisodeRestartPreferences.forItem(episode.copyWith(grandparentId: 'other'), 'child')!;
    await settings.write(prefs.library!, true);
    expect(same.enabled(settings), isTrue);
    expect(other.enabled(settings), isTrue);
    expect(
      EpisodeRestartPreferences.forItem(episode.copyWith(libraryId: 'other'), 'child')!.enabled(settings),
      isFalse,
    );
    await settings.write(prefs.show!, true);
    await settings.write(prefs.library!, false);
    expect(same.enabled(settings), isTrue);
    expect(other.enabled(settings), isFalse);
    await settings.write(prefs.show!, false);
    expect(same.enabled(settings), isFalse);
  });

  test('movies and missing identities never create global restart settings', () {
    final movie = testMediaItem(kind: MediaKind.movie, serverId: 'server', libraryId: 'kids');
    expect(EpisodeRestartPreferences.forItem(movie, 'child'), isNull);
    expect(EpisodeRestartPreferences.forItem(episode, null), isNull);
    expect(EpisodeRestartPreferences.forItem(episode, ' '), isNull);
    expect(EpisodeRestartPreferences.forItem(episode.copyWith(serverId: ''), 'child'), isNull);
    expect(EpisodeRestartPreferences.forItem(episode.copyWith(grandparentId: null, libraryId: ''), 'child'), isNull);
    expect(EpisodeRestartPreferences.forItem(episode.copyWith(grandparentId: null), 'child')!.show, isNull);
  });
}
