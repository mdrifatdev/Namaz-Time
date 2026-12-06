package com.mdrifatdev.namaztime

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import io.flutter.FlutterInjector
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.embedding.engine.dart.DartExecutor
import io.flutter.plugins.GeneratedPluginRegistrant

/**
 * Runs after the phone boots (and after the app is updated) so the daily
 * prayer reminders keep working without opening the app.
 *
 * Starts a headless Flutter engine that runs the `bootReschedule` Dart
 * entrypoint in lib/main.dart, which re-schedules all reminders and
 * restarts the live notification if it was on. The engine is destroyed
 * a few seconds later; the scheduled alarms and the foreground service
 * (if any) live on without it.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }
        try {
            val engine = FlutterEngine(context)
            GeneratedPluginRegistrant.registerWith(engine)
            val entrypoint = DartExecutor.DartEntrypoint(
                FlutterInjector.instance().flutterLoader().findAppBundlePath(),
                "bootReschedule",
            )
            engine.dartExecutor.executeDartEntrypoint(entrypoint)
            // Give the Dart code time to finish, then release the engine.
            Handler(Looper.getMainLooper()).postDelayed(
                { engine.destroy() },
                15_000L,
            )
        } catch (_: Exception) {
            // Never crash the boot sequence; reminders are also
            // re-scheduled the next time the app opens.
        }
    }
}
