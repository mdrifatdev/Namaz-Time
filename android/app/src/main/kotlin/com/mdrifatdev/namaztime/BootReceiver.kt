package com.mdrifatdev.namaztime

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import io.flutter.FlutterInjector
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.embedding.engine.dart.DartExecutor
import io.flutter.plugin.common.MethodChannel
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
 *
 * Reliability: the receiver uses goAsync() and finishes only when the Dart
 * side signals `bootDone` on the `namaz_time/boot` channel — the old
 * fixed 15-second destroy could cut the work short on a slow device or a
 * cold boot, leaving reminders un-scheduled. A 60-second safety net
 * releases the broadcast even if Dart never signals.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }
        val pendingResult = goAsync()
        val handler = Handler(Looper.getMainLooper())
        var finished = false
        fun finishOnce() {
            if (finished) return
            finished = true
            try {
                pendingResult.finish()
            } catch (_: Exception) {
                // Already finished; nothing to do.
            }
        }
        try {
            val engine = FlutterEngine(context)
            GeneratedPluginRegistrant.registerWith(engine)
            MethodChannel(
                engine.dartExecutor.binaryMessenger,
                "namaz_time/boot",
            ).setMethodCallHandler { call, result ->
                if (call.method == "bootDone") {
                    result.success(null)
                    // Reply first, then release on the main thread.
                    handler.post {
                        engine.destroy()
                        finishOnce()
                    }
                }
            }
            val entrypoint = DartExecutor.DartEntrypoint(
                FlutterInjector.instance().flutterLoader().findAppBundlePath(),
                "bootReschedule",
            )
            engine.dartExecutor.executeDartEntrypoint(entrypoint)
            // Safety net: never hold the broadcast longer than 60s, even
            // if Dart never signals.
            handler.postDelayed(
                {
                    if (!finished) {
                        engine.destroy()
                        finishOnce()
                    }
                },
                60_000L,
            )
        } catch (_: Exception) {
            // Never crash the boot sequence; reminders are also
            // re-scheduled the next time the app opens.
            finishOnce()
        }
    }
}
