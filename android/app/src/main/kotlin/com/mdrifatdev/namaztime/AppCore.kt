package com.mdrifatdev.namaztime

import android.app.*
import android.content.*
import android.os.Build
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.batoulapps.adhan.*
import com.batoulapps.adhan.data.DateComponents
import kotlinx.coroutines.flow.first
import java.time.chrono.HijrahDate
import java.time.temporal.ChronoField
import java.time.*
import java.util.*

internal const val APP_LANGUAGE_PREFERENCES = "namaz_language"
internal const val APP_LANGUAGE_KEY = "language"

val Context.appDataStore by preferencesDataStore("namaz_settings")

enum class Prayer(val title: String, val default: LocalTime) { Fajr("Fajr", LocalTime.of(5,0)), Dhuhr("Dhuhr", LocalTime.of(12,15)), Asr("Asr", LocalTime.of(16,0)), Maghrib("Maghrib", LocalTime.of(17,45)), Isha("Isha", LocalTime.of(19,30)) }

fun Prayer.localizedName(language: String): String = when {
    language != "bn" -> title
    this == Prayer.Fajr -> "ফজর"
    this == Prayer.Dhuhr -> "যোহর"
    this == Prayer.Asr -> "আসর"
    this == Prayer.Maghrib -> "মাগরিব"
    else -> "ইশা"
}
data class Reminder(
    val time: LocalTime,
    val offset: Int,
    val enabled: Boolean,
    val silentEnabled: Boolean = false,
    val silentMinutes: Int = 10,
    val vibrateAtPrayer: Boolean = false
)
data class AppSettings(val reminders: Map<Prayer, Reminder>, val live: Boolean = true, val theme: String = "system", val format: String = "system", val soundStyle: String = "chime", val soundLength: String = "26", val district: String = "Dhaka", val language: String = "en")
data class Waqt(val prayer: Prayer, val start: LocalTime, val end: LocalTime)
data class ForbiddenTime(val title: String, val time: LocalTime)
data class HijriDate(val day: Int, val month: Int, val year: Int, val monthName: String)

fun defaultAppSettings(): AppSettings = AppSettings(
    Prayer.values().associateWith { Reminder(it.default, 5, true) },
    language = Locale.getDefault().language.takeIf { it == "bn" } ?: "en"
)

object SettingsStore {
    private fun t(p: Prayer) = stringPreferencesKey("time_${p.name.lowercase()}")
    private fun o(p: Prayer) = intPreferencesKey("offset_${p.name.lowercase()}")
    private fun e(p: Prayer) = booleanPreferencesKey("enabled_${p.name.lowercase()}")
    private fun silentEnabled(p: Prayer) = booleanPreferencesKey("silent_enabled_${p.name.lowercase()}")
    private fun silentMinutes(p: Prayer) = intPreferencesKey("silent_minutes_${p.name.lowercase()}")
    private fun vibrateAtPrayer(p: Prayer) = booleanPreferencesKey("vibrate_at_prayer_${p.name.lowercase()}")
    private val live = booleanPreferencesKey("live")
    private val theme = stringPreferencesKey("theme")
    private val format = stringPreferencesKey("format")
    private val soundStyle = stringPreferencesKey("sound_style")
    private val soundLength = stringPreferencesKey("sound_length")
    private val district = stringPreferencesKey("district")
    private val language = stringPreferencesKey("language")

