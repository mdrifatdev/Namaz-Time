import 'dart:ui' show PlatformDispatcher;

import 'package:flutter/material.dart';

/// The five daily prayers, in order.
enum Prayer { fajr, dhuhr, asr, maghrib, isha }

extension PrayerInfo on Prayer {
  String get label => switch (this) {
    Prayer.fajr => 'Fajr',
    Prayer.dhuhr => 'Dhuhr',
    Prayer.asr => 'Asr',
    Prayer.maghrib => 'Maghrib',
    Prayer.isha => 'Isha',
  };

  /// Icon shown next to the prayer on the home screen.
  IconData get icon => switch (this) {
    Prayer.fajr => Icons.nightlight_round,
    Prayer.dhuhr => Icons.wb_sunny_outlined,
    Prayer.asr => Icons.wb_sunny,
    Prayer.maghrib => Icons.wb_twilight,
    Prayer.isha => Icons.nights_stay_outlined,
  };

  /// Notification id used for this prayer's daily reminder.
  int get notificationId => index;

  /// Default start time (Bangladesh). The user changes these.
  TimeOfDay get defaultTime => switch (this) {
    Prayer.fajr => const TimeOfDay(hour: 5, minute: 0),
    Prayer.dhuhr => const TimeOfDay(hour: 12, minute: 15),
    Prayer.asr => const TimeOfDay(hour: 16, minute: 0),
    Prayer.maghrib => const TimeOfDay(hour: 17, minute: 45),
    Prayer.isha => const TimeOfDay(hour: 19, minute: 30),
  };
}

/// Reminder offset presets the user can pick, in minutes before the
/// prayer time. 0 means the notification fires exactly at the prayer
/// time. Any custom value up to [maxOffsetMinutes] is also allowed.
const List<int> reminderOffsets = [0, 5, 10, 15, 30];

/// Largest custom reminder offset, in minutes before the prayer.
const int maxOffsetMinutes = 120;

/// Default reminder offset (minutes before the prayer time).
const int defaultOffsetMinutes = 5;

/// One prayer's settings: its start time, whether its reminder is on,
/// and how many minutes before it the reminder notification should fire.
class PrayerSetting {
  const PrayerSetting({
    required this.time,
    required this.offsetMinutes,
    this.reminderEnabled = true,
  });

  factory PrayerSetting.defaults(Prayer prayer) => PrayerSetting(
    time: prayer.defaultTime,
    offsetMinutes: defaultOffsetMinutes,
  );

  final TimeOfDay time;

  /// Minutes before [time] the notification fires. 0 = at the prayer time.
  final int offsetMinutes;

  /// False turns this prayer's reminder off entirely (the prayer time
  /// itself still shows everywhere; only the alarm is silenced).
  final bool reminderEnabled;

  PrayerSetting copyWith({
    TimeOfDay? time,
    int? offsetMinutes,
    bool? reminderEnabled,
  }) => PrayerSetting(
    time: time ?? this.time,
    offsetMinutes: offsetMinutes ?? this.offsetMinutes,
    reminderEnabled: reminderEnabled ?? this.reminderEnabled,
  );

  /// The wall-clock time the notification fires today (prayer time minus
  /// the offset). Can be on the previous calendar day when the offset
  /// crosses midnight, e.g. 00:05 with a 10 minute offset -> 23:55.
  DateTime notificationDateTime(DateTime day) {
    final prayerDateTime = DateTime(
      day.year,
      day.month,
      day.day,
      time.hour,
      time.minute,
    );
    return prayerDateTime.subtract(Duration(minutes: offsetMinutes));
  }

  /// Notification body for this prayer, reflecting the offset.
  String notificationBody(String prayerLabel) => offsetMinutes == 0
      ? "It's time for $prayerLabel prayer"
      : '$prayerLabel prayer in $offsetMinutes minutes';

  /// Short label shown on the home screen, e.g. "5 min before".
  String get offsetLabel =>
      offsetMinutes == 0 ? 'At prayer time' : '$offsetMinutes min before';

  /// Reminder state for the home screen: the offset, or "Reminder off".
  String get reminderLabel => reminderEnabled ? offsetLabel : 'Reminder off';
}

/// The prayers whose reminder is switched on — exactly the ones
/// NotificationService schedules alarms for.
List<Prayer> prayersWithReminders(PrayerSettings settings) => [
  for (final prayer in Prayer.values)
    if (settings[prayer]?.reminderEnabled ?? false) prayer,
];

/// All five prayers' settings.
typedef PrayerSettings = Map<Prayer, PrayerSetting>;

PrayerSettings defaultSettings() => {
  for (final prayer in Prayer.values) prayer: PrayerSetting.defaults(prayer),
};

/// True when the five prayer times run in order Fajr → Dhuhr → Asr →
/// Maghrib → Isha. Times are set manually and the order can be broken
/// (e.g. Fajr after Dhuhr); nextPrayer() and the progress bar then behave
/// unexpectedly, so the UI warns instead of silently accepting it.
bool isChronological(PrayerSettings settings) {
  TimeOfDay? prev;
  for (final prayer in Prayer.values) {
    final time = settings[prayer]!.time;
    if (prev != null &&
        (time.hour < prev.hour ||
            (time.hour == prev.hour && time.minute <= prev.minute))) {
      return false;
    }
    prev = time;
  }
  return true;
}

