import 'dart:io';

import 'package:flutter_test/flutter_test.dart';

/// Regression guard: from v1.0.0 to v1.0.11 the manifest was missing
/// flutter_local_notifications' scheduled-notification receivers, so
/// every daily reminder alarm fired into the void and never rang.
/// These declarations must never be removed again.
void main() {
  test('manifest declares scheduled notification receivers', () {
    final manifest = File(
      'android/app/src/main/AndroidManifest.xml',
    ).readAsStringSync();
    expect(
      manifest,
      contains(
        'com.dexterous.flutterlocalnotifications.ScheduledNotificationReceiver',
      ),
    );
    expect(
      manifest,
      contains(
        'com.dexterous.flutterlocalnotifications.ScheduledNotificationBootReceiver',
      ),
    );
    expect(manifest, contains('android.permission.USE_EXACT_ALARM'));
    expect(manifest, contains('android.permission.POST_NOTIFICATIONS'));
  });
}