    private fun legacyString(prefs: android.content.SharedPreferences, key: String, default: String): String = prefs.all[key]?.toString() ?: default
    private fun legacyBoolean(prefs: android.content.SharedPreferences, key: String, default: Boolean): Boolean = (prefs.all[key] as? Boolean) ?: default
    suspend fun load(context: Context): AppSettings {
        val d = context.appDataStore.data.first()
        val old = context.getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)
        val map = Prayer.values().associateWith { p ->
            val key = p.name.lowercase()
            val oldTime = old.all["flutter.prayer_time_$key"]?.toString()
            val time = runCatching { LocalTime.parse(d[t(p)] ?: oldTime ?: p.default.toString()) }.getOrDefault(p.default)
            val oldOffset = when (val value = old.all["flutter.prayer_offset_$key"]) {
                is Number -> value.toInt()
                is String -> value.toIntOrNull() ?: 5
                else -> 5
            }
            Reminder(
                time = time,
                offset = (d[o(p)] ?: oldOffset).coerceIn(0,120),
                enabled = d[e(p)] ?: legacyBoolean(old, "flutter.prayer_reminder_enabled_$key", true),
                silentEnabled = d[silentEnabled(p)] ?: false,
                silentMinutes = (d[silentMinutes(p)] ?: 10).coerceIn(1, SilentScheduler.MAX_DURATION_MINUTES),
                vibrateAtPrayer = d[vibrateAtPrayer(p)] ?: false
            )
        }
        val savedDistrict = d[district] ?: legacyString(old, "district", "Dhaka")
        val deviceLanguage = Locale.getDefault().language.takeIf { it == "bn" } ?: "en"
        val savedLanguage = d[language]
            ?: context.getSharedPreferences(APP_LANGUAGE_PREFERENCES, Context.MODE_PRIVATE).getString(APP_LANGUAGE_KEY, deviceLanguage)
            ?: deviceLanguage
        return AppSettings(map, d[live] ?: legacyBoolean(old, "flutter.live_notification", true), d[theme] ?: legacyString(old, "flutter.theme_mode", "system"), d[format] ?: legacyString(old, "flutter.time_format", "system"), (d[soundStyle] ?: legacyString(old, "flutter.reminder_sound_style", "chime")).let { if (it in setOf("chime", "bell", "tone", "reminder")) it else "chime" }, d[soundLength] ?: legacyString(old, "flutter.reminder_sound_length", "26"), savedDistrict.takeIf { it in Districts.all } ?: "Dhaka", savedLanguage.takeIf { it in setOf("en", "bn") } ?: "en")
    }

    suspend fun save(context: Context, settings: AppSettings) {
        context.appDataStore.edit { p -> settings.reminders.forEach { (pr, r) ->
            p[t(pr)] = r.time.toString()
            p[o(pr)] = r.offset
            p[e(pr)] = r.enabled
            p[silentEnabled(pr)] = r.silentEnabled
            p[silentMinutes(pr)] = r.silentMinutes.coerceIn(1, SilentScheduler.MAX_DURATION_MINUTES)
            p[vibrateAtPrayer(pr)] = r.vibrateAtPrayer
        }; p[live]=settings.live; p[theme]=settings.theme; p[format]=settings.format; p[soundStyle]=settings.soundStyle; p[soundLength]=settings.soundLength; p[district]=settings.district; p[language]=settings.language }
        context.getSharedPreferences(APP_LANGUAGE_PREFERENCES, Context.MODE_PRIVATE)
            .edit().putString(APP_LANGUAGE_KEY, settings.language).apply()
    }
}

object Districts { val all = mapOf("Dhaka" to Pair(23.8103,90.4125), "Rangpur" to Pair(25.7439,89.2752), "Chattogram" to Pair(22.3569,91.7832), "Rajshahi" to Pair(24.3745,88.6042), "Khulna" to Pair(22.8456,89.5403), "Sylhet" to Pair(24.8949,91.8687), "Barishal" to Pair(22.7010,90.3535), "Mymensingh" to Pair(24.7471,90.4203)) }

private fun prayerTimes(settings: AppSettings, date: LocalDate): PrayerTimes {
    val point = Districts.all[settings.district] ?: Districts.all.getValue("Dhaka")
    val params = CalculationMethod.KARACHI.getParameters().also { it.madhab = Madhab.HANAFI }
    return PrayerTimes(Coordinates(point.first, point.second), DateComponents(date.year, date.monthValue, date.dayOfMonth), params)
}

private fun localTime(date: Date): LocalTime = date.toInstant().atZone(ZoneId.systemDefault()).toLocalTime().withSecond(0).withNano(0)

