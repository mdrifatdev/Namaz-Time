import 'dart:ui';

import 'package:flutter_test/flutter_test.dart';
import 'package:namaztime/main.dart';
import 'package:shared_preferences/shared_preferences.dart';

void main() {
  testWidgets('home screen shows all five prayers and the countdown', (
    tester,
  ) async {
    SharedPreferences.setMockInitialValues({});
    // Tall viewport so the whole single-screen list renders at once.
    tester.view.physicalSize = const Size(800, 3000);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    await tester.pumpWidget(const NamazTimeApp());
    await tester.pump(const Duration(seconds: 1));

    expect(find.text('Namaz Time'), findsWidgets);
    for (final name in ['Fajr', 'Dhuhr', 'Asr', 'Maghrib', 'Isha']) {
      expect(find.text(name), findsWidgets);
    }
    expect(find.text('NEXT PRAYER'), findsOneWidget);
    expect(find.text('Live notification'), findsOneWidget);
    // Default reminder label on every prayer card.
    expect(find.text('5 min before'), findsNWidgets(5));
  });
}
