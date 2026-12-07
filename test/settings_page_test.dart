import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:namaztime/ui/settings_page.dart';
import 'package:shared_preferences/shared_preferences.dart';

/// Smoke test for the Settings page (theme + time format + about).
void main() {
  testWidgets('settings page shows theme, time format and version', (
    tester,
  ) async {
    SharedPreferences.setMockInitialValues({});
    await tester.pumpWidget(
      const MaterialApp(home: SettingsPage()),
    );
    await tester.pumpAndSettle();

    expect(find.text('Settings'), findsOneWidget);
    expect(find.text('Theme'), findsOneWidget);
    expect(find.text('Time format'), findsOneWidget);
    expect(find.text('System'), findsNWidgets(2));
    expect(find.text('12-hour'), findsOneWidget);
    expect(find.text('24-hour'), findsOneWidget);
    expect(find.text('Test reminder sound'), findsOneWidget);
    // The About card sits below the fold (ListView builds lazily), so
    // scroll it into view before looking for the version.
    await tester.scrollUntilVisible(find.text('Version'), 300);
    await tester.pumpAndSettle();
    expect(find.text('1.0.6'), findsOneWidget);
  });
}