/// The next upcoming prayer and the [DateTime] it starts.
({Prayer prayer, DateTime dateTime}) nextPrayer(
  PrayerSettings settings,
  DateTime now,
) {
  for (final prayer in Prayer.values) {
    final setting = settings[prayer]!;
    final today = DateTime(
      now.year,
      now.month,
      now.day,
      setting.time.hour,
      setting.time.minute,
    );
    if (today.isAfter(now)) return (prayer: prayer, dateTime: today);
  }
  // All of today's prayers have passed: next is tomorrow's Fajr.
  final fajr = settings[Prayer.fajr]!;
  final tomorrow = DateTime(now.year, now.month, now.day + 1);
  return (
    prayer: Prayer.fajr,
    dateTime: DateTime(
      tomorrow.year,
      tomorrow.month,
      tomorrow.day,
      fajr.time.hour,
      fajr.time.minute,
    ),
  );
}

/// Title for the live notification, e.g. "Fajr in 2h 15m".
String liveNotificationTitle(PrayerSettings settings, DateTime now) {
  final next = nextPrayer(settings, now);
  return '${next.prayer.label} in ${formatCountdown(next.dateTime.difference(now))}';
}

/// Body for the live notification, e.g.
/// "Prayer at 5:00 AM • Reminder 5 min before".
String liveNotificationText(
  PrayerSettings settings,
  DateTime now, {
  String timeFormat = 'system',
}) {
  final next = nextPrayer(settings, now);
  final setting = settings[next.prayer]!;
  final reminder = setting.reminderEnabled
      ? 'Reminder ${setting.offsetLabel.toLowerCase()}'
      : 'Reminder off';
  return 'Prayer at ${formatTimeLabel(setting.time, timeFormat)} • $reminder';
}

/// Formats a prayer time without a BuildContext (the live notification
/// runs in a background isolate). [timeFormat] is the Settings choice:
/// '12', '24', or 'system' (the phone's own 12/24-hour setting).
String formatTimeLabel(TimeOfDay time, String timeFormat) {
  final minute = time.minute.toString().padLeft(2, '0');
  final use24 =
      timeFormat == '24' ||
      (timeFormat == 'system' &&
          PlatformDispatcher.instance.alwaysUse24HourFormat);
  if (use24) {
    return '${time.hour.toString().padLeft(2, '0')}:$minute';
  }
  final hour12 = time.hour % 12 == 0 ? 12 : time.hour % 12;
  final suffix = time.hour < 12 ? 'AM' : 'PM';
  return '$hour12:$minute $suffix';
}

/// The most recent prayer at or before [now] and the [DateTime] it started.
/// Before today's Fajr, that is yesterday's Isha.
({Prayer prayer, DateTime dateTime}) previousPrayer(
  PrayerSettings settings,
  DateTime now,
) {
  Prayer? latestPrayer;
  DateTime? latestTime;
  for (final prayer in Prayer.values) {
    final setting = settings[prayer]!;
    final today = DateTime(
      now.year,
      now.month,
      now.day,
      setting.time.hour,
      setting.time.minute,
    );
    if (!today.isAfter(now) &&
        (latestTime == null || today.isAfter(latestTime))) {
      latestPrayer = prayer;
      latestTime = today;
    }
  }
  if (latestPrayer != null) {
    return (prayer: latestPrayer, dateTime: latestTime!);
  }
  final isha = settings[Prayer.isha]!;
  final yesterday = DateTime(now.year, now.month, now.day - 1);
  return (
    prayer: Prayer.isha,
    dateTime: DateTime(
      yesterday.year,
      yesterday.month,
      yesterday.day,
      isha.time.hour,
      isha.time.minute,
    ),
  );
}

/// Fraction of the stretch from the previous prayer to the next prayer that
/// has already passed (0.0 just after the previous prayer, 1.0 at the next
/// one). Drives the progress bar under the next-prayer countdown.
double prayerDayProgress(PrayerSettings settings, DateTime now) {
  final prev = previousPrayer(settings, now);
  final next = nextPrayer(settings, now);
  final total = next.dateTime.difference(prev.dateTime).inSeconds;
  if (total <= 0) return 1;
  return (now.difference(prev.dateTime).inSeconds / total).clamp(0.0, 1.0);
}

/// Local UTC offset label, e.g. "UTC+06:00" — shown in the footer and in
/// Settings so the user can see which timezone the prayer times are in.
String utcOffsetLabel() {
  final offset = DateTime.now().timeZoneOffset;
  final sign = offset.isNegative ? '-' : '+';
  final hours = offset.inHours.abs();
  final minutes = offset.inMinutes.abs() % 60;
  return 'UTC$sign${hours.toString().padLeft(2, '0')}:'
      '${minutes.toString().padLeft(2, '0')}';
}

/// Human countdown, e.g. "2h 15m", "45m", "30s".
String formatCountdown(Duration duration) {
  final totalSeconds = duration.inSeconds;
  if (totalSeconds <= 0) return '0s';
  final hours = totalSeconds ~/ 3600;
  final minutes = (totalSeconds % 3600) ~/ 60;
  final seconds = totalSeconds % 60;
  if (hours > 0) return minutes > 0 ? '${hours}h ${minutes}m' : '${hours}h';
  if (minutes > 0) return '${minutes}m';
  return '${seconds}s';
}
