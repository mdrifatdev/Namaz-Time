# Namaz Time v2.0.0

Native Android rewrite built with Kotlin and Jetpack Compose Material 3. The app is English-only, offline-first, has no account, ads, analytics, internet permission, or location permission.

## Features

- Manual prayer reminders for Fajr, Dhuhr, Asr, Maghrib and Isha.
- Per-prayer enable/disable and reminder offset from 0–120 minutes.
- Exact `AlarmManager.setAlarmClock` reminders with reboot, package-update, clock and timezone rescheduling.
- Karachi calculation method with Hanafi Asr using the Adhan Android library.
- Manual reminder times remain independent from calculated Waqt display times.
- Flutter v1 settings migration from `FlutterSharedPreferences` into Android DataStore.
- Jetpack Compose Material 3 UI with green/gold visual language.

## Build

```bash
cd android
gradle :app:assembleDebug
gradle :app:assembleRelease
```

The release workflow requires the existing release keystore secrets so v2.0.0 can install over v1.x. The release version is `2.0.0` with version code `16`.

## Important testing

Before publishing to end users, test reminder delivery after force-stop, reboot, timezone changes, Doze mode and an upgrade from v1.0.14. Also verify Waqt times against a trusted local timetable for Dhaka and Rangpur.
