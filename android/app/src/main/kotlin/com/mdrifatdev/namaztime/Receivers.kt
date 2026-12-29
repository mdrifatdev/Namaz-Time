package com.mdrifatdev.namaztime

import android.app.*
import android.content.*
import android.media.AudioAttributes
import android.net.Uri
import android.os.*
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import java.text.NumberFormat
import java.util.Locale

private const val CHANNEL_PREFIX = "prayer_reminders_"

private fun soundResource(style: String): Int = when (style) {
    "bell" -> R.raw.prayer_bell_26
    "tone" -> R.raw.prayer_tone_26
    "reminder" -> R.raw.prayer_reminder_long
    else -> R.raw.prayer_bell_15
}

private fun channelId(style: String): String = CHANNEL_PREFIX + style

private fun postPrayerNotification(context: Context, prayer: String, offset: Int, settings: AppSettings) {
    val displayPrayer = Prayer.entries.firstOrNull { it.name == prayer }?.localizedName(settings.language) ?: prayer
    val displayOffset = NumberFormat.getIntegerInstance(Locale.forLanguageTag(settings.language)).format(offset)
    val style = settings.soundStyle.ifBlank { "chime" }
    val soundUri = Uri.parse("android.resource://${context.packageName}/${soundResource(style)}")
    val audioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()
    val id = channelId(style)
    val nm = context.getSystemService(NotificationManager::class.java)
    nm.createNotificationChannel(
        NotificationChannel(
            id,
            if (settings.language == "bn") "নামাজের রিমাইন্ডার" else "Prayer reminders",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = if (settings.language == "bn") "নামাজের রিমাইন্ডার নোটিফিকেশন" else "Prayer reminder notifications"
            setSound(soundUri, audioAttributes)
        }
    )
    val text = if (settings.language == "bn") {
        if (offset == 0) "$displayPrayer-এর ওয়াক্ত হয়েছে" else "$displayPrayer-এর ওয়াক্ত $displayOffset মিনিট পরে"
    } else {
        if (offset == 0) "It's time for $displayPrayer prayer" else "$displayPrayer prayer in $offset minutes"
    }
    val open = PendingIntent.getActivity(
        context,
        900,
        Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
    val notification = NotificationCompat.Builder(context, id)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(displayPrayer)
        .setContentText(text)
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setCategory(NotificationCompat.CATEGORY_ALARM)
        .setAutoCancel(true)
        .setContentIntent(open)
        .build()
    nm.notify(prayer.hashCode(), notification)
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val prayer = intent.getStringExtra("prayer") ?: return
        val fallbackOffset = intent.getIntExtra("offset", 0)
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val settings = SettingsStore.load(context)
                val offset = Prayer.entries.firstOrNull { it.name == prayer }
                    ?.let { settings.reminders[it]?.offset }
                    ?: fallbackOffset
                try {
                    postPrayerNotification(context, prayer, offset, settings)
                } catch (error: RuntimeException) {
                    android.util.Log.e("ReminderReceiver", "Failed to post $prayer reminder notification", error)
                } finally {
                    ReminderScheduler.reschedule(context, settings, triggeredPrayer = prayer)
                    SilentScheduler.reschedule(context, settings)
                }
            } finally {
                pending.finish()
            }
        }
    }
}

private val HANDLED_SYSTEM_ACTIONS = setOf(
    Intent.ACTION_BOOT_COMPLETED,
    Intent.ACTION_MY_PACKAGE_REPLACED,
    Intent.ACTION_TIME_CHANGED,
    Intent.ACTION_TIMEZONE_CHANGED,
    AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
    NotificationManager.ACTION_NOTIFICATION_POLICY_ACCESS_GRANTED_CHANGED
)

class SystemChangeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in HANDLED_SYSTEM_ACTIONS) return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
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
                val settings = SettingsStore.load(context)
                if (action == SilentScheduler.ACTION_ON) {
                    SilentModeController.start(context, prayer)
                    val prayerSettings = Prayer.entries.firstOrNull { it.name == prayer }
                        ?.let { settings.reminders[it] }
                    if (prayerSettings?.vibrateAtPrayer == true) {
                        vibrateAtPrayer(context)
                    }
                } else {
                    SilentModeController.end(context, prayer)
                }
                SilentScheduler.reschedule(
                    context = context,
                    settings = settings,
                    triggeredPrayer = prayer,
                    triggeredAction = action
                )
            } finally {
                pending.finish()
            }
        }

        private fun vibrateAtPrayer(context: Context) {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(VibratorManager::class.java).defaultVibrator
            } else {
                context.getSystemService(Vibrator::class.java)
            }
            if (!vibrator.hasVibrator()) return
            try {
                val attributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 350, 180, 350), -1), attributes)
            } catch (error: SecurityException) {
                android.util.Log.w("SilentMode", "Vibration permission was unavailable at prayer time", error)
            }
        }
    }
}