fun calculateWaqt(settings: AppSettings, date: LocalDate = LocalDate.now()): List<Waqt> {
    val times = prayerTimes(settings, date)
    val fajr=localTime(times.fajr); val sunrise=localTime(times.sunrise); val dhuhr=localTime(times.dhuhr); val asr=localTime(times.asr); val sunset=localTime(times.maghrib); val isha=localTime(times.isha)
    return listOf(Waqt(Prayer.Fajr,fajr,sunrise), Waqt(Prayer.Dhuhr,dhuhr,asr), Waqt(Prayer.Asr,asr,sunset), Waqt(Prayer.Maghrib,sunset,isha), Waqt(Prayer.Isha,isha,fajr))
}

fun calculateForbiddenTimes(settings: AppSettings, date: LocalDate = LocalDate.now()): List<ForbiddenTime> {
    val times = prayerTimes(settings, date)
    return listOf(ForbiddenTime("Sunrise", localTime(times.sunrise)), ForbiddenTime("Solar noon", localTime(times.dhuhr)), ForbiddenTime("Sunset", localTime(times.maghrib)))
}

fun approximateHijri(date: LocalDate): HijriDate {
    val hijri = HijrahDate.from(date)
    val month = hijri.get(ChronoField.MONTH_OF_YEAR)
    return HijriDate(
        hijri.get(ChronoField.DAY_OF_MONTH),
        month,
        hijri.get(ChronoField.YEAR),
        listOf("Muharram", "Safar", "Rabi al-Awwal", "Rabi al-Thani", "Jumada al-Awwal", "Jumada al-Thani", "Rajab", "Sha'ban", "Ramadan", "Shawwal", "Dhu al-Qi'dah", "Dhu al-Hijjah")[month - 1]
    )
}

fun nearestDistrict(latitude: Double, longitude: Double): String {
    require(latitude in -90.0..90.0 && longitude in -180.0..180.0)
    return Districts.all.minBy { (_, point) ->
        val lat1 = Math.toRadians(latitude)
        val lat2 = Math.toRadians(point.first)
        val deltaLat = lat2 - lat1
        val deltaLon = Math.toRadians(point.second - longitude)
        val a = kotlin.math.sin(deltaLat / 2) * kotlin.math.sin(deltaLat / 2) +
            kotlin.math.cos(lat1) * kotlin.math.cos(lat2) *
            kotlin.math.sin(deltaLon / 2) * kotlin.math.sin(deltaLon / 2)
        2 * kotlin.math.atan2(kotlin.math.sqrt(a), kotlin.math.sqrt(1 - a))
    }.key
}

internal fun nextReminderDateTime(
    now: LocalDateTime,
    reminderTime: LocalTime,
    offsetMinutes: Int,
    justTriggered: Boolean = false,
    earlyTolerance: Duration = Duration.ofSeconds(5)
): LocalDateTime {
    var at = LocalDateTime.of(now.toLocalDate(), reminderTime).minusMinutes(offsetMinutes.toLong())
    val effectiveNow = if (justTriggered && now.isBefore(at) && Duration.between(now, at) <= earlyTolerance) at else now
    if (!at.isAfter(effectiveNow)) at = at.plusDays(1)
    return at
}

object ReminderScheduler {
    fun reschedule(context: Context, settings: AppSettings, triggeredPrayer: String? = null) {
        val alarm = context.getSystemService(AlarmManager::class.java)
        val now = LocalDateTime.now()
        Prayer.values().forEach { p ->
            val r = settings.reminders[p]!!
            val intent = Intent(context, ReminderReceiver::class.java)
                .putExtra("prayer", p.name)
                .putExtra("offset", r.offset)
            val pi = PendingIntent.getBroadcast(
                context,
                p.ordinal,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            alarm.cancel(pi)
            if (!r.enabled) return@forEach
            val at = nextReminderDateTime(
                now = now,
                reminderTime = r.time,
                offsetMinutes = r.offset,
                justTriggered = triggeredPrayer == p.name
            )
            val trigger = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            try {
                if (Build.VERSION.SDK_INT >= 31 && !alarm.canScheduleExactAlarms()) {
                    alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi)
                    return@forEach
                }
                alarm.setAlarmClock(AlarmManager.AlarmClockInfo(trigger, pi), pi)
            } catch (_: SecurityException) {
                // Keep reminders working if exact-alarm access is revoked by the OS.
                alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi)
            }
        }
    }
}

