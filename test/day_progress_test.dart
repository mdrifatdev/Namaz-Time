import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:namaztime/models/prayer.dart';

/// Regression tests for the v1.0.2 hero progress bar: the stretch from the
/// previous prayer to the next one, as a 0.0–1.0 fraction.
void main() {
  PrayerSettings settings() => {
        Prayer.fajr: const PrayerSetting(
          time: TimeOfDay(hour: 5, minute: 0),
          offsetMinutes: 5,
        ),
        Prayer.dhuhr: const PrayerSetting(
          time: TimeOfDay(hour: 12, minute: 15),
          offsetMinutes: 5,
        ),
        Prayer.asr: const PrayerSetting(
          time: TimeOfDay(hour: 16, minute: 0),
          offsetMinutes: 5,
        ),
        Prayer.maghrib: const PrayerSetting(
          time: TimeOfDay(hour: 17, minute: 45),
          offsetMinutes: 5,
        ),
        Prayer.isha: const PrayerSetting(
          time: TimeOfDay(hour: 19, minute: 30),
          offsetMinutes: 5,
        ),
      };

  test('mid-morning: previous is Fajr, next is Dhuhr, halfway through', () {
    final s = settings();
    // Fajr 05:00 -> Dhuhr 12:15 is 7h15m; 08:37:30 is exactly halfway.
    final now = DateTime(2026, 12, 6, 8, 37, 30);
    expect(previousPrayer(s, now).prayer, Prayer.fajr);
    expect(nextPrayer(s, now).prayer, Prayer.dhuhr);
    expect(prayerDayProgress(s, now), closeTo(0.5, 0.01));
  });

  test('before Fajr: previous is yesterday Isha, next is Fajr', () {
    final s = settings();
    final now = DateTime(2026, 12, 6, 3, 0);
    expect(previousPrayer(s, now).prayer, Prayer.isha);
    expect(previousPrayer(s, now).dateTime.day, 5);
    expect(nextPrayer(s, now).prayer, Prayer.fajr);
    final progress = prayerDayProgress(s, now);
    expect(progress, greaterThan(0));
    expect(progress, lessThan(1));
  });

  test('just after a prayer: progress is near 0', () {
    final s = settings();
    final now = DateTime(2026, 12, 6, 12, 16);
    expect(previousPrayer(s, now).prayer, Prayer.dhuhr);
    expect(prayerDayProgress(s, now), closeTo(0.0, 0.01));
  });

  test('just before the next prayer: progress is near 1', () {
    final s = settings();
    final now = DateTime(2026, 12, 6, 15, 59);
    expect(nextPrayer(s, now).prayer, Prayer.asr);
    expect(prayerDayProgress(s, now), closeTo(1.0, 0.01));
  });
}
