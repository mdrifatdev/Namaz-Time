import 'dart:async';
import 'dart:ui' show Color;

import 'package:flutter_local_notifications/flutter_local_notifications.dart';
import 'package:flutter_timezone/flutter_timezone.dart';
import 'package:timezone/data/latest_all.dart' as tz_data;
import 'package:timezone/timezone.dart' as tz;

import '../models/prayer.dart';
import '../models/reminder_sound.dart';
import 'prayer_store.dart';

/// Daily reminder notifications: one per prayer, firing every day at
/// (prayer time minus the prayer’s reminder offset).
class NotificationService {
  static final FlutterLocalNotificationsPlugin _plugin =
      FlutterLocalNotificationsPlugin();

  // One channel per reminder sound length (see ReminderSound): a
  // channel's sound is fixed when Android first creates the channel and
  // code can never change it afterwards, so each sound needs its own
  // channel. All four are created in init(); reminders are scheduled on
  // the channel matching the length the user picked in Settings. The
  // old single-sound channels are deleted in init() so they do not
  // linger in system settings.
  static const List<String> _oldChannelIds = [
    // First per-length channels, possibly created by v1.0.7 while its
    // sound files were missing from the APK (see ReminderSound).
    'namaz_reminders_s5',
    'namaz_reminders_s15',
    'namaz_reminders_s26',
    'namaz_reminders_s45',
    'namaz_reminders_v3',
    'namaz_reminders_v2',
    'namaz_reminders',
  ];
  static bool _initialized = false;

  /// In-flight init, shared by concurrent callers. main()'s startup
  /// services and the home screen's permission request used to race each
  /// other here; now they await the same init instead.
  static Future<void>? _initFuture;

  /// Must be called once before scheduling. Safe to call again, and safe to
  /// call from several places at once: concurrent callers share one init.
  /// A failed init is forgotten so the next call retries instead of
  /// re-throwing the same failure forever.
  static Future<void> init() {
    final existing = _initFuture;
    if (existing != null) return existing;
    final future = _initImpl();
    _initFuture = future;
    unawaited(
      future.catchError((_) {
        _initFuture = null;
      }),
    );
    return future;
  }

