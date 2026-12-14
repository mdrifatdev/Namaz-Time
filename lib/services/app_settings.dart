import 'package:flutter/foundation.dart';

/// App version shown in Settings. Bump with pubspec.yaml.
const String appVersion = '1.0.12';

/// Notifies the app shell when appearance settings change, so MaterialApp
/// rebuilds with the new theme / time format without restarting the app.
class AppSettings {
  static final ValueNotifier<int> revision = ValueNotifier<int>(0);

  static void notifyChanged() => revision.value++;
}
