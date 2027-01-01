import 'package:drift/native.dart';
import 'package:flutter/material.dart';
import 'package:flutter/semantics.dart';
import 'package:flutter_svg/flutter_svg.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:plezy/database/app_database.dart';
import 'package:plezy/i18n/strings.g.dart';
import 'package:plezy/media/media_backend.dart';
import 'package:plezy/media/media_kind.dart';
import 'package:plezy/media/media_item.dart';
import 'package:plezy/media/media_part.dart';
import 'package:plezy/media/media_rating.dart';
import 'package:plezy/media/media_stream.dart';
import 'package:plezy/media/media_version.dart';
import 'package:plezy/providers/download_provider.dart';
import 'package:plezy/services/download_manager_service.dart';
import 'package:plezy/services/download_storage_service.dart';
import 'package:plezy/services/jellyfin_api_cache.dart';
import 'package:plezy/services/plex_api_cache.dart';
import 'package:plezy/services/settings_service.dart';
import 'package:plezy/theme/mono_theme.dart';
import 'package:plezy/utils/formatters.dart';
import 'package:plezy/utils/platform_detector.dart';
import 'package:plezy/widgets/collapsible_text.dart';
import 'package:plezy/widgets/episode_card.dart';
import 'package:plezy/widgets/media_progress_bar.dart';
import 'package:plezy/widgets/media_rating_badge.dart';
import 'package:provider/provider.dart';

