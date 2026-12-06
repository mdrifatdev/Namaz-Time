import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:namaztime/models/prayer.dart';
import 'package:namaztime/services/prayer_store.dart';
import 'package:shared_preferences/shared_preferences.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  test('defaults are the Bangladesh start times with a 5 min offset', () async {
    SharedPreferences.setMockInitialValues({});
    final settings = await PrayerStore.load();
    expect(settings[Prayer.fajr]!.time, const TimeOfDay(hour: 5, minute: 0));
    expect(settings[Prayer.dhuhr]!.time, const TimeOfDay(hour: 12, minute: 15));
    expect(settings[Prayer.asr]!.time, const TimeOfDay(hour: 16, minute: 0));
    expect(
      settings[Prayer.maghrib]!.time,
      const TimeOfDay(hour: 17, minute: 45),
    );
    expect(settings[Prayer.isha]!.time, const TimeOfDay(hour: 19, minute: 30));
    for (final prayer in Prayer.values) {
      expect(settings[prayer]!.offsetMinutes, 5);
    }
  });

  test('a changed time and offset round-trip through storage', () async {
    SharedPreferences.setMockInitialValues({});
    await PrayerStore.save(
      Prayer.fajr,
      const PrayerSetting(
        time: TimeOfDay(hour: 4, minute: 45),
        offsetMinutes: 10,
      ),
    );
    final settings = await PrayerStore.load();
    expect(settings[Prayer.fajr]!.time, const TimeOfDay(hour: 4, minute: 45));
    expect(settings[Prayer.fajr]!.offsetMinutes, 10);
    // Other prayers keep their defaults.
    expect(settings[Prayer.dhuhr]!.time, const TimeOfDay(hour: 12, minute: 15));
    expect(settings[Prayer.dhuhr]!.offsetMinutes, 5);
  });

  test('a stored offset outside the valid choices falls back to default', () async {
    SharedPreferences.setMockInitialValues({'prayer_offset_fajr': 7});
    final settings = await PrayerStore.load();
    expect(settings[Prayer.fajr]!.offsetMinutes, 5);
  });

  test('live notification defaults to on and persists off', () async {
    SharedPreferences.setMockInitialValues({});
    expect(await PrayerStore.loadLiveEnabled(), isTrue);
    await PrayerStore.saveLiveEnabled(false);
    expect(await PrayerStore.loadLiveEnabled(), isFalse);
  });
}