object SilentModeController {
    private const val PREFS = "prayer_silent_state"
    private const val ACTIVE_PRAYERS = "active_prayers"
    private const val PREVIOUS_FILTER = "previous_filter"
    private val lock = Any()

    internal fun sanitizedPreviousFilter(filter: Int): Int =
        if (filter == NotificationManager.INTERRUPTION_FILTER_UNKNOWN) {
            NotificationManager.INTERRUPTION_FILTER_ALL
        } else {
            filter
        }

    fun start(context: Context, prayer: String) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.isNotificationPolicyAccessGranted) return

        synchronized(lock) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val active = prefs.getStringSet(ACTIVE_PRAYERS, emptySet()).orEmpty().toMutableSet()
            if (prayer in active) {
                try {
                    manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                } catch (error: SecurityException) {
                    android.util.Log.w("SilentMode", "Do Not Disturb access was revoked before silent mode started", error)
                }
                return
            }
            val editor = prefs.edit()
            if (active.isEmpty()) {
                editor.putInt(PREVIOUS_FILTER, sanitizedPreviousFilter(manager.currentInterruptionFilter))
            }
            active.add(prayer)
            editor.putStringSet(ACTIVE_PRAYERS, active).commit()
            try {
                manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
            } catch (error: SecurityException) {
                active.remove(prayer)
                val rollback = prefs.edit()
                if (active.isEmpty()) {
                    rollback.remove(ACTIVE_PRAYERS).remove(PREVIOUS_FILTER)
                } else {
                    rollback.putStringSet(ACTIVE_PRAYERS, active)
                }
                rollback.commit()
                android.util.Log.w("SilentMode", "Do Not Disturb access was revoked before silent mode started", error)
            }
        }
    }

    fun end(context: Context, prayer: String) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.isNotificationPolicyAccessGranted) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .remove(ACTIVE_PRAYERS).remove(PREVIOUS_FILTER).commit()
            return
        }

        synchronized(lock) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val active = prefs.getStringSet(ACTIVE_PRAYERS, emptySet()).orEmpty().toMutableSet()
            if (!active.remove(prayer)) return
            if (active.isNotEmpty()) {
                prefs.edit().putStringSet(ACTIVE_PRAYERS, active).commit()
                return
            }

            val previous = sanitizedPreviousFilter(
                prefs.getInt(PREVIOUS_FILTER, NotificationManager.INTERRUPTION_FILTER_ALL)
            )
            try {
                if (Build.VERSION.SDK_INT >= 35) {
                    // On Android 15+ (targetSdk 35+), setInterruptionFilter toggles this app's
                    // implicit AutomaticZenRule instead of modifying global DND state. Always
                    // passing INTERRUPTION_FILTER_ALL deactivates our rule cleanly without
                    // leaving it stuck on or turning off the user's own DND rules.
                    manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
                } else if (manager.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_PRIORITY) {
                    manager.setInterruptionFilter(previous)
                }
                prefs.edit().remove(ACTIVE_PRAYERS).remove(PREVIOUS_FILTER).commit()
            } catch (error: SecurityException) {
                prefs.edit().remove(ACTIVE_PRAYERS).remove(PREVIOUS_FILTER).commit()
                android.util.Log.w("SilentMode", "Do Not Disturb access was revoked before restoring the previous mode", error)
            }
        }
    }
}

internal data class SilentWindowPlan(
    val shouldBeActive: Boolean,
    val nextStart: LocalDateTime,
    val nextEnd: LocalDateTime
)

