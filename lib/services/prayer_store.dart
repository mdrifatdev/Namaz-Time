import 'package:flutter/material.dart';
import 'package:shared_preferences/shared_preferences.dart';

import '../models/prayer.dart';
import '../models/reminder_sound.dart';

/// Persists the prayer times, reminder offsets and the live-notification
/// switch in SharedPreferences (local only, no account).
class PrayerStore {
  static String _timeKey(Prayer prayer) => 'prayer_time_${prayer.name}';
  static String _offsetKey(Prayer prayer) => 'prayer_offset_${prayer.name}';
  static String _enabledKey(Prayer prayer) =>
      'prayer_reminder_enabled_${prayer.name}';
  static const String liveKey = 'live_notification';
  static const String notificationsAskedKey = 'notifications_permission_asked';

  /// Live notification is on by default.
  static const bool liveDefault = true;

  static Future<PrayerSettings> load() async {
    final prefs = await SharedPreferences.getInstance();
    final settings = <Prayer, PrayerSetting>{};
    for (final prayer in Prayer.values) {
      final storedTime = prefs.getString(_timeKey(prayer));
      final storedOffset = prefs.getInt(_offsetKey(prayer));
      final defaults = PrayerSetting.defaults(prayer);
      settings[prayer] = PrayerSetting(
        time: storedTime == null
            ? defaults.time
            : _parseTime(storedTime) ?? defaults.time,
        // Presets are 0/5/10/15/30, but the user can also set any custom
        // offset up to 120 minutes. Anything outside 0–120 (e.g. corrupt
        // prefs) falls back to the default instead of breaking scheduling.
        offsetMinutes:
            storedOffset != null &&
                    storedOffset >= 0 &&
                    storedOffset <= maxOffsetMinutes
                ? storedOffset
                : defaults.offsetMinutes,
        // Reminders are on until the user switches a specific one off.
        reminderEnabled: prefs.getBool(_enabledKey(prayer)) ?? true,
      );
    }
    return settings;
  }

  static Future<void> save(Prayer prayer, PrayerSetting setting) async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setString(
      _timeKey(prayer),
      '${setting.time.hour.toString().padLeft(2, '0')}:'
      '${setting.time.minute.toString().padLeft(2, '0')}',
    );
    await prefs.setInt(_offsetKey(prayer), setting.offsetMinutes);
    await prefs.setBool(_enabledKey(prayer), setting.reminderEnabled);
  }

  static Future<bool> loadLiveEnabled() async {
    final prefs = await SharedPreferences.getInstance();
    return prefs.getBool(liveKey) ?? liveDefault;
  }

  static Future<void> saveLiveEnabled(bool enabled) async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setBool(liveKey, enabled);
  }

  /// Whether the notification permission has been asked for once already.
  /// The system dialog is only shown once, after the first frame, so it
  /// never blocks the app from opening.
  static Future<bool> loadNotificationsAsked() async {
    final prefs = await SharedPreferences.getInstance();
    return prefs.getBool(notificationsAskedKey) ?? false;
  }

  static Future<void> saveNotificationsAsked() async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setBool(notificationsAskedKey, true);
  }

  static const String soundLengthKey = 'reminder_sound_length';

  /// Which reminder sound length the user picked (default: 26s long).
  static Future<ReminderSound> loadSoundLength() async {
    final prefs = await SharedPreferences.getInstance();
    return ReminderSound.fromKey(prefs.getString(soundLengthKey));
  }

  static Future<void> saveSoundLength(ReminderSound sound) async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setString(soundLengthKey, sound.key);
  }

  static const String soundStyleKey = 'reminder_sound_style';

  /// Which reminder sound style the user picked (default: chime).
  static Future<ReminderSoundStyle> loadSoundStyle() async {
    final prefs = await SharedPreferences.getInstance();
    return ReminderSoundStyle.fromKey(prefs.getString(soundStyleKey));
  }

  static Future<void> saveSoundStyle(ReminderSoundStyle style) async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setString(soundStyleKey, style.key);
  }

  static const String themeModeKey = 'theme_mode';
  static const String timeFormatKey = 'time_format';

  static Future<ThemeMode> loadThemeMode() async {
    final prefs = await SharedPreferences.getInstance();
    return switch (prefs.getString(themeModeKey)) {
      'light' => ThemeMode.light,
      'dark' => ThemeMode.dark,
      _ => ThemeMode.system,
    };
  }

  static Future<void> saveThemeMode(ThemeMode mode) async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setString(themeModeKey, switch (mode) {
      ThemeMode.light => 'light',
      ThemeMode.dark => 'dark',
      ThemeMode.system => 'system',
    });
  }

  /// 'system' (device default), '12' or '24'. Unknown values fall back
  /// to 'system'.
  static Future<String> loadTimeFormat() async {
    final prefs = await SharedPreferences.getInstance();
    final value = prefs.getString(timeFormatKey);
    if (value == '12') return '12';
    if (value == '24') return '24';
    return 'system';
  }

  static Future<void> saveTimeFormat(String value) async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setString(
      timeFormatKey,
      (value == '12' || value == '24') ? value : 'system',
    );
  }

  static TimeOfDay? _parseTime(String value) {
    final parts = value.split(':');
    if (parts.length != 2) return null;
    final hour = int.tryParse(parts[0]);
    final minute = int.tryParse(parts[1]);
    if (hour == null || minute == null) return null;
    if (hour < 0 || hour > 23 || minute < 0 || minute > 59) return null;
    return TimeOfDay(hour: hour, minute: minute);
  }
}