  static Future<void> _initImpl() async {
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
      '@drawable/ic_notification',
    );
    await _plugin.initialize(
      settings: const InitializationSettings(android: androidSettings),
    );
    final android = _plugin
        .resolvePlatformSpecificImplementation<
          AndroidFlutterLocalNotificationsPlugin
        >();
    // One channel per style x length combination (3 x 4 = 12).
    for (final style in ReminderSoundStyle.values) {
      for (final length in ReminderSound.values) {
        await android?.createNotificationChannel(
          AndroidNotificationChannel(
            style.channelId(length),
            style.channelName(length),
            description: 'Daily reminder before each prayer time',
            importance: Importance.high,
            playSound: true,
            sound: RawResourceAndroidNotificationSound(
              style.resourceName(length),
            ),
            enableVibration: true,
          ),
        );
      }
    }
    // Drop the old channels so they do not linger in system settings.
    for (final oldId in _oldChannelIds) {
      try {
        await android?.deleteNotificationChannel(channelId: oldId);
      } catch (_) {}
    }
    _initialized = true;
  }

  /// Asks for the notification permission (Android 13+) and, only if it
  /// is actually missing, the exact-alarm permission (Android 12+).
  /// With USE_EXACT_ALARM declared, exact alarms are granted
  /// automatically, so the settings page must never be opened for them.
  /// Never throws; a denied permission just means reminders may not
  /// fire on time.
  static Future<void> requestPermissions() async {
    try {
      final android = _plugin
          .resolvePlatformSpecificImplementation<
            AndroidFlutterLocalNotificationsPlugin
          >();
      if (android == null) return;
      await android.requestNotificationsPermission();
      if (!await canScheduleExact()) {
        await android.requestExactAlarmsPermission();
      }
    } catch (_) {}
  }

  /// True when notifications are allowed for the app. When this is
  /// false, reminders are scheduled but Android silently drops them —
  /// the home screen shows a warning banner in that case.
  static Future<bool> areNotificationsEnabled() async {
    try {
      final android = _plugin
          .resolvePlatformSpecificImplementation<
            AndroidFlutterLocalNotificationsPlugin
          >();
      if (android == null) return true;
      return await android.areNotificationsEnabled() ?? true;
    } catch (_) {
      return true;
    }
  }

  /// True when the app may schedule exact alarms (Android 12+).
  static Future<bool> canScheduleExact() async {
    try {
      final android = _plugin
          .resolvePlatformSpecificImplementation<
            AndroidFlutterLocalNotificationsPlugin
          >();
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

  /// Serializes scheduling: main()'s startup, bootReschedule() and the
  /// foreground task's onStart() can all ask for a re-schedule at once, and
  /// scheduling cancels everything first — concurrent runs would race
  /// cancel/schedule and could leave reminders missing. Calls queue up
  /// behind each other instead.
  static Future<void> _scheduleChain = Future.value();

  static Future<void> scheduleAll(PrayerSettings settings) {
    final run = _scheduleChain.then((_) => _scheduleAllImpl(settings));
    _scheduleChain = run.catchError((_) {});
    return run;
  }

  /// Cancels all five daily reminders, then schedules one per prayer.
  /// Call again whenever a time or offset changes. Never throws: a
  /// notification failure must never stop the app from opening.
  static Future<void> _scheduleAllImpl(PrayerSettings settings) async {
    try {
      await _plugin.cancelAll();
    } catch (_) {
      // Cancelling old reminders is best-effort.
    }
    try {
      final mode = scheduleModeFor(await canScheduleExact());
      final sound = await PrayerStore.loadSoundLength();
      final style = await PrayerStore.loadSoundStyle();
      // Only prayers whose reminder is switched on get an alarm; a
      // switched-off prayer must stay silent.
      for (final prayer in prayersWithReminders(settings)) {
        final setting = settings[prayer]!;
        final first = _nextNotificationTime(setting);
        try {
          await _plugin.zonedSchedule(
            id: prayer.notificationId,
            title: '${prayer.label} prayer',
            body: setting.notificationBody(prayer.label),
            scheduledDate: first,
            notificationDetails: _reminderDetails(
              style,
              sound,
              bigText: setting.notificationBody(prayer.label),
            ),
            androidScheduleMode: mode,
            matchDateTimeComponents: DateTimeComponents.time,
          );
        } catch (_) {
          // One prayer failing to schedule must not block the others.
        }
      }
    } catch (_) {
      // Scheduling as a whole is best-effort; it must never throw.
    }
  }

  /// Next occurrence of (prayer time minus offset): today if it is still
  /// ahead, otherwise tomorrow. With [DateTimeComponents.time] the
  /// notification then repeats daily at that wall-clock time.
  static tz.TZDateTime _nextNotificationTime(PrayerSetting setting) {
    // Build the instant from the phone's local wall clock, then convert.
    // Interpreting the wall clock in tz.local instead would shift every
    // reminder by hours if the device timezone ever failed to load and
    // tz.local fell back to UTC.
    final localNow = DateTime.now();
    var scheduledLocal = DateTime(
      localNow.year,
      localNow.month,
      localNow.day,
      setting.time.hour,
      setting.time.minute,
    ).subtract(Duration(minutes: setting.offsetMinutes));
    if (!scheduledLocal.isAfter(localNow)) {
      scheduledLocal = scheduledLocal.add(const Duration(days: 1));
    }
    return tz.TZDateTime.from(scheduledLocal, tz.local);
  }

  /// Fires one immediate test notification with the exact same sound and
  /// vibration as a real prayer reminder, so the user can check the sound
  /// right away instead of waiting for the next prayer. Never throws.
  static Future<void> testSound() async {
    try {
      await init();
      final sound = await PrayerStore.loadSoundLength();
      final style = await PrayerStore.loadSoundStyle();
      await _plugin.show(
        id: 999,
        title: 'Namaz Time',
        body: 'Test — this is how your prayer reminder will sound.',
        notificationDetails: _reminderDetails(
          style,
          sound,
          bigText: 'Test — this is how your prayer reminder will sound.',
        ),
      );
    } catch (_) {}
  }

  /// M3-styled reminder notification: crescent small icon tinted deep
  /// teal, expandable big-text body, alarm category so it behaves like
  /// an alarm clock alert. Shared by real reminders and the test sound
  /// so what the user tests is exactly what rings.
  static NotificationDetails _reminderDetails(
    ReminderSoundStyle style,
    ReminderSound sound, {
    required String bigText,
  }) {
    return NotificationDetails(
      android: AndroidNotificationDetails(
        style.channelId(sound),
        style.channelName(sound),
        channelDescription: 'Daily reminder before each prayer time',
        importance: Importance.high,
        priority: Priority.high,
        playSound: true,
        sound: RawResourceAndroidNotificationSound(
          style.resourceName(sound),
        ),
        enableVibration: true,
        icon: '@drawable/ic_notification',
        color: const Color(0xFF0F766E),
        subText: 'Namaz Time',
        category: AndroidNotificationCategory.alarm,
        visibility: NotificationVisibility.public,
        styleInformation: BigTextStyleInformation(bigText),
      ),
    );
  }

  static Future<void> cancelAll() => _plugin.cancelAll();
}
