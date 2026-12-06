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

/// Reminder offsets the user can pick, in minutes before the prayer time.
/// 0 means the notification fires exactly at the prayer time.
const List<int> reminderOffsets = [0, 5, 10, 15, 30];

/// Default reminder offset (minutes before the prayer time).
const int defaultOffsetMinutes = 5;

/// One prayer's settings: its start time and how many minutes before it the
/// reminder notification should fire.
class PrayerSetting {
  const PrayerSetting({required this.time, required this.offsetMinutes});

  factory PrayerSetting.defaults(Prayer prayer) =>
      PrayerSetting(time: prayer.defaultTime, offsetMinutes: defaultOffsetMinutes);

  final TimeOfDay time;

  /// Minutes before [time] the notification fires. 0 = at the prayer time.
  final int offsetMinutes;

  PrayerSetting copyWith({TimeOfDay? time, int? offsetMinutes}) =>
      PrayerSetting(
        time: time ?? this.time,
        offsetMinutes: offsetMinutes ?? this.offsetMinutes,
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
}

/// All five prayers' settings.
typedef PrayerSettings = Map<Prayer, PrayerSetting>;

PrayerSettings defaultSettings() => {
      for (final prayer in Prayer.values) prayer: PrayerSetting.defaults(prayer),
    };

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

/// Text for the live notification, e.g. "Next: Fajr in 2h 15m".
String liveNotificationText(PrayerSettings settings, DateTime now) {
  final next = nextPrayer(settings, now);
  return 'Next: ${next.prayer.label} in ${formatCountdown(next.dateTime.difference(now))}';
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
