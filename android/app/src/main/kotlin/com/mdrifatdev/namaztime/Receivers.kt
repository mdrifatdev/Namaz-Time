package com.mdrifatdev.namaztime

import android.app.*
import android.content.*
import android.media.AudioAttributes
import android.net.Uri
import android.os.*
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*

private const val CHANNEL_PREFIX = "prayer_reminders_"

private fun soundResource(style: String): Int = when (style) {
    "bell" -> R.raw.prayer_bell_26
    "tone" -> R.raw.prayer_tone_26
    "reminder" -> R.raw.prayer_reminder_long
    else -> R.raw.prayer_bell_15
}

private fun channelId(style: String): String = CHANNEL_PREFIX + style

private fun postPrayerNotification(context: Context, prayer: String, offset: Int, settings: AppSettings) {
    val style = settings.soundStyle.ifBlank { "chime" }
    val soundUri = Uri.parse("android.resource://${context.packageName}/${soundResource(style)}")
    val audioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()
    val id = channelId(style)
    val nm = context.getSystemService(NotificationManager::class.java)
    if (Build.VERSION.SDK_INT >= 26) {
        nm.createNotificationChannel(
            NotificationChannel(id, "Prayer reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Prayer reminder notifications"
                setSound(soundUri, audioAttributes)
            }
        )
    }
    val text = if (offset == 0) "It's time for $prayer prayer" else "$prayer prayer in $offset minutes"
    val open = PendingIntent.getActivity(
        context,
        900,
        Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
    val notification = NotificationCompat.Builder(context, id)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(prayer)
        .setContentText(text)
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setCategory(NotificationCompat.CATEGORY_ALARM)
        .setAutoCancel(true)
        .setContentIntent(open)
        .apply { if (Build.VERSION.SDK_INT < 26) setSound(soundUri) }
        .build()
    nm.notify(prayer.hashCode(), notification)
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val prayer = intent.getStringExtra("prayer") ?: return
        val offset = intent.getIntExtra("offset", 0)
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val settings = SettingsStore.load(context)
                try {
                    postPrayerNotification(context, prayer, offset, settings)
                } catch (error: RuntimeException) {
                    android.util.Log.e("ReminderReceiver", "Failed to post $prayer reminder notification", error)
                } finally {
                    ReminderScheduler.reschedule(context, settings)
                    SilentScheduler.reschedule(context, settings)
                }
            } finally {
                pending.finish()
            }
        }
    }
}

class SystemChangeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val settings = SettingsStore.load(context)
                ReminderScheduler.reschedule(context, settings)
                SilentScheduler.reschedule(context, settings)
            }
            finally { pending.finish() }
        }
    }
}

class SilentReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val prayer = intent.getStringExtra("prayer") ?: return
        val action = intent.action ?: return
        if (action != SilentScheduler.ACTION_ON && action != SilentScheduler.ACTION_OFF) return

        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                if (action == SilentScheduler.ACTION_ON) {
                    SilentModeController.start(context, prayer)
                } else {
                    SilentModeController.end(context, prayer)
                }
                SilentScheduler.reschedule(
                    context = context,
                    settings = SettingsStore.load(context),
                    triggeredPrayer = prayer,
                    triggeredAction = action
                )
            } finally {
                pending.finish()
            }
        }
    }
}
