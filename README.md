# Namaz Time v2.2.13

Native Android rewrite built with Kotlin and Jetpack Compose Material 3. The app is offline-first, has no account, ads, analytics, or internet permission. Approximate location is requested only when the user chooses it in the first-run checklist or selects “Use my location,” and is used to calculate prayer times for those coordinates anywhere in the world.

## Features

- Manual prayer reminders for Fajr, Dhuhr, Asr, Maghrib and Isha.
- Per-prayer enable/disable and reminder offset from 0–120 minutes.
- Prayer-time display follows the device's 12/24-hour preference; the UI supports English and Bangla.
- Worldwide “Use my location” (saves the device coordinates directly) plus 8 Bangladesh district presets for manual selection.
- Exact `AlarmManager.setAlarmClock` reminders with reboot, package-update, clock and timezone rescheduling.
- Karachi calculation method with Hanafi Asr using the Adhan Android library.
- Hijri dates use Android's Umm al-Qura calendar; dates may differ from Bangladesh local moon-sighting announcements.
- First-run permission checklist for notifications, exact alarms, location and Do Not Disturb access.
- Optional per-prayer Do Not Disturb, Silent or Vibrate phone mode, with the original ringer mode restored after the scheduled window unless the user changes it manually.
- Manual prayer (Jamaat) times remain independent from calculated Waqt display times; reminders can notify up to 120 minutes before the set time.
- Pause switches for all reminders and for automatic phone modes.
- JSON export and restore of all settings.
- Optional live countdown refresh while the app is open.
- Battery-optimization shortcut in Settings that opens the system screen allowing unrestricted background use.
- Flutter v1 settings migration from `FlutterSharedPreferences` into Android DataStore.
- Jetpack Compose Material 3 UI with green/gold visual language.

## Build

```bash
cd android
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
```

The release workflow requires the existing release keystore secrets. The release version is `2.2.13` with version code `20213` (`major * 10000 + minor * 100 + patch`). Release builds accept optional `-PversionName=` and `-PversionCode=` overrides; the release workflow derives both from the release tag (or manual `version` input).

## Important testing

Before publishing to end users, test reminder delivery after force-stop, reboot, timezone changes, Doze mode and an upgrade from v1.0.14. Also verify Waqt times against a trusted local timetable for Dhaka and Rangpur.
