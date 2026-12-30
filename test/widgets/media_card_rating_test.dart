import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:plezy/i18n/strings.g.dart';
import 'package:plezy/media/media_kind.dart';
import 'package:plezy/models/catalog/catalog_item.dart';
import 'package:plezy/services/base_shared_preferences_service.dart';
import 'package:plezy/services/settings_export_service.dart';
import 'package:plezy/services/settings_service.dart';
import 'package:plezy/theme/mono_theme.dart';
import 'package:plezy/widgets/media_card.dart';
import 'package:plezy/widgets/media_progress_bar.dart';
import 'package:plezy/widgets/setting_tile.dart';

import '../test_helpers/media_items.dart';
import '../test_helpers/prefs.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  setUpAll(() {
    LocaleSettings.setLocaleSync(AppLocale.en);
  });

  setUp(() async {
    resetSharedPreferencesForTest();
    SettingsService.resetForTesting();
    await SettingsService.getInstance();
  });

  Widget buildCard(Object item, {bool fullBleedImage = false, ViewMode viewMode = ViewMode.grid}) {
    return MaterialApp(
      theme: monoTheme(MonoPalette.dark),
      home: Scaffold(
        body: Center(
          child: SizedBox(
            width: 150,
            height: 260,
            child: MediaCard(item: item, viewModeOverride: viewMode, fullBleedImage: fullBleedImage, isOffline: true),
          ),
        ),
      ),
    );
  }

  testWidgets('hides poster rating by default', (tester) async {
    final movie = testMediaItem(title: 'Robot Dreams', rating: 7.6);
    await tester.pumpWidget(buildCard(movie));

    expect(find.byKey(const Key('poster-rating-overlay')), findsNothing);
    expect(find.text('7.6'), findsNothing);
  });

  testWidgets('shows one-decimal rating when showRatingsOnCards is enabled', (tester) async {
    await SettingsService.instance.write(SettingsService.showRatingsOnCards, true);

    final movie = testMediaItem(title: 'Robot Dreams', rating: 7.6);
    await tester.pumpWidget(buildCard(movie));
    expect(find.byKey(const Key('poster-rating-overlay')), findsOneWidget);
    expect(find.text('7.6'), findsOneWidget);

    final show = testMediaItem(id: 'show-1', kind: MediaKind.show, title: 'Signal', rating: 8.0);
    await tester.pumpWidget(buildCard(show));
    expect(find.text('8.0'), findsOneWidget);
  });

  testWidgets('rebuilds reactively when showRatingsOnCards toggles', (tester) async {
    final movie = testMediaItem(title: 'Robot Dreams', rating: 7.6);
    await tester.pumpWidget(buildCard(movie));
    expect(find.text('7.6'), findsNothing);

    await SettingsService.instance.write(SettingsService.showRatingsOnCards, true);
    await tester.pump();
    expect(find.text('7.6'), findsOneWidget);

    await SettingsService.instance.write(SettingsService.showRatingsOnCards, false);
    await tester.pump();
    expect(find.text('7.6'), findsNothing);
  });

  testWidgets('hides overlay when rating is null, non-positive, non-finite, or out of range', (tester) async {
    await SettingsService.instance.write(SettingsService.showRatingsOnCards, true);

    await tester.pumpWidget(buildCard(testMediaItem(title: 'No Rating', rating: null)));
    expect(find.byKey(const Key('poster-rating-overlay')), findsNothing);

    for (final bad in [0.0, -1.0, double.nan, double.infinity, double.negativeInfinity, 140.0]) {
      await tester.pumpWidget(buildCard(testMediaItem(id: 'bad-$bad', title: 'Bad', rating: bad)));
      expect(find.byKey(const Key('poster-rating-overlay')), findsNothing, reason: 'rating=$bad');
    }
  });

  testWidgets('hides overlay for non-video media kinds', (tester) async {
    await SettingsService.instance.write(SettingsService.showRatingsOnCards, true);

    for (final kind in [
      MediaKind.artist,
      MediaKind.album,
      MediaKind.track,
      MediaKind.collection,
      MediaKind.photo,
      MediaKind.playlist,
      MediaKind.folder,
      MediaKind.unknown,
    ]) {
      await tester.pumpWidget(buildCard(testMediaItem(id: 'item-${kind.id}', kind: kind, title: 'Item', rating: 8.5)));
      expect(find.byKey(const Key('poster-rating-overlay')), findsNothing, reason: 'should hide for $kind');
    }
  });

  testWidgets('shows rating for season, episode, and clip; shifts partially watched season above bar', (tester) async {
    await SettingsService.instance.write(SettingsService.showRatingsOnCards, true);

    for (final kind in [MediaKind.season, MediaKind.episode, MediaKind.clip]) {
      await tester.pumpWidget(buildCard(testMediaItem(id: 'ok-${kind.id}', kind: kind, title: 'Ok', rating: 8.1)));
      expect(find.byKey(const Key('poster-rating-overlay')), findsOneWidget, reason: 'kind=$kind');
    }

    final idleSeason = testMediaItem(id: 's-idle', kind: MediaKind.season, title: 'S1', rating: 8.1, leafCount: 10);
    await tester.pumpWidget(buildCard(idleSeason));
    final idleBottom = tester.getBottomRight(find.text('8.1')).dy;

    final partialSeason = testMediaItem(
      id: 's-partial',
      kind: MediaKind.season,
      title: 'S1',
      rating: 8.1,
      leafCount: 10,
      viewedLeafCount: 4,
    );
    await tester.pumpWidget(buildCard(partialSeason));
    final partialBottom = tester.getBottomRight(find.text('8.1')).dy;
    final barTop = tester.getTopLeft(find.byType(LinearProgressIndicator)).dy;

    expect(partialBottom, lessThan(idleBottom));
    expect(partialBottom, lessThanOrEqualTo(barTop));
  });

  testWidgets('shifts rating upward above an active progress bar', (tester) async {
    await SettingsService.instance.write(SettingsService.showRatingsOnCards, true);

    final idleMovie = testMediaItem(id: 'idle', title: 'Idle', rating: 7.6);
    await tester.pumpWidget(buildCard(idleMovie));
    final idleBottom = tester.getBottomRight(find.text('7.6')).dy;

    final inProgressMovie = testMediaItem(
      id: 'in-progress',
      title: 'In Progress',
      rating: 7.6,
      durationMs: 120000,
      viewOffsetMs: 30000,
    );
    await tester.pumpWidget(buildCard(inProgressMovie));
    final inProgressBottom = tester.getBottomRight(find.text('7.6')).dy;
    final barTop = tester.getTopLeft(find.byType(MediaProgressBar)).dy;

    expect(inProgressBottom, lessThan(idleBottom));
    expect(inProgressBottom, lessThanOrEqualTo(barTop));
  });

  testWidgets('suppresses overlay for captioned catalog cards and list view, shows on full-bleed catalog', (
    tester,
  ) async {
    await SettingsService.instance.write(SettingsService.showRatingsOnCards, true);

    final catalog = CatalogItem(
      source: CatalogSourceId.trakt,
      kind: MediaKind.movie,
      title: 'Catalog',
      rating: 8.4,
      ids: const CatalogItemIds(tmdb: 1),
    ).toMediaItem();

    await tester.pumpWidget(buildCard(catalog));
    expect(find.byKey(const Key('poster-rating-overlay')), findsNothing);

    await tester.pumpWidget(buildCard(catalog, fullBleedImage: true));
    expect(find.byKey(const Key('poster-rating-overlay')), findsOneWidget);
    expect(find.text('8.4'), findsOneWidget);

    final movie = testMediaItem(title: 'List Movie', rating: 7.6);
    await tester.pumpWidget(buildCard(movie, viewMode: ViewMode.list));
    expect(find.byKey(const Key('poster-rating-overlay')), findsNothing);
  });

  testWidgets('renders poster rating on full-bleed cards', (tester) async {
    await SettingsService.instance.write(SettingsService.showRatingsOnCards, true);

    final movie = testMediaItem(title: 'Full Bleed', rating: 8.7);
    await tester.pumpWidget(buildCard(movie, fullBleedImage: true));

    expect(find.byKey(const Key('poster-rating-overlay')), findsOneWidget);
    expect(find.text('8.7'), findsOneWidget);
  });

  test('showRatingsOnCards is portable and resettable', () async {
    final settings = SettingsService.instance;
    final prefs = await BaseSharedPreferencesService.sharedCache();

    await settings.write(SettingsService.showRatingsOnCards, true);
    final export = SettingsExportService.buildExportMap(prefs, currentUserUuid: 'u1');

    await settings.resetAllSettings();
    expect(settings.read(SettingsService.showRatingsOnCards), isFalse);

    await SettingsExportService.applyImportMap(export, prefs, currentUserUuid: 'u1');
    expect(settings.read(SettingsService.showRatingsOnCards), isTrue);
  });

  testWidgets('toggling SettingSwitchTile updates an offstage IndexedStack MediaCard live', (tester) async {
    await SettingsService.instance.write(SettingsService.showRatingsOnCards, true);
    final movie = testMediaItem(title: 'Robot Dreams', rating: 7.6);
    var activeTab = 0;
    late StateSetter setTab;

    await tester.pumpWidget(
      MaterialApp(
        theme: monoTheme(MonoPalette.dark),
        home: StatefulBuilder(
          builder: (context, setState) {
            setTab = setState;
            return Scaffold(
              body: IndexedStack(
                index: activeTab,
                children: [
                  Center(
                    child: SizedBox(
                      width: 150,
                      height: 260,
                      child: MediaCard(item: movie, viewModeOverride: ViewMode.grid, isOffline: true),
                    ),
                  ),
                  SettingSwitchTile(
                    pref: SettingsService.showRatingsOnCards,
                    icon: Icons.star,
                    title: 'Show Ratings on Cards',
                  ),
                ],
              ),
            );
          },
        ),
      ),
    );

    expect(find.byKey(const Key('poster-rating-overlay')), findsOneWidget);

    // Switch to settings tab, toggle off, switch back to home tab.
    setTab(() => activeTab = 1);
    await tester.pumpAndSettle();
    await tester.tap(find.byType(SwitchListTile));
    await tester.pumpAndSettle();

    expect(SettingsService.instance.read(SettingsService.showRatingsOnCards), isFalse);

    setTab(() => activeTab = 0);
    await tester.pumpAndSettle();

    expect(find.byKey(const Key('poster-rating-overlay')), findsNothing);
  });
}
