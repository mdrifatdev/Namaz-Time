import 'package:flutter/material.dart';

import 'services/live_notification_service.dart';
import 'services/notification_service.dart';
import 'services/prayer_store.dart';
import 'ui/home_page.dart';

void main() async {
  WidgetsFlutterBinding.ensureInitialized();
  await NotificationService.init();
  final settings = await PrayerStore.load();
  await NotificationService.scheduleAll(settings);
  await NotificationService.requestPermissions();
  LiveNotificationService.init();
  if (await PrayerStore.loadLiveEnabled()) {
    await LiveNotificationService.start();
  }
  runApp(const NamazTimeApp());
}

/// Runs headlessly when the phone boots (see BootReceiver in AndroidManifest):
/// re-schedules the daily reminders and restarts the live notification
/// if it was on, so reminders keep working after a reboot.
@pragma('vm:entry-point')
Future<void> bootReschedule() async {
  WidgetsFlutterBinding.ensureInitialized();
  await NotificationService.init();
  final settings = await PrayerStore.load();
  await NotificationService.scheduleAll(settings);
  if (await PrayerStore.loadLiveEnabled()) {
    await LiveNotificationService.start();
  }
}

class NamazTimeApp extends StatelessWidget {
  const NamazTimeApp({super.key});

  static const _seed = Color(0xFF0F766E); // Deep teal.

  @override
  Widget build(BuildContext context) {
    final lightScheme = ColorScheme.fromSeed(
      seedColor: _seed,
      brightness: Brightness.light,
    );
    final darkScheme = ColorScheme.fromSeed(
      seedColor: _seed,
      brightness: Brightness.dark,
    );
    final cardShape = RoundedRectangleBorder(
      borderRadius: BorderRadius.circular(28),
    );
    return MaterialApp(
      title: 'Namaz Time',
      debugShowCheckedModeBanner: false,
      theme: ThemeData(
        useMaterial3: true,
        colorScheme: lightScheme,
        cardTheme: CardThemeData(shape: cardShape),
        filledButtonTheme: FilledButtonThemeData(
          style: FilledButton.styleFrom(
            shape: RoundedRectangleBorder(
              borderRadius: BorderRadius.circular(20),
            ),
            padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 14),
          ),
        ),
      ),
      darkTheme: ThemeData(
        useMaterial3: true,
        colorScheme: darkScheme,
        cardTheme: CardThemeData(shape: cardShape),
        filledButtonTheme: FilledButtonThemeData(
          style: FilledButton.styleFrom(
            shape: RoundedRectangleBorder(
              borderRadius: BorderRadius.circular(20),
            ),
            padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 14),
          ),
        ),
      ),
      home: const HomePage(),
    );
  }
}
