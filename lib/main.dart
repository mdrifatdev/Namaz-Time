import 'package:flutter/material.dart';

import 'models/prayer.dart';
import 'services/live_notification_service.dart';
import 'services/notification_service.dart';
import 'services/prayer_store.dart';
import 'ui/home_page.dart';

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  // The UI opens FIRST. v1.0.1 still did all the notification, permission
  // and foreground-service work before runApp, so the app sat on the launch
  // screen with no UI — and Android showed "Namaz Time isn't responding".
  // Everything else now runs after the first frame, in the background.
  runApp(const NamazTimeApp());
  WidgetsBinding.instance.addPostFrameCallback((_) {
    _startupServices();
  });
}

/// Runs after the first frame: notification setup, reminder scheduling and
/// the live notification. Never throws and never blocks the UI. Permissions
/// are NOT requested here — the home screen asks once, with context.
Future<void> _startupServices() async {
  try {
    await NotificationService.init();
  } catch (_) {
    // Notifications are best-effort; the app must still open.
  }
  PrayerSettings settings;
  try {
    settings = await PrayerStore.load();
  } catch (_) {
    settings = defaultSettings();
  }
  try {
    await NotificationService.scheduleAll(settings);
  } catch (_) {}
  try {
    LiveNotificationService.init();
    if (await PrayerStore.loadLiveEnabled()) {
      await LiveNotificationService.start();
    }
  } catch (_) {}
}

/// Runs headlessly when the phone boots (see BootReceiver in AndroidManifest):
/// re-schedules the daily reminders and restarts the live notification
/// if it was on, so reminders keep working after a reboot.
@pragma('vm:entry-point')
Future<void> bootReschedule() async {
  WidgetsFlutterBinding.ensureInitialized();
  try {
    await NotificationService.init();
    final settings = await PrayerStore.load();
    await NotificationService.scheduleAll(settings);
    if (await PrayerStore.loadLiveEnabled()) {
      await LiveNotificationService.start();
    }
  } catch (_) {
    // A failed re-schedule after boot must never crash the headless task.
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
