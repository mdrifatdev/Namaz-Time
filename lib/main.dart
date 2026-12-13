import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import 'models/prayer.dart';
import 'services/app_settings.dart';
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
  } catch (e) {
    // The live notification is best-effort, but a failed start must at
    // least be visible in debug logs — a swallowed error here once hid
    // the missing service declaration for four releases.
    debugPrint('Live notification failed to start: $e');
  }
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
  } finally {
    // Tell BootReceiver the work is done so it can release the broadcast
    // (it waits on this signal instead of guessing with a timer).
    try {
      await const MethodChannel('namaz_time/boot').invokeMethod('bootDone');
    } catch (_) {}
  }
}

class NamazTimeApp extends StatefulWidget {
  const NamazTimeApp({super.key});

  @override
  State<NamazTimeApp> createState() => _NamazTimeAppState();
}

class _NamazTimeAppState extends State<NamazTimeApp> {
  static const _seed = Color(0xFF0F766E); // Deep teal.

  ThemeMode _themeMode = ThemeMode.system;
  String _timeFormat = 'system';

  @override
  void initState() {
    super.initState();
    _loadAppearance();
    AppSettings.revision.addListener(_onSettingsChanged);
  }

  @override
  void dispose() {
    AppSettings.revision.removeListener(_onSettingsChanged);
    super.dispose();
  }

  void _onSettingsChanged() {
    unawaited(_loadAppearance());
  }

  Future<void> _loadAppearance() async {
    final theme = await PrayerStore.loadThemeMode().catchError(
      (_) => ThemeMode.system,
    );
    final format = await PrayerStore.loadTimeFormat().catchError(
      (_) => 'system',
    );
    if (!mounted) return;
    setState(() {
      _themeMode = theme;
      _timeFormat = format;
    });
  }

  /// Full Material 3 Expressive theme: expressive colour scheme, large
  /// corner radii, tonal surfaces, stadium buttons and switches with
  /// state icons. One builder for light and dark so they cannot drift.
  ThemeData _theme(Brightness brightness) {
    final scheme = ColorScheme.fromSeed(
      seedColor: _seed,
      brightness: brightness,
      dynamicSchemeVariant: DynamicSchemeVariant.expressive,
    );
    return ThemeData(
      useMaterial3: true,
      colorScheme: scheme,
      scaffoldBackgroundColor: scheme.surfaceContainerLowest,
      appBarTheme: AppBarTheme(
        backgroundColor: scheme.surfaceContainerLowest,
        foregroundColor: scheme.onSurface,
        elevation: 0,
        scrolledUnderElevation: 0,
        centerTitle: true,
        titleTextStyle: TextStyle(
          color: scheme.onSurface,
          fontSize: 22,
          fontWeight: FontWeight.w700,
        ),
      ),
      cardTheme: CardThemeData(
        color: scheme.surfaceContainerLow,
        elevation: 0,
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(28)),
      ),
      filledButtonTheme: FilledButtonThemeData(
        style: FilledButton.styleFrom(
          shape: const StadiumBorder(),
          padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 14),
          textStyle: const TextStyle(fontWeight: FontWeight.w600),
        ),
      ),
      switchTheme: SwitchThemeData(
        thumbIcon: WidgetStateProperty.resolveWith(
          (states) => states.contains(WidgetState.selected)
              ? const Icon(Icons.check, size: 16)
              : const Icon(Icons.close, size: 16),
        ),
      ),
      chipTheme: ChipThemeData(
        shape: const StadiumBorder(),
        side: BorderSide.none,
        backgroundColor: scheme.surfaceContainerHighest,
        selectedColor: scheme.secondaryContainer,
        showCheckmark: true,
      ),
      segmentedButtonTheme: SegmentedButtonThemeData(
        style: SegmentedButton.styleFrom(
          shape: const StadiumBorder(),
          selectedBackgroundColor: scheme.secondaryContainer,
          selectedForegroundColor: scheme.onSecondaryContainer,
        ),
      ),
      snackBarTheme: SnackBarThemeData(
        behavior: SnackBarBehavior.floating,
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(16)),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'Namaz Time',
      debugShowCheckedModeBanner: false,
      theme: _theme(Brightness.light),
      darkTheme: _theme(Brightness.dark),
      themeMode: _themeMode,
      // 12/24-hour format from Settings; 'system' leaves the device
      // default alone.
      builder: (context, child) {
        if (child == null) return const SizedBox.shrink();
        if (_timeFormat == 'system') return child;
        return MediaQuery(
          data: MediaQuery.of(
            context,
          ).copyWith(alwaysUse24HourFormat: _timeFormat == '24'),
          child: child,
        );
      },
      home: const HomePage(),
    );
  }
}
