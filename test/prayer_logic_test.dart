import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:namaztime/models/prayer.dart';

PrayerSettings settingsWith({
  TimeOfDay fajr = const TimeOfDay(hour: 5, minute: 0),
  int fajrOffset = 5,
}) {
  final settings = defaultSettings();
  settings[Prayer.fajr] = PrayerSetting(time: fajr, offsetMinutes: fajrOffset);
  return settings;
}

void main() {
  group('reminder offset calculation', () {
    test('Fajr 05:00 with 10 min offset notifies at 04:50', () {
      const setting = PrayerSetting(
        time: TimeOfDay(hour: 5, minute: 0),
        offsetMinutes: 10,
      );
      final at = setting.notificationDateTime(DateTime(2026, 12, 6));
      expect(at, DateTime(2026, 12, 6, 4, 50));
    });

    test('offset 0 notifies exactly at the prayer time', () {
      const setting = PrayerSetting(
        time: TimeOfDay(hour: 12, minute: 15),
        offsetMinutes: 0,
      );
      final at = setting.notificationDateTime(DateTime(2026, 12, 6));
      expect(at, DateTime(2026, 12, 6, 12, 15));
    });

    test('offset crossing midnight goes to the previous evening', () {
      const setting = PrayerSetting(
        time: TimeOfDay(hour: 0, minute: 5),
        offsetMinutes: 10,
      );
      final at = setting.notificationDateTime(DateTime(2026, 12, 6));
      expect(at, DateTime(2026, 12, 5, 23, 55));
    });

    test('default offset is 5 minutes', () {
      expect(PrayerSetting.defaults(Prayer.fajr).offsetMinutes, 5);
      expect(defaultOffsetMinutes, 5);
    });

    test('offset choices are 0 / 5 / 10 / 15 / 30', () {
      expect(reminderOffsets, [0, 5, 10, 15, 30]);
    });
  });

  group('notification text', () {
    test('offset > 0 says the prayer is in N minutes', () {
      const setting = PrayerSetting(
        time: TimeOfDay(hour: 5, minute: 0),
        offsetMinutes: 5,
      );
      expect(setting.notificationBody('Fajr'), 'Fajr prayer in 5 minutes');
    });

    test('offset 0 says it is time for the prayer', () {
      const setting = PrayerSetting(
        time: TimeOfDay(hour: 5, minute: 0),
        offsetMinutes: 0,
      );
      expect(setting.notificationBody('Fajr'), "It's time for Fajr prayer");
    });
  });

  group('next prayer', () {
    test('before Fajr the next prayer is Fajr today', () {
      final next = nextPrayer(defaultSettings(), DateTime(2026, 12, 6, 4, 0));
      expect(next.prayer, Prayer.fajr);
      expect(next.dateTime, DateTime(2026, 12, 6, 5, 0));
    });

    test('mid-morning the next prayer is Dhuhr', () {
      final next = nextPrayer(defaultSettings(), DateTime(2026, 12, 6, 6, 0));
      expect(next.prayer, Prayer.dhuhr);
      expect(next.dateTime, DateTime(2026, 12, 6, 12, 15));
    });

    test('after Isha the next prayer is tomorrow Fajr', () {
      final next = nextPrayer(defaultSettings(), DateTime(2026, 12, 6, 20, 0));
      expect(next.prayer, Prayer.fajr);
      expect(next.dateTime, DateTime(2026, 12, 7, 5, 0));
    });

    test('exactly at a prayer time moves on to the following prayer', () {
      final next = nextPrayer(defaultSettings(), DateTime(2026, 12, 6, 5, 0));
      expect(next.prayer, Prayer.dhuhr);
    });
  });

  group('countdown formatting', () {
    test('hours and minutes', () {
      expect(formatCountdown(const Duration(hours: 2, minutes: 15)), '2h 15m');
    });

    test('whole hours without a trailing 0m', () {
      expect(formatCountdown(const Duration(hours: 2)), '2h');
    });

    test('minutes only', () {
      expect(formatCountdown(const Duration(minutes: 45)), '45m');
    });

    test('seconds only', () {
      expect(formatCountdown(const Duration(seconds: 30)), '30s');
    });

    test('zero or negative is 0s', () {
      expect(formatCountdown(Duration.zero), '0s');
    });
  });

  group('live notification text', () {
    test('title shows the next prayer and countdown to the prayer itself', () {
      // 03:00 -> Fajr at 05:00, 2 hours away (not the 04:55 reminder time).
      final title = liveNotificationTitle(
        defaultSettings(),
        DateTime(2026, 12, 6, 3, 0),
      );
      expect(title, 'Fajr in 2h');
    });

    test('after Isha it counts down to tomorrow Fajr', () {
      final title = liveNotificationTitle(
        defaultSettings(),
        DateTime(2026, 12, 6, 20, 0),
      );
      expect(title, 'Fajr in 9h');
    });

    test('body shows the prayer time and reminder state', () {
      final settings = defaultSettings();
      expect(
        liveNotificationText(settings, DateTime(2026, 12, 6, 3, 0)),
        'Prayer at 5:00 AM • Reminder 5 min before',
      );
      expect(
        liveNotificationText(
          settings,
          DateTime(2026, 12, 6, 3, 0),
          timeFormat: '24',
        ),
        'Prayer at 05:00 • Reminder 5 min before',
      );
      settings[Prayer.fajr] = settings[Prayer.fajr]!.copyWith(
        reminderEnabled: false,
      );
      expect(
        liveNotificationText(settings, DateTime(2026, 12, 6, 3, 0)),
        'Prayer at 5:00 AM • Reminder off',
      );
    });

    test('formatTimeLabel handles midnight, noon and 24-hour', () {
      expect(
        formatTimeLabel(const TimeOfDay(hour: 0, minute: 5), '12'),
        '12:05 AM',
      );
      expect(
        formatTimeLabel(const TimeOfDay(hour: 12, minute: 15), '12'),
        '12:15 PM',
      );
      expect(
        formatTimeLabel(const TimeOfDay(hour: 19, minute: 30), '24'),
        '19:30',
      );
    });
  });
}
