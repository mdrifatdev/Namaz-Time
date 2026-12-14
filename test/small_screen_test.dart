import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:namaztime/main.dart';
import 'package:namaztime/ui/settings_page.dart';
import 'package:shared_preferences/shared_preferences.dart';

void main() {
  // Regression: v1.0.10 prayer cards overflowed (yellow/black stripes)
  // on 360dp-wide phones once the reminder switch was added.
  for (final width in [360.0, 320.0]) {
    testWidgets('home screen fits ${width}dp without overflow', (tester) async {
      SharedPreferences.setMockInitialValues({});
      tester.view.physicalSize = Size(width * 2, 1600);
      tester.view.devicePixelRatio = 2.0;
      addTearDown(tester.view.reset);
      await tester.pumpWidget(const NamazTimeApp());
      await tester.pump(const Duration(milliseconds: 100));
      expect(tester.takeException(), isNull);
      await tester.drag(find.byType(ListView), const Offset(0, -900));
      await tester.pump(const Duration(milliseconds: 100));
      expect(tester.takeException(), isNull);
    });

    testWidgets('settings fits ${width}dp without overflow', (tester) async {
      SharedPreferences.setMockInitialValues({});
      tester.view.physicalSize = Size(width * 2, 1600);
      tester.view.devicePixelRatio = 2.0;
      addTearDown(tester.view.reset);
      await tester.pumpWidget(const MaterialApp(home: SettingsPage()));
      await tester.pump(const Duration(milliseconds: 100));
      expect(tester.takeException(), isNull);
      await tester.drag(find.byType(ListView), const Offset(0, -900));
      await tester.pump(const Duration(milliseconds: 100));
      expect(tester.takeException(), isNull);
    });
  }
}
