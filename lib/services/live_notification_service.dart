import 'package:flutter/material.dart';
import 'package:flutter_foreground_task/flutter_foreground_task.dart';

import '../models/prayer.dart';
import 'notification_service.dart';
import 'prayer_store.dart';

/// One ongoing notification in the shade showing the next prayer and a
/// live countdown, updated every minute in place (never a new notification).
///
/// Implemented as a foreground service (flutter_foreground_task) so the
/// countdown keeps updating even when the app is in the background or
/// closed. Tapping the notification opens the app.
class LiveNotificationService {
  static bool _initialized = false;

  /// Crescent small icon (see the meta-data in AndroidManifest.xml),
  /// tinted with the app's deep teal.
  static const _icon = NotificationIcon(
    metaDataName: 'com.mdrifatdev.namaztime.service.NOTIFICATION_ICON',
    backgroundColor: Color(0xFF0F766E),
  );

  static void init() {
    if (_initialized) return;
    FlutterForegroundTask.init(
      androidNotificationOptions: AndroidNotificationOptions(
        channelId: 'namaz_live',
        channelName: 'Live prayer countdown',
        channelDescription:
            'Ongoing notification showing the next prayer and countdown',
        channelImportance: NotificationChannelImportance.LOW,
        priority: NotificationPriority.LOW,
        enableVibration: false,
        playSound: false,
        showWhen: false,
        onlyAlertOnce: true,
      ),
      iosNotificationOptions: const IOSNotificationOptions(
        showNotification: false,
        playSound: false,
      ),
      foregroundTaskOptions: ForegroundTaskOptions(
        eventAction: ForegroundTaskEventAction.repeat(60000),
        autoRunOnBoot: true,
        autoRunOnMyPackageReplaced: true,
        // No wake lock: holding one kept the CPU awake 24/7 and drained
        // the battery. The foreground service alone keeps the process
        // alive; while the phone sleeps the minute tick simply waits
        // and the countdown text refreshes as soon as the phone wakes.
        allowWakeLock: false,
      ),
    );
    _initialized = true;
  }

  static Future<bool> get isRunning => FlutterForegroundTask.isRunningService;

  /// Starts the live notification. No-op if it is already running.
  static Future<void> start() async {
    init();
    if (await FlutterForegroundTask.isRunningService) return;
    final settings = await PrayerStore.load();
    final timeFormat = await PrayerStore.loadTimeFormat();
    final now = DateTime.now();
    await FlutterForegroundTask.startService(
      serviceId: 1001,
      notificationTitle: liveNotificationTitle(settings, now),
      notificationText: liveNotificationText(
        settings,
        now,
        timeFormat: timeFormat,
      ),
      notificationIcon: _icon,
      // Explicit type matching the manifest declaration (specialUse).
      // Not dataSync: Android 15+ stops dataSync foreground services
      // after 6 hours, which would kill the live notification.
      serviceTypes: const [ForegroundServiceTypes.specialUse],
      callback: _liveTaskCallback,
    );
  }

  /// Stops the live notification and removes it from the shade.
  static Future<void> stop() async {
    if (await FlutterForegroundTask.isRunningService) {
      await FlutterForegroundTask.stopService();
    }
  }

  /// Refreshes the text of the running live notification, if it is running.
  static Future<void> update() async {
    if (!await FlutterForegroundTask.isRunningService) return;
    final settings = await PrayerStore.load();
    final timeFormat = await PrayerStore.loadTimeFormat();
    final now = DateTime.now();
    await FlutterForegroundTask.updateService(
      notificationTitle: liveNotificationTitle(settings, now),
      notificationText: liveNotificationText(
        settings,
        now,
        timeFormat: timeFormat,
      ),
      notificationIcon: _icon,
    );
  }
}

/// Entry point for the foreground-service background isolate.
@pragma('vm:entry-point')
void _liveTaskCallback() {
  FlutterForegroundTask.setTaskHandler(_LiveTaskHandler());
}

class _LiveTaskHandler extends TaskHandler {
  @override
  Future<void> onStart(DateTime timestamp, TaskStarter starter) async {
    // The service also restarts on boot (autoRunOnBoot), so this is where
    // the daily reminders get re-scheduled after a reboot.
    try {
      await NotificationService.init();
      final settings = await PrayerStore.load();
      await NotificationService.scheduleAll(settings);
    } catch (_) {
      // Reminders are also re-scheduled every time the app opens.
    }
    await _refresh();
  }

  @override
  void onRepeatEvent(DateTime timestamp) {
    // Called every minute: update the same notification in place.
    _refresh();
  }

  @override
  Future<void> onDestroy(DateTime timestamp, bool isTimeout) async {}

  Future<void> _refresh() async {
    try {
      final settings = await PrayerStore.load();
      final timeFormat = await PrayerStore.loadTimeFormat();
      final now = DateTime.now();
      await FlutterForegroundTask.updateService(
        notificationTitle: liveNotificationTitle(settings, now),
        notificationText: liveNotificationText(
          settings,
          now,
          timeFormat: timeFormat,
        ),
        notificationIcon: LiveNotificationService._icon,
      );
    } catch (_) {
      // The service retries on the next minute tick.
    }
  }
}