internal fun computeSilentWindowPlan(
    now: LocalDateTime,
    prayerTime: LocalTime,
    silentMinutes: Int,
    triggeredAction: String? = null,
    earlyTolerance: Duration = Duration.ofSeconds(5)
): SilentWindowPlan {
    val duration = silentMinutes.coerceIn(1, SilentScheduler.MAX_DURATION_MINUTES).toLong()
    val startToday = LocalDateTime.of(now.toLocalDate(), prayerTime)
    val startYesterday = startToday.minusDays(1)
    val endYesterday = startYesterday.plusMinutes(duration)
    val endToday = startToday.plusMinutes(duration)
    val startTomorrow = startToday.plusDays(1)
    val endTomorrow = startTomorrow.plusMinutes(duration)

    val effectiveNow = when (triggeredAction) {
        SilentScheduler.ACTION_ON -> {
            val activeCandidate = listOf(startYesterday, startToday, startTomorrow).firstOrNull { start ->
                now.isBefore(start) && Duration.between(now, start) <= earlyTolerance
            }
            activeCandidate ?: now
        }
        SilentScheduler.ACTION_OFF -> {
            val endCandidate = listOf(endYesterday, endToday).firstOrNull { end ->
                now.isBefore(end) && Duration.between(now, end) <= earlyTolerance
            }
            endCandidate ?: now
        }
        else -> now
    }

    return when {
        !effectiveNow.isBefore(startYesterday) && effectiveNow.isBefore(endYesterday) -> {
            SilentWindowPlan(shouldBeActive = true, nextStart = startToday, nextEnd = endYesterday)
        }
        effectiveNow.isBefore(startToday) -> {
            SilentWindowPlan(shouldBeActive = false, nextStart = startToday, nextEnd = endToday)
        }
        effectiveNow.isBefore(endToday) -> {
            SilentWindowPlan(shouldBeActive = true, nextStart = startTomorrow, nextEnd = endToday)
        }
        !effectiveNow.isBefore(startTomorrow) && effectiveNow.isBefore(endTomorrow) -> {
            SilentWindowPlan(shouldBeActive = true, nextStart = startTomorrow.plusDays(1), nextEnd = endTomorrow)
        }
        else -> {
            SilentWindowPlan(shouldBeActive = false, nextStart = startTomorrow, nextEnd = endTomorrow)
        }
    }
}

object SilentScheduler {
    const val MAX_DURATION_MINUTES = 1439
    const val ACTION_ON = "com.mdrifatdev.namaztime.SILENT_ON"
    const val ACTION_OFF = "com.mdrifatdev.namaztime.SILENT_OFF"
    private val lock = Any()

    fun reschedule(
        context: Context,
        settings: AppSettings,
        triggeredPrayer: String? = null,
        triggeredAction: String? = null
    ) {
        synchronized(lock) {
            val alarm = context.getSystemService(AlarmManager::class.java)
            val now = LocalDateTime.now()
            Prayer.values().forEach { prayer ->
                val reminder = settings.reminders.getValue(prayer)
                val startPending = pendingIntent(context, prayer, ACTION_ON)
                val endPending = pendingIntent(context, prayer, ACTION_OFF)
                alarm.cancel(startPending)
                alarm.cancel(endPending)

                if (!reminder.silentEnabled) {
                    SilentModeController.end(context, prayer.name)
                    return@forEach
                }

                val plan = computeSilentWindowPlan(
                    now = now,
                    prayerTime = reminder.time,
                    silentMinutes = reminder.silentMinutes,
                    triggeredAction = if (triggeredPrayer == prayer.name) triggeredAction else null
                )
                if (plan.shouldBeActive) {
                    SilentModeController.start(context, prayer.name)
                    schedule(alarm, endPending, plan.nextEnd)
                    schedule(alarm, startPending, plan.nextStart)
                } else {
                    SilentModeController.end(context, prayer.name)
                    schedule(alarm, startPending, plan.nextStart)
                    schedule(alarm, endPending, plan.nextEnd)
                }
            }
        }
    }

    private fun schedule(alarm: AlarmManager, pending: PendingIntent, time: LocalDateTime) {
        val triggerAt = time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        try {
            if (Build.VERSION.SDK_INT >= 31 && !alarm.canScheduleExactAlarms()) {
                alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
                return
            }
            alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
        } catch (error: SecurityException) {
            android.util.Log.w("SilentMode", "Exact silent-mode alarm unavailable; using an inexact alarm", error)
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
        }
    }

    private fun pendingIntent(context: Context, prayer: Prayer, action: String): PendingIntent {
        val intent = Intent(context, SilentReceiver::class.java)
            .setAction(action)
            .putExtra("prayer", prayer.name)
        val requestCode = prayer.ordinal * 2 + (if (action == ACTION_ON) 0 else 1)
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