import '../test_helpers/media_items.dart';
import '../test_helpers/prefs.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  setUp(() async {
    resetSharedPreferencesForTest();
    SettingsService.resetForTesting();
    TvDetectionService.debugSetAppleTVOverride(false);
    LocaleSettings.setLocaleSync(AppLocale.en);
    await SettingsService.getInstance();
  });

  tearDown(() {
    TvDetectionService.debugSetAppleTVOverride(null);
  });

  testWidgets('overflowing summary stays in card semantics without an Expand label', (tester) async {
    final semantics = tester.ensureSemantics();
    const summary =
        'The expedition follows a careful team through an unfamiliar landscape while each discovery changes their plans.';
    final episode = testMediaItem(
      id: 'semantic_episode',
      backend: MediaBackend.jellyfin,
      kind: MediaKind.episode,
      title: 'A Difficult Crossing',
      index: 3,
      summary: summary,
      durationMs: 42 * 60 * 1000,
    );

    await _pumpEpisodeCard(tester, episode);

    final summaryText = tester.widget<Text>(
      find.descendant(of: find.byType(CollapsibleText), matching: find.byType(Text)).first,
    );
    expect(summaryText.textSpan, isNotNull);
    expect(summaryText.textSpan!.toPlainText(), isNot(summary));

    final semanticNodes = <SemanticsNode>[];
    void collectSemantics(SemanticsNode node) {
      semanticNodes.add(node);
      node.visitChildren((child) {
        collectSemantics(child);
        return true;
      });
    }

    collectSemantics(tester.binding.renderViews.single.owner!.semanticsOwner!.rootSemanticsNode!);
    final cardSemantics = semanticNodes.singleWhere((node) => node.label.contains('A Difficult Crossing'));
    expect(cardSemantics.label, contains('The expedition follows a careful team'));
    expect(cardSemantics.label, isNot(contains('Expand')));
    expect(cardSemantics.getSemanticsData().hasAction(SemanticsAction.tap), isTrue);
    semantics.dispose();
  });

  testWidgets('shows file size alongside media quality labels', (tester) async {
    final episode = testMediaItem(
      id: 'sized_episode',
      backend: MediaBackend.plex,
      kind: MediaKind.episode,
      title: 'A Large Episode',
      index: 4,
      durationMs: 52 * 60 * 1000,
      mediaVersions: const [
        MediaVersion(
          id: 'source',
          videoResolution: '1080',
          parts: [
            MediaPart(
              id: 'part-1',
              sizeBytes: 1536 * 1024 * 1024,
              streams: [
                MediaStream(id: 'audio', kind: MediaStreamKind.audio, codec: 'eac3', channels: 6, selected: true),
              ],
            ),
          ],
        ),
      ],
    );

    await _pumpEpisodeCard(tester, episode);

    final metadataWrap = find.ancestor(of: find.text('1.50 GB'), matching: find.byType(Wrap));
    expect(metadataWrap, findsOneWidget);
    expect(find.descendant(of: metadataWrap, matching: find.text('EAC3 5.1')), findsOneWidget);
  });

  testWidgets('downloaded episode shows the resume progress bar', (tester) async {
    final episode = testMediaItem(
      id: 'resumable_episode',
      backend: MediaBackend.plex,
      kind: MediaKind.episode,
      title: 'Halfway There',
      index: 5,
      durationMs: 40 * 60 * 1000,
      viewOffsetMs: 20 * 60 * 1000,
    );

    await _pumpEpisodeCard(tester, episode);

    expect(find.byType(MediaProgressBar), findsOneWidget);
  });

  testWidgets('renders attributed episode ratings with labels and semantics alongside metadata', (tester) async {
    final semantics = tester.ensureSemantics();
    final episode = testMediaItem(
      id: 'rated_episode',
      backend: MediaBackend.plex,
      kind: MediaKind.episode,
      title: 'Ozymandias',
      index: 14,
      durationMs: 47 * 60 * 1000,
      originallyAvailableAt: '2013-09-15',
      rating: 9.9,
      ratings: const [
        MediaRatingSource(source: 'imdb', value: 9.9),
        MediaRatingSource(source: 'tmdb', value: 9.6),
      ],
    );

    await _pumpEpisodeCard(tester, episode);

    final badgesFinder = find.byType(InlineRatingBadges);
    expect(badgesFinder, findsOneWidget);
    expect(find.descendant(of: badgesFinder, matching: find.text('9.9')), findsOneWidget);
    expect(find.descendant(of: badgesFinder, matching: find.text('96%')), findsOneWidget);
    expect(find.descendant(of: badgesFinder, matching: find.byType(SvgPicture)), findsNWidgets(2));
    expect(find.text('47:00'), findsOneWidget);
    expect(find.text(formatFullDate('2013-09-15')), findsOneWidget);
    expect(find.text('•'), findsNWidgets(2));

    final semanticNodes = <SemanticsNode>[];
    void collectSemantics(SemanticsNode node) {
      semanticNodes.add(node);
      node.visitChildren((child) {
        collectSemantics(child);
        return true;
      });
    }

    collectSemantics(tester.binding.renderViews.single.owner!.semanticsOwner!.rootSemanticsNode!);
    final cardSemantics = semanticNodes.singleWhere((node) => node.label.contains('Ozymandias'));
    expect(cardSemantics.label, contains('${t.common.ratingSource.imdb} 9.9, ${t.common.ratingSource.tmdb} 96%'));
    semantics.dispose();
  });

  testWidgets('omits rating badges and extra separators when episode has no ratings', (tester) async {
    final episode = testMediaItem(
      id: 'unrated_episode',
      backend: MediaBackend.plex,
      kind: MediaKind.episode,
      title: 'Pilot',
      index: 1,
      durationMs: 45 * 60 * 1000,
      originallyAvailableAt: '2024-01-10',
    );

    await _pumpEpisodeCard(tester, episode);

    expect(find.byType(InlineRatingBadges), findsNothing);
    expect(find.byType(SvgPicture), findsNothing);
    expect(find.text('45:00'), findsOneWidget);
    expect(find.text(formatFullDate('2024-01-10')), findsOneWidget);
    // Only the single separator between duration and air date.
    expect(find.text('•'), findsOneWidget);
  });

  testWidgets('renders both server ratings and personal userRating cleanly without collision', (tester) async {
    final episode = testMediaItem(
      id: 'both_ratings_episode',
      backend: MediaBackend.plex,
      kind: MediaKind.episode,
      title: 'Season Finale',
      index: 10,
      durationMs: 55 * 60 * 1000,
      originallyAvailableAt: '2024-05-20',
      rating: 8.7,
      ratings: const [
        MediaRatingSource(source: 'imdb', value: 8.7),
        MediaRatingSource(source: 'tmdb', value: 8.4),
      ],
      userRating: 9.0, // 4.5 / 5 stars
    );

    await _pumpEpisodeCard(tester, episode, width: 300);

    final badgesFinder = find.byType(InlineRatingBadges);
    expect(badgesFinder, findsOneWidget);
    expect(find.descendant(of: badgesFinder, matching: find.text('8.7')), findsOneWidget);
    expect(find.descendant(of: badgesFinder, matching: find.text('84%')), findsOneWidget);
    expect(find.text('4.5'), findsOneWidget);
    // Separators: duration • air date • server ratings • userRating.
    expect(find.text('•'), findsNWidgets(3));
    expect(tester.takeException(), isNull);
  });

  testWidgets('wraps multiple episode rating badges cleanly on narrow widths without overflow', (tester) async {
    final episode = testMediaItem(
      id: 'many_ratings_episode',
      backend: MediaBackend.plex,
      kind: MediaKind.episode,
      title: 'Crowded Metadata',
      index: 12,
      durationMs: 62 * 60 * 1000,
      originallyAvailableAt: '2024-11-30',
      ratings: const [
        MediaRatingSource(source: 'imdb', value: 9.1),
        MediaRatingSource(source: 'tmdb', value: 8.8),
        MediaRatingSource(source: 'rottenTomatoesCritic', value: 9.5),
        MediaRatingSource(source: 'rottenTomatoesAudience', value: 9.0),
      ],
      userRating: 10.0,
    );

    await _pumpEpisodeCard(tester, episode, width: 280);

    final badgesFinder = find.byType(InlineRatingBadges);
    expect(badgesFinder, findsOneWidget);
    expect(find.descendant(of: badgesFinder, matching: find.byType(SvgPicture)), findsNWidgets(4));
    expect(find.text('5'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });
}

Future<void> _pumpEpisodeCard(WidgetTester tester, MediaItem episode, {double width = 360}) async {
  final db = AppDatabase.forTesting(NativeDatabase.memory());
  PlexApiCache.initialize(db);
  JellyfinApiCache.initialize(db);
  final downloadManager = DownloadManagerService(
    database: db,
    storageService: DownloadStorageService.instance,
    clientResolver: (serverId, {clientScopeId}) => null,
  );
  downloadManager.recoveryFuture = Future<void>.value();
  final downloadProvider = DownloadProvider.forTesting(downloadManager: downloadManager, database: db);
  await downloadProvider.ensureInitialized();
  addTearDown(() async {
    downloadProvider.dispose();
    downloadManager.dispose();
    await db.close();
  });

  await tester.pumpWidget(
    TranslationProvider(
      child: ChangeNotifierProvider<DownloadProvider>.value(
        value: downloadProvider,
        child: MaterialApp(
          theme: monoTheme(MonoPalette.dark),
          home: Scaffold(
            body: SizedBox(
              width: width,
              child: EpisodeCard(episode: episode, isOffline: true, onTap: () {}),
            ),
          ),
        ),
      ),
    ),
  );
  await tester.pump();
}
