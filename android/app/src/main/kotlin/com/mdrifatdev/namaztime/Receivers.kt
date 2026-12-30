package com.mdrifatdev.namaztime

import android.app.*
import android.content.*
import android.media.AudioAttributes
import android.net.Uri
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import java.text.NumberFormat
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val CHANNEL_PREFIX = "prayer_reminders_"
private val SOUND_STYLES = listOf("chime", "bell", "tone", "reminder")

private fun soundResource(style: String): Int = when (style) {
    "bell" -> R.raw.prayer_bell_26
    "tone" -> R.raw.prayer_tone_26
    "reminder" -> R.raw.prayer_reminder_long
    else -> R.raw.prayer_bell_15
}

private fun channelId(style: String): String = CHANNEL_PREFIX + style

internal fun soundStyleLabel(style: String, language: String): String = when (style) {
    "bell" -> if (language == "bn") "বেল" else "Bell"
    "tone" -> if (language == "bn") "টোন" else "Tone"
    "reminder" -> if (language == "bn") "দীর্ঘ রিমাইন্ডার" else "Long reminder"
    else -> if (language == "bn") "চাইম" else "Chime"
}

internal fun ensurePrayerChannels(context: Context, language: String) {
    val nm = context.getSystemService(NotificationManager::class.java)
    SOUND_STYLES.forEach { style ->
        val soundUri = Uri.parse("android.resource://${context.packageName}/${soundResource(style)}")
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val label = soundStyleLabel(style, language)
        val baseName = if (language == "bn") "নামাজের রিমাইন্ডার" else "Prayer reminders"
        val description = if (language == "bn") "নামাজের রিমাইন্ডার নোটিফিকেশন ($label)" else "Prayer reminder notifications ($label)"
        nm.createNotificationChannel(
            NotificationChannel(channelId(style), "$baseName · $label", NotificationManager.IMPORTANCE_HIGH).apply {
                this.description = description
                setSound(soundUri, audioAttributes)
            }
        )
    }
}

private fun postPrayerNotification(context: Context, prayer: String, offset: Int, reminderTime: LocalTime, settings: AppSettings) {
    val displayPrayer = Prayer.entries.firstOrNull { it.name == prayer }?.localizedName(settings.language) ?: prayer
    val locale = Locale.forLanguageTag(settings.language)
    val displayOffset = NumberFormat.getIntegerInstance(locale).format(offset)
    val style = settings.soundStyle.ifBlank { "chime" }
    val id = channelId(style)
    val nm = context.getSystemService(NotificationManager::class.java)
    ensurePrayerChannels(context, settings.language)
    val timePattern = if (android.text.format.DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a"
    val reminderLabel = reminderTime.format(DateTimeFormatter.ofPattern(timePattern, locale))
    val text = if (settings.language == "bn") {
        if (offset == 0) "$displayPrayer রিমাইন্ডার — $reminderLabel" else "$displayPrayer রিমাইন্ডার — $displayOffset মিনিট আগে ($reminderLabel)"
    } else {
        if (offset == 0) "$displayPrayer reminder — $reminderLabel" else "$displayPrayer reminder — $offset min before $reminderLabel"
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
                val prayerEnum = Prayer.entries.firstOrNull { it.name == prayer } ?: return@launch
                val reminder = settings.reminders[prayerEnum] ?: Reminder(prayerEnum.default, fallbackOffset, true)
                try {
                    if (!settings.remindersPaused && reminder.enabled) {
                        postPrayerNotification(context, prayer, reminder.offset, reminder.time, settings)
                    }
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
                if (settings.phoneModesPaused) {
                    SilentModeController.end(context, prayer)
                } else if (action == SilentScheduler.ACTION_ON) {
                    val prayerSettings = Prayer.entries.firstOrNull { it.name == prayer }
                        ?.let { settings.reminders[it] }
                    if (prayerSettings?.silentEnabled == true) {
                        SilentModeController.start(context, prayer, prayerSettings.quietMode)
                    } else {
                        SilentModeController.end(context, prayer)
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
    }
}
