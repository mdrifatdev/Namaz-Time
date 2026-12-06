import 'package:flutter_local_notifications/flutter_local_notifications.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:namaztime/services/notification_service.dart';

/// Regression tests for the v1.0.0 launch crash: on a fresh install the
/// exact-alarm permission is not granted yet, so scheduling must fall back
/// to inexact alarms instead of throwing "Exact alarms are not permitted".
void main() {
  test('exact alarms permitted -> exactAllowWhileIdle', () {
    expect(
      NotificationService.scheduleModeFor(true),
      AndroidScheduleMode.exactAllowWhileIdle,
    );
  });

  test('exact alarms NOT permitted -> inexactAllowWhileIdle', () {
    expect(
      NotificationService.scheduleModeFor(false),
      AndroidScheduleMode.inexactAllowWhileIdle,
    );
  });
}
