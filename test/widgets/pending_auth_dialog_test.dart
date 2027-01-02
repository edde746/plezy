import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:plezy/i18n/strings.g.dart';
import 'package:plezy/widgets/pending_auth_dialog.dart';

void main() {
  setUpAll(() => LocaleSettings.setLocaleSync(AppLocale.en));

  testWidgets('wide layout does not overflow when text is narrower than maxWidth', (tester) async {
    tester.view.devicePixelRatio = 1;
    tester.view.physicalSize = const Size(1280, 760);
    addTearDown(tester.view.resetDevicePixelRatio);
    addTearDown(tester.view.resetPhysicalSize);

    // Compact typography and short strings keep every child's intrinsic width
    // below the 320px right-column cap — the exact case where real CJK/Latin
    // fonts overflowed past the AlertDialog surface before Flexible was added.
    final baseTheme = ThemeData.light();
    await tester.pumpWidget(
      MaterialApp(
        theme: baseTheme.copyWith(
          textTheme: baseTheme.textTheme.copyWith(
            bodyMedium: const TextStyle(fontSize: 8),
            titleMedium: const TextStyle(fontSize: 8),
            bodySmall: const TextStyle(fontSize: 8),
            labelLarge: const TextStyle(fontSize: 8),
          ),
        ),
        home: PendingAuthDialog(
          title: 'Activate',
          body: 'Scan QR or visit:',
          url: 'https://auth.trakt.tv/activate',
          openLabel: 'Open Trakt',
          onCancel: () {},
          children: const [
            Center(child: Text('BS9WG5K2', style: TextStyle(fontSize: 12))),
            SizedBox(height: 16),
          ],
        ),
      ),
    );
    await tester.pump();

    expect(tester.takeException(), isNull);
    final dialog = find.byType(AlertDialog);
    final surfaceRect = tester.getRect(find.descendant(of: dialog, matching: find.byType(Material)).first);
    final buttonRect = tester.getRect(find.byType(FilledButton));
    expect(buttonRect.right, lessThanOrEqualTo(surfaceRect.right - 24 + 0.01));
  });

  testWidgets('wide layout fits within a compact 600x360 landscape viewport', (tester) async {
    tester.view.devicePixelRatio = 1;
    tester.view.physicalSize = const Size(600, 360);
    addTearDown(tester.view.resetDevicePixelRatio);
    addTearDown(tester.view.resetPhysicalSize);

    await tester.pumpWidget(
      MaterialApp(
        home: PendingAuthDialog(
          title: 'Activate Plezy on Trakt',
          body: 'Scan the QR code, or visit the address below and enter this code:',
          url: 'https://auth.trakt.tv/activate',
          openLabel: 'Open Trakt to activate',
          onCancel: () {},
          children: const [
            Center(child: Text('BS9WG5K2')),
            SizedBox(height: 16),
          ],
        ),
      ),
    );
    await tester.pump();

    expect(tester.takeException(), isNull);
    final dialog = find.byType(AlertDialog);
    final surfaceRect = tester.getRect(find.descendant(of: dialog, matching: find.byType(Material)).first);
    final buttonRect = tester.getRect(find.byType(FilledButton));
    expect(surfaceRect.width, lessThanOrEqualTo(600));
    expect(buttonRect.right, lessThanOrEqualTo(surfaceRect.right));
  });

  testWidgets('stacked layout fits within a portrait phone viewport', (tester) async {
    tester.view.devicePixelRatio = 1;
    tester.view.physicalSize = const Size(390, 844);
    addTearDown(tester.view.resetDevicePixelRatio);
    addTearDown(tester.view.resetPhysicalSize);

    await tester.pumpWidget(
      MaterialApp(
        home: PendingAuthDialog(
          title: 'Activate Plezy on Trakt',
          body: 'Scan the QR code, or visit the address below and enter this code:',
          url: 'https://auth.trakt.tv/activate',
          openLabel: 'Open Trakt to activate',
          onCancel: () {},
          children: const [
            Center(child: Text('BS9WG5K2')),
            SizedBox(height: 16),
          ],
        ),
      ),
    );
    await tester.pump();

    expect(tester.takeException(), isNull);
  });
}
