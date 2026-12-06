# Namaz Time

Set your five daily prayer times (Fajr, Dhuhr, Asr, Maghrib, Isha) and get a reminder notification a few minutes before each one — plus a live notification that always shows the next prayer and a countdown to it. English only, fully offline, no account, no ads. Android only.

## Install

Download the latest APK from [Releases](https://github.com/mdrifatdev/Namaz-Time/releases) and install it on your phone. No Play Store needed.

## What it does

- **Set the 5 prayer times** — tap a prayer’s time on the home screen and pick a new one. Times are saved on your phone and used every day.
- **Reminder before each prayer** — per prayer, choose when the notification fires: at the prayer time, or 5 / 10 / 15 / 30 minutes before (default: 5 minutes before). The notification fires at prayer time minus that offset, every day. For example, Fajr at 05:00 with a 10 minute reminder notifies at 04:50 with “Fajr prayer in 10 minutes”; with “At prayer time” it says “It’s time for Fajr prayer”.
- **Live notification** — one ongoing notification in the shade showing the next prayer and a countdown to it (e.g. “Next: Fajr in 2h 15m”), updated every minute in place — never a new notification each minute. Tapping it opens the app. Turn it on/off with the “Live notification” switch on the home screen.
- **Next-prayer countdown** — the home screen highlights the next prayer with a live countdown to the prayer start time itself (not the reminder time). After Isha it counts down to tomorrow’s Fajr.
- **Material 3 Expressive design** — light and dark themes.

Times are set manually — the app does not calculate prayer times from your location. Starting defaults (Bangladesh) are Fajr 05:00, Dhuhr 12:15, Asr 16:00, Maghrib 17:45, Isha 19:30; change them to match your area.

## Permissions

On first run the app asks for:

- **Notifications** (Android 13+) — needed for the reminders and the live notification.
- **Exact alarms** (Android 12+) — needed so reminders fire on time. If denied, the app shows a banner on the home screen with an “Allow” button. Some phones (battery optimization / background restrictions) may still delay alarms — if a reminder is late, check battery optimization for Namaz Time.

Reminders are re-scheduled automatically after a phone reboot. The live notification is a foreground service, so Android may show it as “running in the background” — that is how the countdown keeps updating every minute, including while the app is closed.

## Build it yourself

```bash
git clone https://github.com/mdrifatdev/Namaz-Time.git
cd Namaz-Time
flutter pub get
flutter run            # run on a connected device
flutter analyze        # check
flutter test           # run tests
flutter build apk --release --target-platform android-arm64   # release APK
```

Requires Flutter 3.35+ / Dart 3.9+. Every push to `main` auto-publishes a versioned release (version comes from `pubspec.yaml`).

## Tech

Flutter (Material 3 Expressive) · flutter_local_notifications · flutter_foreground_task · timezone · shared_preferences.

## Author

**Md. Rifat Aslam** ([@mdrifatdev](https://github.com/mdrifatdev))
