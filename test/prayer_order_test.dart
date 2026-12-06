import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:namaztime/models/prayer.dart';

/// Regression tests for the chronological-order warning: times are set by
/// hand and can end up out of order, which makes the next-prayer countdown
/// misleading.
void main() {
  PrayerSettings settingsWith({
    TimeOfDay fajr = const TimeOfDay(hour: 5, minute: 0),
    TimeOfDay dhuhr = const TimeOfDay(hour: 12, minute: 15),
    TimeOfDay asr = const TimeOfDay(hour: 16, minute: 0),
    TimeOfDay maghrib = const TimeOfDay(hour: 17, minute: 45),
    TimeOfDay isha = const TimeOfDay(hour: 19, minute: 30),
  }) => {
        Prayer.fajr: PrayerSetting(time: fajr, offsetMinutes: 5),
        Prayer.dhuhr: PrayerSetting(time: dhuhr, offsetMinutes: 5),
        Prayer.asr: PrayerSetting(time: asr, offsetMinutes: 5),
        Prayer.maghrib: PrayerSetting(time: maghrib, offsetMinutes: 5),
        Prayer.isha: PrayerSetting(time: isha, offsetMinutes: 5),
      };

  test('defaults are chronological', () {
    expect(isChronological(settingsWith()), isTrue);
  });

  test('Fajr after Dhuhr is not chronological', () {
    expect(
      isChronological(
        settingsWith(fajr: const TimeOfDay(hour: 13, minute: 0)),
      ),
      isFalse,
    );
  });

  test('Isha before Maghrib is not chronological', () {
    expect(
      isChronological(
        settingsWith(isha: const TimeOfDay(hour: 17, minute: 0)),
      ),
      isFalse,
    );
  });

  test('two prayers at the same time are not chronological', () {
    expect(
      isChronological(
        settingsWith(asr: const TimeOfDay(hour: 12, minute: 15)),
      ),
      isFalse,
    );
  });
}
