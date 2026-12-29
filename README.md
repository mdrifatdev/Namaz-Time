# Namaz Time v2.2.7

Native Android rewrite built with Kotlin and Jetpack Compose Material 3. The app is offline-first, has no account, ads, analytics, or internet permission. Approximate location is requested only when the user chooses “Use my location” and is used to select the nearest supported district.

## Features

- Manual prayer reminders for Fajr, Dhuhr, Asr, Maghrib and Isha.
- Per-prayer enable/disable and reminder offset from 0–120 minutes.
- Prayer-time display follows the device's 12/24-hour preference; the UI supports English and Bangla.
- Automatic nearest-district selection after the user grants location permission, with manual district selection retained.
- Exact `AlarmManager.setAlarmClock` reminders with reboot, package-update, clock and timezone rescheduling.
- Karachi calculation method with Hanafi Asr using the Adhan Android library.
- Hijri dates use Android's Umm al-Qura calendar; dates may differ from Bangladesh local moon-sighting announcements.
- Optional short vibration when a configured prayer's Do Not Disturb period starts.
- Manual reminder times remain independent from calculated Waqt display times.
- Flutter v1 settings migration from `FlutterSharedPreferences` into Android DataStore.
- Jetpack Compose Material 3 UI with green/gold visual language.

## Build

```bash
cd android
gradle :app:assembleDebug
gradle :app:assembleRelease
```

The release workflow requires the existing release keystore secrets. The release version is `2.2.7` with version code `34`.

## Important testing

Before publishing to end users, test reminder delivery after force-stop, reboot, timezone changes, Doze mode and an upgrade from v1.0.14. Also verify Waqt times against a trusted local timetable for Dhaka and Rangpur.
