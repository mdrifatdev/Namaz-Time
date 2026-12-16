import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:namaztime/models/prayer.dart';
import 'package:namaztime/models/reminder_sound.dart';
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

  test(
    'a custom stored offset (e.g. 7) is kept, nonsense falls back',
    () async {
      SharedPreferences.setMockInitialValues({'prayer_offset_fajr': 7});
      var settings = await PrayerStore.load();
      expect(settings[Prayer.fajr]!.offsetMinutes, 7);
      SharedPreferences.setMockInitialValues({'prayer_offset_fajr': 999});
      settings = await PrayerStore.load();
      expect(settings[Prayer.fajr]!.offsetMinutes, 5);
    },
  );

  test('theme mode defaults to system and round-trips', () async {
    SharedPreferences.setMockInitialValues({});
    expect(await PrayerStore.loadThemeMode(), ThemeMode.system);
    await PrayerStore.saveThemeMode(ThemeMode.dark);
    expect(await PrayerStore.loadThemeMode(), ThemeMode.dark);
    await PrayerStore.saveThemeMode(ThemeMode.light);
    expect(await PrayerStore.loadThemeMode(), ThemeMode.light);
  });

  test('unknown stored theme falls back to system', () async {
    SharedPreferences.setMockInitialValues({'theme_mode': 'neon'});
    expect(await PrayerStore.loadThemeMode(), ThemeMode.system);
  });

  test('time format defaults to system and round-trips', () async {
    SharedPreferences.setMockInitialValues({});
    expect(await PrayerStore.loadTimeFormat(), 'system');
    await PrayerStore.saveTimeFormat('24');
    expect(await PrayerStore.loadTimeFormat(), '24');
    await PrayerStore.saveTimeFormat('12');
    expect(await PrayerStore.loadTimeFormat(), '12');
  });

  test('unknown stored time format falls back to system', () async {
    SharedPreferences.setMockInitialValues({'time_format': '13'});
    expect(await PrayerStore.loadTimeFormat(), 'system');
  });

  test('reminder sound length defaults to 26s and round-trips', () async {
    SharedPreferences.setMockInitialValues({});
    expect(await PrayerStore.loadSoundLength(), ReminderSound.long26);
    await PrayerStore.saveSoundLength(ReminderSound.extraLong45);
    expect(await PrayerStore.loadSoundLength(), ReminderSound.extraLong45);
    await PrayerStore.saveSoundLength(ReminderSound.short5);
    expect(await PrayerStore.loadSoundLength(), ReminderSound.short5);
  });

  test('unknown stored sound length falls back to 26s', () async {
    SharedPreferences.setMockInitialValues({'reminder_sound_length': '99'});
    expect(await PrayerStore.loadSoundLength(), ReminderSound.long26);
  });

  test('every sound style x length has its own channel and file', () {
    final channels = <String>{};
    final files = <String>{};
    for (final style in ReminderSoundStyle.values) {
      for (final length in ReminderSound.values) {
        channels.add(style.channelId(length));
        files.add(style.resourceName(length));
      }
    }
    final combos =
        ReminderSoundStyle.values.length * ReminderSound.values.length;
    expect(channels.length, combos);
    expect(files.length, combos);
  });

  test('sound style defaults to chime and round-trips', () async {
    SharedPreferences.setMockInitialValues({});
    expect(await PrayerStore.loadSoundStyle(), ReminderSoundStyle.chime);
    await PrayerStore.saveSoundStyle(ReminderSoundStyle.bell);
    expect(await PrayerStore.loadSoundStyle(), ReminderSoundStyle.bell);
    SharedPreferences.setMockInitialValues({'reminder_sound_style': 'nope'});
    expect(await PrayerStore.loadSoundStyle(), ReminderSoundStyle.chime);
  });

  test('live notification defaults to on and persists off', () async {
    SharedPreferences.setMockInitialValues({});
    expect(await PrayerStore.loadLiveEnabled(), isTrue);
    await PrayerStore.saveLiveEnabled(false);
    expect(await PrayerStore.loadLiveEnabled(), isFalse);
  });

  test('reminders default on; a switched-off prayer round-trips', () async {
    SharedPreferences.setMockInitialValues({});
    final loaded = await PrayerStore.load();
    expect(loaded.values.every((s) => s.reminderEnabled), isTrue);
    await PrayerStore.save(
      Prayer.fajr,
      loaded[Prayer.fajr]!.copyWith(reminderEnabled: false),
    );
    final reloaded = await PrayerStore.load();
    expect(reloaded[Prayer.fajr]!.reminderEnabled, isFalse);
    expect(reloaded[Prayer.dhuhr]!.reminderEnabled, isTrue);
    // Time and offset survive the toggle untouched.
    expect(reloaded[Prayer.fajr]!.time, loaded[Prayer.fajr]!.time);
    expect(
      reloaded[Prayer.fajr]!.offsetMinutes,
      loaded[Prayer.fajr]!.offsetMinutes,
    );
  });

  test('prayersWithReminders skips switched-off prayers', () {
    final settings = defaultSettings();
    expect(prayersWithReminders(settings), Prayer.values);
    settings[Prayer.asr] = settings[Prayer.asr]!.copyWith(
      reminderEnabled: false,
    );
    settings[Prayer.isha] = settings[Prayer.isha]!.copyWith(
      reminderEnabled: false,
    );
    expect(prayersWithReminders(settings), [
      Prayer.fajr,
      Prayer.dhuhr,
      Prayer.maghrib,
    ]);
    expect(settings[Prayer.asr]!.reminderLabel, 'Reminder off');
  });
}
