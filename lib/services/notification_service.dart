import 'package:flutter_local_notifications/flutter_local_notifications.dart';
import 'package:flutter_timezone/flutter_timezone.dart';
import 'package:timezone/data/latest_all.dart' as tz_data;
import 'package:timezone/timezone.dart' as tz;

import '../models/prayer.dart';

/// Daily reminder notifications: one per prayer, firing every day at
/// (prayer time minus the prayer’s reminder offset).
class NotificationService {
  static final FlutterLocalNotificationsPlugin _plugin =
      FlutterLocalNotificationsPlugin();

  static const String _channelId = 'namaz_reminders';
  static bool _initialized = false;

  /// Must be called once before scheduling. Safe to call again.
  static Future<void> init() async {
    if (_initialized) return;
    tz_data.initializeTimeZones();
    try {
      final info = await FlutterTimezone.getLocalTimezone();
      tz.setLocalLocation(tz.getLocation(info.identifier));
    } catch (_) {
      // Fall back to the timezone package default if the device
      // timezone cannot be read; scheduling still works.
    }
    const androidSettings = AndroidInitializationSettings(
      '@mipmap/ic_launcher',
    );
    await _plugin.initialize(
      settings: const InitializationSettings(android: androidSettings),
    );
    final android = _plugin.resolvePlatformSpecificImplementation<
        AndroidFlutterLocalNotificationsPlugin>();
    await android?.createNotificationChannel(
      const AndroidNotificationChannel(
        _channelId,
        'Prayer reminders',
        description: 'Daily reminder before each prayer time',
        importance: Importance.high,
      ),
    );
    _initialized = true;
  }

  /// Asks for the notification permission (Android 13+) and the exact-alarm
  /// permission (Android 12+). Never throws; a denied permission just means
  /// reminders may not fire on time.
  static Future<void> requestPermissions() async {
    try {
      final android = _plugin.resolvePlatformSpecificImplementation<
          AndroidFlutterLocalNotificationsPlugin>();
      if (android == null) return;
      await android.requestNotificationsPermission();
      await android.requestExactAlarmsPermission();
    } catch (_) {}
  }

  /// True when the app may schedule exact alarms (Android 12+).
  static Future<bool> canScheduleExact() async {
    try {
      final android = _plugin.resolvePlatformSpecificImplementation<
          AndroidFlutterLocalNotificationsPlugin>();
      if (android == null) return true;
      return await android.canScheduleExactNotifications() ?? true;
    } catch (_) {
      return true;
    }
  }

  /// Picks the schedule mode: exact alarms only when the OS permits them.
  /// On Android 12+ a fresh install does NOT have the SCHEDULE_EXACT_ALARM
  /// permission, and zonedSchedule with an exact mode then throws
  /// "Exact alarms are not permitted" — which used to crash the app on
  /// launch, before the UI ever opened. Inexact alarms need no permission.
  static AndroidScheduleMode scheduleModeFor(bool canScheduleExact) =>
      canScheduleExact
          ? AndroidScheduleMode.exactAllowWhileIdle
          : AndroidScheduleMode.inexactAllowWhileIdle;

  /// Cancels all five daily reminders, then schedules one per prayer.
  /// Call again whenever a time or offset changes. Never throws: a
  /// notification failure must never stop the app from opening.
  static Future<void> scheduleAll(PrayerSettings settings) async {
    try {
      await _plugin.cancelAll();
    } catch (_) {
      // Cancelling old reminders is best-effort.
    }
    final mode = scheduleModeFor(await canScheduleExact());
    final now = tz.TZDateTime.now(tz.local);
    for (final prayer in Prayer.values) {
      final setting = settings[prayer]!;
      final first = _nextNotificationTime(setting, now);
      try {
        await _plugin.zonedSchedule(
          id: prayer.notificationId,
          title: 'Namaz Time',
          body: setting.notificationBody(prayer.label),
          scheduledDate: first,
          notificationDetails: NotificationDetails(
            android: AndroidNotificationDetails(
              _channelId,
              'Prayer reminders',
              channelDescription: 'Daily reminder before each prayer time',
              importance: Importance.high,
              priority: Priority.high,
            ),
          ),
          androidScheduleMode: mode,
          matchDateTimeComponents: DateTimeComponents.time,
        );
      } catch (_) {
        // One prayer failing to schedule must not block the others.
      }
    }
  }

  /// Next occurrence of (prayer time minus offset): today if it is still
  /// ahead, otherwise tomorrow. With [DateTimeComponents.time] the
  /// notification then repeats daily at that wall-clock time.
  static tz.TZDateTime _nextNotificationTime(
    PrayerSetting setting,
    tz.TZDateTime now,
  ) {
    var scheduled = tz.TZDateTime(
      tz.local,
      now.year,
      now.month,
      now.day,
      setting.time.hour,
      setting.time.minute,
    ).subtract(Duration(minutes: setting.offsetMinutes));
    if (!scheduled.isAfter(now)) {
      scheduled = scheduled.add(const Duration(days: 1));
    }
    return scheduled;
  }

  static Future<void> cancelAll() => _plugin.cancelAll();
}
