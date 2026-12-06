import 'package:flutter_test/flutter_test.dart';
import 'package:namaztime/models/prayer.dart';
import 'package:namaztime/services/notification_service.dart';

/// Regression tests for the scheduling race: main(), bootReschedule() and
/// the foreground task's onStart() can all ask for a re-schedule at once.
/// Concurrent scheduleAll() calls must queue up behind each other and
/// complete without throwing (in tests the platform calls fail silently
/// inside the service, which is the point — scheduling never throws).
void main() {
  test('concurrent scheduleAll calls both complete', () async {
    final settings = defaultSettings();
    await Future.wait([
      NotificationService.scheduleAll(settings),
      NotificationService.scheduleAll(settings),
      NotificationService.scheduleAll(settings),
    ]);
  });
}
